# Architecture

```
ui/ProfilerPanel      IResultSetPanel: two views, change and selection tracking
ui/ProfileView        choose target, columns, metrics; results
ui/ChartsView         choose axes and aggregation; chart, drill-down
ui/Source             the only class that reads DBeaver's result model (adapter)
ui/Execution          one background job per view: timeout, cancel, stale-publish protection
ui/Confirm            shows SQL before any database work
core/                 pure Java: local metrics, charts, temporal bucketing, bounded cache
db/                   QuerySafety (JSqlParser), Dialect, DbPlanner, DbCharts (SQL generation)
```

`core` and `db` have no SWT or DBeaver dependency and are unit-tested headlessly.

## Local path

On the UI thread, `Source` copies references to the values of the selected columns (only those not already cached). The job computes on that copy. A large value that DBeaver has not loaded is reported as unavailable, never fetched.

## Database path

`Source` decides whether the scope is possible. `DbPlanner` turns the selected metrics into as few statements as possible: one aggregate query for the scalar ones, plus separate ones for grouping, top values and histograms. The dialog shows them; DBeaver's `DBCSession` runs them with a statement timeout. Cancel asks the driver to cancel and ignores anything that arrives later.

## Cache and staleness

Results are cached per result revision, scope, columns and metric, in memory only. A change of rows, order, edited cells, columns or filter starts a new revision and marks what is shown as STALE; nothing is recomputed by itself.
