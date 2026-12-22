<p align="center"><img src="docs/media/logo.svg" width="88" height="88" alt=""></p>

<h1 align="center">Data Profiler</h1>

<p align="center"><strong>Selective data profiling and quick charts, in a panel next to your DBeaver result grid.</strong></p>

<p align="center">
  <img alt="Status: 0.1.0-beta.1" src="https://img.shields.io/badge/status-0.1.0--beta.1-orange?style=flat-square"> 
  <a href="#compatibility"><img alt="DBeaver CE 26.2" src="https://img.shields.io/badge/DBeaver%20CE-26.2-2E8B74?style=flat-square"></a> 
  <a href="#compatibility"><img alt="Java 21+" src="https://img.shields.io/badge/Java-21%2B-0969da?style=flat-square"></a> 
  <a href="LICENSE"><img alt="Apache-2.0" src="https://img.shields.io/badge/license-Apache--2.0-blue?style=flat-square"></a> 
  <a href="https://github.com/01zhas/dbeaver-data-profiler/stargazers"><img alt="GitHub stars" src="https://img.shields.io/github/stars/01zhas/dbeaver-data-profiler?style=flat-square"></a>
</p>

<p align="center">
  <a href="#install">Install</a> ·
  <a href="#what-it-does">What it does</a> ·
  <a href="#compatibility">Compatibility</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="#documentation">Documentation</a>
</p>

**Pre-release (0.1.0-beta.1).** Verified in DBeaver CE 26.2.4 on Linux aarch64 only. See [what is and is not verified](docs/VERIFICATION.md).

![Slideshow of screenshots: profile, bar, donut, histogram, drill-down](docs/media/demo.gif)

## What it does

- Opens as a result set panel in the SQL editor and the table data editor.
- **Summary** (first tab, nothing to set up): one line per column of the rows in the grid, with NULL share, distinct values, min, max, mean, most common value and a short finding such as "mostly NULL". Calculated in memory; no query is sent.
- **Chart**: builds itself when you open the tab, choosing the fields from the column types. Change X, Y or the type and it redraws. Double-click a column in Summary to chart it.
- **Metrics**: for exact work. You choose the columns and metrics; nothing database-side runs until you have seen the SQL and pressed Run.
- **Rows in the grid** (default), **Selected rows**: computed from values already in the grid. No SQL, no fetching, works while disconnected.
- **All rows of this result** (your query with its filters), **Whole table** (the underlying table, ignoring query and filters): aggregated inside the database, only after you have seen the SQL and pressed Run. PostgreSQL, MySQL, StarRocks, SQLite.
- Dataset, single column, several columns side by side, or composite key.
- Bar, line, scatter, histogram, pie, donut and box charts; click a bar or point to list the loaded rows behind it.
- Copy values, export CSV and PNG.

| Profile | Chart and drill-down | Confirmation before database work |
|---|---|---|
| ![Profile](docs/media/profile.png) | ![Drill-down](docs/media/drill-down.png) | ![Dialog](docs/media/database-confirm.png) |

## Dashboards

Open **Window > Dashboards…** (or the toolbar button) to create a dashboard. It opens in its own editor tab, like Metabase or Superset: add widgets, give each one a connection and a SQL query, and pick how to show it (automatic chart, bar, line, pie, donut, scatter, histogram, box plot, table or number). In the SQL editor, right-click a query and choose **Add query to dashboard…**. Dashboards are saved automatically, can refresh on a timer, and can be exported to and imported from a JSON file. Only read-only SELECT queries run.

## Install

1. Download `data-profiler-0.1.0-beta.1.zip` from [Releases](https://github.com/01zhas/dbeaver-data-profiler/releases) (or the `-portable` ZIP for machines without Internet access).
2. In DBeaver: **Help → Install New Software → Add → Archive**, pick the ZIP, select *Data Profiler for DBeaver*, finish and restart.
3. Open a result and choose **Data Profiler** among the panels on the right edge of the grid.

Online update site and uninstalling: [docs/INSTALL.md](docs/INSTALL.md).

The result area of a SQL editor is short by default. Drag the editor/results divider up, or use the panel's **Expand** button.

## Compatibility

| | Status |
|---|---|
| DBeaver CE 26.2.4, Linux aarch64 | Verified |
| Other DBeaver versions, macOS, Windows | Not verified |
| Database work (Full query result, Entire table) | PostgreSQL, MySQL, StarRocks, SQLite |
| Loaded rows, Selected rows | Any database: computed from values already in the grid |

Details: [docs/VERIFICATION.md](docs/VERIFICATION.md), [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

## Privacy

No network access of its own and no telemetry. Opening the panel sends no query. A query runs only after you have seen its SQL and pressed Run.

## Documentation

[Metric definitions](docs/METRICS.md) · [Database support](docs/COMPATIBILITY.md) · [Limitations](docs/LIMITATIONS.md) · [Performance](docs/PERFORMANCE.md) · [Architecture](docs/ARCHITECTURE.md) · [Design decisions](docs/DECISIONS.md) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

## The DBeaver plug-in suite

Six plug-ins by the same author. Each installs and updates on its own; [Platypus](https://github.com/01zhas/dbeaver-platypus) installs them together.

<p align="center"><img src="docs/media/suite.png" alt="Marks of the six plug-ins: SQL Ghost Text, Data Profiler, Workspace Tabs, Multi-Caret, JSON Tools, Platypus" width="900"></p>

| Plug-in | What it adds |
|---|---|
| **[SQL Ghost Text](https://github.com/01zhas/dbeaver-sql-autocomplete)** | Finishes the SQL statement you were about to write |
| **Data Profiler** (this plug-in) | Profile columns and chart results |
| **[Workspace Tabs](https://github.com/01zhas/dbeaver-workspace-tabs)** | Folders, search and preview for open editors |
| **[Multi-Caret](https://github.com/01zhas/dbeaver-multi-caret)** | Many carets and one-step SQL wrapping |
| **[JSON Tools](https://github.com/01zhas/dbeaver-json-tools)** | JSON tree, search and copy path as SQL |
| **[Platypus](https://github.com/01zhas/dbeaver-platypus)** | One install for the whole suite |

Independent of, and installable alongside, [SQL Ghost Text](https://github.com/01zhas/dbeaver-sql-autocomplete) and [Workspace Tabs](https://github.com/01zhas/dbeaver-workspace-tabs).

Apache-2.0. Not affiliated with DBeaver Corp.
