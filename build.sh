#!/usr/bin/env bash
# Build and test Data Profiler without Maven/Tycho.
#   ./build.sh compile          compile plug-in sources against an installed DBeaver
#   ./build.sh test [package]   headless JUnit tests (core and database planner)
# Environment: DBEAVER_PLUGIN_DIR (default: macOS app), JAVA_HOME (JDK 21), M2 (default ~/.m2/repository),
#              SQLITE_JAR (enables the SQLite pushdown tests), PG_JDBC/PG_URL, MYSQL_JDBC/MYSQL_URL (optional)
set -euo pipefail
cd "$(dirname "$0")"
PLUGINS=${DBEAVER_PLUGIN_DIR:-/Applications/DBeaver.app/Contents/Eclipse/plugins}
M2=${M2:-$HOME/.m2/repository}
mkdir -p build/classes build/test-classes
# DBeaver ships a few libraries as directory bundles; add their inner jars.
CP="$PLUGINS/*$(for j in "$PLUGINS"/org.jkiss.bundle.jfreechart_*/lib/*.jar; do printf ':%s' "$j"; done)"
compile() {
  rm -rf build/classes; mkdir -p build/classes
  javac --release 21 -nowarn -proc:none -cp "$CP" -d build/classes $(find plugin/src -name '*.java')
}
case "${1:-compile}" in
  compile) compile ;;
  test)
    compile
    JUNIT=$(ls $M2/org/junit/jupiter/junit-jupiter-api/5.11.4/*.jar $M2/org/junit/jupiter/junit-jupiter-engine/5.11.4/*.jar \
      $M2/org/junit/jupiter/junit-jupiter-params/5.11.4/*.jar $M2/org/junit/platform/junit-platform-{engine,commons,launcher}/1.11.4/*.jar \
      $M2/org/opentest4j/opentest4j/1.3.0/*.jar $M2/org/apiguardian/apiguardian-api/1.1.2/*.jar | grep -v sources | paste -sd: -)
    rm -rf build/test-classes; mkdir -p build/test-classes
    javac --release 21 -nowarn -proc:none -cp "build/classes:$JUNIT:$CP" -d build/test-classes \
      $(find plugin/test -name '*.java') tools/TestRunner.java
    java -cp "build/test-classes:build/classes:$JUNIT:$CP${SQLITE_JAR:+:$SQLITE_JAR}${PG_JDBC:+:$PG_JDBC}${MYSQL_JDBC:+:$MYSQL_JDBC}" \
      TestRunner "${2:-dev.dataprofiler}" ;;
  *) echo "unknown target"; exit 2 ;;
esac
