package dev.dataprofiler.core;

import java.util.EnumSet;
import java.util.Set;

/** Every metric, its exact definition (shown as tooltip and in docs/METRICS.md) and where it applies. */
public enum Metric {
	ROW_COUNT("Row count", "All rows, including NULL."),
	COLUMN_COUNT("Column count", "Columns of the dataset."),
	NON_NULL("Non-NULL count", "Rows whose value is not NULL."),
	NULL_COUNT("NULL count", "Column: NULL values. Dataset: NULL cells. Composite key: rows with any NULL part."),
	NULL_RATIO("NULL ratio", "NULL count / row count."),
	COMPLETENESS("Completeness", "Non-NULL count / row count."),
	EMPTY("Empty strings", "Strings of length 0 (NULL is not an empty string)."),
	BLANK("Whitespace-only", "Non-empty strings made of whitespace only."),
	DISTINCT("Distinct", "Different values. Column: NULL excluded. Composite key and rows: NULL is a value, as in GROUP BY."),
	DISTINCT_RATIO("Distinct ratio", "Distinct / the number of rows that take part."),
	UNIQUE("Unique (once)", "Values that occur exactly once."),
	DUPLICATE_ROWS("Duplicate occurrences", "Occurrences beyond the first: participating rows - distinct."),
	DUPLICATED_VALUES("Duplicated values", "Different values that occur more than once."),
	CANDIDATE_KEY("Candidate key", "Yes when there are rows, no NULL part and no duplicate."),
	MIN("Minimum", "Smallest non-NULL value."),
	MAX("Maximum", "Largest non-NULL value."),
	SUM("Sum", "Exact sum of finite values."),
	AVG("Average", "Sum / count of finite values."),
	VAR_SAMPLE("Variance (sample)", "Sum of squared deviations / (n - 1)."),
	VAR_POP("Variance (population)", "Sum of squared deviations / n."),
	STDDEV_SAMPLE("Std. deviation (sample)", "Square root of the sample variance."),
	STDDEV_POP("Std. deviation (population)", "Square root of the population variance."),
	P25("P25", "Continuous percentile (linear interpolation, as PERCENTILE_CONT)."),
	MEDIAN("Median (P50)", "Continuous 50th percentile."),
	P75("P75", "Continuous percentile."),
	P90("P90", "Continuous percentile."),
	P95("P95", "Continuous percentile."),
	P99("P99", "Continuous percentile."),
	MIN_LENGTH("Min length", "Shortest string, in Unicode code points."),
	MAX_LENGTH("Max length", "Longest string, in Unicode code points."),
	AVG_LENGTH("Avg length", "Mean string length, in code points."),
	TRUE_COUNT("True count", "Values equal to true."),
	FALSE_COUNT("False count", "Values equal to false."),
	TOP_VALUES("Top values", "Most frequent values with their counts; ties ordered by value text."),
	HISTOGRAM("Histogram", "Equal-width bins between minimum and maximum; the last bin includes the maximum.");

	/** What is being analysed. */
	public enum Target {
		DATASET, COLUMN, COMPOSITE
	}

	public final String label;
	public final String definition;

	Metric(String label, String definition) {
		this.label = label;
		this.definition = definition;
	}

	private static final Set<Metric> DATASET = EnumSet.of(ROW_COUNT, COLUMN_COUNT, NULL_COUNT, DISTINCT, DUPLICATE_ROWS,
			DUPLICATED_VALUES);
	private static final Set<Metric> COMPOSITE = EnumSet.of(ROW_COUNT, NULL_COUNT, DISTINCT, DISTINCT_RATIO, UNIQUE,
			DUPLICATE_ROWS, DUPLICATED_VALUES, CANDIDATE_KEY, TOP_VALUES);
	private static final Set<Metric> ANY_COLUMN = EnumSet.of(ROW_COUNT, NON_NULL, NULL_COUNT, NULL_RATIO, COMPLETENESS,
			DISTINCT, DISTINCT_RATIO, UNIQUE, DUPLICATE_ROWS, DUPLICATED_VALUES, CANDIDATE_KEY, TOP_VALUES);

	public boolean applies(Target target, Kind kind) {
		return switch (target) {
		case DATASET -> DATASET.contains(this);
		case COMPOSITE -> COMPOSITE.contains(this);
		case COLUMN -> ANY_COLUMN.contains(this) || switch (kind) {
		case NUMERIC -> ordinal() >= MIN.ordinal() && ordinal() <= P99.ordinal() || this == HISTOGRAM;
		case STRING -> this == EMPTY || this == BLANK || this == MIN || this == MAX || this == MIN_LENGTH
				|| this == MAX_LENGTH || this == AVG_LENGTH;
		case TEMPORAL -> this == MIN || this == MAX || this == HISTOGRAM;
		case BOOLEAN -> this == TRUE_COUNT || this == FALSE_COUNT;
		case OTHER -> false;
		};
		};
	}

	public static Set<Metric> preset(String name) {
		return switch (name) {
		case "Quick Count" -> EnumSet.of(ROW_COUNT);
		case "Uniqueness" -> EnumSet.of(ROW_COUNT, DISTINCT, DISTINCT_RATIO, UNIQUE, DUPLICATE_ROWS, DUPLICATED_VALUES,
				CANDIDATE_KEY);
		case "Completeness" -> EnumSet.of(ROW_COUNT, NON_NULL, NULL_COUNT, NULL_RATIO, COMPLETENESS, EMPTY, BLANK);
		case "Numeric Statistics" -> EnumSet.of(MIN, MAX, SUM, AVG, MEDIAN);
		case "Distribution" -> EnumSet.of(TOP_VALUES, HISTOGRAM);
		case "Advanced Statistics" -> EnumSet.of(VAR_SAMPLE, VAR_POP, STDDEV_SAMPLE, STDDEV_POP, P25, MEDIAN, P75, P90,
				P95, P99);
		case "Full Profile" -> EnumSet.allOf(Metric.class);
		default -> EnumSet.noneOf(Metric.class);
		};
	}

	public static final String[] PRESETS = { "Quick Count", "Uniqueness", "Completeness", "Numeric Statistics",
			"Distribution", "Advanced Statistics", "Full Profile", "Custom" };
}
