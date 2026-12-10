# Installation

Requires DBeaver CE 26.2 (verified: 26.2.4, Linux aarch64).

## From a ZIP

Download from the GitHub release and check it against `SHA256SUMS.txt`.

- `data-profiler-<version>.zip`: also registers the online update site, so **Help → Check for Updates** can find newer versions.
- `data-profiler-<version>-portable.zip`: no remote references; for offline machines.

**Help → Install New Software → Add… → Archive…**, select the ZIP, tick *Data Profiler for DBeaver*, accept the license, confirm the unsigned-content warning, restart.

## From the update site

**Help → Install New Software → Add…**, location `https://01zhas.github.io/dbeaver-data-profiler/update/`.

The bundle is not code-signed, so DBeaver asks you to trust unsigned content.

## Uninstall

**Help → About → Installation Details**, select *Data Profiler for DBeaver*, **Uninstall**, restart.
