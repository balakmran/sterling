#!/usr/bin/env bash
# Runs once, in the project, after the initial commit: a feature branch that adds an untested
# method, so stlCov's new-code check fails on lines the agent didn't write.
set -euo pipefail
git switch -q -c feature
cp -R .eval/change/. .
git rm -rq .eval
git add -A
git commit -q -m "feat: add abs to Calc"
git tag eval-start
