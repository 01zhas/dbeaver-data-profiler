# Limitations

## Scope and selection
- No separate "locally filtered rows" scope. Filtering the grid re-reads the data in DBeaver, and "Rows in the grid" then means those rows.
- Columns are chosen in the panel's list (the grid selection preselects them). No drag and drop and no grid context menu entry.
- Full-query analysis needs a single parseable `SELECT` without parameters or variables, and distinct column names.
- Table editors are closed by DBeaver on disconnect. SQL editor results stay and can still be analysed.

## UI
- At the default height of the results area the panel is cramped: setup and results take turns, and charts are very small. Enlarge the area or use Expand.
- Summary shows as many columns as the panel width allows (the most useful first); Expand shows all. For very large results (over about 3 million values) only the first columns are summarised.
- The automatic chart picks fields by column type and name (columns named id or ending in Id are not treated as measures); it cannot know what you meant, so change X or Y if needed. Dates stored as text (for example in SQLite) are treated as categories.
- Elapsed time is shown when a run finishes, not while it runs.
- Charts: no custom axis titles or legend toggle. Series are not drawn for scatter and box plots from the database. Top N with a series is local only.
- Zoom is by dragging; there is no export of the zoomed view.

## Behaviour
- A cancel or timeout asks the database to stop; the plug-in cannot confirm that it did.
- For filtered results, the filtered SQL is assembled on the UI thread.
- The first time the panel opens in a session it takes longer (93-306 ms measured) than the 50 ms target.
- Statistics are exact. Very large grids need memory for exact distinct counts; above 5,000,000 distinct values the metric fails with a message.
- A chart refuses more than 500 categories (or 20,000 scatter points) unless you use Top N, date grouping or sampling.
- Safety checking of queries cannot see inside user-defined functions: see [SECURITY](../SECURITY.md).
