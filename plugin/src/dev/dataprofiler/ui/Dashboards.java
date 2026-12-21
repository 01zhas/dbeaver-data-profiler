package dev.dataprofiler.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.runtime.Platform;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;

import dev.dataprofiler.core.Dashboard;
import dev.dataprofiler.core.DashboardStore;

/** Where dashboards live and how they are opened. */
final class Dashboards {
	static final String EDITOR_ID = "dev.dataprofiler.dashboard";
	private static DashboardStore store;

	private Dashboards() {
	}

	/** In the plug-in's state folder of the workspace, next to DBeaver's own settings. */
	static synchronized DashboardStore store() {
		if (store == null) {
			Path root = Platform.getStateLocation(Platform.getBundle("dev.dataprofiler.dbeaver")).toFile().toPath();
			store = new DashboardStore(root.resolve("dashboards"));
		}
		return store;
	}

	static DBPDataSourceContainer connection(String id) {
		if (id == null || id.isEmpty()) {
			return null;
		}
		for (DBPProject project : DBWorkbench.getPlatform().getWorkspace().getProjects()) {
			DBPDataSourceContainer c = project.getDataSourceRegistry().getDataSource(id);
			if (c != null) {
				return c;
			}
		}
		return null;
	}

	static List<DBPDataSourceContainer> connections() {
		List<DBPDataSourceContainer> out = new ArrayList<>();
		for (DBPProject project : DBWorkbench.getPlatform().getWorkspace().getProjects()) {
			out.addAll(project.getDataSourceRegistry().getDataSources());
		}
		return out;
	}

	static void open(Dashboard d) {
		IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
		try {
			page.openEditor(new DashboardInput(d.id, d.name), EDITOR_ID);
		} catch (Exception e) {
			UIUtils.showMessageBox(PlatformUI.getWorkbench().getDisplay().getActiveShell(), "Dashboards",
					"Could not open the dashboard: " + e.getMessage(), org.eclipse.swt.SWT.ICON_ERROR);
		}
	}

	/** Adds a widget for this query to a dashboard the person chooses (or creates), then opens it. */
	static void addQuery(Shell shell, String sql, DBPDataSourceContainer connection) {
		DashboardsDialog dialog = new DashboardsDialog(shell, "Add the query to a dashboard", "Add here");
		if (dialog.open() != org.eclipse.jface.window.Window.OK || dialog.chosen() == null) {
			return;
		}
		Dashboard d = store().load(dialog.chosen().id);
		if (d == null) {
			return;
		}
		Dashboard.Widget w = new Dashboard.Widget();
		w.sql = sql == null ? "" : sql.trim().replaceAll(";+\\s*$", "");
		if (connection != null) {
			w.dataSourceId = connection.getId();
			w.dataSourceName = connection.getName();
		}
		WidgetDialog edit = new WidgetDialog(shell, w, true);
		if (edit.open() != org.eclipse.jface.window.Window.OK) {
			return;
		}
		d.widgets.add(edit.result());
		try {
			store().save(d);
		} catch (java.io.IOException e) {
			UIUtils.showMessageBox(shell, "Dashboards", "Could not save: " + e.getMessage(), org.eclipse.swt.SWT.ICON_ERROR);
			return;
		}
		open(d);
		for (var editor : PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().getEditorReferences()) {
			if (editor.getEditor(false) instanceof DashboardEditor e && e.dashboardId().equals(d.id)) {
				e.reloadFromStore();
			}
		}
	}
}
