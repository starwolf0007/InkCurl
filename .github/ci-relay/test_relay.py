#!/usr/bin/env python3
"""Unit tests for the CI relay mapping, status, identity, and ack rules."""

from __future__ import annotations

import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

import relay

NOW = datetime(2026, 12, 31, 20, 0, tzinfo=timezone.utc)
SHA = "519aa585c7b501a0a712d6627b272295040d32c6"
OTHER = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
MAPPING = relay.parse_mapping(
    """
pilot_label: ci-relay
base_branch: personal-main
grace_minutes: 45
ack_window_hours: 12
independent_reviewer: chatgpt-codex-connector[bot]
wake_handle: codex
fallback_reviewer: starwolf0007
coordinator: Remy
"""
)


def pr(
    *,
    number: int = 155,
    sha: str = SHA,
    author: str = "cursor[bot]",
    reviewers: list[str] | None = None,
    assignees: list[str] | None = None,
    labels: list[str] | None = None,
    base: str = "personal-main",
) -> dict:
    return {
        "number": number,
        "html_url": f"https://github.com/starwolf0007/InkCurl/pull/{number}",
        "state": "open",
        "user": {"login": author},
        "head": {"sha": sha, "ref": "cursor/ci-relay-pilot-82af"},
        "base": {"ref": base, "sha": "a6f424fcb3f308dbab81e05683a448be6e21c4a0"},
        "requested_reviewers": [{"login": login} for login in (reviewers or [])],
        "assignees": [{"login": login} for login in (assignees or [])],
        "labels": [{"name": name} for name in (["ci-relay"] if labels is None else labels)],
        "updated_at": "2026-12-31T19:00:00Z",
    }


def run(
    *,
    status: str = "completed",
    conclusion: str | None = "success",
    sha: str = SHA,
    event: str = "pull_request",
    updated: str = "2026-12-31T19:10:00Z",
) -> dict:
    return {
        "status": status,
        "conclusion": conclusion,
        "head_sha": sha,
        "event": event,
        "html_url": "https://github.com/starwolf0007/InkCurl/actions/runs/1",
        "updated_at": updated,
        "created_at": updated,
    }


def bot_notice(
    *,
    sha: str = SHA,
    reviewer: str = "chatgpt-codex-connector[bot]",
    created: str = "2026-12-31T19:20:00Z",
    body_extra: str = "",
) -> dict:
    return {
        "id": 1,
        "user": {"login": "github-actions[bot]"},
        "created_at": created,
        "body": relay.marker(155, sha, reviewer) + "\n" + body_extra,
    }


class MappingTests(unittest.TestCase):
    def test_parse_mapping_reads_pilot_fields(self) -> None:
        self.assertEqual(MAPPING.independent_reviewer, "chatgpt-codex-connector[bot]")
        self.assertEqual(MAPPING.wake_handle, "codex")
        self.assertEqual(MAPPING.grace_minutes, 45)
        self.assertEqual(MAPPING.ack_window_hours, 12)
        self.assertEqual(MAPPING.pilot_label, "ci-relay")


class ReviewerTests(unittest.TestCase):
    def test_requested_reviewer_wins_if_not_author(self) -> None:
        self.assertEqual(
            relay.resolve_independent_reviewer(pr(reviewers=["octocat"]), MAPPING),
            "octocat",
        )

    def test_assignee_is_ignored(self) -> None:
        self.assertEqual(
            relay.resolve_independent_reviewer(pr(assignees=["cursor[bot]"]), MAPPING),
            "chatgpt-codex-connector[bot]",
        )

    def test_author_cannot_be_the_independent_reviewer(self) -> None:
        self.assertEqual(
            relay.resolve_independent_reviewer(
                pr(author="chatgpt-codex-connector[bot]", reviewers=["chatgpt-codex-connector[bot]"]),
                MAPPING,
            ),
            "starwolf0007",
        )

    def test_failed_routes_to_author(self) -> None:
        self.assertEqual(relay.recipient_for("FAILED", pr(), MAPPING), "cursor[bot]")

    def test_missing_routes_to_coordinator(self) -> None:
        self.assertEqual(relay.recipient_for("MISSING", pr(), MAPPING), "Remy")
        self.assertEqual(relay.recipient_for("UNKNOWN", pr(), MAPPING), "Remy")

    def test_passed_routes_to_independent_reviewer(self) -> None:
        self.assertEqual(
            relay.recipient_for("PASSED", pr(), MAPPING),
            "chatgpt-codex-connector[bot]",
        )


