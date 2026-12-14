<img src="docs/media/logo.svg" width="72" alt="">

# Data Profiler for DBeaver

Selective data profiling and quick charts, in a panel next to your DBeaver result grid.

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
- **You choose** the columns and metrics. Opening the panel computes nothing and sends no query. The default is a row count.
- **Loaded rows** (default), **Selected rows**: computed from values already in the grid. No SQL, no fetching, works while disconnected.
- **Full query result**, **Entire table**: aggregated inside the database, only after you have seen the SQL and pressed Run. PostgreSQL, MySQL, StarRocks, SQLite.
- Dataset, single column, several columns side by side, or composite key.
- Bar, line, scatter, histogram, pie, donut and box charts; click a bar or point to list the loaded rows behind it.
- Copy values, export CSV and PNG.

| Profile | Chart and drill-down | Confirmation before database work |
|---|---|---|
| ![Profile](docs/media/profile.png) | ![Drill-down](docs/media/drill-down.png) | ![Dialog](docs/media/database-confirm.png) |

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

Independent of, and installable alongside, [SQL Ghost Text](https://github.com/01zhas/dbeaver-sql-autocomplete) and [Workspace Tabs](https://github.com/01zhas/dbeaver-workspace-tabs).

Apache-2.0. Not affiliated with DBeaver Corp.
