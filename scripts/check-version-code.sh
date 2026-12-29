#!/bin/sh
# Fails when antresolVersionCode is not above the version code of every GitHub release: the apps would not offer the new one.
# CI runs it for a tag. RELEASE_TEXTS replaces the releases' texts (to try it without GitHub).
set -eu
cd "$(dirname "$0")/.."
code=$(sed -n 's/^antresolVersionCode=\([0-9][0-9]*\)$/\1/p' gradle.properties)
[ -n "$code" ] || { echo "gradle.properties: no antresolVersionCode" >&2; exit 1; }
if [ -z "${RELEASE_TEXTS+set}" ]; then
  RELEASE_TEXTS=$(gh api "repos/$GITHUB_REPOSITORY/releases?per_page=30" --jq '.[].body // ""')
fi
last=$(printf '%s\n' "$RELEASE_TEXTS" | tr -d '\r' | sed -n 's/^[[:space:]]*[Vv]ersion[Cc]ode:[[:space:]]*\([0-9][0-9]*\).*/\1/p' | sort -n | tail -n 1)
if [ -n "$last" ] && [ "$code" -le "$last" ]; then
  echo "antresolVersionCode is $code, a release already has $last: raise it in gradle.properties and tag that commit" >&2
  exit 1
fi
echo "version code $code, the highest of the releases: ${last:-none}"
