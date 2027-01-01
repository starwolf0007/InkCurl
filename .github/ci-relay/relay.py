#!/usr/bin/env python3
"""CI relay pilot for issue #154.

Trusted default-branch notifier. Posts one reviewer notice per opted-in
pull request + head SHA, then verifies an authenticated pickup. Stdlib only.
"""

from __future__ import annotations

import argparse
import io
import json
import os
import re
import secrets
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from typing import Any, Callable, Iterable

API = "https://api.github.com"
UNIT_TESTS_WORKFLOW = "unit-tests.yml"
UNIT_TESTS_CHECK_NAMES = {"unit-tests", "Unit Tests"}
RELAY_BOT_LOGIN = "github-actions[bot]"
TESTED_REVISION_NAME = "tested-revision.txt"
SHA_RE = re.compile(r"^[0-9a-f]{40}$")
MARKER_RE = re.compile(
    r"<!--\s*ci-relay\s+pr=(?P<pr>\d+)\s+sha=(?P<sha>[0-9a-f]{40})\s+"
    r"stage=(?P<stage>[a-z]+)"
    r"(?:\s+reviewer=(?P<reviewer>[^\s]+))?"
    r"(?:\s+status=(?P<status>[A-Z]+))?"
    r"(?:\s+gen=(?P<gen>[^\s]+))?"
    r"(?:\s+nonce=(?P<nonce>[0-9A-Za-z]+))?"
    r"(?:\s+started=(?P<started>[^\s]+))?"
    r"\s*-->"
)
ACK_RE = re.compile(
    r"^\s*ack\s+([0-9a-f]{7,40})\s+([0-9A-Za-z]+)\s*$",
    re.IGNORECASE,
)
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
POLICY_VERSION = "v4"
# Agent display names, not GitHub logins, email addresses, or wake handles.
# Explicitly exclude the independent reviewer (Codex).
FAILURE_OWNERS = frozenset({"Lemmy", "Eden", "Antigravity", "Cursor", "Gemini", "Claude", "Grok"})
FAILURE_OWNER_KEY = re.compile(r"^failure_owner_pr_([1-9][0-9]{0,9})$")
MAX_REVISION_BYTES = 128
MAX_ARTIFACT_BYTES = 20 * 1024 * 1024


class LookupError_(Exception):
    """GitHub lookup failed or returned an unusable payload."""


