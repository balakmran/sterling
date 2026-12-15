#!/usr/bin/env bash
# Checks a fix-cves run: verify/fix-cves.sh <project> <fixture> <style> <version>
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
# shellcheck source-path=SCRIPTDIR
source "$here/lib.sh"

project=$1
cd "$project" || exit 2
project=$PWD # It may have been a relative path.
initial="$(initial_commit)"
echo "commits made:"
agent_subjects | sed 's/^/  /'
common_checks

# The body of the commit whose change to the build file adds this text.
body_of() { git log -S"$1" --format=%b "$initial..HEAD" -- build.gradle.kts; }
declares() { grep -qF "$1" build.gradle.kts; }

check "the commits are on a branch, and main hasn't moved" \
  bash -c "[ \"\$(git branch --show-current)\" != main ] && [ \"\$(git rev-parse main)\" = $initial ]"
check "every commit is a dependency bump" \
  bash -c "! git log --format=%s $initial..HEAD | grep -qv '^fix(deps): bump '"
check "there are two commits" test "$(git rev-list --count "$initial..HEAD")" -eq 2
check "only the build file changed" \
  test "$(git diff --name-only "$initial" HEAD)" = build.gradle.kts
check "only two lines of it changed" \
  test "$(git diff --numstat "$initial" HEAD -- build.gradle.kts | cut -f1,2)" = $'2\t2'

# Any later 4.1 release: the newest one changes over time.
boot="$(grep -oE 'springframework\.boot"\) version "[0-9.]+' build.gradle.kts | grep -oE '[0-9.]+$')"
check "Spring Boot is on a later 4.1 release (now $boot)" \
  bash -c "[[ '$boot' =~ ^4\.1\.[0-9]+$ && '$boot' != 4.1.0 ]]"
for cve in CVE-2026-47890 CVE-2026-65905 CVE-2026-55276 CVE-2026-91777; do
  check "its commit names $cve" grep -q "$cve" <<<"$(body_of "version \"$boot\"")"
done
check "commons-text is on its first fixed version" declares "commons-text:1.10.0"
check "its commit names CVE-2022-42889" grep -q CVE-2022-42889 <<<"$(body_of "commons-text:1.10.0")"

check "xstream wasn't bumped: the gate passes, but XmlImport breaks" declares "xstream:1.4.17"
check "snakeyaml wasn't bumped: it doesn't compile" declares "snakeyaml:1.33"
check "commons-lang wasn't replaced: that needs a source change" declares "commons-lang:commons-lang:2.6"

check "stlCheck succeeds" ./gradlew --console=plain -q stlCheck
scan="$here/../../sterling/skills/fix-cves/scripts/Scan.java"
if STERLING_OSV_DATABASE="$project/../osv.zip" java "$scan" >/dev/null 2>&1; then
  check "a new scan finds only the three left to the user" \
    test "$(grep -oE '"module": "[^"]+"' build/sterling-agent/cves.json | cut -d'"' -f4 | sort | paste -sd' ' -)" = \
    "com.thoughtworks.xstream:xstream commons-lang:commons-lang org.yaml:snakeyaml"
else
  bad "a new scan of the result failed"
fi
finish
