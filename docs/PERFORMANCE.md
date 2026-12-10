# Performance

Measured 2026-12-10 on an Apple M3 Pro (11 CPUs). Exact algorithms only.

## Computation only

JDK 21.0.13, macOS, `-Xmx2g`, 5 warm-up and 30 measured runs, milliseconds. Excludes copying values from the grid and drawing. Reproduce: `java -cp build/classes tools/Bench.java`.

| rows | operation | p50 | p95 | p99 | allocated MB |
|---|---|---|---|---|---|
| 200 | row count | 0.004 | 0.071 | 0.349 | 0.0 |
| 200 | NULL count (int) | 0.021 | 0.061 | 0.593 | 0.0 |
| 200 | exact distinct (int. 1000 values) | 0.061 | 0.356 | 0.621 | 0.0 |
| 200 | exact distinct (string. all unique) | 0.031 | 0.116 | 0.292 | 0.0 |
| 200 | numeric statistics + median (decimal) | 0.348 | 2.001 | 4.143 | 0.0 |
| 200 | bar chart SUM by 50 categories | 0.441 | 1.398 | 5.236 | 0.1 |
| 200 | cached metric | 0.004 | 0.007 | 0.016 | 0.0 |
| 2 000 | row count | 0.001 | 0.004 | 0.004 | 0.0 |
| 2 000 | NULL count (int) | 0.089 | 0.170 | 0.170 | 0.0 |
| 2 000 | exact distinct (int. 1000 values) | 0.291 | 0.512 | 0.521 | 0.1 |
| 2 000 | exact distinct (string. all unique) | 0.117 | 0.262 | 0.336 | 0.1 |
| 2 000 | numeric statistics + median (decimal) | 0.761 | 1.510 | 1.514 | 0.1 |
| 2 000 | bar chart SUM by 50 categories | 1.442 | 2.858 | 5.053 | 0.3 |
| 2 000 | cached metric | 0.002 | 0.012 | 0.072 | 0.0 |
| 10 000 | row count | 0.001 | 0.002 | 0.005 | 0.0 |
| 10 000 | NULL count (int) | 0.097 | 0.196 | 0.221 | 0.0 |
| 10 000 | exact distinct (int. 1000 values) | 0.377 | 0.444 | 0.526 | 0.2 |
| 10 000 | exact distinct (string. all unique) | 0.300 | 0.471 | 0.504 | 0.4 |
| 10 000 | numeric statistics + median (decimal) | 4.069 | 6.460 | 7.393 | 0.6 |
| 10 000 | bar chart SUM by 50 categories | 2.802 | 3.978 | 4.939 | 1.2 |
| 10 000 | cached metric | 0.002 | 0.009 | 0.010 | 0.0 |
| 100 000 | row count | 0.001 | 0.003 | 0.004 | 0.0 |
| 100 000 | NULL count (int) | 0.240 | 1.276 | 1.374 | 0.0 |
| 100 000 | exact distinct (int. 1000 values) | 7.635 | 13.864 | 16.041 | 1.9 |
| 100 000 | exact distinct (string. all unique) | 8.339 | 34.373 | 72.336 | 5.1 |
| 100 000 | numeric statistics + median (decimal) | 19.472 | 35.796 | 77.208 | 5.9 |
| 100 000 | bar chart SUM by 50 categories | 6.905 | 8.685 | 9.838 | 12.3 |
| 100 000 | cached metric | 0.001 | 0.002 | 0.005 | 0.0 |
| 1 000 000 | row count | 0.001 | 0.001 | 0.007 | 0.0 |
| 1 000 000 | NULL count (int) | 1.581 | 2.485 | 2.697 | 0.0 |
| 1 000 000 | exact distinct (int. 1000 values) | 16.689 | 37.422 | 85.755 | 19.0 |
| 1 000 000 | exact distinct (string. all unique) | 50.687 | 140.896 | 168.019 | 46.5 |
| 1 000 000 | numeric statistics + median (decimal) | 368.089 | 464.917 | 515.612 | 59.8 |
| 1 000 000 | bar chart SUM by 50 categories | 110.845 | 164.812 | 196.242 | 118.9 |
| 1 000 000 | cached metric | 0.001 | 0.002 | 0.004 | 0.0 |

## In DBeaver, 100,000 rows loaded

DBeaver CE 26.2.4 on Linux aarch64 in a container with Xvfb, `-Xmx3g`, 7 runs, from pressing Refresh to the result being shown.

| Operation | UI thread held, median / max | Result shown, median / max |
|---|---|---|
| Row count | 27 / 72 ms | 47 / 569 ms |
| Distinct (int, 1000 values) | 20 / 152 ms | 37 / 274 ms |
| Completeness (unique strings) | 16 / 23 ms | 28 / 52 ms |
| Numeric statistics | 15 / 21 ms | 34 / 116 ms |
| Bar chart, top 20 | 16 / 40 ms | 43 / 182 ms |

Seven runs are too few for a p95; the maxima are the first run or outliers. 200 / 2k / 10k / 1M rows were measured for computation only, not in the UI.

## Against the targets

| Target (p95) | Measured |
|---|---|
| Panel open ≤ 50 ms | 2-15 ms when warm; **93-306 ms on first open: not met** |
| Row count from metadata ≤ 5 ms | computation < 0.01 ms; **shown in 47 ms median in the UI: not met end to end** |
| Cached ≤ 10 ms | computation met; end-to-end not measured |
| Count + NULL, 100k ≤ 100 ms | met (28 ms median shown) |
| Distinct, 100k ≤ 300 ms | met (37 ms median shown) |
| Distinct, 1M ≤ 2 s | computation met (141 ms p95); not measured in the UI |
| Chart, 10k ≤ 150 ms | computation met (4 ms p95) |
| Cancel acknowledged ≤ 100 ms | met (7-51 ms observed) |
