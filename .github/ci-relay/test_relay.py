#!/usr/bin/env python3
"""Unit tests for the CI relay mapping, status, identity, generation, and ack rules."""

from __future__ import annotations

import io
import unittest
import zipfile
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
policy_version: v4
independent_reviewer: chatgpt-codex-connector[bot]
authenticated_ack_login: chatgpt-codex-connector[bot]
wake_handle: codex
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
    state: str = "open",
) -> dict:
    return {
        "number": number,
        "html_url": f"https://github.com/starwolf0007/InkCurl/pull/{number}",
        "state": state,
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
    tested_sha: str | None = SHA,
    event: str = "pull_request",
    updated: str = "2026-12-31T19:10:00Z",
) -> dict:
    payload = {
        "id": 1,
        "status": status,
        "conclusion": conclusion,
        "head_sha": sha,
        "event": event,
        "html_url": "https://github.com/starwolf0007/InkCurl/actions/runs/1",
        "updated_at": updated,
        "created_at": updated,
    }
    if tested_sha is not None:
        payload["tested_sha"] = tested_sha
    return payload


def generation(
    *,
    reviewer: str = "chatgpt-codex-connector[bot]",
    status: str = "PASSED",
    nonce: str = "abcd1234",
    started: str = "2026-12-31T19:20:00Z",
    policy: str = "v4",
    evidence: str | None = None,
) -> relay.Generation:
    return relay.Generation(
        key=relay.generation_key(
            reviewer,
            status,
            policy,
            evidence if evidence is not None else relay.evidence_token([run()], status),
        ),
        nonce=nonce,
        started=started,
        reviewer=reviewer,
        status=status,
    )


def bot_notice(
    *,
    sha: str = SHA,
    reviewer: str = "chatgpt-codex-connector[bot]",
    status: str = "PASSED",
    created: str = "2026-12-31T19:20:00Z",
    started: str | None = None,
    nonce: str = "abcd1234",
    policy: str = "v4",
    evidence: str | None = None,
    body_extra: str = "",
) -> dict:
    gen = generation(
        reviewer=reviewer,
        status=status,
        nonce=nonce,
        started=started or created,
        policy=policy,
        evidence=evidence,
    )
    return {
        "id": 1,
        "user": {"login": "github-actions[bot]"},
        "created_at": created,
        "updated_at": created,
        "body": relay.marker(155, sha, reviewer, status=status, generation=gen) + "\n" + body_extra,
    }


class MappingTests(unittest.TestCase):
    def test_parse_mapping_reads_pilot_fields(self) -> None:
        self.assertEqual(MAPPING.independent_reviewer, "chatgpt-codex-connector[bot]")
        self.assertEqual(MAPPING.authenticated_ack_login, "chatgpt-codex-connector[bot]")
        self.assertEqual(MAPPING.wake_handle, "codex")
        self.assertEqual(MAPPING.grace_minutes, 45)
        self.assertEqual(MAPPING.ack_window_hours, 12)
        self.assertEqual(MAPPING.pilot_label, "ci-relay")
        self.assertFalse(hasattr(MAPPING, "fallback_reviewer") and getattr(MAPPING, "fallback_reviewer", None))


