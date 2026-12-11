#!/usr/bin/env bash
# Build the installable p2 update site (and a ZIP of it). The p2 publisher runs in a disposable Linux container with
# the DBeaver CE tarball mounted read-only (never the host's DBeaver), or natively from DBEAVER_DIR (CI).
#   DBEAVER_TGZ, QA_LINUX_JDK, QA_IMAGE override the inputs; QUALIFIER makes the build reproducible.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@21} PATH="${JAVA_HOME}/bin:$PATH"
QA=${QA_TOOLS:-$HOME/Projects/dbeaver-sql-autocomplete/build}
TGZ=${DBEAVER_TGZ:-$QA/qa-tools/dbeaver-ce-26.2.4-linux-aarch64.tar.gz}
JDK=${QA_LINUX_JDK:-$QA/qa-linux-jdk21}
IMAGE=${QA_IMAGE:-sqlghost-isolated:1}
Q=${QUALIFIER:-$(date -u +%Y%m%d%H%M)}
VER=$(sed -n 's/^Bundle-Version: \(.*\)\.qualifier/\1/p' plugin/META-INF/MANIFEST.MF)
./build.sh compile
rm -rf build/p2src build/bundle build/p2 build/feat; mkdir -p build/p2src/plugins build/p2src/features build/bundle build/p2 build/feat
cp -R build/classes/. build/bundle/
cp -R plugin/icons plugin/plugin.xml build/bundle/
cp LICENSE build/bundle/LICENSE.txt
sed "s/\.qualifier/.$Q/" plugin/META-INF/MANIFEST.MF > build/manifest.mf
jar --create --file "build/p2src/plugins/dev.dataprofiler.dbeaver_$VER.$Q.jar" --manifest build/manifest.mf -C build/bundle .
sed "s/\.qualifier/.$Q/" feature/feature.xml > build/feat/feature.xml
jar --create --file "build/p2src/features/dev.dataprofiler.feature_$VER.$Q.jar" -C build/feat feature.xml
cat > build/category.xml <<XML
<?xml version="1.0" encoding="UTF-8"?>
<site>
  <feature id="dev.dataprofiler.feature" version="$VER.$Q"><category name="dataprofiler"/></feature>
  <category-def name="dataprofiler" label="Data Profiler for DBeaver"/>
</site>
XML
if [[ -n ${DBEAVER_DIR:-} ]]; then
  # CI: run the publisher from the pinned DBeaver unpacked on the runner (.github/actions/dbeaver-runtime).
  L=$(ls "$DBEAVER_DIR"/plugins/org.eclipse.equinox.launcher_*.jar | head -1)
  pub() { java -jar "$L" -nosplash -consoleLog -data "$PWD/build/publisher-ws" "$@" -vmargs -Declipse.p2.mirrors=false; }
  { pub -application org.eclipse.equinox.p2.publisher.FeaturesAndBundlesPublisher -metadataRepository "file:$PWD/build/p2" \
      -artifactRepository "file:$PWD/build/p2" -source "$PWD/build/p2src" -compress -publishArtifacts
    pub -application org.eclipse.equinox.p2.publisher.CategoryPublisher -metadataRepository "file:$PWD/build/p2" \
      -categoryDefinition "file:$PWD/build/category.xml" -categoryQualifier; } >build/publisher.log 2>&1
else
  docker run --rm --label dev.dataprofiler.test=1 -v "$TGZ:/in/dbeaver.tar.gz:ro" -v "$JDK:/jdk:ro" -v "$PWD/build:/work" "$IMAGE" bash -c '
    set -e; mkdir -p /tmp/app && tar xzf /in/dbeaver.tar.gz -C /tmp/app && A=/tmp/app/dbeaver
    export JAVA_HOME=/jdk PATH=/jdk/bin:$PATH
    pub() { $A/dbeaver -nosplash -consoleLog -data /tmp/ws "$@" -vmargs -Declipse.p2.mirrors=false; }
    pub -application org.eclipse.equinox.p2.publisher.FeaturesAndBundlesPublisher -metadataRepository file:/work/p2 -artifactRepository file:/work/p2 -source /work/p2src -compress -publishArtifacts
    pub -application org.eclipse.equinox.p2.publisher.CategoryPublisher -metadataRepository file:/work/p2 -categoryDefinition file:/work/category.xml -categoryQualifier' >build/publisher.log 2>&1
fi
ZIP="build/data-profiler-update-site-$VER.$Q.zip"
(cd build/p2 && zip -qr "../../$ZIP" .)
ls -la build/p2 "$ZIP"
