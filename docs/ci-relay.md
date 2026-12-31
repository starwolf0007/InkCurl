# CI relay pilot

Issue: [#154](https://github.com/starwolf0007/InkCurl/issues/154)

When Unit Tests finish on a pull-request head, this pilot posts **one** reviewer notice for that PR + head SHA and then checks whether the assigned reviewer picked it up. Passes, failures, and missing checks all produce a notice. A missing check is **not** a pass. A failed or empty lookup is **UNKNOWN**, never passed.

## What runs

| Trigger | Why |
| --- | --- |
| `Unit Tests` `workflow_run` completed | Exact-head result is ready |
| `pull_request` opened / synchronize / ready_for_review | New head; wait for CI or flag a missing run after the grace period |
| Hourly schedule (`17 * * * *`) | Sweep open PRs so a head with no run is not silent |
| `issue_comment` created | Verify `ack <short-sha>` pickup |
| `workflow_dispatch` | Manual sweep; dry-run by default |

`workflow_run`, `schedule`, and `issue_comment` always use the workflow file on the **default branch**. This repository's default branch is `personal-main`. Until this pilot is merged there, those three triggers will not execute the relay. `pull_request` can run the workflow from the PR merge commit.

Unit Tests now also run on `pull_request` for any branch name, including `cursor/**`. The Gradle suite itself is unchanged. `release.yml` and `build-apk.yml` are unchanged.

## Reviewer

One reviewer per PR:

1. First requested reviewer
2. Else first assignee
3. Else longest matching prefix in [`.github/ci-relay/reviewers.yml`](../.github/ci-relay/reviewers.yml)
4. Else `default` (`codex`, mentioned as `@codex`)

Email aliases are not used. Gemini and Antigravity do not wake from email.

To change the mapping, edit `reviewers.yml` and open a PR. Keep values as GitHub logins or documented wake handles, without `@`.

## Notice and dedup

The notice is a PR comment with a hidden marker:

```text
<!-- ci-relay pr=152 sha=<40-char-sha> stage=ci -->
```

The same PR + head SHA + stage updates that comment instead of posting another. The body includes the PR link, full head SHA, Unit Tests run URL(s), status (`PASSED` / `FAILED` / `MISSING` / `UNKNOWN`), next gate, and an `@` mention of the one reviewer.

## Missing checks

The relay looks up Unit Tests runs for the **exact** head SHA.

- Lookup HTTP/parse failure, or a payload without `workflow_runs`: **UNKNOWN**
- Well-formed lookup, zero runs, still inside `grace_minutes` (default 45): no notice yet
- Well-formed lookup, zero runs, after the grace period: **MISSING**
- Latest completed run succeeded: **PASSED**
- Latest completed run failed, timed out, or was cancelled: **FAILED**

## Pickup

The assigned reviewer (or a documented `ack_aliases` login) comments on the PR:

```text
ack fc594ad
```

The short SHA must match the **current** head. A stale SHA is ignored. On a match, the same notice is updated to picked up and the PR is labeled `ci-relay:acked`.

If no matching ack arrives within `ack_window_hours` (default 12), the hourly sweep updates the notice once and labels `ci-relay:unacked`. Later sweeps do not spam.

## Dry run

```bash
GITHUB_TOKEN="$(gh auth token)" python3 .github/ci-relay/relay.py --dry-run --all-open
GITHUB_TOKEN="$(gh auth token)" python3 .github/ci-relay/relay.py --dry-run --pr 152
python3 .github/ci-relay/test_relay.py
```

Dry run prints the notice and does not comment or label.

## Turn it off

Disable the **CI Relay** workflow in the Actions tab, or delete `.github/workflows/ci-relay.yml` in a PR. Unit Tests keep running either way. To stop automatic PR test runs, remove the `pull_request:` trigger from `.github/workflows/unit-tests.yml`.
