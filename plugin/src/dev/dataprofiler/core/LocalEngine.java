package dev.dataprofiler.core;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import dev.dataprofiler.core.Metric.Target;

/**
 * Computes only the requested metrics over values already in memory. Passes over the data are shared:
 * a frequency structure is built only for uniqueness metrics, values are sorted only for percentiles,
 * and nothing is read at all when the row count answers the request.
 */
public final class LocalEngine {
	public static final int DEFAULT_DISTINCT_LIMIT = 5_000_000;
	public static final int DEFAULT_TOP_N = 10;
	public static final int DEFAULT_BINS = 20;
	private static final MathContext MC = MathContext.DECIMAL128;

	/** How many data passes of each sort the last run made; lets tests prove that unasked work is not done. */
	public static final class Work {
		public int scans, frequencyBuilds, sorts, numericPasses;
	}

	public record Options(int distinctLimit, int topN, int bins) {
		public static Options defaults() {
			return new Options(DEFAULT_DISTINCT_LIMIT, DEFAULT_TOP_N, DEFAULT_BINS);
		}
	}

	private LocalEngine() {
	}

	/**
	 * @param rows    row count of the scope (known without reading values)
	 * @param columns values of the analysed columns only: one array per column
	 * @param kind    type of the single analysed column (ignored for datasets and composite keys)
	 */
	public static Map<Metric, Result> run(Target target, Kind kind, int rows, Object[][] columns, Set<Metric> metrics,
			Options options, BooleanSupplier cancelled, Work work) {
		Map<Metric, Result> out = new LinkedHashMap<>();
		Set<Metric> wanted = metrics.isEmpty() ? EnumSet.noneOf(Metric.class) : EnumSet.copyOf(metrics);
		wanted.removeIf(m -> {
			if (!m.applies(target, kind)) {
				out.put(m, Result.unsupported(m, "Not applicable to this target or type"));
				return true;
			}
			return false;
		});
		if (wanted.remove(Metric.ROW_COUNT)) {
			out.put(Metric.ROW_COUNT, Result.of(Metric.ROW_COUNT, (long) rows));
		}
		if (wanted.remove(Metric.COLUMN_COUNT)) {
			out.put(Metric.COLUMN_COUNT, Result.of(Metric.COLUMN_COUNT, (long) columns.length));
		}
		if (wanted.isEmpty()) {
			return out; // no value was touched
		}
		long unavailable = 0;
		for (Object[] column : columns) {
			for (Object v : column) {
				if (v == Values.UNAVAILABLE) {
					unavailable++;
				}
			}
		}
		if (unavailable > 0) {
			for (Metric m : wanted) {
				out.put(m, Result.unsupported(m, unavailable + " values are not loaded (large objects); load them or use database mode"));
			}
			return out;
		}
		nulls(target, rows, columns, wanted, out, cancelled, work);
		uniqueness(target, rows, columns, wanted, options, out, cancelled, work);
		if (target == Target.COLUMN && !wanted.isEmpty()) {
			Object[] values = columns[0];
			switch (kind) {
			case NUMERIC -> Numeric.run(values, wanted, options, out, cancelled, work);
			case STRING -> strings(values, wanted, out, cancelled, work);
			case TEMPORAL -> temporal(values, wanted, options, out, cancelled, work);
			case BOOLEAN -> booleans(values, wanted, out, cancelled, work);
			default -> {
			}
			}
		}
		for (Metric m : wanted) {
			out.putIfAbsent(m, Result.unsupported(m, "Not supported for these values"));
		}
		return out;
	}

