#!/usr/bin/env python3
"""CI relay pilot for issue #154.

Trusted default-branch notifier. Posts one reviewer notice per opted-in
pull request + head SHA, then verifies an authenticated ack. Stdlib only.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from typing import Any, Callable, Iterable

API = "https://api.github.com"
UNIT_TESTS_WORKFLOW = "unit-tests.yml"
UNIT_TESTS_CHECK_NAMES = {"unit-tests", "Unit Tests"}
RELAY_BOT_LOGIN = "github-actions[bot]"
MARKER_RE = re.compile(
    r"<!--\s*ci-relay\s+pr=(?P<pr>\d+)\s+sha=(?P<sha>[0-9a-f]{40})\s+"
    r"stage=(?P<stage>[a-z]+)(?:\s+reviewer=(?P<reviewer>[^\s]+))?\s*-->"
)
ACK_RE = re.compile(r"^\s*ack\s+([0-9a-f]{7,40})\s*$", re.IGNORECASE)
FAILED_CONCLUSIONS = {
    "failure",
    "timed_out",
    "cancelled",
    "startup_failure",
    "action_required",
}
IN_PROGRESS_STATUSES = {"queued", "in_progress", "waiting", "requested", "pending"}
LABEL_ACKED = "ci-relay:acked"
LABEL_UNACKED = "ci-relay:unacked"
STAGE_CI = "ci"


class LookupError_(Exception):
    """GitHub lookup failed or returned an unusable payload."""


@dataclass
class Mapping:
    independent_reviewer: str = "chatgpt-codex-connector[bot]"
    fallback_reviewer: str = "starwolf0007"
    wake_handle: str = "codex"
    coordinator: str = "Remy"
    pilot_label: str = "ci-relay"
    base_branch: str = "personal-main"
    grace_minutes: int = 45
    ack_window_hours: int = 12


@dataclass
class RunLookup:
    ok: bool
    runs: list[dict[str, Any]]
    error: str | None = None


@dataclass
class CheckLookup:
    ok: bool
    checks: list[dict[str, Any]]
    error: str | None = None


@dataclass
class Notice:
    pr_number: int
    head_sha: str
    stage: str
    status: str
    reviewer: str
    recipient: str
    body: str
    skip_reason: str | None = None


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def parse_time(value: str | None) -> datetime | None:
    if not value:
        return None
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def normalize_login(value: str) -> str:
    return value.strip().lstrip("@")


def mention(login: str) -> str:
    login = normalize_login(login)
    return f"@{login}" if login else login


def parse_mapping(text: str) -> Mapping:
    mapping = Mapping()
    for raw in text.splitlines():
        line = raw.split("#", 1)[0].rstrip()
        if not line.strip() or line.startswith(" ") or ":" not in line:
            continue
        key, value = line.split(":", 1)
        key = key.strip()
        value = value.strip()
        if not value:
            continue
        if key in {
            "independent_reviewer",
            "fallback_reviewer",
            "wake_handle",
            "coordinator",
            "pilot_label",
            "base_branch",
        }:
            setattr(mapping, key, value if key in {"coordinator", "pilot_label", "base_branch"} else normalize_login(value))
        elif key == "grace_minutes":
            mapping.grace_minutes = int(value)
        elif key == "ack_window_hours":
            mapping.ack_window_hours = int(value)
    return mapping


def load_mapping(path: str) -> Mapping:
    with open(path, encoding="utf-8") as handle:
        return parse_mapping(handle.read())


def pr_author(pr: dict[str, Any]) -> str:
    return normalize_login(((pr.get("user") or {}).get("login")) or "")


def resolve_independent_reviewer(pr: dict[str, Any], mapping: Mapping) -> str | None:
    author = pr_author(pr).lower()
    for item in pr.get("requested_reviewers") or []:
        login = item.get("login") if isinstance(item, dict) else item
        if login and normalize_login(str(login)).lower() != author:
            return normalize_login(str(login))
    for candidate in (mapping.independent_reviewer, mapping.fallback_reviewer):
        if candidate and candidate.lower() != author:
            return candidate
    return None


def recipient_for(status: str, pr: dict[str, Any], mapping: Mapping) -> str:
    if status == "FAILED":
        return pr_author(pr) or mapping.coordinator
    if status in {"MISSING", "UNKNOWN"}:
        return mapping.coordinator
    return resolve_independent_reviewer(pr, mapping) or mapping.coordinator


def in_pilot_scope(pr: dict[str, Any], mapping: Mapping) -> bool:
    base = ((pr.get("base") or {}).get("ref")) or ""
    if base != mapping.base_branch:
        return False
    labels = pr.get("labels") or []
    names = {
        (label.get("name") if isinstance(label, dict) else str(label))
        for label in labels
    }
    return mapping.pilot_label in names


def marker(pr_number: int, sha: str, reviewer: str, stage: str = STAGE_CI) -> str:
    return (
        f"<!-- ci-relay pr={pr_number} sha={sha} stage={stage} "
        f"reviewer={normalize_login(reviewer)} -->"
    )


def is_relay_owned(comment: dict[str, Any]) -> bool:
    login = ((comment.get("user") or {}).get("login")) or ""
    return login == RELAY_BOT_LOGIN


def find_marker_comments(
    comments: Iterable[dict[str, Any]], pr_number: int, sha: str, stage: str = STAGE_CI
) -> list[dict[str, Any]]:
    found: list[dict[str, Any]] = []
    for comment in comments:
        if not is_relay_owned(comment):
            continue
        match = MARKER_RE.search(comment.get("body") or "")
        if (
            match
            and int(match.group("pr")) == pr_number
            and match.group("sha") == sha
            and match.group("stage") == stage
        ):
            found.append(comment)
    found.sort(key=lambda item: item.get("created_at") or "")
    return found


def find_marker_comment(
    comments: Iterable[dict[str, Any]], pr_number: int, sha: str, stage: str = STAGE_CI
) -> dict[str, Any] | None:
    found = find_marker_comments(comments, pr_number, sha, stage)
    return found[0] if found else None


def marker_reviewer(comment: dict[str, Any] | None) -> str | None:
    if not comment:
        return None
    match = MARKER_RE.search(comment.get("body") or "")
    return match.group("reviewer") if match else None


def classify_status(
    lookup: RunLookup,
    checks: CheckLookup,
    *,
    head_time: datetime | None,
    now: datetime,
    grace_minutes: int,
    expected_head: str,
) -> tuple[str | None, list[dict[str, Any]], str]:
    if not lookup.ok:
        return "UNKNOWN", [], lookup.error or "run lookup failed"
    runs = lookup.runs
    if any((run.get("status") in IN_PROGRESS_STATUSES) for run in runs):
        return None, runs, "unit tests still running"
    completed = [run for run in runs if run.get("status") == "completed"]
    if completed:
        latest = max(
            completed,
            key=lambda run: parse_time(run.get("updated_at") or run.get("created_at"))
            or datetime.min.replace(tzinfo=timezone.utc),
        )
        tested = latest.get("head_sha")
        if tested and tested != expected_head:
            return "UNKNOWN", completed, f"run head_sha {tested} does not match PR head {expected_head}"
        conclusion = latest.get("conclusion")
        event = latest.get("event") or "unknown"
        if conclusion == "success":
            return (
                "PASSED",
                completed,
                f"latest completed run succeeded (event={event}; PR head {expected_head})",
            )
        if conclusion in FAILED_CONCLUSIONS:
            return "FAILED", completed, f"latest completed run concluded {conclusion}"
        return "UNKNOWN", completed, f"latest completed run concluded {conclusion!r}"
    if runs:
        return "UNKNOWN", runs, "runs were returned but none were completed"

    # Successful empty run lookup can be incomplete. Reconcile with check-runs.
    if not checks.ok:
        return "UNKNOWN", [], checks.error or "empty run lookup and check-run reconcile failed"
    unit_checks = [
        check
        for check in checks.checks
        if (check.get("name") in UNIT_TESTS_CHECK_NAMES)
        or ((check.get("app") or {}).get("slug") == "github-actions" and "unit" in (check.get("name") or "").lower())
    ]
    if any((check.get("status") in IN_PROGRESS_STATUSES) for check in unit_checks):
        return None, [], "unit tests check still running"
    if unit_checks:
        return "UNKNOWN", [], "check-runs exist but the workflow run lookup was empty"
    if head_time is None:
        return "UNKNOWN", [], "no runs, no checks, and head timestamp missing"
    if now - head_time < timedelta(minutes=grace_minutes):
        return None, [], "inside grace window with no run yet"
    return "MISSING", [], "no Unit Tests run or check for this head after the grace period"


def next_gate(status: str, pickup: str, recipient: str, coordinator: str) -> str:
    if status == "FAILED":
        return f"Do not treat this head as verified. Implementer {mention(recipient) if recipient else recipient} should fix and push a new head."
    if status == "MISSING":
        return f"This head has no Unit Tests run. Missing check is not a pass. Coordinator {coordinator} should reconcile; do not rerun blindly."
    if status == "UNKNOWN":
        return f"Evidence is incomplete. Status is UNKNOWN, not passed. Coordinator {coordinator} should reconcile from the run URL or event."
    if pickup == "acked":
        return "Authenticated reviewer pickup matched this head and assignment. Independent review can proceed."
    if pickup == "unacked":
        return f"No authenticated ack within the pickup window. Coordinator {coordinator} should chase or reassign."
    return f"Independent reviewer should comment `ack <short-sha>` for this head, then review."


def render_notice(
    *,
    pr: dict[str, Any],
    status: str,
    runs: list[dict[str, Any]],
    reviewer: str,
    recipient: str,
    pickup: str,
    reason: str,
    mapping: Mapping,
) -> str:
    sha = pr["head"]["sha"]
    base_sha = ((pr.get("base") or {}).get("sha")) or "unknown"
    pr_number = pr["number"]
    run_lines = []
    for run in runs:
        url = run.get("html_url") or run.get("url") or ""
        conclusion = run.get("conclusion") or run.get("status") or "unknown"
        event = run.get("event") or "unknown"
        run_head = run.get("head_sha") or "unknown"
        run_lines.append(f"- {url} ({conclusion}; event={event}; run head_sha={run_head})")
    if not run_lines:
        run_lines.append("- none reconciled for this exact head SHA")
    pickup_line = {
        "pending": f"Waiting for authenticated `{reviewer}` to comment `ack {sha[:7]}` after this notice.",
        "acked": "Pickup verified: authenticated reviewer, current head, current assignment, after the notice.",
        "unacked": f"No authenticated ack within {mapping.ack_window_hours}h.",
        "n/a": "Pickup is not requested until Unit Tests pass on this head.",
    }[pickup]
    wake = ""
    if mapping.wake_handle and reviewer == mapping.independent_reviewer:
        wake = (
            f"- Wake mention: {mention(mapping.wake_handle)} "
            "(mention is not proof of receipt; ack must come from the authenticated login above)"
        )
    lines = [
        marker(pr_number, sha, reviewer, STAGE_CI),
        f"**CI relay** for {pr.get('html_url')}",
        "",
        f"- PR head SHA: `{sha}`",
        f"- Base SHA: `{base_sha}`",
        f"- Status: **{status}**",
        f"- Route: {recipient}",
        f"- Independent reviewer login: `{reviewer}`",
        f"- Pickup: {pickup_line}",
        f"- Next gate: {next_gate(status, pickup, recipient, mapping.coordinator)}",
        f"- Detail: {reason}",
        "- Unit Tests runs:",
        *run_lines,
        "",
        f"Ack with a PR comment exactly like `ack {sha[:7]}`. A stale SHA, earlier ack, or different login is ignored.",
    ]
    if wake:
        lines.insert(8, wake)
    return "\n".join(lines)


def parse_ack(body: str) -> str | None:
    match = ACK_RE.match(body or "")
    return match.group(1).lower() if match else None


def sha_matches(ack_sha: str, head_sha: str) -> bool:
    ack_sha = ack_sha.lower()
    head_sha = head_sha.lower()
    return len(ack_sha) >= 7 and head_sha.startswith(ack_sha)


def commenter_may_ack(commenter: str, reviewer: str) -> bool:
    return normalize_login(commenter).lower() == normalize_login(reviewer).lower()


def notice_created_at(comment: dict[str, Any] | None) -> datetime | None:
    if not comment:
        return None
    return parse_time(comment.get("created_at"))


class GitHub:
    def __init__(self, token: str, repo: str, opener: Callable[..., Any] | None = None):
        self.token = token
        self.repo = repo
        self.opener = opener or urllib.request.urlopen

    def request(
        self,
        method: str,
        path: str,
        payload: dict[str, Any] | None = None,
        query: dict[str, str] | None = None,
    ) -> Any:
        url = path if path.startswith("http") else f"{API}{path}"
        if query:
            url += "?" + urllib.parse.urlencode(query)
        data = None if payload is None else json.dumps(payload).encode("utf-8")
        headers = {
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "inkcurl-ci-relay",
        }
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with self.opener(req) as response:
                raw = response.read()
                if not raw:
                    return None
                return json.loads(raw.decode("utf-8"))
        except urllib.error.HTTPError as exc:
            body = exc.read().decode("utf-8", errors="replace")
            raise LookupError_(f"{method} {path} failed: HTTP {exc.code} {body}") from exc
        except urllib.error.URLError as exc:
            raise LookupError_(f"{method} {path} failed: {exc}") from exc

    def paginate(self, path: str, query: dict[str, str] | None = None) -> list[Any]:
        items: list[Any] = []
        page = 1
        while True:
            q = dict(query or {})
            q["per_page"] = "100"
            q["page"] = str(page)
            chunk = self.request("GET", path, query=q)
            if isinstance(chunk, dict) and "check_runs" in chunk:
                runs = chunk.get("check_runs") or []
                items.extend(runs)
                if len(runs) < 100:
                    return items
                page += 1
                continue
            if not isinstance(chunk, list):
                raise LookupError_(f"GET {path} returned a non-list payload")
            items.extend(chunk)
            if len(chunk) < 100:
                return items
            page += 1

    def get_pr(self, number: int) -> dict[str, Any]:
        pr = self.request("GET", f"/repos/{self.repo}/pulls/{number}")
        if not isinstance(pr, dict) or "head" not in pr:
            raise LookupError_(f"PR #{number} payload was empty or invalid")
        return pr

    def list_open_prs(self) -> list[dict[str, Any]]:
        return self.paginate(f"/repos/{self.repo}/pulls", {"state": "open"})

    def list_comments(self, number: int) -> list[dict[str, Any]]:
        return self.paginate(f"/repos/{self.repo}/issues/{number}/comments")

    def lookup_runs(self, sha: str) -> RunLookup:
        try:
            payload = self.request(
                "GET",
                f"/repos/{self.repo}/actions/workflows/{UNIT_TESTS_WORKFLOW}/runs",
                query={"head_sha": sha, "per_page": "50"},
            )
        except LookupError_ as exc:
            return RunLookup(ok=False, runs=[], error=str(exc))
        if not isinstance(payload, dict) or "workflow_runs" not in payload:
            return RunLookup(ok=False, runs=[], error="run lookup payload missing workflow_runs")
        runs = payload.get("workflow_runs")
        if not isinstance(runs, list):
            return RunLookup(ok=False, runs=[], error="workflow_runs was not a list")
        exact = [run for run in runs if run.get("head_sha") == sha]
        return RunLookup(ok=True, runs=exact)

    def lookup_checks(self, sha: str) -> CheckLookup:
        try:
            checks = self.paginate(f"/repos/{self.repo}/commits/{sha}/check-runs")
        except LookupError_ as exc:
            return CheckLookup(ok=False, checks=[], error=str(exc))
        return CheckLookup(ok=True, checks=checks)

    def upsert_comment(self, number: int, body: str, existing: dict[str, Any] | None) -> dict[str, Any]:
        if existing:
            if not is_relay_owned(existing):
                raise LookupError_("refusing to update a comment the relay does not own")
            if (existing.get("body") or "") == body:
                return existing
            return self.request(
                "PATCH",
                f"/repos/{self.repo}/issues/comments/{existing['id']}",
                {"body": body},
            )
        return self.request(
            "POST",
            f"/repos/{self.repo}/issues/{number}/comments",
            {"body": body},
        )

    def delete_comment(self, comment: dict[str, Any]) -> None:
        if not is_relay_owned(comment):
            return
        self.request("DELETE", f"/repos/{self.repo}/issues/comments/{comment['id']}")

    def ensure_label(self, name: str, color: str, description: str) -> None:
        try:
            self.request("GET", f"/repos/{self.repo}/labels/{urllib.parse.quote(name)}")
        except LookupError_:
            try:
                self.request(
                    "POST",
                    f"/repos/{self.repo}/labels",
                    {"name": name, "color": color, "description": description},
                )
            except LookupError_:
                pass

    def add_label(self, number: int, name: str) -> None:
        self.request(
            "POST",
            f"/repos/{self.repo}/issues/{number}/labels",
            {"labels": [name]},
        )

    def remove_label(self, number: int, name: str) -> None:
        try:
            self.request(
                "DELETE",
                f"/repos/{self.repo}/issues/{number}/labels/{urllib.parse.quote(name)}",
            )
        except LookupError_:
            pass


def head_timestamp(gh: GitHub, pr: dict[str, Any]) -> datetime | None:
    sha = pr["head"]["sha"]
    try:
        commit = gh.request("GET", f"/repos/{gh.repo}/commits/{sha}")
        stamp = ((commit or {}).get("commit") or {}).get("committer", {}).get("date")
        parsed = parse_time(stamp)
        if parsed:
            return parsed
    except LookupError_:
        pass
    return parse_time(pr.get("updated_at") or pr.get("created_at"))


def current_pickup(
    comments: list[dict[str, Any]],
    *,
    head_sha: str,
    reviewer: str,
    notice_comment: dict[str, Any] | None,
    now: datetime,
    ack_window_hours: int,
    status: str,
) -> str:
    if status != "PASSED":
        return "n/a"
    notice_time = notice_created_at(notice_comment)
    assigned = marker_reviewer(notice_comment) or reviewer
    if assigned.lower() != reviewer.lower():
        return "pending"
    if notice_time is None:
        return "pending"
    for comment in comments:
        ack = parse_ack(comment.get("body") or "")
        if not ack or not sha_matches(ack, head_sha):
            continue
        created = parse_time(comment.get("created_at"))
        if created is None or created <= notice_time:
            continue
        login = ((comment.get("user") or {}).get("login")) or ""
        if commenter_may_ack(login, reviewer):
            return "acked"
    if now - notice_time >= timedelta(hours=ack_window_hours):
        return "unacked"
    return "pending"


def build_notice_for_pr(
    gh: GitHub,
    pr: dict[str, Any],
    mapping: Mapping,
    now: datetime | None = None,
) -> Notice:
    now = now or utcnow()
    sha = pr["head"]["sha"]
    reviewer = resolve_independent_reviewer(pr, mapping) or mapping.coordinator
    lookup = gh.lookup_runs(sha)
    checks = gh.lookup_checks(sha) if lookup.ok and not lookup.runs else CheckLookup(ok=True, checks=[])
    status, runs, reason = classify_status(
        lookup,
        checks,
        head_time=head_timestamp(gh, pr),
        now=now,
        grace_minutes=mapping.grace_minutes,
        expected_head=sha,
    )
    recipient = recipient_for(status or "UNKNOWN", pr, mapping)
    if status is None:
        return Notice(
            pr_number=pr["number"],
            head_sha=sha,
            stage=STAGE_CI,
            status="PENDING",
            reviewer=reviewer,
            recipient=recipient,
            body="",
            skip_reason=reason,
        )
    comments = gh.list_comments(pr["number"])
    existing = find_marker_comment(comments, pr["number"], sha, STAGE_CI)
    pickup = current_pickup(
        comments,
        head_sha=sha,
        reviewer=reviewer,
        notice_comment=existing,
        now=now,
        ack_window_hours=mapping.ack_window_hours,
        status=status,
    )
    body = render_notice(
        pr=pr,
        status=status,
        runs=runs,
        reviewer=reviewer,
        recipient=recipient,
        pickup=pickup,
        reason=reason,
        mapping=mapping,
    )
    return Notice(
        pr_number=pr["number"],
        head_sha=sha,
        stage=STAGE_CI,
        status=status,
        reviewer=reviewer,
        recipient=recipient,
        body=body,
    )


def reconcile_duplicates(gh: GitHub, pr_number: int, sha: str, dry_run: bool) -> dict[str, Any] | None:
    comments = gh.list_comments(pr_number)
    owned = find_marker_comments(comments, pr_number, sha, STAGE_CI)
    if not owned:
        return None
    keeper = owned[0]
    for extra in owned[1:]:
        if not dry_run:
            gh.delete_comment(extra)
    return keeper


def clear_stale_labels(gh: GitHub, pr: dict[str, Any], sha: str, dry_run: bool) -> None:
    if dry_run:
        return
    comments = gh.list_comments(pr["number"])
    current = find_marker_comment(comments, pr["number"], sha, STAGE_CI)
    if current:
        return
    gh.remove_label(pr["number"], LABEL_ACKED)
    gh.remove_label(pr["number"], LABEL_UNACKED)


def apply_notice(gh: GitHub, pr: dict[str, Any], notice: Notice, mapping: Mapping, dry_run: bool) -> str:
    if notice.skip_reason:
        return f"PR #{notice.pr_number} {notice.head_sha}: skip ({notice.skip_reason})"
    fresh = pr if dry_run else gh.get_pr(pr["number"])
    fresh_sha = fresh["head"]["sha"]
    if fresh_sha != notice.head_sha:
        return f"PR #{notice.pr_number}: head changed from {notice.head_sha} to {fresh_sha}; skip publish"
    if not dry_run:
        clear_stale_labels(gh, fresh, fresh_sha, dry_run=False)
        existing = reconcile_duplicates(gh, fresh["number"], fresh_sha, dry_run=False)
    else:
        existing = None
    pickup = "pending"
    if "Pickup verified" in notice.body:
        pickup = "acked"
    elif "No authenticated ack" in notice.body:
        pickup = "unacked"
    elif "Pickup is not requested" in notice.body:
        pickup = "n/a"
    action = "update" if existing else "create"
    summary = (
        f"PR #{notice.pr_number} {notice.head_sha} status={notice.status} "
        f"reviewer={notice.reviewer} pickup={pickup} action={action}"
    )
    if dry_run:
        print(notice.body)
        print("---")
        return "DRY-RUN " + summary
    gh.upsert_comment(fresh["number"], notice.body, existing)
    if pickup == "acked":
        gh.ensure_label(LABEL_ACKED, "0e8a16", "CI relay reviewer pickup verified")
        gh.add_label(fresh["number"], LABEL_ACKED)
        gh.remove_label(fresh["number"], LABEL_UNACKED)
    elif pickup == "unacked":
        gh.ensure_label(LABEL_UNACKED, "d93f0b", "CI relay reviewer did not ack in time")
        gh.add_label(fresh["number"], LABEL_UNACKED)
        gh.remove_label(fresh["number"], LABEL_ACKED)
    else:
        gh.remove_label(fresh["number"], LABEL_ACKED)
        gh.remove_label(fresh["number"], LABEL_UNACKED)
    return summary


def scoped_prs(gh: GitHub, mapping: Mapping) -> list[dict[str, Any]]:
    scoped = []
    for pr in gh.list_open_prs():
        full = gh.get_pr(int(pr["number"]))
        if in_pilot_scope(full, mapping):
            scoped.append(full)
    return scoped


def prs_for_sha(gh: GitHub, sha: str, mapping: Mapping, hinted: list[dict[str, Any]] | None = None) -> list[dict[str, Any]]:
    found: dict[int, dict[str, Any]] = {}
    for item in hinted or []:
        number = item.get("number")
        if number:
            found[int(number)] = gh.get_pr(int(number))
    if not found:
        for pr in gh.list_open_prs():
            if ((pr.get("head") or {}).get("sha")) == sha:
                found[int(pr["number"])] = gh.get_pr(int(pr["number"]))
    return [
        pr
        for pr in found.values()
        if pr.get("state") == "open" and in_pilot_scope(pr, mapping) and pr["head"]["sha"] == sha
    ]


def process_pr_number(gh: GitHub, number: int, mapping: Mapping, dry_run: bool) -> str:
    pr = gh.get_pr(number)
    if pr.get("state") != "open":
        return f"PR #{number}: skip (not open)"
    if not in_pilot_scope(pr, mapping):
        return f"PR #{number}: skip (not opted in, or base is not {mapping.base_branch})"
    notice = build_notice_for_pr(gh, pr, mapping)
    return apply_notice(gh, pr, notice, mapping, dry_run)


def handle_ack_comment(gh: GitHub, event: dict[str, Any], mapping: Mapping, dry_run: bool) -> str:
    issue = event.get("issue") or {}
    if "pull_request" not in issue:
        return "skip (comment is not on a pull request)"
    comment = event.get("comment") or {}
    ack = parse_ack(comment.get("body") or "")
    if not ack:
        return "skip (comment is not an ack)"
    pr = gh.get_pr(int(issue["number"]))
    if not in_pilot_scope(pr, mapping):
        return f"PR #{pr['number']}: skip (not in pilot scope)"
    head_sha = pr["head"]["sha"]
    if not sha_matches(ack, head_sha):
        return f"PR #{pr['number']}: ack {ack} does not match current head {head_sha}"
    reviewer = resolve_independent_reviewer(pr, mapping)
    login = ((comment.get("user") or {}).get("login")) or ""
    if not reviewer or not commenter_may_ack(login, reviewer):
        return (
            f"PR #{pr['number']}: ack from {login or 'unknown'} is not the authenticated "
            f"independent reviewer {reviewer or 'unassigned'}"
        )
    comments = gh.list_comments(pr["number"])
    notice_comment = find_marker_comment(comments, pr["number"], head_sha, STAGE_CI)
    if not notice_comment:
        return f"PR #{pr['number']}: ack ignored because no relay notice exists yet"
    notice_time = notice_created_at(notice_comment)
    ack_time = parse_time(comment.get("created_at"))
    if notice_time and ack_time and ack_time <= notice_time:
        return f"PR #{pr['number']}: ack ignored because it predates the notice"
    if (marker_reviewer(notice_comment) or "").lower() != reviewer.lower():
        return f"PR #{pr['number']}: ack ignored because reviewer assignment changed"
    notice = build_notice_for_pr(gh, pr, mapping)
    return apply_notice(gh, pr, notice, mapping, dry_run)


def load_event() -> tuple[str, dict[str, Any]]:
    name = os.environ.get("GITHUB_EVENT_NAME", "")
    path = os.environ.get("GITHUB_EVENT_PATH", "")
    if not path:
        return name, {}
    with open(path, encoding="utf-8") as handle:
        return name, json.load(handle)


def repo_from_env() -> str:
    return os.environ.get("GITHUB_REPOSITORY", "starwolf0007/InkCurl")


def mapping_path() -> str:
    here = os.path.dirname(os.path.abspath(__file__))
    return os.path.join(here, "reviewers.yml")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="InkCurl CI relay")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--repo", default=repo_from_env())
    parser.add_argument("--pr", type=int, default=0)
    parser.add_argument("--all-open", action="store_true")
    parser.add_argument("--mapping", default=mapping_path())
    args = parser.parse_args(argv)

    dry_run = args.dry_run or os.environ.get("CI_RELAY_DRY_RUN") == "1"
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN") or ""
    mapping = load_mapping(args.mapping)
    gh = GitHub(token=token, repo=args.repo)
    event_name, event = load_event()
    env_pr = os.environ.get("CI_RELAY_PR_NUMBER") or ""
    pr_number = args.pr or (int(env_pr) if env_pr.strip().isdigit() else 0)

    results: list[str] = []
    try:
        if args.all_open or args.pr or (dry_run and event_name in {"", "workflow_dispatch"} and not event):
            if pr_number:
                targets = [gh.get_pr(pr_number)]
            elif args.all_open:
                targets = [gh.get_pr(int(pr["number"])) for pr in gh.list_open_prs()]
            else:
                targets = scoped_prs(gh, mapping)
            for pr in targets:
                notice = build_notice_for_pr(gh, pr, mapping)
                results.append(apply_notice(gh, pr, notice, mapping, dry_run=True))
        elif event_name == "issue_comment":
            results.append(handle_ack_comment(gh, event, mapping, dry_run))
        elif event_name == "workflow_run":
            run = event.get("workflow_run") or {}
            sha = run.get("head_sha")
            if not sha:
                results.append("UNKNOWN: workflow_run payload had no head_sha")
            else:
                prs = prs_for_sha(gh, sha, mapping, run.get("pull_requests") or [])
                if not prs:
                    results.append(f"no opted-in open PR for head {sha}")
                for pr in prs:
                    notice = build_notice_for_pr(gh, pr, mapping)
                    results.append(apply_notice(gh, pr, notice, mapping, dry_run))
        elif event_name in {"schedule", "workflow_dispatch"} or pr_number:
            if pr_number:
                results.append(process_pr_number(gh, pr_number, mapping, dry_run))
            else:
                for pr in scoped_prs(gh, mapping):
                    notice = build_notice_for_pr(gh, pr, mapping)
                    results.append(apply_notice(gh, pr, notice, mapping, dry_run))
        elif event_name == "pull_request":
            results.append("skip (pull_request is read-only validation; trusted relay does not run here)")
        else:
            parser.error("no event or --pr/--all-open target")
    except LookupError_ as exc:
        print(f"UNKNOWN: {exc}", file=sys.stderr)
        return 1

    for line in results:
        print(line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
