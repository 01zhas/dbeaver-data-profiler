package dev.dataprofiler;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Charts.Agg;
import dev.dataprofiler.core.Charts.Spec;
import dev.dataprofiler.core.Charts.Type;
import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.Temporal;
import dev.dataprofiler.db.QuerySafety;

class ChartsTest {
	private static final Object[] CITY = { "A", "B", "A", null, "B", "A" };
	private static final Object[] AMOUNT = { 10, 20, 30, 40, null, 50 };

	private static List<String> series(Charts.Data d) {
		return d.points().stream().map(p -> p.label() + "=" + (p.y() == null ? "null" : p.y().toPlainString())).toList();
	}

	private static Charts.Data build(Spec spec, Object[] x, Object[] y) {
		return Charts.build(spec, x, y, null, "x", "y", () -> false);
	}

	@Test
	void aggregationsByCategory() {
		Spec sum = Spec.of(Type.BAR, Agg.SUM, Kind.STRING);
		assertEquals(List.of("A=90", "B=20", "NULL=40"), series(build(sum, CITY, AMOUNT)));
		assertEquals(List.of("A=3", "B=2", "NULL=1"), series(build(Spec.of(Type.BAR, Agg.COUNT_ROWS, Kind.STRING), CITY, null)));
		assertEquals(List.of("A=3", "B=1", "NULL=1"), series(build(Spec.of(Type.BAR, Agg.COUNT, Kind.STRING), CITY, AMOUNT)));
		assertEquals(List.of("A=30", "B=20", "NULL=40"), series(build(Spec.of(Type.BAR, Agg.MEDIAN, Kind.STRING), CITY, AMOUNT)));
		assertEquals(List.of("A=30", "B=20", "NULL=40"), series(build(Spec.of(Type.BAR, Agg.AVG, Kind.STRING), CITY, AMOUNT)));
		var noNulls = sum.with(null, Charts.Sort.BY_Y_DESC, 0, false);
		var d = build(noNulls, CITY, AMOUNT);
		assertEquals(List.of("A=90", "B=20"), series(d));
		assertTrue(d.note().contains("1 rows with NULL X"));
	}

	@Test
	void topNSaysWhatIsMissing() {
		var d = build(Spec.of(Type.BAR, Agg.COUNT_ROWS, Kind.STRING).with(null, Charts.Sort.BY_Y_DESC, 2, true), CITY, null);
		assertEquals(List.of("A=3", "B=2"), series(d));
		assertTrue(d.note().contains("top 2 of 3"));
	}

	@Test
	void tooManyCategoriesShowTheLargestAndSaySo() {
		Object[] many = new Object[600];
		for (int i = 0; i < many.length; i++) {
			many[i] = "c" + (i % 550); // c0..c49 occur twice
		}
		var d = build(Spec.of(Type.BAR, Agg.COUNT_ROWS, Kind.STRING).with(null, Charts.Sort.BY_Y_DESC, 0, true), many, null);
		assertEquals(Charts.AUTO_TOP, d.points().size());
		assertTrue(d.note().contains("550 categories"), d.note());
	}

	@Test
	void tooManyScatterPointsAreSampledNotRefused() {
		Object[] v = new Object[25_000];
		for (int i = 0; i < v.length; i++) {
			v[i] = i;
		}
		var d = Charts.build(Spec.of(Type.SCATTER, Agg.NONE, Kind.NUMERIC), v, v, null, "x", "y", () -> false);
		assertEquals(20_000, d.points().size());
		assertTrue(d.note().contains("of 25,000"), d.note());
	}

	@Test
	void calendarBucketsStartOnMondayAndKeepWallClock() {
		Object[] when = { Timestamp.valueOf("2026-03-01 23:59:00"), Timestamp.valueOf("2026-03-02 00:00:00"),
				Timestamp.valueOf("2026-03-08 12:00:00"), Timestamp.valueOf("2026-04-01 00:00:00") };
		Spec spec = Spec.of(Type.LINE, Agg.COUNT_ROWS, Kind.TEMPORAL);
		assertEquals(List.of("2026-02-23=1", "2026-03-02=2", "2026-03-30=1"),
				series(build(spec.with(Temporal.Unit.WEEK, Charts.Sort.BY_X, 0, true), when, null)));
		assertEquals(List.of("2026-03=3", "2026-04=1"),
				series(build(spec.with(Temporal.Unit.MONTH, Charts.Sort.BY_X, 0, true), when, null)));
		assertEquals(List.of("2026-Q1=3", "2026-Q2=1"),
				series(build(spec.with(Temporal.Unit.QUARTER, Charts.Sort.BY_X, 0, true), when, null)));
	}

	@Test
	void histogramBinsKeepTheirRowsForDrillDown() {
		Object[] v = { 0, 1, 9, 10, null };
		var d = build(new Spec(Type.HISTOGRAM, Agg.COUNT_ROWS, Kind.NUMERIC, null, Charts.Sort.BY_X, 0, true, 500, 100, 2), v, null);
		assertEquals(2, d.points().size());
		assertArrayEquals(new int[] { 0, 1 }, d.points().get(0).rows()); // [0, 5)
		assertArrayEquals(new int[] { 2, 3 }, d.points().get(1).rows()); // [5, 10]
		assertTrue(d.note().contains("1 NULL"));
	}

