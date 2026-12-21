package dev.dataprofiler.core;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Turns loaded values into chart points. Never drops data without saying so. */
public final class Charts {
	public enum Type {
		BAR("Bar"), LINE("Line"), SCATTER("Scatter"), HISTOGRAM("Histogram"), PIE("Pie"), DONUT("Donut"), BOX("Box plot");

		public final String label;

		Type(String label) {
			this.label = label;
		}
	}

	public enum Agg {
		NONE("None"), COUNT_ROWS("COUNT(*)"), COUNT("COUNT(column)"), COUNT_DISTINCT("COUNT DISTINCT"), SUM("SUM"),
		AVG("AVG"), MEDIAN("MEDIAN"), MIN("MIN"), MAX("MAX");

		public final String label;

		Agg(String label) {
			this.label = label;
		}

		public boolean needsNumericY() {
			return this == SUM || this == AVG || this == MEDIAN || this == MIN || this == MAX || this == NONE;
		}
	}

	public enum Sort {
		BY_X("Sort by X"), BY_Y_DESC("Largest first"), BY_Y_ASC("Smallest first");

		public final String label;

		Sort(String label) {
			this.label = label;
		}
	}

	/** @param topN 0 = all categories; otherwise the N largest, the rest reported in a note */
	public record Spec(Type type, Agg agg, Kind xKind, Temporal.Unit unit, Sort sort, int topN, boolean includeNulls,
			int maxCategories, int maxPoints, int bins) {
		public static Spec of(Type type, Agg agg, Kind xKind) {
			return new Spec(type, agg, xKind, null, Sort.BY_X, 0, true, 500, 20_000, LocalEngine.DEFAULT_BINS);
		}

		public Spec with(Temporal.Unit u, Sort s, int top, boolean nulls) {
			return new Spec(type, agg, xKind, u, s, top, nulls, maxCategories, maxPoints, bins);
		}
	}

	/** One bar, slice or dot. {@code rows} are the indexes of the contributing loaded rows (local data only). */
	public record Point(String label, Object x, String series, BigDecimal y, int[] rows) {
	}

	public record Box(String label, double min, double q1, double median, double q3, double max, double mean, long count) {
	}

	public record Data(List<Point> points, List<Box> boxes, String note, String xTitle, String yTitle) {
	}

	/** The request cannot be drawn as asked; the message says what to change. */
	public static final class Rejected extends RuntimeException {
		private static final long serialVersionUID = 1L;

		public Rejected(String message) {
			super(message);
		}
	}

	private Charts() {
	}

	/** Suggested chart for the chosen fields; {@code y} is null when only X is chosen. */
	public static Type recommend(Kind x, Kind y) {
		if (y == null) {
			return x == Kind.NUMERIC ? Type.HISTOGRAM : x == Kind.TEMPORAL ? Type.LINE : Type.BAR;
		}
		if (x == Kind.TEMPORAL) {
			return Type.LINE;
		}
		return x == Kind.NUMERIC && y == Kind.NUMERIC ? Type.SCATTER : Type.BAR;
	}

	/** Starting fields chosen from column names and types alone: indexes into the lists, {@code y} is -1 for none. */
	public record Pick(int x, int y) {
	}

	/**
	 * The chart a person most likely wants first: a trend when there is a date and a number, else a breakdown of a
	 * category by a number or by row count, else number against number, else the spread of one number. Identifier-like
	 * columns (id, *_id) are not measures.
	 */
	public static Pick autoPick(List<String> names, List<Kind> kinds) {
		int date = -1, category = -1, n0 = -1, n1 = -1;
		for (int i = 0; i < kinds.size(); i++) {
			Kind k = kinds.get(i);
			if (k == Kind.TEMPORAL && date < 0) {
				date = i;
			} else if ((k == Kind.STRING || k == Kind.BOOLEAN) && category < 0) {
				category = i;
			} else if (k == Kind.NUMERIC && !identifier(names.get(i))) {
				if (n0 < 0) {
					n0 = i;
				} else if (n1 < 0) {
					n1 = i;
				}
			}
		}
		if (date >= 0) {
			return new Pick(date, n0);
		}
		if (category >= 0) {
			return new Pick(category, n0);
		}
		if (n1 >= 0) {
			return new Pick(n0, n1);
		}
		return n0 >= 0 ? new Pick(n0, -1) : new Pick(0, -1);
	}

