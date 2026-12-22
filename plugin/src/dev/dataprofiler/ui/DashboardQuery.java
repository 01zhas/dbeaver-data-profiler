package dev.dataprofiler.ui;

import java.util.ArrayList;
import java.util.List;

import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCAttributeMetaData;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.exec.DBCStatementType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSInstance;

import dev.dataprofiler.core.Dashboard.Widget;
import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.Table;
import dev.dataprofiler.db.QuerySafety;

/** Runs the SQL of one widget on its connection. Call from a background job only. */
final class DashboardQuery {
	/** A dashboard shows a summary, not a data dump: more rows than this are cut and said so. */
	static final int MAX_ROWS = 10_000;

	private static final Object CONNECT = new Object();

	private DashboardQuery() {
	}

	static Table run(Widget w, DBRProgressMonitor monitor, int timeoutSeconds) throws Exception {
		String sql = w.sql.trim().replaceAll(";+\\s*$", "");
		if (sql.isEmpty()) {
			throw new IllegalStateException("The widget has no query");
		}
		String unsafe = QuerySafety.problem(sql);
		if (unsafe != null) {
			throw new IllegalStateException(unsafe);
		}
		DBPDataSourceContainer container = Dashboards.connection(w.dataSourceId);
		if (container == null) {
			throw new IllegalStateException("Connection " + (w.dataSourceName.isEmpty() ? "" : w.dataSourceName + " ") + "no longer exists. Edit the widget and choose another.");
		}
		// Widgets start together: one connects, the others wait for it instead of failing.
		synchronized (CONNECT) {
			if (!container.isConnected()) {
				container.connect(monitor, true, true);
			}
		}
		if (container.getDataSource() == null) {
			String error = container.getConnectionError();
			throw new IllegalStateException("Could not connect to " + container.getName() + (error == null ? "" : ": " + error));
		}
		// The metadata connection keeps dashboards off the navigator's; some drivers have only the main one.
		DBSInstance instance = container.getDataSource().getDefaultInstance();
		DBCExecutionContext context = instance.getDefaultContext(monitor, true);
		if (context == null) {
			context = instance.getDefaultContext(monitor, false);
		}
		if (context == null) {
			throw new IllegalStateException("Not connected to " + container.getName());
		}
		try (DBCSession session = context.openSession(monitor, DBCExecutionPurpose.USER, "Data Profiler dashboard");
				DBCStatement statement = session.prepareStatement(DBCStatementType.QUERY, sql, false, false, false)) {
			try {
				statement.setStatementTimeout(timeoutSeconds);
			} catch (Exception e) {
				// the driver has no statement timeout; the job timer still cancels
			}
			if (!statement.executeStatement()) {
				throw new IllegalStateException("The query returned no result set");
			}
			try (DBCResultSet result = statement.openResultSet()) {
				List<String> names = new ArrayList<>();
				List<Kind> kinds = new ArrayList<>();
				List<? extends DBCAttributeMetaData> meta = result.getMeta().getAttributes();
				java.util.Set<String> used = new java.util.HashSet<>();
				for (DBCAttributeMetaData a : meta) {
					String name = a.getLabel() == null || a.getLabel().isEmpty() ? a.getName() : a.getLabel();
					String unique = name;
					for (int n = 2; !used.add(unique); n++) {
						unique = name + " (" + n + ")";
					}
					names.add(unique);
					kinds.add(Source.kind(a.getDataKind()));
				}
				List<Object[]> rows = new ArrayList<>();
				boolean truncated = false;
				while (result.nextRow()) {
					if (monitor.isCanceled()) {
						throw new java.util.concurrent.CancellationException();
					}
					if (rows.size() >= MAX_ROWS) {
						truncated = true;
						break;
					}
					Object[] row = new Object[meta.size()];
					for (int i = 0; i < row.length; i++) {
						row[i] = Source.plain(result.getAttributeValue(i));
					}
					rows.add(row);
				}
				return new Table(names, kinds, rows, truncated);
			}
		}
	}
}