	private static void nulls(Target target, int rows, Object[][] columns, Set<Metric> wanted, Map<Metric, Result> out,
			BooleanSupplier cancelled, Work work) {
		boolean needed = wanted.contains(Metric.NULL_COUNT) || wanted.contains(Metric.NON_NULL)
				|| wanted.contains(Metric.NULL_RATIO) || wanted.contains(Metric.COMPLETENESS)
				|| wanted.contains(Metric.CANDIDATE_KEY);
		if (!needed) {
			return;
		}
		work.scans++;
		long nulls = 0;
		for (int r = 0; r < rows; r++) {
			Cancel.check(r, cancelled);
			for (Object[] column : columns) {
				if (column[r] == null) {
					nulls++;
					if (target == Target.COMPOSITE) {
						break; // count rows with any NULL part, once
					}
				}
			}
		}
		if (wanted.remove(Metric.NULL_COUNT)) {
			out.put(Metric.NULL_COUNT, Result.of(Metric.NULL_COUNT, nulls));
		}
		if (wanted.remove(Metric.NON_NULL)) {
			out.put(Metric.NON_NULL, Result.of(Metric.NON_NULL, rows - nulls));
		}
		if (wanted.remove(Metric.NULL_RATIO)) {
			out.put(Metric.NULL_RATIO, ratio(Metric.NULL_RATIO, nulls, rows));
		}
		if (wanted.remove(Metric.COMPLETENESS)) {
			out.put(Metric.COMPLETENESS, ratio(Metric.COMPLETENESS, rows - nulls, rows));
		}
		if (wanted.contains(Metric.CANDIDATE_KEY) && (nulls > 0 || rows == 0)) {
			wanted.remove(Metric.CANDIDATE_KEY);
			out.put(Metric.CANDIDATE_KEY, Result.of(Metric.CANDIDATE_KEY, "No", rows == 0 ? "no rows" : "contains NULL"));
		}
	}

	static Result ratio(Metric m, long part, long whole) {
		return whole == 0 ? Result.of(m, "n/a", "no rows")
				: Result.of(m, BigDecimal.valueOf(part).divide(BigDecimal.valueOf(whole), 6, java.math.RoundingMode.HALF_UP));
	}

	private static void uniqueness(Target target, int rows, Object[][] columns, Set<Metric> wanted, Options options,
			Map<Metric, Result> out, BooleanSupplier cancelled, Work work) {
		boolean counts = wanted.contains(Metric.UNIQUE) || wanted.contains(Metric.DUPLICATED_VALUES)
				|| wanted.contains(Metric.TOP_VALUES);
		boolean needed = counts || wanted.contains(Metric.DISTINCT) || wanted.contains(Metric.DISTINCT_RATIO)
				|| wanted.contains(Metric.DUPLICATE_ROWS) || wanted.contains(Metric.CANDIDATE_KEY);
		if (!needed) {
			return;
		}
		Frequency.Counts f;
		try {
			work.frequencyBuilds++;
			f = Frequency.count(columns, target == Target.COLUMN, counts, options.distinctLimit(), cancelled);
		} catch (Frequency.LimitExceeded e) {
			for (Metric m : List.of(Metric.UNIQUE, Metric.DUPLICATED_VALUES, Metric.TOP_VALUES, Metric.DISTINCT,
					Metric.DISTINCT_RATIO, Metric.DUPLICATE_ROWS, Metric.CANDIDATE_KEY)) {
				if (wanted.remove(m)) {
					out.put(m, Result.failed(m, e.getMessage()));
				}
			}
			return;
		}
		if (wanted.remove(Metric.DISTINCT)) {
			out.put(Metric.DISTINCT, Result.of(Metric.DISTINCT, f.distinct()));
		}
		if (wanted.remove(Metric.DISTINCT_RATIO)) {
			out.put(Metric.DISTINCT_RATIO, ratio(Metric.DISTINCT_RATIO, f.distinct(), f.participating()));
		}
		if (wanted.remove(Metric.DUPLICATE_ROWS)) {
			out.put(Metric.DUPLICATE_ROWS, Result.of(Metric.DUPLICATE_ROWS, f.participating() - f.distinct()));
		}
		if (wanted.remove(Metric.UNIQUE)) {
			out.put(Metric.UNIQUE, Result.of(Metric.UNIQUE, f.unique()));
		}
		if (wanted.remove(Metric.DUPLICATED_VALUES)) {
			out.put(Metric.DUPLICATED_VALUES, Result.of(Metric.DUPLICATED_VALUES, f.duplicated()));
		}
		if (wanted.remove(Metric.CANDIDATE_KEY)) {
			out.put(Metric.CANDIDATE_KEY, Result.of(Metric.CANDIDATE_KEY, f.participating() == f.distinct() ? "Yes" : "No",
					f.participating() == f.distinct() ? "" : "has duplicates"));
		}
		if (wanted.remove(Metric.TOP_VALUES)) {
			out.put(Metric.TOP_VALUES, Result.table(Metric.TOP_VALUES, f.top(options.topN()),
					f.distinct() > options.topN() ? "top " + options.topN() + " of " + f.distinct() + " values" : ""));
		}
	}

