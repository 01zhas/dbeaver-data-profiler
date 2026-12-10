package dev.dataprofiler.core;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Exact numeric statistics: accumulation in BigDecimal, results rounded to 34 significant digits only when dividing. */
public final class Numeric {
	private static final MathContext MC = MathContext.DECIMAL128;
	private static final Metric[] PERCENTILES = { Metric.P25, Metric.MEDIAN, Metric.P75, Metric.P90, Metric.P95, Metric.P99 };
	private static final double[] FRACTIONS = { 0.25, 0.5, 0.75, 0.9, 0.95, 0.99 };

	private Numeric() {
	}

	static void run(Object[] values, Set<Metric> wanted, LocalEngine.Options options, Map<Metric, Result> out,
			BooleanSupplier cancelled, LocalEngine.Work work) {
		boolean percentiles = Arrays.stream(PERCENTILES).anyMatch(wanted::contains);
		boolean squares = wanted.contains(Metric.VAR_POP) || wanted.contains(Metric.VAR_SAMPLE)
				|| wanted.contains(Metric.STDDEV_POP) || wanted.contains(Metric.STDDEV_SAMPLE);
		boolean sums = squares || wanted.contains(Metric.SUM) || wanted.contains(Metric.AVG);
		boolean histogram = wanted.contains(Metric.HISTOGRAM);
		if (!percentiles && !sums && !histogram && !wanted.contains(Metric.MIN) && !wanted.contains(Metric.MAX)) {
			return;
		}
		work.numericPasses++;
		BigDecimal min = null, max = null, sum = BigDecimal.ZERO, sumSquares = BigDecimal.ZERO;
		long n = 0, nonFinite = 0;
		List<BigDecimal> kept = percentiles || histogram ? new ArrayList<>() : null;
		for (int r = 0; r < values.length; r++) {
			Cancel.check(r, cancelled);
			if (values[r] == null) {
				continue;
			}
			BigDecimal v = Values.decimal(values[r]);
			if (v == null) {
				nonFinite++;
				continue;
			}
			n++;
			if (min == null || v.compareTo(min) < 0) {
				min = v;
			}
			if (max == null || v.compareTo(max) > 0) {
				max = v;
			}
			if (sums) {
				sum = sum.add(v);
				if (squares) {
					sumSquares = sumSquares.add(v.multiply(v));
				}
			}
			if (kept != null) {
				kept.add(v);
			}
		}
		String note = nonFinite == 0 ? "" : "excludes " + nonFinite + " NaN/infinite/non-numeric values";
		Object none = "n/a";
		LocalEngine.put(wanted, out, Metric.MIN, n == 0 ? none : min, note);
		LocalEngine.put(wanted, out, Metric.MAX, n == 0 ? none : max, note);
		LocalEngine.put(wanted, out, Metric.SUM, n == 0 ? none : sum, note);
		LocalEngine.put(wanted, out, Metric.AVG, n == 0 ? none : trim(sum.divide(BigDecimal.valueOf(n), MC)), note);
		if (squares) {
			BigDecimal numerator = n == 0 ? BigDecimal.ZERO
					: sumSquares.multiply(BigDecimal.valueOf(n)).subtract(sum.multiply(sum));
			BigDecimal pop = n == 0 ? null : numerator.divide(BigDecimal.valueOf(n).pow(2), MC);
			BigDecimal sample = n < 2 ? null : numerator.divide(BigDecimal.valueOf(n).multiply(BigDecimal.valueOf(n - 1)), MC);
			LocalEngine.put(wanted, out, Metric.VAR_POP, pop == null ? none : trim(pop), note);
			LocalEngine.put(wanted, out, Metric.VAR_SAMPLE, sample == null ? none : trim(sample), note);
			LocalEngine.put(wanted, out, Metric.STDDEV_POP, pop == null ? none : trim(pop.sqrt(MC)), note);
			LocalEngine.put(wanted, out, Metric.STDDEV_SAMPLE, sample == null ? none : trim(sample.sqrt(MC)), note);
		}
		if (percentiles) {
			work.sorts++;
			BigDecimal[] sorted = LocalEngine.sorted(kept);
			for (int i = 0; i < PERCENTILES.length; i++) {
				LocalEngine.put(wanted, out, PERCENTILES[i], n == 0 ? none : percentile(sorted, FRACTIONS[i]), note);
			}
		}
		if (wanted.remove(Metric.HISTOGRAM)) {
			out.put(Metric.HISTOGRAM, Result.table(Metric.HISTOGRAM,
					Histogram.of(kept, options.bins()).stream().map(b -> new Result.Row(b.label(), b.count())).toList(), note));
		}
	}

	/** PERCENTILE_CONT: linear interpolation at position fraction * (n - 1) of the sorted values. */
	public static BigDecimal percentile(BigDecimal[] sorted, double fraction) {
		BigDecimal position = BigDecimal.valueOf(fraction).multiply(BigDecimal.valueOf(sorted.length - 1L));
		int low = position.setScale(0, RoundingMode.FLOOR).intValueExact();
		BigDecimal weight = position.subtract(BigDecimal.valueOf(low));
		if (weight.signum() == 0) {
			return sorted[low];
		}
		return trim(sorted[low].add(sorted[low + 1].subtract(sorted[low]).multiply(weight)));
	}

	/** Removes trailing zeros without switching to scientific notation. */
	static BigDecimal trim(BigDecimal v) {
		BigDecimal s = v.round(MC).stripTrailingZeros();
		return s.scale() < 0 ? s.setScale(0) : s;
	}
}
