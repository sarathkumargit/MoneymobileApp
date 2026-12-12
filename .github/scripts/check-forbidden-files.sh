#!/usr/bin/env bash
# Fails if a secret, personal file or build output is tracked by git. .gitignore keeps these out of a normal
# `git add`, but not out of `git add -f` (scripts/config.txt, which holds the shop secret, was once committed).
set -euo pipefail

pattern='(^|/)google-services\.json$|^scripts/config\.txt$|(^|/)local\.properties$|(^|/)CLAUDE\.local\.md$|(^|/)\.claude/settings\.local\.json$|\.(jks|keystore|apk|aab)$'

found=$(git ls-files | grep -E "$pattern" || true)
if [[ -n "$found" ]]; then
  while IFS= read -r f; do
    echo "::error file=$f::$f must not be committed (secret or build output). Remove it with: git rm --cached \"$f\""
  done <<< "$found"
  exit 1
fi
echo "No secrets or build outputs are tracked."
