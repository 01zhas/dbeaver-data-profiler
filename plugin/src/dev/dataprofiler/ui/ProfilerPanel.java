package dev.dataprofiler.ui;

import org.eclipse.jface.action.IContributionManager;
import org.eclipse.jface.viewers.SelectionChangedEvent;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetController;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetListener;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetPanel;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetPresentation;

/** The "Data Profiler" panel of the result set viewer. One instance per viewer; opening it computes nothing. */
public class ProfilerPanel implements IResultSetPanel, IResultSetListener {
	private CTabFolder tabs;
	private ProfileView profile;
	private ChartsView charts;
	private boolean active = true;
	/** A change that arrived while the panel was hidden. */
	private boolean pendingReload;
	private boolean pendingSelection;
	private Source source;
	private long fingerprint;

	@Override
	public Control createContents(IResultSetPresentation presentation, Composite parent) {
		IResultSetController controller = presentation.getController();
		source = new Source(controller);
		fingerprint = source.fingerprint();
		tabs = new CTabFolder(parent, SWT.TOP | SWT.FLAT);
		profile = new ProfileView(tabs, source);
		charts = new ChartsView(tabs, source);
		tab("Profile", "Selective data profiling", profile.control());
		tab("Charts", "Build a chart from the data", charts.control());
		tabs.setSelection(0);
		controller.addListener(this);
		tabs.addListener(SWT.Dispose, e -> controller.removeListener(this));
		return tabs;
	}

	private void tab(String text, String tooltip, Control content) {
		CTabItem item = new CTabItem(tabs, SWT.NONE);
		item.setText(text);
		item.setToolTipText(tooltip);
		item.setControl(content);
	}

	@Override
	public boolean isDirty() {
		return false;
	}

	@Override
	public void activatePanel() {
		active = true;
		if (pendingReload) {
			handleResultSetLoad();
		} else if (pendingSelection) {
			selectionChanged();
		}
		pendingSelection = false;
	}

	@Override
	public void deactivatePanel() {
		active = false;
	}

	@Override
	public void setFocus() {
		tabs.setFocus();
	}

	@Override
	public void refresh(boolean force) {
		// handled by the result set listener
	}

	@Override
	public boolean needsSeparator() {
		return false;
	}

	@Override
	public void contributeActions(IContributionManager manager) {
		org.eclipse.jface.action.Action large = new org.eclipse.jface.action.Action("Open in large window") {
			@Override
			public void run() {
				if (tabs == null || tabs.isDisposed()) {
					return;
				}
				if (tabs.getSelectionIndex() == 1) {
					charts.expand();
				} else {
					profile.expand();
				}
			}
		};
		large.setToolTipText("Open the profile or chart of the current tab in a separate large window");
		large.setImageDescriptor(org.eclipse.ui.PlatformUI.getWorkbench().getSharedImages()
				.getImageDescriptor(org.eclipse.ui.ISharedImages.IMG_ETOOL_DEF_PERSPECTIVE));
		manager.add(large);
		org.eclipse.jface.action.Action report = new org.eclipse.jface.action.Action("Report issue…") {
			@Override
			public void run() {
				ReportIssue.open();
			}
		};
		report.setToolTipText("Copy a short report (plug-in, versions, platform) for a bug report");
		report.setImageDescriptor(org.eclipse.ui.PlatformUI.getWorkbench().getSharedImages()
				.getImageDescriptor(org.eclipse.ui.ISharedImages.IMG_OBJS_INFO_TSK));
		manager.add(report);
	}

	@Override
	public void handleResultSetLoad() {
		if (tabs == null || tabs.isDisposed()) {
			return;
		}
		fingerprint = source.fingerprint();
		profile.invalidate(false);
		charts.invalidate(false);
		pendingReload = !active;
		if (active) {
			profile.reload();
			charts.reload();
		}
	}

	@Override
	public void handleResultSetChange() {
		// DBeaver also reports a "change" when the grid merely gains or loses focus.
		if (tabs != null && !tabs.isDisposed() && source.fingerprint() != fingerprint) {
			handleResultSetLoad();
		}
	}

	@Override
	public void handleResultSetSelectionChange(SelectionChangedEvent event) {
		if (tabs != null && !tabs.isDisposed()) {
			if (active) {
				selectionChanged();
			} else {
				pendingSelection = true;
			}
		}
	}

	private void selectionChanged() {
		profile.invalidate(true);
		charts.invalidate(true);
	}
}