	public static boolean identifier(String name) {
		String n = name.toLowerCase(java.util.Locale.ROOT);
		return n.equals("id") || n.endsWith("_id") || n.startsWith("id_") || n.endsWith("uuid") || n.equals("pk")
				|| name.matches(".*[a-z0-9]I[dD]"); // CustomerId, customerID
	}

	/** Why the combination cannot be built, or null. */
	public static String problem(Spec spec, Kind y, boolean hasY) {
		if (spec.type() == Type.HISTOGRAM && spec.xKind() != Kind.NUMERIC) {
			return "A histogram needs a numeric X field";
		}
		if (spec.type() == Type.SCATTER && (spec.xKind() != Kind.NUMERIC || !hasY || y != Kind.NUMERIC || spec.agg() != Agg.NONE)) {
			return "A scatter plot needs numeric X and Y with aggregation None";
		}
		if (spec.type() == Type.BOX && (!hasY || y != Kind.NUMERIC)) {
			return "A box plot needs a numeric Y field";
		}
		if (spec.type() != Type.HISTOGRAM && spec.type() != Type.BOX) {
			if (spec.topN() > 0 && spec.agg() == Agg.NONE) {
				return "Top N needs an aggregation";
			}
			if (spec.agg() != Agg.COUNT_ROWS && !hasY) {
				return spec.agg().label + " needs a Y field";
			}
			if (spec.agg() != Agg.COUNT_ROWS && spec.agg().needsNumericY() && y != Kind.NUMERIC) {
				return spec.agg().label + " needs a numeric Y field";
			}
		}
		return null;
	}

	/**
	 * @param x      X values
	 * @param y      Y values or null
	 * @param series optional grouping values or null
	 */
	public static Data build(Spec spec, Object[] x, Object[] y, Object[] series, String xName, String yName,
			BooleanSupplier cancelled) {
		for (Object[] column : new Object[][] { x, y, series }) {
			if (column != null && Arrays.asList(column).contains(Values.UNAVAILABLE)) {
				throw new Rejected("Some values are not loaded (large objects)");
			}
		}
		String yTitle = spec.agg() == Agg.COUNT_ROWS ? "Row count" : spec.agg() == Agg.NONE ? yName : spec.agg().label + "(" + yName + ")";
		return switch (spec.type()) {
		case HISTOGRAM -> histogram(spec, x, xName, cancelled);
		case SCATTER -> scatter(spec, x, y, series, xName, yName, cancelled);
		case BOX -> box(spec, x, y, xName, yName, cancelled);
		default -> grouped(spec, x, y, series, xName, yTitle, cancelled);
		};
	}

	private static Data histogram(Spec spec, Object[] x, String xName, BooleanSupplier cancelled) {
		List<BigDecimal> values = new ArrayList<>();
		int skipped = 0;
		for (int r = 0; r < x.length; r++) {
			Cancel.check(r, cancelled);
			BigDecimal v = Values.decimal(x[r]);
			if (v == null) {
				skipped++;
			} else {
				values.add(v);
			}
		}
		List<Histogram.Bin> bins = Histogram.of(values, spec.bins());
		List<List<Integer>> members = new ArrayList<>();
		bins.forEach(b -> members.add(new ArrayList<>()));
		// the same exact-width arithmetic as Histogram.of: the displayed (rounded) bin edges must not decide membership
		BigDecimal min = null, max = null;
		for (BigDecimal v : values) {
			min = min == null || v.compareTo(min) < 0 ? v : min;
			max = max == null || v.compareTo(max) > 0 ? v : max;
		}
		BigDecimal width = bins.size() > 1 ? max.subtract(min).divide(BigDecimal.valueOf(spec.bins()), MathContext.DECIMAL128) : null;
		for (int r = 0; r < x.length && !bins.isEmpty(); r++) {
			BigDecimal v = Values.decimal(x[r]);
			if (v == null) {
				continue;
			}
			int i = width == null ? 0 : Math.min(v.subtract(min).divide(width, 0, java.math.RoundingMode.FLOOR).intValue(), bins.size() - 1);
			members.get(i).add(r);
		}
		List<Point> points = new ArrayList<>();
		for (int i = 0; i < bins.size(); i++) {
			points.add(new Point(bins.get(i).label(), bins.get(i).low(), "", BigDecimal.valueOf(members.get(i).size()), ints(members.get(i))));
		}
		return new Data(points, List.of(), skipped == 0 ? "" : skipped + " NULL or non-finite values not shown", xName, "Row count");
	}

