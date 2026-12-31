# CI relay pilot

Issue: [#154](https://github.com/starwolf0007/InkCurl/issues/154)

When Unit Tests finish on an opted-in pull-request head, this pilot posts **one** reviewer notice for that PR + head SHA and then checks whether the independent reviewer picked it up. Passes, failures, and missing checks all produce a notice. A missing check is **not** a pass. A failed or empty lookup is **UNKNOWN**, never passed.

## What runs

| Workflow | Trigger | Writes notices? |
| --- | --- | --- |
| [CI Relay](../.github/workflows/ci-relay.yml) | `Unit Tests` `workflow_run` completed | Yes, from the default branch |
| CI Relay | Hourly schedule (`17 * * * *`) | Yes, opted-in open PRs only |
| CI Relay | `issue_comment` created | Yes, only to verify `ack <short-sha>` |
| CI Relay | `workflow_dispatch` | Dry-run by default |
| [CI Relay Check](../.github/workflows/ci-relay-check.yml) | `pull_request` when relay files change | No. Read-only unit tests |

`workflow_run`, `schedule`, `issue_comment`, and `workflow_dispatch` always use the workflow file on the **default branch**. This repository's default branch is `personal-main`. Until this pilot is merged there, those triggers will not execute the trusted relay. The write workflow checks out `personal-main` and never runs pull-request-controlled code.

Unit Tests now run on `pull_request` for any head targeting `personal-main`, including `cursor/**`. The job checks out the PR head SHA and records `git rev-parse HEAD`. Feature-branch `push` filters were removed so an allowlisted head is not built twice; `personal-main` pushes and `workflow_dispatch` remain. The Gradle suite itself is unchanged. `release.yml` and `build-apk.yml` are unchanged.

## Pilot scope

The trusted relay only notifies PRs that:

1. Target `personal-main`
2. Carry the `ci-relay` label

Add that label to opt a PR into the pilot. Remove it, or disable the workflow, to stop notices for that PR.

## Reviewer and routing

One recipient per notice:

| Status | Route |
| --- | --- |
| `FAILED` | PR author / implementer |
| `MISSING` or `UNKNOWN` | Coordinator (`Remy` in the mapping file) |
| `PASSED` | Independent reviewer |

Independent reviewer selection:

1. First requested reviewer who is not the PR author
2. Else `independent_reviewer` in [`.github/ci-relay/reviewers.yml`](../.github/ci-relay/reviewers.yml) (`chatgpt-codex-connector[bot]`)
3. Else `fallback_reviewer`, if that login is not the author

Assignees are ignored. Email aliases are not used. `@codex` is a documented wake mention only. Pickup is verified only when the authenticated GitHub login comments `ack <sha>` after the notice. A mention is not proof that Codex woke or received the notice.

To change the mapping, edit `reviewers.yml` and open a PR. Keep reviewer values as GitHub logins, without `@`.

## Notice and dedup

The notice is a PR comment owned by `github-actions[bot]` with a hidden marker:

```text
<!-- ci-relay pr=152 sha=<40-char-sha> stage=ci reviewer=<login> -->
```

The same PR + head SHA + stage updates that comment instead of posting another. Comments from other users that copy the marker are ignored. Duplicate bot markers for the same key are reconciled to the oldest comment. All relay jobs share one concurrency group. The head SHA is re-fetched before publish.

The body includes the PR link, full head SHA, base SHA, Unit Tests run URL(s) with each run's `head_sha` and event, status (`PASSED` / `FAILED` / `MISSING` / `UNKNOWN`), next gate, and the routed recipient.

## Missing checks

The relay looks up Unit Tests runs for the **exact** head SHA.

- Lookup HTTP/parse failure, or a payload without `workflow_runs`: **UNKNOWN**
- Successful empty run lookup: reconcile commit check-runs. If that reconcile fails, or check-runs exist while the run lookup is empty: **UNKNOWN**
- Well-formed empty lookup, no Unit Tests check-runs, still inside `grace_minutes` (default 45): no notice yet
- Well-formed empty lookup, no Unit Tests check-runs, after the grace period: **MISSING**
- Latest completed run succeeded and its `head_sha` matches the PR head: **PASSED**
- Latest completed run failed, timed out, or was cancelled: **FAILED**
- Latest completed run `head_sha` does not match the PR head: **UNKNOWN**

A successful empty lookup is never treated as a pass. The relay does not rerun Unit Tests on its own.

## Pickup

The independent reviewer comments on the PR:

```text
ack fc594ad
```

The short SHA must match the **current** head. The comment must come from the authenticated reviewer login, after the relay notice, and the notice marker must still name that same reviewer. A stale SHA, an earlier ack, the author, an assignee, or `@codex` is ignored. On a match, the same notice is updated to picked up and the PR is labeled `ci-relay:acked`.

If no matching ack arrives within `ack_window_hours` (default 12), the hourly sweep updates the notice once and labels `ci-relay:unacked`. Later sweeps do not spam. The next gate names the coordinator, not Bryan.

A new head clears stale `ci-relay:acked` / `ci-relay:unacked` labels. An ack never overrides a `FAILED`, `MISSING`, or `UNKNOWN` next gate.

The 12-hour watch window has not been observed live on this repository.

## Dry run

```bash
GITHUB_TOKEN="$(gh auth token)" python3 .github/ci-relay/relay.py --dry-run --all-open
GITHUB_TOKEN="$(gh auth token)" python3 .github/ci-relay/relay.py --dry-run --pr 152
python3 .github/ci-relay/test_relay.py
```

Dry run prints the notice and does not comment or label. `--all-open` inspects every open PR; the live sweep stays limited to opted-in `personal-main` PRs.

## Turn it off

Disable the **CI Relay** workflow in the Actions tab, or delete `.github/workflows/ci-relay.yml` in a PR. Unit Tests keep running either way. To stop automatic PR test runs, remove the `pull_request:` trigger from `.github/workflows/unit-tests.yml`. To leave a single PR out of the pilot, remove the `ci-relay` label.
