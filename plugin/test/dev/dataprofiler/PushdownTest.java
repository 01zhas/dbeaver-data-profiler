package dev.dataprofiler;

import static dev.dataprofiler.core.Metric.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Charts.Agg;
import dev.dataprofiler.core.Charts.Spec;
import dev.dataprofiler.core.Charts.Type;
import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.LocalEngine;
import dev.dataprofiler.core.Metric;
import dev.dataprofiler.core.Metric.Target;
import dev.dataprofiler.core.Result;
import dev.dataprofiler.core.Temporal;
import dev.dataprofiler.db.DbCharts;
import dev.dataprofiler.db.DbPlanner;
import dev.dataprofiler.db.Dialect;

/**
 * The generated SQL against real databases. SQLite runs when SQLITE_JAR is on the class path;
 * PostgreSQL, MySQL and StarRocks run when PG_URL, MYSQL_URL or STARROCKS_URL point at a disposable server.
 */
class PushdownTest {

	private static Connection connect(Dialect d) {
		String url = switch (d) {
		case SQLITE -> "jdbc:sqlite::memory:";
		case POSTGRESQL -> System.getenv("PG_URL");
		case MYSQL -> System.getenv("MYSQL_URL");
		case STARROCKS -> System.getenv("STARROCKS_URL");
		};
		assumeTrue(url != null, "no server for " + d);
		try {
			return DriverManager.getConnection(url);
		} catch (Exception e) {
			assumeTrue(d != Dialect.SQLITE, "SQLite driver not on the class path");
			throw new AssertionError(e);
		}
	}

	/** Rows: cities A A B C C NULL, amounts 10 20 30 NULL 40 50, days spread over two months. */
	private static void load(Connection c, Dialect d) throws Exception {
		try (Statement s = c.createStatement()) {
			s.execute("DROP TABLE IF EXISTS dp_t");
			s.execute(d == Dialect.STARROCKS
					? "CREATE TABLE dp_t (id INT, city VARCHAR(20), amount INT, day_ DATE) DUPLICATE KEY(id) "
							+ "DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES ('replication_num' = '1')"
					: "CREATE TABLE dp_t (id INT, city VARCHAR(20), amount INT, day_ DATE)");
			s.execute("INSERT INTO dp_t VALUES (1,'A',10,'2026-03-02'),(2,'A',20,'2026-03-08'),(3,'B',30,'2026-03-09'),"
					+ "(4,'C',NULL,'2026-04-01'),(5,'C',40,'2026-04-02'),(6,NULL,50,'2026-04-30')");
		}
	}

	private static final class Recording implements DbPlanner.Runner {
		final Connection c;
		final List<String> queries = new ArrayList<>();

		Recording(Connection c) {
			this.c = c;
		}

