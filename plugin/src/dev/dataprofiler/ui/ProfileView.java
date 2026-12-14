package dev.dataprofiler.ui;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetRow;

import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.LocalEngine;
import dev.dataprofiler.core.Metric;
import dev.dataprofiler.core.Metric.Target;
import dev.dataprofiler.core.Result;
import dev.dataprofiler.core.ResultCache;
import dev.dataprofiler.db.DbPlanner;

/** The Profile tab: choose data, target and metrics; nothing is computed before Run. */
final class ProfileView {
	/** One analysed thing: a column, a key or the dataset. */
	private record Unit(String name, Target target, Kind kind, List<Source.Column> columns) {
	}

	private static final String[] TARGETS = { "Columns (each separately)", "Composite key", "Whole dataset" };
	private static final String[][] GROUPS = {
			{ "Basic", "ROW_COUNT COLUMN_COUNT NON_NULL NULL_COUNT NULL_RATIO COMPLETENESS" },
			{ "Uniqueness", "DISTINCT DISTINCT_RATIO UNIQUE DUPLICATE_ROWS DUPLICATED_VALUES CANDIDATE_KEY" },
			{ "Values", "MIN MAX SUM AVG MEDIAN TRUE_COUNT FALSE_COUNT" },
			{ "Spread", "VAR_SAMPLE VAR_POP STDDEV_SAMPLE STDDEV_POP P25 P75 P90 P95 P99" },
			{ "Text", "EMPTY BLANK MIN_LENGTH MAX_LENGTH AVG_LENGTH" }, { "Distribution", "TOP_VALUES HISTOGRAM" } };

	private final Source source;
	private final ResultCache cache = new ResultCache(2000);
	private final Execution execution;
	private final Composite root;
	private final Composite config;
	private final ScrolledComposite scroll;
	private final Combo scopeCombo;
	private final Combo targetCombo;
	private final Combo presetCombo;
	private final Table columnTable;
	private final Tree metricTree;
	private final Button run;
	private final Button cancel;
	private final Spinner timeout;
	private final Label status;
	private final Ui.Feedback feedback;
	private final Table results;
	private final Table distribution;
	private Ui.Split split;

	private List<Source.Column> columns = List.of();
	private final Set<Metric> chosen = EnumSet.noneOf(Metric.class);
	private List<Unit> shownUnits = List.of();
	private List<Metric> shownMetrics = List.of();
	private final Map<String, Map<Metric, Result>> shown = new LinkedHashMap<>();
	private String pendingText = "Pending";
	private Source.Scope shownScope;
	private int revision;
	private boolean stale;

