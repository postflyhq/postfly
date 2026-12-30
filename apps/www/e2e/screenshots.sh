#!/usr/bin/env bash
# Holds the homepage to its approved pictures (e2e/screenshots.spec.ts), in the Docker image of
# the version of Playwright that the site has, for linux/amd64, as CI's runners are. Chromium
# draws text a little differently on every system and with every set of fonts, so the pictures
# are made and compared there alone. It needs Docker and the export (`pnpm --filter www build`).
#
#   e2e/screenshots.sh                      compares the page with the pictures
#   e2e/screenshots.sh --update-snapshots   draws them again, for the maintainer to approve
#
# The container has no network, and has the repository at /repo.
set -euo pipefail
www=$(cd "$(dirname "$0")/.." && pwd)
root=$(cd "$www/../.." && pwd)
version=$(node -p 'require(process.argv[1]).version' \
  "$www/node_modules/@playwright/test/package.json")
exec docker run --rm --init --network none --platform linux/amd64 \
  --env POSTFLY_SCREENSHOTS=1 --env CI \
  --volume "$root:/repo" --workdir /repo/apps/www \
  "mcr.microsoft.com/playwright:v$version-noble" \
  node node_modules/@playwright/test/cli.js test e2e/screenshots.spec.ts "$@"
