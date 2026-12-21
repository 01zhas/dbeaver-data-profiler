package dev.dataprofiler.ui;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.handlers.HandlerUtil;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;

/** Menu and toolbar commands of the dashboards. */
public final class Handlers {
	private Handlers() {
	}

	/** "Dashboards…": choose a dashboard (or create one) and open it in its own tab. */
	public static final class Open extends AbstractHandler {
		@Override
		public Object execute(ExecutionEvent event) throws ExecutionException {
			DashboardsDialog dialog = new DashboardsDialog(HandlerUtil.getActiveShell(event), "Dashboards", "Open");
			if (dialog.open() == org.eclipse.jface.window.Window.OK) {
				Dashboards.open(dialog.chosen());
			}
			return null;
		}
	}

	/** "Add query to dashboard…" in the SQL editor: the selected text, or the statement under the cursor. */
	public static final class AddQuery extends AbstractHandler {
		@Override
		public Object execute(ExecutionEvent event) throws ExecutionException {
			IEditorPart part = HandlerUtil.getActiveEditor(event);
			SQLEditor editor = part == null ? null : part.getAdapter(SQLEditor.class);
			if (editor == null && part instanceof SQLEditor e) {
				editor = e;
			}
			Shell shell = HandlerUtil.getActiveShell(event);
			if (editor == null) {
				org.eclipse.jface.dialogs.MessageDialog.openInformation(shell, "Dashboards", "Open a SQL editor with a query first.");
				return null;
			}
			SQLScriptElement query = editor.extractActiveQuery();
			String text = query == null ? "" : query.getText();
			if (text == null || text.isBlank()) {
				org.eclipse.jface.dialogs.MessageDialog.openInformation(shell, "Dashboards", "Put the cursor in a query, or select it.");
				return null;
			}
			Dashboards.addQuery(shell, text, editor.getDataSourceContainer());
			return null;
		}
	}
}
