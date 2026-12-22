package dev.dataprofiler;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Dashboard;
import dev.dataprofiler.core.Dashboard.Widget;
import dev.dataprofiler.core.DashboardChart;
import dev.dataprofiler.core.DashboardStore;
import dev.dataprofiler.core.Kind;
import dev.dataprofiler.core.Table;

class DashboardTest {
	private static Table sales() {
		return new Table(List.of("city", "amount"), List.of(Kind.STRING, Kind.NUMERIC),
				List.of(new Object[] { "A", 10 }, new Object[] { "B", 20 }, new Object[] { "A", 5 }), false);
	}

	@Test
	void storeRoundTripListRenameDelete(@TempDir Path dir) throws Exception {
		DashboardStore store = new DashboardStore(dir);
		Dashboard d = new Dashboard();
		d.name = "Sales";
		Widget w = new Widget();
		w.title = "By city";
		w.sql = "select city, sum(a) from t group by city";
		w.view = Dashboard.View.PIE;
		w.agg = Charts.Agg.SUM;
		d.widgets.add(w);
		store.save(d);
		Dashboard back = store.load(d.id);
		assertEquals("Sales", back.name);
		assertEquals(Dashboard.View.PIE, back.widgets.get(0).view);
		assertEquals(Charts.Agg.SUM, back.widgets.get(0).agg);
		assertEquals(w.sql, back.widgets.get(0).sql);
		back.name = "Sales 2";
		store.save(back);
		assertEquals(List.of("Sales 2"), store.list().stream().map(x -> x.name).toList());
		store.delete(d.id);
		assertTrue(store.list().isEmpty());
		assertNull(store.load(d.id));
	}

	@Test
	void damagedFileDoesNotHideOthers(@TempDir Path dir) throws Exception {
		DashboardStore store = new DashboardStore(dir);
		Dashboard d = new Dashboard();
		store.save(d);
		Files.writeString(dir.resolve("broken.json"), "{ not json");
		assertEquals(1, store.list().size());
	}

	@Test
	void importGetsNewIdAndExportRoundTrips(@TempDir Path dir) throws Exception {
		DashboardStore store = new DashboardStore(dir.resolve("store"));
		Dashboard d = new Dashboard();
		d.widgets.add(new Widget());
		Path file = dir.resolve("out.json");
		DashboardStore.export(d, file);
		Dashboard in = store.importFile(file);
		assertNotEquals(d.id, in.id);
		assertEquals(1, store.list().size());
		assertThrows(RuntimeException.class, () -> store.importFile(Files.writeString(dir.resolve("bad.json"), "[1]")));
	}

	@Test
	void idCannotEscapeTheFolder(@TempDir Path dir) {
		assertThrows(IllegalArgumentException.class, () -> new DashboardStore(dir).delete("../x"));
	}

	@Test
	void repeatedCategoriesAreSummedAndSingleRowsKept() {
		Widget w = new Widget();
		Charts.Data sum = DashboardChart.build(w, sales(), () -> false).data();
		assertEquals(List.of("A=15", "B=20"), sum.points().stream().map(p -> p.label() + "=" + p.y().toPlainString()).toList());
		Table once = new Table(sales().names(), sales().kinds(), sales().rows().subList(0, 2), false);
		DashboardChart.Plan plan = DashboardChart.build(w, once, () -> false);
		assertEquals(Charts.Type.BAR, plan.type());
		assertEquals(List.of("A=10", "B=20"), plan.data().points().stream().map(p -> p.label() + "=" + p.y().toPlainString()).toList());
	}

	@Test
	void fewWholeNumbersAreBarsAndMeasurementsStayScatter() {
		Widget w = new Widget();
		List<Kind> kinds = List.of(Kind.NUMERIC, Kind.NUMERIC);
		Table codes = new Table(List.of("cat", "total"), kinds,
				List.of(new Object[] { 0, 5 }, new Object[] { 1, 7 }, new Object[] { 4, 2 }), false);
		assertEquals(Charts.Type.BAR, DashboardChart.build(w, codes, () -> false).type());
		Table fractions = new Table(List.of("cat", "total"), kinds,
				List.of(new Object[] { 0.5, 5 }, new Object[] { 1.5, 7 }), false);
		assertEquals(Charts.Type.SCATTER, DashboardChart.build(w, fractions, () -> false).type());
		w.view = Dashboard.View.SCATTER;
		assertEquals(Charts.Type.SCATTER, DashboardChart.build(w, codes, () -> false).type());
	}

	@Test
	void explicitColumnsAndForcedType() {
		Widget w = new Widget();
		w.view = Dashboard.View.DONUT;
		w.x = "city";
		w.y = "amount";
		assertEquals(Charts.Type.DONUT, DashboardChart.build(w, sales(), () -> false).type());
		w.y = "nope";
		assertThrows(Charts.Rejected.class, () -> DashboardChart.build(w, sales(), () -> false));
	}

	@Test
	void singleColumnCountsRowsAndEmptyIsExplained() {
		Table one = new Table(List.of("city"), List.of(Kind.STRING), List.of(new Object[] { "A" }, new Object[] { "A" }), false);
		assertEquals("2", DashboardChart.build(new Widget(), one, () -> false).data().points().get(0).y().toPlainString());
		Table none = new Table(List.of("city"), List.of(Kind.STRING), List.of(), false);
		assertThrows(Charts.Rejected.class, () -> DashboardChart.build(new Widget(), none, () -> false));
	}

	@Test
	void numberTile() {
		assertEquals("10", DashboardChart.number(sales()));
		assertEquals("amount", DashboardChart.numberLabel(sales()));
	}

	@Test
	void datesAreGroupedIntoReadableBuckets() {
		java.util.List<Object[]> rows = new java.util.ArrayList<>();
		java.time.LocalDateTime start = java.time.LocalDateTime.of(2024, 1, 1, 0, 0);
		for (int i = 0; i < 720; i++) {
			rows.add(new Object[] { java.sql.Timestamp.valueOf(start.plusHours(i * 5)), 1 });
		}
		Table t = new Table(List.of("at", "n"), List.of(Kind.TEMPORAL, Kind.NUMERIC), rows, false);
		DashboardChart.Plan plan = DashboardChart.build(new Widget(), t, () -> false);
		assertEquals(Charts.Type.LINE, plan.type());
		assertTrue(plan.data().points().size() <= 60, "points: " + plan.data().points().size());
		assertEquals(720, plan.data().points().stream().mapToInt(p -> p.y().intValue()).sum());
	}

	@Test
	void namingXKeepsTheMeasureAndNoneKeepsRepeatedRows() {
		Widget w = new Widget();
		w.x = "city";
		Charts.Data data = DashboardChart.build(w, sales(), () -> false).data();
		assertEquals(List.of("A=15", "B=20"), data.points().stream().map(p -> p.label() + "=" + p.y().toPlainString()).toList());
		w.agg = Charts.Agg.NONE;
		assertEquals(3, DashboardChart.build(w, sales(), () -> false).data().points().size());
	}
}
