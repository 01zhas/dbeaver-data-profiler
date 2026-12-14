package dev.dataprofiler;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.dataprofiler.core.ColumnWidths;

class ColumnWidthsTest {
	@Test
	void splitsByWeight() {
		assertArrayEquals(new int[] { 100, 100 }, ColumnWidths.shares(200, 40, new int[] { 130, 130 }));
		assertArrayEquals(new int[] { 150, 50 }, ColumnWidths.shares(200, 40, new int[] { 3, 1 }));
	}

	@Test
	void narrowTableShrinksColumnsToTheMinimumOnly() {
		int[] w = ColumnWidths.shares(120, 56, new int[] { 130, 90, 90 });
		for (int x : w) {
			assertTrue(x >= 56);
		}
		assertArrayEquals(new int[] { 56, 56, 56 }, ColumnWidths.shares(0, 56, new int[] { 130, 90, 90 }));
	}

	@Test
	void zeroWeightsDoNotDivideByZero() {
		assertArrayEquals(new int[] { 50, 50 }, ColumnWidths.shares(100, 10, new int[] { 0, 0 }));
	}
}
