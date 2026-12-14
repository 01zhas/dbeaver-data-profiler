package dev.dataprofiler.core;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

/**
 * Calendar bucketing. Values are bucketed by their wall-clock time: zone-less values as they are,
 * values with an offset in that offset, instants in the JVM zone (the one the grid displays).
 * Weeks start on Monday (ISO).
 */
public final class Temporal {
	public enum Unit {
		MINUTE, HOUR, DAY, WEEK, MONTH, QUARTER, YEAR
	}

	private Temporal() {
	}

	/** The wall-clock time, or null if the value is not a date or timestamp. */
	public static LocalDateTime wallClock(Object v) {
		if (v instanceof java.sql.Timestamp t) {
			return t.toLocalDateTime();
		}
		if (v instanceof java.sql.Date d) {
			return d.toLocalDate().atStartOfDay();
		}
		if (v instanceof java.sql.Time) {
			return null;
		}
		if (v instanceof java.util.Date d) {
			return LocalDateTime.ofInstant(d.toInstant(), ZoneId.systemDefault());
		}
		if (v instanceof LocalDateTime t) {
			return t;
		}
		if (v instanceof LocalDate d) {
			return d.atStartOfDay();
		}
		if (v instanceof OffsetDateTime t) {
			return t.toLocalDateTime();
		}
		if (v instanceof ZonedDateTime t) {
			return t.toLocalDateTime();
		}
		if (v instanceof Instant i) {
			return LocalDateTime.ofInstant(i, ZoneId.systemDefault());
		}
		if (v instanceof String s) {
			return parse(s);
		}
		return null;
	}

	/** ISO text, which is how SQLite returns dates. */
	private static LocalDateTime parse(String s) {
		if (s.length() < 10 || s.charAt(4) != '-') {
			return null;
		}
		String iso = s.replace(' ', 'T');
		try {
			return s.length() == 10 ? LocalDate.parse(s).atStartOfDay() : LocalDateTime.parse(iso);
		} catch (java.time.format.DateTimeParseException e) {
			try { // with a zone or offset ("...Z", "...+02:00"): bucketed by its own wall-clock time, as OffsetDateTime values are
				return OffsetDateTime.parse(iso).toLocalDateTime();
			} catch (java.time.format.DateTimeParseException again) {
				return null;
			}
		}
	}

	public static LocalDateTime truncate(LocalDateTime t, Unit unit) {
		return switch (unit) {
		case MINUTE -> t.truncatedTo(ChronoUnit.MINUTES);
		case HOUR -> t.truncatedTo(ChronoUnit.HOURS);
		case DAY -> t.truncatedTo(ChronoUnit.DAYS);
		case WEEK -> t.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay();
		case MONTH -> t.toLocalDate().withDayOfMonth(1).atStartOfDay();
		case QUARTER -> LocalDate.of(t.getYear(), (t.getMonthValue() - 1) / 3 * 3 + 1, 1).atStartOfDay();
		case YEAR -> LocalDate.of(t.getYear(), 1, 1).atStartOfDay();
		};
	}

	public static String label(LocalDateTime bucket, Unit unit) {
		return switch (unit) {
		case MINUTE, HOUR -> bucket.toLocalDate() + " " + String.format("%02d:%02d", bucket.getHour(), bucket.getMinute());
		case DAY, WEEK -> bucket.toLocalDate().toString();
		case MONTH -> String.format("%d-%02d", bucket.getYear(), bucket.getMonthValue());
		case QUARTER -> bucket.getYear() + "-Q" + ((bucket.getMonthValue() - 1) / 3 + 1);
		case YEAR -> Integer.toString(bucket.getYear());
		};
	}

	/** The finest unit that keeps the span under about 60 buckets. */
	public static Unit unitFor(LocalDateTime min, LocalDateTime max) {
		long minutes = ChronoUnit.MINUTES.between(min, max);
		long days = minutes / 1440;
		return minutes <= 60 ? Unit.MINUTE : days <= 2 ? Unit.HOUR : days <= 60 ? Unit.DAY : days <= 420 ? Unit.WEEK
				: days <= 1830 ? Unit.MONTH : days <= 5500 ? Unit.QUARTER : Unit.YEAR;
	}

	static Result distribution(Object[] values, BooleanSupplier cancelled) {
		LocalDateTime min = null, max = null;
		long other = 0;
		for (Object v : values) {
			LocalDateTime t = wallClock(v);
			if (t == null && v != null) {
				other++;
			}
			if (t != null) {
				min = min == null || t.isBefore(min) ? t : min;
				max = max == null || t.isAfter(max) ? t : max;
			}
		}
		if (min == null) {
			return Result.table(Metric.HISTOGRAM, List.of(), "no dates");
		}
		Unit unit = unitFor(min, max);
		Map<LocalDateTime, long[]> buckets = new TreeMap<>();
		for (int r = 0; r < values.length; r++) {
			Cancel.check(r, cancelled);
			LocalDateTime t = wallClock(values[r]);
			if (t != null) {
				buckets.computeIfAbsent(truncate(t, unit), k -> new long[1])[0]++;
			}
		}
		return Result.table(Metric.HISTOGRAM,
				buckets.entrySet().stream().map(e -> new Result.Row(label(e.getKey(), unit), e.getValue()[0])).toList(),
				"by " + unit.name().toLowerCase() + "; empty periods are not listed"
						+ (other == 0 ? "" : "; " + other + " values are not dates"));
	}
}
