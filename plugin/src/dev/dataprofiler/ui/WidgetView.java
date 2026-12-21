package dev.dataprofiler.ui;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CLabel;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Dashboard;
import dev.dataprofiler.core.Dashboard.Widget;
import dev.dataprofiler.core.DashboardChart;
import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.Values;

/** One tile of a dashboard: title and buttons, the result as chart, table or number, and a status line. */
final class WidgetView extends Composite {
	private static final int TIMEOUT_SECONDS = 120;
	private static final int TABLE_ROWS = 200;

	/** What the tile asks of the editor. */
	interface Actions {
		void edit(Widget w);

		void remove(Widget w);

		void move(Widget w, int delta);
	}

	private final Widget widget;
	private final Execution execution;
	private final Composite body;
	private final Label status;
	private final ToolItem refresh;
	private Font big;

	WidgetView(Composite parent, Widget widget, Actions actions) {
		super(parent, SWT.BORDER);
		this.widget = widget;
		this.execution = new Execution(getDisplay());
		GridLayout layout = new GridLayout(1, false);
		layout.marginWidth = layout.marginHeight = 4;
		layout.verticalSpacing = 2;
		setLayout(layout);
		Composite header = new Composite(this, SWT.NONE);
		GridLayout hl = new GridLayout(2, false);
		hl.marginWidth = hl.marginHeight = 0;
		header.setLayout(hl);
		header.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
		Label title = new Label(header, SWT.NONE);
		title.setText(widget.title);
		title.setToolTipText(widget.sql);
		title.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		FontData[] fd = title.getFont().getFontData();
		fd[0].setStyle(SWT.BOLD);
		Font bold = new Font(getDisplay(), fd);
		title.setFont(bold);
		title.addListener(SWT.Dispose, e -> bold.dispose());
		ToolBar bar = new ToolBar(header, SWT.FLAT);
		refresh = item(bar, DBeaverIcons.getImage(UIIcon.REFRESH), "Run the query again", this::run);
		item(bar, DBeaverIcons.getImage(UIIcon.EDIT), "Edit the widget", () -> actions.edit(widget));
		var shared = org.eclipse.ui.PlatformUI.getWorkbench().getSharedImages();
		item(bar, shared.getImage(org.eclipse.ui.ISharedImages.IMG_TOOL_BACK), "Move earlier", () -> actions.move(widget, -1));
		item(bar, shared.getImage(org.eclipse.ui.ISharedImages.IMG_TOOL_FORWARD), "Move later", () -> actions.move(widget, 1));
		item(bar, DBeaverIcons.getImage(UIIcon.DELETE), "Remove the widget from the dashboard", () -> actions.remove(widget));
		body = new Composite(this, SWT.NONE);
		body.setLayout(new org.eclipse.swt.layout.FillLayout());
		// A small preferred size: a chart's own default size must not push the status line out of the tile.
		GridData bodyData = new GridData(SWT.FILL, SWT.FILL, true, true);
		bodyData.widthHint = bodyData.heightHint = 60;
		body.setLayoutData(bodyData);
		status = new Label(this, SWT.NONE);
		status.setLayoutData(new GridData(SWT.FILL, SWT.BOTTOM, true, false));
		addListener(SWT.Dispose, e -> {
			execution.cancel();
			if (big != null) {
				big.dispose();
			}
		});
		// GTK shortens a label to the width it had when the text was set; set it again once the tile has its size.
		addListener(SWT.Resize, e -> status.setText(status.getText()));
		message("Loading…");
	}

	private static ToolItem item(ToolBar bar, org.eclipse.swt.graphics.Image icon, String tip, Runnable action) {
		ToolItem i = new ToolItem(bar, SWT.PUSH);
		if (icon != null) {
			i.setImage(icon);
		}
		i.setToolTipText(tip);
		i.addListener(SWT.Selection, e -> action.run());
		return i;
	}

	/** Runs the widget's query in the background; a newer run replaces a running one. */
	void run() {
		message("Running…");
		status.setText("");
		dev.dataprofiler.core.Table[] result = new dev.dataprofiler.core.Table[1];
		execution.start("Data Profiler: dashboard widget", TIMEOUT_SECONDS, context -> result[0] = DashboardQuery.run(widget, context.monitor, TIMEOUT_SECONDS),
				(outcome, message, millis) -> {
					if (isDisposed()) {
						return;
					}
					switch (outcome) {
					case DONE -> show(result[0], millis);
					case TIMED_OUT -> error("The query took longer than " + TIMEOUT_SECONDS + " s and was stopped.");
					case CANCELLED -> message("Stopped.");
					default -> error(message);
					}
				});
	}

