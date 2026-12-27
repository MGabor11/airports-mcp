#!/usr/bin/env bash
# PreToolUse guard for every Claude Code session in this repo.
# Blocks what must stay a human decision or would expose secrets. Exit 2 blocks the tool call, and the
# message on stderr goes back to Claude.
#
# Blocked: merging a PR, pushing to main/master, plain force pushes, deleting remote branches or tags, and
# reading, editing or printing secret files.
# Deliberately allowed: `git push --force-with-lease` on a ticket branch (after asking the user).
#
# This matches the text of a command, so it is a safety net against mistakes, not a security boundary: a
# script or an alias can still get around it. It also blocks a command that only mentions, say, a push to main.
#
# Runs on macOS's bash 3.2. Needs jq or python3.
set -uo pipefail

INPUT="$(cat)"

block() {
  echo "BLOCKED by .claude/hooks/guard.sh: $1" >&2
  exit 2
}

json_get() { # json_get <jq path>, e.g. .tool_input.command
  if command -v jq >/dev/null 2>&1; then
    jq -r "$1 // \"\"" <<<"$INPUT"
  else
    python3 -c '
import json, sys
value = json.loads(sys.argv[2])
for key in sys.argv[1].strip(".").split("."):
    value = value.get(key) if isinstance(value, dict) else None
print("" if value is None else value)' "$1" "$INPUT"
  fi
}

TOOL="$(json_get .tool_name)" || block "could not read the hook input (is jq or python3 installed?)."

# Whole file names treated as secrets, never matched as substrings.
SECRET_NAMES='(\.env([.][[:alnum:]_-]+)?|local\.properties|[^[:space:]/]+\.(jks|keystore|p12|pem))'

WORK_DIR="$(json_get .cwd)"
[[ -d "$WORK_DIR" ]] || WORK_DIR="${CLAUDE_PROJECT_DIR:-.}"

is_protected() { [[ "$1" == "main" || "$1" == "master" ]]; }

branch_of() { git -C "$1" symbolic-ref --quiet --short HEAD 2>/dev/null || true; }

# The branch a push would come from. Updated when the same command switches branch first.
CURRENT="$(branch_of "$WORK_DIR")"

# Follows `git switch X` / `git checkout X`, so `git switch main && git push` is caught.
track_switch() { # track_switch <subcommand> <args...>
  local sub="$1" create=false arg
  shift
  for arg in "$@"; do
    case "$arg" in
      --) return ;;
      -b | -B | -c | -C | --create | --force-create) create=true ;;
      -*) ;;
      *)
        if $create || is_protected "$arg" \
           || git -C "$WORK_DIR" show-ref --verify --quiet "refs/heads/$arg"; then
          CURRENT="$arg"
        fi
        return
        ;;
    esac
  done
}

check_push() { # check_push <current branch> <args after "push"...>
  local current="$1" arg dst skip_next=false positionals=0
  shift
  for arg in "$@"; do
    if $skip_next; then skip_next=false; continue; fi
    case "$arg" in
      \#*) break ;;                                   # a comment
      *\> | *\<) skip_next=true; continue ;;          # a redirect, its target is the next word
      *\>* | *\<*) continue ;;
      -o | --push-option | --repo | --receive-pack | --exec) skip_next=true; continue ;;
      --force)
        block "plain force push is not allowed. Use --force-with-lease, and only after asking the user." ;;
      --delete | --prune)
        block "deleting remote branches or tags is not allowed." ;;
      --all | --branches | --mirror)
        block "$arg would also push main. Push only the ticket branch." ;;
      --*) continue ;;
      -*f*)
        block "plain force push is not allowed. Use --force-with-lease, and only after asking the user." ;;
      -*d*)
        block "deleting remote branches or tags is not allowed." ;;
      -*) continue ;;
    esac

    positionals=$((positionals + 1))
    (( positionals == 1 )) && continue                # the remote

    case "$arg" in
      +*) block "a + refspec is a plain force push. Use --force-with-lease, and only after asking the user." ;;
      :) block "this would push every matching branch, main included. Push only the ticket branch." ;;
      :*) block "deleting remote branches or tags is not allowed." ;;
    esac
    dst="${arg##*:}"
    dst="${dst#refs/}"
    dst="${dst#heads/}"
    # HEAD, @ and anything the shell still has to expand may well be the current branch.
    case "$dst" in
      HEAD | @ | \$*) dst="$current" ;;
      \*) block "this would push every branch, main included. Push only the ticket branch." ;;
    esac
    is_protected "$dst" && block "pushing to $dst is not allowed. Push the ticket branch and open a PR."
  done

  # `git push` and `git push origin` push the current branch.
  if (( positionals < 2 )) && is_protected "$current"; then
    block "you are on $current; pushing it is not allowed. Create a ticket branch and open a PR."
  fi
}

