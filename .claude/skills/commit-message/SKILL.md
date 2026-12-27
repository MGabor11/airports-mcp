---
name: commit-message
description: Propose a commit message for the currently staged changes of this repo, based on the real staged diff and the `AIR-NNN Imperative subject` convention, and commit only after the user approves it. Use this whenever the user wants to commit, asks for a commit message, or says "commit this" or "commit what I staged". It never stages files and never pushes.
---

# Commit message

**Read what is staged → propose a message → wait → commit exactly that.**

## 1. Gather

From the repo root:

```bash
bash .claude/skills/commit-message/scripts/gather_staged_context.sh
```

It prints the branch, the staged files and diff (capped at 20 kB), a **staged tree** id, unstaged files, and
recent commits. Remember the tree id for step 4. If the diff was cut, read the rest with
`git diff --cached -- <path>`: don't describe what you haven't seen.

- **Nothing staged** → stop. Show `git status --short` and let the user choose what to `git add`. Never stage
  for them.
- **On `main`** → say so and suggest a ticket branch first (`/start-ticket-implementation`).
- **A secret, personal data, a local path or a build output is staged** → stop and point to the file, without
  repeating the secret.

## 2. Draft

```
AIR-NNN Imperative subject

Optional body: what changed and why, wrapped at 72 columns.
```

- **`AIR-NNN`** comes from the branch name. If the branch has none, ask; never guess a ticket.
- **Subject**: imperative, capitalized, at most 72 characters including the id, no full stop. It says what the
  change does, not which files it touches.
- **Body**: only when the subject isn't enough. Give reasons only if the diff or this conversation shows them.
- If the staged changes are unrelated to each other, say so and suggest separate commits.
- Add an attribution trailer only if the session's instructions ask for one, and show it in the draft.

## 3. Propose and wait

Show the complete message in a code block, name the files it covers, and mention unstaged changes that will be
left out. Then ask for approval and **end your turn**.

Only a clear yes to this message counts. "Commit this" started the skill; it doesn't approve a message the user
hasn't seen. If they ask for a change, show the new version and wait again.

## 4. Commit

1. Run `git write-tree`. If the id differs from step 1, the staged content has changed: go back to step 1.
2. Write the approved message, unchanged, to `.claude/work/commit-message.txt` (gitignored) with the Write tool.
3. Commit and show the result:

```bash
git commit -F .claude/work/commit-message.txt
git log -1 --stat
```

No `-a`, no `--amend`, no `--no-verify`. If the commit fails, show the error and stop. Don't push.
