#!/usr/bin/env bash
# PreToolUse hook for Bash: blocks a real publishPlugins run. Releases are published by release.yml.
# Exit 2 blocks the command and shows stderr to Claude; anything else lets it run.
set -euo pipefail

command=$(jq -r '.tool_input.command // empty')
# Join continued lines, then check each command in a chain by itself.
command=${command//$'\\\n'/ }
gradle_re='^[[:space:](]*([A-Za-z_]+=[^[:space:]]*[[:space:]]+)*([^[:space:]]*/)?gradlew?[[:space:]]'

while IFS= read -r part; do
  if [[ "$part" =~ $gradle_re && "$part" == *publishPlugins* ]] &&
    ! [[ "$part" =~ [[:space:]](--validate-only|--dry-run|-m)([[:space:]]|\)|$) ]]; then
    echo "Blocked: this would publish to the Plugin Portal, which can't be undone. Add --validate-only for a dry run; release.yml does the real one." >&2
    exit 2
  fi
done < <(tr ';&|' '\n\n\n' <<<"$command")

exit 0
