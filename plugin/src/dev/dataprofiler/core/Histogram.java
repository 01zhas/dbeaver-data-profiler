package dev.dataprofiler.core;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Equal-width bins [low, high); the last bin also holds the maximum. */
public final class Histogram {
	public record Bin(BigDecimal low, BigDecimal high, long count) {
		public String label() {
			return Values.display(low) + " … " + Values.display(high);
		}
	}

	private Histogram() {
	}

	public static List<Bin> of(List<BigDecimal> values, int bins) {
		if (values.isEmpty()) {
			return List.of();
		}
		BigDecimal min = values.get(0), max = values.get(0);
		for (BigDecimal v : values) {
			min = min.min(v);
			max = max.max(v);
		}
		if (min.compareTo(max) == 0) {
			return List.of(new Bin(min, max, values.size()));
		}
		BigDecimal width = max.subtract(min).divide(BigDecimal.valueOf(bins), MathContext.DECIMAL128);
		long[] counts = new long[bins];
		for (BigDecimal v : values) {
			int i = v.subtract(min).divide(width, 0, RoundingMode.FLOOR).intValue();
			counts[Math.min(i, bins - 1)]++;
		}
		List<Bin> out = new ArrayList<>(bins);
		for (int i = 0; i < bins; i++) {
			BigDecimal low = Numeric.trim(min.add(width.multiply(BigDecimal.valueOf(i))).round(new MathContext(12)));
			BigDecimal high = i == bins - 1 ? max
					: Numeric.trim(min.add(width.multiply(BigDecimal.valueOf(i + 1L))).round(new MathContext(12)));
			out.add(new Bin(low, high, counts[i]));
		}
		return out;
	}
}
