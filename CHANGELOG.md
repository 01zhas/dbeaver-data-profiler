# Changelog

## Unreleased

- **Fixed (dashboards):** an automatic chart whose X column holds a few whole numbers (at most 30 distinct, like category codes or years) is now a bar chart. It was a scatter plot of tiny dots on a continuous axis (#18). Choosing Scatter yourself still gives a scatter plot.
- **Added (dashboards):** a dashboard opens in its own editor tab (Window > Dashboards…, or the toolbar button). Each widget runs its own read-only SQL on a connection you choose and shows the result as an automatic chart, bar, line, pie, donut, scatter, histogram, box plot, table or single number. Add a widget from the dashboard, or right-click a query in the SQL editor and choose "Add query to dashboard…". Dashboards are saved after every change (one JSON file each in the plug-in's workspace state folder), can be renamed, reordered, refreshed manually or every 30 s / 1 min / 5 min, exported and imported. A widget shows at most 10,000 rows and says so; dates are grouped into a readable number of periods.
- **Changed (look):** charts use a calmer palette, flat bars, no frame or axis lines, outside pie labels without boxes, and drop unreadable category labels instead of overlapping them. The chart type is chosen with a row of toggle buttons instead of a list, list labels sit above the list so it uses the full panel width, secondary buttons are flat, tabs are taller, and the Summary table has no grid lines and marks columns with NULLs.

- **Changed (redesign):** the panel now has three tabs. **Summary** opens first and needs no setup: one line per column of the rows in the grid (NULL share, distinct values, a plain-language finding, type, min, max, mean, most common value), calculated in memory and refreshed by itself. Double-click a column, or use "Chart this column", to chart it. **Chart** builds a chart as soon as it is shown (a trend for date + number, a breakdown for category + number, number against number, or a histogram) and rebuilds when a field changes; database scopes still wait for the button and the SQL confirmation. **Metrics** is the former Profile tab for exact metrics, keys and database scopes.
- **Added:** "Report issue…" button in the panel toolbar. It shows a short editable report (plug-in, its version, DBeaver version, platform) and copies it to the clipboard. Nothing else is collected or sent.

## 0.1.0-beta.1 (2026-12-10)

First public pre-release.

- Result set panel with Profile and Charts modes.
- Local analysis of loaded or selected rows; database push-down for PostgreSQL, MySQL, StarRocks and SQLite with SQL preview, timeout and cancel.
- 35 metrics, presets, saved custom preset, bounded cache, stale marking.
- Bar, line, scatter, histogram, pie, donut and box charts with drill-down, copy and PNG export.