class ScopeTests(unittest.TestCase):
    def test_requires_personal_main_and_pilot_label(self) -> None:
        self.assertTrue(relay.in_pilot_scope(pr(), MAPPING))
        self.assertFalse(relay.in_pilot_scope(pr(labels=[]), MAPPING))
        self.assertFalse(relay.in_pilot_scope(pr(base="main"), MAPPING))


class StatusTests(unittest.TestCase):
    def classify(self, lookup: relay.RunLookup, checks: relay.CheckLookup | None = None, head_age_minutes: int = 90):
        return relay.classify_status(
            lookup,
            checks or relay.CheckLookup(ok=True, checks=[]),
            head_time=NOW - timedelta(minutes=head_age_minutes),
            now=NOW,
            grace_minutes=45,
            expected_head=SHA,
        )

    def test_success_is_passed(self) -> None:
        status, _runs, reason = self.classify(relay.RunLookup(ok=True, runs=[run()]))
        self.assertEqual(status, "PASSED")
        self.assertIn(SHA, reason)

    def test_failure_is_failed(self) -> None:
        status, _runs, _reason = self.classify(
            relay.RunLookup(ok=True, runs=[run(conclusion="failure")])
        )
        self.assertEqual(status, "FAILED")

    def test_empty_lookup_after_grace_with_no_checks_is_missing(self) -> None:
        status, _runs, _reason = self.classify(relay.RunLookup(ok=True, runs=[]))
        self.assertEqual(status, "MISSING")

    def test_empty_lookup_inside_grace_is_pending(self) -> None:
        status, _runs, reason = self.classify(
            relay.RunLookup(ok=True, runs=[]), head_age_minutes=10
        )
        self.assertIsNone(status)
        self.assertIn("grace", reason)

    def test_failed_lookup_is_unknown(self) -> None:
        status, _runs, _reason = self.classify(
            relay.RunLookup(ok=False, runs=[], error="HTTP 502")
        )
        self.assertEqual(status, "UNKNOWN")

    def test_empty_lookup_with_failed_check_reconcile_is_unknown(self) -> None:
        status, _runs, _reason = self.classify(
            relay.RunLookup(ok=True, runs=[]),
            relay.CheckLookup(ok=False, checks=[], error="HTTP 403"),
        )
        self.assertEqual(status, "UNKNOWN")

    def test_empty_lookup_with_existing_check_is_unknown(self) -> None:
        status, _runs, _reason = self.classify(
            relay.RunLookup(ok=True, runs=[]),
            relay.CheckLookup(ok=True, checks=[{"name": "unit-tests", "status": "completed"}]),
        )
        self.assertEqual(status, "UNKNOWN")

    def test_in_progress_is_pending(self) -> None:
        status, _runs, _reason = self.classify(
            relay.RunLookup(ok=True, runs=[run(status="in_progress", conclusion=None)])
        )
        self.assertIsNone(status)

    def test_run_for_other_sha_is_unknown(self) -> None:
        status, _runs, reason = self.classify(
            relay.RunLookup(ok=True, runs=[run(sha=OTHER)])
        )
        self.assertEqual(status, "UNKNOWN")
        self.assertIn("does not match", reason)


