package dev.dataprofiler.ui;

import java.awt.Color;
import java.awt.geom.Rectangle2D;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.StandardChartTheme;
import org.jfree.chart.plot.DefaultDrawingSupplier;
import org.jfree.chart.axis.CategoryLabelPositions;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.entity.CategoryItemEntity;
import org.jfree.chart.entity.ChartEntity;
import org.jfree.chart.entity.PieSectionEntity;
import org.jfree.chart.entity.XYItemEntity;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.PiePlot;
import org.jfree.chart.plot.Plot;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.category.BarRenderer;
import org.jfree.chart.renderer.category.BoxAndWhiskerRenderer;
import org.jfree.chart.renderer.category.StandardBarPainter;
import org.jfree.data.category.DefaultCategoryDataset;
import org.jfree.data.general.DefaultPieDataset;
import org.jfree.data.statistics.BoxAndWhiskerItem;
import org.jfree.data.statistics.DefaultBoxAndWhiskerCategoryDataset;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;
import org.jfree.swt.SWTGraphics2D;

import dev.dataprofiler.core.Charts;
import dev.dataprofiler.core.Charts.Point;
import dev.dataprofiler.core.Charts.Type;

/** Draws chart data with the JFreeChart that DBeaver ships, using the colors of the current theme. */
final class ChartRenderer {
	/** The chart plus what a clicked item means. */
	record Rendered(JFreeChart chart, Map<String, Point> byKey, List<List<Point>> bySeries) {
		Point point(ChartEntity entity) {
			if (entity instanceof CategoryItemEntity c) {
				return byKey.get(c.getRowKey() + "\u0000" + c.getColumnKey());
			}
			if (entity instanceof PieSectionEntity p) {
				return byKey.get("\u0000" + p.getSectionKey());
			}
			if (entity instanceof XYItemEntity x && x.getSeriesIndex() < bySeries.size()) {
				return bySeries.get(x.getSeriesIndex()).get(x.getItem());
			}
			return null;
		}
	}

	/** Distinct, calm series colors that read on light and dark themes. */
	private static final java.awt.Paint[] PALETTE = { new Color(0x4E79A7), new Color(0xF28E2B), new Color(0xE15759),
			new Color(0x76B7B2), new Color(0x59A14F), new Color(0xEDC948), new Color(0xB07AA1), new Color(0xFF9DA7),
			new Color(0x9C755F), new Color(0xBAB0AC) };

	private ChartRenderer() {
	}

