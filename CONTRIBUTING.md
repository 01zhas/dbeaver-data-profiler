# Contributing

## Build and test

Needs JDK 21, an installed DBeaver CE (compile input only) and the JUnit 5 jars in `~/.m2/repository`.

```bash
./build.sh test
```

`SQLITE_JAR` enables the SQLite tests. `PG_URL`, `MYSQL_URL`, `STARROCKS_URL` (with `PG_JDBC`, `MYSQL_JDBC` jars) enable the same tests against disposable servers.

## Package and integration test

Both need Docker, a DBeaver CE Linux tarball (`DBEAVER_TGZ`), a Linux JDK 21 (`QA_LINUX_JDK`) and an image with Xvfb, openbox, xdotool, scrot and Python (`QA_IMAGE`). The defaults point at the maintainer's local copies; set the variables for yours.

```bash
tools/package.sh && tools/it/package-it.sh && tools/it/run.sh main
```

The integration run starts a real DBeaver and a PostgreSQL that logs every statement, on a Docker network without Internet access. Never run it against your own DBeaver or data.

## Rules for changes

- A bug fix comes with a test that failed before it.
- Local scopes must never send SQL, fetch rows or load large objects.
- Nothing expensive runs without an explicit user action.
- Never truncate or approximate without saying so in the UI.
- Statistics are checked against independently computed values, not against the code under test.
