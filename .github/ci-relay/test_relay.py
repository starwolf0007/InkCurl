#!/usr/bin/env python3
"""Unit tests for the CI relay classifier, reviewer mapping, and ack checks."""

from __future__ import annotations

import os
import sys
import unittest
from datetime import datetime, timedelta, timezone

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import relay  # noqa: E402


NOW = datetime(2026, 12, 31, 20, 0, tzinfo=timezone.utc)
SHA = "fc594ad6e4c73cb8c4abd409829c1fef5f7d0838"


def mapping() -> relay.Mapping:
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "reviewers.yml")
    return relay.load_mapping(path)


class MappingTests(unittest.TestCase):
    def test_default_reviewer_is_codex(self) -> None:
        self.assertEqual(mapping().default, "codex")

    def test_requested_reviewer_wins(self) -> None:
        pr = {
            "requested_reviewers": [{"login": "starwolf0007"}],
            "assignees": [{"login": "someone"}],
            "head": {"ref": "cursor/example"},
        }
        self.assertEqual(relay.resolve_reviewer(pr, mapping()), "starwolf0007")

    def test_assignee_used_when_no_requested_reviewer(self) -> None:
        pr = {
            "requested_reviewers": [],
            "assignees": [{"login": "starwolf0007"}],
            "head": {"ref": "cursor/example"},
        }
        self.assertEqual(relay.resolve_reviewer(pr, mapping()), "starwolf0007")

    def test_branch_prefix_then_default(self) -> None:
        pr = {"requested_reviewers": [], "assignees": [], "head": {"ref": "cursor/ci-relay"}}
        self.assertEqual(relay.resolve_reviewer(pr, mapping()), "codex")
        other = {"requested_reviewers": [], "assignees": [], "head": {"ref": "random/branch"}}
        self.assertEqual(relay.resolve_reviewer(other, mapping()), "codex")


class ClassifyTests(unittest.TestCase):
    def test_failed_lookup_is_unknown(self) -> None:
        status, _, reason = relay.classify_status(
            relay.RunLookup(ok=False, runs=[], error="HTTP 403"),
            head_time=NOW - timedelta(hours=2),
            now=NOW,
            grace_minutes=45,
        )
        self.assertEqual(status, "UNKNOWN")
        self.assertIn("403", reason)

    def test_malformed_empty_is_not_treated_as_passed(self) -> None:
        status, _, _ = relay.classify_status(
            relay.RunLookup(ok=False, runs=[], error="workflow_runs was null"),
            head_time=NOW - timedelta(hours=2),
            now=NOW,
            grace_minutes=45,
        )
        self.assertEqual(status, "UNKNOWN")
        self.assertNotEqual(status, "PASSED")

    def test_zero_runs_after_grace_are_missing(self) -> None:
        status, runs, _ = relay.classify_status(
            relay.RunLookup(ok=True, runs=[]),
            head_time=NOW - timedelta(hours=2),
            now=NOW,
            grace_minutes=45,
        )
        self.assertEqual(status, "MISSING")
        self.assertEqual(runs, [])

    def test_zero_runs_inside_grace_are_skipped(self) -> None:
        status, _, reason = relay.classify_status(
            relay.RunLookup(ok=True, runs=[]),
            head_time=NOW - timedelta(minutes=10),
            now=NOW,
            grace_minutes=45,
        )
        self.assertIsNone(status)
        self.assertIn("grace", reason)

    def test_success_is_passed(self) -> None:
        status, _, _ = relay.classify_status(
            relay.RunLookup(
                ok=True,
                runs=[
                    {
                        "status": "completed",
                        "conclusion": "success",
                        "updated_at": "2026-12-31T16:21:21Z",
                        "head_sha": SHA,
                    }
                ],
            ),
            head_time=NOW - timedelta(hours=2),
            now=NOW,
            grace_minutes=45,
        )
        self.assertEqual(status, "PASSED")

    def test_failure_is_failed(self) -> None:
        status, _, _ = relay.classify_status(
            relay.RunLookup(
                ok=True,
                runs=[
                    {
                        "status": "completed",
                        "conclusion": "failure",
                        "updated_at": "2026-12-31T16:16:06Z",
                    }
                ],
            ),
            head_time=NOW - timedelta(hours=2),
            now=NOW,
            grace_minutes=45,
        )
        self.assertEqual(status, "FAILED")

    def test_in_progress_skips_notice(self) -> None:
        status, _, reason = relay.classify_status(
            relay.RunLookup(ok=True, runs=[{"status": "in_progress", "conclusion": None}]),
            head_time=NOW - timedelta(hours=2),
            now=NOW,
            grace_minutes=45,
        )
        self.assertIsNone(status)
        self.assertIn("still running", reason)

    def test_latest_completed_run_wins(self) -> None:
        status, _, _ = relay.classify_status(
            relay.RunLookup(
                ok=True,
                runs=[
                    {
                        "status": "completed",
                        "conclusion": "failure",
                        "updated_at": "2026-12-31T16:00:00Z",
                    },
                    {
                        "status": "completed",
                        "conclusion": "success",
                        "updated_at": "2026-12-31T16:30:00Z",
                    },
                ],
            ),
            head_time=NOW - timedelta(hours=2),
            now=NOW,
            grace_minutes=45,
        )
        self.assertEqual(status, "PASSED")