	static Rendered render(Type type, Charts.Data data, Control theme) {
		Map<String, Point> byKey = new HashMap<>();
		java.util.ArrayList<List<Point>> bySeries = new java.util.ArrayList<>();
		boolean series = data.points().stream().anyMatch(p -> !p.series().isEmpty());
		String x = data.xTitle(), y = data.yTitle();
		JFreeChart chart;
		switch (type) {
		case SCATTER -> {
			Map<String, List<Point>> groups = new java.util.LinkedHashMap<>();
			data.points().forEach(p -> groups.computeIfAbsent(p.series(), k -> new java.util.ArrayList<>()).add(p));
			XYSeriesCollection set = new XYSeriesCollection();
			groups.forEach((name, points) -> {
				XYSeries s = new XYSeries(name.isEmpty() ? y : name, false, true);
				points.forEach(p -> s.add(((Number) p.x()).doubleValue(), p.y().doubleValue()));
				set.addSeries(s);
				bySeries.add(points);
			});
			chart = ChartFactory.createScatterPlot(null, x, y, set, PlotOrientation.VERTICAL, series, true, false);
			if (chart.getPlot() instanceof XYPlot plot) {
				((NumberAxis) plot.getDomainAxis()).setAutoRangeIncludesZero(false);
				((NumberAxis) plot.getRangeAxis()).setAutoRangeIncludesZero(false);
			}
		}
		case PIE, DONUT -> {
			if (series || data.points().stream().anyMatch(p -> p.y() != null && p.y().signum() < 0)) {
				throw new Charts.Rejected("A pie needs one series of non-negative values");
			}
			DefaultPieDataset<String> set = new DefaultPieDataset<>();
			for (Point p : data.points()) {
				String key = unique(byKey, "", p.label());
				set.setValue(key, p.y());
				byKey.put("\u0000" + key, p);
			}
			chart = type == Type.PIE ? ChartFactory.createPieChart(null, set, true, true, false)
					: ChartFactory.createRingChart(null, set, true, true, false);
		}
		case BOX -> {
			DefaultBoxAndWhiskerCategoryDataset set = new DefaultBoxAndWhiskerCategoryDataset();
			for (Charts.Box b : data.boxes()) {
				set.add(new BoxAndWhiskerItem(b.mean(), b.median(), b.q1(), b.q3(), b.min(), b.max(), b.min(), b.max(), List.of()), y, b.label());
			}
			chart = ChartFactory.createBoxAndWhiskerChart(null, x, y, set, false);
			if (chart.getPlot() instanceof CategoryPlot plot && plot.getRenderer() instanceof BoxAndWhiskerRenderer boxes) {
				boxes.setMeanVisible(false); // its large dot hides the median; the mean is in "Copy data"
				boxes.setMaximumBarWidth(0.12);
			}
		}
		default -> {
			DefaultCategoryDataset set = new DefaultCategoryDataset();
			for (Point p : data.points()) {
				String row = p.series().isEmpty() ? y : p.series();
				String column = unique(byKey, row, p.label());
				set.addValue(p.y(), row, column);
				byKey.put(row + "\u0000" + column, p);
			}
			chart = type == Type.LINE
					? ChartFactory.createLineChart(null, x, y, set, PlotOrientation.VERTICAL, series, true, false)
					: ChartFactory.createBarChart(null, x, y, set, PlotOrientation.VERTICAL, series, true, false);
		}
		}
		style(chart, theme, type);
		return new Rendered(chart, byKey, bySeries);
	}

	/** Categories must be distinct keys; equal labels (aggregation None) get a counter. */
	private static String unique(Map<String, Point> taken, String row, String label) {
		String key = label;
		for (int i = 2; taken.containsKey(row + "\u0000" + key); i++) {
			key = label + " #" + i;
		}
		return key;
	}

	private static Color awt(RGB c) {
		return new Color(c.red, c.green, c.blue);
	}

