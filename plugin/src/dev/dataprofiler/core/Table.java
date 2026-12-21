package dev.dataprofiler.core;

import java.util.List;

/** A query result held in memory: column names and kinds plus rows (values are already plain Java objects). */
public record Table(List<String> names, List<Kind> kinds, List<Object[]> rows, boolean truncated) {

	public int column(String name) {
		return name == null || name.isBlank() ? -1 : names.indexOf(name);
	}

	public Object[] values(int column) {
		Object[] out = new Object[rows.size()];
		for (int i = 0; i < out.length; i++) {
			out[i] = rows.get(i)[column];
		}
		return out;
	}
}
