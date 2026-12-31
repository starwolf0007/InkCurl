#!/usr/bin/env python3
"""CI relay pilot for issue #154.

Posts one reviewer notice per pull request + head SHA + stage, then verifies
pickup from an `ack <short-sha>` comment. Stdlib only.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from typing import Any, Callable, Iterable

API = "https://api.github.com"
UNIT_TESTS_WORKFLOW = "unit-tests.yml"
MARKER_RE = re.compile(
    r"<!--\s*ci-relay\s+pr=(?P<pr>\d+)\s+sha=(?P<sha>[0-9a-f]{40})\s+stage=(?P<stage>[a-z]+)\s*-->"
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
    default: str = "codex"
    grace_minutes: int = 45
    ack_window_hours: int = 12
    branch_prefixes: dict[str, str] = field(default_factory=dict)
    ack_aliases: dict[str, list[str]] = field(default_factory=dict)


@dataclass
class RunLookup:
    ok: bool
    runs: list[dict[str, Any]]
    error: str | None = None


@dataclass
class Notice:
    pr_number: int
    head_sha: str
    stage: str
    status: str
    reviewer: str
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
    return f"@{login}" if login else "@codex"


def parse_mapping(text: str) -> Mapping:
    """Parse the limited reviewers.yml schema without requiring PyYAML."""
    mapping = Mapping()
    section: str | None = None
    current_alias: str | None = None
    for raw in text.splitlines():
        line = raw.split("#", 1)[0].rstrip()
        if not line.strip():
            continue
        if not line.startswith(" ") and line.endswith(":"):
            section = line[:-1].strip()
            current_alias = None
            continue
        if not line.startswith(" ") and ":" in line:
            key, value = line.split(":", 1)
            key = key.strip()
            value = value.strip()
            section = None
            current_alias = None
            if key == "default" and value:
                mapping.default = normalize_login(value)
            elif key == "grace_minutes" and value:
                mapping.grace_minutes = int(value)
            elif key == "ack_window_hours" and value:
                mapping.ack_window_hours = int(value)
            continue
        stripped = line.strip()
        if section == "branch_prefixes" and ":" in stripped:
            prefix, reviewer = stripped.split(":", 1)
            mapping.branch_prefixes[prefix.strip()] = normalize_login(reviewer)
        elif section == "ack_aliases":
            if stripped.endswith(":"):
                current_alias = normalize_login(stripped[:-1])
                mapping.ack_aliases.setdefault(current_alias, [])
            elif stripped.startswith("- ") and current_alias:
                mapping.ack_aliases[current_alias].append(normalize_login(stripped[2:]))
    return mapping


def load_mapping(path: str) -> Mapping:
    with open(path, encoding="utf-8") as handle:
        return parse_mapping(handle.read())


def resolve_reviewer(pr: dict[str, Any], mapping: Mapping) -> str:
    requested = pr.get("requested_reviewers") or []
    if requested:
        login = requested[0].get("login") if isinstance(requested[0], dict) else requested[0]
        if login:
            return normalize_login(str(login))
    assignees = pr.get("assignees") or []
    if assignees:
        login = assignees[0].get("login") if isinstance(assignees[0], dict) else assignees[0]
        if login:
            return normalize_login(str(login))
    ref = ((pr.get("head") or {}).get("ref")) or ""
    matches = [
        (prefix, reviewer)
        for prefix, reviewer in mapping.branch_prefixes.items()
        if ref.startswith(prefix)
    ]
    if matches:
        matches.sort(key=lambda item: len(item[0]), reverse=True)
        return matches[0][1]
    return mapping.default


def marker(pr_number: int, sha: str, stage: str = STAGE_CI) -> str:
    return f"<!-- ci-relay pr={pr_number} sha={sha} stage={stage} -->"


def find_marker_comment(
    comments: Iterable[dict[str, Any]], pr_number: int, sha: str, stage: str = STAGE_CI
) -> dict[str, Any] | None:
    for comment in comments:
        match = MARKER_RE.search(comment.get("body") or "")
        if (
            match
            and int(match.group("pr")) == pr_number
            and match.group("sha") == sha
            and match.group("stage") == stage
        ):
            return comment
    return None


def classify_status(
    lookup: RunLookup,
    *,
    head_time: datetime | None,
    now: datetime,
    grace_minutes: int,
) -> tuple[str | None, list[dict[str, Any]], str]:
    """Return (status or None to skip, matching runs, reason).

    None means do not post yet: a run is still going, or the head is inside
    the grace window with no completed run.
    """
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
        conclusion = latest.get("conclusion")
        if conclusion == "success":
            return "PASSED", completed, "latest completed run succeeded"
        if conclusion in FAILED_CONCLUSIONS:
            return "FAILED", completed, f"latest completed run concluded {conclusion}"
        return "UNKNOWN", completed, f"latest completed run concluded {conclusion!r}"
    if runs:
        return "UNKNOWN", runs, "runs were returned but none were completed"
    # Successful lookup, zero runs for this exact SHA.
    if head_time is None:
        return "UNKNOWN", [], "no runs and head timestamp missing"
    age = now - head_time
    if age < timedelta(minutes=grace_minutes):
        return None, [], "inside grace window with no run yet"
    return "MISSING", [], "no Unit Tests run for this head after the grace period"


def next_gate(status: str, pickup: str) -> str:
    if pickup == "acked":
        return "Reviewer picked up this head. Independent review can proceed."
    if pickup == "unacked":
        return "No matching ack within the pickup window. Bryan needs to chase or reassign."
    if status == "PASSED":
        return "Assigned reviewer should comment `ack <short-sha>` for this head, then review."
    if status == "FAILED":
        return "Do not treat this head as verified. Fix the failure, push a new head, wait for CI."
    if status == "MISSING":
        return "This head has no Unit Tests run. Missing check is not a pass. Dispatch or wait for a run."
    return "Run lookup was empty or failed. Status is UNKNOWN, not passed. Re-check CI before review."


def render_notice(
    *,
    pr: dict[str, Any],
    status: str,
    runs: list[dict[str, Any]],
    reviewer: str,
    pickup: str,
    reason: str,
    ack_window_hours: int,
) -> str:
    sha = pr["head"]["sha"]
    pr_number = pr["number"]
    run_lines = []
    for run in runs:
        url = run.get("html_url") or run.get("url") or ""
        conclusion = run.get("conclusion") or run.get("status") or "unknown"
        run_lines.append(f"- {url} ({conclusion})")
    if not run_lines:
        run_lines.append("- none found for this exact head SHA")
    pickup_line = {
        "pending": f"Waiting for `{mention(reviewer)}` to comment `ack {sha[:7]}`.",
        "acked": "Pickup verified against the current head SHA.",
        "unacked": f"No matching ack within {ack_window_hours}h.",
    }[pickup]
    return "\n".join(
        [
            marker(pr_number, sha, STAGE_CI),
            f"**CI relay** for {pr.get('html_url')}",
            "",
            f"- Head SHA: `{sha}`",
            f"- Status: **{status}**",
            f"- Reviewer: {mention(reviewer)}",
            f"- Pickup: {pickup_line}",
            f"- Next gate: {next_gate(status, pickup)}",
            f"- Detail: {reason}",
            "- Unit Tests runs:",
            *run_lines,
            "",
            f"Ack with a PR comment exactly like `ack {sha[:7]}`. A stale SHA is ignored.",
        ]
    )


def parse_ack(body: str) -> str | None:
    match = ACK_RE.match(body or "")
    return match.group(1).lower() if match else None


def sha_matches(ack_sha: str, head_sha: str) -> bool:
    ack_sha = ack_sha.lower()
    head_sha = head_sha.lower()
    return len(ack_sha) >= 7 and head_sha.startswith(ack_sha)


def commenter_may_ack(commenter: str, reviewer: str, mapping: Mapping) -> bool:
    commenter = normalize_login(commenter).lower()
    reviewer = normalize_login(reviewer).lower()
    if commenter == reviewer:
        return True
    aliases = [normalize_login(alias).lower() for alias in mapping.ack_aliases.get(reviewer, [])]
    return commenter in aliases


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
        if runs is None:
            return RunLookup(ok=False, runs=[], error="workflow_runs was null")
        if not isinstance(runs, list):
            return RunLookup(ok=False, runs=[], error="workflow_runs was not a list")
        # An empty list after a well-formed response is a confirmed zero-run
        # lookup, not UNKNOWN. UNKNOWN is reserved for failed/ambiguous lookups.
        exact = [run for run in runs if run.get("head_sha") == sha]
        return RunLookup(ok=True, runs=exact)

    def upsert_comment(self, number: int, body: str, existing: dict[str, Any] | None) -> dict[str, Any]:
        if existing:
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
    mapping: Mapping,
    notice_comment: dict[str, Any] | None,
    now: datetime,
) -> str:
    for comment in comments:
        ack = parse_ack(comment.get("body") or "")
        if not ack or not sha_matches(ack, head_sha):
            continue
        login = ((comment.get("user") or {}).get("login")) or ""
        if commenter_may_ack(login, reviewer, mapping):
            return "acked"
    created = notice_created_at(notice_comment)
    if created and now - created >= timedelta(hours=mapping.ack_window_hours):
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
    reviewer = resolve_reviewer(pr, mapping)
    lookup = gh.lookup_runs(sha)
    status, runs, reason = classify_status(
        lookup,
        head_time=head_timestamp(gh, pr),
        now=now,
        grace_minutes=mapping.grace_minutes,
    )
    if status is None:
        return Notice(
            pr_number=pr["number"],
            head_sha=sha,
            stage=STAGE_CI,
            status="PENDING",
            reviewer=reviewer,
            body="",
            skip_reason=reason,
        )
    comments = gh.list_comments(pr["number"])
    existing = find_marker_comment(comments, pr["number"], sha, STAGE_CI)
    pickup = current_pickup(
        comments,
        head_sha=sha,
        reviewer=reviewer,
        mapping=mapping,
        notice_comment=existing,
        now=now,
    )
    body = render_notice(
        pr=pr,
        status=status,
        runs=runs,
        reviewer=reviewer,
        pickup=pickup,
        reason=reason,
        ack_window_hours=mapping.ack_window_hours,
    )
    return Notice(
        pr_number=pr["number"],
        head_sha=sha,
        stage=STAGE_CI,
        status=status,
        reviewer=reviewer,
        body=body,
    )


def apply_notice(gh: GitHub, pr: dict[str, Any], notice: Notice, mapping: Mapping, dry_run: bool) -> str:
    if notice.skip_reason:
        return f"PR #{notice.pr_number} {notice.head_sha}: skip ({notice.skip_reason})"
    comments = [] if dry_run else gh.list_comments(pr["number"])
    existing = None if dry_run else find_marker_comment(comments, pr["number"], notice.head_sha, STAGE_CI)
    pickup = "pending"
    if "Pickup verified" in notice.body:
        pickup = "acked"
    elif "No matching ack" in notice.body:
        pickup = "unacked"
    action = "update" if existing else "create"
    summary = (
        f"PR #{notice.pr_number} {notice.head_sha} status={notice.status} "
        f"reviewer={mention(notice.reviewer)} pickup={pickup} action={action}"
    )
    if dry_run:
        print(notice.body)
        print("---")
        return "DRY-RUN " + summary
    gh.upsert_comment(pr["number"], notice.body, existing)
    if pickup == "acked":
        gh.ensure_label(LABEL_ACKED, "0e8a16", "CI relay reviewer pickup verified")
        gh.add_label(pr["number"], LABEL_ACKED)
        gh.remove_label(pr["number"], LABEL_UNACKED)
    elif pickup == "unacked":
        gh.ensure_label(LABEL_UNACKED, "d93f0b", "CI relay reviewer did not ack in time")
        gh.add_label(pr["number"], LABEL_UNACKED)
    return summary


def prs_for_sha(gh: GitHub, sha: str, hinted: list[dict[str, Any]] | None = None) -> list[dict[str, Any]]:
    found: dict[int, dict[str, Any]] = {}
    for item in hinted or []:
        number = item.get("number")
        if number:
            found[int(number)] = gh.get_pr(int(number))
    if not found:
        for pr in gh.list_open_prs():
            if ((pr.get("head") or {}).get("sha")) == sha:
                found[int(pr["number"])] = pr
    return [pr for pr in found.values() if pr.get("state") == "open"]


def process_pr_number(
    gh: GitHub,
    number: int,
    mapping: Mapping,
    dry_run: bool,
    wait_seconds: int = 0,
) -> str:
    pr = gh.get_pr(number)
    if pr.get("state") != "open":
        return f"PR #{number}: skip (not open)"
    deadline = utcnow().timestamp() + max(wait_seconds, 0)
    while True:
        notice = build_notice_for_pr(gh, pr, mapping)
        if not notice.skip_reason or utcnow().timestamp() >= deadline:
            return apply_notice(gh, pr, notice, mapping, dry_run)
        time.sleep(20)
        pr = gh.get_pr(number)


def handle_ack_comment(
    gh: GitHub,
    event: dict[str, Any],
    mapping: Mapping,
    dry_run: bool,
) -> str:
    issue = event.get("issue") or {}
    if not issue.get("pull_request"):
        return "skip (comment is not on a pull request)"
    comment = event.get("comment") or {}
    ack = parse_ack(comment.get("body") or "")
    if not ack:
        return "skip (comment is not an ack)"
    pr = gh.get_pr(int(issue["number"]))
    head_sha = pr["head"]["sha"]
    if not sha_matches(ack, head_sha):
        return f"PR #{pr['number']}: ack {ack} does not match current head {head_sha}"
    reviewer = resolve_reviewer(pr, mapping)
    login = ((comment.get("user") or {}).get("login")) or ""
    if not commenter_may_ack(login, reviewer, mapping):
        return (
            f"PR #{pr['number']}: ack from {login or 'unknown'} is not the assigned "
            f"reviewer {mention(reviewer)}"
        )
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
            targets = [gh.get_pr(pr_number)] if pr_number else gh.list_open_prs()
            for pr in targets:
                notice = build_notice_for_pr(gh, pr, mapping)
                results.append(apply_notice(gh, pr, notice, mapping, dry_run=True if dry_run or args.all_open else dry_run))
        elif event_name == "issue_comment":
            results.append(handle_ack_comment(gh, event, mapping, dry_run))
        elif event_name == "workflow_run":
            run = event.get("workflow_run") or {}
            sha = run.get("head_sha")
            if not sha:
                results.append("UNKNOWN: workflow_run payload had no head_sha")
            else:
                hinted = run.get("pull_requests") or []
                prs = prs_for_sha(gh, sha, hinted)
                if not prs:
                    results.append(f"no open PR for head {sha}")
                for pr in prs:
                    notice = build_notice_for_pr(gh, pr, mapping)
                    results.append(apply_notice(gh, pr, notice, mapping, dry_run))
        elif event_name == "pull_request":
            number = int((event.get("pull_request") or {}).get("number") or pr_number)
            results.append(process_pr_number(gh, number, mapping, dry_run, wait_seconds=480))
        elif event_name in {"schedule", "workflow_dispatch"} or pr_number:
            if pr_number:
                results.append(process_pr_number(gh, pr_number, mapping, dry_run))
            else:
                for pr in gh.list_open_prs():
                    notice = build_notice_for_pr(gh, pr, mapping)
                    results.append(apply_notice(gh, pr, notice, mapping, dry_run))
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