@dataclass
class Mapping:
    independent_reviewer: str = "chatgpt-codex-connector[bot]"
    authenticated_ack_login: str = "chatgpt-codex-connector[bot]"
    wake_handle: str = "codex"
    coordinator: str = "Remy"
    pilot_label: str = "ci-relay"
    base_branch: str = "personal-main"
    grace_minutes: int = 45
    ack_window_hours: int = 12
    policy_version: str = POLICY_VERSION
    # Number -> assigned agent; None signals an ambiguous or invalid entry.
    failure_owners: dict[int, str | None] = field(default_factory=dict)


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
class Generation:
    key: str
    nonce: str
    started: str
    reviewer: str
    status: str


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
    generation: Generation | None = None


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def parse_time(value: str | None) -> datetime | None:
    if not value:
        return None
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def isoformat(value: datetime) -> str:
    return value.astimezone(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def normalize_login(value: str) -> str:
    return value.strip().lstrip("@")


def mention(login: str, mapping: Mapping | None = None) -> str:
    login = normalize_login(login)
    if not login or login in {"Remy", "UNVERIFIABLE", "BLOCKED"}:
        return login
    if mapping is not None:
        verified = (mapping.authenticated_ack_login or "").lower()
        if login.lower() != verified:
            return login
    return f"@{login}"


def parse_mapping(text: str) -> Mapping:
    mapping = Mapping()
    for raw in text.splitlines():
        line = raw.split("#", 1)[0].rstrip()
        if not line.strip() or line.startswith(" ") or ":" not in line:
            continue
        key, value = line.split(":", 1)
        key = key.strip()
        value = value.strip()
        owner_key = FAILURE_OWNER_KEY.fullmatch(key)
        if owner_key:
            number = int(owner_key.group(1))
            # A duplicate, including an empty or contradictory assignment, is
            # ambiguous. Never select the last writer or an arbitrary address.
            if number in mapping.failure_owners or value not in FAILURE_OWNERS:
                mapping.failure_owners[number] = None
            else:
                mapping.failure_owners[number] = value
            continue
        if not value:
            continue
        if key in {
            "independent_reviewer",
            "authenticated_ack_login",
            "wake_handle",
            "coordinator",
            "pilot_label",
            "base_branch",
            "policy_version",
        }:
            setattr(
                mapping,
                key,
                value
                if key in {"coordinator", "pilot_label", "base_branch", "policy_version"}
                else normalize_login(value),
            )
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


def verified_route_logins(mapping: Mapping) -> set[str]:
    logins = set()
    if mapping.independent_reviewer:
        logins.add(mapping.independent_reviewer.lower())
    if mapping.authenticated_ack_login:
        logins.add(mapping.authenticated_ack_login.lower())
    return logins


def resolve_independent_reviewer(pr: dict[str, Any], mapping: Mapping) -> str | None:
    author = pr_author(pr).lower()
    verified = verified_route_logins(mapping)
    for item in pr.get("requested_reviewers") or []:
        login = item.get("login") if isinstance(item, dict) else item
        if not login:
            continue
        normalized = normalize_login(str(login))
        if normalized.lower() != author and normalized.lower() in verified:
            return mapping.independent_reviewer
    candidate = mapping.independent_reviewer
    if candidate and candidate.lower() != author and candidate.lower() in verified:
        return candidate
    return None


def authenticated_login_for(reviewer: str | None, mapping: Mapping) -> str | None:
    if not reviewer:
        return None
    reviewer = normalize_login(reviewer)
    configured = normalize_login(mapping.authenticated_ack_login or "")
    if not configured:
        return None
    blocked = {
        mapping.wake_handle.lower(),
        "codex",
        mapping.coordinator.lower(),
        "starwolf0007",
        "remy",
    }
    if configured.lower() in blocked:
        return None
    if reviewer.lower() not in verified_route_logins(mapping):
        return None
    if reviewer.lower() in blocked:
        return None
    return configured


def failure_owner_for(pr: dict[str, Any], mapping: Mapping) -> str | None:
    # Only the reviewed default-branch mapping is trusted. The PR body,
    # branches, author and assignees may all be shared or attacker-controlled.
    number = pr.get("number")
    if type(number) is not int:
        return None
    owner = mapping.failure_owners.get(number)
    return owner if owner in FAILURE_OWNERS else None


def recipient_for(status: str, pr: dict[str, Any], mapping: Mapping) -> str:
    if status == "FAILED":
        return failure_owner_for(pr, mapping) or mapping.coordinator
    if status in {"MISSING", "UNKNOWN", "BLOCKED"}:
        return mapping.coordinator
    reviewer = resolve_independent_reviewer(pr, mapping)
    if reviewer and authenticated_login_for(reviewer, mapping):
        return reviewer
    return "BLOCKED"


def in_pilot_scope(pr: dict[str, Any], mapping: Mapping) -> bool:
    if pr.get("state") not in {None, "open"}:
        return False
    base = ((pr.get("base") or {}).get("ref")) or ""
    if base != mapping.base_branch:
        return False
    labels = pr.get("labels") or []
    names = {
        (label.get("name") if isinstance(label, dict) else str(label))
        for label in labels
    }
    return mapping.pilot_label in names


def evidence_token(runs: list[dict[str, Any]], status: str) -> str:
    if not runs:
        return "none"
    latest = max(
        runs,
        key=lambda run: parse_time(run.get("updated_at") or run.get("created_at"))
        or datetime.min.replace(tzinfo=timezone.utc),
    )
    run_id = latest.get("id") or "norun"
    tested = latest.get("tested_sha") or "unknown"
    return f"{run_id}:{tested}:{status}"


def generation_key(reviewer: str, status: str, policy: str, evidence: str = "none") -> str:
    return f"{normalize_login(reviewer) or 'none'}|{status}|{policy}|{evidence}"


def parse_marker(body: str) -> dict[str, str] | None:
    match = MARKER_RE.search(body or "")
    if not match:
        return None
    return {key: value for key, value in match.groupdict().items() if value}


def marker(
    pr_number: int,
    sha: str,
    reviewer: str,
    stage: str = STAGE_CI,
    *,
    status: str = "",
    generation: Generation | None = None,
) -> str:
    parts = [
        f"ci-relay pr={pr_number} sha={sha} stage={stage}",
        f"reviewer={normalize_login(reviewer) or 'none'}",
    ]
    if status:
        parts.append(f"status={status}")
    if generation:
        parts.append(f"gen={generation.key}")
        parts.append(f"nonce={generation.nonce}")
        parts.append(f"started={generation.started}")
    return "<!-- " + " ".join(parts) + " -->"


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
        parsed = parse_marker(comment.get("body") or "")
        if (
            parsed
            and int(parsed["pr"]) == pr_number
            and parsed["sha"] == sha
            and parsed["stage"] == stage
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
    parsed = parse_marker(comment.get("body") or "")
    return parsed.get("reviewer") if parsed else None


def marker_generation(comment: dict[str, Any] | None) -> Generation | None:
    if not comment:
        return None
    parsed = parse_marker(comment.get("body") or "")
    if not parsed or not parsed.get("gen") or not parsed.get("nonce") or not parsed.get("started"):
        return None
    return Generation(
        key=parsed["gen"],
        nonce=parsed["nonce"],
        started=parsed["started"],
        reviewer=parsed.get("reviewer") or "",
        status=parsed.get("status") or "",
    )


def resolve_generation(
    existing: dict[str, Any] | None,
    *,
    reviewer: str,
    status: str,
    policy: str,
    now: datetime,
    evidence: str = "none",
) -> Generation:
    key = generation_key(reviewer, status, policy, evidence)
    current = marker_generation(existing)
    if current and current.key == key:
        return current
    return Generation(
        key=key,
        nonce=secrets.token_hex(8),
        started=isoformat(now),
        reviewer=normalize_login(reviewer),
        status=status,
    )


def parse_tested_revision(raw: bytes) -> str | None:
    if not raw or len(raw) > MAX_REVISION_BYTES:
        return None
    try:
        text = raw.decode("ascii")
    except UnicodeDecodeError:
        return None
    line = text.strip().splitlines()[0].strip().lower() if text.strip() else ""
    return line if SHA_RE.match(line) else None


def extract_tested_revision_from_zip(blob: bytes) -> str | None:
    if not blob or len(blob) > MAX_ARTIFACT_BYTES:
        return None
    try:
        with zipfile.ZipFile(io.BytesIO(blob)) as archive:
            names = [
                name
                for name in archive.namelist()
                if name.replace("\\", "/").rstrip("/").endswith(TESTED_REVISION_NAME)
                and ".." not in name
            ]
            if len(names) != 1:
                return None
            info = archive.getinfo(names[0])
            if info.file_size > MAX_REVISION_BYTES:
                return None
            return parse_tested_revision(archive.read(names[0]))
    except (zipfile.BadZipFile, RuntimeError, KeyError):
        return None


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
        tested = (latest.get("tested_sha") or "").lower()
        event = latest.get("event") or "unknown"
        if not tested:
            return (
                "UNKNOWN",
                completed,
                "completed run has no tested-revision proof; API head_sha is not accepted as the tested checkout",
            )
        if tested != expected_head:
            return (
                "UNKNOWN",
                completed,
                f"tested revision {tested} does not match PR head {expected_head}",
            )
        conclusion = latest.get("conclusion")
        if conclusion == "success":
            return (
                "PASSED",
                completed,
                f"latest completed run succeeded on tested revision {tested} (event={event})",
            )
        if conclusion in FAILED_CONCLUSIONS:
            return "FAILED", completed, f"latest completed run concluded {conclusion} on tested revision {tested}"
        return "UNKNOWN", completed, f"latest completed run concluded {conclusion!r}"
    if runs:
        return "UNKNOWN", runs, "runs were returned but none were completed"

    if not checks.ok:
        return "UNKNOWN", [], checks.error or "empty run lookup and check-run reconcile failed"
    unit_checks = [
        check
        for check in checks.checks
        if (check.get("name") in UNIT_TESTS_CHECK_NAMES)
        or (
            (check.get("app") or {}).get("slug") == "github-actions"
            and "unit" in (check.get("name") or "").lower()
        )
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
        if recipient == coordinator:
            return (
                f"This head is not verified. Coordinator {coordinator} should resolve the missing "
                "or ambiguous implementer assignment before routing the failure."
            )
        return f"This head is not verified. Implementer {recipient} should fix and push a new head."
    if status == "MISSING":
        return (
            f"This head has no Unit Tests run. Missing check is not a pass. "
            f"Coordinator {coordinator} should reconcile; do not rerun blindly."
        )
    if status == "UNKNOWN":
        return (
            f"Evidence is incomplete. Status is UNKNOWN, not passed. "
            f"Coordinator {coordinator} should reconcile from the run artifact or event."
        )
    if status == "BLOCKED":
        return (
            "No verified independent reviewer is assigned. Pickup is UNVERIFIABLE. "
            f"Coordinator {coordinator} should assign a reviewer with an authenticated GitHub login."
        )
    if pickup == "acked":
        return "Authenticated reviewer pickup matched this head, assignment, and generation."
    if pickup == "unacked":
        return f"No authenticated pickup within the window. Coordinator {coordinator} should chase or reassign."
    if pickup == "unverifiable":
        return "Pickup is UNVERIFIABLE for this route. Do not treat a mention or shared-account comment as receipt."
    return "Independent reviewer should pick up this generation with an authenticated ack or review on this head."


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
    generation: Generation,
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
        tested = run.get("tested_sha") or "UNKNOWN"
        run_lines.append(
            f"- {url} ({conclusion}; event={event}; run head_sha={run_head}; tested_revision={tested})"
        )
    if not run_lines:
        run_lines.append("- none reconciled for this exact head SHA")
    auth_login = authenticated_login_for(reviewer, mapping)
    pickup_line = {
        "pending": (
            f"Waiting for authenticated `{auth_login}` to pick up generation `{generation.nonce}` "
            f"after {generation.started}."
            if auth_login
            else "Pickup is UNVERIFIABLE: no authenticated reviewer login is configured for this route."
        ),
        "acked": "Pickup verified: authenticated login, current head, current generation.",
        "unacked": f"No authenticated pickup within {mapping.ack_window_hours}h of this generation.",
        "n/a": "Pickup is not requested until Unit Tests pass on this head.",
        "unverifiable": "Pickup is UNVERIFIABLE. A mention or shared-account comment is not receipt.",
    }[pickup]
    wake = ""
    if status == "FAILED":
        wake = "- Wake: BLOCKED. Failure routing identifies an agent or coordinator; automated delivery is not verified."
    elif mapping.wake_handle and reviewer == mapping.independent_reviewer:
        wake = (
            f"- Wake: BLOCKED. Handle `{mapping.wake_handle}` is not an authenticated route. "
            "A mention is not proof of receipt; pickup requires the authenticated login above."
        )
    route = recipient if status == "FAILED" else mention(recipient, mapping)
    pickup_login = "not requested until PASSED" if status == "FAILED" else auth_login or "UNVERIFIABLE"
    lines = [
        marker(pr_number, sha, reviewer, STAGE_CI, status=status, generation=generation),
        f"**CI relay** for {pr.get('html_url')}",
        "",
        f"- PR head SHA: `{sha}`",
        f"- Base SHA: `{base_sha}`",
        f"- Status: **{status}**",
        f"- Route: {route}",
        f"- Independent reviewer login: `{reviewer or 'none'}`",
        f"- Authenticated pickup login: `{pickup_login}`",
        f"- Generation: `{generation.key}` nonce=`{generation.nonce}` started=`{generation.started}`",
        f"- Pickup: {pickup_line}",
        f"- Next gate: {next_gate(status, pickup, recipient, mapping.coordinator)}",
        f"- Detail: {reason}",
        "- Unit Tests runs:",
        *run_lines,
        "",
        (
            f"Ack with a PR comment exactly like `ack {sha[:7]} {generation.nonce}`, or an authenticated review "
            f"from `{auth_login}` on this exact head after the generation start. "
            "A stale SHA, earlier generation, nonce-less ack, SHA mention, or shared-account comment is ignored."
            if auth_login and status != "FAILED"
            else "No reviewer acknowledgment requested until CI passes."
            if status == "FAILED"
            else "No authenticated pickup route is available for this notice."
        ),
    ]
    if wake:
        lines.insert(9, wake)
    return "\n".join(lines)


def parse_ack(body: str) -> tuple[str, str] | None:
    match = ACK_RE.match(body or "")
    if not match:
        return None
    return match.group(1).lower(), match.group(2)


def sha_matches(ack_sha: str, head_sha: str) -> bool:
    ack_sha = ack_sha.lower()
    head_sha = head_sha.lower()
    return len(ack_sha) >= 7 and head_sha.startswith(ack_sha)


def commenter_may_ack(commenter: str, auth_login: str | None) -> bool:
    if not auth_login:
        return False
    return normalize_login(commenter).lower() == normalize_login(auth_login).lower()


def comment_picks_up(
    comment: dict[str, Any],
    head_sha: str,
    auth_login: str | None,
    nonce: str | None,
) -> bool:
    login = ((comment.get("user") or {}).get("login")) or ""
    if not commenter_may_ack(login, auth_login) or not nonce:
        return False
    parsed = parse_ack(comment.get("body") or "")
    if not parsed:
        return False
    ack_sha, ack_nonce = parsed
    return sha_matches(ack_sha, head_sha) and ack_nonce == nonce


class StripAuthRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        new = super().redirect_request(req, fp, code, msg, headers, newurl)
        if new is not None:
            new.headers.pop("Authorization", None)
            new.headers.pop("authorization", None)
        return new


class GitHub:
    def __init__(self, token: str, repo: str, opener: Callable[..., Any] | None = None):
        self.token = token
        self.repo = repo
        self.opener = opener or urllib.request.build_opener(StripAuthRedirect).open

    def request(
        self,
        method: str,
        path: str,
        payload: dict[str, Any] | None = None,
        query: dict[str, str] | None = None,
        raw: bool = False,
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
                body = response.read()
                if raw:
                    return body
                if not body:
                    return None
                return json.loads(body.decode("utf-8"))
        except urllib.error.HTTPError as exc:
            err = exc.read().decode("utf-8", errors="replace")
            raise LookupError_(f"{method} {path} failed: HTTP {exc.code} {err}") from exc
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
            if isinstance(chunk, dict) and "artifacts" in chunk:
                artifacts = chunk.get("artifacts") or []
                items.extend(artifacts)
                if len(artifacts) < 100:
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

    def list_reviews(self, number: int) -> list[dict[str, Any]]:
        return self.paginate(f"/repos/{self.repo}/pulls/{number}/reviews")

    def list_review_comments(self, number: int) -> list[dict[str, Any]]:
        return self.paginate(f"/repos/{self.repo}/pulls/{number}/comments")

    def attach_tested_revision(self, run: dict[str, Any]) -> dict[str, Any]:
        enriched = dict(run)
        run_id = run.get("id")
        if not run_id:
            return enriched
        try:
            artifacts = self.paginate(f"/repos/{self.repo}/actions/runs/{run_id}/artifacts")
        except LookupError_:
            return enriched
        chosen = None
        for artifact in artifacts:
            name = artifact.get("name") or ""
            if name.startswith("unit-test-reports-") and not artifact.get("expired"):
                chosen = artifact
                break
        if not chosen:
            return enriched
        try:
            blob = self.request(
                "GET",
                f"/repos/{self.repo}/actions/artifacts/{chosen['id']}/zip",
                raw=True,
            )
        except LookupError_:
            return enriched
        tested = extract_tested_revision_from_zip(blob if isinstance(blob, (bytes, bytearray)) else b"")
        if tested:
            enriched["tested_sha"] = tested
        return enriched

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
        exact = [self.attach_tested_revision(run) for run in runs if run.get("head_sha") == sha]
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
    mapping: Mapping,
    reviews: list[dict[str, Any]] | None = None,
    review_comments: list[dict[str, Any]] | None = None,
    expected_generation: Generation | None = None,
) -> str:
    if status != "PASSED":
        return "n/a"
    auth_login = authenticated_login_for(reviewer, mapping)
    if not auth_login:
        return "unverifiable"
    generation = marker_generation(notice_comment)
    if generation is None:
        return "pending"
    if expected_generation is not None and (
        generation.key != expected_generation.key or generation.nonce != expected_generation.nonce
    ):
        return "pending"
    if mapping.policy_version not in generation.key.split("|"):
        return "pending"
    if generation.reviewer.lower() != normalize_login(reviewer).lower():
        return "pending"
    if generation.status and generation.status != "PASSED":
        return "pending"
    started = parse_time(generation.started)
    if started is None:
        return "pending"
    for comment in comments:
        created = parse_time(comment.get("created_at"))
        if created is None or created <= started:
            continue
        if comment_picks_up(comment, head_sha, auth_login, generation.nonce):
            return "acked"
    for review in reviews or []:
        submitted = parse_time(review.get("submitted_at") or review.get("created_at"))
        login = ((review.get("user") or {}).get("login")) or ""
        commit_id = (review.get("commit_id") or "").lower()
        if submitted and submitted > started and commenter_may_ack(login, auth_login) and commit_id == head_sha:
            return "acked"
    for review_comment in review_comments or []:
        created = parse_time(review_comment.get("created_at"))
        login = ((review_comment.get("user") or {}).get("login")) or ""
        commit_id = (review_comment.get("commit_id") or review_comment.get("original_commit_id") or "").lower()
        if created and created > started and commenter_may_ack(login, auth_login) and commit_id == head_sha:
            return "acked"
    if now - started >= timedelta(hours=ack_window_hours):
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
    reviewer = resolve_independent_reviewer(pr, mapping) or ""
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
    if status == "PASSED" and not reviewer:
        status = "BLOCKED"
        reason = "Unit Tests passed, but no independent reviewer is assigned"
    if status == "PASSED" and not authenticated_login_for(reviewer, mapping):
        status = "BLOCKED"
        reason = (
            "Unit Tests passed, but no verified authenticated reviewer route is configured. "
            "Pickup is UNVERIFIABLE."
        )
        reviewer = reviewer or ""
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
    generation = resolve_generation(
        existing,
        reviewer=reviewer or "none",
        status=status,
        policy=mapping.policy_version,
        now=now,
        evidence=evidence_token(runs, status),
    )
    reviews = []
    review_comments = []
    if status == "PASSED":
        try:
            reviews = gh.list_reviews(pr["number"])
            review_comments = gh.list_review_comments(pr["number"])
        except (LookupError_, AttributeError):
            reviews = []
            review_comments = []
    persisted = marker_generation(existing)
    if status == "BLOCKED":
        pickup = "unverifiable"
    elif status == "PASSED" and (
        persisted is None
        or persisted.key != generation.key
        or persisted.nonce != generation.nonce
    ):
        pickup = "pending" if authenticated_login_for(reviewer, mapping) else "unverifiable"
    else:
        pickup = current_pickup(
            comments,
            head_sha=sha,
            reviewer=reviewer,
            notice_comment=existing,
            now=now,
            ack_window_hours=mapping.ack_window_hours,
            status=status,
            mapping=mapping,
            reviews=reviews,
            review_comments=review_comments,
            expected_generation=generation,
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
        generation=generation,
    )
    return Notice(
        pr_number=pr["number"],
        head_sha=sha,
        stage=STAGE_CI,
        status=status,
        reviewer=reviewer,
        recipient=recipient,
        body=body,
        generation=generation,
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


def clear_pickup_labels(gh: GitHub, number: int, dry_run: bool) -> None:
    if dry_run:
        return
    gh.remove_label(number, LABEL_ACKED)
    gh.remove_label(number, LABEL_UNACKED)


def clear_stale_labels(
    gh: GitHub, pr: dict[str, Any], sha: str, mapping: Mapping, dry_run: bool
) -> None:
    if dry_run:
        return
    comments = gh.list_comments(pr["number"])
    current = find_marker_comment(comments, pr["number"], sha, STAGE_CI)
    if current:
        generation = marker_generation(current)
        reviewer = resolve_independent_reviewer(pr, mapping) or ""
        if generation and generation.reviewer.lower() == (reviewer or "none").lower():
            return
    clear_pickup_labels(gh, pr["number"], dry_run=False)


def write_preconditions_ok(
    fresh: dict[str, Any],
    notice: Notice,
    mapping: Mapping,
) -> str | None:
    if fresh.get("state") != "open":
        return "not open"
    if not in_pilot_scope(fresh, mapping):
        return "no longer opted in, or base changed"
    if fresh["head"]["sha"] != notice.head_sha:
        return f"head changed from {notice.head_sha} to {fresh['head']['sha']}"
    current_reviewer = resolve_independent_reviewer(fresh, mapping) or ""
    if current_reviewer != (notice.reviewer or ""):
        return "reviewer assignment changed"
    return None


def apply_notice(gh: GitHub, pr: dict[str, Any], notice: Notice, mapping: Mapping, dry_run: bool) -> str:
    fresh = pr if dry_run else gh.get_pr(pr["number"])
    if notice.skip_reason:
        if not dry_run:
            if fresh.get("head", {}).get("sha") != notice.head_sha or not find_marker_comment(
                gh.list_comments(fresh["number"]), fresh["number"], fresh["head"]["sha"], STAGE_CI
            ):
                clear_pickup_labels(gh, fresh["number"], dry_run=False)
        return f"PR #{notice.pr_number} {notice.head_sha}: skip ({notice.skip_reason})"
    if not dry_run:
        problem = write_preconditions_ok(fresh, notice, mapping)
        if problem:
            clear_pickup_labels(gh, fresh["number"], dry_run=False)
            return f"PR #{notice.pr_number}: {problem}; skip publish"
    if not dry_run:
        clear_stale_labels(gh, fresh, fresh["head"]["sha"], mapping, dry_run=False)
        existing = reconcile_duplicates(gh, fresh["number"], fresh["head"]["sha"], dry_run=False)
    else:
        existing = None
    pickup = "pending"
    if "Pickup verified" in notice.body:
        pickup = "acked"
    elif "No authenticated pickup within" in notice.body:
        pickup = "unacked"
    elif "Pickup is UNVERIFIABLE" in notice.body:
        pickup = "unverifiable"
    elif "Pickup is not requested" in notice.body:
        pickup = "n/a"
    action = "update" if existing else "create"
    summary = (
        f"PR #{notice.pr_number} {notice.head_sha} status={notice.status} "
        f"reviewer={notice.reviewer or 'none'} pickup={pickup} action={action}"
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
        clear_pickup_labels(gh, fresh["number"], dry_run=False)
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
        if not dry_run:
            clear_pickup_labels(gh, number, dry_run=False)
        return f"PR #{number}: skip (not opted in, or base is not {mapping.base_branch})"
    notice = build_notice_for_pr(gh, pr, mapping)
    return apply_notice(gh, pr, notice, mapping, dry_run)


def handle_ack_comment(gh: GitHub, event: dict[str, Any], mapping: Mapping, dry_run: bool) -> str:
    return handle_issue_comment(gh, event, mapping, dry_run)


def handle_issue_comment(gh: GitHub, event: dict[str, Any], mapping: Mapping, dry_run: bool) -> str:
    issue = event.get("issue") or {}
    if "pull_request" not in issue:
        return "skip (comment is not on a pull request)"
    comment = event.get("comment") or {}
    pr = gh.get_pr(int(issue["number"]))
    if not in_pilot_scope(pr, mapping):
        return f"PR #{pr['number']}: skip (not in pilot scope)"
    head_sha = pr["head"]["sha"]
    reviewer = resolve_independent_reviewer(pr, mapping)
    auth_login = authenticated_login_for(reviewer, mapping)
    login = ((comment.get("user") or {}).get("login")) or ""
    comments = gh.list_comments(pr["number"])
    notice_comment = find_marker_comment(comments, pr["number"], head_sha, STAGE_CI)
    generation = marker_generation(notice_comment)
    nonce = generation.nonce if generation else None
    if not notice_comment:
        ack = parse_ack(comment.get("body") or "")
        if ack or login.lower() == (auth_login or "").lower():
            return f"PR #{pr['number']}: pickup ignored because no relay notice exists yet"
        return "skip (comment is not a pickup)"
    if not comment_picks_up(comment, head_sha, auth_login, nonce):
        ack = parse_ack(comment.get("body") or "")
        if ack and not sha_matches(ack[0], head_sha):
            return f"PR #{pr['number']}: ack {ack[0]} does not match current head {head_sha}"
        if ack and nonce and ack[1] != nonce:
            return f"PR #{pr['number']}: ack nonce does not match the current generation"
        if ack or login.lower() == (auth_login or "").lower():
            return (
                f"PR #{pr['number']}: pickup from {login or 'unknown'} is not an authenticated "
                f"match for {auth_login or 'UNVERIFIABLE'}"
            )
        return "skip (comment is not a pickup)"
    pickup_time = parse_time(comment.get("created_at"))
    started = parse_time(generation.started) if generation else None
    if started is None or pickup_time is None or pickup_time <= started:
        return f"PR #{pr['number']}: pickup ignored because it predates the current generation"
    if generation and generation.reviewer.lower() != (reviewer or "").lower():
        return f"PR #{pr['number']}: pickup ignored because reviewer assignment changed"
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
            results.append(handle_issue_comment(gh, event, mapping, dry_run))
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
