package dev.dataprofiler.core;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;

/** Equality and conversion rules shared by every calculation. */
public final class Values {
	/** A cell whose value is not in memory (for example an unloaded LOB). Not NULL. */
	public static final Object UNAVAILABLE = new Object() {
		@Override
		public String toString() {
			return "<not loaded>";
		}
	};

	private static final Object NAN = "NaN";

	private Values() {
	}

	/**
	 * Equality key: 1, 1L, 1.0 and 1.00 are the same number; NaN equals NaN (as PostgreSQL does);
	 * -0.0 equals 0.0; byte arrays compare by content; strings compare exactly (database collations may differ).
	 */
	public static Object key(Object v) {
		if (v instanceof String || v == null) {
			return v;
		}
		if (v instanceof Integer || v instanceof Short || v instanceof Byte) {
			return ((Number) v).longValue();
		}
		if (v instanceof Float f && Float.isFinite(f)) {
			return normalize(new BigDecimal(Float.toString(f))); // 0.1f is the number 0.1, not 0.10000000149011612
		}
		if (v instanceof Double || v instanceof Float) {
			double d = ((Number) v).doubleValue();
			if (Double.isNaN(d)) {
				return NAN;
			}
			if (Double.isInfinite(d)) {
				return d;
			}
			return normalize(BigDecimal.valueOf(d));
		}
		if (v instanceof BigDecimal b) {
			return normalize(b);
		}
		if (v instanceof BigInteger b) {
			return b.bitLength() < 64 ? (Object) b.longValue() : new BigDecimal(b).stripTrailingZeros();
		}
		if (v instanceof byte[] bytes) {
			return ByteBuffer.wrap(bytes);
		}
		return v;
	}

	private static Object normalize(BigDecimal b) {
		BigDecimal s = b.signum() == 0 ? BigDecimal.ZERO : b.stripTrailingZeros();
		if (s.scale() <= 0) {
			try {
				return s.longValueExact(); // 19-digit values too, so a Long and a BigDecimal of the same number are equal
			} catch (ArithmeticException tooBig) {
				return s;
			}
		}
		return s;
	}

	/** The number as BigDecimal, or null for NaN, infinity and non-numbers. */
	public static BigDecimal decimal(Object v) {
		if (v instanceof BigDecimal b) {
			return b;
		}
		if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte) {
			return BigDecimal.valueOf(((Number) v).longValue());
		}
		if (v instanceof BigInteger b) {
			return new BigDecimal(b);
		}
		if (v instanceof Number n) {
			double d = n.doubleValue();
			return Double.isFinite(d) ? BigDecimal.valueOf(d) : null;
		}
		return null;
	}

	public static String display(Object v) {
		if (v == null) {
			return "NULL";
		}
		if (v instanceof BigDecimal b) {
			return b.toPlainString();
		}
		if (v instanceof ByteBuffer b) {
			return "<" + b.remaining() + " bytes>";
		}
		if (v instanceof byte[] b) {
			return "<" + b.length + " bytes>";
		}
		return v.toString();
	}
}