	private static Data scatter(Spec spec, Object[] x, Object[] y, Object[] series, String xName, String yName,
			BooleanSupplier cancelled) {
		List<Point> points = new ArrayList<>();
		int skipped = 0;
		for (int r = 0; r < x.length; r++) {
			Cancel.check(r, cancelled);
			BigDecimal a = Values.decimal(x[r]), b = Values.decimal(y[r]);
			if (a == null || b == null) {
				skipped++;
				continue;
			}
			points.add(new Point(Values.display(a), a, series == null ? "" : Values.display(series[r]), b, new int[] { r }));
		}
		String note = skipped == 0 ? "" : skipped + " rows with NULL or non-finite X/Y not shown";
		if (points.size() > spec.maxPoints()) {
			// evenly spaced, so the picture keeps the shape of the data and the result is reproducible
			int total = points.size();
			List<Point> kept = new ArrayList<>(spec.maxPoints());
			for (int i = 0; i < spec.maxPoints(); i++) {
				kept.add(points.get((int) ((long) i * total / spec.maxPoints())));
			}
			points = kept;
			note = join(note, String.format("%,d of %,d points shown (evenly spaced sample)", points.size(), total));
		}
		return new Data(points, List.of(), note, xName, yName);
	}

	private static final BigDecimal NO_VALUE = BigDecimal.valueOf(-Double.MAX_VALUE);

	private record GroupKey(Object x, String series) {
	}

	private static final class Group {
		final Object x;
		final String series;
		final List<Integer> rows = new ArrayList<>();

		Group(Object x, String series) {
			this.x = x;
			this.series = series;
		}
	}

	private static Map<GroupKey, Group> groups(Spec spec, Object[] x, Object[] series, BooleanSupplier cancelled, int[] skipped) {
		Map<GroupKey, Group> groups = new LinkedHashMap<>();
		for (int r = 0; r < x.length; r++) {
			Cancel.check(r, cancelled);
			Object value = x[r];
			if (spec.xKind() == Kind.TEMPORAL && value != null && spec.unit() != null) {
				LocalDateTime t = Temporal.wallClock(value);
				value = t == null ? value : Temporal.truncate(t, spec.unit());
			}
			if (value == null && !spec.includeNulls()) {
				skipped[0]++;
				continue;
			}
			Object key = Values.key(value);
			String s = series == null ? "" : Values.display(series[r]);
			Object kept = value;
			groups.computeIfAbsent(new GroupKey(key, s), k -> new Group(kept, s)).rows.add(r);
		}
		return groups;
	}

