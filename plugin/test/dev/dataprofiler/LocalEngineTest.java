package dev.dataprofiler;

import static dev.dataprofiler.core.Metric.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

import org.junit.jupiter.api.Test;

import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.LocalEngine;
import dev.dataprofiler.core.Metric;
import dev.dataprofiler.core.Metric.Target;
import dev.dataprofiler.core.Result;
import dev.dataprofiler.core.Values;

/** Expected values below are worked out by hand, not by the code under test. */
class LocalEngineTest {
	private final LocalEngine.Work work = new LocalEngine.Work();

	private Map<Metric, Result> column(Kind kind, Object[] values, Metric... metrics) {
		return LocalEngine.run(Target.COLUMN, kind, values.length, new Object[][] { values }, EnumSet.copyOf(Arrays.asList(metrics)),
				LocalEngine.Options.defaults(), () -> false, work);
	}

	private static String v(Map<Metric, Result> r, Metric m) {
		return r.get(m).display();
	}

	@Test
	void equalNumbersOfDifferentTypesCountOnce() {
		Object[] values = { 9223372036854775807L, new BigDecimal("9223372036854775807"), 0.1f, 0.1d, new BigDecimal("0.10") };
		assertEquals("2", v(column(Kind.NUMERIC, values, DISTINCT), DISTINCT));
	}

	@Test
	void duplicateSemantics_AABCC() {
		var r = column(Kind.STRING, new Object[] { "A", "A", "B", "C", "C" }, ROW_COUNT, DISTINCT, UNIQUE, DUPLICATE_ROWS,
				DUPLICATED_VALUES);
		assertEquals("5", v(r, ROW_COUNT));
		assertEquals("3", v(r, DISTINCT));
		assertEquals("1", v(r, UNIQUE));
		assertEquals("2", v(r, DUPLICATE_ROWS));
		assertEquals("2", v(r, DUPLICATED_VALUES));
	}

	@Test
	void singleColumnCandidateKeyNeedsUniqueAndNoNull() {
		assertEquals("Yes", v(column(Kind.NUMERIC, new Object[] { 1, 2, 3 }, CANDIDATE_KEY), CANDIDATE_KEY));
		assertEquals("No", v(column(Kind.NUMERIC, new Object[] { 1, 2, null }, CANDIDATE_KEY), CANDIDATE_KEY));
		assertEquals("No", v(column(Kind.NUMERIC, new Object[] { 1, 1 }, CANDIDATE_KEY), CANDIDATE_KEY));
		assertEquals("No", v(column(Kind.NUMERIC, new Object[0], CANDIDATE_KEY), CANDIDATE_KEY));
	}

	@Test
	void nullEmptyAndBlankAreDifferent() {
		var r = column(Kind.STRING, new Object[] { null, "", "  ", "\t\n", "x", null }, ROW_COUNT, NON_NULL, NULL_COUNT,
				NULL_RATIO, COMPLETENESS, EMPTY, BLANK, DISTINCT);
		assertEquals("6", v(r, ROW_COUNT));
		assertEquals("4", v(r, NON_NULL));
		assertEquals("2", v(r, NULL_COUNT));
		assertEquals("0.333333", v(r, NULL_RATIO));
		assertEquals("0.666667", v(r, COMPLETENESS));
		assertEquals("1", v(r, EMPTY));
		assertEquals("2", v(r, BLANK));
		assertEquals("4", v(r, DISTINCT), "NULL is not a distinct column value");
	}

	@Test
	void numericStatisticsAgainstHandValues() {
		// 2, 4, 4, 4, 5, 5, 7, 9: sum 40, mean 5, population variance 4, sample variance 32/7
		Object[] data = { 2, 4, 4, 4, 5, 5, 7, 9, null };
		var r = column(Kind.NUMERIC, data, MIN, MAX, SUM, AVG, VAR_POP, STDDEV_POP, VAR_SAMPLE, P25, MEDIAN, P75, P90);
		assertEquals("2", v(r, MIN));
		assertEquals("9", v(r, MAX));
		assertEquals("40", v(r, SUM));
		assertEquals("5", v(r, AVG));
		assertEquals("4", v(r, VAR_POP));
		assertEquals("2", v(r, STDDEV_POP));
		assertTrue(v(r, VAR_SAMPLE).startsWith("4.571428571428571428"));
		assertEquals("4", v(r, P25)); // position 1.75 between 4 and 4
		assertEquals("4.5", v(r, MEDIAN));
		assertEquals("5.5", v(r, P75)); // position 5.25: 5 + 0.25 * 2
		assertEquals("7.6", v(r, P90)); // position 6.3: 7 + 0.3 * 2
	}

	@Test
	void largeIntegersAndPreciseDecimalsStayExact() {
		var r = column(Kind.NUMERIC, new Object[] { Long.MAX_VALUE, Long.MAX_VALUE, new BigDecimal("0.000000000000000001") }, SUM);
		assertEquals("18446744073709551614.000000000000000001", v(r, SUM));
		var d = column(Kind.NUMERIC, new Object[] { 9007199254740993L, 9007199254740992L }, DISTINCT);
		assertEquals("2", v(d, DISTINCT), "would collapse if compared as double");
	}

