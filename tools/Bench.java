import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Random;
import java.util.Set;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.LocalEngine;
import dev.dataprofiler.core.Metric;
import dev.dataprofiler.core.ResultCache;

/**
 * Headless engine benchmark: java -cp build/classes tools/Bench.java
 * Measures computation only (no UI snapshot, no rendering). 5 warm-up runs, 30 measured; ms as p50 / p95 / p99.
 */
public class Bench {
	public static void main(String[] args) {
		System.out.printf("JVM %s, %s %s, %d CPUs, max heap %d MB%n", System.getProperty("java.version"), System.getProperty("os.name"),
				System.getProperty("os.arch"), Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() >> 20);
		System.out.println("| rows | operation | p50 | p95 | p99 | allocated MB |");
		System.out.println("|---|---|---|---|---|---|");
		for (int rows : new int[] { 200, 2_000, 10_000, 100_000, 1_000_000 }) {
			Random random = new Random(42);
			Object[] ints = new Object[rows], decimals = new Object[rows], categories = new Object[rows], unique = new Object[rows];
			for (int i = 0; i < rows; i++) {
				ints[i] = i % 20 == 0 ? null : Integer.valueOf(random.nextInt(1000));
				decimals[i] = BigDecimal.valueOf(random.nextInt(10_000_000), 2);
				categories[i] = "category-" + random.nextInt(50);
				unique[i] = "id-" + i;
			}
			run(rows, "row count", () -> local(rows, Kind.NUMERIC, ints, EnumSet.of(Metric.ROW_COUNT)));
			run(rows, "NULL count (int)", () -> local(rows, Kind.NUMERIC, ints, EnumSet.of(Metric.ROW_COUNT, Metric.NULL_COUNT)));
			run(rows, "exact distinct (int, 1000 values)", () -> local(rows, Kind.NUMERIC, ints, EnumSet.of(Metric.DISTINCT)));
			run(rows, "exact distinct (string, all unique)", () -> local(rows, Kind.STRING, unique, EnumSet.of(Metric.DISTINCT)));
			run(rows, "numeric statistics + median (decimal)",
					() -> local(rows, Kind.NUMERIC, decimals, Metric.preset("Numeric Statistics")));
			run(rows, "bar chart SUM by 50 categories", () -> Charts.build(
					Charts.Spec.of(Charts.Type.BAR, Charts.Agg.SUM, Kind.STRING), categories, decimals, null, "c", "v", () -> false));
			ResultCache cache = new ResultCache(10);
			cache.fill("k", EnumSet.of(Metric.DISTINCT), m -> local(rows, Kind.STRING, unique, m));
			run(rows, "cached metric", () -> cache.fill("k", EnumSet.of(Metric.DISTINCT), m -> {
				throw new AssertionError("recomputed");
			}));
		}
	}

	private static java.util.Map<Metric, dev.dataprofiler.core.Result> local(int rows, Kind kind, Object[] values, Set<Metric> metrics) {
		return LocalEngine.run(Metric.Target.COLUMN, kind, rows, new Object[][] { values }, metrics, LocalEngine.Options.defaults(),
				() -> false, new LocalEngine.Work());
	}

	private static void run(int rows, String name, Runnable work) {
		for (int i = 0; i < 5; i++) {
			work.run();
		}
		var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
		long before = threads.getCurrentThreadAllocatedBytes();
		double[] ms = new double[30];
		for (int i = 0; i < ms.length; i++) {
			long t0 = System.nanoTime();
			work.run();
			ms[i] = (System.nanoTime() - t0) / 1e6;
		}
		long allocated = (threads.getCurrentThreadAllocatedBytes() - before) / ms.length;
		Arrays.sort(ms);
		System.out.printf("| %,d | %s | %.3f | %.3f | %.3f | %.1f |%n", rows, name, ms[14], ms[28], ms[29], allocated / 1048576.0);
	}
}
