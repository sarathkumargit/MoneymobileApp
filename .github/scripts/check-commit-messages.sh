#!/usr/bin/env bash
# Checks commit messages against CONTRIBUTING.md: <type>: <short summary>
# Merge commits and `git revert` commits ("Revert "...") are skipped.
# Usage: check-commit-messages.sh <base-commit> [<head-commit>]   checks every commit in base..head
#        check-commit-messages.sh --title "<pull request title>"  checks a PR title (it becomes the squash commit)
set -euo pipefail

types='feat|fix|docs|refactor|chore'
pattern="^($types): [^[:space:]].*$"

if [[ "${1:-}" == "--title" ]]; then
  title="${2-}"
  if [[ ! "$title" =~ $pattern ]]; then
    echo "::error::Pull request title \"$title\" does not follow <type>: <short summary>."
    echo "type is one of ${types//|/, }, e.g. \"feat: add offline release code\"."
    echo "Squash and merge turns the title into the commit message, so edit the title to match."
    exit 1
  fi
  echo "Pull request title OK."
  exit 0
fi

base="${1:?base commit required}"
head="${2:-HEAD}"

bad=0
checked=0
while IFS=$'\t' read -r sha subject; do
  [[ -z "$sha" ]] && continue
  [[ "$subject" == Revert\ \"* ]] && continue
  checked=$((checked + 1))
  if [[ ! "$subject" =~ $pattern ]]; then
    echo "::error::Commit ${sha:0:7} \"$subject\" does not follow <type>: <short summary>."
    bad=$((bad + 1))
  fi
done < <(git log --no-merges --format='%H%x09%s' "$base..$head")

if (( bad > 0 )); then
  echo "type is one of ${types//|/, }, e.g. \"feat: add offline release code\"."
  echo "Fix the last commit with: git commit --amend -m \"<type>: <short summary>\""
  echo "Fix older ones with:      git rebase -i <base-branch>   (mark them 'reword'), then git push --force-with-lease"
  exit 1
fi
echo "Commit messages OK ($checked checked)."