	private static void style(JFreeChart chart, Control control, Type type) {
		Color background = awt(control.getBackground().getRGB());
		Color foreground = awt(control.getForeground().getRGB());
		Color grid = new Color(foreground.getRed(), foreground.getGreen(), foreground.getBlue(), 48);
		StandardChartTheme theme = (StandardChartTheme) StandardChartTheme.createJFreeTheme();
		var font = control.getFont().getFontData()[0];
		int size = Math.max(9, Math.round(font.getHeight() * (SWT.getPlatform().equals("cocoa") ? 1f : 1.33f)));
		theme.setRegularFont(new java.awt.Font(font.getName(), java.awt.Font.PLAIN, size));
		theme.setSmallFont(new java.awt.Font(font.getName(), java.awt.Font.PLAIN, size - 1));
		theme.setLargeFont(new java.awt.Font(font.getName(), java.awt.Font.PLAIN, size + 1));
		theme.setExtraLargeFont(new java.awt.Font(font.getName(), java.awt.Font.BOLD, size + 2));
		theme.setChartBackgroundPaint(background);
		theme.setPlotBackgroundPaint(background);
		theme.setLegendBackgroundPaint(background);
		theme.setLegendItemPaint(foreground);
		theme.setAxisLabelPaint(foreground);
		theme.setTickLabelPaint(foreground);
		theme.setDomainGridlinePaint(grid);
		theme.setRangeGridlinePaint(grid);
		theme.setPlotOutlinePaint(grid);
		theme.setLabelLinkPaint(foreground);
		theme.setDrawingSupplier(new DefaultDrawingSupplier(PALETTE, DefaultDrawingSupplier.DEFAULT_OUTLINE_PAINT_SEQUENCE,
				DefaultDrawingSupplier.DEFAULT_STROKE_SEQUENCE, DefaultDrawingSupplier.DEFAULT_OUTLINE_STROKE_SEQUENCE,
				DefaultDrawingSupplier.DEFAULT_SHAPE_SEQUENCE));
		theme.apply(chart);
		chart.setAntiAlias(true);
		chart.setTextAntiAlias(true);
		if (chart.getLegend() != null) {
			chart.getLegend().setFrame(org.jfree.chart.block.BlockBorder.NONE);
			chart.getLegend().setPosition(org.jfree.chart.ui.RectangleEdge.BOTTOM);
		}
		Plot plot = chart.getPlot();
		plot.setOutlineVisible(false);
		if (plot instanceof XYPlot xy) {
			for (var axis : new org.jfree.chart.axis.ValueAxis[] { xy.getDomainAxis(), xy.getRangeAxis() }) {
				axis.setAxisLineVisible(false);
				axis.setTickMarksVisible(false);
			}
			xy.setDomainGridlinesVisible(false);
		}
		if (plot instanceof CategoryPlot category) {
			int columns = category.getDataset().getColumnCount();
			if (columns > 60) {
				category.getDomainAxis().setTickLabelsVisible(false); // too many to read; the tooltip names each one
			} else if (columns > 20) {
				category.getDomainAxis().setCategoryLabelPositions(CategoryLabelPositions.UP_90);
			} else if (columns > 3) {
				category.getDomainAxis().setCategoryLabelPositions(CategoryLabelPositions.UP_45);
			}
			category.getDomainAxis().setAxisLineVisible(false);
			category.getDomainAxis().setTickMarksVisible(false);
			category.getRangeAxis().setAxisLineVisible(false);
			category.getRangeAxis().setTickMarksVisible(false);
			category.setDomainGridlinesVisible(false);
			category.setRangeGridlinePaint(grid);
			if (category.getRenderer() instanceof org.jfree.chart.renderer.category.LineAndShapeRenderer line) {
				line.setDefaultStroke(new java.awt.BasicStroke(2.2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
				line.setDefaultShapesVisible(columns <= 40);
			}
			category.getDomainAxis().setMaximumCategoryLabelWidthRatio(1.2f);
			if (category.getRenderer() instanceof BarRenderer bar) {
				bar.setBarPainter(new StandardBarPainter());
				bar.setShadowVisible(false);
				bar.setDrawBarOutline(false);
				bar.setMaximumBarWidth(0.12);
				if (type != Type.HISTOGRAM) {
					category.getDomainAxis().setCategoryMargin(0.3);
				}
				if (type == Type.HISTOGRAM) {
					bar.setItemMargin(0);
					category.getDomainAxis().setCategoryMargin(0);
				}
			}
		}
		if (plot instanceof PiePlot<?> pie) {
			pie.setShadowPaint(null);
			pie.setLabelPaint(foreground);
			pie.setLabelBackgroundPaint(null);
			pie.setLabelOutlinePaint(null);
			pie.setLabelShadowPaint(null);
			pie.setLabelLinkPaint(grid);
			pie.setDefaultSectionOutlinePaint(background);
			pie.setSectionOutlinesVisible(true);
			if (pie.getDataset().getItemCount() > 8) {
				pie.setLabelGenerator(null); // many slices: the legend and tooltips carry the names
			}
		}
	}

	/** Renders through SWT only (no AWT windows or images). */
	static void savePng(JFreeChart chart, Display display, int width, int height, String file) {
		Image image = new Image(display, width, height);
		GC gc = new GC(image);
		SWTGraphics2D g = new SWTGraphics2D(gc);
		try {
			chart.draw(g, new Rectangle2D.Double(0, 0, width, height));
			ImageLoader loader = new ImageLoader();
			loader.data = new org.eclipse.swt.graphics.ImageData[] { image.getImageData() };
			loader.save(file, SWT.IMAGE_PNG);
		} finally {
			g.dispose();
			gc.dispose();
			image.dispose();
		}
	}
}
