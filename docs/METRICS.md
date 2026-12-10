# Metric definitions

The same text is shown as a tooltip in the panel.

| Metric | Definition |
|---|---|
| Row count | All rows, including NULL. |
| Column count | Columns of the dataset. |
| Non-NULL count | Rows whose value is not NULL. |
| NULL count | Column: NULL values. Dataset: NULL cells. Composite key: rows with any NULL part. |
| NULL ratio | NULL count / row count. |
| Completeness | Non-NULL count / row count. |
| Empty strings | Strings of length 0 (NULL is not an empty string). |
| Whitespace-only | Non-empty strings made of whitespace only. |
| Distinct | Different values. Column: NULL excluded. Composite key and rows: NULL is a value, as in GROUP BY. |
| Distinct ratio | Distinct / the number of rows that take part. |
| Unique (once) | Values that occur exactly once. |
| Duplicate occurrences | Occurrences beyond the first: participating rows - distinct. |
| Duplicated values | Different values that occur more than once. |
| Candidate key | Yes when there are rows, no NULL part and no duplicate. |
| Minimum | Smallest non-NULL value. |
| Maximum | Largest non-NULL value. |
| Sum | Exact sum of finite values. |
| Average | Sum / count of finite values. |
| Variance (sample) | Sum of squared deviations / (n - 1). |
| Variance (population) | Sum of squared deviations / n. |
| Std. deviation (sample) | Square root of the sample variance. |
| Std. deviation (population) | Square root of the population variance. |
| P25 | Continuous percentile (linear interpolation, as PERCENTILE_CONT). |
| Median (P50) | Continuous 50th percentile. |
| P75 | Continuous percentile. |
| P90 | Continuous percentile. |
| P95 | Continuous percentile. |
| P99 | Continuous percentile. |
| Min length | Shortest string, in Unicode code points. |
| Max length | Longest string, in Unicode code points. |
| Avg length | Mean string length, in code points. |
| True count | Values equal to true. |
| False count | Values equal to false. |
| Top values | Most frequent values with their counts; ties ordered by value text. |
| Histogram | Equal-width bins between minimum and maximum; the last bin includes the maximum. |

## Example

Values `A, A, B, C, C`: row count 5, distinct 3, unique (once) 1, duplicate occurrences 2, duplicated values 2.

## NULL, NaN and precision

- NULL is excluded from column statistics and counted separately. In composite keys and whole rows it is a value, as in `GROUP BY`.
- NaN and infinities are excluded from numeric statistics, and the result says how many.
- Local sums and averages use `BigDecimal`; large integers and decimals are not rounded through `double`.
- Database results follow the database: its collation, numeric precision and function definitions. They can differ from local results, for example for case-insensitive collations.

## Chart aggregations and dates

None, COUNT(*), COUNT(column), COUNT DISTINCT, SUM, AVG, MEDIAN (continuous), MIN, MAX. Dates group by minute, hour, day, ISO week (Monday), month, quarter or year, using the value's own wall-clock time; no time-zone conversion.

Box plots show quartiles and median; whiskers are the true minimum and maximum (outliers are not separated).
