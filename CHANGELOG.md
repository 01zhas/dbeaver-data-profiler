# Changelog

## Unreleased

- **Changed (redesign):** the panel now has three tabs. **Summary** opens first and needs no setup: one line per column of the rows in the grid (NULL share, distinct values, a plain-language finding, type, min, max, mean, most common value), calculated in memory and refreshed by itself. Double-click a column, or use "Chart this column", to chart it. **Chart** builds a chart as soon as it is shown (a trend for date + number, a breakdown for category + number, number against number, or a histogram) and rebuilds when a field changes; database scopes still wait for the button and the SQL confirmation. **Metrics** is the former Profile tab for exact metrics, keys and database scopes.
- **Added:** "Report issue…" button in the panel toolbar. It shows a short editable report (plug-in, its version, DBeaver version, platform) and copies it to the clipboard. Nothing else is collected or sent.

## 0.1.0-beta.1 (2026-12-10)

First public pre-release.

- Result set panel with Profile and Charts modes.
- Local analysis of loaded or selected rows; database push-down for PostgreSQL, MySQL, StarRocks and SQLite with SQL preview, timeout and cancel.
- 35 metrics, presets, saved custom preset, bounded cache, stale marking.
- Bar, line, scatter, histogram, pie, donut and box charts with drill-down, copy and PNG export.
