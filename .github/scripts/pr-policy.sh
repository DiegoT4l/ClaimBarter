#!/usr/bin/env bash
set -euo pipefail

if [[ "$#" -ne 4 ]]; then
    echo "Usage: $0 <base-ref> <head-ref> <base-sha> <head-repo-is-base-repo:true|false>" >&2
    exit 2
fi

base_ref=$1
head_ref=$2
base_sha=$3
# Branch names are chosen by whoever opens the PR, so a fork can call its
# branch "main" or "release-please--x". Only branches in this repository
# earn the exemptions below.
same_repo=$4
release_please=false
if [[ "$same_repo" == true && "$head_ref" == release-please--* ]]; then
    release_please=true
fi

# A main -> dev sync brings release-please's version, CHANGELOG and manifest
# commits back to dev. Without it dev keeps the old SNAPSHOT version, staging
# builds mislabelled release candidates, and staging -> main stops being a
# fast-forward.
release_sync=false
if [[ "$same_repo" == true && "$head_ref" == main && "$base_ref" == dev ]]; then
    release_sync=true
fi

status=0
promotion=false
if [[ "$same_repo" == true ]] && { [[ "$head_ref" == dev && "$base_ref" == staging ]] || [[ "$head_ref" == staging && "$base_ref" == main ]]; }; then
    promotion=true
fi
if [[ "$base_ref" != dev && "$promotion" != true && "$release_please" != true ]]; then
    echo "::error::Pull requests must target dev, except dev -> staging and staging -> main promotions." >&2
    status=1
fi

if [[ "$release_please" != true && "$release_sync" != true ]]; then
    changed_protected_files=$(git diff --name-only "$base_sha"...HEAD -- CHANGELOG.md .release-please-manifest.json)
    if [[ -n "$changed_protected_files" ]]; then
        echo "::error::Only release-please PRs may change CHANGELOG.md or .release-please-manifest.json." >&2
        status=1
    fi

    project_version() {
        git show "$1:pom.xml" | python3 -c '
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.stdin).getroot()
for child in root:
    if child.tag.rsplit("}", 1)[-1] == "version":
        print(child.text or "")
        break
else:
    raise SystemExit("pom.xml has no direct project version")
'
    }

    base_version=$(project_version "$base_sha")
    head_version=$(project_version HEAD)
    if [[ "$base_version" != "$head_version" ]]; then
        echo "::error::Only release-please PRs may change the project version in pom.xml." >&2
        status=1
    fi
fi

exit "$status"
