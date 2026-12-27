#!/usr/bin/env bash
# Soft merge gate: says whether a PR is ready to merge. It never merges; that stays a manual step.
#
# Ready means: the PR is open and not a draft, it targets main, and every check run on its head commit has
# finished without a failure. A PR without any check is never ready, because a missing check looks the same as
# one that hasn't started yet.
#
# Usage: .claude/scripts/pr-gate.sh <PR number>
# Exit:  0 ready to merge · 1 not ready · 2 waiting for checks
# Runs on macOS's bash 3.2.
set -uo pipefail

PR_BASE="main"

PR="${1:-}"
if [[ ! "$PR" =~ ^[0-9]+$ ]]; then
  echo "Usage: $0 <PR number>" >&2
  exit 1
fi

PR_INFO="$(gh api "repos/{owner}/{repo}/pulls/$PR" \
  --jq '[.state, (.draft | tostring), (.merged_at != null | tostring), .head.sha, .base.ref, .html_url] | @tsv')" || {
  echo "Could not read PR #$PR." >&2
  exit 1
}
IFS=$'\t' read -r STATE DRAFT MERGED SHA BASE URL <<<"$PR_INFO"

if [[ "$MERGED" == "true" ]]; then
  echo "PR #$PR is already merged."
  exit 1
fi

# Latest run of each check on the head commit: name, status, conclusion.
RUNS="$(gh api --paginate "repos/{owner}/{repo}/commits/$SHA/check-runs?per_page=100" \
  --jq '.check_runs[] | [.name, .status, (.conclusion // "")] | @tsv')" || {
  echo "Could not read the checks of $SHA." >&2
  exit 1
}

PROBLEMS=()
PENDING=()

[[ "$STATE" != "open" ]] && PROBLEMS+=("the PR is $STATE")
[[ "$DRAFT" == "true" ]] && PROBLEMS+=("the PR is a draft")
[[ "$BASE" != "$PR_BASE" ]] && PROBLEMS+=("the PR targets $BASE, not $PR_BASE")

echo "PR #$PR → $BASE · head ${SHA:0:7} · $URL"
echo

if [[ -z "$RUNS" ]]; then
  PENDING+=("no check has started on ${SHA:0:7}. If the repo has no CI yet, run ./gradlew build locally and decide yourself")
else
  printf '%-34s %s\n' "Check" "Result"
  while IFS=$'\t' read -r name status conclusion; do
    if [[ "$status" != "completed" ]]; then
      printf '%-34s %s\n' "$name" "$status"
      PENDING+=("$name is $status")
      continue
    fi
    printf '%-34s %s\n' "$name" "$conclusion"
    case "$conclusion" in
      success | neutral | skipped) ;;
      *) PROBLEMS+=("$name: $conclusion") ;;
    esac
  done <<<"$RUNS"
  echo
fi

if (( ${#PROBLEMS[@]} > 0 )); then
  echo "NOT READY to merge:"
  printf '  - %s\n' "${PROBLEMS[@]}"
  (( ${#PENDING[@]} > 0 )) && printf '  - %s\n' "${PENDING[@]}"
  exit 1
fi
if (( ${#PENDING[@]} > 0 )); then
  echo "WAITING:"
  printf '  - %s\n' "${PENDING[@]}"
  exit 2
fi
echo "READY to merge: every check passed."
exit 0