class MarkerAndAckTests(unittest.TestCase):
    def test_legacy_bot_marker_without_reviewer_is_still_owned(self) -> None:
        legacy = {
            "id": 3,
            "user": {"login": "github-actions[bot]"},
            "created_at": "2026-12-31T19:20:00Z",
            "body": f"<!-- ci-relay pr=155 sha={SHA} stage=ci -->",
        }
        found = relay.find_marker_comment([legacy], 155, SHA)
        self.assertIsNotNone(found)
        self.assertIsNone(relay.marker_reviewer(found))

    def test_spoofed_marker_from_another_user_is_ignored(self) -> None:
        spoof = {
            "id": 9,
            "user": {"login": "cursor[bot]"},
            "created_at": "2026-12-31T19:00:00Z",
            "body": relay.marker(155, SHA, "chatgpt-codex-connector[bot]"),
        }
        self.assertIsNone(relay.find_marker_comment([spoof], 155, SHA))
        self.assertIsNotNone(relay.find_marker_comment([spoof, bot_notice()], 155, SHA))

    def test_author_ack_is_rejected(self) -> None:
        self.assertFalse(relay.commenter_may_ack("cursor[bot]", "chatgpt-codex-connector[bot]"))

    def test_assignee_ack_is_rejected(self) -> None:
        self.assertFalse(relay.commenter_may_ack("starwolf0007", "chatgpt-codex-connector[bot]"))

    def test_wake_handle_is_not_an_ack_identity(self) -> None:
        self.assertFalse(relay.commenter_may_ack("codex", "chatgpt-codex-connector[bot]"))

    def test_authenticated_reviewer_may_ack(self) -> None:
        self.assertTrue(
            relay.commenter_may_ack(
                "chatgpt-codex-connector[bot]", "chatgpt-codex-connector[bot]"
            )
        )

    def test_ack_before_notice_is_ignored(self) -> None:
        comments = [
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:00:00Z",
                "body": "ack 519aa58",
            },
            bot_notice(created="2026-12-31T19:20:00Z"),
        ]
        pickup = relay.current_pickup(
            comments,
            head_sha=SHA,
            reviewer="chatgpt-codex-connector[bot]",
            notice_comment=comments[1],
            now=NOW,
            ack_window_hours=12,
            status="PASSED",
        )
        self.assertEqual(pickup, "pending")

    def test_ack_after_notice_is_verified(self) -> None:
        comments = [
            bot_notice(created="2026-12-31T19:20:00Z"),
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": "ack 519aa58",
            },
        ]
        pickup = relay.current_pickup(
            comments,
            head_sha=SHA,
            reviewer="chatgpt-codex-connector[bot]",
            notice_comment=comments[0],
            now=NOW,
            ack_window_hours=12,
            status="PASSED",
        )
        self.assertEqual(pickup, "acked")

    def test_changed_reviewer_invalidates_old_ack(self) -> None:
        comments = [
            bot_notice(reviewer="octocat", created="2026-12-31T19:20:00Z"),
            {
                "user": {"login": "octocat"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": "ack 519aa58",
            },
        ]
        pickup = relay.current_pickup(
            comments,
            head_sha=SHA,
            reviewer="chatgpt-codex-connector[bot]",
            notice_comment=comments[0],
            now=NOW,
            ack_window_hours=12,
            status="PASSED",
        )
        self.assertEqual(pickup, "pending")

    def test_failed_status_does_not_request_or_honor_pickup(self) -> None:
        comments = [
            bot_notice(),
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": "ack 519aa58",
            },
        ]
        pickup = relay.current_pickup(
            comments,
            head_sha=SHA,
            reviewer="chatgpt-codex-connector[bot]",
            notice_comment=comments[0],
            now=NOW,
            ack_window_hours=12,
            status="FAILED",
        )
        self.assertEqual(pickup, "n/a")
        gate = relay.next_gate("FAILED", "acked", "cursor[bot]", "Remy")
        self.assertIn("verified", gate.lower())
        self.assertIn("fix and push", gate.lower())
        self.assertNotIn("review can proceed", gate.lower())

    def test_unacked_after_window(self) -> None:
        comments = [bot_notice(created="2026-12-31T07:00:00Z")]
        pickup = relay.current_pickup(
            comments,
            head_sha=SHA,
            reviewer="chatgpt-codex-connector[bot]",
            notice_comment=comments[0],
            now=NOW,
            ack_window_hours=12,
            status="PASSED",
        )
        self.assertEqual(pickup, "unacked")


class NoticeTests(unittest.TestCase):
    def test_notice_records_head_base_and_run_sha(self) -> None:
        body = relay.render_notice(
            pr=pr(),
            status="PASSED",
            runs=[run()],
            reviewer="chatgpt-codex-connector[bot]",
            recipient="chatgpt-codex-connector[bot]",
            pickup="pending",
            reason="latest completed run succeeded",
            mapping=MAPPING,
        )
        self.assertIn(SHA, body)
        self.assertIn("a6f424fcb3f308dbab81e05683a448be6e21c4a0", body)
        self.assertIn("run head_sha=" + SHA, body)
        self.assertIn("@codex", body)
        self.assertIn("mention is not proof of receipt", body)
        self.assertIn("<!-- ci-relay pr=155 sha=" + SHA, body)

    def test_missing_notice_is_not_a_pass(self) -> None:
        body = relay.render_notice(
            pr=pr(),
            status="MISSING",
            runs=[],
            reviewer="chatgpt-codex-connector[bot]",
            recipient="Remy",
            pickup="n/a",
            reason="no Unit Tests run",
            mapping=MAPPING,
        )
        self.assertIn("**MISSING**", body)
        self.assertIn("not a pass", body.lower())
        self.assertIn("Remy", body)


