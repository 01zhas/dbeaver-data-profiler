package dev.dataprofiler.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDContent;
import org.jkiss.dbeaver.model.data.DBDContentCached;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
import org.jkiss.dbeaver.model.data.DBDValue;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLQueryContainer;
import org.jkiss.dbeaver.model.sql.parser.SQLSemanticProcessor;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetController;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetSelection;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetModel;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetRow;

import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.Values;
import dev.dataprofiler.db.DbPlanner;
import dev.dataprofiler.db.Dialect;
import dev.dataprofiler.db.QuerySafety;

/**
 * The only class that reads a DBeaver result set. Local methods look at values already in the model:
 * they never execute SQL, fetch rows, load large objects or ask the connection anything.
 * All methods except {@link Pushdown#source} must be called on the UI thread.
 */
final class Source {
	enum Scope {
		LOADED("Rows in the grid", false), SELECTED("Selected rows", false),
		FULL_QUERY("All rows of this result (runs on the database)", true),
		TABLE("Whole table, ignoring query and filters (runs on the database)", true);

		final String label;
		final boolean database;

		Scope(String label, boolean database) {
			this.label = label;
			this.database = database;
		}
	}

	record Column(DBDAttributeBinding binding, String name, Kind kind) {
	}

	final IResultSetController controller;

	Source(IResultSetController controller) {
		this.controller = controller;
	}

	private ResultSetModel model() {
		return controller.getModel();
	}

	/** Changes when the rows, their order, edited cells, columns or filter change. Reads no unedited value. */
	long fingerprint() {
		ResultSetModel model = model();
		long hash = 31L * model.getVisibleAttributes().hashCode() + String.valueOf(model.getDataFilter()).hashCode();
		for (ResultSetRow row : model.getAllRows()) {
			hash = 31 * hash + System.identityHashCode(row) + row.getState();
			if (row.isChanged()) {
				for (DBDAttributeBinding b : row.getChangedAttributes()) {
					hash = 31 * hash + b.getOrdinalPosition() + String.valueOf(model.getCellValue(b, row)).hashCode();
				}
			}
		}
		return hash;
	}

	/** Names are unique: a repeated label gets a number, so results of two columns are never mixed up. */
	List<Column> columns() {
		List<Column> out = new ArrayList<>();
		Set<String> used = new HashSet<>();
		for (DBDAttributeBinding b : model().getVisibleAttributes()) {
			String name = b.getLabel();
			for (int n = 2; !used.add(name); n++) {
				name = b.getLabel() + " (" + n + ")";
			}
			out.add(new Column(b, name, kind(b.getDataKind())));
		}
		return out;
	}

	private static Kind kind(DBPDataKind k) {
		return switch (k) {
		case NUMERIC -> Kind.NUMERIC;
		case STRING, CONTENT -> Kind.STRING;
		case DATETIME -> Kind.TEMPORAL;
		case BOOLEAN -> Kind.BOOLEAN;
		default -> Kind.OTHER;
		};
	}

	/** The rows of a local scope, in the order they are loaded. */
	List<ResultSetRow> rows(Scope scope) {
		if (scope == Scope.SELECTED) {
			IResultSetSelection selection = controller.getSelection();
			return selection == null ? List.of() : new ArrayList<>(selection.getSelectedRows());
		}
		return new ArrayList<>(model().getAllRows());
	}

	/** Column pointed at by the grid selection. */
	Set<String> selectedColumnNames() {
		Set<String> out = new HashSet<>();
		IResultSetSelection selection = controller.getSelection();
		if (selection != null) {
			selection.getSelectedAttributes().forEach(a -> out.add(a.getLabel()));
		}
		return out;
	}

	/** Copies value references of one column; the copy is what background jobs read. */
	Object[] values(Column column, List<ResultSetRow> rows) {
		ResultSetModel model = model();
		Object[] out = new Object[rows.size()];
		for (int i = 0; i < out.length; i++) {
			out[i] = plain(model.getCellValue(column.binding(), rows.get(i)));
		}
		return out;
	}

