# Security

Report vulnerabilities privately through GitHub: **Security → Report a vulnerability** on this repository. Do not open a public issue for them.

## What the plug-in does with your data

- Local analysis reads values already loaded in the grid. Nothing is written to disk and nothing is sent anywhere. The plug-in has no network code and no telemetry.
- Only your selections (preset, metrics, timeout) are saved in DBeaver's preferences.
- CSV export neutralises cells that a spreadsheet would run as formulas.

## Database mode

It sends read queries over your connection, with your privileges, after showing them. A full-query analysis re-runs your `SELECT` as a sub-query. Queries are refused when the parser sees anything but a single `SELECT`, row locks, `INTO`, executable comments, parameters, or a function on a list of known side-effect functions.

**That list cannot be complete.** A function you or an extension defined can change data when it is merely selected, and no client-side check can know. If your query calls such functions, do not run it again through the profiler. A read-only database role is the reliable protection.