class FakeGitHub:
    def __init__(self) -> None:
        self.pr = pr()
        self.comments: list[dict] = []
        self.deleted: list[int] = []
        self.labels: set[str] = set()
        self.runs = relay.RunLookup(ok=True, runs=[run()])
        self.checks = relay.CheckLookup(ok=True, checks=[])
        self.upserts = 0

    def get_pr(self, number: int) -> dict:
        return self.pr

    def lookup_runs(self, sha: str) -> relay.RunLookup:
        return self.runs

    def lookup_checks(self, sha: str) -> relay.CheckLookup:
        return self.checks

    def list_comments(self, number: int) -> list[dict]:
        return list(self.comments)

    def request(self, method: str, path: str, payload=None, query=None):
        if path.endswith("/commits/" + SHA):
            return {"commit": {"committer": {"date": "2026-12-31T19:00:00Z"}}}
        raise relay.LookupError_(path)

    def upsert_comment(self, number: int, body: str, existing):
        self.upserts += 1
        if existing:
            existing["body"] = body
            return existing
        comment = {
            "id": 100 + self.upserts,
            "user": {"login": "github-actions[bot]"},
            "created_at": "2026-12-31T20:00:00Z",
            "body": body,
        }
        self.comments.append(comment)
        return comment

    def delete_comment(self, comment: dict) -> None:
        self.deleted.append(comment["id"])
        self.comments = [item for item in self.comments if item["id"] != comment["id"]]

    def ensure_label(self, name: str, color: str, description: str) -> None:
        return None

    def add_label(self, number: int, name: str) -> None:
        self.labels.add(name)

    def remove_label(self, number: int, name: str) -> None:
        self.labels.discard(name)


class PublishTests(unittest.TestCase):
    def test_duplicate_bot_markers_are_reconciled(self) -> None:
        gh = FakeGitHub()
        first = bot_notice()
        first["id"] = 1
        second = bot_notice()
        second["id"] = 2
        gh.comments = [first, second]
        keeper = relay.reconcile_duplicates(gh, 155, SHA, dry_run=False)
        self.assertEqual(keeper["id"], 1)
        self.assertEqual(gh.deleted, [2])

    def test_head_change_skips_publish(self) -> None:
        gh = FakeGitHub()
        notice = relay.Notice(
            pr_number=155,
            head_sha=SHA,
            stage="ci",
            status="PASSED",
            reviewer="chatgpt-codex-connector[bot]",
            recipient="chatgpt-codex-connector[bot]",
            body="notice",
        )
        gh.pr = pr(sha=OTHER)
        result = relay.apply_notice(gh, pr(), notice, MAPPING, dry_run=False)
        self.assertIn("head changed", result)
        self.assertEqual(gh.upserts, 0)

    def test_new_head_clears_stale_labels(self) -> None:
        gh = FakeGitHub()
        gh.labels = {"ci-relay:acked"}
        gh.comments = [bot_notice(sha=OTHER)]
        relay.clear_stale_labels(gh, pr(), SHA, dry_run=False)
        self.assertNotIn("ci-relay:acked", gh.labels)

    def test_ack_without_notice_is_ignored(self) -> None:
        gh = FakeGitHub()
        event = {
            "issue": {"number": 155, "pull_request": {"url": "https://api.github.com/repos/starwolf0007/InkCurl/pulls/155"}},
            "comment": {
                "body": "ack 519aa58",
                "created_at": "2026-12-31T19:30:00Z",
                "user": {"login": "chatgpt-codex-connector[bot]"},
            },
        }
        result = relay.handle_ack_comment(gh, event, MAPPING, dry_run=False)
        self.assertIn("no relay notice", result)
        self.assertEqual(gh.upserts, 0)


class FileTests(unittest.TestCase):
    def test_reviewers_file_parses(self) -> None:
        path = Path(__file__).with_name("reviewers.yml")
        mapping = relay.load_mapping(str(path))
        self.assertEqual(mapping.independent_reviewer, "chatgpt-codex-connector[bot]")
        self.assertEqual(mapping.pilot_label, "ci-relay")


if __name__ == "__main__":
    unittest.main()
