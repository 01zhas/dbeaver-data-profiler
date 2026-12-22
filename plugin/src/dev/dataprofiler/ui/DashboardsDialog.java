package dev.dataprofiler.ui;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Shell;

import dev.dataprofiler.core.Dashboard;

/** Lists saved dashboards: open, create, rename, delete, import. */
final class DashboardsDialog extends Dialog {
	private final String title;
	private final String okLabel;
	private List<Dashboard> items;
	private org.eclipse.swt.widgets.List list;
	private Dashboard chosen;

	DashboardsDialog(Shell parent, String title, String okLabel) {
		super(parent);
		this.title = title;
		this.okLabel = okLabel;
	}

	Dashboard chosen() {
		return chosen;
	}

	@Override
	protected void configureShell(Shell shell) {
		super.configureShell(shell);
		shell.setText(title);
	}

	@Override
	protected Control createDialogArea(Composite parent) {
		Composite area = (Composite) super.createDialogArea(parent);
		Composite body = new Composite(area, SWT.NONE);
		body.setLayout(new GridLayout(2, false));
		body.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		list = new org.eclipse.swt.widgets.List(body, SWT.BORDER | SWT.SINGLE | SWT.V_SCROLL);
		GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
		data.widthHint = 320;
		data.heightHint = 220;
		list.setLayoutData(data);
		list.addListener(SWT.DefaultSelection, e -> okPressed());
		Composite buttons = new Composite(body, SWT.NONE);
		buttons.setLayout(new GridLayout());
		buttons.setLayoutData(new GridData(SWT.FILL, SWT.TOP, false, false));
		button(buttons, "New…", this::newDashboard);
		button(buttons, "Rename…", this::rename);
		button(buttons, "Delete…", this::delete);
		button(buttons, "Import…", this::importFile);
		reload(null);
		return area;
	}

	private void button(Composite parent, String text, Runnable action) {
		Button b = new Button(parent, SWT.PUSH);
		b.setText(text);
		b.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		b.addListener(SWT.Selection, e -> action.run());
	}

	private void reload(String select) {
		items = Dashboards.store().list();
		list.removeAll();
		int index = 0;
		for (int i = 0; i < items.size(); i++) {
			Dashboard d = items.get(i);
			list.add(d.name + "  (" + d.widgets.size() + (d.widgets.size() == 1 ? " widget)" : " widgets)"));
			if (d.id.equals(select)) {
				index = i;
			}
		}
		if (!items.isEmpty()) {
			list.select(index);
		}
	}

	private Dashboard selected() {
		int i = list.getSelectionIndex();
		return i < 0 ? null : items.get(i);
	}

	private String ask(String message, String initial) {
		InputDialog d = new InputDialog(getShell(), "Dashboards", message, initial, v -> v.isBlank() ? "Enter a name" : null);
		return d.open() == OK ? d.getValue().trim() : null;
	}

	private void newDashboard() {
		String name = ask("Name of the new dashboard", "New dashboard");
		if (name != null) {
			Dashboard d = new Dashboard();
			d.name = name;
			save(d);
			reload(d.id);
		}
	}

	private void rename() {
		Dashboard d = selected();
		String name = d == null ? null : ask("New name", d.name);
		if (name != null) {
			d.name = name;
			save(d);
			var page = org.eclipse.ui.PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
			for (var ref : page.getEditorReferences()) {
				if (ref.getEditor(false) instanceof DashboardEditor e && e.dashboardId().equals(d.id)) {
					e.renamed(name);
				}
			}
			reload(d.id);
		}
	}

	private void delete() {
		Dashboard d = selected();
		if (d != null && MessageDialog.openConfirm(getShell(), "Delete dashboard", "Delete \"" + d.name + "\" and its " + d.widgets.size()
				+ " widgets? Your databases are not touched.")) {
			try {
				Dashboards.store().delete(d.id);
				closeOpenEditors(d.id);
			} catch (IOException e) {
				MessageDialog.openError(getShell(), "Dashboards", "Could not delete: " + e.getMessage());
			}
			reload(null);
		}
	}

	private static void closeOpenEditors(String id) {
		var page = org.eclipse.ui.PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
		for (var ref : page.getEditorReferences()) {
			try {
				if (ref.getEditorInput() instanceof DashboardInput input && input.id().equals(id)) {
					page.closeEditors(new org.eclipse.ui.IEditorReference[] { ref }, false);
				}
			} catch (org.eclipse.ui.PartInitException e) {
				// leave the tab; it shows an empty dashboard
			}
		}
	}

	private void importFile() {
		FileDialog fd = new FileDialog(getShell(), SWT.OPEN);
		fd.setFilterExtensions(new String[] { "*.json", "*.*" });
		String file = fd.open();
		if (file != null) {
			try {
				reload(Dashboards.store().importFile(Path.of(file)).id);
			} catch (Exception e) {
				MessageDialog.openError(getShell(), "Dashboards", "Not a dashboard file: " + e.getMessage());
			}
		}
	}

	private void save(Dashboard d) {
		try {
			Dashboards.store().save(d);
		} catch (IOException e) {
			MessageDialog.openError(getShell(), "Dashboards", "Could not save: " + e.getMessage());
		}
	}

	@Override
	protected void createButtonsForButtonBar(Composite parent) {
		createButton(parent, IDialogConstants.OK_ID, okLabel, true);
		createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, false);
	}

	@Override
	protected void okPressed() {
		chosen = selected();
		if (chosen != null) {
			super.okPressed();
		}
	}
}
