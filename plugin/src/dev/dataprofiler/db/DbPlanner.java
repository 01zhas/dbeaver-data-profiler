package dev.dataprofiler.db;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.LocalEngine;
import dev.dataprofiler.core.Metric;
import dev.dataprofiler.core.Metric.Target;
import dev.dataprofiler.core.Result;
import dev.dataprofiler.core.Temporal;
import dev.dataprofiler.core.Values;

/**
 * Plans the smallest set of aggregate queries for the requested metrics. Compatible aggregates share one
 * query; uniqueness of keys needs one GROUP BY query; top values and histograms need their own.
 */
public final class DbPlanner {
	/** Runs one read-only query and returns all of its (aggregated, small) rows. */
	public interface Runner {
		List<Object[]> query(String sql) throws Exception;
	}

	private interface Body {
		Map<Metric, Result> run(Runner runner) throws Exception;
	}

	/** One unit of database work; {@code sql} is what the preview shows. */
	public record Step(Set<Metric> metrics, String sql, Body body) {
		public Map<Metric, Result> run(Runner runner) throws Exception {
			return body.run(runner);
		}
	}

	public record Plan(List<Step> steps, Map<Metric, Result> unsupported) {
		public String sql() {
			return String.join(";\n\n", steps.stream().map(Step::sql).toList());
		}
	}

	private DbPlanner() {
	}

	/** The query's result as a table expression; newlines keep a trailing line comment from hiding the parenthesis. */
	public static String subQuery(String query) {
		String q = query.strip();
		while (q.endsWith(";")) {
			q = q.substring(0, q.length() - 1).strip();
		}
		return "(\n" + q + "\n) dp_src";
	}

	/**
	 * @param source  quoted table name or {@link #subQuery}
	 * @param columns quoted names: one for a column, several for a key or the whole dataset
	 * @param kind    type of the single column
	 */
	public static Plan profile(Dialect d, String source, Target target, Kind kind, List<String> columns, Set<Metric> metrics,
			LocalEngine.Options options) {
		Map<Metric, Result> unsupported = new LinkedHashMap<>();
		Set<Metric> wanted = metrics.isEmpty() ? EnumSet.noneOf(Metric.class) : EnumSet.copyOf(metrics);
		wanted.removeIf(m -> {
			String why = !m.applies(target, kind) ? "Not applicable to this target or type" : databaseProblem(d, m);
			if (why != null) {
				unsupported.put(m, Result.unsupported(m, why));
			}
			return why != null;
		});
		List<Step> steps = new ArrayList<>();
		if (wanted.remove(Metric.COLUMN_COUNT)) {
			steps.add(new Step(EnumSet.of(Metric.COLUMN_COUNT), "-- column count is known from the result metadata",
					r -> Map.of(Metric.COLUMN_COUNT, Result.of(Metric.COLUMN_COUNT, (long) columns.size()))));
		}
		boolean keys = target != Target.COLUMN;
		Set<Metric> grouped = EnumSet.noneOf(Metric.class);
		for (Metric m : wanted) {
			boolean needsGroups = m == Metric.UNIQUE || m == Metric.DUPLICATED_VALUES
					|| keys && (m == Metric.DISTINCT || m == Metric.DISTINCT_RATIO || m == Metric.DUPLICATE_ROWS || m == Metric.CANDIDATE_KEY);
			if (needsGroups) {
				grouped.add(m);
			}
		}
		wanted.removeAll(grouped);
		boolean top = wanted.remove(Metric.TOP_VALUES);
		boolean histogram = wanted.remove(Metric.HISTOGRAM);
		if (!wanted.isEmpty()) {
			steps.add(aggregate(d, source, target, columns, wanted));
		}
		if (!grouped.isEmpty()) {
			steps.add(groups(source, target, columns, grouped));
		}
		if (top) {
			steps.add(top(source, target, columns, options.topN()));
		}
		if (histogram) {
			steps.add(histogram(d, source, kind, columns.get(0), options.bins()));
		}
		return new Plan(steps, unsupported);
	}

	private static String databaseProblem(Dialect d, Metric m) {
		boolean percentile = m == Metric.P25 || m == Metric.MEDIAN || m == Metric.P75 || m == Metric.P90 || m == Metric.P95
				|| m == Metric.P99;
		if (percentile && d.percentile("x", 0.5) == null) {
			return d + " has no percentile function";
		}
		boolean variance = m == Metric.VAR_POP || m == Metric.VAR_SAMPLE || m == Metric.STDDEV_POP || m == Metric.STDDEV_SAMPLE;
		return variance && !d.hasVariance() ? d + " has no variance function" : null;
	}

