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
	private SummaryView summary;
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
		tabs.setBorderVisible(false);
		tabs.setTabHeight(30);
		tabs.setMinimumCharacters(6);
		tabs.setSelectionForeground(parent.getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION));
		tabs.setSelectionBackground((org.eclipse.swt.graphics.Color) null);
		charts = new ChartsView(tabs, source);
		summary = new SummaryView(tabs, source, column -> {
			tabs.setSelection(1);
			charts.chart(column);
			shown();
		});
		profile = new ProfileView(tabs, source);
		tab("Summary", "Every column at a glance: NULLs, distinct values, range, most common value", summary.control());
		tab("Chart", "A chart of the data, built automatically", charts.control());
		tab("Metrics", "Choose exact metrics for columns, a key or the whole dataset, also on the database", profile.control());
		tabs.setSelection(0);
		tabs.addListener(SWT.Selection, e -> shown());
		shown();
		controller.addListener(this);
		tabs.addListener(SWT.Dispose, e -> controller.removeListener(this));
		return tabs;
	}

	/** Tells the views which tab is on screen: a hidden tab computes nothing. */
	private void shown() {
		int selected = tabs.getSelectionIndex();
		summary.visible(active && selected == 0);
		charts.visible(active && selected == 1);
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
		shown();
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
		shown();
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
				} else if (tabs.getSelectionIndex() == 0) {
					summary.expand();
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
		summary.invalidate();
		profile.invalidate(false);
		charts.invalidate(false);
		pendingReload = !active;
		if (active) {
			profile.reload();
			charts.reload();
			summary.reload();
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
