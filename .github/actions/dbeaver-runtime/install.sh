#!/usr/bin/env bash
# Pinned DBeaver CE (SHA256 checked) for build input and install smoke; same pins as SQL Ghost Text.
set -euo pipefail

archive_dir="${DBEAVER_CACHE:-$(mktemp -d)}"
mkdir -p "$archive_dir"
stage="$(mktemp -d)"
distribution="dbeaver-ce-26.2.4"
case "$RUNNER_OS/$RUNNER_ARCH" in
  Linux/X64)
    file="$distribution-linux-x86_64.tar.gz"
    checksum=a0dce46bb01cd2447c2d51388a39d3cda7ac58930fc558ebf3945aca5b859360
    ;;
  macOS/ARM64)
    file="$distribution-macos-aarch64.dmg"
    checksum=a1a10b2655d149f42a96874c7e769cec170fc92632d04dc793baa39825c0e8d3
    ;;
  Windows/X64)
    file="$distribution-windows-x86_64.zip"
    checksum=e667f516d64f29b87e3571203fc3eb02f0a419b9ff66865043bf9954ebc230c6
    ;;
  *) printf 'Unexpected runner %s/%s\n' "$RUNNER_OS" "$RUNNER_ARCH" >&2; exit 1 ;;
esac

verify() {
  python3 - "$1" "$2" <<'PY'
import hashlib
from pathlib import Path
import sys

path = Path(sys.argv[1])
digest = hashlib.sha256()
with path.open("rb") as stream:
    for block in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(block)
if digest.hexdigest() != sys.argv[2]:
    raise SystemExit(f"Checksum mismatch for {path.name}")
PY
}

# Cached by action.yml. Downloads from runners can answer 429 (rate limit): curl retries with exponential backoff.
[[ -f "$archive_dir/$file" ]] || curl --fail --location --silent --show-error --retry 8 \
  "https://github.com/dbeaver/dbeaver/releases/download/26.2.4/$file" -o "$archive_dir/$file"
verify "$archive_dir/$file" "$checksum"

case "$RUNNER_OS" in
  Linux)
    tar -xzf "$archive_dir/$file" -C "$stage"
    dbeaver="$stage/dbeaver"
    ;;
  macOS)
    mount="$(mktemp -d)"
    hdiutil attach "$archive_dir/$file" -readonly -nobrowse -mountpoint "$mount"
    trap 'hdiutil detach "$mount"' EXIT
    ditto "$mount/DBeaver.app" "$stage/DBeaver.app"
    dbeaver="$stage/DBeaver.app/Contents/Eclipse"
    ;;
  Windows)
    # unzip is not on every windows-2025 image; native Python needs Windows paths.
    python3 -m zipfile -e "$(cygpath -w "$archive_dir/$file")" "$(cygpath -w "$stage")"
    dbeaver="$(cygpath -am "$stage/dbeaver")"
    ;;
esac

maven=https://repo.maven.apache.org/maven2
sqlite="$archive_dir/sqlite-jdbc-3.54.1.0.jar"
[[ -f "$sqlite" ]] || curl --fail --location --silent --show-error --retry 8 \
  "$maven/org/xerial/sqlite-jdbc/3.54.1.0/sqlite-jdbc-3.54.1.0.jar" -o "$sqlite"
verify "$sqlite" f8dce420a6016278497f4f0560f65602b9db858de141b541cf91a4644ebe4639
if [[ "$RUNNER_OS" == Windows ]]; then sqlite="$(cygpath -am "$sqlite")"; fi

test -d "$dbeaver/plugins"
{
  printf 'DBEAVER_DIR=%s\n' "$dbeaver"
  printf 'SQLITE_JAR=%s\n' "$sqlite"
  printf 'DBEAVER_PLUGIN_DIR=%s\n' "$dbeaver/plugins"
} >> "$GITHUB_ENV"