class NoticeAndAckTests(unittest.TestCase):
    def test_marker_is_stable_per_pr_sha_stage(self) -> None:
        first = relay.marker(152, SHA, "ci")
        second = relay.marker(152, SHA, "ci")
        other = relay.marker(153, SHA, "ci")
        self.assertEqual(first, second)
        self.assertNotEqual(first, other)
        comment = {"body": first + "\nhello"}
        found = relay.find_marker_comment([comment], 152, SHA, "ci")
        self.assertIs(found, comment)
        self.assertIsNone(relay.find_marker_comment([comment], 153, SHA, "ci"))

    def test_notice_contains_required_fields(self) -> None:
        body = relay.render_notice(
            pr={
                "number": 152,
                "html_url": "https://github.com/starwolf0007/InkCurl/pull/152",
                "head": {"sha": SHA},
            },
            status="PASSED",
            runs=[{"html_url": "https://github.com/starwolf0007/InkCurl/actions/runs/1", "conclusion": "success"}],
            reviewer="codex",
            pickup="pending",
            reason="latest completed run succeeded",
            ack_window_hours=12,
        )
        self.assertIn("https://github.com/starwolf0007/InkCurl/pull/152", body)
        self.assertIn(SHA, body)
        self.assertIn("**PASSED**", body)
        self.assertIn("@codex", body)
        self.assertIn("actions/runs/1", body)
        self.assertIn("Next gate:", body)
        self.assertIn(relay.marker(152, SHA, "ci"), body)

    def test_ack_must_match_current_head(self) -> None:
        self.assertEqual(relay.parse_ack("ack fc594ad"), "fc594ad")
        self.assertTrue(relay.sha_matches("fc594ad", SHA))
        self.assertFalse(relay.sha_matches("deadbee", SHA))
        self.assertIsNone(relay.parse_ack("looks good"))

    def test_only_assigned_reviewer_or_alias_may_ack(self) -> None:
        mapped = mapping()
        self.assertTrue(relay.commenter_may_ack("codex", "codex", mapped))
        self.assertTrue(relay.commenter_may_ack("chatgpt-codex-connector[bot]", "codex", mapped))
        self.assertFalse(relay.commenter_may_ack("starwolf0007", "codex", mapped))

    def test_unacked_after_window(self) -> None:
        pickup = relay.current_pickup(
            [],
            head_sha=SHA,
            reviewer="codex",
            mapping=mapping(),
            notice_comment={"created_at": "2026-12-31T01:00:00Z"},
            now=NOW,
        )
        self.assertEqual(pickup, "unacked")

    def test_ack_from_alias_marks_picked_up(self) -> None:
        pickup = relay.current_pickup(
            [
                {
                    "body": "ack fc594ad",
                    "user": {"login": "chatgpt-codex-connector[bot]"},
                }
            ],
            head_sha=SHA,
            reviewer="codex",
            mapping=mapping(),
            notice_comment={"created_at": "2026-12-31T19:00:00Z"},
            now=NOW,
        )
        self.assertEqual(pickup, "acked")


if __name__ == "__main__":
    unittest.main()