check_git() { # check_git <args after "git"...>
  local dir="" current
  while (( $# > 0 )); do
    case "$1" in
      -C) dir="${2:-}"; shift; (( $# > 0 )) && shift ;;
      -c | --git-dir | --work-tree | --namespace) shift; (( $# > 0 )) && shift ;;
      -*) shift ;;
      *) break ;;
    esac
  done
  (( $# == 0 )) && return

  case "$1" in
    switch | checkout) [[ -z "$dir" ]] && track_switch "$@" ;;
    push)
      shift
      current="$CURRENT"
      if [[ -n "$dir" ]]; then
        [[ "$dir" == /* ]] || dir="$WORK_DIR/$dir"
        current="$(branch_of "$dir")"
      fi
      check_push "$current" ${1+"$@"}
      ;;
  esac
}

check_segment() { # check_segment <one simple command>
  local segment="$1" words i
  local repo_flag='([[:space:]]+(-R|--repo)([[:space:]]+|=)[^[:space:]]+)*'

  # Merging a PR is always the user's call.
  if grep -Eq "(^|[[:space:]/])gh${repo_flag}[[:space:]]+pr${repo_flag}[[:space:]]+merge([[:space:]]|\$)" <<<"$segment" \
     || grep -Eq '(^|[[:space:]/])gh[[:space:]]+api[[:space:]].*(pulls/[^[:space:]]+/merge|/merges)([[:space:]?]|$)' <<<"$segment"; then
    block "merging a PR is a manual step. Tell the user the PR is ready to merge."
  fi

  # Dumping or sending a secrets file.
  if grep -Eq "(^|[[:space:]/=:@<])${SECRET_NAMES}([[:space:]]|\$)" <<<"$segment" \
     && grep -Eq '(^|[[:space:]/])(cat|bat|less|more|head|tail|sed|awk|base64|xxd|od|strings|scp|curl|open)([[:space:]]|$)' <<<"$segment"; then
    block "this command would print or send a secrets file (.env, local.properties, key or keystore)."
  fi

  read -ra words <<<"$segment"
  for (( i = 0; i < ${#words[@]}; i++ )); do
    if [[ "${words[i]}" == "git" || "${words[i]}" == */git ]] && (( i + 1 < ${#words[@]} )); then
      check_git "${words[@]:i+1}"
    fi
  done
}

case "$TOOL" in
  Bash)
    CMD="$(json_get .tool_input.command)"

    if grep -Eq '(mergePullRequest|enablePullRequestAutoMerge)' <<<"$CMD" && grep -Eq 'gh[[:space:]]+api' <<<"$CMD"; then
      block "merging a PR is a manual step. Tell the user the PR is ready to merge."
    fi

    # Join continued lines, split into simple commands, then drop quotes and parentheses. Every push in a
    # chain is checked, not just one of them.
    CMD="${CMD//\\$'\n'/ }"
    SEGMENTS="$(printf '%s\n' "$CMD" | tr ';&|' '\n\n\n' | tr -d "\"'\\\\" | tr '()' '  ' | sed 's/`/ $ /g')"
    while IFS= read -r SEGMENT; do
      [[ "$SEGMENT" =~ [^[:space:]] ]] && check_segment "$SEGMENT"
    done <<<"$SEGMENTS"
    ;;

  Read | Edit | Write | MultiEdit | NotebookEdit)
    FILE="$(json_get .tool_input.file_path)"
    [[ -z "$FILE" ]] && FILE="$(json_get .tool_input.notebook_path)"
    if [[ -n "$FILE" ]] && grep -Eq "^${SECRET_NAMES}\$" <<<"${FILE##*/}"; then
      block "$FILE may hold secrets. Ask the user if it really needs to be read or changed."
    fi
    ;;
esac

exit 0