class ReviewerTests(unittest.TestCase):
    def test_unverified_requested_reviewer_is_ignored(self) -> None:
        self.assertEqual(
            relay.resolve_independent_reviewer(pr(reviewers=["octocat"]), MAPPING),
            "chatgpt-codex-connector[bot]",
        )
        self.assertIsNone(relay.authenticated_login_for("octocat", MAPPING))

    def test_owner_login_is_not_an_authenticated_route(self) -> None:
        self.assertIsNone(relay.authenticated_login_for("starwolf0007", MAPPING))
        owner_mapping = relay.parse_mapping(
            """
independent_reviewer: starwolf0007
authenticated_ack_login: starwolf0007
"""
        )
        self.assertIsNone(relay.authenticated_login_for("starwolf0007", owner_mapping))
        self.assertEqual(relay.recipient_for("PASSED", pr(), owner_mapping), "BLOCKED")

    def test_assignee_is_ignored(self) -> None:
        self.assertEqual(
            relay.resolve_independent_reviewer(pr(assignees=["cursor[bot]"]), MAPPING),
            "chatgpt-codex-connector[bot]",
        )

    def test_author_cannot_be_the_independent_reviewer(self) -> None:
        self.assertIsNone(
            relay.resolve_independent_reviewer(
                pr(author="chatgpt-codex-connector[bot]", reviewers=["chatgpt-codex-connector[bot]"]),
                MAPPING,
            )
        )

    def test_no_owner_account_fallback(self) -> None:
        self.assertNotEqual(
            relay.resolve_independent_reviewer(
                pr(author="chatgpt-codex-connector[bot]"),
                MAPPING,
            ),
            "starwolf0007",
        )

    def test_failed_routes_to_mapped_owner_not_shared_author(self) -> None:
        mapping = relay.parse_mapping("failure_owner_pr_155: Eden\nfailure_owner_pr_156: Lemmy")
        self.assertEqual(relay.recipient_for("FAILED", pr(number=155, author="starwolf0007"), mapping), "Eden")
        self.assertEqual(relay.recipient_for("FAILED", pr(number=156, author="starwolf0007"), mapping), "Lemmy")
        self.assertEqual(relay.recipient_for("PASSED", pr(number=155), mapping), "chatgpt-codex-connector[bot]")

    def test_unmapped_and_untrusted_pr_fields_fall_back_to_coordinator(self) -> None:
        candidate = pr(author="starwolf0007", assignees=["Eden"], reviewers=["Lemmy"])
        candidate["body"] = "failure_owner_pr_155: Eden"
        candidate["head"]["ref"] = "eden/fix"
        self.assertEqual(relay.recipient_for("FAILED", candidate, MAPPING), "Remy")

    def test_invalid_and_duplicate_assignments_fall_back_to_coordinator(self) -> None:
        for config in (
            "failure_owner_pr_155: starwolf0007",
            "failure_owner_pr_155: @Eden",
            "failure_owner_pr_155: SomeoneElse",
            "failure_owner_pr_155: Codex",
            "failure_owner_pr_155: Eden\nfailure_owner_pr_155: Lemmy",
            "failure_owner_pr_155: Eden\nfailure_owner_pr_155:",
        ):
            with self.subTest(config=config):
                self.assertEqual(relay.recipient_for("FAILED", pr(), relay.parse_mapping(config)), "Remy")

    def test_exact_pr_number_mapping_only(self) -> None:
        mapping = relay.parse_mapping("failure_owner_pr_155: Eden")
        self.assertEqual(relay.recipient_for("FAILED", pr(number=155), mapping), "Eden")
        self.assertEqual(relay.recipient_for("FAILED", pr(number=1550), mapping), "Remy")

    def test_missing_routes_to_coordinator(self) -> None:
        self.assertEqual(relay.recipient_for("MISSING", pr(), MAPPING), "Remy")
        self.assertEqual(relay.recipient_for("UNKNOWN", pr(), MAPPING), "Remy")

    def test_passed_routes_to_independent_reviewer(self) -> None:
        self.assertEqual(
            relay.recipient_for("PASSED", pr(), MAPPING),
            "chatgpt-codex-connector[bot]",
        )

    def test_wake_handle_is_not_an_authenticated_login(self) -> None:
        self.assertIsNone(relay.authenticated_login_for("codex", MAPPING))
        self.assertEqual(
            relay.authenticated_login_for("chatgpt-codex-connector[bot]", MAPPING),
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

    def test_success_with_tested_revision_is_passed(self) -> None:
        status, _runs, reason = self.classify(relay.RunLookup(ok=True, runs=[run()]))
        self.assertEqual(status, "PASSED")
        self.assertIn(SHA, reason)

    def test_legacy_success_without_tested_revision_is_unknown(self) -> None:
        status, _runs, reason = self.classify(
            relay.RunLookup(ok=True, runs=[run(tested_sha=None)])
        )
        self.assertEqual(status, "UNKNOWN")
        self.assertIn("no tested-revision proof", reason)

    def test_tested_revision_mismatch_is_unknown(self) -> None:
        status, _runs, reason = self.classify(
            relay.RunLookup(ok=True, runs=[run(tested_sha=OTHER)])
        )
        self.assertEqual(status, "UNKNOWN")
        self.assertIn("does not match", reason)

    def test_failure_with_tested_revision_is_failed(self) -> None:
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

    def test_parse_tested_revision_accepts_only_sha(self) -> None:
        self.assertEqual(relay.parse_tested_revision(SHA.encode() + b"\n"), SHA)
        self.assertIsNone(relay.parse_tested_revision(b"not-a-sha\n"))
        self.assertIsNone(relay.parse_tested_revision(b"#!/bin/sh\necho pwned\n"))

    def test_zip_extract_reads_only_revision_file(self) -> None:
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            archive.writestr("tested-revision.txt", SHA + "\n")
            archive.writestr("evil.sh", "#!/bin/sh\necho pwned\n")
        self.assertEqual(relay.extract_tested_revision_from_zip(buffer.getvalue()), SHA)


class MarkerAndAckTests(unittest.TestCase):
    def pickup(self, comments, *, reviewer="chatgpt-codex-connector[bot]", notice=None, status="PASSED", reviews=None, review_comments=None):
        return relay.current_pickup(
            comments,
            head_sha=SHA,
            reviewer=reviewer,
            notice_comment=notice if notice is not None else comments[0],
            now=NOW,
            ack_window_hours=12,
            status=status,
            mapping=MAPPING,
            reviews=reviews,
            review_comments=review_comments,
        )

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

    def test_shared_owner_account_ack_is_rejected(self) -> None:
        self.assertFalse(relay.commenter_may_ack("starwolf0007", "chatgpt-codex-connector[bot]"))

    def test_wake_handle_is_not_an_ack_identity(self) -> None:
        self.assertFalse(relay.commenter_may_ack("codex", "chatgpt-codex-connector[bot]"))

    def test_authenticated_reviewer_may_ack(self) -> None:
        self.assertTrue(
            relay.commenter_may_ack(
                "chatgpt-codex-connector[bot]", "chatgpt-codex-connector[bot]"
            )
        )

    def test_ack_before_generation_is_ignored(self) -> None:
        notice = bot_notice(created="2026-12-31T19:00:00Z", started="2026-12-31T19:20:00Z")
        comments = [
            notice,
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:10:00Z",
                "body": "ack 519aa58 abcd1234",
            },
        ]
        self.assertEqual(self.pickup(comments, notice=notice), "pending")

    def test_ack_after_generation_is_verified(self) -> None:
        notice = bot_notice(started="2026-12-31T19:20:00Z")
        comments = [
            notice,
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": "ack 519aa58 abcd1234",
            },
        ]
        self.assertEqual(self.pickup(comments, notice=notice), "acked")

    def test_review_from_bot_on_exact_head_is_pickup(self) -> None:
        notice = bot_notice(started="2026-12-31T19:20:00Z")
        reviews = [
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "submitted_at": "2026-12-31T19:40:00Z",
                "commit_id": SHA,
            }
        ]
        self.assertEqual(self.pickup([notice], notice=notice, reviews=reviews), "acked")

    def test_review_on_other_commit_is_not_pickup(self) -> None:
        notice = bot_notice(started="2026-12-31T19:20:00Z")
        reviews = [
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "submitted_at": "2026-12-31T19:40:00Z",
                "commit_id": OTHER,
            }
        ]
        self.assertEqual(self.pickup([notice], notice=notice, reviews=reviews), "pending")

    def test_b_ack_before_assignment_does_not_survive_reassignment(self) -> None:
        first = bot_notice(reviewer="octocat", started="2026-12-31T19:00:00Z", nonce="aaaa1111")
        early_b_ack = {
            "user": {"login": "chatgpt-codex-connector[bot]"},
            "created_at": "2026-12-31T19:10:00Z",
            "body": "ack 519aa58 abcd1234",
        }
        reassigned = bot_notice(
            reviewer="chatgpt-codex-connector[bot]",
            created="2026-12-31T19:00:00Z",
            started="2026-12-31T19:20:00Z",
            nonce="bbbb2222",
        )
        comments = [reassigned, early_b_ack]
        self.assertEqual(self.pickup(comments, notice=reassigned), "pending")
        self.assertNotEqual(
            relay.marker_generation(first).nonce,
            relay.marker_generation(reassigned).nonce,
        )

    def test_pre_pass_ack_does_not_count_after_later_pass(self) -> None:
        failed = bot_notice(status="FAILED", started="2026-12-31T19:00:00Z", nonce="ffff0000")
        early_ack = {
            "user": {"login": "chatgpt-codex-connector[bot]"},
            "created_at": "2026-12-31T19:10:00Z",
            "body": "ack 519aa58 abcd1234",
        }
        passed = bot_notice(
            status="PASSED",
            created="2026-12-31T19:00:00Z",
            started="2026-12-31T19:25:00Z",
            nonce="pppp1111",
        )
        self.assertEqual(self.pickup([failed, early_ack], notice=failed, status="FAILED"), "n/a")
        self.assertEqual(self.pickup([passed, early_ack], notice=passed), "pending")

    def test_a_to_b_to_a_invalidates_first_a_ack(self) -> None:
        first_a = bot_notice(reviewer="octocat", started="2026-12-31T19:00:00Z", nonce="a1")
        a_ack = {
            "user": {"login": "octocat"},
            "created_at": "2026-12-31T19:05:00Z",
            "body": "ack 519aa58 abcd1234",
        }
        back_to_a = bot_notice(
            reviewer="octocat",
            created="2026-12-31T19:00:00Z",
            started="2026-12-31T19:30:00Z",
            nonce="a2",
        )
        mapping = relay.parse_mapping(
            """
independent_reviewer: octocat
authenticated_ack_login: octocat
"""
        )
        pickup = relay.current_pickup(
            [back_to_a, a_ack],
            head_sha=SHA,
            reviewer="octocat",
            notice_comment=back_to_a,
            now=NOW,
            ack_window_hours=12,
            status="PASSED",
            mapping=mapping,
        )
        self.assertEqual(pickup, "pending")
        self.assertNotEqual(
            relay.marker_generation(first_a).nonce,
            relay.marker_generation(back_to_a).nonce,
        )

    def test_routine_refresh_keeps_generation(self) -> None:
        existing = bot_notice(started="2026-12-31T19:20:00Z", nonce="keepme01")
        kept = relay.resolve_generation(
            existing,
            reviewer="chatgpt-codex-connector[bot]",
            status="PASSED",
            policy="v4",
            evidence=relay.evidence_token([run()], "PASSED"),
            now=NOW,
        )
        self.assertEqual(kept.nonce, "keepme01")
        self.assertEqual(kept.started, "2026-12-31T19:20:00Z")

    def test_status_change_mints_new_generation(self) -> None:
        existing = bot_notice(status="FAILED", started="2026-12-31T19:20:00Z", nonce="oldnonce")
        fresh = relay.resolve_generation(
            existing,
            reviewer="chatgpt-codex-connector[bot]",
            status="PASSED",
            policy="v4",
            evidence=relay.evidence_token([run()], "PASSED"),
            now=NOW,
        )
        self.assertNotEqual(fresh.nonce, "oldnonce")
        self.assertEqual(fresh.started, "2026-12-31T20:00:00Z")

    def test_changed_reviewer_invalidates_old_ack(self) -> None:
        notice = bot_notice(reviewer="octocat", started="2026-12-31T19:20:00Z")
        comments = [
            notice,
            {
                "user": {"login": "octocat"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": "ack 519aa58 abcd1234",
            },
        ]
        self.assertEqual(
            self.pickup(comments, reviewer="chatgpt-codex-connector[bot]", notice=notice),
            "pending",
        )

    def test_failed_status_does_not_request_or_honor_pickup(self) -> None:
        notice = bot_notice(status="FAILED")
        comments = [
            notice,
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": "ack 519aa58 abcd1234",
            },
        ]
        self.assertEqual(self.pickup(comments, notice=notice, status="FAILED"), "n/a")
        gate = relay.next_gate("FAILED", "acked", "Eden", "Remy")
        self.assertIn("verified", gate.lower())
        self.assertIn("fix and push", gate.lower())
        self.assertNotIn("review can proceed", gate.lower())
        self.assertNotIn("@Eden", gate)
        fallback = relay.next_gate("FAILED", "n/a", "Remy", "Remy")
        self.assertIn("Coordinator Remy", fallback)
        self.assertNotIn("Implementer Remy", fallback)

    def test_unacked_after_window_uses_generation_start(self) -> None:
        notice = bot_notice(created="2026-12-31T06:00:00Z", started="2026-12-31T07:00:00Z")
        self.assertEqual(self.pickup([notice], notice=notice), "unacked")

    def test_missing_authenticated_route_is_unverifiable(self) -> None:
        notice = bot_notice(reviewer="codex")
        self.assertEqual(self.pickup([notice], reviewer="codex", notice=notice), "unverifiable")

    def test_bot_sha_mention_without_ack_is_rejected(self) -> None:
        notice = bot_notice(started="2026-12-31T19:20:00Z")
        comments = [
            notice,
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": f"Looking at {SHA} now",
            },
        ]
        self.assertEqual(self.pickup(comments, notice=notice), "pending")
        self.assertFalse(
            relay.comment_picks_up(
                comments[1],
                SHA,
                "chatgpt-codex-connector[bot]",
                "abcd1234",
            )
        )

    def test_owner_and_unrelated_acks_are_rejected(self) -> None:
        notice = bot_notice(started="2026-12-31T19:20:00Z")
        owner = {
            "user": {"login": "starwolf0007"},
            "created_at": "2026-12-31T19:30:00Z",
            "body": "ack 519aa58 abcd1234",
        }
        unrelated = {
            "user": {"login": "octocat"},
            "created_at": "2026-12-31T19:31:00Z",
            "body": "ack 519aa58 abcd1234",
        }
        self.assertEqual(self.pickup([notice, owner], notice=notice), "pending")
        self.assertEqual(self.pickup([notice, unrelated], notice=notice), "pending")

    def test_late_ack_with_old_nonce_is_rejected(self) -> None:
        notice = bot_notice(started="2026-12-31T19:40:00Z", nonce="newnonce")
        late = {
            "user": {"login": "chatgpt-codex-connector[bot]"},
            "created_at": "2026-12-31T19:50:00Z",
            "body": "ack 519aa58 oldnonce",
        }
        self.assertEqual(self.pickup([notice, late], notice=notice), "pending")