	private static Step aggregate(Dialect d, String source, Target target, List<String> columns, Set<Metric> wanted) {
		Set<Metric> metrics = EnumSet.copyOf(wanted);
		String c = columns.get(0);
		Map<String, String> fields = new LinkedHashMap<>();
		for (Metric m : metrics) {
			switch (m) {
			case ROW_COUNT -> fields.put("rows", "COUNT(*)");
			case NON_NULL -> fields.put("nonNull", "COUNT(" + c + ")");
			case NULL_RATIO, COMPLETENESS -> {
				fields.put("rows", "COUNT(*)");
				fields.put("nonNull", "COUNT(" + c + ")");
			}
			case NULL_COUNT -> {
				if (target == Target.COLUMN) {
					fields.put("nulls", "COUNT(*) - COUNT(" + c + ")");
				} else if (target == Target.COMPOSITE) {
					fields.put("nulls", "SUM(CASE WHEN " + String.join(" IS NULL OR ", columns) + " IS NULL THEN 1 ELSE 0 END)");
				} else {
					fields.put("nulls", String.join(" + ", columns.stream().map(x -> "(COUNT(*) - COUNT(" + x + "))").toList()));
				}
			}
			case DISTINCT -> fields.put("distinct", "COUNT(DISTINCT " + c + ")");
			case CANDIDATE_KEY -> {
				fields.put("rows", "COUNT(*)");
				fields.put("nonNull", "COUNT(" + c + ")");
				fields.put("distinct", "COUNT(DISTINCT " + c + ")");
			}
			case DISTINCT_RATIO, DUPLICATE_ROWS -> {
				fields.put("distinct", "COUNT(DISTINCT " + c + ")");
				fields.put("nonNull", "COUNT(" + c + ")");
			}
			// by length: MySQL's padding collations consider '   ' equal to ''
			case EMPTY -> fields.put("EMPTY", "SUM(CASE WHEN " + d.length(c) + " = 0 THEN 1 ELSE 0 END)");
			case BLANK -> fields.put("BLANK", "SUM(CASE WHEN " + d.blankCondition(c) + " THEN 1 ELSE 0 END)");
			case MIN -> fields.put("MIN", "MIN(" + c + ")");
			case MAX -> fields.put("MAX", "MAX(" + c + ")");
			case SUM -> fields.put("SUM", "SUM(" + c + ")");
			case AVG -> fields.put("AVG", "AVG(" + c + ")");
			case VAR_SAMPLE -> fields.put("VAR_SAMPLE", "VAR_SAMP(" + c + ")");
			case VAR_POP -> fields.put("VAR_POP", "VAR_POP(" + c + ")");
			case STDDEV_SAMPLE -> fields.put("STDDEV_SAMPLE", "STDDEV_SAMP(" + c + ")");
			case STDDEV_POP -> fields.put("STDDEV_POP", "STDDEV_POP(" + c + ")");
			case P25 -> fields.put("P25", d.percentile(c, 0.25));
			case MEDIAN -> fields.put("MEDIAN", d.percentile(c, 0.5));
			case P75 -> fields.put("P75", d.percentile(c, 0.75));
			case P90 -> fields.put("P90", d.percentile(c, 0.9));
			case P95 -> fields.put("P95", d.percentile(c, 0.95));
			case P99 -> fields.put("P99", d.percentile(c, 0.99));
			case MIN_LENGTH -> fields.put("MIN_LENGTH", "MIN(" + d.length(c) + ")");
			case MAX_LENGTH -> fields.put("MAX_LENGTH", "MAX(" + d.length(c) + ")");
			case AVG_LENGTH -> fields.put("AVG_LENGTH", "AVG(" + d.length(c) + ")");
			case TRUE_COUNT -> fields.put("TRUE_COUNT", "SUM(CASE WHEN " + c + " THEN 1 ELSE 0 END)");
			case FALSE_COUNT -> fields.put("FALSE_COUNT", "SUM(CASE WHEN NOT " + c + " THEN 1 ELSE 0 END)");
			default -> throw new IllegalStateException(m.name());
			}
		}
		List<String> names = new ArrayList<>(fields.keySet());
		StringBuilder sql = new StringBuilder("SELECT\n");
		for (int i = 0; i < names.size(); i++) {
			sql.append("  ").append(fields.get(names.get(i))).append(" AS dp_").append(i).append(i < names.size() - 1 ? ",\n" : "\n");
		}
		sql.append("FROM ").append(source);
		String text = sql.toString();
		return new Step(metrics, text, runner -> {
			Object[] row = runner.query(text).get(0);
			Map<String, Object> v = new LinkedHashMap<>();
			for (int i = 0; i < names.size(); i++) {
				v.put(names.get(i), row[i]);
			}
			Map<Metric, Result> out = new LinkedHashMap<>();
			for (Metric m : metrics) {
				out.put(m, switch (m) {
				case ROW_COUNT -> Result.of(m, number(v.get("rows")));
				case NON_NULL -> Result.of(m, number(v.get("nonNull")));
				case NULL_COUNT -> Result.of(m, number(v.get("nulls")));
				case DISTINCT -> Result.of(m, number(v.get("distinct")));
				case NULL_RATIO -> ratio(m, number(v.get("rows")) - number(v.get("nonNull")), number(v.get("rows")));
				case COMPLETENESS -> ratio(m, number(v.get("nonNull")), number(v.get("rows")));
				case DISTINCT_RATIO -> ratio(m, number(v.get("distinct")), number(v.get("nonNull")));
				case DUPLICATE_ROWS -> Result.of(m, number(v.get("nonNull")) - number(v.get("distinct")));
				case CANDIDATE_KEY -> Result.of(m, number(v.get("rows")) > 0 && number(v.get("rows")) == number(v.get("distinct")) ? "Yes" : "No");
				case EMPTY, BLANK, TRUE_COUNT, FALSE_COUNT -> Result.of(m, number(v.get(m.name())));
				default -> Result.of(m, v.get(m.name()) == null ? "n/a" : v.get(m.name()),
						"computed by the database (its precision and collation)");
				});
			}
			return out;
		});
	}

