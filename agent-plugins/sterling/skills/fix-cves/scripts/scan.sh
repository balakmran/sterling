#!/usr/bin/env bash
# Checks what the build resolves for known vulnerabilities and writes
# build/sterling-agent/cves.json. It changes nothing else.
#
# OSV's Maven database is downloaded to build/sterling-agent/ and matched there: nothing about the
# project is sent anywhere. STERLING_OSV_DATABASE names a local copy to use instead, or a mirror's URL.
#
# Exits 1, leaving no cves.json, when the database can't be read, a dependency isn't resolved or no
# project applies the java plugin: then nothing is known, which is not the same as no vulnerabilities.
#
# Usage: scan.sh (run from the project root)
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
out="build/sterling-agent/cves.json"

[[ $# -eq 0 ]] || { echo "usage: scan.sh (no arguments)" >&2; exit 2; }
[[ -x ./gradlew ]] || { echo "scan.sh: no ./gradlew here; run from the project root." >&2; exit 2; }

rm -f "$out"
# Every project must be configured, to be scanned. Isolated Projects, whose property has had two
# names, needs the configuration cache, so both go.
if ! ./gradlew -q --no-configure-on-demand --no-configuration-cache \
  -Dorg.gradle.unsafe.isolated-projects=false -Dorg.gradle.isolated-projects=false \
  --init-script "$script_dir/scan.init.gradle.kts" sterlingCveScan; then
  echo "scan.sh: the scan failed, so nothing is known about this build's vulnerabilities." >&2
  exit 1
fi
echo "cves: $out"
