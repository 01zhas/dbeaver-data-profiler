package dev.dataprofiler.it;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.graphics.Resource;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetViewer;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;

/**
 * Tests inside a real DBeaver with a real PostgreSQL. The panel is driven only through its widgets. Queries are
 * counted from the server's statement log, so "no query was sent" is measured, not assumed.
 */
final class Suite {
	private static final String PANEL = "dev.dataprofiler.panel";
	private final Display display = Display.getDefault();
	private final Path out = Path.of(System.getenv().getOrDefault("DATAPROFILER_OUT", "/tmp"));
	private final Path serverLog = Path.of("/dblog/pg.log");
	private final List<String> lines = new ArrayList<>();
	private IWorkbenchPage page;
	private int failures;
	private String phase = "main";
	private SQLEditor editor;
	private ResultSetViewer viewer;
	private CTabFolder panel;

	private interface Body {
		void run() throws Exception;
	}

	void runAll() {
		try {
			phase = Files.readString(out.resolve("phase")).trim();
		} catch (IOException e) {
			phase = "main";
		}
		page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
		page.getWorkbenchWindow().getShell().setMaximized(true);
		log("# phase " + phase + "  " + System.getProperty("java.vm.name") + " " + System.getProperty("os.name") + " "
				+ System.getProperty("os.arch"));
		try {
			if (phase.equals("bench")) {
				bench();
			} else {
				main();
			}
		} catch (Throwable t) {
			fail("suite", t);
		}
		log("# DONE failures=" + failures);
		try {
			Files.writeString(out.resolve("it-" + phase + ".done"), failures == 0 ? "PASS" : "FAIL");
		} catch (IOException e) {
			// nothing else to do
		}
	}

	// ----------------------------------------------------------------- tests

