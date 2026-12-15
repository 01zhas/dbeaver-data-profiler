package dev.dataprofiler.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** The fixed, zero-setup per-column summary: what is shown for every column without any choice. */
public final class Summary {
	/** Metrics behind one summary row. Types they do not apply to are left blank by the engine. */
	public static final Set<Metric> METRICS = EnumSet.of(Metric.NULL_COUNT, Metric.NULL_RATIO, Metric.DISTINCT, Metric.MIN, Metric.MAX,
			Metric.AVG, Metric.TOP_VALUES);

	/** Display cells of one column; {@code note} is a short plain-language finding or empty. */
	public record Row(String column, String type, String nulls, String distinct, String min, String max, String mean, String top,
			String note) {
	}

	private Summary() {
	}

	public static Row row(String name, Kind kind, int rows, Map<Metric, Result> r) {
		long nulls = number(r.get(Metric.NULL_COUNT));
		long distinct = number(r.get(Metric.DISTINCT));
		return new Row(name, type(kind), percent(r.get(Metric.NULL_RATIO)), text(r.get(Metric.DISTINCT)), clip(text(r.get(Metric.MIN)), 24),
				clip(text(r.get(Metric.MAX)), 24), mean(r.get(Metric.AVG)), top(r.get(Metric.TOP_VALUES)), note(rows, nulls, distinct));
	}

	public static String type(Kind kind) {
		return switch (kind) {
		case NUMERIC -> "number";
		case STRING -> "text";
		case TEMPORAL -> "date/time";
		case BOOLEAN -> "yes/no";
		case OTHER -> "other";
		};
	}

	/** Plain-language findings; nothing is said about a clean column. */
	static String note(int rows, long nulls, long distinct) {
		if (rows == 0 || nulls < 0 || distinct < 0) {
			return "";
		}
		if (nulls == rows) {
			return "all NULL";
		}
		if (distinct == 1 && nulls == 0 && rows > 1) {
			return "single value";
		}
		if (nulls * 2 > rows) {
			return "mostly NULL";
		}
		if (nulls == 0 && distinct == rows && rows > 1) {
			return "all different";
		}
		return "";
	}

	private static long number(Result result) {
		return result != null && result.value() instanceof Number n ? n.longValue() : -1;
	}

	private static String text(Result result) {
		return result == null || result.display().isEmpty() ? "" : result.display();
	}

	static String percent(Result result) {
		BigDecimal ratio = result == null ? null : Values.decimal(result.value());
		if (ratio == null) {
			return "";
		}
		BigDecimal p = ratio.multiply(BigDecimal.valueOf(100));
		return p.signum() == 0 ? "0%" : p.compareTo(BigDecimal.ONE) < 0 ? "<1%" : p.setScale(p.compareTo(BigDecimal.TEN) < 0 ? 1 : 0, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
	}

	static String mean(Result result) {
		BigDecimal v = result == null ? null : Values.decimal(result.value());
		return v == null ? text(result) : v.setScale(Math.max(0, 3 - Math.max(0, v.precision() - v.scale())), RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	static String top(Result result) {
		if (result == null || result.rows().isEmpty()) {
			return "";
		}
		Result.Row first = result.rows().get(0);
		return clip(first.label(), 24) + " (" + first.count() + ")";
	}

	static String clip(String s, int max) {
		return s.length() <= max ? s : s.substring(0, max - 1) + "…";
	}
}
