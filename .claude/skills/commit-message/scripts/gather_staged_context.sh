#!/usr/bin/env bash
# gather_staged_context.sh — collect everything needed to draft a commit message
# from the CURRENTLY STAGED changes, grounded in real facts (the staged diff and
# the project's own commit conventions) instead of boilerplate.
#
# Usage: bash gather_staged_context.sh [N_COMMITS] [DIFF_BYTE_CAP]
#   N_COMMITS       how many recent commits to show for style   (default 15)
#   DIFF_BYTE_CAP   max bytes of staged diff to print           (default 20000)
#
# All sections are best-effort: a failure in one section prints a warning and the
# script continues, so you still get whatever context is available.

set -uo pipefail

N_COMMITS="${1:-15}"
DIFF_BYTE_CAP="${2:-20000}"

section() { printf '\n===== %s =====\n' "$1"; }

section "GIT REPO CHECK"
if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "(not a git repository — cannot create a commit here)"
  exit 0
fi
echo "OK — inside a git work tree"

section "CURRENT BRANCH"
# Branch name often carries a ticket ID (e.g. feature/AIR-005-add-get-airport).
git rev-parse --abbrev-ref HEAD 2>/dev/null || echo "(detached HEAD or unknown)"

section "STAGED FILES (status + name)"
STAGED="$(git diff --cached --name-status 2>/dev/null)"
if [ -z "$STAGED" ]; then
  echo "(nothing staged)"
else
  echo "$STAGED"
fi

section "STAGED TREE"
# Id of exactly what is staged. Compare it before committing: a different id means the staged content changed.
git write-tree 2>/dev/null || echo "(could not compute the staged tree)"

section "STAGED STAT"
git diff --cached --stat 2>/dev/null || echo "(could not compute staged stat)"

section "STAGED DIFF (capped at ${DIFF_BYTE_CAP} bytes)"
if [ -z "$STAGED" ]; then
  echo "(nothing staged — no diff to show)"
else
  DIFF="$(git diff --cached 2>/dev/null)"
  printf '%s' "$DIFF" | head -c "$DIFF_BYTE_CAP"
  if [ "$(printf '%s' "$DIFF" | wc -c)" -gt "$DIFF_BYTE_CAP" ]; then
    printf '\n... [diff truncated at %s bytes — read specific files if more detail is needed]\n' "$DIFF_BYTE_CAP"
  fi
fi

section "UNSTAGED / UNTRACKED (context only — do NOT commit these)"
git status --short 2>/dev/null || echo "(could not read working tree status)"

section "RECENT COMMIT STYLE"
git log --oneline -n "$N_COMMITS" 2>/dev/null || echo "(no git history yet)"

section "CONVENTION FILES PRESENT"
found_any=false
for f in .claude/rules/git-commit.md CLAUDE.md CONTRIBUTING.md .gitmessage \
         commitlint.config.js commitlint.config.cjs commitlint.config.mjs commitlint.config.ts; do
  if [ -e "$f" ]; then
    echo "Found: $f"
    found_any=true
  fi
done
if [ "$found_any" = false ]; then
  echo "(no convention files found — fall back to Conventional Commits + recent log style)"
fi

exit 0
