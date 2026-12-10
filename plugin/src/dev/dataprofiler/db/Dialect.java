package dev.dataprofiler.db;

import java.util.Locale;

import dev.dataprofiler.core.Temporal;

/** The few places where the supported databases differ. */
public enum Dialect {
	POSTGRESQL, MYSQL, STARROCKS, SQLITE;

	/** From DBeaver's driver / provider ids; null when the database is not supported in database mode. */
	public static Dialect of(String providerId, String driverId) {
		String id = (providerId + " " + driverId).toLowerCase(Locale.ROOT);
		if (id.contains("starrocks")) {
			return STARROCKS;
		}
		if (id.contains("postgres")) {
			return POSTGRESQL;
		}
		if (id.contains("mysql") || id.contains("mariadb")) {
			return MYSQL;
		}
		if (id.contains("sqlite")) {
			return SQLITE;
		}
		return null;
	}

	public String quote(String identifier) {
		String q = this == MYSQL || this == STARROCKS ? "`" : "\"";
		return q + identifier.replace(q, q + q) + q;
	}

	/** Percentile of a column, or null when the database has no usable function. */
	String percentile(String column, double fraction) {
		return switch (this) {
		case POSTGRESQL -> "percentile_cont(" + fraction + ") WITHIN GROUP (ORDER BY " + column + ")";
		case STARROCKS -> "percentile_cont(" + column + ", " + fraction + ")";
		default -> null;
		};
	}

	boolean hasVariance() {
		return this != SQLITE;
	}

	String length(String column) {
		return (this == SQLITE ? "length(" : "char_length(") + column + ")";
	}

	String blankCondition(String column) {
		return switch (this) {
		case POSTGRESQL -> column + " ~ '^\\s+$'";
		case MYSQL -> column + " REGEXP '^[[:space:]]+$'";
		case STARROCKS -> column + " REGEXP '^[[:space:]]+$'";
		case SQLITE -> column + " <> '' AND trim(" + column + ", ' ' || char(9, 10, 11, 12, 13)) = ''";
		};
	}

	/** floor of a non-negative expression. */
	String floor(String expression) {
		return this == SQLITE ? "CAST(" + expression + " AS INTEGER)" : "floor(" + expression + ")";
	}

	String random() {
		return this == MYSQL || this == STARROCKS ? "rand()" : "random()";
	}

	/** Start of the calendar bucket, evaluated in the database session's time zone. Weeks start on Monday. */
	public String bucket(String c, Temporal.Unit unit) {
		String u = unit.name().toLowerCase(Locale.ROOT);
		return switch (this) {
		case POSTGRESQL, STARROCKS -> "date_trunc('" + u + "', " + c + ")";
		case MYSQL -> switch (unit) {
		case MINUTE -> "DATE_FORMAT(" + c + ", '%Y-%m-%d %H:%i')";
		case HOUR -> "DATE_FORMAT(" + c + ", '%Y-%m-%d %H:00')";
		case DAY -> "DATE(" + c + ")";
		case WEEK -> "DATE_SUB(DATE(" + c + "), INTERVAL WEEKDAY(" + c + ") DAY)";
		case MONTH -> "DATE_FORMAT(" + c + ", '%Y-%m')";
		case QUARTER -> "CONCAT(YEAR(" + c + "), '-Q', QUARTER(" + c + "))";
		case YEAR -> "YEAR(" + c + ")";
		};
		case SQLITE -> switch (unit) {
		case MINUTE -> "strftime('%Y-%m-%d %H:%M', " + c + ")";
		case HOUR -> "strftime('%Y-%m-%d %H:00', " + c + ")";
		case DAY -> "date(" + c + ")";
		case WEEK -> "date(" + c + ", 'weekday 0', '-6 days')";
		case MONTH -> "strftime('%Y-%m', " + c + ")";
		case QUARTER -> "strftime('%Y', " + c + ") || '-Q' || ((CAST(strftime('%m', " + c + ") AS INTEGER) + 2) / 3)";
		case YEAR -> "strftime('%Y', " + c + ")";
		};
		};
	}
}