	private static Data grouped(Spec spec, Object[] x, Object[] y, Object[] series, String xName, String yTitle,
			BooleanSupplier cancelled) {
		int[] skipped = { 0 };
		Map<GroupKey, Group> groups = groups(spec, x, series, cancelled, skipped);
		String auto = "";
		if (spec.topN() == 0) {
			int categories = (int) groups.keySet().stream().map(GroupKey::x).distinct().count();
			if (categories > spec.maxCategories()) {
				Temporal.Unit coarser = spec.xKind() == Kind.TEMPORAL && spec.unit() != null ? coarser(spec.unit()) : null;
				if (coarser != null) {
					Data data = grouped(spec.with(coarser, spec.sort(), 0, spec.includeNulls()), x, y, series, xName, yTitle, cancelled);
					return new Data(data.points(), data.boxes(), join(String.format("%,d categories: grouped by %s automatically", categories,
							coarser.name().toLowerCase(java.util.Locale.ROOT)), data.note()), xName, yTitle);
				}
				if (spec.agg() != Agg.NONE) {
					spec = spec.with(spec.unit(), spec.sort(), AUTO_TOP, spec.includeNulls());
					auto = String.format("%,d categories: only the %d largest are shown", categories, AUTO_TOP);
				}
			}
		}
		List<Point> points = new ArrayList<>();
		for (Group g : groups.values()) {
			if (spec.agg() == Agg.NONE) {
				for (int r : g.rows) {
					BigDecimal v = Values.decimal(y[r]);
					if (v != null) {
						points.add(new Point(label(spec, g.x), g.x, g.series, v, new int[] { r }));
					}
				}
				continue;
			}
			points.add(new Point(label(spec, g.x), g.x, g.series, aggregate(spec.agg(), y, g.rows, cancelled), ints(g.rows)));
		}
		String note = join(auto, skipped[0] == 0 ? "" : skipped[0] + " rows with NULL X not shown");
		int limit = Math.min(spec.maxPoints(), spec.maxCategories());
		if (spec.agg() == Agg.NONE && points.size() > limit) {
			int total = points.size();
			List<Point> kept = new ArrayList<>(limit);
			for (int i = 0; i < limit; i++) {
				kept.add(points.get((int) ((long) i * total / limit)));
			}
			points = kept;
			note = join(note, String.format("%,d of %,d values shown (evenly spaced sample)", limit, total));
		}
		if (spec.topN() > 0 && spec.agg() != Agg.NONE) {
			Map<String, BigDecimal> size = new LinkedHashMap<>();
			// a category without any value ranks below every number, as NULLS LAST does in the database
			points.forEach(p -> size.merge(p.label(), p.y() == null ? NO_VALUE : p.y(), BigDecimal::add));
			if (size.size() > spec.topN()) {
				Set<String> keep = new HashSet<>(size.entrySet().stream()
						.sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed()).limit(spec.topN())
						.map(Map.Entry::getKey).toList());
				points.removeIf(p -> !keep.contains(p.label()));
				note = join(note, "top " + spec.topN() + " of " + size.size() + " categories shown");
			}
		}
		sort(points, spec.sort());
		return new Data(points, List.of(), note, xName, yTitle);
	}

	/** Without an explicit Top N, this many categories are shown when there are more than the chart can hold. */
	public static final int AUTO_TOP = 50;

	public static Temporal.Unit coarser(Temporal.Unit u) {
		Temporal.Unit[] ladder = { Temporal.Unit.MINUTE, Temporal.Unit.HOUR, Temporal.Unit.DAY, Temporal.Unit.WEEK, Temporal.Unit.MONTH,
				Temporal.Unit.QUARTER, Temporal.Unit.YEAR };
		for (int i = 0; i + 1 < ladder.length; i++) {
			if (ladder[i] == u) {
				return ladder[i + 1];
			}
		}
		return null;
	}

	private static String label(Spec spec, Object x) {
		return x instanceof LocalDateTime t && spec.unit() != null ? Temporal.label(t, spec.unit()) : Values.display(x);
	}

	@SuppressWarnings("unchecked")
	public static void sort(List<Point> points, Sort sort) {
		Comparator<Point> byX = (a, b) -> {
			Object p = a.x(), q = b.x();
			if (p == null || q == null) {
				return p == null ? q == null ? 0 : 1 : -1;
			}
			BigDecimal m = Values.decimal(p), n = Values.decimal(q);
			if (m != null && n != null) {
				return m.compareTo(n);
			}
			if (p.getClass() == q.getClass() && p instanceof Comparable<?> c) {
				return ((Comparable<Object>) c).compareTo(q);
			}
			return Values.display(p).compareTo(Values.display(q));
		};
		Comparator<Point> byY = Comparator.comparing(p -> p.y() == null ? BigDecimal.ZERO : p.y());
		points.sort(switch (sort) {
		case BY_X -> byX;
		case BY_Y_ASC -> byY.thenComparing(byX);
		case BY_Y_DESC -> byY.reversed().thenComparing(byX);
		});
	}

	/** null when the group has no value to aggregate (SQL would return NULL). */
	static BigDecimal aggregate(Agg agg, Object[] y, List<Integer> rows, BooleanSupplier cancelled) {
		if (agg == Agg.COUNT_ROWS) {
			return BigDecimal.valueOf(rows.size());
		}
		if (agg == Agg.COUNT) {
			return BigDecimal.valueOf(rows.stream().filter(r -> y[r] != null).count());
		}
		if (agg == Agg.COUNT_DISTINCT) {
			Object[] values = rows.stream().map(r -> y[r]).toArray();
			return BigDecimal.valueOf(Frequency.count(new Object[][] { values }, true, false, LocalEngine.DEFAULT_DISTINCT_LIMIT, cancelled).distinct());
		}
		List<BigDecimal> values = new ArrayList<>(rows.size());
		for (int r : rows) {
			BigDecimal v = Values.decimal(y[r]);
			if (v != null) {
				values.add(v);
			}
		}
		if (values.isEmpty()) {
			return null;
		}
		return switch (agg) {
		case MIN -> values.stream().reduce(BigDecimal::min).get();
		case MAX -> values.stream().reduce(BigDecimal::max).get();
		case SUM -> values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
		case AVG -> Numeric.trim(values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
				.divide(BigDecimal.valueOf(values.size()), MathContext.DECIMAL128));
		case MEDIAN -> Numeric.percentile(LocalEngine.sorted(values), 0.5);
		default -> throw new IllegalStateException(agg.name());
		};
	}

	/** Quartiles use the same continuous percentile as the profiler; whiskers are the true minimum and maximum. */
	private static Data box(Spec spec, Object[] x, Object[] y, String xName, String yName, BooleanSupplier cancelled) {
		int[] skipped = { 0 };
		Map<GroupKey, Group> groups = x == null
				? Map.of(new GroupKey("", ""), all(y.length))
				: groups(spec, x, null, cancelled, skipped);
		List<Box> boxes = new ArrayList<>();
		for (Group g : groups.values()) {
			List<BigDecimal> values = new ArrayList<>();
			for (int r : g.rows) {
				BigDecimal v = Values.decimal(y[r]);
				if (v != null) {
					values.add(v);
				}
			}
			if (values.isEmpty()) {
				continue;
			}
			BigDecimal[] s = LocalEngine.sorted(values);
			BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
			boxes.add(new Box(x == null ? yName : label(spec, g.x), s[0].doubleValue(), Numeric.percentile(s, 0.25).doubleValue(),
					Numeric.percentile(s, 0.5).doubleValue(), Numeric.percentile(s, 0.75).doubleValue(), s[s.length - 1].doubleValue(),
					sum.divide(BigDecimal.valueOf(s.length), MathContext.DECIMAL64).doubleValue(), s.length));
		}
		boxes.sort(Comparator.comparing(Box::label));
		return new Data(List.of(), boxes, "", x == null ? "" : xName, yName);
	}

	private static Group all(int rows) {
		Group g = new Group("", "");
		for (int r = 0; r < rows; r++) {
			g.rows.add(r);
		}
		return g;
	}

	private static int[] ints(List<Integer> list) {
		return list.stream().mapToInt(Integer::intValue).toArray();
	}

	private static String join(String a, String b) {
		return a.isEmpty() ? b : a + "; " + b;
	}

	/** The chart's data as tab-separated text, for the clipboard. */
	public static String tsv(Data d) {
		StringBuilder b = new StringBuilder();
		if (!d.boxes().isEmpty()) {
			b.append("category\tmin\tq1\tmedian\tq3\tmax\tmean\tcount\n");
			for (Box x : d.boxes()) {
				b.append(x.label()).append('\t').append(x.min()).append('\t').append(x.q1()).append('\t').append(x.median())
						.append('\t').append(x.q3()).append('\t').append(x.max()).append('\t').append(x.mean()).append('\t')
						.append(x.count()).append('\n');
			}
			return b.toString();
		}
		boolean series = d.points().stream().anyMatch(p -> !p.series().isEmpty());
		b.append(d.xTitle()).append(series ? "\tseries\t" : "\t").append(d.yTitle()).append('\n');
		for (Point p : d.points()) {
			b.append(p.label()).append('\t');
			if (series) {
				b.append(p.series()).append('\t');
			}
			b.append(p.y() == null ? "" : p.y().toPlainString()).append('\n');
		}
		return b.toString();
	}
}