	@Test
	void numericEqualityAcrossTypes() {
		var r = column(Kind.NUMERIC, new Object[] { 1, 1L, 1.0, new BigDecimal("1.00"), -0.0, 0, Double.NaN, Double.NaN }, DISTINCT);
		assertEquals("3", v(r, DISTINCT)); // 1, 0, NaN
	}

	@Test
	void nonFiniteValuesAreReportedNotHidden() {
		var r = column(Kind.NUMERIC, new Object[] { 1.0, Double.NaN, Double.POSITIVE_INFINITY, 3.0 }, AVG);
		assertEquals("2", v(r, AVG));
		assertTrue(r.get(AVG).note().contains("excludes 2"));
	}

	@Test
	void emptyAndAllNullData() {
		var empty = column(Kind.NUMERIC, new Object[0], ROW_COUNT, SUM, MEDIAN, NULL_RATIO, DISTINCT);
		assertEquals("0", v(empty, ROW_COUNT));
		assertEquals("n/a", v(empty, SUM));
		assertEquals("n/a", v(empty, MEDIAN));
		assertEquals("n/a", v(empty, NULL_RATIO));
		assertEquals("0", v(empty, DISTINCT));
		var nulls = column(Kind.NUMERIC, new Object[] { null, null }, AVG, DISTINCT, NULL_COUNT, VAR_SAMPLE);
		assertEquals("n/a", v(nulls, AVG));
		assertEquals("0", v(nulls, DISTINCT));
		assertEquals("2", v(nulls, NULL_COUNT));
		assertEquals("n/a", v(column(Kind.NUMERIC, new Object[] { 5 }, VAR_SAMPLE), VAR_SAMPLE));
	}

	@Test
	void unicodeLengthsCountCodePoints() {
		var r = column(Kind.STRING, new Object[] { "ә", "𝔘𝔫", "abc" }, MIN_LENGTH, MAX_LENGTH, AVG_LENGTH);
		assertEquals("1", v(r, MIN_LENGTH));
		assertEquals("3", v(r, MAX_LENGTH));
		assertEquals("2", v(r, AVG_LENGTH));
	}

	@Test
	void compositeKeyTreatsNullAsValueAndCountsNullRows() {
		Object[] a = { 1, 1, 1, 2, null, null };
		Object[] b = { "x", "x", "y", "x", "x", "x" };
		var r = LocalEngine.run(Target.COMPOSITE, Kind.OTHER, 6, new Object[][] { a, b },
				EnumSet.of(DISTINCT, UNIQUE, DUPLICATE_ROWS, DUPLICATED_VALUES, NULL_COUNT, CANDIDATE_KEY), LocalEngine.Options.defaults(),
				() -> false, work);
		assertEquals("4", v(r, DISTINCT)); // (1,x) (1,y) (2,x) (null,x)
		assertEquals("2", v(r, UNIQUE));
		assertEquals("2", v(r, DUPLICATE_ROWS));
		assertEquals("2", v(r, DUPLICATED_VALUES));
		assertEquals("2", v(r, NULL_COUNT));
		assertEquals("No", v(r, CANDIDATE_KEY));
	}

	@Test
	void datasetDuplicateRowsAndNullCells() {
		var r = LocalEngine.run(Target.DATASET, Kind.OTHER, 3, new Object[][] { { 1, 1, null }, { null, null, null } },
				EnumSet.of(ROW_COUNT, COLUMN_COUNT, NULL_COUNT, DISTINCT, DUPLICATE_ROWS), LocalEngine.Options.defaults(), () -> false, work);
		assertEquals("3", v(r, ROW_COUNT));
		assertEquals("2", v(r, COLUMN_COUNT));
		assertEquals("4", v(r, NULL_COUNT));
		assertEquals("2", v(r, DISTINCT));
		assertEquals("1", v(r, DUPLICATE_ROWS));
	}

	@Test
	void topValuesAreOrderedByCountThenValue() {
		var r = column(Kind.STRING, new Object[] { "b", "a", "c", "c", "a", "d" }, TOP_VALUES);
		assertEquals(List.of(new Result.Row("a", 2), new Result.Row("c", 2), new Result.Row("b", 1), new Result.Row("d", 1)),
				r.get(TOP_VALUES).rows());
	}

	@Test
	void histogramBinsCoverEveryValueOnce() {
		Object[] data = new Object[101];
		for (int i = 0; i <= 100; i++) {
			data[i] = i;
		}
		var rows = column(Kind.NUMERIC, data, HISTOGRAM).get(HISTOGRAM).rows();
		assertEquals(20, rows.size());
		assertEquals(101, rows.stream().mapToLong(Result.Row::count).sum());
		assertEquals(5, rows.get(0).count()); // [0, 5)
		assertEquals(6, rows.get(19).count()); // [95, 100]
	}

	// -------------------------------------------------------------- execution contracts

