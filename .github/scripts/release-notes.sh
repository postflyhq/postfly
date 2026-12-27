#!/usr/bin/env bash
# Prints the notes of a release: the section of CHANGELOG.md whose heading starts with the
# version in brackets, "## [0.1.0] - 2026-12-23", up to the next heading of that level. Fails
# when the section is missing or has no text, so that no release is published without notes.
#
# GitHub draws every line break in the notes of a release as a break, and CHANGELOG.md wraps its
# lines at 100 characters. So the lines of a paragraph or a list item are joined into one, and
# code blocks, headings, tables and hard breaks (a line that ends in a backslash or two spaces)
# stay as they are.
#
#   .github/scripts/release-notes.sh 0.1.0 [CHANGELOG.md]
set -euo pipefail

version=$1
changelog=${2:-CHANGELOG.md}

# The lines of the section, without the empty lines at its start and at its end.
notes=$(awk -v heading="## [$version]" '
  index($0, heading) == 1 { found = 1; next }
  found && /^## / { exit }
  found && (n > 0 || NF > 0) { lines[++n] = $0 }
  END {
    while (n > 0 && lines[n] ~ /^[[:space:]]*$/) n--
    for (i = 1; i <= n; i++) print lines[i]
  }
' "$changelog" | awk '
  function flush() { if (held != "") { print held; held = "" } }
  /^[ \t]*(```|~~~)/ { flush(); fenced = !fenced; print; next }
  fenced { print; next }
  /^[ \t]*$/ { flush(); print; next }
  /^[ \t]*(#+[ \t]|\||>)/ { flush(); print; next }
  /^[ \t]*([-*+]|[0-9]+[.)])[ \t]/ { flush(); held = $0; next }
  held != "" && held !~ /(  |\\)$/ { sub(/^[ \t]+/, ""); held = held " " $0; next }
  { flush(); held = $0 }
  END { flush() }
')

if [ -z "$notes" ]; then
  echo "$changelog has no notes for $version: a section that starts with ## [$version]." >&2
  exit 1
fi
printf '%s\n' "$notes"
