import copy
import unittest

from verify_connected_release_gate import (
    REQUIRED_JOBS, REQUIRED_STEPS, WORKFLOW,
    successful_connected_run, verify_connected_jobs,
)


class ConnectedReleaseGateTest(unittest.TestCase):
    SOURCE = "a" * 40
    REPOSITORY = "wickidcow/SF_MagicExpansion"

    def setUp(self):
        self.run = {"id": 123, "path": WORKFLOW, "head_sha": self.SOURCE,
                    "event": "push", "head_branch": "master", "status": "completed",
                    "conclusion": "success", "head_repository": {"full_name": self.REPOSITORY}}
        self.jobs = {"total_count": 2, "jobs": [
            {"name": name, "head_sha": self.SOURCE, "run_id": 123,
             "status": "completed", "conclusion": "success",
             "steps": [{"name": step, "status": "completed", "conclusion": "success"}
                       for step in REQUIRED_STEPS]}
            for name in REQUIRED_JOBS]}

    def runs(self, values):
        return {"total_count": len(values), "workflow_runs": values}

    def test_complete_exact_master_matrix_is_admitted(self):
        self.assertEqual(123, successful_connected_run(self.runs([self.run]), self.SOURCE, self.REPOSITORY))
        verify_connected_jobs(self.jobs, self.SOURCE, 123)

    def test_older_green_head_cannot_qualify_new_source(self):
        self.assertIsNone(successful_connected_run(self.runs([self.run]), "b" * 40, self.REPOSITORY))

    def test_pr_other_branch_repository_or_workflow_cannot_qualify(self):
        for field, value in (("event", "pull_request"), ("head_branch", "feature"),
                             ("path", ".github/workflows/build.yml"),
                             ("head_repository", {"full_name": "someone/other"})):
            with self.subTest(field=field):
                changed = dict(self.run, **{field: value})
                self.assertIsNone(successful_connected_run(self.runs([changed]), self.SOURCE, self.REPOSITORY))

    def test_missing_or_current_running_attempt_waits(self):
        self.assertIsNone(successful_connected_run(self.runs([]), self.SOURCE, self.REPOSITORY))
        for status in ("queued", "in_progress", "waiting", "pending", "requested"):
            changed = dict(self.run, status=status, conclusion=None)
            self.assertIsNone(successful_connected_run(self.runs([changed]), self.SOURCE, self.REPOSITORY))

    def test_failed_cancelled_skipped_run_is_rejected(self):
        for conclusion in ("failure", "cancelled", "skipped", "timed_out", "neutral"):
            with self.subTest(conclusion=conclusion), self.assertRaises(ValueError):
                changed = dict(self.run, conclusion=conclusion)
                successful_connected_run(self.runs([changed]), self.SOURCE, self.REPOSITORY)

    def test_ambiguous_or_truncated_run_collection_is_rejected(self):
        for payload in (self.runs([self.run, self.run]),
                        {"total_count": 101, "workflow_runs": [self.run]}):
            with self.assertRaises(ValueError):
                successful_connected_run(payload, self.SOURCE, self.REPOSITORY)

    def test_missing_or_duplicate_native_lane_is_rejected(self):
        for jobs in ([self.jobs["jobs"][0]], [self.jobs["jobs"][0]] * 2):
            with self.assertRaises(ValueError):
                verify_connected_jobs({"total_count": len(jobs), "jobs": jobs}, self.SOURCE, 123)

    def test_old_source_or_wrong_run_job_is_rejected(self):
        for field, value in (("head_sha", "b" * 40), ("run_id", 124)):
            with self.subTest(field=field), self.assertRaises(ValueError):
                changed = copy.deepcopy(self.jobs)
                changed["jobs"][0][field] = value
                verify_connected_jobs(changed, self.SOURCE, 123)

    def test_failed_lane_is_rejected_even_if_whole_run_says_success(self):
        changed = copy.deepcopy(self.jobs)
        changed["jobs"][0]["conclusion"] = "failure"
        with self.assertRaises(ValueError):
            verify_connected_jobs(changed, self.SOURCE, 123)

    def test_skipped_or_missing_proof_retention_is_rejected(self):
        for step in REQUIRED_STEPS:
            for state in ("skipped", "absent"):
                with self.subTest(step=step, state=state), self.assertRaises(ValueError):
                    changed = copy.deepcopy(self.jobs)
                    selected = changed["jobs"][0]["steps"]
                    if state == "absent":
                        changed["jobs"][0]["steps"] = [item for item in selected if item["name"] != step]
                    else:
                        next(item for item in selected if item["name"] == step)["conclusion"] = state
                    verify_connected_jobs(changed, self.SOURCE, 123)


if __name__ == "__main__":
    unittest.main()
