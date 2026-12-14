package dev.dataprofiler.db;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Charts.Agg;
import dev.dataprofiler.core.Charts.Data;
import dev.dataprofiler.core.Charts.Point;
import dev.dataprofiler.core.Charts.Spec;
import dev.dataprofiler.core.Charts.Type;
import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.Metric;
import dev.dataprofiler.core.Values;

/** Aggregates charts inside the database; only chart points travel to DBeaver. */
public final class DbCharts {
	private interface Body {
		Data run(DbPlanner.Runner runner) throws Exception;
	}

	public record Plan(String sql, Body body) {
		public Data run(DbPlanner.Runner runner) throws Exception {
			return body.run(runner);
		}
	}

	private DbCharts() {
	}

	/**
	 * @param x      quoted column; may be null for an overall box plot
	 * @param y      quoted column or null
	 * @param series quoted column or null
	 * @param sample scatter only: draw a random sample of {@code maxPoints} instead of refusing
	 */
	public static Plan plan(Dialect d, String source, Spec spec, String x, String y, String series, String xName, String yName,
			boolean sample) {
		String yTitle = spec.agg() == Agg.COUNT_ROWS ? "Row count" : spec.agg() == Agg.NONE ? yName : spec.agg().label + "(" + yName + ")";
		return switch (spec.type()) {
		case HISTOGRAM -> histogram(d, source, spec, x, xName);
		case SCATTER -> {
			if (series != null) {
				throw new Charts.Rejected("A series on a scatter plot is only available for loaded rows");
			}
			yield scatter(d, source, spec, x, y, xName, yName, sample);
		}
		case BOX -> box(d, source, spec, x, y, xName, yName);
		default -> grouped(d, source, spec, x, y, series, xName, yTitle);
		};
	}

	private static Plan histogram(Dialect d, String source, Spec spec, String x, String xName) {
		DbPlanner.Step step = DbPlanner.profile(d, source, Metric.Target.COLUMN, Kind.NUMERIC, List.of(x),
				java.util.EnumSet.of(Metric.HISTOGRAM), new dev.dataprofiler.core.LocalEngine.Options(1000, 10, spec.bins())).steps().get(0);
		return new Plan(step.sql(), runner -> {
			var result = step.run(runner).get(Metric.HISTOGRAM);
			List<Point> points = result.rows().stream()
					.map(r -> new Point(r.label(), null, "", BigDecimal.valueOf(r.count()), null)).toList();
			return new Data(points, List.of(), result.note(), xName, "Row count");
		});
	}

	private static Plan scatter(Dialect d, String source, Spec spec, String x, String y, String xName, String yName,
			boolean sample) {
		String sql = "SELECT " + x + " AS dp_x, " + y + " AS dp_y\nFROM " + source + "\nWHERE " + x + " IS NOT NULL AND " + y
				+ " IS NOT NULL" + (sample ? "\nORDER BY " + d.random() : "") + "\nLIMIT " + (sample ? spec.maxPoints() : spec.maxPoints() + 1);
		String random = "SELECT " + x + " AS dp_x, " + y + " AS dp_y\nFROM " + source + "\nWHERE " + x + " IS NOT NULL AND " + y
				+ " IS NOT NULL\nORDER BY " + d.random() + "\nLIMIT " + spec.maxPoints();
		return new Plan(sql, runner -> {
			List<Object[]> rows = runner.query(sql);
			boolean sampled = sample;
			if (rows.size() > spec.maxPoints()) {
				// more than the chart can hold: draw a random sample instead of refusing, and say so
				rows = runner.query(random);
				sampled = true;
			}
			List<Point> points = new ArrayList<>(rows.size());
			for (Object[] r : rows) {
				BigDecimal a = Values.decimal(r[0]), b = Values.decimal(r[1]);
				if (a != null && b != null) {
					points.add(new Point(Values.display(a), a, "", b, null));
				}
			}
			String note = sampled && rows.size() == spec.maxPoints() ? "RANDOM SAMPLE of " + rows.size() + " rows, not all data" : "";
			return new Data(points, List.of(), note, xName, yName);
		});
	}

	private static Plan box(Dialect d, String source, Spec spec, String x, String y, String xName, String yName) {
		if (d.percentile(y, 0.5) == null) {
			throw new Charts.Rejected("A box plot from the database needs percentile functions, which " + d
					+ " does not have. Use loaded rows.");
		}
		String key = x != null && spec.xKind() == Kind.TEMPORAL && spec.unit() != null ? d.bucket(x, spec.unit()) : x;
		String group = x == null ? "" : key + " AS dp_x, ";
		String sql = "SELECT " + group + "MIN(" + y + "), " + d.percentile(y, 0.25) + ", " + d.percentile(y, 0.5) + ", "
				+ d.percentile(y, 0.75) + ", MAX(" + y + "), AVG(" + y + "), COUNT(" + y + ")\nFROM " + source
				+ (x == null || spec.includeNulls() ? "" : "\nWHERE " + x + " IS NOT NULL")
				+ (x == null ? "" : "\nGROUP BY " + key + "\nORDER BY dp_x\nLIMIT " + (spec.maxCategories() + 1));
		return new Plan(sql, runner -> {
			List<Object[]> rows = runner.query(sql);
			if (rows.size() > spec.maxCategories()) {
				throw new Charts.Rejected("More than " + spec.maxCategories() + " categories for a box plot");
			}
			List<Charts.Box> boxes = new ArrayList<>();
			int o = x == null ? 0 : 1;
			for (Object[] r : rows) {
				if (((Number) r[o + 6]).longValue() == 0) {
					continue;
				}
				boxes.add(new Charts.Box(x == null ? yName : Values.display(r[0]), real(r[o]), real(r[o + 1]), real(r[o + 2]),
						real(r[o + 3]), real(r[o + 4]), real(r[o + 5]), ((Number) r[o + 6]).longValue()));
			}
			return new Data(List.of(), boxes, "", x == null ? "" : xName, yName);
		});
	}