	ProfileView(Composite parent, Source source) {
		this.source = source;
		this.execution = new Execution(parent.getDisplay());
		root = Ui.column(parent);
		Composite header = Ui.header(root);
		scopeCombo = Ui.combo(header, "Data", "Rows in the grid and selected rows are analysed in memory, no query. \"All rows of this result\" re-runs your query with its filters on the database; \"Whole table\" profiles the underlying table instead. Database scopes show the SQL for confirmation first");
		Composite actionsRow = Ui.row(header, 2);
		run = Ui.button(actionsRow, "Run", "Compute the selected metrics", b -> start(false));
		cancel = Ui.button(actionsRow, "Cancel", "Stop the running analysis", b -> stop());
		Ui.cancelShown(cancel, false);
		Button toggle = Ui.button(actionsRow, "Results", "Switch between setup and results", b -> {
		});
		Ui.button(actionsRow, "Expand", "Show the results in a larger window", b -> expand());
		status = Ui.wrapped(header, 2);
		SashForm sash = new SashForm(root, SWT.VERTICAL);
		sash.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

		scroll = new ScrolledComposite(sash, SWT.V_SCROLL);
		scroll.setExpandHorizontal(true);
		scroll.setExpandVertical(true);
		config = Ui.grid(scroll, 2);
		scroll.setContent(config);
		targetCombo = Ui.combo(config, "Target", "What to analyse");
		targetCombo.setItems(TARGETS);
		targetCombo.select(0);
		columnTable = new Table(config, SWT.CHECK | SWT.BORDER | SWT.V_SCROLL);
		columnTable.setToolTipText("Columns to analyse");
		columnTable.setLayoutData(hint(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1), 90));
		presetCombo = Ui.combo(config, "Preset", "A starting selection of metrics");
		metricTree = new Tree(config, SWT.CHECK | SWT.BORDER | SWT.V_SCROLL);
		metricTree.setLayoutData(hint(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1), 170));
		Composite advanced = Ui.advanced(config, this::relayout);
		Composite buttons = Ui.row(advanced, 2);
		Ui.button(buttons, "Refresh", "Recompute, ignoring cached results", b -> start(true));
		Ui.button(buttons, "Save preset…", "Save the checked metrics under a name", b -> savePreset());
		new Label(buttons, SWT.NONE).setText("Timeout s");
		timeout = new Spinner(buttons, SWT.BORDER);
		timeout.setValues(Ui.preferences().getInt("timeout", 30), 1, 3600, 0, 5, 30);
		timeout.setToolTipText("Database queries are cancelled after this many seconds");
		timeout.addListener(SWT.Modify, e -> Ui.preferences().putInt("timeout", timeout.getSelection()));

		Composite bottom = Ui.grid(sash, 1);
		feedback = new Ui.Feedback(bottom, "Run profile", () -> start(false), () -> start(true));
		results = new Table(bottom, SWT.BORDER | SWT.FULL_SELECTION | SWT.MULTI);
		results.setHeaderVisible(true);
		results.setLinesVisible(true);
		results.setLayoutData(hint(new GridData(SWT.FILL, SWT.FILL, true, true), 60));
		Menu menu = new Menu(results);
		item(menu, "Copy value", () -> Ui.copy(root, selectedValue()));
		item(menu, "Copy selected rows (all if none)", () -> Ui.copy(root, text(false, "\t")));
		item(menu, "Export CSV…", this::export);
		results.setMenu(menu);
		distribution = new Table(bottom, SWT.BORDER | SWT.FULL_SELECTION | SWT.MULTI);
		distribution.setHeaderVisible(true);
		distribution.setToolTipText("Top values and histogram bins");
		distribution.setLinesVisible(true);
		distribution.setLayoutData(hint(new GridData(SWT.FILL, SWT.FILL, true, true), 60));
		for (String title : new String[] { "Of", "Value / bin", "Count" }) {
			TableColumn column = new TableColumn(distribution, title.equals("Count") ? SWT.RIGHT : SWT.LEFT);
			column.setText(title);
			column.setWidth(title.equals("Value / bin") ? 150 : 70);
		}
		Ui.fitColumns(distribution);
		Ui.show(distribution, false);
		sash.setWeights(58, 42);
		split = new Ui.Split(sash, scroll, bottom, toggle);

		scopeCombo.addListener(SWT.Selection, e -> updateStatus());
		targetCombo.addListener(SWT.Selection, e -> fillMetrics());
		columnTable.addListener(SWT.Selection, e -> {
			if (e.detail == SWT.CHECK) {
				fillMetrics();
			}
		});
		presetCombo.addListener(SWT.Selection, e -> applyPreset(presetCombo.getText()));
		metricTree.addListener(SWT.Selection, e -> {
			if (e.detail == SWT.CHECK) {
				toggle((TreeItem) e.item);
			}
		});
		config.addListener(SWT.Resize, e -> relayout());
		root.addListener(SWT.Dispose, e -> {
			execution.cancel();
			cache.clear();
			Ui.preferences().put("metrics", names(chosen));
			Ui.savePreferences();
		});

		restore();
		reload();
	}

	Composite control() {
		return root;
	}

	private static GridData hint(GridData data, int height) {
		data.heightHint = height;
		data.widthHint = 80;
		return data;
	}

	private static void item(Menu menu, String text, Runnable action) {
		MenuItem item = new MenuItem(menu, SWT.PUSH);
		item.setText(text);
		item.addListener(SWT.Selection, e -> action.run());
	}

	private void relayout() {
		int width = scroll.getClientArea().width;
		if (width > 0) {
			scroll.setMinSize(config.computeSize(width, SWT.DEFAULT));
			config.layout(true, true);
		}
	}

	// ------------------------------------------------------------------ choices

	private void restore() {
		fillPresets();
		String preset = Ui.preferences().get("preset", "Quick Count");
		presetCombo.setText(Arrays.asList(presetCombo.getItems()).contains(preset) ? preset : "Quick Count");
		String saved = Ui.preferences().get("metrics", null);
		chosen.clear();
		chosen.addAll(saved == null || !"Custom".equals(presetCombo.getText()) ? presetMetrics(presetCombo.getText()) : parse(saved));
	}

	private void fillPresets() {
		List<String> names = new ArrayList<>(Arrays.asList(Metric.PRESETS));
		for (String name : Ui.preferences().get("presets", "").split("\n")) {
			if (!name.isBlank()) {
				names.add(name);
			}
		}
		presetCombo.setItems(names.toArray(String[]::new));
	}

	private Set<Metric> presetMetrics(String name) {
		if (Arrays.asList(Metric.PRESETS).contains(name)) {
			return name.equals("Custom") ? EnumSet.copyOf(chosen) : Metric.preset(name);
		}
		return parse(Ui.preferences().get("preset." + name, "ROW_COUNT"));
	}

	private static Set<Metric> parse(String names) {
		Set<Metric> out = EnumSet.noneOf(Metric.class);
		for (String name : names.split(",")) {
			for (Metric m : Metric.values()) {
				if (m.name().equals(name)) {
					out.add(m);
				}
			}
		}
		return out;
	}

	private static String names(Set<Metric> metrics) {
		return String.join(",", metrics.stream().map(Enum::name).toList());
	}

	private void applyPreset(String name) {
		Set<Metric> metrics = presetMetrics(name);
		chosen.clear();
		chosen.addAll(metrics);
		Ui.preferences().put("preset", name);
		fillMetrics();
	}

	private void savePreset() {
		InputDialog dialog = new InputDialog(root.getShell(), "Save preset", "Preset name", "", value -> {
			String v = value.strip();
			return v.isEmpty() || v.contains("\n") || Arrays.asList(Metric.PRESETS).contains(v) ? "Choose a new name" : null;
		});
		if (dialog.open() == org.eclipse.jface.window.Window.OK) {
			String name = dialog.getValue().strip();
			List<String> custom = new ArrayList<>(Arrays.asList(Ui.preferences().get("presets", "").split("\n")));
			custom.removeIf(n -> n.isBlank() || n.equals(name));
			custom.add(name);
			Ui.preferences().put("presets", String.join("\n", custom));
			Ui.preferences().put("preset." + name, names(chosen));
			Ui.preferences().put("preset", name);
			Ui.savePreferences();
			fillPresets();
			presetCombo.setText(name);
		}
	}

	/** Re-reads columns and row counts; called when the result set changes. Computes nothing. */
	void reload() {
		Set<String> keep = new java.util.HashSet<>();
		for (TableItem item : columnTable.getItems()) {
			if (item.getChecked()) {
				keep.add(item.getText());
			}
		}
		if (keep.isEmpty()) {
			keep.addAll(source.selectedColumnNames());
		}
		columns = source.columns();
		columnTable.removeAll();
		boolean any = false;
		for (Source.Column column : columns) {
			TableItem item = new TableItem(columnTable, SWT.NONE);
			item.setText(column.name());
			item.setChecked(keep.contains(column.name()));
			any |= item.getChecked();
		}
		if (!any && columnTable.getItemCount() > 0) {
			columnTable.getItem(0).setChecked(true);
		}
		updateScopes();
		fillMetrics();
	}

	void updateScopes() {
		int selected = Math.max(0, scopeCombo.getSelectionIndex());
		scopeCombo.setItems(String.format("Rows in the grid: %,d", source.rows(Source.Scope.LOADED).size()),
				String.format("Selected rows: %,d", source.rows(Source.Scope.SELECTED).size()), Source.Scope.FULL_QUERY.label,
				Source.Scope.TABLE.label);
		scopeCombo.select(selected);
		updateStatus();
	}

	private Source.Scope scope() {
		return Source.Scope.values()[Math.max(0, scopeCombo.getSelectionIndex())];
	}

	private void updateStatus() {
		timeout.setEnabled(scope().database);
		Ui.cancelShown(cancel, execution.running());
		if (!execution.running() && !stale) {
			status(scope().database ? "Database execution: the SQL is shown before it runs."
					: "Local execution: no query is sent.");
		}
	}

	private void status(String text) {
		status.setText(text);
		status.setToolTipText(text);
		root.layout(true, true);
		relayout();
	}

	private List<Unit> units() {
		List<Source.Column> checked = new ArrayList<>();
		for (int i = 0; i < columnTable.getItemCount() && i < columns.size(); i++) {
			if (columnTable.getItem(i).getChecked()) {
				checked.add(columns.get(i));
			}
		}
		return switch (targetCombo.getSelectionIndex()) {
		case 1 -> checked.isEmpty() ? List.of()
				: List.of(new Unit(String.join(" + ", checked.stream().map(Source.Column::name).toList()), Target.COMPOSITE, Kind.OTHER, checked));
		case 2 -> List.of(new Unit("Dataset", Target.DATASET, Kind.OTHER, columns));
		default -> checked.stream().map(c -> new Unit(c.name(), Target.COLUMN, c.kind(), List.of(c))).toList();
		};
	}

	/** Shows only metrics that apply to the chosen target and column types. */
	private void fillMetrics() {
		columnTable.setEnabled(targetCombo.getSelectionIndex() != 2);
		List<Unit> units = units();
		Set<String> collapsed = new java.util.HashSet<>();
		for (TreeItem group : metricTree.getItems()) {
			if (!group.getExpanded()) {
				collapsed.add(group.getText());
			}
		}
		metricTree.removeAll();
		for (String[] group : GROUPS) {
			List<Metric> applicable = Arrays.stream(group[1].split(" ")).map(Metric::valueOf)
					.filter(m -> units.stream().anyMatch(u -> m.applies(u.target(), u.kind()))).toList();
			if (applicable.isEmpty()) {
				continue;
			}
			TreeItem parent = new TreeItem(metricTree, SWT.NONE);
			parent.setText(group[0]);
			for (Metric m : applicable) {
				TreeItem item = new TreeItem(parent, SWT.NONE);
				item.setText(m.label);
				item.setData(m);
				item.setChecked(chosen.contains(m));
			}
			parent.setChecked(applicable.stream().anyMatch(chosen::contains));
			parent.setExpanded(!collapsed.contains(group[0]));
		}
		updateStatus();
	}

	private void toggle(TreeItem item) {
		if (item.getData() instanceof Metric m) {
			if (item.getChecked()) {
				chosen.add(m);
			} else {
				chosen.remove(m);
			}
			TreeItem parent = item.getParentItem();
			parent.setChecked(Arrays.stream(parent.getItems()).anyMatch(TreeItem::getChecked));
		} else {
			for (TreeItem child : item.getItems()) {
				child.setChecked(item.getChecked());
				if (item.getChecked()) {
					chosen.add((Metric) child.getData());
				} else {
					chosen.remove(child.getData());
				}
			}
		}
		presetCombo.setText("Custom");
		Ui.preferences().put("preset", "Custom");
		Ui.preferences().put("metrics", names(chosen));
	}

	// ------------------------------------------------------------------ execution

	/** The data changed: cached answers are dropped and shown results are marked, never recomputed on their own. */
	void invalidate(boolean selectionOnly) {
		if (selectionOnly) {
			updateScopes();
			if (shownScope != Source.Scope.SELECTED) {
				return;
			}
		} else {
			revision++;
			cache.clear();
		}
		if (execution.cancel()) {
			markUnfinished(Result.Status.CANCELLED);
		}
		if (!shown.isEmpty()) {
			stale = true;
			status("STALE: the data changed after these results were computed. Press Run to recompute.");
		}
		Ui.cancelShown(cancel, false);
	}

	private void stop() {
		if (execution.cancel()) {
			markUnfinished(Result.Status.CANCELLED);
			status(shownScope != null && shownScope.database
					? "Cancel requested. The database may still be finishing the query."
					: "Cancelled.");
		}
		Ui.cancelShown(cancel, false);
	}

	private void start(boolean refresh) {
		List<Unit> units = units();
		Set<Metric> metrics = chosen.isEmpty() ? EnumSet.noneOf(Metric.class) : EnumSet.copyOf(chosen);
		metrics.removeIf(m -> units.stream().noneMatch(u -> m.applies(u.target(), u.kind())));
		if (units.isEmpty() || metrics.isEmpty()) {
			status(units.isEmpty() ? "Check at least one column." : "Check at least one metric.");
			return;
		}
		if (execution.running()) {
			status("Already running. Cancel it first.");
			return;
		}
		Source.Scope scope = scope();
		if (refresh) {
			cache.clear();
		}
		if (scope.database) {
			startDatabase(scope, units, metrics);
		} else {
			startLocal(scope, units, metrics);
		}
	}

	private static Set<Metric> applicable(Unit unit, Set<Metric> metrics) {
		Set<Metric> out = EnumSet.copyOf(metrics);
		out.removeIf(m -> !m.applies(unit.target(), unit.kind()));
		return out;
	}

	private String key(Source.Scope scope, Unit unit, String extra) {
		return revision + "|" + scope + "|" + unit.target() + "|"
				+ String.join(",", unit.columns().stream().map(c -> Integer.toString(c.binding().getOrdinalPosition())).toList()) + "|" + extra;
	}

	private void startLocal(Source.Scope scope, List<Unit> units, Set<Metric> metrics) {
		List<ResultSetRow> rows = source.rows(scope);
		String identity = scope == Source.Scope.SELECTED
				? rows.size() + ":" + Arrays.hashCode(rows.stream().mapToInt(ResultSetRow::getRowNumber).toArray())
				: Integer.toString(rows.size());
		begin(scope, units, metrics);
		// Read only what is missing from the cache, here on the UI thread; the job sees copies of value references.
		List<Object[][]> snapshots = new ArrayList<>();
		List<String> keys = new ArrayList<>();
		for (Unit unit : units) {
			String key = key(scope, unit, identity);
			keys.add(key);
			boolean needsValues = applicable(unit, metrics).stream()
					.anyMatch(m -> m != Metric.ROW_COUNT && m != Metric.COLUMN_COUNT && cache.get(key, m) == null);
			Object[][] values = new Object[unit.columns().size()][];
			if (needsValues) {
				for (int c = 0; c < values.length; c++) {
					values[c] = source.values(unit.columns().get(c), rows);
				}
			}
			snapshots.add(values);
		}
		int count = rows.size();
		execution.start("Data Profiler", 0, context -> {
			for (int i = 0; i < units.size(); i++) {
				Unit unit = units.get(i);
				Object[][] values = snapshots.get(i);
				Map<Metric, Result> out = cache.fill(keys.get(i), applicable(unit, metrics), missing -> LocalEngine.run(unit.target(),
						unit.kind(), count, values, missing, LocalEngine.Options.defaults(), context.cancelled(), new LocalEngine.Work()));
				snapshots.set(i, null);
				context.publish(() -> accept(unit, out));
			}
		}, (outcome, message, millis) -> finished(outcome, message,
				String.format("Local execution on %,d %s in %,d ms", count, scope == Source.Scope.SELECTED ? "selected rows" : "loaded rows", millis)));
		Ui.cancelShown(cancel, true);
	}

	private void startDatabase(Source.Scope scope, List<Unit> units, Set<Metric> metrics) {
		Source.Pushdown p = source.pushdown(scope);
		if (p.problem() != null) {
			status(p.problem() + ".");
			return;
		}
		status("Preparing…");
		feedback.loading("Preparing database query…");
		split.showOutput();
		execution.prepare(p, timeout.getSelection(), from -> {
			Ui.cancelShown(cancel, false);
			runDatabase(scope, units, metrics, p, from);
		}, why -> {
			Ui.cancelShown(cancel, false);
			status("Cannot run on the database: " + why);
			feedback.error("Check the database connection or scope, then retry.");
		});
		Ui.cancelShown(cancel, execution.running());
	}

	private void runDatabase(Source.Scope scope, List<Unit> units, Set<Metric> metrics, Source.Pushdown p, String from) {
		record Job(Unit unit, String key, Map<Metric, Result> known, DbPlanner.Plan plan) {
		}
		List<Job> jobs = new ArrayList<>();
		StringBuilder sql = new StringBuilder();
		for (Unit unit : units) {
			String key = key(scope, unit, from);
			Map<Metric, Result> known = new LinkedHashMap<>();
			Set<Metric> missing = EnumSet.noneOf(Metric.class);
			for (Metric m : applicable(unit, metrics)) {
				Result r = cache.get(key, m);
				if (r == null) {
					missing.add(m);
				} else {
					known.put(m, r);
				}
			}
			DbPlanner.Plan plan;
			try {
				plan = DbPlanner.profile(p.dialect(), from, unit.target(), unit.kind(),
						unit.columns().stream().map(c -> Source.reference(p, c)).toList(), missing, LocalEngine.Options.defaults());
			} catch (IllegalStateException e) {
				status("Cannot run on the database: " + e.getMessage());
				return;
			}
			jobs.add(new Job(unit, key, known, plan));
			if (!plan.steps().isEmpty()) {
				sql.append("-- ").append(unit.name()).append('\n').append(plan.sql()).append(";\n\n");
			}
		}
		if (sql.length() > 0 && !Confirm.run(root.getShell(), p, scope,
				String.join(", ", units.stream().map(Unit::name).toList()),
				"Metrics: " + String.join(", ", metrics.stream().map(m -> m.label).toList()), sql.toString(), timeout.getSelection())) {
			status("Cancelled; no query was sent.");
			feedback.empty("Run when you are ready.");
			return;
		}
		begin(scope, units, metrics);
		int seconds = timeout.getSelection();
		boolean cachedOnly = sql.length() == 0;
		execution.start("Data Profiler: database", cachedOnly ? 0 : seconds, context -> {
			DbPlanner.Runner runner = context.runner(p.context(), seconds);
			for (Job job : jobs) {
				Map<Metric, Result> first = new LinkedHashMap<>(job.known());
				first.putAll(job.plan().unsupported());
				context.publish(() -> accept(job.unit(), first));
				for (DbPlanner.Step step : job.plan().steps()) {
					Map<Metric, Result> out;
					try {
						out = step.run(runner);
						out.values().forEach(r -> cache.put(job.key(), r));
					} catch (Exception e) {
						if (context.cancelled().getAsBoolean()) {
							throw new java.util.concurrent.CancellationException();
						}
						out = new LinkedHashMap<>();
						for (Metric m : step.metrics()) {
							out.put(m, Result.failed(m, e.getMessage()));
						}
					}
					Map<Metric, Result> done = out;
					context.publish(() -> accept(job.unit(), done));
				}
			}
		}, (outcome, message, millis) -> finished(outcome, message,
				cachedOnly ? "Cached database results; no query was sent. Refresh recomputes."
						: String.format("Database execution on %s in %,d ms, calculated at %s", p.connection(), millis,
								LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")))));
		Ui.cancelShown(cancel, true);
	}

	private void begin(Source.Scope scope, List<Unit> units, Set<Metric> metrics) {
		stale = false;
		shownScope = scope;
		shownUnits = units;
		shownMetrics = List.copyOf(metrics);
		shown.clear();
		pendingText = "Running";
		columns();
		render();
		status("Running…");
		feedback.loading("Calculating metrics…");
		split.showOutput();
	}

	private void accept(Unit unit, Map<Metric, Result> out) {
		shown.computeIfAbsent(unit.name(), k -> new LinkedHashMap<>()).putAll(out);
		render();
	}

	private void finished(Execution.Outcome outcome, String message, String done) {
		Ui.cancelShown(cancel, false);
		switch (outcome) {
		case DONE -> {
			status(done);
			if (shown.isEmpty()) feedback.empty("No metrics were returned.");
			else feedback.success();
		}
		case CANCELLED -> {
			markUnfinished(Result.Status.CANCELLED);
			status("Cancelled.");
		}
		case TIMED_OUT -> {
			markUnfinished(Result.Status.TIMED_OUT);
			status("Timed out after " + timeout.getSelection() + " s. A cancel was sent; the database may still be finishing.");
		}
		case FAILED -> {
			markUnfinished(Result.Status.FAILED);
			status("Failed: " + message);
		}
		}
	}

	private void markUnfinished(Result.Status s) {
		if (s == Result.Status.CANCELLED) feedback.empty("Run again to refresh the results.");
		else feedback.error("The analysis could not finish. Check the status above and retry.");
		pendingText = label(s);
		render();
	}

	// ------------------------------------------------------------------ results

	private static String label(Result.Status s) {
		String text = s.name().replace('_', ' ');
		return text.charAt(0) + text.substring(1).toLowerCase();
	}

	/** One column: Metric / Value / Status. Several: one value column per analysed column, for comparison. */
	private void columns() {
		for (TableColumn column : results.getColumns()) {
			column.dispose();
		}
		List<String> titles = new ArrayList<>();
		titles.add("Metric");
		if (shownUnits.size() == 1) {
			titles.add("Value");
			titles.add("Status");
		} else {
			shownUnits.forEach(u -> titles.add(u.name()));
		}
		for (int i = 0; i < titles.size(); i++) {
			TableColumn column = new TableColumn(results, SWT.LEFT);
			column.setText(titles.get(i));
			column.setWidth(i == 0 ? 130 : 90);
			int index = i;
			column.addListener(SWT.Selection, e -> sort(column, index));
		}
		Ui.fitColumns(results);
	}

	private String cell(Result r) {
		if (r == null) {
			return pendingText;
		}
		if (r.status() == Result.Status.COMPLETED || r.status() == Result.Status.CACHED) {
			return r.metric() == Metric.TOP_VALUES || r.metric() == Metric.HISTOGRAM ? r.rows().size() + " rows below" : r.display();
		}
		return label(r.status());
	}

	private void render() {
		results.setRedraw(false);
		results.removeAll();
		distribution.removeAll();
		for (Metric m : shownMetrics) {
			TableItem item = new TableItem(results, SWT.NONE);
			item.setData(m);
			item.setText(0, m.label);
			List<String> notes = new ArrayList<>();
			for (int u = 0; u < shownUnits.size(); u++) {
				Unit unit = shownUnits.get(u);
				Result r = shown.getOrDefault(unit.name(), Map.of()).get(m);
				boolean applies = m.applies(unit.target(), unit.kind());
				item.setText(u + 1, applies ? cell(r) : "—");
				if (r != null && !r.note().isEmpty()) {
					notes.add(shownUnits.size() == 1 ? r.note() : unit.name() + ": " + r.note());
				}
				if (shownUnits.size() == 1) {
					item.setText(1, r == null || r.status() == Result.Status.COMPLETED || r.status() == Result.Status.CACHED ? cell(r) : "");
					item.setText(2, r == null ? pendingText : label(r.status()) + (r.note().isEmpty() ? "" : " — " + r.note()));
				}
				if (r != null) {
					for (Result.Row row : r.rows()) {
						TableItem line = new TableItem(distribution, SWT.NONE);
						line.setText(new String[] { unit.name(), row.label(), String.format("%,d", row.count()) });
					}
				}
			}
			item.setData("notes", String.join("\n", notes));
		}
		results.setRedraw(true);
		boolean any = distribution.getItemCount() > 0;
		Ui.show(distribution, any);
		// With a distribution, the metrics take the height they need and the distribution gets the rest.
		GridData size = (GridData) results.getLayoutData();
		size.grabExcessVerticalSpace = !any;
		size.heightHint = any ? Math.min(240, results.getItemCount() * results.getItemHeight()) + results.getHeaderHeight() : 60;
		distribution.getParent().layout();
	}

	private void sort(TableColumn column, int index) {
		int direction = results.getSortColumn() == column && results.getSortDirection() == SWT.UP ? SWT.DOWN : SWT.UP;
		List<String[]> rows = new ArrayList<>();
		List<Object> data = new ArrayList<>();
		TableItem[] items = results.getItems();
		Integer[] order = new Integer[items.length];
		for (int i = 0; i < items.length; i++) {
			String[] cells = new String[results.getColumnCount()];
			for (int c = 0; c < cells.length; c++) {
				cells[c] = items[i].getText(c);
			}
			rows.add(cells);
			data.add(items[i].getData());
			order[i] = i;
		}
		Arrays.sort(order, (a, b) -> {
			String x = rows.get(a)[index], y = rows.get(b)[index];
			int c;
			try {
				c = new java.math.BigDecimal(x).compareTo(new java.math.BigDecimal(y));
			} catch (NumberFormatException e) {
				c = x.compareToIgnoreCase(y);
			}
			return direction == SWT.UP ? c : -c;
		});
		for (int i = 0; i < items.length; i++) {
			items[i].setText(rows.get(order[i]));
			items[i].setData(data.get(order[i]));
		}
		results.setSortColumn(column);
		results.setSortDirection(direction);
	}

	private String selectedValue() {
		TableItem[] selection = results.getSelection();
		return selection.length == 0 ? "" : selection[0].getText(1);
	}

	/** Results as separated text: selected rows, or everything including distributions. */
	private String text(boolean all, String separator) {
		StringBuilder out = new StringBuilder();
		TableItem[] rows = !all && results.getSelectionCount() > 0 ? results.getSelection() : results.getItems();
		append(out, Arrays.stream(results.getColumns()).map(TableColumn::getText).toList(), separator);
		for (TableItem item : rows) {
			List<String> cells = new ArrayList<>();
			for (int c = 0; c < results.getColumnCount(); c++) {
				cells.add(item.getText(c));
			}
			append(out, cells, separator);
		}
		if (distribution.getItemCount() > 0 && (all || results.getSelectionCount() == 0)) {
			out.append('\n');
			append(out, List.of("Of", "Value / bin", "Count"), separator);
			for (TableItem item : distribution.getItems()) {
				append(out, List.of(item.getText(0), item.getText(1), item.getText(2).replaceAll("[^0-9]", "")), separator);
			}
		}
		return out.toString();
	}

	private static void append(StringBuilder out, List<String> cells, String separator) {
		out.append(separator.equals(",") ? Ui.csv(cells) : String.join(separator, cells)).append('\n');
	}

	private void export() {
		FileDialog dialog = new FileDialog(root.getShell(), SWT.SAVE);
		dialog.setFilterExtensions(new String[] { "*.csv" });
		dialog.setFileName("profile.csv");
		dialog.setOverwrite(true);
		String file = dialog.open();
		if (file != null) {
			try {
				Files.writeString(Path.of(file), (stale ? "# stale results\n" : "") + text(true, ","), StandardCharsets.UTF_8);
				status("Saved " + file);
			} catch (java.io.IOException e) {
				status("Could not save: " + e.getMessage());
			}
		}
	}

	void expand() {
		var shell = Ui.window(root, "Data Profiler results");
		org.eclipse.swt.widgets.Text text = new org.eclipse.swt.widgets.Text(shell,
				SWT.MULTI | SWT.READ_ONLY | SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
		Table copy = new Table(shell, SWT.BORDER | SWT.FULL_SELECTION | SWT.MULTI);
		copy.setHeaderVisible(true);
		copy.setLinesVisible(true);
		copy.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		for (TableColumn column : results.getColumns()) {
			TableColumn c = new TableColumn(copy, SWT.LEFT);
			c.setText(column.getText());
		}
		for (TableItem item : results.getItems()) {
			TableItem line = new TableItem(copy, SWT.NONE);
			for (int c = 0; c < results.getColumnCount(); c++) {
				line.setText(c, item.getText(c));
			}
		}
		for (TableColumn column : copy.getColumns()) {
			column.pack();
		}
		text.setText(status.getText() + (distribution.getItemCount() > 0 ? "\n\n" + text(true, "\t") : ""));
		text.setLayoutData(hint(new GridData(SWT.FILL, SWT.FILL, true, false), distribution.getItemCount() > 0 ? 220 : 40));
		shell.open();
	}
}
