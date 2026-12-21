package dev.dataprofiler.ui;

import java.util.List;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Dashboard;
import dev.dataprofiler.core.Dashboard.Widget;

/** Edits the title, connection, SQL and look of one widget. */
final class WidgetDialog extends Dialog {
	private final Widget widget;
	private final boolean created;
	private final List<DBPDataSourceContainer> connections = Dashboards.connections();
	private Widget result;
	private Text title, sql, x, y;
	private Combo connection, view, agg;
	private Button wide;

	WidgetDialog(Shell parent, Widget widget, boolean created) {
		super(parent);
		this.widget = widget;
		this.created = created;
		setShellStyle(getShellStyle() | SWT.RESIZE);
	}

	Widget result() {
		return result;
	}

	@Override
	protected void configureShell(Shell shell) {
		super.configureShell(shell);
		shell.setText(created ? "Add widget" : "Edit widget");
	}

	@Override
	protected Control createDialogArea(Composite parent) {
		Composite area = (Composite) super.createDialogArea(parent);
		Composite form = new Composite(area, SWT.NONE);
		form.setLayout(new GridLayout(2, false));
		form.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		title = text(form, "Title", widget.title);
		connection = new Combo(form(form, "Connection"), SWT.READ_ONLY);
		connection.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		int selected = -1;
		for (int i = 0; i < connections.size(); i++) {
			connection.add(connections.get(i).getName());
			if (connections.get(i).getId().equals(widget.dataSourceId)) {
				selected = i;
			}
		}
		if (selected < 0 && !widget.dataSourceId.isEmpty()) {
			connection.add(widget.dataSourceName + " (missing)");
			selected = connections.size();
		}
		connection.select(Math.max(selected, connections.isEmpty() ? -1 : 0));
		Label l = new Label(form, SWT.NONE);
		l.setText("SQL");
		l.setLayoutData(new GridData(SWT.LEFT, SWT.TOP, false, false));
		sql = new Text(form, SWT.BORDER | SWT.MULTI | SWT.V_SCROLL | SWT.H_SCROLL);
		sql.setText(widget.sql);
		GridData sqlData = new GridData(SWT.FILL, SWT.FILL, true, true);
		sqlData.widthHint = 560;
		sqlData.heightHint = 160;
		sql.setLayoutData(sqlData);
		view = new Combo(form(form, "Show as"), SWT.READ_ONLY);
		for (Dashboard.View v : Dashboard.View.values()) {
			view.add(v.label);
		}
		view.select(widget.view.ordinal());
		view.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		x = text(form, "X column", widget.x);
		y = text(form, "Y column", widget.y);
		x.setMessage("optional: the first date or text column");
		y.setMessage("optional: the first numeric column");
		agg = new Combo(form(form, "Aggregate"), SWT.READ_ONLY);
		agg.add("Automatic (repeated categories are summed)");
		agg.add("Keep rows as the query returns them");
		for (Charts.Agg a : Charts.Agg.values()) {
			if (a != Charts.Agg.NONE) {
				agg.add(a.label);
			}
		}
		agg.select(widget.agg == null ? 0 : widget.agg == Charts.Agg.NONE ? 1 : agg.indexOf(widget.agg.label));
		agg.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		new Label(form, SWT.NONE);
		wide = new Button(form, SWT.CHECK);
		wide.setText("Full width");
		wide.setSelection(widget.wide);
		Label hint = new Label(form, SWT.WRAP);
		hint.setText("Only read-only SELECT queries run. Aggregate in the query itself (GROUP BY) for the best result.");
		hint.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
		return area;
	}

	private static Composite form(Composite form, String label) {
		new Label(form, SWT.NONE).setText(label);
		return form;
	}

	private static Text text(Composite form, String label, String value) {
		new Label(form, SWT.NONE).setText(label);
		Text t = new Text(form, SWT.BORDER);
		t.setText(value);
		t.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		return t;
	}

	@Override
	protected void createButtonsForButtonBar(Composite parent) {
		createButton(parent, IDialogConstants.OK_ID, created ? "Add" : "Save", true);
		createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, false);
	}

	@Override
	protected void okPressed() {
		if (sql.getText().isBlank()) {
			sql.setFocus();
			return;
		}
		Widget w = widget.copy();
		w.title = title.getText().trim();
		w.sql = sql.getText().trim();
		int c = connection.getSelectionIndex();
		if (c >= 0 && c < connections.size()) {
			w.dataSourceId = connections.get(c).getId();
			w.dataSourceName = connections.get(c).getName();
		}
		w.view = Dashboard.View.values()[view.getSelectionIndex()];
		w.x = x.getText().trim();
		w.y = y.getText().trim();
		String a = agg.getText();
		w.agg = agg.getSelectionIndex() == 1 ? Charts.Agg.NONE : null;
		for (Charts.Agg candidate : Charts.Agg.values()) {
			if (candidate != Charts.Agg.NONE && candidate.label.equals(a)) {
				w.agg = candidate;
			}
		}
		w.wide = wide.getSelection();
		if (w.title.isEmpty()) {
			String line = w.sql.lines().findFirst().orElse("Query");
			w.title = line.length() > 40 ? line.substring(0, 40) + "…" : line;
		}
		result = w;
		super.okPressed();
	}
}