	private static double real(Object v) {
		return ((Number) v).doubleValue();
	}

	private static String aggregate(Dialect d, Agg agg, String y) {
		return switch (agg) {
		case COUNT_ROWS -> "COUNT(*)";
		case COUNT -> "COUNT(" + y + ")";
		case COUNT_DISTINCT -> "COUNT(DISTINCT " + y + ")";
		case SUM -> "SUM(" + y + ")";
		case AVG -> "AVG(" + y + ")";
		case MIN -> "MIN(" + y + ")";
		case MAX -> "MAX(" + y + ")";
		case MEDIAN -> {
			String m = d.percentile(y, 0.5);
			if (m == null) {
				throw new Charts.Rejected(d + " has no median function. Use loaded rows or another aggregation.");
			}
			yield m;
		}
		case NONE -> y;
		};
	}

	private static Plan grouped(Dialect d, String source, Spec spec, String x, String y, String series, String xName, String yTitle) {
		if (spec.topN() > 0 && series != null) {
			throw new Charts.Rejected("Top N together with a series is only available for loaded rows");
		}
		boolean raw = spec.agg() == Agg.NONE;
		boolean temporal = spec.xKind() == Kind.TEMPORAL && spec.unit() != null;
		// Without Top N, a categorical axis is fetched largest first, so that "too many categories" can fall back to the top ones
		boolean auto = !raw && !temporal && spec.topN() == 0 && series == null;
		String sql = groupedSql(d, source, spec, x, y, series, auto);
		return new Plan(sql, runner -> {
			Charts.Spec used = spec;
			String sql2 = sql;
			List<Object[]> rows = runner.query(sql2);
			String note = "";
			int categories = rows.size();
			while (spec.topN() == 0 && rows.size() > used.maxCategories() && temporal && series == null
					&& Charts.coarser(used.unit()) != null) {
				used = used.with(Charts.coarser(used.unit()), used.sort(), 0, used.includeNulls());
				sql2 = groupedSql(d, source, used, x, y, series, false);
				rows = runner.query(sql2);
				note = "more than " + spec.maxCategories() + " categories: grouped by "
						+ used.unit().name().toLowerCase(java.util.Locale.ROOT) + " automatically";
			}
			if (spec.topN() == 0 && rows.size() > used.maxCategories()) {
				if (!auto) {
					throw new Charts.Rejected("More than " + used.maxCategories()
							+ " points. Choose fewer fields, a series-free chart or a coarser date grouping.");
				}
				rows = rows.subList(0, Charts.AUTO_TOP);
				note = "more than " + spec.maxCategories() + " categories: only the " + Charts.AUTO_TOP + " largest are shown";
			}
			int v = series == null ? 1 : 2;
			List<Point> points = new ArrayList<>();
			for (Object[] r : rows) {
				points.add(new Point(Values.display(r[0]), r[0], series == null ? "" : Values.display(r[1]), Values.decimal(r[v]), null));
			}
			// "largest N" is fetched in value order; show it in the order the user chose
			if (spec.topN() > 0 || auto) {
				Charts.sort(points, spec.sort());
			}
			if (spec.topN() > 0 && rows.size() == spec.topN()) {
				note = "top " + spec.topN() + " categories only";
			}
			return new Data(points, List.of(), note, xName, yTitle);
		});
	}

	private static String groupedSql(Dialect d, String source, Spec spec, String x, String y, String series, boolean auto) {
		String key = spec.xKind() == Kind.TEMPORAL && spec.unit() != null ? d.bucket(x, spec.unit()) : x;
		boolean raw = spec.agg() == Agg.NONE;
		boolean byValue = auto || spec.topN() > 0 || spec.sort() != Charts.Sort.BY_X;
		boolean descending = auto || spec.topN() > 0 || spec.sort() == Charts.Sort.BY_Y_DESC;
		// PostgreSQL alone puts NULL first in descending order, which would fill "top N" with empty groups
		String order = byValue ? "dp_y " + (descending ? "DESC" + (d == Dialect.POSTGRESQL ? " NULLS LAST" : "") : "ASC") + ", dp_x"
				: "dp_x";
		int limit = spec.topN() > 0 ? spec.topN() : spec.maxCategories() + 1;
		return "SELECT " + key + " AS dp_x, " + (series == null ? "" : series + " AS dp_s, ") + aggregate(d, spec.agg(), y)
				+ " AS dp_y\nFROM " + source + (spec.includeNulls() ? "" : "\nWHERE " + x + " IS NOT NULL")
				+ (raw ? "" : "\nGROUP BY " + key + (series == null ? "" : ", " + series)) + "\nORDER BY " + order + "\nLIMIT " + limit;
	}

	/** Chart types the database can aggregate. */
	public static boolean supports(Dialect d, Type type) {
		return type != Type.BOX || d.percentile("x", 0.5) != null;
	}
}
