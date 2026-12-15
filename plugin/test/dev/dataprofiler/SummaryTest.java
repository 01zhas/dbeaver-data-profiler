package dev.dataprofiler;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.LocalEngine;
import dev.dataprofiler.core.Metric;
import dev.dataprofiler.core.Metric.Target;
import dev.dataprofiler.core.Result;
import dev.dataprofiler.core.Summary;

class SummaryTest {
	private static Summary.Row row(Kind kind, Object... values) {
		Map<Metric, Result> r = LocalEngine.run(Target.COLUMN, kind, values.length, new Object[][] { values }, Summary.METRICS,
				LocalEngine.Options.defaults(), () -> false, new LocalEngine.Work());
		return Summary.row("c", kind, values.length, r);
	}

	@Test
	void numbers() {
		Summary.Row row = row(Kind.NUMERIC, 1, 2, 3, 4, null);
		assertEquals("20%", row.nulls());
		assertEquals("4", row.distinct());
		assertEquals("1", row.min());
		assertEquals("4", row.max());
		assertEquals("2.5", row.mean());
		assertEquals("", row.note());
	}

	@Test
	void textHasNoMean() {
		Summary.Row row = row(Kind.STRING, "a", "a", "b");
		assertEquals("", row.mean());
		assertEquals("a (2)", row.top());
		assertEquals("text", row.type());
	}

	@Test
	void findings() {
		assertEquals("all NULL", row(Kind.STRING, null, null).note());
		assertEquals("single value", row(Kind.STRING, "x", "x").note());
		assertEquals("mostly NULL", row(Kind.NUMERIC, null, null, 1).note());
		assertEquals("all different", row(Kind.NUMERIC, 1, 2, 3).note());
	}

	@Test
	void smallNullShareIsNotZero() {
		Object[] values = new Object[300];
		values[0] = null;
		java.util.Arrays.fill(values, 1, 300, "v");
		assertEquals("<1%", row(Kind.STRING, values).nulls());
	}
}
