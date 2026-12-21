package dev.dataprofiler.ui;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.part.EditorPart;

import dev.dataprofiler.core.Dashboard;
import dev.dataprofiler.core.Dashboard.Widget;
import dev.dataprofiler.core.DashboardStore;

/** A dashboard in its own editor tab: widgets in a grid, each from its own SQL, saved after every change. */
public class DashboardEditor extends EditorPart implements WidgetView.Actions {
	private static final int[] REFRESH = { 0, 30, 60, 300 };
	private static final String[] REFRESH_LABELS = { "Manual", "Every 30 s", "Every minute", "Every 5 minutes" };

	private Dashboard dashboard;
	private Composite root, grid;
	private ScrolledComposite scroller;
	private Label hint;
	private final List<WidgetView> views = new ArrayList<>();
	private Combo refreshCombo;
	private int timerGeneration;

	@Override
	public void init(IEditorSite site, IEditorInput input) throws PartInitException {
		if (!(input instanceof DashboardInput in)) {
			throw new PartInitException("Not a dashboard");
		}
		setSite(site);
		setInput(input);
		dashboard = Dashboards.store().load(in.id());
		if (dashboard == null) {
			throw new PartInitException("The dashboard no longer exists");
		}
		setPartName(dashboard.name);
	}

	/** The dashboard was renamed elsewhere (the list dialog): follow it, or the next save would undo the rename. */
	void renamed(String name) {
		dashboard.name = name;
		setPartName(name);
	}

	String dashboardId() {
		return dashboard.id;
	}

	@Override
	public void createPartControl(Composite parent) {
		root = new Composite(parent, SWT.NONE);
		GridLayout layout = new GridLayout(1, false);
		layout.marginWidth = layout.marginHeight = 6;
		root.setLayout(layout);
		Composite bar = new Composite(root, SWT.NONE);
		GridLayout bl = new GridLayout(8, false);
		bl.marginWidth = bl.marginHeight = 0;
		bar.setLayout(bl);
		bar.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
		button(bar, "Add widget…", this::addWidget);
		button(bar, "Refresh all", this::refreshAll);
		new Label(bar, SWT.NONE).setText("Auto-refresh");
		refreshCombo = new Combo(bar, SWT.READ_ONLY);
		for (String s : REFRESH_LABELS) {
			refreshCombo.add(s);
		}
		refreshCombo.select(Math.max(0, indexOf(dashboard.refreshSeconds)));
		refreshCombo.addListener(SWT.Selection, e -> {
			dashboard.refreshSeconds = REFRESH[refreshCombo.getSelectionIndex()];
			save();
			schedule();
		});
		Label spacer = new Label(bar, SWT.NONE);
		spacer.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		button(bar, "Rename…", this::rename);
		button(bar, "Export…", this::export);
		scroller = new ScrolledComposite(root, SWT.V_SCROLL);
		scroller.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		scroller.setExpandHorizontal(true);
		scroller.setExpandVertical(true);
		scroller.getVerticalBar().setIncrement(24);
		grid = new Composite(scroller, SWT.NONE);
		scroller.setContent(grid);
		scroller.addListener(SWT.Resize, e -> relayout());
		build(true);
		schedule();
		root.addListener(SWT.Dispose, e -> timerGeneration++);
	}

	private static int indexOf(int seconds) {
		for (int i = 0; i < REFRESH.length; i++) {
			if (REFRESH[i] == seconds) {
				return i;
			}
		}
		return 0;
	}

	private void button(Composite parent, String text, Runnable action) {
		Button b = new Button(parent, SWT.PUSH | SWT.FLAT);
		b.setText(text);
		b.addListener(SWT.Selection, e -> action.run());
	}

	/** Creates the tiles; {@code run} starts every query. */
	private void build(boolean run) {
		views.forEach(WidgetView::dispose);
		views.clear();
		if (hint != null) {
			hint.dispose();
			hint = null;
		}
		grid.setLayout(new GridLayout(2, true));
		if (dashboard.widgets.isEmpty()) {
			hint = new Label(grid, SWT.WRAP);
			hint.setText("This dashboard is empty. Click \"Add widget…\", or right-click a query in the SQL editor and choose "
					+ "\"Add query to dashboard…\". Each widget runs its own SQL and shows it as a chart, table or number.");
			hint.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
		}
		for (Widget w : dashboard.widgets) {
			WidgetView v = new WidgetView(grid, w, this);
			GridData data = new GridData(SWT.FILL, SWT.FILL, true, false, w.wide ? 2 : 1, 1);
			data.heightHint = 320;
			v.setLayoutData(data);
			views.add(v);
			if (run) {
				v.run();
			}
		}
		relayout();
	}

