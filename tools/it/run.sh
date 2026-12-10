#!/usr/bin/env bash
# Real-DBeaver integration run: DBeaver on Xvfb in a disposable container plus a disposable PostgreSQL, both on a
# private Docker network without Internet access. Never touches the host's DBeaver.
#   tools/it/run.sh [phases...]        default: main
#   GHOST_ZIP=... TABS_ZIP=...         also install SQL Ghost Text / Workspace Tabs (coexistence run)
# Output: build/it-out/. Exit status 1 if any phase failed or timed out.
set -euo pipefail
cd "$(dirname "$0")/../.."
QA=${QA_TOOLS:-$HOME/Projects/dbeaver-sql-autocomplete/build}
TGZ=${DBEAVER_TGZ:-$QA/qa-tools/dbeaver-ce-26.2.4-linux-aarch64.tar.gz}
JDK=${QA_LINUX_JDK:-$QA/qa-linux-jdk21}
MAVEN=${DBEAVER_DRIVER_CACHE:-$QA/isolated-maven}
IMAGE=${QA_IMAGE:-sqlghost-isolated:1}
PHASES=${*:-main}
ZIP=${PLUGIN_ZIP:-$(ls -t build/data-profiler-update-site-*.zip | head -1)} # newest by time: names do not sort by age
case $ZIP in /*) ;; *) ZIP=$PWD/$ZIP ;; esac
OUT=$PWD/build/it-out; mkdir -p "$OUT"; find "$OUT" -type f -delete
ID=dataprofiler-it-$$
L=dev.dataprofiler.test=1
cleanup() { docker rm -f "$ID-db" "$ID" >/dev/null 2>&1 || true; docker volume rm "$ID-log" >/dev/null 2>&1 || true; docker network rm "$ID" >/dev/null 2>&1 || true; }
trap cleanup EXIT
docker network create --internal --label $L "$ID" >/dev/null
docker volume create --label $L "$ID-log" >/dev/null
docker run --rm --label $L -v "$ID-log:/dblog" postgres:16-alpine chown postgres /dblog
# Every statement is logged: the tests prove from the server side which queries were sent.
docker run -d --name "$ID-db" --label $L --network "$ID" --network-alias dpdb -e POSTGRES_USER=dp -e POSTGRES_DB=dp \
  -e POSTGRES_HOST_AUTH_METHOD=trust -v "$ID-log:/dblog" postgres:16-alpine -c logging_collector=on -c log_directory=/dblog \
  -c log_filename=pg.log -c log_statement=all -c log_file_mode=0644 >/dev/null
for _ in $(seq 60); do docker exec "$ID-db" psql -U dp -d dp -h 127.0.0.1 -c 'select 1' >/dev/null 2>&1 && break; sleep 1; done
docker exec -i "$ID-db" psql -q -v ON_ERROR_STOP=1 -U dp -d dp < tools/it/fixture.sql >/dev/null
status=0
EXTRA=()
if [[ -n ${GHOST_ZIP:-} ]]; then EXTRA+=(-v "$GHOST_ZIP:/in/ghost.zip:ro"); fi
if [[ -n ${TABS_ZIP:-} ]]; then EXTRA+=(-v "$TABS_ZIP:/in/tabs.zip:ro"); fi
docker run --name "$ID" --label $L --shm-size=1g --network "$ID" -e PHASES="$PHASES" -e DBEAVER_XMX ${EXTRA[@]+"${EXTRA[@]}"} \
  -v "$TGZ:/in/dbeaver.tar.gz:ro" -v "$JDK:/jdk:ro" -v "$MAVEN:/in/maven:ro" -v "$ZIP:/in/product.zip:ro" \
  -v "$PWD/build/p2it:/in/p2it:ro" -v "$PWD/tools/it:/it:ro" -v "$ID-log:/dblog:ro" -v "$OUT:/out" \
  "$IMAGE" bash /it/inside.sh || status=1
for f in "$OUT"/it-*.txt; do echo "---- $f"; cat "$f"; grep -q '^FAIL' "$f" && status=1; done
grep -q "TIMED OUT" "$OUT/inside.log" && status=1
exit $status