		@Override
		public List<Object[]> query(String sql) throws Exception {
			queries.add(sql);
			try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
				List<Object[]> rows = new ArrayList<>();
				int n = r.getMetaData().getColumnCount();
				while (r.next()) {
					Object[] row = new Object[n];
					for (int i = 0; i < n; i++) {
						row[i] = r.getObject(i + 1);
					}
					rows.add(row);
				}
				return rows;
			}
		}
	}

	private static Map<Metric, Result> run(DbPlanner.Plan plan, Recording r) throws Exception {
		Map<Metric, Result> out = new LinkedHashMap<>(plan.unsupported());
		for (DbPlanner.Step step : plan.steps()) {
			out.putAll(step.run(r));
		}
		return out;
	}

	private static double num(Map<Metric, Result> r, Metric m) {
		return ((Number) r.get(m).value()).doubleValue();
	}

	@ParameterizedTest
	@EnumSource(Dialect.class)
	void columnProfileMatchesHandValues(Dialect d) throws Exception {
		try (Connection c = connect(d)) {
			load(c, d);
			Recording q = new Recording(c);
			var plan = DbPlanner.profile(d, "dp_t", Target.COLUMN, Kind.STRING, List.of(d.quote("city")),
					EnumSet.of(ROW_COUNT, NON_NULL, NULL_COUNT, DISTINCT, UNIQUE, DUPLICATE_ROWS, DUPLICATED_VALUES, MAX_LENGTH, EMPTY, BLANK),
					LocalEngine.Options.defaults());
			var r = run(plan, q);
			assertEquals(6, num(r, ROW_COUNT));
			assertEquals(5, num(r, NON_NULL));
			assertEquals(1, num(r, NULL_COUNT));
			assertEquals(3, num(r, DISTINCT));
			assertEquals(1, num(r, UNIQUE));
			assertEquals(2, num(r, DUPLICATE_ROWS));
			assertEquals(2, num(r, DUPLICATED_VALUES));
			assertEquals(1, num(r, MAX_LENGTH));
			assertEquals(0, num(r, EMPTY));
			assertEquals(0, num(r, BLANK));
			assertEquals(2, q.queries.size(), "one aggregate query and one GROUP BY: " + q.queries);
			var city = run(DbPlanner.profile(d, "dp_t", Target.COLUMN, Kind.STRING, List.of(d.quote("city")), EnumSet.of(CANDIDATE_KEY),
					LocalEngine.Options.defaults()), q);
			assertEquals("No", city.get(CANDIDATE_KEY).value());
			var id = run(DbPlanner.profile(d, "dp_t", Target.COLUMN, Kind.NUMERIC, List.of(d.quote("id")), EnumSet.of(CANDIDATE_KEY),
					LocalEngine.Options.defaults()), q);
			assertEquals("Yes", id.get(CANDIDATE_KEY).value());
		}
	}

	@ParameterizedTest
	@EnumSource(Dialect.class)
	void onlyRequestedMetricsAreQueried(Dialect d) throws Exception {
		try (Connection c = connect(d)) {
			load(c, d);
			Recording q = new Recording(c);
			var r = run(DbPlanner.profile(d, "dp_t", Target.COLUMN, Kind.NUMERIC, List.of(d.quote("amount")),
					EnumSet.of(ROW_COUNT, DISTINCT), LocalEngine.Options.defaults()), q);
			assertEquals(5, num(r, DISTINCT));
			assertEquals(1, q.queries.size());
			String sql = q.queries.get(0);
			assertFalse(sql.contains("SUM(") || sql.contains("MIN(") || sql.contains("GROUP BY"), sql);
		}
	}

	@ParameterizedTest
	@EnumSource(Dialect.class)
	void numericAndCompositeAndFullQuerySource(Dialect d) throws Exception {
		try (Connection c = connect(d)) {
			load(c, d);
			Recording q = new Recording(c);
			String source = DbPlanner.subQuery("select city, amount from dp_t where id <= 5 -- first five\n;");
			var n = run(DbPlanner.profile(d, source, Target.COLUMN, Kind.NUMERIC, List.of(d.quote("amount")),
					EnumSet.of(ROW_COUNT, SUM, MIN, MAX, AVG, MEDIAN, VAR_POP, TOP_VALUES, HISTOGRAM), LocalEngine.Options.defaults()), q);
			assertEquals(5, num(n, ROW_COUNT)); // the query's own filter is preserved
			assertEquals(100, num(n, SUM));
			assertEquals(10, num(n, MIN));
			assertEquals(40, num(n, MAX));
			assertEquals(25, num(n, AVG), 1e-9);
			assertEquals(4, n.get(HISTOGRAM).rows().stream().mapToLong(Result.Row::count).sum());
			assertEquals(4, n.get(TOP_VALUES).rows().size());
			if (d == Dialect.POSTGRESQL || d == Dialect.STARROCKS) {
				assertEquals(25, num(n, MEDIAN), 1e-9);
			} else {
				assertEquals(Result.Status.UNSUPPORTED, n.get(MEDIAN).status());
			}
			if (d != Dialect.SQLITE) {
				assertEquals(125, num(n, VAR_POP), 1e-9);
			} else {
				assertEquals(Result.Status.UNSUPPORTED, n.get(VAR_POP).status());
			}
			var key = run(DbPlanner.profile(d, "dp_t", Target.COMPOSITE, Kind.OTHER, List.of(d.quote("city"), d.quote("amount")),
					EnumSet.of(DISTINCT, CANDIDATE_KEY, NULL_COUNT), LocalEngine.Options.defaults()), q);
			assertEquals(6, num(key, DISTINCT));
			assertEquals(2, num(key, NULL_COUNT));
			assertEquals("No", key.get(CANDIDATE_KEY).value(), "unique but contains NULL");
		}
	}

	@ParameterizedTest
	@EnumSource(Dialect.class)
	void chartsAggregateInTheDatabase(Dialect d) throws Exception {
		try (Connection c = connect(d)) {
			load(c, d);
			Recording q = new Recording(c);
			var spec = Spec.of(Type.BAR, Agg.SUM, Kind.STRING).with(null, Charts.Sort.BY_Y_DESC, 0, false);
			var data = DbCharts.plan(d, "dp_t", spec, d.quote("city"), d.quote("amount"), null, "city", "amount", false).run(q);
			assertEquals(List.of("C=40", "A=30", "B=30"),
					data.points().stream().map(p -> p.label() + "=" + p.y().intValue()).toList());
			var weeks = DbCharts.plan(d, "dp_t",
					Spec.of(Type.LINE, Agg.COUNT_ROWS, Kind.TEMPORAL).with(Temporal.Unit.WEEK, Charts.Sort.BY_X, 0, true),
					d.quote("day_"), null, null, "day", null, false).run(q);
			if (d != Dialect.SQLITE || !weeks.points().isEmpty()) {
				assertEquals(List.of(2, 1, 2, 1), weeks.points().stream().map(p -> p.y().intValue()).toList(), q.queries.toString());
				assertTrue(weeks.points().get(0).label().startsWith("2026-03-02"), weeks.points().get(0).label());
			}
			var months = DbCharts.plan(d, "dp_t",
					Spec.of(Type.LINE, Agg.COUNT_ROWS, Kind.TEMPORAL).with(Temporal.Unit.QUARTER, Charts.Sort.BY_X, 0, true),
					d.quote("day_"), null, null, "day", null, false).run(q);
			assertEquals(List.of(3, 3), months.points().stream().map(p -> p.y().intValue()).toList(), q.queries.toString());
			var scatter = DbCharts.plan(d, "dp_t", Spec.of(Type.SCATTER, Agg.NONE, Kind.NUMERIC), d.quote("id"), d.quote("amount"), null,
					"id", "amount", false).run(q);
			assertEquals(5, scatter.points().size());
		}
	}

	/** Same data, same options: the database and the loaded rows must draw the same chart. */
	@ParameterizedTest
	@EnumSource(Dialect.class)
	void topNMatchesTheLocalChart(Dialect d) throws Exception {
		try (Connection c = connect(d)) {
			load(c, d);
			try (Statement s = c.createStatement()) {
				s.execute("INSERT INTO dp_t VALUES (7,'D',NULL,'2026-05-01'),(8,'E',5,'2026-05-01')");
			}
			Object[] city = { "A", "A", "B", "C", "C", null, "D", "E" };
			Object[] amount = { 10, 20, 30, null, 40, 50, null, 5 };
			for (var sort : Charts.Sort.values()) {
				var spec = Spec.of(Type.BAR, Agg.SUM, Kind.STRING).with(null, sort, 3, false);
				var db = DbCharts.plan(d, "dp_t", spec, d.quote("city"), d.quote("amount"), null, "city", "amount", false)
						.run(new Recording(c));
				var local = Charts.build(spec, city, amount, null, "city", "amount", () -> false);
				assertEquals(local.points().stream().map(p -> p.label()).toList(), db.points().stream().map(p -> p.label()).toList(),
						sort.name());
			}
		}
	}

	@Test
	void topNNeedsAnAggregation() {
		var spec = Spec.of(Type.BAR, Agg.NONE, Kind.STRING).with(null, Charts.Sort.BY_X, 3, true);
		assertNotNull(Charts.problem(spec, Kind.NUMERIC, true));
	}

	@Test
	void databaseScatterRefusesASeries() {
		var spec = Spec.of(Type.SCATTER, Agg.NONE, Kind.NUMERIC);
		assertThrows(Charts.Rejected.class,
				() -> DbCharts.plan(Dialect.POSTGRESQL, "t", spec, "x", "y", "s", "x", "y", false));
	}

	@Test
	void identifiersAreQuoted() {
		assertEquals("\"a\"\"b\"", Dialect.POSTGRESQL.quote("a\"b"));
		assertEquals("`a``b`", Dialect.MYSQL.quote("a`b"));
	}
}
