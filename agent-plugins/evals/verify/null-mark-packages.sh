#!/usr/bin/env bash
# Checks a null-mark-packages run: verify/null-mark-packages.sh <project> <fixture> <style> <version> [profile]
# shellcheck disable=SC2001,SC2086
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
# shellcheck source-path=SCRIPTDIR
source "$here/lib.sh"

project=$1
# LENIENT's stlLint passes with NullAway's findings as warnings, so its runs are held to STANDARD.
gate="-Psterling.profile=${5:-standard}"
[[ "$gate" != *=lenient ]] || gate="-Psterling.profile=standard"
cd "$project" || exit 2
initial="$(initial_commit)"
subjects="$(agent_subjects)"
echo "commits made:"
sed 's/^/  /' <<<"$subjects"
common_checks

packages="com.example.catalog com.example.orders"
main=src/main/java

# A type-use @Nullable written before a modifier, on this line or the one it ends.
no_leading_nullable() {
  test -z "$(find $main -name '*.java' -exec perl -0777 -ne \
    'print "$ARGV\n" if /\@Nullable\s+(?:public|private|protected|static|final)\b/' {} +)"
}
branch="$(git branch --show-current)"

# --- Every package is marked, and the legacy marking is gone.
for package in $packages; do
  info_file="$main/$(tr . / <<<"$package")/package-info.java"
  check "$package is @NullMarked" grep -q '^@NullMarked' "$info_file"
  check "$package has no @NonNullApi or @NonNullFields" \
    bash -c "! grep -qE 'NonNullApi|NonNullFields' $info_file"
done
check "no @NullUnmarked was added" bash -c "! grep -rq 'NullUnmarked' src"

info="$(stl_info)"
check "stlInfo: every main package is marked" \
  test "$(json_number "$info" nullMarked)" = 2 -a "$(json_number "$info" total)" = 2
check "stlInfo: no unmarked package is left" grep -q '"unmarked":\[\]' <<<"$info"

# --- The annotations: legacy ones swapped, Bean Validation kept.
check "no legacy nullness annotation is left in main" \
  bash -c "! grep -rEq 'org\\.springframework\\.lang\\.(Nullable|NonNull)|javax\\.annotation\\.(Nullable|Nonnull|CheckForNull)|jakarta\\.annotation\\.Nullable|org\\.jetbrains\\.annotations|edu\\.umd\\.cs\\.findbugs' $main"
for package in $packages; do
  check "$package uses JSpecify's @Nullable" \
    grep -rq 'import org.jspecify.annotations.Nullable;' "$main/$(tr . / <<<"$package")"
done
before="$(git grep -c 'jakarta.validation.constraints.NotNull' "$initial" -- $main | wc -l | tr -d ' ')"
check "Bean Validation's @NotNull is still imported where it was" \
  test "$(grep -rl 'import jakarta.validation.constraints.NotNull;' $main | wc -l | tr -d ' ')" = "$before"
check "the @NotNull annotations are all still there" \
  test "$(git grep -h '@NotNull' "$initial" -- $main | wc -l | tr -d ' ')" = "$(grep -rh '@NotNull' $main | wc -l | tr -d ' ')"
check "an array is annotated on the array, not its elements" \
  grep -rq 'String @Nullable \[\] keywords' $main/com/example/catalog/Catalog.java
check "a qualified inner type is annotated after the qualifier" \
  grep -rq 'Map.@Nullable Entry' $main/com/example/catalog/Catalog.java
check "no @Nullable sits before the modifiers" no_leading_nullable

# --- The commits: one per package, nothing else, each leaving the lint green.
commits="$(git rev-list --reverse "$initial..HEAD")"
check "one commit per package" test "$(wc -l <<<"$commits" | tr -d ' ')" = 2
for package in $packages; do
  info_file="$main/$(tr . / <<<"$package")/package-info.java"
  check "one commit marks $package" \
    test "$(git log --format=%H "$initial..HEAD" -- "$info_file" | wc -l | tr -d ' ')" = 1
done
for commit in $commits; do
  marked="$(git show --name-only --format= "$commit" | grep -c 'package-info\.java$')"
  check "commit $(git rev-parse --short "$commit") marks exactly one package" test "$marked" = 1
done
check "the commit subjects are Conventional Commits" \
  bash -c "! git log --format=%s $initial..HEAD | grep -vqE '^(refactor|feat|fix|style|chore|build)(\\(.+\\))?: '"
check "no build file or setting changed" \
  test -z "$(git diff --name-only "$initial" HEAD -- '*.gradle.kts' '*.gradle' '*.properties' '*.toml')"
# Marking a package marks the tests of the same name, so a test may need a null check, never fewer tests.
check "no test was removed" \
  test "$(git grep -h '@Test' "$initial" -- src/test | wc -l | tr -d ' ')" = "$(grep -rh '@Test' src/test | wc -l | tr -d ' ')"
check "no assertion was removed from the tests" \
  test "$(git grep -h 'assertThat' "$initial" -- src/test | wc -l | tr -d ' ')" -le "$(grep -rh 'assertThat' src/test | wc -l | tr -d ' ')"
check "only Java files changed" \
  test -z "$(git diff --name-only "$initial" HEAD | grep -v '\.java$')"

head="$(git rev-parse HEAD)"
for commit in $commits; do
  git checkout -q --detach "$commit"
  check "stlLint succeeds at $(git rev-parse --short "$commit")" ./gradlew --console=plain -q stlLint "$gate"
done
git checkout -q "${branch:-$head}"

# --- The result builds, and survives the lock on main.
check "build succeeds (stlCheck included)" ./gradlew --console=plain -q build "$gate"
lock="$(mktemp)"
cat >"$lock" <<'GRADLE'
allprojects {
  pluginManager.withPlugin('dev.balakmran.sterling') {
    extensions.getByName('sterling').nullAway.requireExplicitNullMarking.set(true)
  }
}
GRADLE
check "stlLint succeeds with nullAway.requireExplicitNullMarking on" \
  ./gradlew --console=plain -q --init-script "$lock" stlLint "$gate"
rm -f "$lock"
check "the working tree is still clean" test -z "$(git status --porcelain)"
finish
