package dev.dataprofiler.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Bounded cache of finished metric results (small values only, never raw data). The scope string must
 * change whenever the answer could: result revision, source, columns, target and options.
 */
public final class ResultCache {
	private final int capacity;
	private final Map<String, Result> map;

	public ResultCache(int capacity) {
		this.capacity = capacity;
		this.map = new LinkedHashMap<>(64, 0.75f, true) {
			private static final long serialVersionUID = 1L;

			@Override
			protected boolean removeEldestEntry(Map.Entry<String, Result> eldest) {
				return size() > ResultCache.this.capacity;
			}
		};
	}

	/** Returns cached results and calls {@code compute} only for the metrics that are missing. */
	public Map<Metric, Result> fill(String scope, Set<Metric> metrics, Function<Set<Metric>, Map<Metric, Result>> compute) {
		Map<Metric, Result> out = new LinkedHashMap<>();
		Set<Metric> missing = new java.util.LinkedHashSet<>();
		for (Metric m : metrics) {
			Result r = get(scope, m);
			if (r == null) {
				missing.add(m);
			} else {
				out.put(m, r);
			}
		}
		if (!missing.isEmpty()) {
			Map<Metric, Result> fresh = compute.apply(missing);
			fresh.values().forEach(r -> put(scope, r));
			out.putAll(fresh);
		}
		return out;
	}

	public synchronized Result get(String scope, Metric m) {
		Result r = map.get(scope + '|' + m);
		return r == null ? null : r.status() == Result.Status.COMPLETED ? r.withStatus(Result.Status.CACHED) : r;
	}

	/** Only definitive answers are kept; failures and cancellations may succeed next time. */
	public synchronized void put(String scope, Result r) {
		if (r.status() == Result.Status.COMPLETED || r.status() == Result.Status.UNSUPPORTED) {
			map.put(scope + '|' + r.metric(), r);
		}
	}

	public synchronized void clear() {
		map.clear();
	}

	public synchronized int size() {
		return map.size();
	}
}
