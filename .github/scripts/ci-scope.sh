#!/usr/bin/env bash
# Prints which part of the repository a pull request changes, from the paths of its files, one on
# a line: "scope=website" when it changes the website alone, "scope=backend" when it changes the
# backend alone, and "scope=everything" otherwise, also when it changes no file. CI leaves out
# the jobs and the tasks that only the other part needs (ci.yml).
#
#   git diff --name-only HEAD^1 HEAD | .github/scripts/ci-scope.sh
#
# A file that the tests of another part read belongs to both, and changes everything: the
# README.md of the website, which the backend checks with the other guides, and its package.json,
# which the backend looks for. So does every file outside apps/www and backend: the guides, the
# brand, the design and the files of the workspace are read by more than one part.
# CiScopeTests holds this to what the tests read.
set -euo pipefail

website=true
backend=true
files=0

# The last line counts also without a line break after it.
while IFS= read -r file || [ -n "$file" ]; do
  [ -n "$file" ] || continue
  files=$((files + 1))
  case "$file" in
    apps/www/README.md | apps/www/package.json)
      website=false
      backend=false
      ;;
    apps/www/*) backend=false ;;
    backend/*) website=false ;;
    *)
      website=false
      backend=false
      ;;
  esac
done

if [ "$files" -gt 0 ] && [ "$website" = true ]; then
  echo "scope=website"
elif [ "$files" -gt 0 ] && [ "$backend" = true ]; then
  echo "scope=backend"
else
  echo "scope=everything"
fi
