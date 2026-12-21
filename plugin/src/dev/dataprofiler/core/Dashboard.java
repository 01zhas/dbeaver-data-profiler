package dev.dataprofiler.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A saved set of widgets, each backed by its own SQL query. Plain data so it can be stored as JSON. */
public final class Dashboard {
	public String id = UUID.randomUUID().toString();
	public String name = "Dashboard";
	public List<Widget> widgets = new ArrayList<>();
	/** 0 = only when asked. */
	public int refreshSeconds;

	/** How a widget shows its query result. AUTO picks a chart from the column types. */
	public enum View {
		AUTO("Automatic chart"), BAR("Bar"), LINE("Line"), PIE("Pie"), DONUT("Donut"), SCATTER("Scatter"),
		HISTOGRAM("Histogram"), BOX("Box plot"), TABLE("Table"), NUMBER("Number");

		public final String label;

		View(String label) {
			this.label = label;
		}

		/** The chart type this view forces, or null for AUTO, TABLE and NUMBER. */
		public Charts.Type chart() {
			return switch (this) {
			case BAR -> Charts.Type.BAR;
			case LINE -> Charts.Type.LINE;
			case PIE -> Charts.Type.PIE;
			case DONUT -> Charts.Type.DONUT;
			case SCATTER -> Charts.Type.SCATTER;
			case HISTOGRAM -> Charts.Type.HISTOGRAM;
			case BOX -> Charts.Type.BOX;
			default -> null;
			};
		}
	}

	public static final class Widget {
		public String id = UUID.randomUUID().toString();
		public String title = "";
		public String sql = "";
		/** DBeaver data source id and the name shown when that connection no longer exists. */
		public String dataSourceId = "";
		public String dataSourceName = "";
		public View view = View.AUTO;
		/** Column names; empty means "choose from the types". */
		public String x = "";
		public String y = "";
		/** Null means: keep the rows as the query returned them. */
		public Charts.Agg agg;
		public boolean wide;

		public Widget copy() {
			Widget w = new Widget();
			w.id = id;
			w.title = title;
			w.sql = sql;
			w.dataSourceId = dataSourceId;
			w.dataSourceName = dataSourceName;
			w.view = view;
			w.x = x;
			w.y = y;
			w.agg = agg;
			w.wide = wide;
			return w;
		}
	}

	public Widget widget(String widgetId) {
		return widgets.stream().filter(w -> w.id.equals(widgetId)).findFirst().orElse(null);
	}
}
