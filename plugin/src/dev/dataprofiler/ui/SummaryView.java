package dev.dataprofiler.ui;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetRow;

import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.LocalEngine;
import dev.dataprofiler.core.Metric;
import dev.dataprofiler.core.Metric.Target;
import dev.dataprofiler.core.Result;
import dev.dataprofiler.core.Summary;

/**
 * The Summary tab: one line per column of the rows already in the grid, with nothing to choose. It is computed in
 * memory (no query is sent) and refreshed by itself when the result changes.
 */
final class SummaryView {
	/** Values copied on the UI thread per refresh: more than this and only the first columns are summarised. */
	private static final long CELL_BUDGET = 3_000_000;
	/** Most useful first: a narrow panel shows as many columns from the left as fit, Expand shows all. */
	private static final String[] TITLES = { "Column", "NULL", "Distinct", "Finding", "Type", "Min", "Max", "Mean", "Most common" };
	private static final int[] WIDTHS = { 96, 50, 64, 92, 64, 84, 84, 64, 130 };

	private final Source source;
	private final Execution execution;
	private final Composite root;
	private final Label status;
	private final Table table;
	private final Consumer<String> chartColumn;
	private final List<Summary.Row> shown = new ArrayList<>();
	private boolean stale = true;
	private boolean scheduled;
	private boolean visible;
	private boolean narrow;
	private String base = "";

	SummaryView(Composite parent, Source source, Consumer<String> chartColumn) {
		this.source = source;
		this.chartColumn = chartColumn;
		this.execution = new Execution(parent.getDisplay());
		root = Ui.column(parent);
		status = Ui.wrapped(root, 1);
		table = new Table(root, SWT.FULL_SELECTION | SWT.MULTI | SWT.H_SCROLL | SWT.V_SCROLL);
		table.setHeaderVisible(true);
		table.setLinesVisible(false);
		table.setData("dp.id", "summary");
		GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
		data.widthHint = 80;
		data.heightHint = 80;
		table.setLayoutData(data);
		for (int i = 0; i < TITLES.length; i++) {
			TableColumn column = new TableColumn(table, i == 1 || i == 2 ? SWT.RIGHT : SWT.LEFT);
			column.setText(TITLES[i]);
			column.setWidth(WIDTHS[i]);
			column.setResizable(true);
		}
		table.getColumn(1).setToolTipText("Share of rows that are NULL");
		table.getColumn(2).setToolTipText("Different non-NULL values");
		table.addListener(SWT.Resize, e -> fit());
		Menu menu = new Menu(table);
		item(menu, "Chart this column", this::chartSelected);
		item(menu, "Copy selected rows (all if none)", () -> Ui.copy(root, text(false, "\t")));
		item(menu, "Export CSV…", this::export);
		table.setMenu(menu);
		table.addListener(SWT.DefaultSelection, e -> chartSelected());
		root.addListener(SWT.Dispose, e -> execution.cancel());
		message("Open a result to see its columns.");
	}

	Composite control() {
		return root;
	}

	private static void item(Menu menu, String text, Runnable action) {
		MenuItem item = new MenuItem(menu, SWT.PUSH);
		item.setText(text);
		item.addListener(SWT.Selection, e -> action.run());
	}

	/** Shows as many columns from the left as the width allows; the first one takes what is left over. */
	private void fit() {
		int available = table.getClientArea().width;
		if (available <= 0) {
			return;
		}
		int used = 0, visible = 0;
		for (int i = 0; i < WIDTHS.length; i++) {
			if (i > 0 && used + WIDTHS[i] > available) {
				break;
			}
			used += WIDTHS[i];
			visible++;
		}
		TableColumn[] columns = table.getColumns();
		for (int i = 0; i < columns.length; i++) {
			columns[i].setWidth(i < visible ? WIDTHS[i] + (i == 0 ? Math.max(0, available - used) : 0) : 0);
			columns[i].setResizable(i < visible);
		}
		boolean hidden = visible < columns.length;
		if (hidden != narrow) {
			narrow = hidden;
			message(base);
		}
	}

	private void message(String text) {
		base = text;
		status.setText(narrow ? text + " · more columns: widen the panel or use Expand" : text);
		status.setToolTipText(text);
		root.layout(true, true);
	}

	/** The result changed: the next {@link #reload()} recomputes. */
	void invalidate() {
		stale = true;
		execution.cancel();
	}

	/** The Summary tab was selected or left; a hidden tab computes nothing. */
	void visible(boolean on) {
		visible = on;
		reload();
	}

	/** Recomputes if the data changed; several calls in a row make one run. */
	void reload() {
		if (!visible || !stale || scheduled || table.isDisposed()) {
			return;
		}
		scheduled = true;
		table.getDisplay().timerExec(150, () -> {
			scheduled = false;
			if (!table.isDisposed() && visible && stale) {
				start();
			}
		});
	}