	private void relayout() {
		if (grid == null || grid.isDisposed()) {
			return;
		}
		int width = scroller.getClientArea().width;
		GridLayout layout = (GridLayout) grid.getLayout();
		layout.numColumns = width >= 900 ? 2 : 1;
		layout.makeColumnsEqualWidth = true;
		layout.marginWidth = layout.marginHeight = 0;
		layout.horizontalSpacing = layout.verticalSpacing = 8;
		if (hint != null) {
			((GridData) hint.getLayoutData()).horizontalSpan = layout.numColumns;
		}
		for (WidgetView v : views) {
			GridData d = (GridData) v.getLayoutData();
			d.horizontalSpan = layout.numColumns == 2 && ((Widget) widgetOf(v)).wide ? 2 : 1;
		}
		grid.setSize(grid.computeSize(Math.max(width, 100), SWT.DEFAULT));
		scroller.setMinHeight(grid.computeSize(Math.max(width, 100), SWT.DEFAULT).y);
		grid.layout(true, true);
	}

	private Widget widgetOf(WidgetView v) {
		return dashboard.widgets.get(views.indexOf(v));
	}

	/** Called after a widget was added from outside (SQL editor). */
	void reloadFromStore() {
		Dashboard fresh = Dashboards.store().load(dashboard.id);
		if (fresh != null && root != null && !root.isDisposed()) {
			dashboard = fresh;
			build(true);
		}
	}

	private void save() {
		try {
			Dashboards.store().save(dashboard);
		} catch (IOException e) {
			MessageDialog.openError(root.getShell(), "Dashboards", "Could not save the dashboard: " + e.getMessage());
		}
	}

	private void addWidget() {
		Widget w = new Widget();
		var connections = Dashboards.connections();
		if (!connections.isEmpty()) {
			w.dataSourceId = connections.get(0).getId();
			w.dataSourceName = connections.get(0).getName();
		}
		WidgetDialog dialog = new WidgetDialog(root.getShell(), w, true);
		if (dialog.open() == org.eclipse.jface.window.Window.OK) {
			dashboard.widgets.add(dialog.result());
			save();
			build(true);
		}
	}

	@Override
	public void edit(Widget w) {
		WidgetDialog dialog = new WidgetDialog(root.getShell(), w, false);
		if (dialog.open() == org.eclipse.jface.window.Window.OK) {
			dashboard.widgets.set(dashboard.widgets.indexOf(w), dialog.result());
			save();
			build(true);
		}
	}

	@Override
	public void remove(Widget w) {
		if (MessageDialog.openConfirm(root.getShell(), "Remove widget", "Remove \"" + w.title + "\" from this dashboard? The query is not run again.")) {
			dashboard.widgets.remove(w);
			save();
			build(true);
		}
	}

	@Override
	public void move(Widget w, int delta) {
		int i = dashboard.widgets.indexOf(w), j = i + delta;
		if (i >= 0 && j >= 0 && j < dashboard.widgets.size()) {
			dashboard.widgets.remove(i);
			dashboard.widgets.add(j, w);
			save();
			build(true);
		}
	}

	private void refreshAll() {
		views.forEach(WidgetView::run);
	}

	private void rename() {
		InputDialog d = new InputDialog(root.getShell(), "Rename dashboard", "Name", dashboard.name, v -> v.isBlank() ? "Enter a name" : null);
		if (d.open() == org.eclipse.jface.window.Window.OK) {
			dashboard.name = d.getValue().trim();
			setPartName(dashboard.name);
			save();
		}
	}

	private void export() {
		FileDialog fd = new FileDialog(root.getShell(), SWT.SAVE);
		fd.setFileName(dashboard.name.replaceAll("[^\\p{L}\\p{N}._ -]", "_") + ".json");
		fd.setOverwrite(true);
		String file = fd.open();
		if (file != null) {
			try {
				DashboardStore.export(dashboard, Path.of(file));
			} catch (IOException e) {
				MessageDialog.openError(root.getShell(), "Dashboards", "Could not export: " + e.getMessage());
			}
		}
	}

	/** Re-runs everything on a timer while this editor is on screen. */
	private void schedule() {
		int generation = ++timerGeneration;
		int seconds = dashboard.refreshSeconds;
		if (seconds <= 0 || root == null || root.isDisposed()) {
			return;
		}
		root.getDisplay().timerExec(seconds * 1000, new Runnable() {
			@Override
			public void run() {
				if (generation != timerGeneration || root.isDisposed()) {
					return;
				}
				if (root.isVisible() && views.stream().noneMatch(WidgetView::running)) {
					refreshAll();
				}
				root.getDisplay().timerExec(seconds * 1000, this);
			}
		});
	}

	@Override
	public void setFocus() {
		if (root != null && !root.isDisposed()) {
			root.setFocus();
		}
	}

	@Override
	public void doSave(IProgressMonitor monitor) {
		// saved after every change
	}

	@Override
	public void doSaveAs() {
		// not used
	}

	@Override
	public boolean isDirty() {
		return false;
	}

	@Override
	public boolean isSaveAsAllowed() {
		return false;
	}
}
