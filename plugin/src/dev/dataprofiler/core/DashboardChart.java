package dev.dataprofiler.core;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

import dev.dataprofiler.core.Charts.Agg;
import dev.dataprofiler.core.Charts.Type;
import dev.dataprofiler.core.Dashboard.Widget;

/** Chooses fields and chart type for a widget from its query result and builds the chart data. */
public final class DashboardChart {
	public record Plan(Type type, Charts.Data data) {
	}

	private DashboardChart() {
	}

	/** Chart data for a chart view. Throws {@link Charts.Rejected} with a readable message when the result cannot be drawn. */
	public static Plan build(Widget w, Table t, BooleanSupplier cancelled) {
		if (t.rows().isEmpty()) {
			throw new Charts.Rejected("The query returned no rows");
		}
		int x = t.column(w.x), y = t.column(w.y);
		if (!w.x.isBlank() && x < 0) {
			throw new Charts.Rejected("Column " + w.x + " is not in the result");
		}
		if (!w.y.isBlank() && y < 0) {
			throw new Charts.Rejected("Column " + w.y + " is not in the result");
		}
		boolean xChosen = x >= 0;
		if (!xChosen || w.y.isBlank()) {
			Charts.Pick pick = Charts.autoPick(t.names(), t.kinds());
			if (!xChosen) {
				x = pick.x();
			}
			if (w.y.isBlank()) {
				// An omitted Y is chosen on its own, so naming X does not drop the measure.
				y = xChosen ? firstMeasure(t, x) : pick.y();
			}
		}
		Kind xKind = t.kinds().get(x);
		Kind yKind = y < 0 ? null : t.kinds().get(y);
		Type type = w.view.chart() != null ? w.view.chart() : Charts.recommend(xKind, yKind);
		Object[] xs = t.values(x);
		if (w.view.chart() == null && type == Type.SCATTER && fewIntegers(xs)) {
			type = Type.BAR; // a handful of whole numbers (0..4) is a category, not a scatter axis
		}
		Temporal.Unit unit = null;
		if (xKind == Kind.TEMPORAL && type != Type.SCATTER && type != Type.BOX && type != Type.HISTOGRAM) {
			unit = unit(xs);
			if (unit != null) {
				Temporal.Unit u = unit;
				xs = java.util.Arrays.stream(xs).map(v -> {
					LocalDateTime d = Temporal.wallClock(v);
					return d == null ? null : Temporal.truncate(d, u);
				}).toArray();
			}
		}
		Agg agg = w.agg;
		if (agg == null) {
			// The query already says what a bar is. Repeated categories are summed rather than drawn as "A, A #2".
			agg = y < 0 ? Agg.COUNT_ROWS : repeated(xs) && yKind == Kind.NUMERIC && type != Type.SCATTER && type != Type.BOX
					? Agg.SUM : Agg.NONE;
		}
		if (type == Type.SCATTER || type == Type.BOX || type == Type.HISTOGRAM) {
			agg = Agg.NONE;
		}
		Charts.Spec spec = Charts.Spec.of(type, agg, xKind);
		if (unit != null) {
			spec = spec.with(unit, Charts.Sort.BY_X, 0, true);
		}
		String problem = Charts.problem(spec, yKind, y >= 0);
		if (problem != null) {
			throw new Charts.Rejected(problem);
		}
		Object[] ys = y < 0 ? null : t.values(y);
		return new Plan(type, Charts.build(spec, xs, ys, null, t.names().get(x), y < 0 ? "" : t.names().get(y), cancelled));
	}

	private static int firstMeasure(Table t, int except) {
		for (int i = 0; i < t.kinds().size(); i++) {
			if (i != except && t.kinds().get(i) == Kind.NUMERIC && !Charts.identifier(t.names().get(i))) {
				return i;
			}
		}
		return -1;
	}

	/** A time unit that gives a readable number of points, or null when the values are not dates. */
	private static Temporal.Unit unit(Object[] xs) {
		LocalDateTime min = null, max = null;
		for (Object v : xs) {
			LocalDateTime d = Temporal.wallClock(v);
			if (d != null) {
				min = min == null || d.isBefore(min) ? d : min;
				max = max == null || d.isAfter(max) ? d : max;
			}
		}
		return min == null ? null : Temporal.unitFor(min, max);
	}

	/** Whole numbers with at most 30 distinct values: category codes, years or ranks rather than a measurement. */
	private static boolean fewIntegers(Object[] values) {
		Set<Object> seen = new HashSet<>();
		for (Object v : values) {
			if (v == null) {
				continue;
			}
			java.math.BigDecimal d = Values.decimal(v);
			if (d == null || d.stripTrailingZeros().scale() > 0) {
				return false;
			}
			seen.add(d.stripTrailingZeros());
			if (seen.size() > 30) {
				return false;
			}
		}
		return !seen.isEmpty();
	}

	private static boolean repeated(Object[] values) {
		Set<Object> seen = new HashSet<>();
		for (Object v : values) {
			if (!seen.add(Values.key(v))) {
				return true;
			}
		}
		return false;
	}

	/** The value of a number tile: the first row's first numeric column, or its first column. */
	public static String number(Table t) {
		if (t.rows().isEmpty()) {
			return "–";
		}
		int c = t.kinds().indexOf(Kind.NUMERIC);
		return Values.display(t.rows().get(0)[Math.max(c, 0)]);
	}

	public static String numberLabel(Table t) {
		int c = Math.max(t.kinds().indexOf(Kind.NUMERIC), 0);
		return t.names().isEmpty() ? "" : t.names().get(c);
	}
}
