# Verification of 0.1.0-beta.1

Evidence files: [evidence/0.1.0-beta.1](evidence/0.1.0-beta.1).

| Check | Result |
|---|---|
| Unit and SQL tests, with SQLite, PostgreSQL 16, MySQL 8.4, StarRocks 3.3 | 53 passed |
| Integration in real DBeaver 26.2.4 (Linux aarch64) with PostgreSQL | 27 passed |
| Same suite with SQL Ghost Text and Workspace Tabs installed | 27 passed |
| Same suite against the released portable ZIP, network without Internet access | 27 passed |
| Released standard ZIP installs without network; live update site installs | passed (install only, clean DBeaver) |
| Downloaded release assets against SHA256SUMS | match |
| "No query on open / local analysis" | proven from the PostgreSQL statement log |
| Independent code review | 15 findings; fixed with tests where testable, the UI-thread filter assembly is documented as a limitation |

Not verified: macOS, Windows, x86_64, high-DPI, other DBeaver versions, database mode through DBeaver for MySQL/StarRocks/SQLite, continuous window resizing, DBeaver's local column filters, uncommitted cell edits (covered by code, no test), update from one version to the next.

Because of these gaps this is a pre-release, not a stable release.