	private static Step groups(String source, Target target, List<String> columns, Set<Metric> metrics) {
		String list = String.join(", ", columns);
		String where = target == Target.COLUMN ? "\n  WHERE " + columns.get(0) + " IS NOT NULL" : "";
		String sql = "SELECT COUNT(*) AS dp_distinct,\n  SUM(CASE WHEN dp_n = 1 THEN 1 ELSE 0 END) AS dp_unique,\n"
				+ "  SUM(CASE WHEN dp_n > 1 THEN 1 ELSE 0 END) AS dp_duplicated,\n  SUM(dp_n) AS dp_rows"
				+ (metrics.contains(Metric.CANDIDATE_KEY) ? ",\n  SUM(CASE WHEN dp_null = 1 THEN dp_n ELSE 0 END) AS dp_nullrows" : "")
				+ "\nFROM (\n  SELECT COUNT(*) AS dp_n"
				+ (metrics.contains(Metric.CANDIDATE_KEY)
						? ", MAX(CASE WHEN " + String.join(" IS NULL OR ", columns) + " IS NULL THEN 1 ELSE 0 END) AS dp_null"
						: "")
				+ "\n  FROM " + source + where + "\n  GROUP BY " + list + "\n) dp_g";
		return new Step(metrics, sql, runner -> {
			Object[] row = runner.query(sql).get(0);
			long distinct = number(row[0]), unique = number(row[1]), duplicated = number(row[2]), rows = number(row[3]);
			Map<Metric, Result> out = new LinkedHashMap<>();
			for (Metric m : metrics) {
				out.put(m, switch (m) {
				case DISTINCT -> Result.of(m, distinct);
				case UNIQUE -> Result.of(m, unique);
				case DUPLICATED_VALUES -> Result.of(m, duplicated);
				case DUPLICATE_ROWS -> Result.of(m, rows - distinct);
				case DISTINCT_RATIO -> ratio(m, distinct, rows);
				case CANDIDATE_KEY -> Result.of(m, rows > 0 && rows == distinct && number(row[4]) == 0 ? "Yes" : "No");
				default -> throw new IllegalStateException(m.name());
				});
			}
			return out;
		});
	}

	private static Step top(String source, Target target, List<String> columns, int n) {
		String list = String.join(", ", columns);
		String where = target == Target.COLUMN ? "\nWHERE " + columns.get(0) + " IS NOT NULL" : "";
		String sql = "SELECT " + list + ", COUNT(*) AS dp_n\nFROM " + source + where + "\nGROUP BY " + list
				+ "\nORDER BY dp_n DESC, " + list + "\nLIMIT " + n;
		return new Step(EnumSet.of(Metric.TOP_VALUES), sql, runner -> {
			List<Result.Row> rows = new ArrayList<>();
			for (Object[] row : runner.query(sql)) {
				List<String> parts = new ArrayList<>();
				for (int i = 0; i < columns.size(); i++) {
					parts.add(Values.display(row[i]));
				}
				rows.add(new Result.Row(String.join(" | ", parts), number(row[columns.size()])));
			}
			return Map.of(Metric.TOP_VALUES, Result.table(Metric.TOP_VALUES, rows, "top " + n));
		});
	}

