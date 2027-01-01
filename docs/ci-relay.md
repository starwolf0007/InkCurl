# CI relay pilot

Issue: [#154](https://github.com/starwolf0007/InkCurl/issues/154)

When Unit Tests finish on an opted-in pull-request head, this pilot posts **one** reviewer notice for that PR + head SHA and then checks whether the independent reviewer picked it up. Passes, failures, and missing checks all produce a notice. A missing check is **not** a pass. A failed or empty lookup is **UNKNOWN**, never passed. A completed run without tested-revision proof is also **UNKNOWN**.

## What runs

| Workflow | Trigger | Writes notices? |
| --- | --- | --- |
| [CI Relay](../.github/workflows/ci-relay.yml) | `Unit Tests` `workflow_run` completed | Yes, from the default branch |
| CI Relay | Hourly schedule (`17 * * * *`) | Yes, opted-in open PRs only |
| CI Relay | `issue_comment` created | Yes, to verify authenticated pickup |
| CI Relay | `workflow_dispatch` | Dry-run by default |
| [CI Relay Check](../.github/workflows/ci-relay-check.yml) | `pull_request` when relay files change | No. Read-only unit tests |

`workflow_run`, `schedule`, `issue_comment`, and `workflow_dispatch` always use the workflow file on the **default branch**. This repository's default branch is `personal-main`. Until this pilot is merged there, those triggers will not execute the trusted relay. The write workflow checks out `personal-main` and never runs pull-request-controlled code.

`pull_request_review` is not a write trigger. That event would load a PR-controlled workflow. A Codex review on the exact head is detected on the next trusted sweep.

Unit Tests now run on `pull_request` for any head targeting `personal-main`, including `cursor/**`. The job checks out the PR head SHA and writes `tested-revision.txt` from `git rev-parse HEAD`. Feature-branch `push` filters were removed so an allowlisted head is not built twice; `personal-main` pushes and `workflow_dispatch` remain. The Gradle suite itself is unchanged. `release.yml` and `build-apk.yml` are unchanged.

## Pilot scope

The trusted relay only notifies PRs that:

1. Target `personal-main`
2. Carry the `ci-relay` label

Add that label to opt a PR into the pilot. Remove it, or disable the workflow, to stop notices for that PR.

## Reviewer and routing

One recipient per notice:

| Status | Route |
| --- | --- |
| `FAILED` | Explicitly mapped agent owner; otherwise coordinator |
| `MISSING`, `UNKNOWN`, or `BLOCKED` | Coordinator (`Remy` in the mapping file) |
| `PASSED` | Independent reviewer |

Independent reviewer selection uses only the explicitly configured verified login in [`.github/ci-relay/reviewers.yml`](../.github/ci-relay/reviewers.yml) (`chatgpt-codex-connector[bot]`). A requested reviewer is used only when that login is the configured verified route.

There is no fallback to the owner account. If the independent reviewer is the PR author, or the mapped reviewer has no verified authenticated login, the notice status is `BLOCKED` and pickup is `UNVERIFIABLE`. The notice does not automatically mention an unverified user.

Assignees are ignored. Email aliases are not used.

For FAILED notices, Remy records the explicitly assigned implementer in the reviewed default-branch mapping using `failure_owner_pr_<number>: <agent name>`. Supported display names are Lemmy, Eden, Antigravity, Cursor, Gemini, Claude, and Grok. For example, the historical failure pilot #157 belongs to Eden, not the shared GitHub author. Each PR number must have at most one entry; an absent, duplicate, empty or invalid assignment routes to Remy, who resolves ownership. PR bodies, branches, assignees and shared logins do not establish agent ownership. Never use the independent reviewer as a failure owner. A mapping entry alone neither opts in a PR nor authorizes messaging. Failure notices contain a plain-text agent name and explicitly mark automated delivery BLOCKED until a separate addressed route and receipt have been verified. Reviewer pickup is still not requested before PASSED. Update an assignment through a reviewed PR; no change to Cursor's app permissions is required for this routing behavior.

### Authenticated Codex route

On this repository, Codex's GitHub review integration posts as its own bot login `chatgpt-codex-connector[bot]`. That login is visible on [PR #148 review comment discussion_r5093461294](https://github.com/starwolf0007/InkCurl/pull/148#discussion_r5093461294) and on Codex review summaries.

Pickup for the default reviewer is verified only when that bot login, after the current generation start:

- comments `ack <short-sha> <generation-nonce>`, or
- submits a pull-request review or review comment on that exact head SHA

A bot comment that only mentions the full head SHA is not pickup. `@codex` is not an authenticated route. Live GitHub-native wake of Codex or Remy is **BLOCKED** until a recipient actually receives a notice and proves pickup. A mention is not proof that Codex woke or received the notice. A comment posted as the shared owner account `starwolf0007` is not Codex pickup, even if the Codex app performed the action.

Live wake and receipt on an opted-in PR have **not** been observed. This draft does not claim that the notice itself woke Codex. No Crosswalk or email relay is wired in this pilot.

### If a reviewer has no authenticated route

If the mapped reviewer is only a wake handle, a coordinator name, or another identity that cannot post as itself, the notice says pickup is `UNVERIFIABLE`. The relay does not synthesize an ack.

Owner setup, if a future reviewer has no bot login:

1. Create a dedicated machine account that the reviewer controls. Do not reuse `starwolf0007`.
2. Put that account's GitHub login in `authenticated_ack_login`.
3. Have that account comment `ack <short-sha> <generation-nonce>` or submit a review on the exact head after the notice.

This pilot does not create accounts and does not add paid services.

To change the mapping, edit `reviewers.yml` and open a PR. Keep reviewer values as GitHub logins, without `@`.

## Notice, generation, and dedup

The notice is a PR comment owned by `github-actions[bot]` with a hidden marker:

```text
<!-- ci-relay pr=152 sha=<40-char-sha> stage=ci reviewer=<login> status=PASSED gen=<reviewer|status|policy|evidence> nonce=<nonce> started=<utc> -->
```

The same PR + head SHA + stage updates that comment instead of posting another. Comments from other users that copy the marker are ignored. Duplicate bot markers for the same key are reconciled to the oldest comment. All relay jobs share one concurrency group. Before any write, the relay re-fetches the PR and checks that it is still open, still opted in, still targeting `personal-main`, still on the same head, and still assigned to the same reviewer.

Pickup uses the generation in the marker, not the original comment `created_at` and not the edited `updated_at`. A routine refresh keeps the same nonce and start time. A new head, reviewer, status, policy version, or tested-pass evidence mints a new nonce and start time. The first write of a fresh generation is always pickup pending. An ack from an earlier generation never satisfies the new one. That includes B acknowledging before being assigned, an ack on a FAILED notice that later becomes PASSED, A→B→A, a policy-only change, and a later Unit Tests run on the same head.

The body includes the PR link, full head SHA, base SHA, Unit Tests run URL(s) with each run's `head_sha`, `tested_revision`, and event, status (`PASSED` / `FAILED` / `MISSING` / `UNKNOWN` / `BLOCKED`), next gate, and the routed recipient.

## Missing checks and tested revision

The relay looks up Unit Tests runs for the **exact** head SHA, then reads `tested-revision.txt` from that run's `unit-test-reports-*` artifact. It parses the first line as a 40-character SHA and does not execute artifact content.

- Lookup HTTP/parse failure, or a payload without `workflow_runs`: **UNKNOWN**
- Successful empty run lookup: reconcile commit check-runs. If that reconcile fails, or check-runs exist while the run lookup is empty: **UNKNOWN**
- Well-formed empty lookup, no Unit Tests check-runs, still inside `grace_minutes` (default 45): no notice yet
- Well-formed empty lookup, no Unit Tests check-runs, after the grace period: **MISSING**
- Latest completed run has no `tested-revision.txt`, or the file is not a matching SHA: **UNKNOWN**. API `head_sha` is not treated as the tested checkout.
- Latest completed run succeeded and `tested-revision.txt` matches the PR head: **PASSED**
- Latest completed run failed, timed out, or was cancelled, and the tested revision matches: **FAILED**

Historic runs that predate the head-SHA checkout step, including [Unit Tests 53032697987](https://github.com/starwolf0007/InkCurl/actions/runs/53032697987), have no `tested-revision.txt`. Those results stay **UNKNOWN**.

A successful empty lookup is never treated as a pass. The relay does not rerun Unit Tests on its own.

## Pickup

The independent reviewer comments on the PR:

```text
ack fc594ad abcd1234
```

The short SHA must match the **current** head, and the nonce must match the **current** generation. The comment must come from the authenticated reviewer login after the current generation start. A stale SHA, an earlier generation, the author, an assignee, `@codex`, or the shared owner account is ignored. On a match, the same notice is updated to picked up and the PR is labeled `ci-relay:acked`.

If no matching pickup arrives within `ack_window_hours` (default 12) of the generation start, the hourly sweep updates the notice once and labels `ci-relay:unacked`. Later sweeps do not spam. The next gate names the coordinator, not Bryan.

A new head, even while Unit Tests are still pending, clears stale `ci-relay:acked` / `ci-relay:unacked` labels. An ack never overrides a `FAILED`, `MISSING`, `UNKNOWN`, or `BLOCKED` next gate.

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