	private void start() {
		stale = false;
		List<Source.Column> columns = source.columns();
		List<ResultSetRow> rows = source.rows(Source.Scope.LOADED);
		int count = rows.size();
		table.removeAll();
		shown.clear();
		if (columns.isEmpty() || count == 0) {
			message(columns.isEmpty() ? "No columns." : "No rows loaded. Run the query or refresh the grid.");
			return;
		}
		// Copy the values here (UI thread) as far as the budget allows; the job then reads only its own copies.
		List<Source.Column> taken = new ArrayList<>();
		List<Object[]> values = new ArrayList<>();
		long cells = 0;
		for (Source.Column column : columns) {
			if (column.kind() == Kind.OTHER) {
				continue;
			}
			if (cells + count > CELL_BUDGET && !taken.isEmpty()) {
				break;
			}
			cells += count;
			taken.add(column);
			values.add(source.values(column, rows));
		}
		long other = columns.stream().filter(c -> c.kind() == Kind.OTHER).count();
		String base = String.format("%,d rows in the grid · calculated here, no query is sent", count);
		String skipped = taken.size() < columns.size() - other ? String.format(" · first %d of %d columns (large result)", taken.size(), columns.size()) : "";
		message(base + skipped + " · computing…");
		execution.start("Data Profiler: summary", 0, context -> {
			for (int i = 0; i < taken.size(); i++) {
				Source.Column column = taken.get(i);
				Map<Metric, Result> out = LocalEngine.run(Target.COLUMN, column.kind(), count, new Object[][] { values.get(i) },
						Summary.METRICS, LocalEngine.Options.defaults(), context.cancelled(), new LocalEngine.Work());
				values.set(i, null);
				Summary.Row row = Summary.row(column.name(), column.kind(), count, out);
				context.publish(() -> add(row));
			}
		}, (outcome, why, millis) -> message(outcome == Execution.Outcome.DONE ? base + skipped + String.format(" · %,d ms", millis)
				: outcome == Execution.Outcome.CANCELLED ? base + " · stopped" : "Summary failed: " + why));
	}

	private void add(Summary.Row row) {
		if (table.isDisposed()) {
			return;
		}
		shown.add(row);
		TableItem item = new TableItem(table, SWT.NONE);
		item.setText(cells(row));
		if (!row.nulls().isEmpty() && !row.nulls().startsWith("0")) {
			item.setForeground(1, table.getDisplay().getSystemColor(SWT.COLOR_DARK_YELLOW)); // gaps in the data stand out
		}
		if (!row.note().isEmpty()) {
			item.setForeground(3, table.getDisplay().getSystemColor(SWT.COLOR_DARK_RED));
		}
	}

	private static String[] cells(Summary.Row r) {
		return new String[] { r.column(), r.nulls(), r.distinct(), r.note(), r.type(), r.min(), r.max(), r.mean(), r.top() };
	}

	private void chartSelected() {
		int index = table.getSelectionIndex();
		if (index >= 0 && index < shown.size()) {
			chartColumn.accept(shown.get(index).column());
		}
	}

	private String text(boolean all, String separator) {
		java.util.Set<Integer> selected = new java.util.HashSet<>();
		for (int s : table.getSelectionIndices()) {
			selected.add(s);
		}
		StringBuilder out = new StringBuilder(String.join(separator, TITLES)).append('\n');
		for (int i = 0; i < shown.size(); i++) {
			if (all || selected.isEmpty() || selected.contains(i)) {
				String[] cells = cells(shown.get(i));
				out.append(separator.equals(",") ? Ui.csv(List.of(cells)) : String.join(separator, cells)).append('\n');
			}
		}
		return out.toString();
	}

	private void export() {
		FileDialog dialog = new FileDialog(root.getShell(), SWT.SAVE);
		dialog.setFilterExtensions(new String[] { "*.csv" });
		dialog.setFileName("summary.csv");
		dialog.setOverwrite(true);
		String file = dialog.open();
		if (file != null) {
			try {
				Files.writeString(Path.of(file), text(true, ","), StandardCharsets.UTF_8);
				message("Saved " + file);
			} catch (java.io.IOException e) {
				message("Could not save: " + e.getMessage());
			}
		}
	}

	void expand() {
		var shell = Ui.window(root, "Data Profiler summary");
		Table copy = new Table(shell, SWT.BORDER | SWT.FULL_SELECTION | SWT.MULTI);
		copy.setHeaderVisible(true);
		copy.setLinesVisible(true);
		copy.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		for (String title : TITLES) {
			new TableColumn(copy, SWT.LEFT).setText(title);
		}
		for (Summary.Row row : shown) {
			new TableItem(copy, SWT.NONE).setText(cells(row));
		}
		for (TableColumn column : copy.getColumns()) {
			column.pack();
		}
		shell.open();
	}
}