	private void main() throws Exception {
		acceptDriver(); // opening the first editor connects, so this must be armed first
		dismissWelcome();
		test("SQL editor result loads", () -> {
			open("sales.sql");
			execute(1);
		});

		test("opening the panel sends no query and computes nothing", () -> {
			pump(1500);
			long before = queries("dp_sales");
			openPanel();
			pump(1000);
			check(queries("dp_sales") == before, "queries were sent");
			check(results().getItemCount() == 0, "results shown before Run");
			check(checkedMetrics().equals(List.of("Row count")), "default metrics " + checkedMetrics());
			check(combo("Rows in the grid").getText().equals("Rows in the grid: 200"), combo("Rows in the grid").getText());
		});
		shot("01-panel-default");

		test("local row count, then distinct: only the new metric is computed, no SQL", () -> {
			long before = queries("dp_sales");
			checkColumns("city");
			click("Run");
			finished();
			check(value("Row count").equals("200"), value("Row count"));
			metric("Distinct", true);
			click("Run");
			finished();
			check(value("Distinct").equals("4"), "distinct " + value("Distinct"));
			check(status("Row count").startsWith("Cached"), "row count status " + status("Row count"));
			check(status("Distinct").equals("Completed"), status("Distinct"));
			check(results().getItemCount() == 2, "unrequested metrics appeared");
			check(queries("dp_sales") == before, "local profiling sent SQL");
		});

		test("local numeric statistics match hand-computed values", () -> {
			checkColumns("amount");
			preset("Numeric Statistics");
			click("Run");
			finished();
			// first 200 rows: ids 1..200, amount NULL for 50, 100, 150, 200 -> sum 20100 - 500
			check(number("Sum") == 19600, "sum " + value("Sum"));
			check(number("Minimum") == 1, value("Minimum"));
			check(number("Maximum") == 199, value("Maximum"));
			check(number("Average") == 100, value("Average"));
			check(number("Median (P50)") == 100, value("Median (P50)"));
		});

		test("two columns are compared side by side with a distribution", () -> {
			checkColumns("city", "amount");
			preset("Distribution");
			click("Run");
			finished();
			check(results().getColumnCount() == 3, "comparison columns " + results().getColumnCount());
			check(tables().stream().anyMatch(t -> t.getColumnCount() == 3 && t.getColumn(0).getText().equals("Of") && t.getItemCount() > 4),
					"no distribution table");
		});
		shot("02-local-distribution");
		test("a short panel shows results full height and can go back to setup", () -> {
			Table table = results();
			check(table.isVisible() && table.getSize().y >= 40, "results not visible: " + table.getSize());
			log("INFO short panel " + panel.getSize() + ", results table " + table.getSize());
			click("Setup");
			check(metricTree().isVisible() && metricTree().getSize().y > 0, "setup not shown");
			shot("02b-setup");
			click("Results");
		});

		test("fetching more rows marks results stale and does not recompute", () -> {
			long before = queries("dp_sales");
			String shown = value("Top values");
			viewer.readNextSegment();
			waitFor(() -> viewer.getModel().getRowCount() > 200 && !viewer.isRefreshInProgress(), 20000, "next segment");
			pump(800);
			check(statusLine().startsWith("STALE"), statusLine());
			check(value("Top values").equals(shown), "results changed by themselves");
			check(combo("Rows in the grid").getItem(0).equals("Rows in the grid: 400"), combo("Rows in the grid").getItem(0));
			check(queries("dp_sales") == before + 1, "expected only DBeaver's own page fetch");
		});

		test("database scope shows the SQL first; Cancel in the dialog sends nothing", () -> {
			checkColumns("city");
			preset("Uniqueness");
			scope("Whole table");
			long before = queries("dp_sales");
			String[] seen = new String[1];
			dialog(false, seen);
			click("Run");
			pump(500);
			check(seen[0] != null && seen[0].contains("Isolated PostgreSQL") && seen[0].contains("GROUP BY"), "dialog: " + seen[0]);
			check(queries("dp_sales") == before, "SQL sent although the dialog was cancelled");
		});

		test("database profile of the whole table", () -> {
			long before = queries("dp_sales");
			dialog(true, new String[1]);
			click("Run");
			finished();
			check(value("Row count").equals("1000"), value("Row count"));
			check(value("Distinct").equals("4"), value("Distinct"));
			check(value("Duplicate occurrences").equals("896"), value("Duplicate occurrences")); // 900 non-NULL - 4
			check(value("Candidate key").equals("No"), value("Candidate key"));
			check(statusLine().startsWith("Database execution"), statusLine());
			long sent = queries("dp_sales") - before;
			check(sent == 2, "expected one aggregate and one GROUP BY query, got " + sent);
		});
		shot("03-database-profile");

		test("repeating a database profile uses the cache", () -> {
			long before = queries("dp_sales");
			click("Run");
			finished();
			check(queries("dp_sales") == before, "cached results were queried again");
			check(statusLine().startsWith("Cached"), statusLine());
		});

		test("full query result keeps the query's own shape", () -> {
			scope("All rows of this result");
			preset("Quick Count");
			dialog(true, new String[1]);
			click("Run");
			finished();
			check(value("Row count").equals("1000"), value("Row count"));
		});

		test("a filtered query result is profiled with the grid's filter, assembled off the UI thread", () -> {
			var filter = new org.jkiss.dbeaver.model.data.DBDDataFilter(viewer.getModel().getDataFilter());
			filter.setWhere("id <= 100");
			viewer.refreshWithFilter(filter);
			waitFor(() -> !viewer.isRefreshInProgress() && viewer.getModel().getRowCount() == 100, 30000, "filtered grid");
			pump(800);
			scope("All rows of this result");
			preset("Quick Count");
			String[] seen = new String[1];
			dialog(true, seen);
			click("Run");
			waitFor(() -> seen[0] != null, 15000, "no confirmation: " + statusLine());
			finished();
			check(seen[0].contains("id <= 100"), "filter missing from the SQL shown: " + seen[0]);
			check(value("Row count").equals("100"), value("Row count"));
			viewer.refreshWithFilter(new org.jkiss.dbeaver.model.data.DBDDataFilter());
			waitFor(() -> !viewer.isRefreshInProgress() && viewer.getModel().getRowCount() > 100, 30000, "unfiltered grid");
			pump(800);
		});

		test("local chart: no SQL, bar to pie reuses data", () -> { // fails until issue 21 is fixed
			tab("Chart");
			long before = queries("dp_sales");
			choose("X", "city");
			choose("Y", "amount");
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Local chart"), 10000, "chart: " + statusLine());
			log("INFO " + statusLine());
			pump(800);
			// a short panel shows setup or results, one at a time; the chart lives on the results side
			if (widgets(Button.class).stream().anyMatch(b -> b.getText().equals("Results"))) {
				click("Results");
				pump(500);
			}
			chartVisible(30);
			shot("04-chart-bar");
			viewer.togglePanelsMaximize();
			pump(1200);
			chartVisible(80);
			shot("04b-chart-maximized");
			viewer.togglePanelsMaximize();
			pump(800);
			choose("Chart", "Pie");
			pump(500);
			check(queries("dp_sales") == before, "local chart sent SQL");
			shot("05-chart-pie");
			choose("Chart", "Auto");
			choose("X", "day_");
			choose("Group by", "month");
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Local chart"), 10000, statusLine());
			shot("06-chart-line");
		});

		test("database chart aggregates in the database", () -> {
			scopeIn("Whole table");
			choose("X", "city");
			choose("Y", "amount");
			choose("Chart", "Auto");
			long before = queries("dp_sales");
			dialog(true, new String[1]);
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Database chart"), 20000, statusLine());
			check(queries("dp_sales") == before + 1, "one query expected");
			check(lastQuery("dp_sales").contains("GROUP BY"), lastQuery("dp_sales"));
			choose("Chart", "Line");
			pump(500);
			check(queries("dp_sales") == before + 1, "a visual change queried the database");
		});
		shot("07-chart-database");

		test("moving focus to the grid and back does not mark results stale", () -> {
			tab("Metrics");
			scope("Rows in the grid");
			checkColumns("city");
			preset("Uniqueness");
			click("Run");
			finished();
			String before = statusLine();
			for (int i = 0; i < 2; i++) {
				viewer.getActivePresentation().getControl().setFocus();
				pump(500);
				button("Run").setFocus();
				pump(500);
			}
			check(statusLine().equals(before), "focus changed the status to: " + statusLine());
		});

		test("two columns with the same label are analysed separately", () -> {
			SQLEditor previous = editor;
			ResultSetViewer previousViewer = viewer;
			open("duplicates.sql");
			execute(1);
			openPanel();
			scope("Rows in the grid");
			checkColumns("a", "a (2)");
			preset("Uniqueness");
			click("Run");
			finished();
			TableItem distinct = null;
			for (TableItem item : results().getItems()) {
				if (item.getText(0).equals("Distinct")) {
					distinct = item;
				}
			}
			check(distinct != null && distinct.getText(1).equals("1") && distinct.getText(2).equals("3"),
					"distinct: " + (distinct == null ? null : distinct.getText(1) + " / " + distinct.getText(2)));
			page.closeEditor(editor, false);
			editor = previous;
			viewer = previousViewer;
			page.activate(editor);
			pump(800);
			openPanel();
		});

		test("a tall panel shows setup and results together; Expand opens a window", () -> {
			tab("Metrics");
			tall(true);
			viewer.togglePanelsMaximize();
			pump(800);
			scope("Rows in the grid");
			checkColumns("city", "amount");
			preset("Full Profile");
			click("Run");
			finished();
			check(metricTree().isVisible() && results().isVisible(), "setup and results are not both visible");
			shot("12-tall-profile");
			expandWindow("Data Profiler results", "13-expanded-results");
		});

		test("charts: histogram, box, scatter and drill-down to loaded rows by a real click", () -> {
			tab("Chart");
			scopeIn("Rows in the grid");
			long before = queries("dp_sales");
			choose("X", "city");
			choose("Y", "amount");
			choose("Chart", "Auto");
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Local chart"), 10000, statusLine());
			pump(800);
			chartVisible(150);
			shot("14-tall-bar");
			Control chart = find(view(), c -> c.getClass().getSimpleName().equals("ChartComposite")).get(0);
			org.eclipse.swt.graphics.Rectangle area = display.map(chart.getParent(), null, chart.getBounds());
			Table drill = null;
			for (int step = 2; step < 9 && drill == null; step++) {
				xclick(area.x + area.width * step / 10, area.y + area.height / 2);
				drill = tables().stream().filter(t -> t.isVisible() && t.getColumnCount() >= 4 && t.getItemCount() > 0).findFirst().orElse(null);
			}
			check(drill != null, "clicking a bar listed no rows");
			log("INFO drill-down listed " + drill.getItemCount() + " rows");
			shot("15-drill-down");
			click("Clear");
			choose("Chart", "Donut");
			pump(800);
			shot("16-donut");
			choose("X", "amount");
			choose("Y", "(none)");
			choose("Chart", "Histogram");
			choose("Aggregate", "COUNT(*)");
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Local chart"), 10000, statusLine());
			pump(800);
			shot("17-histogram");
			choose("X", "city");
			choose("Y", "amount");
			choose("Chart", "Box plot");
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Local chart"), 10000, statusLine());
			pump(800);
			shot("18-box");
			choose("X", "id");
			choose("Chart", "Scatter");
			choose("Aggregate", "None");
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Local chart"), 10000, statusLine());
			pump(800);
			shot("19-scatter");
			expandWindow("Data Profiler chart", "20-expanded-chart");
			check(queries("dp_sales") == before, "local charts sent SQL");
			viewer.togglePanelsMaximize();
			tall(false);
		});

		test("selected rows: only the rows selected in the grid are analysed", () -> {
			tab("Metrics");
			tall(true);
			viewer.togglePanelsMaximize();
			pump(500);
			viewer.togglePanelsMaximize();
			pump(500);
			Control grid = viewer.getActivePresentation().getControl();
			org.eclipse.swt.graphics.Rectangle area = display.map(grid.getParent(), null, grid.getBounds());
			xclick(area.x + 20, area.y + 32); // row header of the first row, then shift-click the third
			Process shift = new ProcessBuilder("xdotool", "mousemove", Integer.toString(area.x + 20), Integer.toString(area.y + 70),
					"keydown", "shift", "click", "1", "keyup", "shift").inheritIO().start();
			while (shift.isAlive()) {
				pump(50);
			}
			pump(1000);
			tab("Metrics");
			scope("Selected rows");
			checkColumns("id");
			preset("Quick Count");
			long before = queries("dp_sales");
			click("Run");
			finished();
			check(value("Row count").equals("3"), "selected row count " + value("Row count") + "; " + statusLine());
			check(queries("dp_sales") == before, "selected rows sent SQL");
			shot("22-selected-rows");
			tall(false);
		});

		test("copy, CSV export and PNG export", () -> {
			tab("Metrics");
			scope("Rows in the grid");
			checkColumns("amount");
			preset("Completeness");
			click("Run");
			finished();
			results().selectAll();
			menu(results(), "Copy selected rows");
			String copied = clipboard();
			check(copied.contains("NULL count"), "clipboard: " + copied);
			typeIntoSaveDialog("/tmp/dp-export.csv");
			menu(results(), "Export CSV");
			waitFor(() -> new java.io.File("/tmp/dp-export.csv").length() > 0, 15000, "no CSV written");
			String csv = java.nio.file.Files.readString(java.nio.file.Path.of("/tmp/dp-export.csv"));
			check(csv.startsWith("Metric,") && csv.contains("NULL count"), "csv: " + csv);
			tab("Chart");
			scopeIn("Rows in the grid");
			choose("X", "city");
			choose("Y", "amount");
			choose("Chart", "Auto");
			choose("Aggregate", "SUM");
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Local chart"), 10000, statusLine());
			click("Copy data");
			check(clipboard().contains("Almaty"), "chart data: " + clipboard());
			typeIntoSaveDialog("/tmp/dp-chart.png");
			click("PNG…");
			waitFor(() -> new java.io.File("/tmp/dp-chart.png").length() > 1000, 15000, "no PNG written: " + statusLine());
			var image = new org.eclipse.swt.graphics.ImageData("/tmp/dp-chart.png");
			check(image.width == 1200 && image.height == 750, "PNG " + image.width + "x" + image.height);
			java.nio.file.Files.copy(java.nio.file.Path.of("/tmp/dp-chart.png"), java.nio.file.Path.of(System.getenv("DATAPROFILER_OUT"),
					"export-chart.png"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		});

		test("narrow panel keeps its controls usable", () -> {
			tab("Metrics");
			SashForm sash = sash();
			int[] weights = sash.getWeights();
			sash.setWeights(78, 22);
			pump(1000);
			Button run = button("Run");
			check(run.getBounds().width > 0 && run.getBounds().x + run.getBounds().width <= run.getParent().getClientArea().width,
					"Run button clipped " + run.getBounds());
			log("INFO narrow panel width " + panel.getSize().x);
			shot("08-narrow");
			sash.setWeights(35, 65);
			pump(800);
			shot("09-wide");
			sash.setWeights(weights);
		});

		test("dark theme", () -> {
			var engine = page.getWorkbenchWindow().getService(org.eclipse.e4.ui.css.swt.theme.IThemeEngine.class);
			if (engine == null) {
				engine = ((org.eclipse.e4.ui.workbench.IWorkbench) PlatformUI.getWorkbench()
						.getService(org.eclipse.e4.ui.workbench.IWorkbench.class)).getApplication().getContext()
						.get(org.eclipse.e4.ui.css.swt.theme.IThemeEngine.class);
			}
			check(engine != null, "no theme engine");
			engine.setTheme("org.eclipse.e4.ui.css.theme.e4_dark", false);
			pump(2500);
			shot("10-dark-profile");
			tab("Chart");
			scopeIn("Rows in the grid");
			click("Build chart");
			pump(1500);
			shot("11-dark-chart");
			engine.setTheme("org.eclipse.e4.ui.css.theme.e4_default", false);
			pump(1500);
		});

		test("timeout and cancel stop a slow database query", () -> {
			tab("Metrics");
			SQLEditor first = editor;
			open("slow.sql");
			execute(1);
			openPanel();
			checkColumns("id");
			preset("Quick Count");
			scope("All rows of this result");
			spinner().setSelection(3);
			spinner().notifyListeners(SWT.Modify, new Event());
			long cancelled = serverCancels();
			dialog(true, new String[1]);
			click("Run");
			waitFor(() -> statusLine().startsWith("Timed out"), 15000, "timeout: " + statusLine());
			check(status("Row count").startsWith("Timed out"), status("Row count"));
			waitFor(() -> serverCancels() > cancelled, 10000, "the server did not cancel the statement");
			spinner().setSelection(30);
			spinner().notifyListeners(SWT.Modify, new Event());
			dialog(true, new String[1]);
			click("Run");
			pump(1500);
			long before = serverCancels();
			long t0 = System.nanoTime();
			button("Cancel").notifyListeners(SWT.Selection, new Event());
			log("INFO cancel acknowledged in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
			check(statusLine().startsWith("Cancel requested"), statusLine());
			waitFor(() -> serverCancels() > before, 10000, "the server did not cancel the statement");
			pump(1500);
			check(status("Row count").startsWith("Cancelled"), "cancelled run was published as " + status("Row count"));
			page.closeEditor(editor, false);
			pump(1000);
			check(panel.isDisposed(), "panel survives its result set");
			editor = first;
		});

		test("table data editor: the panel works and analyses the entire table", () -> {
			var container = editor.getDataSourceContainer();
			var monitor = new org.jkiss.dbeaver.model.runtime.VoidProgressMonitor();
			var database = (org.jkiss.dbeaver.model.struct.DBSObjectContainer) ((org.jkiss.dbeaver.model.struct.DBSObjectContainer) container
					.getDataSource()).getChild(monitor, "dp");
			var schema = (org.jkiss.dbeaver.model.struct.DBSObjectContainer) database.getChild(monitor, "public");
			var table = schema.getChild(monitor, "dp_sales");
			check(table != null, "table not found");
			org.jkiss.dbeaver.ui.navigator.actions.NavigatorHandlerObjectOpen.openEntityEditor(table);
			ResultSetViewer[] found = new ResultSetViewer[1];
			waitFor(() -> {
				IEditorPart part = page.getActiveEditor();
				if (part instanceof org.eclipse.ui.part.MultiPageEditorPart multi) {
					for (Object tab : new Object[] { multi.getSelectedPage() }) {
						if (tab instanceof org.eclipse.ui.IEditorPart inner
								&& inner.getAdapter(org.jkiss.dbeaver.ui.controls.resultset.IResultSetController.class) instanceof ResultSetViewer v) {
							found[0] = v;
						}
					}
				}
				if (found[0] == null && part != null
						&& part.getAdapter(org.jkiss.dbeaver.ui.controls.resultset.IResultSetController.class) instanceof ResultSetViewer v) {
					found[0] = v;
				}
				if (found[0] == null && part instanceof org.eclipse.ui.part.MultiPageEditorPart multi) {
					showDataPage(multi);
				}
				return found[0] != null && found[0].getModel().getRowCount() > 0 && !found[0].isRefreshInProgress();
			}, 30000, "table data editor did not load: " + page.getActiveEditor());
			viewer = found[0];
			IEditorPart tableEditor = page.getActiveEditor();
			openPanel();
			preset("Uniqueness");
			checkColumns("id");
			scope("Whole table");
			dialog(true, new String[1]);
			click("Run");
			finished();
			check(value("Candidate key").equals("Yes"), "candidate key " + value("Candidate key"));
			check(value("Distinct").equals("1000"), value("Distinct"));
			shot("21-table-editor");
			page.closeEditor(tableEditor, false);
			pump(800);
		});

		test("loaded rows can be analysed with the database disconnected", () -> {
			open("second.sql");
			execute(1);
			openPanel();
			var container = editor.getDataSourceContainer();
			var monitor = new org.jkiss.dbeaver.model.runtime.VoidProgressMonitor();
			container.disconnect(monitor);
			pump(2000);
			check(!container.isConnected(), "still connected");
			check(!panel.isDisposed(), "result closed on disconnect");
			long before = queries("dp_sales");
			scope("Rows in the grid");
			checkColumns("n");
			preset("Numeric Statistics");
			click("Run");
			finished();
			check(number("Sum") == 1000, "offline sum " + value("Sum"));
			tab("Chart");
			scopeIn("Rows in the grid");
			click("Build chart");
			waitFor(() -> statusLine().startsWith("Local chart"), 10000, statusLine());
			check(queries("dp_sales") == before && !container.isConnected(), "local analysis reconnected or queried");
			tab("Metrics");
			scope("All rows of this result");
			preset("Quick Count");
			click("Run");
			pump(500);
			log("INFO database scope while disconnected: " + statusLine());
			check(statusLine().startsWith("Not connected"), statusLine());
			page.closeEditor(editor, false);
			container.connect(monitor, true, true);
			pump(500);
		});

		test("a second editor has its own panel and results", () -> {
			open("second.sql");
			execute(1);
			openPanel();
			check(results().getItemCount() == 0, "results of another editor are shown");
			preset("Quick Count");
			scope("Rows in the grid");
			click("Run");
			finished();
			check(value("Row count").equals("5"), value("Row count"));
			page.closeEditor(editor, false);
			pump(1000);
		});

		test("no SWT resources leak over repeated panels and charts", () -> {
			List<Throwable> leaks = new ArrayList<>();
			Resource.setNonDisposeHandler(leaks::add);
			try {
				for (int i = 0; i < 5; i++) {
					open("second.sql");
					execute(1);
					openPanel();
					tab("Chart");
					click("Build chart");
					pump(700);
					page.closeEditor(editor, false);
					pump(300);
				}
				for (int i = 0; i < 3; i++) {
					System.gc();
					pump(500);
				}
				List<Throwable> ours = leaks.stream().filter(t -> {
					for (StackTraceElement e : t.getStackTrace()) {
						if (e.getClassName().startsWith("dev.dataprofiler.ui")) {
							return true;
						}
					}
					return false;
				}).toList();
				if (!ours.isEmpty()) {
					ours.get(0).printStackTrace();
				}
				check(ours.isEmpty(), ours.size() + " leaked resources created by the plug-in: " + ours);
				log("INFO leak reports from other code: " + (leaks.size() - ours.size()));
			} finally {
				Resource.setNonDisposeHandler(null);
			}
		});

		test("no errors from the plug-in in the log", () -> {
			Path log = ResourcesPlugin.getWorkspace().getRoot().getLocation().toFile().toPath().resolve(".metadata/.log");
			String text = Files.exists(log) ? new String(Files.readAllBytes(log), StandardCharsets.UTF_8) : "";
			check(!text.contains("dev.dataprofiler.ui") && !text.contains("dev.dataprofiler.core"), "see eclipse log");
		});
	}

	/** End-to-end times in the panel with 100,000 loaded rows, including how long the UI thread is held. */
	private void bench() throws Exception {
		acceptDriver();
		dismissWelcome();
		test("load 100,000 rows into the grid", () -> {
			open("big.sql");
			execute(1);
			display.timerExec(1500, () -> {
				for (Shell s : display.getShells()) {
					if (!s.isDisposed() && s.getText().equals("Read all rows")) {
						find(s, c -> c instanceof Button b && b.getText().replace("&", "").equals("Yes"))
								.forEach(c -> c.notifyListeners(SWT.Selection, new Event()));
					}
				}
			});
			viewer.readAllData();
			waitFor(() -> viewer.getModel().getRowCount() == 100_000 && !viewer.isRefreshInProgress(), 120000,
					"rows " + viewer.getModel().getRowCount());
			openPanel();
		});
		measure("row count", "id", "Quick Count");
		measure("distinct (int, 1000 values)", "k", "Uniqueness");
		measure("completeness (string, all unique)", "s", "Completeness");
		measure("numeric statistics", "id", "Numeric Statistics");
		test("chart of 100,000 rows", () -> {
			tab("Chart");
			choose("X", "k");
			choose("Chart", "Auto");
			choose("Y", "(none)");
			choose("Chart", "Bar");
			choose("Aggregate", "COUNT(*)");
			select(labelled("Order"), "Largest first");
			widgets(Spinner.class).get(0).setSelection(20);
			double[] held = new double[7], total = new double[7];
			for (int i = 0; i < 7; i++) {
				long t0 = System.nanoTime();
				button("Refresh").notifyListeners(SWT.Selection, new Event());
				held[i] = (System.nanoTime() - t0) / 1e6;
				spin(() -> statusLine().startsWith("Local chart"));
				total[i] = (System.nanoTime() - t0) / 1e6;
				pump(300);
			}
			report("bar chart top 20", held, total);
		});
	}

	private void measure(String name, String column, String preset) {
		test("measure " + name, () -> {
			tab("Metrics");
			checkColumns(column);
			preset(preset);
			double[] held = new double[7], total = new double[7];
			for (int i = 0; i < 7; i++) {
				long t0 = System.nanoTime();
				button("Refresh").notifyListeners(SWT.Selection, new Event());
				held[i] = (System.nanoTime() - t0) / 1e6;
				spin(() -> !button("Cancel").isEnabled());
				total[i] = (System.nanoTime() - t0) / 1e6;
				pump(300);
			}
			report(name, held, total);
		});
	}

	private void spin(BooleanSupplier done) {
		long end = System.currentTimeMillis() + 30000;
		while (!done.getAsBoolean()) {
			check(System.currentTimeMillis() < end, "timeout: " + statusLine());
			if (!display.readAndDispatch()) {
				Thread.onSpinWait();
			}
		}
	}

	private void report(String name, double[] held, double[] total) {
		java.util.Arrays.sort(held);
		java.util.Arrays.sort(total);
		log(String.format("INFO BENCH 100k %s: UI thread held median %.0f ms, max %.0f ms; result shown median %.0f ms, max %.0f ms", name,
				held[3], held[6], total[3], total[6]));
	}

	// ----------------------------------------------------------------- DBeaver

	private void open(String script) throws Exception {
		IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject("General");
		project.refreshLocal(IResource.DEPTH_INFINITE, null);
		IFile file = project.getFile("Scripts/" + script);
		check(file.exists(), "missing " + file.getFullPath());
		IEditorPart part = IDE.openEditor(page, file, true);
		pump(1500);
		editor = (SQLEditor) part;
		panel = null;
		viewer = null;
	}

	private void execute(int minRows) {
		waitFor(() -> {
			if (editor.getDataSourceContainer() != null && !editor.getDataSourceContainer().isConnected()) {
				editor.getDataSourceContainer();
			}
			return editor.getDataSourceContainer() != null;
		}, 20000, "no data source");
		editor.processSQL(false, false);
		waitFor(() -> editor.getResultSetController() != null && editor.getResultSetController().getModel().getRowCount() >= minRows
				&& !editor.getResultSetController().isRefreshInProgress(), 60000, "no result rows");
		viewer = (ResultSetViewer) editor.getResultSetController();
		pump(500);
	}

	/** On first connect DBeaver confirms the driver files; without a network they come from the seeded cache. */
	/** SQL Ghost Text greets a new installation with a dialog; in coexistence runs, answer "Not now". */
	private void dismissWelcome() {
		for (Shell shell : display.getShells()) {
			if (!shell.isDisposed() && shell.getText().equals("SQL Ghost Text")) {
				find(shell, c -> c instanceof Button b && b.getText().replace("&", "").equals("Not now")).forEach(b -> {
					log("INFO dismissed the SQL Ghost Text welcome");
					b.notifyListeners(SWT.Selection, new Event());
				});
			}
		}
		display.timerExec(700, this::dismissWelcome);
	}

	/** Types a path into the native save dialog that the next action opens. */
	private void typeIntoSaveDialog(String path) throws IOException {
		new ProcessBuilder("sh", "-c", "sleep 2; xdotool key ctrl+a; xdotool type --delay 20 '" + path + "'; sleep 0.5; xdotool key Return")
				.inheritIO().start();
	}

	private void menu(Table table, String text) {
		for (var item : table.getMenu().getItems()) {
			if (item.getText().replace("&", "").startsWith(text)) {
				item.notifyListeners(SWT.Selection, new Event());
				pump(500);
				return;
			}
		}
		throw new AssertionError("no menu item " + text);
	}

	private String clipboard() {
		var clipboard = new org.eclipse.swt.dnd.Clipboard(display);
		try {
			return String.valueOf(clipboard.getContents(org.eclipse.swt.dnd.TextTransfer.getInstance()));
		} finally {
			clipboard.dispose();
		}
	}

	private void acceptDriver() {
		display.timerExec(500, new Runnable() {
			private int attempts;

			@Override
			public void run() {
				for (Shell shell : display.getShells()) {
					if (!shell.isDisposed() && shell.getText().equals("Driver settings")) {
						find(shell, c -> c instanceof Button b && b.getText().replace("&", "").equals("Download"))
								.forEach(b -> b.notifyListeners(SWT.Selection, new Event()));
						attempts = 1000;
					}
				}
				if (attempts++ < 120) {
					display.timerExec(500, this);
				}
			}
		});
	}

	private void openPanel() {
		long t0 = System.nanoTime();
		check(viewer.activatePanel(PANEL, true, true), "the Data Profiler panel is not registered");
		log("INFO panel open " + (System.nanoTime() - t0) / 1_000_000 + " ms (rows " + viewer.getModel().getRowCount() + ")");
		pump(800);
		panel = (CTabFolder) find(viewer.getControl().getShell(), c -> c instanceof CTabFolder f && !f.isDisposed() && f.getItemCount() == 3
				&& f.getItem(0).getText().equals("Summary") && f.isVisible()).stream().findFirst().orElse(null);
		check(panel != null, "panel widgets not found");
		tab("Metrics"); // the panel opens on Summary; the metric setup these scenarios drive lives on the Metrics tab
	}

	private SashForm sash() {
		for (Composite c = panel.getParent(); c != null; c = c.getParent()) {
			if (c instanceof SashForm s && s.getWeights().length == 2 && (s.getStyle() & SWT.HORIZONTAL) != 0) {
				return s;
			}
		}
		throw new AssertionError("no sash around the panel");
	}

	/** Gives the results area most of the editor, as a user dragging the sash would. */
	private int[] editorWeights;

	private void tall(boolean on) {
		for (Composite c = viewer.getControl().getParent(); c != null; c = c.getParent()) {
			if (c instanceof SashForm s && (s.getStyle() & SWT.VERTICAL) != 0 && s.getWeights().length >= 2) {
				if (on) {
					editorWeights = s.getWeights();
					int[] weights = new int[editorWeights.length];
					java.util.Arrays.fill(weights, 1);
					weights[1] = 30;
					s.setWeights(weights);
				} else {
					s.setWeights(editorWeights);
				}
				pump(800);
				return;
			}
		}
		throw new AssertionError("no sash between editor and results");
	}

	private void showDataPage(org.eclipse.ui.part.MultiPageEditorPart multi) {
		for (Control c : find(page.getWorkbenchWindow().getShell(), w -> w instanceof CTabFolder)) {
			for (var item : ((CTabFolder) c).getItems()) {
				if (item.getText().strip().equals("Data") && ((CTabFolder) c).getSelection() != item) {
					((CTabFolder) c).setSelection(item);
					Event e = new Event();
					e.item = item;
					c.notifyListeners(SWT.Selection, e);
					pump(1500);
				}
			}
		}
	}

	private void expandWindow(String title, String screenshot) {
		click("Expand");
		pump(1000);
		Shell window = java.util.Arrays.stream(display.getShells()).filter(s -> !s.isDisposed() && s.getText().equals(title)).findFirst()
				.orElseThrow(() -> new AssertionError("no window " + title));
		shot(screenshot);
		window.close();
		pump(300);
	}

	private void xclick(int x, int y) {
		try {
			Process p = new ProcessBuilder("xdotool", "mousemove", Integer.toString(x), Integer.toString(y), "click", "1").inheritIO()
					.start();
			while (p.isAlive()) {
				pump(50);
			}
			pump(500);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	// ----------------------------------------------------------------- widgets

	private static List<Control> find(Control root, Predicate<Control> match) {
		List<Control> found = new ArrayList<>();
		if (match.test(root)) {
			found.add(root);
		}
		if (root instanceof Composite c) {
			for (Control child : c.getChildren()) {
				found.addAll(find(child, match));
			}
		}
		return found;
	}

	private Composite view() {
		return (Composite) panel.getSelection().getControl();
	}

	private <T extends Control> List<T> widgets(Class<T> type) {
		return find(view(), type::isInstance).stream().map(type::cast).toList();
	}

	private void tab(String name) {
		for (var item : panel.getItems()) {
			if (item.getText().equals(name)) {
				panel.setSelection(item);
				pump(500);
				return;
			}
		}
		throw new AssertionError("no tab " + name);
	}

	private Button button(String text) {
		return widgets(Button.class).stream().filter(b -> b.getText().equals(text)).findFirst()
				.orElseThrow(() -> new AssertionError("no button " + text));
	}

	private void click(String text) {
		button(text).notifyListeners(SWT.Selection, new Event());
		pump(100);
	}

	/** A combo found by the prefix of one of its items. */
	private Combo combo(String itemPrefix) {
		return widgets(Combo.class).stream()
				.filter(c -> java.util.Arrays.stream(c.getItems()).anyMatch(i -> i.startsWith(itemPrefix))).findFirst()
				.orElseThrow(() -> new AssertionError("no combo with " + itemPrefix));
	}

	/** A combo found by the label in front of it. */
	private Combo labelled(String label) {
		for (Label l : widgets(Label.class)) {
			if (l.getText().equals(label)) {
				Control[] siblings = l.getParent().getChildren();
				for (int i = 0; i + 1 < siblings.length; i++) {
					if (siblings[i] == l && siblings[i + 1] instanceof Combo c) {
						return c;
					}
				}
			}
		}
		throw new AssertionError("no combo labelled " + label);
	}

	private void select(Combo c, String prefix) {
		for (int i = 0; i < c.getItemCount(); i++) {
			if (c.getItem(i).startsWith(prefix)) {
				c.select(i);
				c.notifyListeners(SWT.Selection, new Event());
				pump(200);
				return;
			}
		}
		throw new AssertionError("no item " + prefix + " in " + String.join(",", c.getItems()));
	}

	private void choose(String label, String item) {
		select(labelled(label), item);
	}

	private void scope(String prefix) {
		select(labelled("Data"), prefix);
	}

	private void scopeIn(String prefix) {
		select(labelled("Data"), prefix);
	}

	private void preset(String name) {
		select(labelled("Preset"), name);
	}

	private void checkColumns(String... names) {
		Table table = widgets(Table.class).stream().filter(t -> (t.getStyle() & SWT.CHECK) != 0).findFirst().orElseThrow();
		for (TableItem item : table.getItems()) {
			item.setChecked(List.of(names).contains(item.getText()));
		}
		Event e = new Event();
		e.detail = SWT.CHECK;
		table.notifyListeners(SWT.Selection, e);
		pump(200);
	}

	private Tree metricTree() {
		return widgets(Tree.class).get(0);
	}

	private List<String> checkedMetrics() {
		List<String> names = new ArrayList<>();
		for (TreeItem group : metricTree().getItems()) {
			for (TreeItem item : group.getItems()) {
				if (item.getChecked()) {
					names.add(item.getText());
				}
			}
		}
		return names;
	}

	private void metric(String name, boolean on) {
		for (TreeItem group : metricTree().getItems()) {
			for (TreeItem item : group.getItems()) {
				if (item.getText().equals(name)) {
					item.setChecked(on);
					Event e = new Event();
					e.detail = SWT.CHECK;
					e.item = item;
					metricTree().notifyListeners(SWT.Selection, e);
					return;
				}
			}
		}
		throw new AssertionError("no metric " + name);
	}

	private Spinner spinner() {
		return widgets(Spinner.class).get(0);
	}

	private List<Table> tables() {
		return widgets(Table.class);
	}

	private Table results() {
		return tables().stream().filter(t -> (t.getStyle() & SWT.CHECK) == 0).findFirst().orElseThrow();
	}

	private String cell(String metric, int column) {
		for (TableItem item : results().getItems()) {
			if (item.getText(0).equals(metric)) {
				return item.getText(column);
			}
		}
		throw new AssertionError("no result " + metric);
	}

	private String value(String metric) {
		return cell(metric, 1);
	}

	private double number(String metric) {
		return Double.parseDouble(value(metric));
	}

	private String status(String metric) {
		return cell(metric, 2);
	}

	/** The chart widget must be on screen with a real size, not merely created. */
	private void chartVisible(int minHeight) {
		List<Control> charts = find(view(), c -> c.getClass().getSimpleName().equals("ChartComposite"));
		check(charts.size() == 1, "chart widgets: " + charts.size());
		Control chart = charts.get(0);
		StringBuilder chain = new StringBuilder();
		for (Control c = chart; c != panel; c = c.getParent()) {
			chain.append(c.getClass().getSimpleName()).append(c.getBounds()).append(c.getVisible() ? "" : "(hidden)").append(" < ");
		}
		for (Control child : ((Composite) chart).getChildren()) {
			int[] paints = new int[1];
			child.addListener(SWT.Paint, e -> paints[0]++);
			child.redraw();
			((org.eclipse.swt.widgets.Canvas) child).update();
			pump(500);
			chain.append(" | canvas ").append(child.getBounds()).append(" visible=").append(child.isVisible()).append(" paints=").append(paints[0]);
		}
		log("INFO chart " + chain);
		check(chart.isVisible() && chart.getSize().y >= minHeight && chart.getSize().x >= 100, "chart not visible: " + chain);
	}

	/** The wrapped status line below the buttons. */
	private String statusLine() {
		return widgets(Label.class).stream().filter(l -> (l.getStyle() & SWT.WRAP) != 0).map(Label::getText).filter(t -> !t.isEmpty())
				.findFirst().orElse("");
	}

	private void finished() {
		waitFor(() -> !button("Cancel").isEnabled(), 30000, "still running: " + statusLine());
		pump(200);
	}

	/** Answers the confirmation dialog that the next click opens. */
	private void dialog(boolean accept, String[] text) {
		display.timerExec(700, new Runnable() {
			private int attempts;

			@Override
			public void run() {
				for (Shell shell : display.getShells()) {
					if (!shell.isDisposed() && shell.getText().startsWith("Data Profiler: run")) {
						StringBuilder all = new StringBuilder();
						find(shell, c -> true).forEach(c -> {
							if (c instanceof Label l) {
								all.append(l.getText()).append('\n');
							} else if (c instanceof Text t) {
								all.append(t.getText()).append('\n');
							}
						});
						text[0] = all.toString();
						if (accept) {
							shot("dialog");
						}
						find(shell, c -> c instanceof Button b && b.getText().replace("&", "").equals(accept ? "Run" : "Cancel"))
								.forEach(b -> b.notifyListeners(SWT.Selection, new Event()));
						return;
					}
				}
				if (attempts++ < 40) {
					display.timerExec(250, this);
				}
			}
		});
	}

	// ----------------------------------------------------------------- server log

	private List<String> log() {
		try {
			return Files.readAllLines(serverLog, StandardCharsets.ISO_8859_1);
		} catch (IOException e) {
			throw new AssertionError("cannot read the server log: " + e);
		}
	}

	/** Statements executed on the server that mention the table (DBeaver's catalog queries do not). */
	private List<String> statements(String table) {
		pump(400);
		List<String> all = log();
		List<String> found = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			String line = all.get(i);
			if (line.contains("LOG:  execute") || line.contains("LOG:  statement:")) {
				StringBuilder statement = new StringBuilder(line);
				for (int j = i + 1; j < all.size() && all.get(j).startsWith("\t"); j++) {
					statement.append(' ').append(all.get(j).strip());
				}
				if (statement.toString().contains(table)) {
					found.add(statement.toString());
				}
			}
		}
		return found;
	}

	private long queries(String table) {
		return statements(table).size();
	}

	private String lastQuery(String table) {
		List<String> s = statements(table);
		return s.get(s.size() - 1);
	}

	private long serverCancels() {
		return log().stream().filter(l -> l.contains("canceling statement")).count();
	}

	// ----------------------------------------------------------------- harness

	private void log(String s) {
		lines.add(s);
		try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out.resolve("it-" + phase + ".txt")))) {
			lines.forEach(w::println);
		} catch (IOException e) {
			// ignore
		}
	}

	private void fail(String name, Throwable t) {
		failures++;
		StringBuilder sb = new StringBuilder("FAIL " + name + ": " + t);
		for (StackTraceElement el : t.getStackTrace()) {
			if (el.getClassName().contains("dataprofiler")) {
				sb.append("\n    at ").append(el);
			}
		}
		log(sb.toString());
		shot("fail-" + failures);
	}

	private void test(String name, Body b) {
		long t0 = System.nanoTime();
		try {
			b.run();
			log(String.format("PASS %s (%d ms)", name, (System.nanoTime() - t0) / 1_000_000));
		} catch (Throwable t) {
			fail(name, t);
		}
	}

	private static void check(boolean ok, String msg) {
		if (!ok) {
			throw new AssertionError(msg);
		}
	}

	private void pump(long ms) {
		long end = System.currentTimeMillis() + ms;
		while (System.currentTimeMillis() < end) {
			if (!display.readAndDispatch()) {
				try {
					Thread.sleep(10);
				} catch (InterruptedException e) {
					return;
				}
			}
		}
	}

	private void waitFor(BooleanSupplier condition, long ms, String message) {
		long end = System.currentTimeMillis() + ms;
		while (!condition.getAsBoolean()) {
			check(System.currentTimeMillis() < end, message);
			pump(100);
		}
	}

	private void shot(String name) {
		try {
			// park the pointer so that no tooltip covers the picture
			new ProcessBuilder("xdotool", "mousemove", "1598", "998").inheritIO().start().waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
			pump(700);
			new ProcessBuilder("scrot", "-o", out.resolve("shot-" + name + ".png").toString()).inheritIO().start().waitFor(10,
					java.util.concurrent.TimeUnit.SECONDS);
		} catch (IOException | InterruptedException e) {
			log("INFO no screenshot " + name);
		}
	}
}