	private static void strings(Object[] values, Set<Metric> wanted, Map<Metric, Result> out, BooleanSupplier cancelled,
			Work work) {
		work.scans++;
		long empty = 0, blank = 0, count = 0, total = 0;
		int minLen = Integer.MAX_VALUE, maxLen = 0;
		String min = null, max = null;
		boolean order = wanted.contains(Metric.MIN) || wanted.contains(Metric.MAX);
		for (int r = 0; r < values.length; r++) {
			Cancel.check(r, cancelled);
			if (values[r] == null) {
				continue;
			}
			String s = values[r].toString();
			count++;
			if (s.isEmpty()) {
				empty++;
			} else if (s.isBlank()) {
				blank++;
			}
			int len = s.codePointCount(0, s.length());
			total += len;
			minLen = Math.min(minLen, len);
			maxLen = Math.max(maxLen, len);
			if (order) {
				if (min == null || s.compareTo(min) < 0) {
					min = s;
				}
				if (max == null || s.compareTo(max) > 0) {
					max = s;
				}
			}
		}
		String binary = "binary string order; database collation may differ";
		put(wanted, out, Metric.EMPTY, empty, "");
		put(wanted, out, Metric.BLANK, blank, "");
		put(wanted, out, Metric.MIN, count == 0 ? "n/a" : min, binary);
		put(wanted, out, Metric.MAX, count == 0 ? "n/a" : max, binary);
		put(wanted, out, Metric.MIN_LENGTH, count == 0 ? "n/a" : (Object) (long) minLen, "");
		put(wanted, out, Metric.MAX_LENGTH, count == 0 ? "n/a" : (Object) (long) maxLen, "");
		put(wanted, out, Metric.AVG_LENGTH,
				count == 0 ? "n/a" : BigDecimal.valueOf(total).divide(BigDecimal.valueOf(count), MC).round(new MathContext(10)), "");
	}

	@SuppressWarnings("unchecked")
	private static void temporal(Object[] values, Set<Metric> wanted, Options options, Map<Metric, Result> out,
			BooleanSupplier cancelled, Work work) {
		work.scans++;
		Comparable<Object> min = null, max = null;
		for (int r = 0; r < values.length; r++) {
			Cancel.check(r, cancelled);
			if (values[r] instanceof Comparable<?> c) {
				if (min == null || min.compareTo(c) > 0) {
					min = (Comparable<Object>) c;
				}
				if (max == null || max.compareTo(c) < 0) {
					max = (Comparable<Object>) c;
				}
			}
		}
		put(wanted, out, Metric.MIN, min == null ? "n/a" : min, "");
		put(wanted, out, Metric.MAX, max == null ? "n/a" : max, "");
		if (wanted.remove(Metric.HISTOGRAM)) {
			out.put(Metric.HISTOGRAM, Temporal.distribution(values, cancelled));
		}
	}

	private static void booleans(Object[] values, Set<Metric> wanted, Map<Metric, Result> out, BooleanSupplier cancelled,
			Work work) {
		if (!wanted.contains(Metric.TRUE_COUNT) && !wanted.contains(Metric.FALSE_COUNT)) {
			return;
		}
		work.scans++;
		long t = 0, f = 0;
		for (int r = 0; r < values.length; r++) {
			Cancel.check(r, cancelled);
			Object v = values[r];
			if (v instanceof Boolean b) {
				if (b) {
					t++;
				} else {
					f++;
				}
			} else if (v instanceof Number n) {
				if (n.intValue() != 0) {
					t++;
				} else {
					f++;
				}
			}
		}
		put(wanted, out, Metric.TRUE_COUNT, t, "");
		put(wanted, out, Metric.FALSE_COUNT, f, "");
	}

	static void put(Set<Metric> wanted, Map<Metric, Result> out, Metric m, Object value, String note) {
		if (wanted.remove(m)) {
			out.put(m, Result.of(m, value, note));
		}
	}

	/** Sorted copy; used by percentiles only. */
	static BigDecimal[] sorted(List<BigDecimal> values) {
		BigDecimal[] a = values.toArray(BigDecimal[]::new);
		Arrays.sort(a);
		return a;
	}
}
