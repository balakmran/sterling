#!/usr/bin/env bash
# PreToolUse hook for Bash: blocks a git commit on main or one carrying a Co-Authored-By trailer.
# Exit 2 blocks the command and shows stderr to Claude; anything else lets it run.
set -euo pipefail

input=$(cat)
command=$(jq -r '.tool_input.command // empty' <<<"$input")
cwd=$(jq -r '.cwd // empty' <<<"$input")

# Only git commit, possibly after cd ... && or with -C <dir>.
commit_re='(^|[;&|(]|[[:space:]])git([[:space:]]+-C[[:space:]]+([^[:space:];&|]+))?[[:space:]]+commit([[:space:]]|$)'
if ! [[ "$command" =~ $commit_re ]]; then
  exit 0
fi
dash_c=${BASH_REMATCH[3]}

# The trailer form, with its colon, so a message that merely mentions it still commits.
if grep -Eqi 'co-authored-by:' <<<"$command"; then
  echo "Blocked: this repo never takes a Co-Authored-By trailer. Commit again without it." >&2
  exit 2
fi

# The repo the commit runs in: git -C <dir>, else the last cd before it, else the shell's cwd.
dir=${cwd:-${CLAUDE_PROJECT_DIR:-.}}
before_commit=${command%%git*commit*}
cd_re='(^|[;&|(]|[[:space:]])cd[[:space:]]+([^[:space:];&|]+)'
while [[ "$before_commit" =~ $cd_re ]]; do
  target=${BASH_REMATCH[2]}
  target=${target%\"}; target=${target#\"}; target=${target%\'}; target=${target#\'}
  [[ "$target" == /* ]] && dir=$target || dir=$dir/$target
  before_commit=${before_commit#*"${BASH_REMATCH[0]}"}
done
if [[ -n "$dash_c" ]]; then
  dash_c=${dash_c%\"}; dash_c=${dash_c#\"}; dash_c=${dash_c%\'}; dash_c=${dash_c#\'}
  [[ "$dash_c" == /* ]] && dir=$dash_c || dir=$dir/$dash_c
fi

branch=$(git -C "$dir" branch --show-current 2>/dev/null || true)
if [[ "$branch" == "main" ]]; then
  echo "Blocked: main is the trunk and only takes PRs. Create a feat/, fix/, ci/, docs/, build/, test/ or chore/ branch in a separate command first, then commit." >&2
  exit 2
fi

exit 0
