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
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

/** Small layout helpers shared by the two views. */
final class Ui {
	private Ui() {
	}

	/** Compact grid: label column plus a stretching control column. */
	static Composite grid(Composite parent, int columns) {
		Composite c = new Composite(parent, SWT.NONE);
		GridLayout layout = new GridLayout(columns, false);
		layout.marginWidth = 4;
		layout.marginHeight = 2;
		layout.verticalSpacing = 3;
		layout.horizontalSpacing = 6;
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
		layout.spacing = 4;
		c.setLayout(layout);
		c.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, span, 1));
		return c;
	}

	static Combo combo(Composite parent, String label, String tooltip) {
		Label l = new Label(parent, SWT.NONE);
		l.setText(label);
		l.setToolTipText(tooltip);
		Combo c = new Combo(parent, SWT.READ_ONLY | SWT.DROP_DOWN);
		c.setToolTipText(tooltip);
		GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
		data.widthHint = 80; // long entries must not widen the panel
		c.setLayoutData(data);
		return c;
	}

	static Button button(Composite parent, String text, String tooltip, Consumer<Button> action) {
		Button b = new Button(parent, SWT.PUSH);
		b.setText(text);
		b.setToolTipText(tooltip);
		b.addListener(SWT.Selection, e -> action.accept(b));
		return b;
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
	 * Setup above, output below. In a short panel both would be unusable, so only one of them is shown,
	 * Run switches to the output and the toggle button goes back.
	 */
	static final class Split {
		private static final int BOTH_FIT = 460;
		private final SashForm sash;
		private final Control setup;
		private final Control output;
		private final Button toggle;
		private boolean showOutput;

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

		void showOutput() {
			showOutput = true;
			apply();
		}

		private void apply() {
			boolean small = sash.getClientArea().height < BOTH_FIT;
			sash.setMaximizedControl(small ? showOutput ? output : setup : null);
			toggle.setEnabled(small);
			toggle.setText(showOutput ? "Setup" : "Results");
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
		layout.marginWidth = layout.marginHeight = 6;
		shell.setLayout(layout);
		shell.setSize(900, 600);
		return shell;
	}
}
