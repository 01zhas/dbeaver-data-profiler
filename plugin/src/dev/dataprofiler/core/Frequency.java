package dev.dataprofiler.core;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** The one place that counts values: used by uniqueness metrics, top values, and charts. */
public final class Frequency {
	/** Thrown instead of silently approximating. */
	public static final class LimitExceeded extends RuntimeException {
		private static final long serialVersionUID = 1L;

		LimitExceeded(int limit) {
			super("More than " + limit + " distinct values: exact result needs more memory than the limit allows");
		}
	}

	/** Distinct values, and (only when asked) how often each occurs. */
	public record Counts(long participating, long distinct, Map<Object, long[]> map) {
		public long unique() {
			return map.values().stream().filter(c -> c[0] == 1).count();
		}

		public long duplicated() {
			return map.values().stream().filter(c -> c[0] > 1).count();
		}

		public List<Result.Row> top(int n) {
			Comparator<Map.Entry<Object, long[]>> order = Comparator
					.<Map.Entry<Object, long[]>>comparingLong(e -> e.getValue()[0]).reversed()
					.thenComparing(e -> label(e.getKey()));
			return map.entrySet().stream().sorted(order).limit(n)
					.map(e -> new Result.Row(label(e.getKey()), e.getValue()[0])).toList();
		}

		private static String label(Object key) {
			if (key instanceof Tuple t) {
				return String.join(" | ", Arrays.stream(t.parts).map(Values::display).toList());
			}
			return Values.display(key);
		}
	}

	/** A composite key. */
	record Tuple(Object[] parts) {
		@Override
		public boolean equals(Object o) {
			return o instanceof Tuple t && Arrays.equals(parts, t.parts);
		}

		@Override
		public int hashCode() {
			return Arrays.hashCode(parts);
		}
	}

	private Frequency() {
	}

	/**
	 * @param columns   one array per key column, all of the same length
	 * @param skipNulls single column: NULL does not take part (as COUNT(DISTINCT c)); keys and rows keep NULL
	 * @param withCounts false keeps only a set, which is cheaper when only the distinct count is wanted
	 */
	public static Counts count(Object[][] columns, boolean skipNulls, boolean withCounts, int limit, BooleanSupplier cancelled) {
		int rows = columns.length == 0 ? 0 : columns[0].length;
		Map<Object, long[]> map = withCounts ? new HashMap<>() : Map.of();
		Set<Object> set = withCounts ? null : new HashSet<>();
		long participating = 0;
		for (int r = 0; r < rows; r++) {
			Cancel.check(r, cancelled);
			Object key;
			if (columns.length == 1) {
				Object v = columns[0][r];
				if (v == null && skipNulls) {
					continue;
				}
				key = Values.key(v);
			} else {
				Object[] parts = new Object[columns.length];
				for (int c = 0; c < columns.length; c++) {
					parts[c] = Values.key(columns[c][r]);
				}
				key = new Tuple(parts);
			}
			participating++;
			if (withCounts) {
				long[] n = map.get(key);
				if (n == null) {
					if (map.size() >= limit) {
						throw new LimitExceeded(limit);
					}
					map.put(key, new long[] { 1 });
				} else {
					n[0]++;
				}
			} else if (set.add(key) && set.size() > limit) {
				throw new LimitExceeded(limit);
			}
		}
		return new Counts(participating, withCounts ? map.size() : set.size(), map);
	}
}
