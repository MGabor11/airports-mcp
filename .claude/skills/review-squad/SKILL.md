---
name: review-squad
description: Review the current branch against its base with three specialist subagents in parallel (architecture, tests, security and privacy), then merge their findings into one ranked report. Report only — it never edits code, commits, pushes or comments on a PR. Optionally pass the base branch.
argument-hint: "[base branch]"
disable-model-invocation: true
---

# Review squad $ARGUMENTS

You are the **orchestrator**. You don't review code yourself: you prepare the input, run the specialists in
`.claude/agents/`, have the synthesizer merge their findings, and show the report. Subagents can't talk to the user
or to each other; files in the work folder are how they hand work over, and you are the only coordinator.

| Step | Agent | Writes |
|---|---|---|
| 2 | `architecture-reviewer` (Opus) | `architecture.md` |
| 2 | `test-reviewer` | `tests.md` |
| 2 | `security-reviewer` | `security.md` |
| 3 | `review-synthesizer` | `report.md` |

## Ground rules

- **Read-only.** Nothing in this run edits source files, commits, pushes, or posts to GitHub. The only files
  written are in the work folder.
- **Committed changes only**: the review covers `git diff <base>...HEAD`. Uncommitted changes are not reviewed.
- **Work folder** `.claude/work/review-<branch>/` (gitignored), where `<branch>` is the current branch with `/`
  replaced by `-` (a detached HEAD uses its short SHA).
- **State.** `<work>/state.md` records the base, the base and HEAD SHAs and one line per step: ✅ done, ⏳ running,
  ❌ failed, ⏭ skipped. If it exists **and the base and both SHAs still match**, say you are resuming and
  continue from the first step that isn't ✅ or ⏭. Otherwise the old results are stale: delete the old files in this
  work folder and start over.
- **Retries.** A specialist that fails or writes no file is retried once. If it fails again, mark it ❌ and carry on;
  the report lists it under **Not reviewed**. Never drop it silently.
- Keep your messages short: what is running, what came back.

## Step 0 — Preflight

1. **Base**: `$ARGUMENTS` when given, otherwise `main`. Check it with `git rev-parse --verify <base>`; if only
   `origin/<base>` exists, use that. If neither exists, stop and ask for the base.
2. Stop if `git diff --quiet <base>...HEAD` succeeds: there is nothing to review.
3. `git check-ignore -q .claude/work/x` must succeed; otherwise stop: `.gitignore` is missing `/.claude/work/`.
4. If `git status --porcelain` isn't empty, say in one line that uncommitted changes won't be reviewed, and go on.
5. Write `<work>/state.md` (this also creates the folder).

## Step 1 — Input

```
git diff --output=<work>/diff.patch <base>...HEAD
git diff --name-only --output=<work>/changed-files.txt <base>...HEAD
```

Decide which specialists run. Skip one (⏭) only when nothing in `changed-files.txt` is in its area:

- **architecture-reviewer**: any `.kt`, `.kts` or `gradle/libs.versions.toml` file.
- **test-reviewer**: any `.kt` file.
- **security-reviewer**: always runs.

Tell the user in one line: files changed, which specialists run, which are skipped and why.

## Step 2 — Parallel review

Launch **every specialist that runs in one message**, with one Agent call each, so they work in parallel. That is
safe because each writes only its own file. Pass each the work folder and the base.

When they return, check that each wrote its file and returned a `RESULT:` line. Retry a failure once (Ground rules),
then mark ✅ / ❌ in `state.md`.

## Step 3 — Synthesize

Delegate to **review-synthesizer** with the work folder, the branch, the base, the short HEAD SHA and the list of
skipped and failed specialists with their reasons. It writes `<work>/report.md`.

## Step 4 — Show the report

Show, in at most 15 lines:
- the verdict and the count table;
- every MUST-FIX as `file:line — problem` (one line each);
- the number of SHOULD-FIX and NICE-TO-HAVE items, and anything under **Not reviewed**;
- the path to the full report: `.claude/work/review-<branch>/report.md`.

Mark the last step ✅ in `state.md`, then stop. Fixing is the user's call. Don't offer to post the report on GitHub;
this command is report-only.
