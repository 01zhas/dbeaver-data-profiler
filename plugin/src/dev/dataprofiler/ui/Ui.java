package dev.dataprofiler.ui;

import java.util.List;
import java.util.function.Consumer;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.layout.RowData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.ProgressBar;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;

/** Small layout helpers shared by the two views. */
final class Ui {
	private Ui() {
	}

	/**
	 * Keeps all columns of the table visible in a narrow panel: on every resize the columns share the width in the
	 * proportions they were created with (at least 56 px each). Call after the columns exist, and again when they change.
	 */
	static void fitColumns(Table table) {
		int[] weights = java.util.Arrays.stream(table.getColumns()).mapToInt(TableColumn::getWidth).toArray();
		table.setData("fit.weights", weights);
		if (table.getData("fit.listener") == null) {
			table.setData("fit.listener", Boolean.TRUE);
			table.addListener(SWT.Resize, e -> {
				int[] w = (int[]) table.getData("fit.weights");
				TableColumn[] cols = table.getColumns();
				if (w == null || w.length != cols.length || cols.length == 0) {
					return;
				}
				int available = table.getClientArea().width;
				if (available <= 0) {
					return;
				}
				int[] shares = dev.dataprofiler.core.ColumnWidths.shares(available, 56, w);
				for (int i = 0; i < cols.length; i++) {
					cols[i].setWidth(shares[i]);
				}
			});
		}
	}

	/** Compact grid: label column plus a stretching control column. */
	static Composite grid(Composite parent, int columns) {
		Composite c = new Composite(parent, SWT.NONE);
		GridLayout layout = new GridLayout(columns, false);
		layout.marginWidth = 8;
		layout.marginHeight = 8;
		layout.verticalSpacing = 8;
		layout.horizontalSpacing = 8;
		c.setLayout(layout);
		return c;
	}

