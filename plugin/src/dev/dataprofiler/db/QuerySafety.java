package dev.dataprofiler.db;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.parser.CCJSqlParserTokenManager;
import net.sf.jsqlparser.parser.SimpleCharStream;
import net.sf.jsqlparser.parser.StringProvider;
import net.sf.jsqlparser.parser.Token;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.Statements;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SetOperationList;
import net.sf.jsqlparser.statement.select.WithItem;

/**
 * Decides whether an editor query may be run again as a sub-query. Anything the parser does not
 * understand is refused: a false refusal costs convenience, a false acceptance could change data.
 * <p>
 * User-defined functions can have side effects that no client can see; the generated SQL is shown
 * before it runs for that reason.
 */
public final class QuerySafety {
	private static final Set<String> SIDE_EFFECT_FUNCTIONS = Set.of("nextval", "setval", "pg_terminate_backend",
			"pg_cancel_backend", "pg_reload_conf", "set_config", "pg_advisory_lock", "get_lock", "release_lock",
			"load_file", "load_extension", "dblink", "dblink_exec", "lo_import", "lo_export", "pg_notify");

	private QuerySafety() {
	}

	/** null when safe, otherwise the reason shown to the user. */
	public static String problem(String sql) {
		if (sql == null || sql.isBlank()) {
			return "The query text of this result is not available";
		}
		if (sql.contains("${")) {
			return "The query uses editor variables";
		}
		try {
			CCJSqlParserTokenManager tokens = new CCJSqlParserTokenManager(new SimpleCharStream(new StringProvider(sql)));
			for (Token t = tokens.getNextToken(); t.kind != 0; t = tokens.getNextToken()) {
				if (t.image.equals("?") || t.image.equals(":")) {
					return "The query has parameters";
				}
				if (SIDE_EFFECT_FUNCTIONS.contains(t.image.toLowerCase(Locale.ROOT))) {
					return "The query calls " + t.image + ", which has side effects";
				}
			}
			Statements statements = CCJSqlParserUtil.parseStatements(sql);
			if (statements == null || statements.size() != 1) {
				return "Only a single statement can be analysed";
			}
			Statement statement = statements.get(0);
			if (!(statement instanceof Select select)) {
				return "Only SELECT queries can be analysed";
			}
			return check(select);
		} catch (Exception | Error e) {
			return "The query could not be parsed, so it cannot be proven safe to run again";
		}
	}

	private static String check(Select select) {
		if (select.getForMode() != null || select.getForClause() != null || select.getForUpdateTable() != null) {
			return "SELECT ... FOR locks rows";
		}
		List<WithItem<?>> with = select.getWithItemsList();
		if (with != null) {
			for (WithItem<?> item : with) {
				if (!(item.getParenthesedStatement() instanceof ParenthesedSelect inner)) {
					return "A WITH clause modifies data";
				}
				String p = check(inner.getSelect());
				if (p != null) {
					return p;
				}
			}
		}
		if (select instanceof PlainSelect plain && plain.getIntoTables() != null && !plain.getIntoTables().isEmpty()) {
			return "SELECT INTO creates a table";
		}
		if (select instanceof SetOperationList set) {
			for (Select part : set.getSelects()) {
				String p = check(part);
				if (p != null) {
					return p;
				}
			}
		}
		if (select instanceof ParenthesedSelect nested) {
			return check(nested.getSelect());
		}
		return null;
	}
}