	@Test
	void boxQuartiles() {
		var d = build(Spec.of(Type.BOX, Agg.NONE, Kind.OTHER), null, new Object[] { 1, 2, 3, 4, 5 });
		var b = d.boxes().get(0);
		assertEquals(1, b.min());
		assertEquals(2, b.q1());
		assertEquals(3, b.median());
		assertEquals(4, b.q3());
		assertEquals(5, b.max());
	}

	@Test
	void defaultsAndInvalidCombinations() {
		assertEquals(Type.LINE, Charts.recommend(Kind.TEMPORAL, Kind.NUMERIC));
		assertEquals(Type.BAR, Charts.recommend(Kind.STRING, Kind.NUMERIC));
		assertEquals(Type.SCATTER, Charts.recommend(Kind.NUMERIC, Kind.NUMERIC));
		assertEquals(Type.HISTOGRAM, Charts.recommend(Kind.NUMERIC, null));
		assertEquals(Type.BAR, Charts.recommend(Kind.STRING, null));
		assertNotNull(Charts.problem(Spec.of(Type.HISTOGRAM, Agg.COUNT_ROWS, Kind.STRING), null, false));
		assertNotNull(Charts.problem(Spec.of(Type.SCATTER, Agg.SUM, Kind.NUMERIC), Kind.NUMERIC, true));
		assertNotNull(Charts.problem(Spec.of(Type.BAR, Agg.SUM, Kind.STRING), Kind.STRING, true));
		assertNull(Charts.problem(Spec.of(Type.BAR, Agg.COUNT_DISTINCT, Kind.STRING), Kind.STRING, true));
	}

	@Test
	void onlyProvablySideEffectFreeSelectsMayRunAgain() {
		for (String ok : List.of("select 1", "SELECT a, b FROM t WHERE x > 1 ORDER BY a LIMIT 10;",
				"with c as (select * from t) select * from c join d on c.id = d.id", "select a from t union select a from u",
				"select ':not a parameter' as s, '?' from t -- trailing comment ?", "select lo_price, nextval_id from t", "select 'for update' as note from t")) {
			assertNull(QuerySafety.problem(ok), ok);
		}
		for (String bad : List.of("delete from t", "update t set a = 1", "insert into t values (1)", "drop table t",
				"select 1; delete from t", "select * from t for update", "select * into backup from t",
				"with d as (delete from t returning *) select * from d", "select nextval('s')", "select * from t where a = ?",
				"select * from t where a = :a", "select * from t where a = ${x}", "call proc()", "this is not sql", "",
				"select * from (select * from t for update) x", "select * from t where id in (select id from u for update)",
				"select * from t for share", "select * from t lock in share mode", "select * from t /*! for update */",
				"select \"nextval\"('s')", "select `get_lock`('a', 10)", "select pg_advisory_xact_lock(1)",
				"select pg_try_advisory_lock(1)", "select lo_unlink(1)", "select public.nextval('s')", "select @x := 1",
				"select 1 --1 into outfile '/tmp/x'", "select 'x\\' /*' into outfile '/tmp/x' -- */")) {
			assertNotNull(QuerySafety.problem(bad), bad);
		}
	}

	@Test
	void histogramCountsAgreeWithTheProfilerWhenBinEdgesAreRounded() {
		Object[] v = { new BigDecimal("0"), new BigDecimal("0.33333333333333"), new BigDecimal("1") };
		var d = build(new Spec(Type.HISTOGRAM, Agg.COUNT_ROWS, Kind.NUMERIC, null, Charts.Sort.BY_X, 0, true, 500, 100, 3), v, null);
		assertEquals(List.of("2", "0", "1"), d.points().stream().map(p -> p.y().toPlainString()).toList());
	}

	private static Charts.Pick pick(String[] names, Kind... kinds) {
		return Charts.autoPick(List.of(names), List.of(kinds));
	}

	@Test
	void autoPickPrefersTrendThenBreakdown() {
		var trend = pick(new String[] { "id", "created", "amount" }, Kind.NUMERIC, Kind.TEMPORAL, Kind.NUMERIC);
		assertEquals(1, trend.x());
		assertEquals(2, trend.y());
		var breakdown = pick(new String[] { "id", "customer", "amount" }, Kind.NUMERIC, Kind.STRING, Kind.NUMERIC);
		assertEquals(1, breakdown.x());
		assertEquals(2, breakdown.y());
		var count = pick(new String[] { "id", "status" }, Kind.NUMERIC, Kind.STRING);
		assertEquals(1, count.x());
		assertEquals(-1, count.y());
	}

	@Test
	void camelCaseIdentifiersAreNotMeasures() {
		var p = pick(new String[] { "InvoiceId", "CustomerId", "Total" }, Kind.NUMERIC, Kind.NUMERIC, Kind.NUMERIC);
		assertEquals(2, p.x());
		assertEquals(-1, p.y());
	}

	@Test
	void autoPickNumbersOnly() {
		var scatter = pick(new String[] { "user_id", "price", "qty" }, Kind.NUMERIC, Kind.NUMERIC, Kind.NUMERIC);
		assertEquals(1, scatter.x());
		assertEquals(2, scatter.y());
		var histogram = pick(new String[] { "price" }, Kind.NUMERIC);
		assertEquals(0, histogram.x());
		assertEquals(-1, histogram.y());
	}
}
