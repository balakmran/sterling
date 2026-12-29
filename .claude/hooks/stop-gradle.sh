#!/usr/bin/env bash
# SessionEnd hook: stops every Gradle daemon of the wrapper's version, TestKit's included.
# Daemons of other versions, such as TestKit's 9.0.0, are left to time out.
# Detached, because Claude Code doesn't wait long for a hook as it exits.
set -uo pipefail

# /clear ends a session too, but work goes on in the same window.
if [[ "$(jq -r '.reason // empty')" == "clear" ]] || ! pgrep -f GradleDaemon >/dev/null; then
  exit 0
fi
cd "${CLAUDE_PROJECT_DIR:-.}" || exit 0

testkit="${GRADLE_USER_HOME:-$HOME/.gradle}/testkit/test-kit-daemon"
nohup sh -c './gradlew --stop; ./gradlew -Dorg.gradle.daemon.registry.base="$1" --stop' \
  sh "$testkit" >/dev/null 2>&1 </dev/null &
exit 0
