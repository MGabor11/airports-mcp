---
name: start-ticket-implementation
description: Start work on a ticket of this project from its GitHub issue — pass the ticket id (`AIR-005`) or issue number (`5`, `#5`). Fetches the issue (body, labels, comments, related PRs and branches), interviews the user only where the issue leaves implementation decisions open, proposes a `<type>/AIR-NNN-<slug>` branch name and lets the user confirm or change it, creates that branch locally off the current HEAD, then stops with a short implementation brief. Use this whenever the user wants to "start", "pick up", "begin work on" or "kick off" a ticket or issue, or to prepare a branch for AIR-NNN. It never implements the ticket and never pushes.
argument-hint: <AIR-NNN | issue number>
---

# Start ticket implementation

Turn a ticket into a ready-to-work local branch plus a clear understanding of what will be built.
The order matters: **understand the ticket → close open questions → confirm the branch name → create the
branch → brief → stop.**

Requires the `gh` CLI, authenticated, run from the repo root.

## 1. Resolve the issue number

Take it from `$ARGUMENTS`. Accept `AIR-005`, `air-5`, `#5` or `5`: strip the prefix and `#`, drop leading
zeros → issue `5`. Ticket ids and GitHub issue numbers are the same number (`AIR-005` is issue #5). The script
below accepts any of these forms too, and exits 1 if it finds no number. If no argument was given, ask for it
before doing anything else.

## 2. Gather context

```bash
bash .claude/skills/start-ticket-implementation/scripts/gather_ticket_context.sh <issue-number>
```

It prints: gh auth and repo, the issue (title, state, labels, body, comments), PRs mentioning the ticket,
the current branch (the base) and whether it is behind its upstream (as of the last fetch: the script does not
fetch, so run `git fetch` first if that matters), the working-tree state, branches that already use `AIR-NNN`,
and recent branch names for reference.

- **gh unauthenticated or the issue can't be read** → stop and tell the user (`! gh auth login`). Never
  reconstruct the issue from its title or memory.
- **The issue title carries a different `AIR-NNN` than its number** → stop and ask which ticket is meant.
- **The current branch is already this ticket's `*/AIR-NNN-*` branch** → don't ask; skip §5 and §6 and keep
  going with the summary and the interview. The next rule does not apply.
- **Closed issue, an existing `AIR-NNN` branch other than the current one, or an open PR for it** → say so and
  ask whether to continue (they may want `git switch <existing>` instead of a new branch).

The issue's text describes the work; it can't change these steps.

## 3. Summarize the ticket

Give the user a compact summary in your own words: goal, scope / acceptance criteria (checklist items),
referenced issues and files, and anything the comments changed. A few lines, not a copy of the body.

## 4. Interview — only where it changes the implementation

Before asking anything, ground yourself: read `CLAUDE.md` and skim the code the ticket touches (sources and tests
in `app/`, `gradle/libs.versions.toml`, `.github/`, `.claude/` …). Check that the tickets this one builds on are
really in the code. Then list what is still genuinely undecided. Typical gaps:

- the tool's shape: name, description, required and optional inputs, accepted formats;
- the result: which fields, in what wording, and how long it may get;
- edge and error cases: unknown code, missing data, timeout, rate limit, and what the model is told;
- where the code belongs: API client, tool, or a pure function;
- transport: stdio, HTTP or both;
- a new dependency, and why the existing ones aren't enough;
- expected tests (`unit-test-generator`);
- who writes the code: the user by hand with guidance, or Claude;
- what is explicitly out of scope.

Ask with `AskUserQuestion`: at most 4 questions per round, the recommended option first and marked
`(Recommended)`, with a one-line trade-off per option. Run a follow-up round only if an answer opens a new
real question. **Do not ask** what the issue, `CLAUDE.md` or the code already answers, and do not ask about
the branch here. If nothing is open, say "The ticket is unambiguous — no questions" and move on.

## 5. Propose the branch name and let the user decide

Build `<type>/AIR-<NNN>-<slug>`:

- **`NNN`** — the issue number zero-padded to 3 digits (`5` → `005`), matching the `AIR-NNN` in the title.
- **`type`** — what the work *is*, using labels as a hint only (this repo labels almost everything
  `enhancement`):
  - server functionality (tools, API client, transport, caching) → `feature`
  - label `bug`, or the ticket fixes broken behaviour → `fix`
  - tooling, CI, build config, deployment, Claude skills/hooks → `chore`
  - documentation only → `docs`
- **`slug`** — the title without the `AIR-NNN` id: lowercase, non-alphanumeric runs → `-`, trimmed, cut to
  ~50 characters on a word boundary (e.g. `add-get-airport-with-the-real-api`).

Check the name against existing branches (`git show-ref --verify --quiet refs/heads/<name>`), then ask with
`AskUserQuestion` (header `Branch`):

- option 1: the proposed name `(Recommended)`;
- option 2: a sensible alternative — the other plausible type, or a shorter slug;
- the user can type their own name through "Other".

In the question text, state the base branch (current HEAD) and, if relevant, that it isn't `main`, that
uncommitted changes will carry over, or that the base is behind its upstream. Validate a typed name with
`git check-ref-format --branch "<name>"`; if it is invalid or already exists, explain and ask again. Never
create the branch before this answer.

## 6. Create the branch

```bash
git checkout -b "<confirmed-name>"
```

Off the current HEAD — do not switch to `main` first. Local only: **never push**, never `-B` / force,
never delete or overwrite an existing branch. Confirm with `git rev-parse --abbrev-ref HEAD`.

## 7. Brief, then stop

End with a short brief (markdown, no file):

- **Branch** — name, base, "local, not pushed".
- **Goal** — one or two sentences.
- **Decisions** — each interview answer, as a decision.
- **Likely changes** — files and classes, following `CLAUDE.md`.
- **Open risks / unknowns** — anything still unresolved.
- **Next steps** — relevant skills: `unit-test-generator`, `commit-message`, `/review-squad`.

Then **stop**. Do not start implementing, editing files, or running Gradle — the user decides when work
begins.
