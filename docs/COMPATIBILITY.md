# Compatibility

## Database mode

| | PostgreSQL | MySQL | StarRocks | SQLite |
|---|---|---|---|---|
| SQL tested against a real server | 16 | 8.4 | 3.3 (all-in-one) | JDBC 3.49 |
| Tested through DBeaver | yes | no | no | no |
| Percentiles, median, box plot | yes | no | yes (percentile_cont) | no |
| Variance, standard deviation | yes | yes | yes | no |
| Other metrics and charts | yes | yes | yes | yes |

Unavailable metrics are reported as Unsupported, never approximated. Other databases: local analysis only.

## Local analysis

Independent of the database: it reads the grid. Exercised through DBeaver with PostgreSQL results.

## DBeaver and platforms

| | Status |
|---|---|
| DBeaver CE 26.2.4, Linux aarch64 (GTK) | verified by the integration suite |
| SQL Ghost Text 3.3.0, Workspace Tabs 1.0.0-rc.1 installed together | suite passes; the Workspace Tabs view was not opened during it |
| macOS, Windows, x86_64 | **not verified** |
| High-DPI | **not verified** |
| Other DBeaver versions | **not verified** (compiles against 26.2.5) |