	private static Object plain(Object v) {
		if (v instanceof DBDValue value) {
			if (value.isNull()) {
				return null;
			}
			if (v instanceof DBDContent) {
				Object cached = v instanceof DBDContentCached c ? c.getCachedValue() : null;
				return cached == null ? Values.UNAVAILABLE : cached;
			}
			Object raw = value.getRawValue();
			return raw instanceof Object[] array ? Arrays.deepToString(array) : raw == null ? v.toString() : raw;
		}
		return v instanceof Object[] array ? Arrays.deepToString(array) : v;
	}

	// ------------------------------------------------------------------ database mode

	/** What database mode needs; {@code problem} explains why a scope cannot be used. */
	record Pushdown(Dialect dialect, DBPDataSource dataSource, DBCExecutionContext context, String connection, String table,
			String query, DBDDataFilter filter, String problem) {

		/** The FROM clause. Applying grid filters may consult cached metadata. */
		String source(DBRProgressMonitor monitor) throws Exception {
			if (table != null) {
				return table;
			}
			String sql = query;
			if (filter != null) {
				sql = SQLSemanticProcessor.addFiltersToQuery(monitor, dataSource, sql, filter);
				String unsafe = QuerySafety.problem(sql);
				if (unsafe != null) {
					throw new IllegalStateException(unsafe);
				}
			}
			return DbPlanner.subQuery(sql);
		}

		static Pushdown refused(String why) {
			return new Pushdown(null, null, null, null, null, null, null, why);
		}
	}

	Pushdown pushdown(Scope scope) {
		DBCExecutionContext context = controller.getExecutionContext();
		if (context == null) {
			return Pushdown.refused("Not connected");
		}
		DBPDataSource dataSource = context.getDataSource();
		DBPDataSourceContainer container = dataSource.getContainer();
		Dialect dialect = Dialect.of(container.getDriver().getProviderId(), container.getDriver().getId());
		if (dialect == null) {
			return Pushdown.refused("Database mode supports PostgreSQL, MySQL, StarRocks and SQLite; this is " + container.getDriver().getName());
		}
		String connection = container.getName();
		if (scope == Scope.TABLE) {
			DBSEntity entity = model().getSingleSource();
			if (entity == null) {
				return Pushdown.refused("This result does not come from a single table");
			}
			return new Pushdown(dialect, dataSource, context, connection,
					DBUtils.getObjectFullName(entity, DBPEvaluationContext.DML), null, null, null);
		}
		DBSDataContainer data = controller.getContainer().getDataContainer();
		DBDDataFilter filter = model().getDataFilter();
		boolean filtered = filter != null && filter.hasFilters();
		String query;
		if (data instanceof SQLQueryContainer q && q.getQuery() != null) {
			query = q.getQuery().getText();
		} else if (data instanceof DBSEntity entity) {
			query = "SELECT * FROM " + DBUtils.getObjectFullName(entity, DBPEvaluationContext.DML);
		} else {
			return Pushdown.refused("The query behind this result is not available");
		}
		String unsafe = QuerySafety.problem(query);
		if (unsafe != null) {
			return Pushdown.refused(unsafe);
		}
		Set<String> names = new HashSet<>();
		for (DBDAttributeBinding b : model().getAttributes()) {
			if (!names.add(b.getLabel().toLowerCase(java.util.Locale.ROOT))) {
				return Pushdown.refused("The result has two columns named " + b.getLabel() + "; give them different aliases");
			}
		}
		return new Pushdown(dialect, dataSource, context, connection, null, query, filtered ? new DBDDataFilter(filter) : null, null);
	}

	/** Column reference as it is written inside the generated SQL. */
	static String reference(Pushdown p, Column column) {
		// SQLite would read an unknown quoted name as a text constant and answer with confidence.
		if (p.table() != null && column.binding().getEntityAttribute() == null) {
			throw new IllegalStateException(column.name() + " is not a column of the table; use the full query result");
		}
		String name = p.table() != null ? column.binding().getName() : column.name();
		return DBUtils.getQuotedIdentifier(p.dataSource(), name, true, true);
	}
}