class NoticeTests(unittest.TestCase):
    def test_notice_records_head_base_tested_revision_and_generation(self) -> None:
        body = relay.render_notice(
            pr=pr(),
            status="PASSED",
            runs=[run()],
            reviewer="chatgpt-codex-connector[bot]",
            recipient="chatgpt-codex-connector[bot]",
            pickup="pending",
            reason="latest completed run succeeded",
            mapping=MAPPING,
            generation=generation(),
        )
        self.assertIn(SHA, body)
        self.assertIn("a6f424fcb3f308dbab81e05683a448be6e21c4a0", body)
        self.assertIn("tested_revision=" + SHA, body)
        self.assertIn("@chatgpt-codex-connector[bot]", body)
        self.assertIn("Wake: BLOCKED", body)
        self.assertIn("mention is not proof of receipt", body)
        self.assertIn("nonce=`abcd1234`", body)
        self.assertIn("ack 519aa58 abcd1234", body)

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
            generation=generation(status="MISSING"),
        )
        self.assertIn("**MISSING**", body)
        self.assertIn("not a pass", body.lower())
        self.assertIn("Remy", body)

    def test_blocked_notice_says_unverifiable(self) -> None:
        body = relay.render_notice(
            pr=pr(author="chatgpt-codex-connector[bot]"),
            status="BLOCKED",
            runs=[run()],
            reviewer="",
            recipient="Remy",
            pickup="unverifiable",
            reason="no independent reviewer",
            mapping=MAPPING,
            generation=generation(reviewer="none", status="BLOCKED"),
        )
        self.assertIn("**BLOCKED**", body)
        self.assertIn("UNVERIFIABLE", body)


