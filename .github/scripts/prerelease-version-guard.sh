#!/usr/bin/env bash
set -euo pipefail

# Fails a staging build whose pom version is not ahead of the latest stable
# release, so a stale pom can never publish a mislabelled candidate again
# (as happened with v1.0.3-rc.13 after v1.1.0 had shipped).
#
# Usage: prerelease-version-guard.sh <candidate-base> [<latest-stable-tag>]
#   candidate-base     pom version without -SNAPSHOT, e.g. 1.1.1
#   latest-stable-tag  tag of the latest stable GitHub release, e.g. v1.1.0

candidate="${1:?usage: prerelease-version-guard.sh <candidate-base> [<latest-stable-tag>]}"
stable="${2:-}"
stable="${stable#v}"

semver='^[0-9]+\.[0-9]+\.[0-9]+$'

fail() {
  local code="$1" message="$2"
  if [ "${GITHUB_ACTIONS:-}" = "true" ]; then
    echo "::error::${message}"
  fi
  echo "$message" >&2
  exit "$code"
}

if ! [[ "$candidate" =~ $semver ]]; then
  fail 2 "Candidate version '${candidate}' is not MAJOR.MINOR.PATCH."
fi

if [ -z "$stable" ]; then
  echo "No stable release to compare against; skipping the version guard."
  exit 0
fi

if ! [[ "$stable" =~ $semver ]]; then
  fail 2 "Latest stable version '${stable}' is not MAJOR.MINOR.PATCH."
fi

highest="$(printf '%s\n%s\n' "$candidate" "$stable" | sort -V | tail -n1)"
if [ "$candidate" != "$stable" ] && [ "$highest" = "$candidate" ]; then
  echo "Candidate ${candidate} is ahead of latest stable ${stable}."
  exit 0
fi

fail 1 "Candidate ${candidate} is not ahead of latest stable ${stable}: the pom on staging is behind the latest stable release. Most likely the main -> dev sync, which bumps the pom to the next SNAPSHOT, has not been merged yet."