	/** Buttons that wrap onto further lines in a narrow panel. */
	static Composite row(Composite parent, int span) {
		Composite c = new Composite(parent, SWT.NONE);
		RowLayout layout = new RowLayout(SWT.HORIZONTAL);
		layout.wrap = true;
		layout.center = true;
		layout.marginLeft = layout.marginRight = layout.marginTop = layout.marginBottom = 0;
		layout.spacing = 8;
		c.setLayout(layout);
		c.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, span, 1));
		return c;
	}

	static Combo combo(Composite parent, String label, String tooltip) {
		Label l = new Label(parent, SWT.NONE);
		l.setText(label);
		l.setToolTipText(tooltip);
		// The label sits above the list, so the list gets the whole width of a narrow panel.
		l.setLayoutData(new GridData(SWT.FILL, SWT.BOTTOM, true, false, 2, 1));
		Combo c = new Combo(parent, SWT.READ_ONLY | SWT.DROP_DOWN);
		c.setToolTipText(tooltip);
		GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1);
		data.widthHint = 80; // long entries must not widen the panel
		c.setLayoutData(data);
		return c;
	}

	static Button button(Composite parent, String text, String tooltip, Consumer<Button> action) {
		// The main action keeps the raised look; the others are flat so the row reads as one action and a few tools.
		boolean primary = text.equals("Run") || text.equals("Build chart");
		Button b = new Button(parent, primary ? SWT.PUSH : SWT.PUSH | SWT.FLAT);
		b.setText(text);
		if (parent.getLayout() instanceof RowLayout) {
			b.setLayoutData(new RowData(Math.max(40, b.computeSize(SWT.DEFAULT, SWT.DEFAULT).x), 40));
		} else {
			minimumButton(b);
		}
		b.setToolTipText(tooltip);
		b.addListener(SWT.Selection, e -> action.accept(b));
		return b;
	}

	/** Cancel stays in place so the action row does not jump; it is enabled only while something runs. */
	static void cancelShown(Button cancel, boolean running) {
		if (!cancel.isDisposed()) {
			cancel.setEnabled(running);
		}
	}

	static void minimumButton(Button button) {
		GridData data = button.getLayoutData() instanceof GridData existing ? existing : new GridData();
		data.widthHint = Math.max(40, button.computeSize(SWT.DEFAULT, SWT.DEFAULT).x);
		data.heightHint = 40;
		button.setLayoutData(data);
	}

	/** One feedback region for the metrics or chart, above its output. */
	static final class Feedback {
		private final Composite area;
		private final Label message;
		private final Composite skeleton;
		private final Button action;
		private final Runnable start;
		private final Runnable retry;
		private final String actionLabel;
		private boolean failed;

		Feedback(Composite parent, String actionLabel, Runnable start, Runnable retry) {
			this.actionLabel = actionLabel;
			this.start = start;
			this.retry = retry;
			area = grid(parent, 1);
			area.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
			message = wrapped(area, 1);
			skeleton = grid(area, 1);
			skeleton.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
			ProgressBar progress = new ProgressBar(skeleton, SWT.INDETERMINATE);
			progress.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
			for (int width : new int[] {160, 112, 144}) {
				Label placeholder = new Label(skeleton, SWT.NONE);
				placeholder.setBackground(parent.getDisplay().getSystemColor(SWT.COLOR_WIDGET_LIGHT_SHADOW));
				var size = new GridData(SWT.LEFT, SWT.CENTER, false, false);
				size.widthHint = width;
				size.heightHint = 8;
				placeholder.setLayoutData(size);
			}
			action = button(area, actionLabel, null, b -> {
				if (failed) retry.run();
				else start.run();
			});
			empty("No results yet.");
		}

		void empty(String text) { update(text, false, true, false); }
		void loading(String text) { update(text, true, false, false); }
		void error(String text) { update(text, false, true, true); }
		void success() { update("", false, false, false); }

		private void update(String text, boolean loading, boolean actionable, boolean error) {
			failed = error;
			message.setText(text);
			action.setText(error ? "Retry" : actionLabel);
			minimumButton(action);
			show(skeleton, loading);
			show(action, actionable);
			show(area, !text.isEmpty());
			area.getParent().layout(true, true);
		}
	}

	static Composite advanced(Composite parent, Runnable relayout) {
		Composite buttons = row(parent, 2);
		Composite content = grid(parent, 2);
		button(buttons, "Advanced options", "Show or hide extra settings (Refresh, presets, timeout, series, order, Top N, export). Remembered", b -> {
			show(content, !content.getVisible());
			preferences().putBoolean("advanced", content.getVisible());
			savePreferences();
			parent.layout(true, true);
			relayout.run();
		});
		content.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
		show(content, preferences().getBoolean("advanced", true));
		return content;
	}

	static Label wrapped(Composite parent, int span) {
		Label l = new Label(parent, SWT.WRAP);
		GridData data = new GridData(SWT.FILL, SWT.TOP, true, false, span, 1);
		data.widthHint = 80;
		l.setLayoutData(data);
		return l;
	}

	static void show(Control control, boolean visible) {
		if (control.getLayoutData() instanceof GridData data) {
			data.exclude = !visible;
		}
		control.setVisible(visible);
	}

	static void copy(Control owner, String text) {
		if (text.isEmpty()) {
			return;
		}
		Clipboard clipboard = new Clipboard(owner.getDisplay());
		try {
			clipboard.setContents(new Object[] { text }, new Transfer[] { TextTransfer.getInstance() });
		} finally {
			clipboard.dispose();
		}
	}

	static String csv(List<String> cells) {
		return String.join(",", cells.stream().map(c -> {
			// a leading =, +, -, @ would be run as a formula by spreadsheet programs
			String safe = !c.isEmpty() && "=+-@\t".indexOf(c.charAt(0)) >= 0 && !c.matches("-?[0-9.]+([eE]-?[0-9]+)?") ? "'" + c : c;
			return safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")
					? "\"" + safe.replace("\"", "\"\"") + "\""
					: safe;
		}).toList());
	}

	static IEclipsePreferences preferences() {
		return InstanceScope.INSTANCE.getNode("dev.dataprofiler");
	}

	static void savePreferences() {
		try {
			preferences().flush();
		} catch (org.osgi.service.prefs.BackingStoreException e) {
			// selections are a convenience only
		}
	}

	/**
	 * Run gives the results the full pane. Setup restores the split when both sections fit.
	 */
	static final class Split {
		private static final int BOTH_FIT = 460;
		private final SashForm sash;
		private final Control setup;
		private final Control output;
		private final Button toggle;
		private boolean showOutput;
		private Runnable onApply = () -> { };

		Split(SashForm sash, Control setup, Control output, Button toggle) {
			this.sash = sash;
			this.setup = setup;
			this.output = output;
			this.toggle = toggle;
			toggle.addListener(SWT.Selection, e -> {
				showOutput = !showOutput;
				apply();
			});
			sash.addListener(SWT.Resize, e -> apply());
			apply();
		}

		/** Called after every layout change; the panel may hide chrome that would leave the results no room. */
		void onApply(Runnable r) {
			onApply = r;
			r.run();
		}

		void reapply() {
			onApply.run();
		}

		boolean outputOnly() {
			return sash.getMaximizedControl() == output;
		}

		void showOutput() {
			showOutput = true;
			apply();
		}

		private void apply() {
			boolean small = sash.getClientArea().height < BOTH_FIT;
			sash.setMaximizedControl(showOutput ? output : small ? setup : null);
			toggle.setEnabled(true);
			toggle.setText(showOutput ? "Setup" : "Results");
			onApply.run();
		}
	}

	/** The fixed top part of a view: data source, buttons and status stay visible. */
	static Composite header(Composite parent) {
		Composite header = grid(parent, 2);
		header.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
		return header;
	}

	static Composite column(Composite parent) {
		Composite root = new Composite(parent, SWT.NONE);
		GridLayout layout = new GridLayout();
		layout.marginWidth = layout.marginHeight = layout.verticalSpacing = 0;
		root.setLayout(layout);
		return root;
	}

	/** A resizable window for results or charts that need more room than the panel. */
	static Shell window(Control owner, String title) {
		Shell shell = new Shell(owner.getShell(), SWT.SHELL_TRIM);
		shell.setText(title);
		GridLayout layout = new GridLayout();
		layout.marginWidth = layout.marginHeight = 8;
		shell.setLayout(layout);
		shell.setSize(896, 600);
		shell.addListener(SWT.Traverse, event -> {
			if (event.detail == SWT.TRAVERSE_ESCAPE) {
				event.doit = false;
				shell.close();
			}
		});
		return shell;
	}
}
