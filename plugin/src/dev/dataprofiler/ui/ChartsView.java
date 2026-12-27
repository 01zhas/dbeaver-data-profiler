package dev.dataprofiler.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.jfree.chart.ChartMouseEvent;
import org.jfree.chart.ChartMouseListener;
import org.jfree.chart.swt.ChartComposite;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetRow;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Charts.Agg;
import dev.dataprofiler.core.Charts.Sort;
import dev.dataprofiler.core.Charts.Type;
import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.Temporal;
import dev.dataprofiler.core.Values;
import dev.dataprofiler.db.DbCharts;

/** The Charts tab: choose fields and press Build. Switching between bar, line, pie and donut reuses the data. */
final class ChartsView {
	/** Built data and the loaded rows it came from (empty for database charts). */
	private record Built(Type type, Charts.Data data, List<ResultSetRow> rows, String where) {
	}

	private static final String NONE = "(none)";

	private final Source source;
	private final Execution execution;
	private final Composite root;
	private final Composite config;
	private final ScrolledComposite scroll;
	private final java.util.List<Button> typeButtons = new java.util.ArrayList<>();
	private final Combo scopeCombo, xCombo, yCombo, seriesCombo, aggCombo, unitCombo, typeCombo, sortCombo;
	private final Spinner top;
	private final Button nulls, cancel;
	private final Label status;
	private final Ui.Feedback feedback;
	private final Composite chartArea;
	private final Composite drill;
	private final Table drillTable;
	private final Label drillTitle;
	private Ui.Split split;