	@Test
	void rowCountAloneReadsNoValues() {
		Object[][] columns = { null }; // touching the data would throw
		var r = LocalEngine.run(Target.COLUMN, Kind.STRING, 2000, columns, EnumSet.of(ROW_COUNT), LocalEngine.Options.defaults(),
				() -> false, work);
		assertEquals("2000", v(r, ROW_COUNT));
		assertEquals(0, work.scans + work.frequencyBuilds + work.sorts + work.numericPasses);
	}

	@Test
	void countAndDistinctBuildNoSortAndNoStatistics() {
		var r = column(Kind.NUMERIC, new Object[] { 3, 1, 3 }, ROW_COUNT, DISTINCT);
		assertEquals(Set.of(ROW_COUNT, DISTINCT), r.keySet());
		assertEquals(1, work.frequencyBuilds);
		assertEquals(0, work.scans);
		assertEquals(0, work.sorts);
		assertEquals(0, work.numericPasses);
	}

	@Test
	void sortingHappensOnlyForPercentiles() {
		column(Kind.NUMERIC, new Object[] { 3, 1, 2 }, MIN, MAX, SUM, AVG, VAR_POP);
		assertEquals(0, work.sorts);
		column(Kind.NUMERIC, new Object[] { 3, 1, 2 }, MEDIAN);
		assertEquals(1, work.sorts);
	}

	@Test
	void unloadedValuesAreNotTreatedAsNull() {
		var r = column(Kind.STRING, new Object[] { "a", Values.UNAVAILABLE, null }, ROW_COUNT, NULL_COUNT);
		assertEquals("3", v(r, ROW_COUNT));
		assertEquals(Result.Status.UNSUPPORTED, r.get(NULL_COUNT).status());
	}

	@Test
	void distinctLimitFailsInsteadOfApproximating() {
		var r = LocalEngine.run(Target.COLUMN, Kind.NUMERIC, 100, new Object[][] { numbers(100) }, EnumSet.of(DISTINCT, SUM),
				new LocalEngine.Options(10, 10, 20), () -> false, work);
		assertEquals(Result.Status.FAILED, r.get(DISTINCT).status());
		assertEquals("4950", v(r, SUM), "other metrics still complete");
	}

	@Test
	void cancellationThrowsInsteadOfReturningPartialValues() {
		assertThrows(CancellationException.class, () -> LocalEngine.run(Target.COLUMN, Kind.NUMERIC, 100_000,
				new Object[][] { numbers(100_000) }, EnumSet.of(DISTINCT), LocalEngine.Options.defaults(), () -> true, work));
	}

	@Test
	void inapplicableMetricsDoNotFailTheRun() {
		var r = column(Kind.STRING, new Object[] { "a" }, ROW_COUNT, SUM);
		assertEquals(Result.Status.UNSUPPORTED, r.get(SUM).status());
		assertEquals("1", v(r, ROW_COUNT));
	}

	@Test
	void addingAMetricComputesOnlyThatMetric() {
		var cache = new dev.dataprofiler.core.ResultCache(10);
		var asked = new java.util.ArrayList<Set<Metric>>();
		java.util.function.Function<Set<Metric>, Map<Metric, Result>> compute = missing -> {
			asked.add(missing);
			return column(Kind.NUMERIC, new Object[] { 1, 1 }, missing.toArray(Metric[]::new));
		};
		cache.fill("rev1", EnumSet.of(DISTINCT), compute);
		var r = cache.fill("rev1", EnumSet.of(DISTINCT, SUM), compute);
		assertEquals(List.of(Set.of(DISTINCT), Set.of(SUM)), asked);
		assertEquals(Result.Status.CACHED, r.get(DISTINCT).status());
		cache.fill("rev2", EnumSet.of(DISTINCT), compute);
		assertEquals(3, asked.size(), "a new revision is not answered from the cache");
		var tiny = new dev.dataprofiler.core.ResultCache(1);
		tiny.put("a", Result.of(SUM, 1));
		tiny.put("b", Result.of(SUM, 1));
		tiny.put("c", Result.failed(SUM, "x"));
		assertEquals(1, tiny.size());
	}

	@Test
	void textDatesFromSqliteAreRecognised() {
		var r = column(Kind.TEMPORAL, new Object[] { "2026-03-02", "2026-03-02 10:30:00", "garbage" }, HISTOGRAM);
		assertEquals(2, r.get(HISTOGRAM).rows().stream().mapToLong(Result.Row::count).sum());
		assertTrue(r.get(HISTOGRAM).note().contains("1 values are not dates"));
	}

	private static Object[] numbers(int n) {
		Object[] a = new Object[n];
		for (int i = 0; i < n; i++) {
			a[i] = i;
		}
		return a;
	}

	@Test
	void textTimestampsWithZoneAreDatesToo() {
		Object[] v = { "2026-01-15T10:00:00Z", "2026-01-15 11:30:00+02:00", "2026-01-16T00:00:00.123Z", "not a date" };
		var r = column(Kind.TEMPORAL, v, HISTOGRAM);
		assertEquals(3, r.get(HISTOGRAM).rows().size()); // hours 10:00, 11:00 and the next day 00:00
		assertTrue(r.get(HISTOGRAM).note().contains("1 values are not dates"), r.get(HISTOGRAM).note());
	}
}
