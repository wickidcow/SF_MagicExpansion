#!/usr/bin/env python3
"""Require the complete connected matrix for the exact source being released.

Only reads GitHub API receipts supplied by the immutable publisher. Exit 75
means that the exact push run has not completed; every other rejection is final.
"""
from __future__ import annotations

import json
from pathlib import Path
import re
import sys


WORKFLOW = ".github/workflows/native-alternate-fishing.yml"
REQUIRED_JOBS = frozenset({
    "connected-fishing (1.21.11, 132, 21, 1.21.11)",
    "connected-fishing (26.3, 235, 25, 26.1)",
})
REQUIRED_STEPS = frozenset({
    "Build exact baseline candidate and permanent tests",
    "Prove real non-OP casts, protection vetoes, exact items and restart",
    "Retain exact native receipts and failure logs",
})


def complete_items(payload: dict, key: str) -> list:
    items = payload.get(key)
    if not isinstance(items, list) or payload.get("total_count") != len(items):
        raise ValueError("Require the entire unambiguous GitHub receipt collection")
    return items


def successful_connected_run(payload: dict, source: str, repository: str) -> int | None:
    if re.fullmatch(r"[0-9a-f]{40}", source) is None:
        raise ValueError("Expected one exact source commit")
    candidates = [run for run in complete_items(payload, "workflow_runs")
                  if run.get("path") == WORKFLOW and run.get("head_sha") == source
                  and run.get("event") == "push" and run.get("head_branch") == "master"
                  and run.get("head_repository", {}).get("full_name") == repository]
    if not candidates:
        return None
    if len(candidates) != 1:
        raise ValueError("Ambiguous exact-master connected native runs")
    run = candidates[0]
    if run.get("status") in {"queued", "in_progress", "waiting", "pending", "requested"}:
        return None
    if run.get("status") != "completed" or run.get("conclusion") != "success":
        raise ValueError("The exact-master connected native run did not succeed")
    run_id = run.get("id")
    if type(run_id) is not int or run_id <= 0:
        raise ValueError("Invalid exact-master connected run ID")
    return run_id


def verify_connected_jobs(payload: dict, source: str, run_id: int) -> None:
    jobs = complete_items(payload, "jobs")
    if len(jobs) != len(REQUIRED_JOBS) or {job.get("name") for job in jobs} != REQUIRED_JOBS:
        raise ValueError("Require both reviewed Java 21 and Java 25 connected lanes")
    for job in jobs:
        if job.get("head_sha") != source or job.get("run_id") != run_id:
            raise ValueError("Connected job belongs to a different source or run")
        if job.get("status") != "completed" or job.get("conclusion") != "success":
            raise ValueError("A required connected lane did not succeed")
        for name in REQUIRED_STEPS:
            steps = [step for step in job.get("steps", []) if step.get("name") == name]
            if len(steps) != 1 or steps[0].get("status") != "completed" or steps[0].get("conclusion") != "success":
                raise ValueError("Required connected proof or evidence retention was skipped: " + name)


def main() -> None:
    if len(sys.argv) != 5 or sys.argv[1] not in {"runs", "jobs"}:
        raise SystemExit("Usage: verify_connected_release_gate.py runs|jobs <receipt.json> <source-sha> <repository|run-id>")
    mode, file, source, context = sys.argv[1:]
    try:
        payload = json.loads(Path(file).read_text(encoding="utf-8"))
        if mode == "runs":
            run_id = successful_connected_run(payload, source, context)
            if run_id is None:
                print("Waiting for the exact-master connected native run", file=sys.stderr)
                raise SystemExit(75)
            print(run_id)
        else:
            verify_connected_jobs(payload, source, int(context))
            print("PASS: both exact-master connected native lanes and retained receipts")
    except (ValueError, KeyError, TypeError, OSError) as exc:
        raise SystemExit("FAIL connected release admission: " + str(exc)) from exc


if __name__ == "__main__":
    main()