	/** The last few data sets, so that going back to a previous setting needs no recomputation. */
	private final Map<String, Built> cache = new LinkedHashMap<>(8, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Built> eldest) {
			return size() > 4;
		}
	};
	private List<Source.Column> columns = List.of();
	private Built shown;
	private String shownKey;
	private ChartRenderer.Rendered rendered;
	private int revision;
	private boolean aggChosen;
	/** The person chose fields themselves; automatic starting fields no longer apply. */
	private boolean picked;
	/** The Charts tab is on screen; a hidden tab builds nothing. */
	private boolean visible;
	private boolean dirty = true;
	private boolean scheduled;

	ChartsView(Composite parent, Source source) {
		this.source = source;
		this.execution = new Execution(parent.getDisplay());
		root = Ui.column(parent);
		Composite header = Ui.header(root);
		scopeCombo = Ui.combo(header, "Data", "Rows in the grid and selected rows are charted in memory, no query. \"All rows of this result\" re-runs your query with its filters on the database; \"Whole table\" charts the underlying table instead. Database scopes show the SQL for confirmation first");
		Composite actionsRow = Ui.row(header, 2);
		Ui.button(actionsRow, "Build chart", "Compute and draw", b -> build(false));
		cancel = Ui.button(actionsRow, "Cancel", "Stop", b -> stop());
		Ui.cancelShown(cancel, false);
		Button toggle = Ui.button(actionsRow, "Results", "Switch between setup and results", b -> {
		});
		Ui.button(actionsRow, "Expand", "Show the chart in a larger window", b -> expand());
		status = Ui.wrapped(header, 2);
		SashForm sash = new SashForm(root, SWT.VERTICAL);
		sash.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

		scroll = new ScrolledComposite(sash, SWT.V_SCROLL);
		scroll.setExpandHorizontal(true);
		scroll.setExpandVertical(true);
		config = Ui.grid(scroll, 2);
		scroll.setContent(config);
		xCombo = Ui.combo(config, "X", "Category or horizontal value");
		yCombo = Ui.combo(config, "Y", "Measured value");
		aggCombo = Ui.combo(config, "Aggregate", "How Y values of one X are combined");
		for (Agg a : Agg.values()) {
			aggCombo.add(a.label);
		}
		aggCombo.select(Agg.COUNT_ROWS.ordinal());
		unitCombo = Ui.combo(config, "Group by", "Calendar bucket for a date or time X (weeks start on Monday)");
		for (Temporal.Unit u : Temporal.Unit.values()) {
			unitCombo.add(u.name().toLowerCase());
		}
		unitCombo.select(Temporal.Unit.DAY.ordinal());
		typeCombo = Ui.combo(config, "Chart", "Auto picks a type that suits the fields");
		typeCombo.add("Auto");
		for (Type t : Type.values()) {
			typeCombo.add(t.label);
		}
		typeCombo.select(0);
		// The combo stays as the state holder; people pick the type from a row of toggle buttons.
		Control[] siblings = config.getChildren();
		Ui.show(siblings[siblings.length - 2], false);
		Ui.show(typeCombo, false);
		Label chartLabel = new Label(config, SWT.NONE);
		chartLabel.setText("Chart");
		chartLabel.setLayoutData(new GridData(SWT.FILL, SWT.BOTTOM, true, false, 2, 1));
		Composite segmented = new Composite(config, SWT.NONE);
		org.eclipse.swt.layout.RowLayout rl = new org.eclipse.swt.layout.RowLayout(SWT.HORIZONTAL);
		rl.wrap = true;
		rl.spacing = 2;
		rl.marginLeft = rl.marginRight = rl.marginTop = rl.marginBottom = 0;
		segmented.setLayout(rl);
		segmented.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		for (int i = 0; i < typeCombo.getItemCount(); i++) {
			int index = i;
			Button b = new Button(segmented, SWT.TOGGLE | SWT.FLAT);
			b.setText(i == 0 ? "Auto" : Type.values()[i - 1].label);
			b.setToolTipText(i == 0 ? "Pick a type that suits the fields" : "Draw as " + Type.values()[i - 1].label.toLowerCase());
			b.addListener(SWT.Selection, e -> {
				typeCombo.select(index);
				typeCombo.notifyListeners(SWT.Selection, new org.eclipse.swt.widgets.Event());
				syncType();
			});
			typeButtons.add(b);
		}
		syncType();
		Composite advanced = Ui.advanced(config, this::relayout);
		seriesCombo = Ui.combo(advanced, "Series", "Optional second grouping, shown as separate series");
		sortCombo = Ui.combo(advanced, "Order", "Order of categories");
		for (Sort s : Sort.values()) {
			sortCombo.add(s.label);
		}
		sortCombo.select(0);
		Composite options = Ui.row(advanced, 2);
		new Label(options, SWT.NONE).setText("Show only top (0 = auto)");
		top = new Spinner(options, SWT.BORDER);
		top.setValues(0, 0, 500, 0, 1, 10);
		top.setToolTipText("0 = automatic: every category, or the 50 largest (or coarser dates) when there are too many to read. Set a number to always show only that many largest");
		nulls = new Button(options, SWT.CHECK);
		nulls.setText("NULL X");
		nulls.setToolTipText("Show rows whose X is NULL as their own category");
		nulls.setSelection(true);
		Composite buttons = Ui.row(advanced, 2);
		Ui.button(buttons, "Refresh", "Recompute, ignoring cached data", b -> build(true));
		Ui.button(buttons, "PNG…", "Save the chart as an image", b -> png());
		Ui.button(buttons, "Copy data", "Copy the chart's data as tab-separated text", b -> {
			if (shown != null) {
				Ui.copy(root, Charts.tsv(shown.data()));
			}
		});

		Composite bottom = Ui.grid(sash, 1);
		feedback = new Ui.Feedback(bottom, "Build chart", () -> build(false), () -> build(true));
		chartArea = new Composite(bottom, SWT.NONE);
		chartArea.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		chartArea.setLayout(new FillLayout());
		drill = Ui.grid(bottom, 2);
		drill.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
		drillTitle = Ui.wrapped(drill, 1);
		Ui.button(drill, "Clear", "Close the row list", b -> showDrill(false));
		drillTable = new Table(drill, SWT.BORDER | SWT.FULL_SELECTION);
		drillTable.setHeaderVisible(true);
		GridData data = new GridData(SWT.FILL, SWT.FILL, true, false, 2, 1);
		data.heightHint = 100;
		data.widthHint = 80;
		drillTable.setLayoutData(data);
		drillTable.addListener(SWT.DefaultSelection, e -> {
			if (e.item.getData() instanceof ResultSetRow row) {
				source.controller.setCurrentRow(row);
				source.controller.redrawData(false, true);
			}
		});
		Ui.show(drill, false);
		sash.setWeights(48, 52);
		split = new Ui.Split(sash, scroll, bottom, toggle);
		// In a short panel the header (scope, buttons, status) alone is taller than the panel and left the chart 0x0 (issue 21):
		// while only the results show, drop the scope row and the status line; the toggle and Build chart stay.
		Control[] chrome = {header.getChildren()[0], header.getChildren()[1], status};
		split.onApply(() -> {
			// a current chart only: after a change or an error the status line carries the warning and stays
			boolean compact = split.outputOnly() && shownKey != null && root.getClientArea().height < 420;
			for (Control c : chrome) {
				Ui.show(c, !compact);
			}
			header.layout(true);
			root.layout(true);
		});

		xCombo.addListener(SWT.Selection, e -> {
			suggest();
			changed();
		});
		yCombo.addListener(SWT.Selection, e -> {
			suggest();
			changed();
		});
		scopeCombo.addListener(SWT.Selection, e -> {
			updateStatus();
			dirty = true;
			autoBuild();
		});
		aggCombo.addListener(SWT.Selection, e -> {
			aggChosen = true;
			changed();
		});
		for (Combo c : new Combo[] { unitCombo, seriesCombo, sortCombo }) {
			c.addListener(SWT.Selection, e -> changed());
		}
		top.addListener(SWT.Selection, e -> changed());
		nulls.addListener(SWT.Selection, e -> changed());
		typeCombo.addListener(SWT.Selection, e -> {
			enableAggregate();
			restyle();
		});
		config.addListener(SWT.Resize, e -> relayout());
		root.addListener(SWT.Dispose, e -> {
			execution.cancel();
			cache.clear();
			shown = null;
		});
		reload();
	}

	Composite control() {
		return root;
	}

	private void relayout() {
		int width = scroll.getClientArea().width;
		if (width > 0) {
			scroll.setMinSize(config.computeSize(width, SWT.DEFAULT));
			config.layout(true, true);
		}
	}

	void reload() {
		String x = xCombo.getText(), y = yCombo.getText(), series = seriesCombo.getText();
		columns = source.columns();
		xCombo.removeAll();
		yCombo.removeAll();
		seriesCombo.removeAll();
		yCombo.add(NONE);
		seriesCombo.add(NONE);
		for (Source.Column c : columns) {
			xCombo.add(c.name());
			yCombo.add(c.name());
			seriesCombo.add(c.name());
		}
		xCombo.select(Math.max(0, xCombo.indexOf(x)));
		yCombo.select(Math.max(0, yCombo.indexOf(y)));
		seriesCombo.select(Math.max(0, seriesCombo.indexOf(series)));
		if (!picked || xCombo.indexOf(x) < 0) {
			picked = false;
			autoPick();
		}
		updateScopes();
		suggest();
		dirty = true;
		autoBuild();
	}

	/** Starting fields from the columns' names and types. */
	private void autoPick() {
		if (columns.isEmpty()) {
			return;
		}
		Charts.Pick pick = Charts.autoPick(columns.stream().map(Source.Column::name).toList(), columns.stream().map(Source.Column::kind).toList());
		xCombo.select(pick.x());
		yCombo.select(pick.y() + 1);
		seriesCombo.select(0);
		aggChosen = false;
	}

	/** The Charts tab was selected or left. */
	void visible(boolean on) {
		visible = on;
		autoBuild();
	}

	/** Charts this column on its own: a histogram, breakdown or trend, depending on its type. */
	void chart(String column) {
		int i = xCombo.indexOf(column);
		if (i < 0) {
			return;
		}
		xCombo.select(i);
		yCombo.select(0);
		seriesCombo.select(0);
		typeCombo.select(0);
		syncType();
		aggChosen = false;
		picked = true;
		suggest();
		enableAggregate();
		dirty = true;
		autoBuild();
	}

	/** Builds the chart of rows already in the grid by itself, shortly after the last change. Database scopes always wait for a click. */
	private void autoBuild() {
		if (!visible || !dirty || scheduled || scope().database || root.isDisposed()) {
			return;
		}
		scheduled = true;
		root.getDisplay().timerExec(150, () -> {
			scheduled = false;
			if (!root.isDisposed() && visible && dirty && !scope().database) {
				dirty = false;
				if (execution.running()) {
					execution.cancel();
				}
				build(false);
			}
		});
	}

	/** A field or option changed by hand. */
	private void changed() {
		picked = true;
		dirty = true;
		autoBuild();
	}

	void updateScopes() {
		int selected = Math.max(0, scopeCombo.getSelectionIndex());
		scopeCombo.setItems(String.format("Rows in the grid: %,d", source.rows(Source.Scope.LOADED).size()),
				String.format("Selected rows: %,d", source.rows(Source.Scope.SELECTED).size()), Source.Scope.FULL_QUERY.label,
				Source.Scope.TABLE.label);
		scopeCombo.select(selected);
		updateStatus();
	}

	private void updateStatus() {
		Ui.cancelShown(cancel, execution.running());
		if (!execution.running() && shown == null) {
			status(scope().database ? "Database chart: the SQL is shown before it runs." : "Local chart: no query is sent.");
		}
	}

	private void status(String text) {
		status.setText(text);
		status.setToolTipText(text);
		if (split != null) {
			split.reapply();
		}
		root.layout(true, true);
		relayout();
	}

	private Source.Scope scope() {
		return Source.Scope.values()[Math.max(0, scopeCombo.getSelectionIndex())];
	}

	private Source.Column column(Combo combo) {
		int i = combo.getSelectionIndex() - (combo == xCombo ? 0 : 1);
		return i < 0 || i >= columns.size() ? null : columns.get(i);
	}

	/** Defaults only; every choice can be changed, and nothing is computed here. */
	private void suggest() {
		Source.Column x = column(xCombo), y = column(yCombo);
		if (!aggChosen) {
			Agg agg = y == null ? Agg.COUNT_ROWS
					: y.kind() != Kind.NUMERIC ? Agg.COUNT
							: x != null && x.kind() == Kind.NUMERIC ? Agg.NONE : Agg.SUM;
			aggCombo.select(agg.ordinal());
		}
		unitCombo.setEnabled(x != null && x.kind() == Kind.TEMPORAL);
		if (x != null) {
			typeCombo.setItem(0, "Auto (" + Charts.recommend(x.kind(), y == null ? null : y.kind()).label + ")");
			typeCombo.setText(typeCombo.getItem(Math.max(0, typeCombo.getSelectionIndex())));
		}
		syncType();
	}

	/** Shows the combo's choice on the toggle buttons. */
	private void syncType() {
		int chosen = Math.max(0, typeCombo.getSelectionIndex());
		if (!typeButtons.isEmpty()) {
			typeButtons.get(0).setText(typeCombo.getItem(0));
		}
		for (int i = 0; i < typeButtons.size(); i++) {
			typeButtons.get(i).setSelection(i == chosen);
		}
	}

	/** Histograms count rows and box plots summarise raw values: no aggregation to choose. */
	private void enableAggregate() {
		int i = typeCombo.getSelectionIndex();
		aggCombo.setEnabled(i <= 0 || Type.values()[i - 1] != Type.HISTOGRAM && Type.values()[i - 1] != Type.BOX);
	}

	private Type type() {
		int i = typeCombo.getSelectionIndex();
		if (i > 0) {
			return Type.values()[i - 1];
		}
		Source.Column x = column(xCombo), y = column(yCombo);
		Type auto = Charts.recommend(x == null ? Kind.OTHER : x.kind(), y == null ? null : y.kind());
		// "Auto" must stay valid for the chosen aggregation
		Agg agg = agg();
		if (auto == Type.SCATTER && agg != Agg.NONE) {
			return Type.BAR;
		}
		if (auto == Type.HISTOGRAM && agg != Agg.COUNT_ROWS) {
			return Type.BAR;
		}
		return auto;
	}

	private Agg agg() {
		return Agg.values()[Math.max(0, aggCombo.getSelectionIndex())];
	}

	private static String family(Type type) {
		return switch (type) {
		case BAR, LINE, PIE, DONUT -> "grouped";
		default -> type.name();
		};
	}

	/** The chosen visual type if it can draw this data, else the type the data was built for. */
	private Type typeFor(Built built) {
		Type chosen = type();
		return family(chosen).equals(family(built.type())) ? chosen : built.type();
	}

	private Charts.Spec spec(Type type, Source.Column x) {
		Temporal.Unit unit = x != null && x.kind() == Kind.TEMPORAL ? Temporal.Unit.values()[unitCombo.getSelectionIndex()] : null;
		return Charts.Spec.of(type, agg(), x == null ? Kind.OTHER : x.kind()).with(unit, Sort.values()[sortCombo.getSelectionIndex()],
				top.getSelection(), nulls.getSelection());
	}

	/** Everything that changes the numbers; the visual type within a family does not. */
	private String key(Charts.Spec spec, String identity) {
		return revision + "|" + scope() + "|" + identity + "|" + family(spec.type()) + "|" + xCombo.getText() + "|" + yCombo.getText() + "|"
				+ seriesCombo.getText() + "|" + spec.agg() + "|" + spec.unit() + "|" + spec.sort() + "|" + spec.topN() + "|"
				+ spec.includeNulls();
	}

	/** A change of visual type redraws the data already built. */
	private void restyle() {
		if (shown == null || shownKey == null) {
			return;
		}
		String[] parts = shownKey.split("\\|");
		if (parts.length > 3 && parts[3].equals(family(type()))) {
			draw(shown);
		} else if (scope().database) {
			status("Press Build chart: this chart type needs different data.");
		} else {
			changed();
		}
	}

	/** Scope of the chart being built. */
	private Source.Scope running;

	void invalidate(boolean selectionOnly) {
		if (selectionOnly) {
			updateScopes();
			if (running == Source.Scope.SELECTED && execution.running()) {
				execution.cancel();
				Ui.cancelShown(cancel, false);
				status("Cancelled: the selection changed.");
				feedback.empty("The selection changed. Build the chart again.");
			}
			if (shownKey == null || !shownKey.contains("|SELECTED|")) {
				return;
			}
		} else {
			revision++;
			cache.clear();
		}
		if (execution.cancel()) feedback.empty("The data changed. Build the chart again.");
		Ui.cancelShown(cancel, false);
		if (shown != null) {
			showDrill(false);
			shown = new Built(shown.type(), shown.data(), List.of(), shown.where());
			shownKey = null;
			status("STALE: the data changed after this chart was built. Press Build chart to recompute.");
		}
	}

	private void stop() {
		if (execution.cancel()) {
			feedback.empty("Build the chart again when ready.");
			status(scope().database ? "Cancel requested. The database may still be finishing the query." : "Cancelled.");
		}
		Ui.cancelShown(cancel, false);
	}

	private void build(boolean refresh) {
		Source.Column x = column(xCombo), y = column(yCombo), series = column(seriesCombo);
		Type type = type();
		Charts.Spec spec = spec(type, x);
		String problem = x == null ? "Choose an X field" : Charts.problem(spec, y == null ? null : y.kind(), y != null);
		if (problem != null) {
			status(problem + ".");
			feedback.empty(problem + ". Open Setup to choose fields.");
			return;
		}
		if (execution.running()) {
			status("Already running. Cancel it first.");
			return;
		}
		if (refresh) {
			cache.clear();
		}
		Source.Scope scope = scope();
		running = scope;
		if (scope.database) {
			buildDatabase(scope, spec, x, y, series);
		} else {
			buildLocal(scope, spec, x, y, series);
		}
	}

	private void buildLocal(Source.Scope scope, Charts.Spec spec, Source.Column x, Source.Column y, Source.Column series) {
		List<ResultSetRow> rows = source.rows(scope);
		String key = key(spec, rows.size() + ":" + (scope == Source.Scope.SELECTED
				? java.util.Arrays.hashCode(rows.stream().mapToInt(ResultSetRow::getRowNumber).toArray())
				: 0));
		if (reuse(key)) {
			return;
		}
		// A box plot over everything: X is the measured column when no Y is given.
		Object[] xs = source.values(x, rows);
		Object[] ys = y == null ? null : source.values(y, rows);
		Object[] ss = series == null ? null : source.values(series, rows);
		Built[] result = new Built[1];
		status("Running…");
		feedback.loading("Building chart…");
		split.showOutput();
		execution.start("Data Profiler chart", 0, context -> {
			Charts.Data data = Charts.build(spec, xs, ys, ss, x.name(), y == null ? null : y.name(), context.cancelled());
			result[0] = new Built(spec.type(), data, rows,
					String.format("Local chart of %,d %s", rows.size(), scope == Source.Scope.SELECTED ? "selected rows" : "loaded rows"));
		}, (outcome, message, millis) -> finished(outcome, message, key, result[0], millis));
		Ui.cancelShown(cancel, true);
	}

	private void buildDatabase(Source.Scope scope, Charts.Spec spec, Source.Column x, Source.Column y, Source.Column series) {
		Source.Pushdown p = source.pushdown(scope);
		if (p.problem() != null) {
			status(p.problem() + ".");
			return;
		}
		status("Preparing…");
		feedback.loading("Preparing database query…");
		split.showOutput();
		execution.prepare(p, Ui.preferences().getInt("timeout", 30), from -> {
			Ui.cancelShown(cancel, false);
			runDatabase(scope, spec, x, y, series, p, from);
		}, why -> {
			Ui.cancelShown(cancel, false);
			status("Cannot run on the database: " + why);
			feedback.error("Check the database connection or scope, then retry.");
		});
		Ui.cancelShown(cancel, execution.running());
	}

	private void runDatabase(Source.Scope scope, Charts.Spec spec, Source.Column x, Source.Column y, Source.Column series,
			Source.Pushdown p, String from) {
		DbCharts.Plan plan;
		try {
			plan = DbCharts.plan(p.dialect(), from, spec, Source.reference(p, x), y == null ? null : Source.reference(p, y),
					series == null ? null : Source.reference(p, series), x.name(), y == null ? null : y.name(), false);
		} catch (Exception e) {
			status(e.getMessage());
			return;
		}
		String key = key(spec, from);
		if (reuse(key)) {
			return;
		}
		int seconds = Ui.preferences().getInt("timeout", 30);
		if (!Confirm.run(root.getShell(), p, scope, x.name() + (y == null ? "" : ", " + y.name()),
				"Chart: " + spec.type().label + ", " + spec.agg().label, plan.sql(), seconds)) {
			status("Cancelled; no query was sent.");
			feedback.empty("Run when you are ready.");
			return;
		}
		Built[] result = new Built[1];
		status("Running…");
		feedback.loading("Building chart…");
		split.showOutput();
		execution.start("Data Profiler chart: database", seconds, context -> {
			Charts.Data data = plan.run(context.runner(p.context(), seconds));
			result[0] = new Built(spec.type(), data, List.of(), "Database chart of " + p.connection());
		}, (outcome, message, millis) -> finished(outcome, message, key, result[0], millis));
		Ui.cancelShown(cancel, true);
	}

	private boolean reuse(String key) {
		Built built = cache.get(key);
		if (built == null) {
			return false;
		}
		shownKey = key;
		draw(built);
		status(built.where() + " (cached)" + note(built));
		return true;
	}

	private static String note(Built built) {
		return built.data().note().isEmpty() ? "" : "; " + built.data().note();
	}

	private void finished(Execution.Outcome outcome, String message, String key, Built built, long millis) {
		Ui.cancelShown(cancel, false);
		if (outcome == Execution.Outcome.DONE && built != null) {
			cache.put(key, built);
			shownKey = key;
			draw(built);
			boolean empty = built.data().points().isEmpty() && built.data().boxes().isEmpty();
			status((empty ? "No data to draw. " : "") + built.where() + String.format(" in %,d ms", millis) + note(built));
		} else {
			if (outcome == Execution.Outcome.CANCELLED) feedback.empty("Build the chart again when ready.");
			else feedback.error("The chart could not finish. Check the status above and retry.");
			status(outcome == Execution.Outcome.TIMED_OUT ? "Timed out; a cancel was sent to the database."
					: outcome == Execution.Outcome.CANCELLED ? "Cancelled." : message);
		}
	}

	private void draw(Built built) {
		showDrill(false);
		Type type = typeFor(built);
		try {
			rendered = ChartRenderer.render(type, built.data(), chartArea);
		} catch (Charts.Rejected e) {
			status(e.getMessage() + ".");
			feedback.error("This chart could not be drawn. Check the fields and retry.");
			return;
		}
		shown = built;
		if (built.data().points().isEmpty() && built.data().boxes().isEmpty()) feedback.empty("No data to draw. Change the fields or scope and try again.");
		else feedback.success();
		split.showOutput();
		for (var child : chartArea.getChildren()) {
			child.dispose();
		}
		ChartComposite composite = chart(chartArea, rendered);
		composite.addChartMouseListener(new ChartMouseListener() {
			@Override
			public void chartMouseClicked(ChartMouseEvent event) {
				drill(rendered.point(event.getEntity()));
			}

			@Override
			public void chartMouseMoved(ChartMouseEvent event) {
			}
		});
		chartArea.layout();
	}

	/** Zoom and tooltips only: the widget's own save and print menu goes through AWT, which SWT must not mix with. */
	static ChartComposite chart(Composite parent, ChartRenderer.Rendered rendered) {
		// The default draw sizes must stay: other limits left the canvas blank on GTK.
		return new ChartComposite(parent, SWT.NONE, rendered.chart(), ChartComposite.DEFAULT_WIDTH, ChartComposite.DEFAULT_HEIGHT,
				ChartComposite.DEFAULT_MINIMUM_DRAW_WIDTH, ChartComposite.DEFAULT_MINIMUM_DRAW_HEIGHT,
				ChartComposite.DEFAULT_MAXIMUM_DRAW_WIDTH, ChartComposite.DEFAULT_MAXIMUM_DRAW_HEIGHT, true, false, false, false, true, true);
	}

	/** Lists the loaded rows behind a clicked bar, slice or dot. Sends no query. */
	private void drill(Charts.Point point) {
		if (point == null || shown == null) {
			return;
		}
		drillTable.removeAll();
		for (TableColumn c : drillTable.getColumns()) {
			c.dispose();
		}
		if (point.rows() == null || shown.rows().isEmpty()) {
			drillTitle.setText(point.rows() == null ? "Rows can be listed for charts of loaded or selected rows only."
					: "The data changed; build the chart again to list rows.");
			showDrill(true);
			return;
		}
		int limit = Math.min(500, point.rows().length);
		drillTitle.setText(String.format("%s: %,d rows%s. Double-click goes to the row.", point.label(), point.rows().length,
				limit < point.rows().length ? ", first " + limit + " listed" : ""));
		List<Source.Column> visible = columns.subList(0, Math.min(12, columns.size()));
		for (Source.Column c : visible) {
			TableColumn column = new TableColumn(drillTable, SWT.LEFT);
			column.setText(c.name());
			column.setWidth(90);
		}
		List<ResultSetRow> rows = new ArrayList<>();
		for (int i = 0; i < limit; i++) {
			rows.add(shown.rows().get(point.rows()[i]));
		}
		List<Object[]> values = new ArrayList<>();
		for (Source.Column c : visible) {
			values.add(source.values(c, rows));
		}
		for (int r = 0; r < rows.size(); r++) {
			TableItem item = new TableItem(drillTable, SWT.NONE);
			item.setData(rows.get(r));
			for (int c = 0; c < visible.size(); c++) {
				item.setText(c, Values.display(values.get(c)[r]));
			}
		}
		showDrill(true);
	}

	private void showDrill(boolean visible) {
		Ui.show(drill, visible);
		drill.getParent().layout();
	}

	void expand() {
		if (shown == null) {
			return;
		}
		var shell = Ui.window(root, "Data Profiler chart");
		ChartComposite large = chart(shell, ChartRenderer.render(typeFor(shown), shown.data(), chartArea));
		large.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		Label label = new Label(shell, SWT.WRAP);
		label.setText(status.getText());
		label.setLayoutData(new GridData(SWT.FILL, SWT.BOTTOM, true, false));
		shell.open();
	}

	private void png() {
		if (shown == null) {
			return;
		}
		FileDialog dialog = new FileDialog(root.getShell(), SWT.SAVE);
		dialog.setFilterExtensions(new String[] { "*.png" });
		dialog.setFileName("chart.png");
		dialog.setOverwrite(true);
		String file = dialog.open();
		if (file != null) {
			ChartRenderer.savePng(rendered.chart(), root.getDisplay(), 1200, 750, file);
			status("Saved " + file);
		}
	}
}
