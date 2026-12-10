# Technical decision record (2026-12-10)

Target: DBeaver CE 26.2.x (APIs inspected in 26.2.4 and 26.2.5).

## Integration
- Public extension point `org.jkiss.dbeaver.resultset.panel` (`IResultSetPanel`), the same one Calc, Grouping and Metadata use. Works wherever a result set viewer is: SQL editor and table data editor.
- Data comes from `IResultSetController.getModel()`. Selected values are copied on the UI thread into a snapshot; all computation runs in a background job on the snapshot.
- Database mode uses the viewer's own execution context and DBeaver's statement, timeout and cancel APIs.

## Charting
| Candidate | License | In DBeaver already | Chart types needed | Cost |
|---|---|---|---|---|
| JFreeChart 1.5 + SWT bridge | LGPL-2.1+ | **yes** (`org.jkiss.bundle.jfreechart`, `org.jkiss.dbeaver.ui.charts`) | bar, line, scatter, histogram, pie/donut, box | none: `Require-Bundle` |
| Eclipse SWTChart | EPL-2.0 | no | no pie or box plot in the core module | bundle and maintain |
| XChart | Apache-2.0 | no | AWT/Swing only | SWT_AWT bridge |

**Chosen: the bundled JFreeChart.** Nothing is redistributed.

## Statistics
Candidates: Apache Commons Math / Commons Statistics (Apache-2.0, double-based, would be bundled), or the JDK. **Chosen: JDK only.** The required statistics are small, and `BigDecimal` accumulation keeps large integers and high-precision decimals exact, which double-based libraries do not.

## SQL safety
`com.github.jsqlparser` (bundled with DBeaver) decides whether a query is a single, side-effect-free `SELECT`. If it cannot be parsed, full-query analysis is refused. No regular-expression parsing.

## Not used
Embedded analytical database, web runtime, approximate sketches (exact calculation is fast enough at the sizes a result grid holds).

## License
Apache-2.0, the same as DBeaver CE.
