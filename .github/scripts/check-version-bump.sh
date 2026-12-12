#!/usr/bin/env bash
# Version rules from CONTRIBUTING.md. Phones in the field only install a build with a HIGHER versionCode, and the
# website rejects an upload that is not newer.
#   Pull request: versionCode never goes down; a changed versionName needs a higher versionCode; and a pull
#                 request into release/X.Y.Z or hotfix/X.Y.Z keeps versionName X.Y.Z (the branch is frozen).
#   Release tag:  vX.Y.Z must be on a commit whose versionName is X.Y.Z.
# Usage: check-version-bump.sh <base-commit> [<base-branch>]
#        check-version-bump.sh --tag <tag>
set -euo pipefail

file="app/build.gradle.kts"
version_code() { grep -E '^\s*versionCode\s*=' | head -1 | sed -E 's/[^0-9]//g'; }
version_name() { grep -E '^\s*versionName\s*=' | head -1 | sed -E 's/.*"(.*)".*/\1/'; }

head_code=$(version_code < "$file")
head_name=$(version_name < "$file")

if [[ "${1:-}" == "--tag" ]]; then
  tag="${2:?tag required}"
  if [[ ! "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "::error::Release tags are v<X.Y.Z> (e.g. v1.11.6), not '$tag'."
    exit 1
  fi
  if [[ "$tag" != "v$head_name" ]]; then
    echo "::error file=$file::Tag $tag is on a commit whose versionName is $head_name. Tag the commit that was published."
    exit 1
  fi
  echo "Tag OK: $tag (versionCode $head_code)"
  exit 0
fi

base="${1:?base commit required}"
base_branch="${2:-}"

base_code=$(git show "$base:$file" | version_code)
base_name=$(git show "$base:$file" | version_name)

if [[ -z "$base_code" || -z "$head_code" || -z "$base_name" || -z "$head_name" ]]; then
  echo "::error file=$file::Could not read versionCode / versionName (base: '$base_code' '$base_name', this change: '$head_code' '$head_name')."
  exit 1
fi

echo "Base:        versionCode $base_code, versionName $base_name"
echo "This change: versionCode $head_code, versionName $head_name"

if (( head_code < base_code )); then
  echo "::error file=$file::versionCode went down ($base_code -> $head_code). Android never installs an older build."
  exit 1
fi
if [[ "$head_name" != "$base_name" ]] && (( head_code == base_code )); then
  echo "::error file=$file::versionName changed ($base_name -> $head_name) but versionCode is still $base_code. Raise versionCode for every release."
  exit 1
fi
if [[ "$base_branch" =~ ^(release|hotfix)/([0-9]+\.[0-9]+\.[0-9]+)$ ]]; then
  want="${BASH_REMATCH[2]}"
  if [[ "$head_name" != "$want" ]]; then
    echo "::error file=$file::$base_branch is frozen at version $want, but this change makes versionName $head_name. Set versionName to $want."
    exit 1
  fi
fi
echo "Version OK"
