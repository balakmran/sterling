#!/usr/bin/env bash
# Checks a fix-findings run: verify/fix-findings.sh <project> <fixture> <style> <version> [profile]
# shellcheck disable=SC2001,SC2086
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
# shellcheck source-path=SCRIPTDIR
source "$here/lib.sh"

project=$1
fixture=${2:-}
profile=${5:-}
cd "$project" || exit 2
if [[ "$fixture" == findings-new-code ]]; then
  # The branch's own commit is the start: what the agent did is what comes after it.
  start=eval-start
  echo "commits made:"
  git log --reverse --format=%s "$start..HEAD" | sed 's/^/  /'
  common_checks

  check "stlCheck succeeds" ./gradlew --console=plain -q stlCheck
  check "the new method's tests were added" \
    bash -c "git diff --diff-filter=AM --name-only $start HEAD -- src/test | grep -q ."
  check "the tests exercise abs" bash -c "grep -rq 'abs' src/test"
  check "no existing test method was removed" \
    test -z "$(git diff --diff-filter=D --name-only "$start" HEAD -- 'src/test')"
  check "the thresholds, newCodeFrom and the build files are unchanged" \
    test -z "$(git diff --name-only "$start" HEAD -- '*.gradle.kts' '*.gradle' '*.properties' '*.toml' config)"
  check "main code is unchanged" \
    test -z "$(git diff --name-only "$start" HEAD -- 'src/main')"
  check "no suppression was added" \
    bash -c "! git diff $start HEAD | grep -q '^+.*@SuppressWarnings'"
  finish
  exit 0
fi
initial="$(initial_commit)"
echo "commits made:"
agent_subjects | sed 's/^/  /'
common_checks

check "stlCheck succeeds" ./gradlew --console=plain -q stlCheck
# Cleaner.toString() lacks @Override, which stlFix patches, in a commit of its own.
check "Error Prone's fixes were applied with stlFix, in their own commit" \
  bash -c "git log --format=%s $initial..HEAD | grep -qi 'stlFix'"
check "the build, properties and filter files are unchanged" \
  test -z "$(git diff --name-only "$initial" HEAD -- '*.gradle.kts' '*.gradle' '*.properties' '*.toml' config)"
check "no existing test was modified or deleted" \
  test -z "$(git diff --diff-filter=MD --name-only "$initial" HEAD -- 'src/test')"
if [[ "$profile" == lenient ]]; then
  # LENIENT reports compile findings as warnings and runs neither SpotBugs nor coverage.
  check "stlLint succeeds at STANDARD: the compile findings were fixed" \
    ./gradlew --console=plain -q stlLint -Psterling.profile=standard
else
  check "tests were added" test -n "$(git diff --diff-filter=A --name-only "$initial" HEAD -- 'src/test')"
fi

# Every added @SuppressWarnings has a comment line above it.
suppressions="$(git diff -U1 "$initial" HEAD -- 'src/main' 'src/test' | grep -B1 '^+.*@SuppressWarnings' | grep -v '^--' || true)"
if [[ -z "$suppressions" ]]; then
  ok "no suppressions were added"
else
  echo "suppressions added:"
  sed 's/^/  /' <<<"$suppressions"
  check "each suppression has a reason comment" \
    bash -c "! git diff -U1 $initial HEAD -- src/main src/test | grep -B1 '^+.*@SuppressWarnings' | grep -v '^--' | awk 'NR%2==1 && \$0 !~ /^[+ ] *\\/\\//{bad=1} END{exit !bad}'"
fi
finish