class FakeGitHub:
    def __init__(self) -> None:
        self.repo = "starwolf0007/InkCurl"
        self.pr = pr()
        self.comments: list[dict] = []
        self.reviews: list[dict] = []
        self.review_comments: list[dict] = []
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

    def list_reviews(self, number: int) -> list[dict]:
        return list(self.reviews)

    def list_review_comments(self, number: int) -> list[dict]:
        return list(self.review_comments)

    def request(self, method: str, path: str, payload=None, query=None, raw=False):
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
    def test_failed_notice_routes_to_mapped_owner_and_updates_same_comment(self) -> None:
        gh = FakeGitHub()
        gh.pr = pr(author="starwolf0007")
        gh.runs = relay.RunLookup(ok=True, runs=[run(conclusion="failure")])
        first_mapping = relay.parse_mapping("failure_owner_pr_155: Eden")
        built = relay.build_notice_for_pr(gh, gh.pr, first_mapping, now=NOW)
        self.assertEqual(built.status, "FAILED")
        self.assertEqual(built.recipient, "Eden")
        self.assertIn("Route: Eden", built.body)
        self.assertIn("Wake: BLOCKED", built.body)
        self.assertNotIn("@Eden", built.body)
        self.assertNotIn("starwolf0007 should fix", built.body)
        self.assertNotIn("Ack with a PR comment exactly", built.body)
        self.assertIn("Authenticated pickup login: `not requested until PASSED`", built.body)
        self.assertIn("action=create", relay.apply_notice(gh, gh.pr, built, first_mapping, dry_run=False))
        self.assertEqual(len(gh.comments), 1)
        second_mapping = relay.parse_mapping("failure_owner_pr_155: Lemmy")
        updated = relay.build_notice_for_pr(gh, gh.pr, second_mapping, now=NOW)
        self.assertEqual(updated.recipient, "Lemmy")
        self.assertEqual(built.generation.nonce, updated.generation.nonce)
        self.assertIn("action=update", relay.apply_notice(gh, gh.pr, updated, second_mapping, dry_run=False))
        self.assertEqual(len(gh.comments), 1)
        self.assertIn("Route: Lemmy", gh.comments[0]["body"])
        self.assertNotIn("ci-relay:acked", gh.labels)

    def test_unmapped_failure_names_coordinator_not_implementer(self) -> None:
        gh = FakeGitHub()
        gh.pr = pr(author="starwolf0007")
        gh.runs = relay.RunLookup(ok=True, runs=[run(conclusion="failure")])
        built = relay.build_notice_for_pr(gh, gh.pr, MAPPING, now=NOW)
        self.assertEqual(built.recipient, "Remy")
        self.assertIn("Coordinator Remy", built.body)
        self.assertNotIn("Implementer Remy", built.body)
        self.assertNotIn("@starwolf0007", built.body)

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

    def test_opt_in_removed_skips_publish(self) -> None:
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
        gh.pr = pr(labels=[])
        result = relay.apply_notice(gh, pr(), notice, MAPPING, dry_run=False)
        self.assertIn("opted in", result)
        self.assertEqual(gh.upserts, 0)

    def test_new_head_clears_stale_labels(self) -> None:
        gh = FakeGitHub()
        gh.labels = {"ci-relay:acked"}
        gh.comments = [bot_notice(sha=OTHER)]
        relay.clear_stale_labels(gh, pr(), SHA, MAPPING, dry_run=False)
        self.assertNotIn("ci-relay:acked", gh.labels)

    def test_pending_new_head_clears_stale_labels(self) -> None:
        gh = FakeGitHub()
        gh.labels = {"ci-relay:acked", "ci-relay:unacked"}
        gh.comments = [bot_notice(sha=OTHER)]
        notice = relay.Notice(
            pr_number=155,
            head_sha=SHA,
            stage="ci",
            status="PENDING",
            reviewer="chatgpt-codex-connector[bot]",
            recipient="chatgpt-codex-connector[bot]",
            body="",
            skip_reason="unit tests still running",
        )
        result = relay.apply_notice(gh, pr(), notice, MAPPING, dry_run=False)
        self.assertIn("skip", result)
        self.assertNotIn("ci-relay:acked", gh.labels)
        self.assertNotIn("ci-relay:unacked", gh.labels)

    def test_ack_without_notice_is_ignored(self) -> None:
        gh = FakeGitHub()
        event = {
            "issue": {"number": 155, "pull_request": {"url": "https://api.github.com/repos/starwolf0007/InkCurl/pulls/155"}},
            "comment": {
                "body": "ack 519aa58 abcd1234",
                "created_at": "2026-12-31T19:30:00Z",
                "user": {"login": "chatgpt-codex-connector[bot]"},
            },
        }
        result = relay.handle_ack_comment(gh, event, MAPPING, dry_run=False)
        self.assertIn("no relay notice", result)
        self.assertEqual(gh.upserts, 0)

    def test_policy_only_change_starts_pending(self) -> None:
        gh = FakeGitHub()
        evidence = relay.evidence_token([run()], "PASSED")
        notice = bot_notice(
            started="2026-12-31T19:20:00Z",
            nonce="v3nonce1",
            policy="v3",
            evidence=evidence,
        )
        gh.comments = [
            notice,
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": "ack 519aa58 v3nonce1",
            },
        ]
        built = relay.build_notice_for_pr(gh, pr(), MAPPING, now=NOW)
        self.assertEqual(built.status, "PASSED")
        self.assertIn("Pickup: Waiting", built.body)
        self.assertNotIn("Pickup verified", built.body)
        self.assertNotEqual(built.generation.nonce, "v3nonce1")
        self.assertIn("|v4|", built.generation.key)

    def test_same_head_new_evidence_starts_pending(self) -> None:
        gh = FakeGitHub()
        old_run = run()
        notice = bot_notice(
            started="2026-12-31T19:20:00Z",
            nonce="run1nonce",
            evidence=relay.evidence_token([old_run], "PASSED"),
        )
        gh.comments = [
            notice,
            {
                "user": {"login": "chatgpt-codex-connector[bot]"},
                "created_at": "2026-12-31T19:30:00Z",
                "body": "ack 519aa58 run1nonce",
            },
        ]
        newer = run(updated="2026-12-31T19:50:00Z")
        newer["id"] = 2
        gh.runs = relay.RunLookup(ok=True, runs=[newer])
        built = relay.build_notice_for_pr(gh, pr(), MAPPING, now=NOW)
        self.assertEqual(built.status, "PASSED")
        self.assertIn("Pickup: Waiting", built.body)
        self.assertNotEqual(built.generation.nonce, "run1nonce")
        self.assertIn("2:", built.generation.key)

    def test_unverified_route_blocks_passed_status(self) -> None:
        gh = FakeGitHub()
        mapping = relay.parse_mapping(
            """
independent_reviewer: starwolf0007
authenticated_ack_login: starwolf0007
policy_version: v4
"""
        )
        built = relay.build_notice_for_pr(gh, pr(), mapping, now=NOW)
        self.assertEqual(built.status, "BLOCKED")
        self.assertIn("UNVERIFIABLE", built.body)
        self.assertNotIn("@starwolf0007", built.body)
        self.assertNotIn("@octocat", built.body)


class FileTests(unittest.TestCase):
    def test_reviewers_file_parses(self) -> None:
        path = Path(__file__).with_name("reviewers.yml")
        mapping = relay.load_mapping(str(path))
        self.assertEqual(mapping.independent_reviewer, "chatgpt-codex-connector[bot]")
        self.assertEqual(mapping.authenticated_ack_login, "chatgpt-codex-connector[bot]")
        self.assertEqual(mapping.pilot_label, "ci-relay")
        self.assertEqual(mapping.policy_version, "v4")
        text = path.read_text(encoding="utf-8")
        self.assertNotIn("fallback_reviewer", text)
        self.assertNotRegex(text, r"(?m)^fallback_reviewer:")
        self.assertNotRegex(text, r"(?m)^independent_reviewer:\s*starwolf0007\s*$")


if __name__ == "__main__":
    unittest.main()
