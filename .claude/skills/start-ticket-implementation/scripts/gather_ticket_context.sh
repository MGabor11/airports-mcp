#!/usr/bin/env bash
# gather_ticket_context.sh — collect everything needed to start work on an AIR ticket, grounded in
# real facts (the issue's title, body, labels and comments, the branch you'll branch off, branches and
# PRs already tied to the ticket) instead of guesses.
#
# Usage: bash gather_ticket_context.sh <TICKET>
#   TICKET   the ticket id or its GitHub issue number: AIR-023, air-23, #23 or 23
#
# All sections are best-effort: a failure in one section prints a warning and the script continues,
# so you still get whatever context is available. Real errors (no usable ticket, not a git repo)
# exit non-zero.

set -uo pipefail

# Keep the trailing digits, so AIR-023, air-23, #23 and 23 all become the issue number.
ISSUE="${1:-}"
ISSUE="${ISSUE##*[!0-9]}"

section() { printf '\n===== %s =====\n' "$1"; }

if ! [[ "$ISSUE" =~ ^[0-9]+$ ]]; then
  echo "ERROR: no ticket id or issue number in '${1:-}'. Usage: bash gather_ticket_context.sh <AIR-NNN | issue number>"
  exit 1
fi
ISSUE="$((10#$ISSUE))"

TICKET="$(printf 'AIR-%03d' "$ISSUE")"

section "TICKET"
echo "$TICKET (issue #$ISSUE)"

section "GH AUTH"
gh auth status 2>&1 || echo "WARNING: gh is not authenticated. Run 'gh auth login' first."

section "REPO"
gh repo view --json nameWithOwner,defaultBranchRef,url 2>/dev/null \
  || echo "WARNING: could not resolve the repo. Are you inside a git repo with a GitHub remote?"

section "ISSUE #$ISSUE"
gh issue view "$ISSUE" \
  --json number,title,body,labels,state,url,assignees,milestone,comments \
  --jq '{number, title, state, url,
         labels: [.labels[].name],
         assignees: [.assignees[].login],
         milestone: .milestone.title,
         body,
         comments: [.comments[] | {author: .author.login, createdAt, body}]}' 2>/dev/null \
  || echo "WARNING: could not read issue #$ISSUE (does it exist in this repo?)."

section "PULL REQUESTS MENTIONING $TICKET"
gh pr list --state all --search "$TICKET" --json number,title,state,headRefName,url \
  --jq '.[] | "#\(.number) [\(.state)] \(.title) (\(.headRefName)) \(.url)"' 2>/dev/null \
  || echo "(could not list pull requests)"

section "CURRENT BRANCH (base for the new branch)"
if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "ERROR: not inside a git repository."
  exit 1
fi
BRANCH="$(git rev-parse --abbrev-ref HEAD 2>/dev/null)"
if [ "$BRANCH" = "HEAD" ]; then
  echo "WARNING: detached HEAD — check out a branch first, or the new branch will start from a loose commit."
else
  echo "$BRANCH"
  UPSTREAM="$(git rev-parse --abbrev-ref --symbolic-full-name '@{u}' 2>/dev/null)"
  if [ -n "$UPSTREAM" ]; then
    # No fetch: it can hang offline or on a credential prompt, so this uses the refs from the last fetch.
    echo "upstream $UPSTREAM — ahead/behind (as of last fetch): $(git rev-list --left-right --count "HEAD...$UPSTREAM" 2>/dev/null | tr '\t' '/')"
  fi
fi

section "WORKING TREE STATE"
if [ -n "$(git status --porcelain 2>/dev/null)" ]; then
  echo "NOTE: working tree has uncommitted changes — they will carry over onto the new branch."
  git status --short 2>/dev/null | head -20
else
  echo "clean"
fi

section "BRANCHES ALREADY USING $TICKET"
MATCHES="$(git branch -a --format='%(refname:short)' 2>/dev/null | grep -iE -- "${TICKET}(-|$)" || true)"
if [ -n "$MATCHES" ]; then
  echo "$MATCHES"
else
  echo "(none)"
fi

section "RECENT BRANCH NAMES (naming reference)"
git branch --format='%(refname:short)' --sort=-committerdate 2>/dev/null | grep -E '^[a-z]+/AIR-' | head -10

exit 0
