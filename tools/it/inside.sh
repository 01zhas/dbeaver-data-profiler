#!/usr/bin/env bash
# Runs INSIDE the disposable container (never on a host).
set -euo pipefail
APP=/home/qa/dbeaver DATA=/home/qa/.local/share/DBeaverData WS=$DATA/workspace6 OUT=/out
log() { printf '==> %s\n' "$*" | tee -a "$OUT/inside.log"; }
director() { "$APP/dbeaver" -nosplash -consoleLog -application org.eclipse.equinox.p2.director "$@" -data /tmp/director-ws -vmargs -Declipse.p2.mirrors=false >>"$OUT/director.log" 2>&1; }
tar xzf /in/dbeaver.tar.gz -C /home/qa
log "DBeaver: $(ls $APP/plugins | grep -m1 '^org.jkiss.dbeaver.core_')"
director -repository "jar:file:/in/product.zip!/,file:/in/p2it" -installIU dev.dataprofiler.feature.feature.group,dev.dataprofiler.it.feature.feature.group
[[ -f /in/ghost.zip ]] && director -repository "jar:file:/in/ghost.zip!/" -installIU dev.sqlghost.dbeaver.feature.feature.group
[[ -f /in/tabs.zip ]] && director -repository "jar:file:/in/tabs.zip!/" -installIU com.abapblog.verticaltabs.feature.feature.group
grep -hE '^(dev.sqlghost|com.abapblog)' "$APP/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info" | cut -d, -f1,2 | tee -a "$OUT/inside.log" || true
grep -h '^dev.dataprofiler' "$APP/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info" | cut -d, -f1,2 | tee -a "$OUT/inside.log"
sed -i '1i -vm\n/jdk/bin/java' "$APP/dbeaver.ini"
printf '%s\n' -Duser.language=en -Duser.country=US -Dosgi.nl=en_US -Dproduct.config.disable=true >>"$APP/dbeaver.ini"
sed -i "s/^-Xmx.*/-Xmx${DBEAVER_XMX:-2g}/" "$APP/dbeaver.ini"
settings=$WS/.metadata/.plugins/org.eclipse.core.runtime/.settings
mkdir -p "$DATA/drivers/maven" "$WS/General/.dbeaver" "$WS/General/Scripts" "$WS/.metadata/.config" "$settings"
cp -R /in/maven/. "$DATA/drivers/maven/"
printf '%s\n' eclipse.preferences.version=1 sample.database.canceled=true ui.show.tip.of.the.day.on.startup=false \
  tipOfTheDayInitializer.notFirstRun=true ui.auto.update.check=false >"$settings/org.jkiss.dbeaver.core.prefs"
cp "$settings/org.jkiss.dbeaver.core.prefs" "$settings/org.jkiss.dbeaver.ui.app.standalone.prefs"
python3 -I - "$WS/General" <<'PY'
import json, sys
p = sys.argv[1]
conn = {"dp-it": {"provider": "postgresql", "driver": "postgres-jdbc", "name": "Isolated PostgreSQL", "save-password": True,
        "configuration": {"host": "dpdb", "port": "5432", "database": "dp", "url": "jdbc:postgresql://dpdb:5432/dp",
                          "configurationType": "MANUAL", "type": "dev", "auth-model": "native", "user": "dp"}}}
json.dump({"folders": {}, "connections": conn}, open(f"{p}/.dbeaver/data-sources.json", "w"), indent=1)
scripts = {"sales.sql": "select id, city, amount, day_ from dp_sales order by id",
           "slow.sql": "select * from dp_slow",
           "duplicates.sql": "select 1 as a, g as a from generate_series(1, 3) g",
           "big.sql": "select i as id, i % 1000 as k, md5(i::text) as s from generate_series(1, 100000) i",
           "second.sql": "select city, count(*) as n from dp_sales group by city order by city"}
for n, sql in scripts.items():
    open(f"{p}/Scripts/{n}", "w").write(sql)
json.dump({"resources": {f"Scripts/{n}": {"default-datasource": "dp-it"} for n in scripts}},
          open(f"{p}/.dbeaver/project-metadata.json", "w"), indent=1)
PY
export DISPLAY=:99 NO_AT_BRIDGE=1 DATAPROFILER_ITEST=1 DATAPROFILER_OUT=$OUT
Xvfb :99 -screen 0 1600x1000x24 -nolisten tcp >"$OUT/xvfb.log" 2>&1 &
for _ in $(seq 50); do xdpyinfo >/dev/null 2>&1 && break; sleep 0.2; done 2>/dev/null || sleep 2
openbox >"$OUT/openbox.log" 2>&1 &
for phase in $PHASES; do
  log "phase $phase"
  echo "$phase" >"$OUT/phase"
  setsid "$APP/dbeaver" -nosplash >>"$OUT/dbeaver.log" 2>&1 &
  for _ in $(seq 420); do [[ -f "$OUT/it-$phase.done" ]] && break; sleep 1; done
  [[ -f "$OUT/it-$phase.done" ]] || log "phase $phase TIMED OUT"
  scrot -o "$OUT/shot-$phase-end.png" 2>/dev/null || true
  pkill -f -- "-Dosgi.requiredJavaVersion" || true
  for _ in $(seq 30); do pgrep -f -- "-Dosgi.requiredJavaVersion" >/dev/null || break; sleep 1; done
  cp "$WS/.metadata/.log" "$OUT/eclipse-$phase.log" 2>/dev/null || true
done
cp /dblog/pg.log "$OUT/pg.log" 2>/dev/null || true
log "all phases finished"
