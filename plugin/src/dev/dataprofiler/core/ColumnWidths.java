package dev.dataprofiler.core;

/** Splits the width of a table among its columns, so a narrow panel shows every column instead of clipping the last one. */
public final class ColumnWidths {
	private ColumnWidths() {
	}

	/**
	 * @param available width of the table's client area in pixels
	 * @param min       narrowest a column may get; when the table is too narrow for that, the table scrolls
	 * @param weights   relative widths, normally the columns' preferred widths
	 */
	public static int[] shares(int available, int min, int[] weights) {
		int[] out = new int[weights.length];
		long total = 0;
		for (int w : weights) {
			total += Math.max(w, 1);
		}
		for (int i = 0; i < out.length; i++) {
			out[i] = Math.max(min, (int) (Math.max(weights[i], 1) * (long) Math.max(available, 0) / total));
		}
		return out;
	}
}
