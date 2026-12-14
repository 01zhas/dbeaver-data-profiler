package dev.dataprofiler.ui;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;

/** Database mode never runs a query the user has not seen. */
final class Confirm extends Dialog {
	private final String summary;
	private final String sql;

	private Confirm(Shell shell, String summary, String sql) {
		super(shell);
		this.summary = summary;
		this.sql = sql;
	}

	static boolean run(Shell shell, Source.Pushdown p, Source.Scope scope, String columns, String work, String sql, int timeout) {
		StringBuilder s = new StringBuilder("An additional query will run on the database.\n\n").append("Connection: ")
				.append(p.connection()).append("\nScope: ").append(scope.label).append("\nColumns: ").append(columns).append('\n')
				.append(work).append("\nTimeout: ").append(timeout).append(" s");
		try {
			DBCTransactionManager transactions = DBUtils.getTransactionManager(p.context());
			if (transactions != null && !transactions.isAutoCommit()) {
				s.append("\n\nThis connection is in manual-commit mode: the query runs inside your open transaction. "
						+ "On PostgreSQL a failed query requires a rollback.");
			}
		} catch (Exception e) {
			// the mode is unknown for this driver
		}
		return new Confirm(shell, s.toString(), sql).open() == OK;
	}

	@Override
	protected boolean isResizable() {
		return true;
	}

	@Override
	protected void configureShell(Shell shell) {
		super.configureShell(shell);
		shell.setText("Data Profiler: run on database");
	}

	@Override
	protected Control createDialogArea(Composite parent) {
		Composite area = (Composite) super.createDialogArea(parent);
		Label label = new Label(area, SWT.WRAP);
		label.setText(summary);
		GridData data = new GridData(SWT.FILL, SWT.TOP, true, false);
		data.widthHint = 560;
		label.setLayoutData(data);
		Text text = new Text(area, SWT.MULTI | SWT.BORDER | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL);
		text.setText(sql);
		GridData grow = new GridData(SWT.FILL, SWT.FILL, true, true);
		grow.heightHint = 260;
		grow.widthHint = 560;
		text.setLayoutData(grow);
		return area;
	}

	@Override
	protected void createButtonsForButtonBar(Composite parent) {
		Ui.minimumButton(createButton(parent, IDialogConstants.OK_ID, "Run", false));
		Ui.minimumButton(createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, true));
	}
}
