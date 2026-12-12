#!/usr/bin/env bash
# Checks a pull request's branch names against CONTRIBUTING.md:
#   working / feature branch:   <type>/<github-id>/<description>             e.g. feat/jdoe/offlineReleaseCode
#   sub-branch of a feature:    <type>/<github-id>/<description>-<subName>   e.g. feat/jdoe/offlineReleaseCode-plan
#   frozen release branches:    release/<X.Y.Z>, hotfix/<X.Y.Z>              e.g. release/1.11.6, hotfix/1.11.7
# <description> and <subName> are camelCase (first letter lowercase).
# With a base branch it also checks where the pull request goes:
#   - a sub-branch goes into its feature branch
#   - a release / hotfix branch goes into main
#   - a release / hotfix branch is frozen: it only takes fix, docs or chore branches
# Usage: check-branch-name.sh <branch> [<pr-author-login>] [<pr-base-branch>]
set -euo pipefail

branch="${1:?branch name required}"
author="${2:-}"
base="${3:-}"

types='feat|fix|docs|refactor|chore'
frozen_types='fix|docs|chore'
# GitHub usernames: letters, digits and single hyphens, not starting or ending with a hyphen.
github_id='[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?'
camel='[a-z][a-zA-Z0-9]*'
frozen='^(release|hotfix)/[0-9]+\.[0-9]+\.[0-9]+$'

# Release / hotfix branch: published from, then merged back into main.
if [[ "$branch" =~ $frozen ]]; then
  if [[ -n "$base" && "$base" != "main" ]]; then
    echo "::error::'$branch' is a release branch, so its pull request goes into 'main', not '$base'."
    exit 1
  fi
  echo "Branch name OK: release branch $branch"
  exit 0
fi

if [[ ! "$branch" =~ ^($types)/($github_id)/($camel)(-($camel))?$ ]]; then
  echo "::error::Branch '$branch' does not follow the branch naming rules in CONTRIBUTING.md."
  echo "  <type>/<github-id>/<description>             e.g. feat/${author:-your-github-id}/offlineReleaseCode"
  echo "  <type>/<github-id>/<description>-<subName>   e.g. feat/${author:-your-github-id}/offlineReleaseCode-plan  (sub-branch of a feature)"
  echo "  release/<X.Y.Z> / hotfix/<X.Y.Z>             e.g. release/1.11.6"
  echo "  type is one of ${types//|/, }; description and subName are camelCase with a lowercase first letter."
  echo "Rename the branch (git branch -m <new-name>), push it, and open the pull request again."
  exit 1
fi

type="${BASH_REMATCH[1]}"
id="${BASH_REMATCH[2]}"
sub="${BASH_REMATCH[6]}"

if [[ -n "$base" && "$base" =~ $frozen && ! "$type" =~ ^($frozen_types)$ ]]; then
  echo "::error::'$base' is frozen for release: it only takes ${frozen_types//|/, } branches, not '$type'."
  echo "New features go into main and ship in the next release."
  exit 1
fi

if [[ -n "$sub" ]]; then
  # Description and subName contain no hyphens, so the last hyphen separates them.
  parent="${branch%-*}"
  if [[ -n "$base" && "$base" != "$parent" ]]; then
    echo "::error::'$branch' is a sub-branch of '$parent', so its pull request must go into '$parent', not '$base'."
    echo "Change the pull request's base branch to '$parent'."
    exit 1
  fi
  echo "Branch name OK: sub-branch '$sub' of feature branch '$parent'"
  exit 0
fi

# GitHub usernames are case-insensitive.
if [[ -n "$author" && "${id,,}" != "${author,,}" ]]; then
  echo "::warning::Branch '$branch' names '$id', but the pull request was opened by '$author'."
fi
echo "Branch name OK: $branch"
