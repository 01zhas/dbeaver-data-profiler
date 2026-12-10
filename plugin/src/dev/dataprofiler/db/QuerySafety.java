package dev.dataprofiler.db;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
	/** Name prefixes of functions that write, lock, signal or reach outside the database. */
	private static final List<String> SIDE_EFFECT_FUNCTIONS = List.of("nextval", "setval", "set_config", "pg_terminate_", "pg_cancel_",
			"pg_reload_", "pg_rotate_", "pg_switch_", "pg_promote", "pg_notify", "pg_create_", "pg_drop_", "pg_logical_", "pg_replication_",
			"pg_stat_reset", "pg_advisory_", "pg_try_advisory_", "pg_wal_replay_", "pg_backup_", "pg_start_backup", "pg_stop_backup",
			"lo_", "dblink", "get_lock", "release_lock", "release_all_locks", "load_file", "load_extension", "sys_exec", "sys_eval");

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
		// MySQL runs the text of /*! ... */ comments, and reads backslashes in strings differently from the parser.
		if (sql.contains("/*!") || sql.contains("/*M!")) {
			return "The query has an executable comment";
		}
		if (sql.contains("\\'")) {
			return "The query has a backslash-escaped quote, which databases read differently";
		}
		if (sql.toLowerCase(Locale.ROOT).matches("(?s).*\\binto\\s+(outfile|dumpfile)\\b.*")) {
			return "The query writes a file";
		}
		ExecutorService executor = null;
		try {
			CCJSqlParserTokenManager tokens = new CCJSqlParserTokenManager(new SimpleCharStream(new StringProvider(sql)));
			String previous = "", name = "";
			for (Token t = tokens.getNextToken(); t.kind != 0; t = tokens.getNextToken()) {
				String image = t.image.toLowerCase(Locale.ROOT);
				if (image.equals("?") || image.equals(":")) {
					return "The query has parameters";
				}
				if (image.equals(":=")) {
					return "The query assigns a variable";
				}
				for (String word : image.split("\\s+")) { // the lexer joins some keyword pairs into one token
					if (previous.equals("for") && (word.equals("update") || word.equals("share") || word.equals("no") || word.equals("key"))
							|| previous.equals("lock") && word.equals("in")) {
						return "SELECT ... FOR locks rows";
					}
					previous = word;
				}
				if (image.equals("(")) {
					String function = side(name);
					if (function != null) {
						return "The query calls " + function + ", which can have side effects";
					}
				}
				name = image;
			}
			executor = Executors.newSingleThreadExecutor(); // the parser's own is not shut down when parsing fails
			Statements statements = CCJSqlParserUtil.parseStatements(sql, executor, null);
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
		} finally {
			if (executor != null) {
				executor.shutdownNow();
			}
		}
	}

	/** The unqualified, unquoted function name if it is one that can change something. */
	private static String side(String token) {
		String name = token.replaceAll("[\"`\\[\\]]", "");
		name = name.substring(name.lastIndexOf('.') + 1);
		return SIDE_EFFECT_FUNCTIONS.stream().anyMatch(name::startsWith) ? name : null;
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