	private static Step histogram(Dialect d, String source, Kind kind, String c, int bins) {
		String range = "SELECT MIN(" + c + "), MAX(" + c + ")\nFROM " + source;
		Set<Metric> metrics = EnumSet.of(Metric.HISTOGRAM);
		if (kind == Kind.TEMPORAL) {
			return new Step(metrics, range + ";\n-- then: counts grouped by a calendar unit chosen from that range", runner -> {
				Object[] mm = runner.query(range).get(0);
				if (mm[0] == null) {
					return Map.of(Metric.HISTOGRAM, Result.table(Metric.HISTOGRAM, List.of(), "no dates"));
				}
				var low = Temporal.wallClock(mm[0]);
				var high = Temporal.wallClock(mm[1]);
				Temporal.Unit unit = low == null || high == null ? Temporal.Unit.MONTH : Temporal.unitFor(low, high);
				String bucket = d.bucket(c, unit);
				List<Result.Row> rows = new ArrayList<>();
				for (Object[] row : runner.query("SELECT " + bucket + " AS dp_b, COUNT(*) AS dp_n\nFROM " + source + "\nWHERE " + c
						+ " IS NOT NULL\nGROUP BY " + bucket + "\nORDER BY dp_b\nLIMIT 1001")) {
					rows.add(new Result.Row(Values.display(row[0]), number(row[1])));
				}
				String note = "by " + unit.name().toLowerCase();
				if (rows.size() > 1000) {
					rows.remove(1000);
					note += "; first 1000 periods only, later ones are not shown";
				}
				return Map.of(Metric.HISTOGRAM, Result.table(Metric.HISTOGRAM, rows, note));
			});
		}
		return new Step(metrics, range + ";\n-- then: COUNT(*) grouped into " + bins + " equal-width bins of that range", runner -> {
			Object[] mm = runner.query(range).get(0);
			BigDecimal min = Values.decimal(mm[0]), max = Values.decimal(mm[1]);
			if (min == null || max == null) {
				return Map.of(Metric.HISTOGRAM, Result.table(Metric.HISTOGRAM, List.of(), "no finite numbers"));
			}
			if (min.compareTo(max) == 0) {
				Object n = runner.query("SELECT COUNT(" + c + ")\nFROM " + source).get(0)[0];
				return Map.of(Metric.HISTOGRAM, Result.table(Metric.HISTOGRAM,
						List.of(new Result.Row(Values.display(min), number(n))), "single value"));
			}
			String lo = min.toPlainString(), width = max.subtract(min).toPlainString();
			String bin = "CASE WHEN " + c + " >= " + max.toPlainString() + " THEN " + (bins - 1) + " ELSE "
					+ d.floor("(" + c + " - (" + lo + ")) * " + bins + ".0 / " + width) + " END";
			Map<Long, Long> counts = new LinkedHashMap<>();
			for (Object[] row : runner.query("SELECT " + bin + " AS dp_b, COUNT(*) AS dp_n\nFROM " + source + "\nWHERE " + c
					+ " IS NOT NULL\nGROUP BY " + bin + "\nORDER BY dp_b")) {
				counts.merge(number(row[0]), number(row[1]), Long::sum);
			}
			BigDecimal step = max.subtract(min).divide(BigDecimal.valueOf(bins), MathContext.DECIMAL128);
			List<Result.Row> rows = new ArrayList<>();
			for (int i = 0; i < bins; i++) {
				BigDecimal from = min.add(step.multiply(BigDecimal.valueOf(i))).round(new MathContext(12)).stripTrailingZeros();
				BigDecimal to = i == bins - 1 ? max
						: min.add(step.multiply(BigDecimal.valueOf(i + 1L))).round(new MathContext(12)).stripTrailingZeros();
				rows.add(new Result.Row(from.toPlainString() + " … " + to.toPlainString(), counts.getOrDefault((long) i, 0L)));
			}
			return Map.of(Metric.HISTOGRAM, Result.table(Metric.HISTOGRAM, rows, ""));
		});
	}

	private static Result ratio(Metric m, long part, long whole) {
		return whole == 0 ? Result.of(m, "n/a", "no rows")
				: Result.of(m, BigDecimal.valueOf(part).divide(BigDecimal.valueOf(whole), 6, RoundingMode.HALF_UP));
	}

	/** Aggregates over zero rows come back as NULL. */
	static long number(Object v) {
		return v == null ? 0 : ((Number) v).longValue();
	}
}