	private void clear() {
		for (Control c : body.getChildren()) {
			c.dispose();
		}
	}

	private void message(String text) {
		clear();
		CLabel label = new CLabel(body, SWT.CENTER | SWT.WRAP);
		label.setText(text);
		body.layout();
	}

	private void error(String text) {
		message(text);
		status.setText("Failed " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
		getParent().layout();
	}

	private void show(dev.dataprofiler.core.Table table, long millis) {
		clear();
		String note = "";
		try {
			switch (widget.view) {
			case TABLE -> {
				table(table);
				note = tableNote(table);
			}
			case NUMBER -> number(table);
			default -> {
				DashboardChart.Plan plan = DashboardChart.build(widget, table, () -> false);
				Charts.Data data = plan.data();
				ChartRenderer.Rendered rendered = ChartRenderer.render(plan.type(), data, body);
				ChartsView.chart(body, rendered);
				note = data.note();
			}
			}
		} catch (Charts.Rejected e) {
			if (widget.view == Dashboard.View.AUTO && !table.rows().isEmpty()) {
				table(table); // nothing sensible to draw: the data itself is the best view
				note = tableNote(table).isEmpty() ? e.getMessage() : e.getMessage() + " · " + tableNote(table);
			} else {
				message(e.getMessage() + ".");
			}
		}
		StringBuilder s = new StringBuilder(String.format("%,d rows", table.rows().size()));
		if (table.truncated()) {
			s.append(" (cut at ").append(String.format("%,d", DashboardQuery.MAX_ROWS)).append(")");
		}
		s.append(" · ").append(millis).append(" ms · ").append(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
		if (note != null && !note.isEmpty()) {
			s.append(" · ").append(note);
		}
		status.setText(s.toString());
		status.setToolTipText(s.toString());
		body.layout();
		getParent().layout();
	}

	private static String tableNote(dev.dataprofiler.core.Table t) {
		return t.rows().size() > TABLE_ROWS ? String.format("first %d rows shown", TABLE_ROWS) : "";
	}

	private void number(dev.dataprofiler.core.Table table) {
		Composite box = new Composite(body, SWT.NONE);
		box.setLayout(new GridLayout(1, false));
		Label value = new Label(box, SWT.CENTER);
		value.setText(DashboardChart.number(table));
		value.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, true));
		if (big != null) {
			big.dispose();
		}
		FontData[] fd = value.getFont().getFontData();
		fd[0].setHeight(Math.round(fd[0].getHeight() * 3.2f));
		fd[0].setStyle(SWT.BOLD);
		big = new Font(getDisplay(), fd);
		value.setFont(big);
		Label caption = new Label(box, SWT.CENTER);
		caption.setText(DashboardChart.numberLabel(table));
		caption.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
	}

	private void table(dev.dataprofiler.core.Table data) {
		org.eclipse.swt.widgets.Table t = new org.eclipse.swt.widgets.Table(body, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.H_SCROLL);
		t.setHeaderVisible(true);
		t.setLinesVisible(true);
		for (String name : data.names()) {
			org.eclipse.swt.widgets.TableColumn c = new org.eclipse.swt.widgets.TableColumn(t, data.kinds().get(data.names().indexOf(name)) == Kind.NUMERIC ? SWT.RIGHT : SWT.LEFT);
			c.setText(name);
		}
		int shown = Math.min(TABLE_ROWS, data.rows().size());
		for (int r = 0; r < shown; r++) {
			Object[] row = data.rows().get(r);
			String[] cells = new String[row.length];
			for (int i = 0; i < row.length; i++) {
				cells[i] = Values.display(row[i]);
			}
			new org.eclipse.swt.widgets.TableItem(t, SWT.NONE).setText(cells);
		}
		for (org.eclipse.swt.widgets.TableColumn c : t.getColumns()) {
			c.pack();
			c.setWidth(Math.min(c.getWidth() + 8, 260));
		}
	}

	boolean running() {
		return execution.running();
	}
}
