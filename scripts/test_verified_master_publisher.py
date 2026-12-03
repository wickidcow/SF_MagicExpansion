#!/usr/bin/env python3
"""Regression tests for create-only, exact-green-master MagicExpansion releases.

The tests do not contact GitHub or publish a tag.
"""
from pathlib import Path
import hashlib
import tempfile
import unittest
import zipfile

from verify_immutable_release_jar import verify_jar


ROOT = Path(__file__).resolve().parents[1]
WORKFLOW = ROOT / ".github/workflows/publish-green-master.yml"
BUILDER = ROOT / ".github/workflows/build.yml"


def check_release_workflow(source: str) -> None:
    required = (
        "workflow_run:",
        "workflows: ['Build MagicExpansion']",
        "types: [completed]",
        "branches: [master]",
        "github.event.workflow_run.conclusion == 'success'",
        "github.event.workflow_run.event == 'push'",
        "github.event.workflow_run.head_branch == 'master'",
        "github.event.workflow_run.head_repository.full_name == github.repository",
        "github.event.workflow_run.head_sha",
        'LIVE_SHA="$(gh api "repos/$GITHUB_REPOSITORY/git/ref/heads/master" --jq',
        '"$LIVE_SHA" != "$TESTED_SHA"',
        '"$(git rev-parse HEAD)" != "$TESTED_SHA"',
        "jobs?per_page=100",
        "job['name'] == 'build'",
        "matches[0]['conclusion'] != 'success'",
        "artifacts?per_page=100",
        "item.get('workflow_run', {}).get('head_sha') == sys.argv[3]",
        "sha256:[0-9a-f]{64}",
        "releases/tags/$TAG",
        "git/ref/tags/$TAG",
        "HTTP 404",
        "skip-decompress: true",
        "for ATTEMPT in $(seq 1 45)",
        "actions/runs?head_sha=$TESTED_SHA&event=push&per_page=100",
        'python3 scripts/verify_connected_release_gate.py runs "$RUNNER_TEMP/native-runs.json" "$TESTED_SHA" "$GITHUB_REPOSITORY"',
        'python3 scripts/verify_connected_release_gate.py jobs "$RUNNER_TEMP/native-jobs.json" "$TESTED_SHA" "$NATIVE_RUN"',
        "run-id: ${{ github.event.workflow_run.id }}",
        "python3 scripts/verify_immutable_release_jar.py",
        'gh release create "$TAG" "dist/$NAME" --verify-tag',
        'test "$(gh api "repos/$GITHUB_REPOSITORY/git/ref/tags/$TAG" --jq',
        'gh release download "$TAG" --repo "$GITHUB_REPOSITORY"',
    )
    for phrase in required:
        if phrase not in source:
            raise ValueError("Release source safety clause missing: " + phrase)
    if source.count("python3 scripts/verify_immutable_release_jar.py") != 2:
        raise ValueError("Require raw-JAR checks before and after GitHub publication")
    if source.index("releases/tags/$TAG") >= source.index('gh release create "$TAG"'):
        raise ValueError("Existing release check must occur before creation")
    if source.index("git/ref/tags/$TAG") >= source.index('gh release create "$TAG"'):
        raise ValueError("Existing tag must be rejected before release")
    if source.index("verify_connected_release_gate.py jobs") >= source.index('gh release create "$TAG"'):
        raise ValueError("Exact-master connected native proof must precede publication")
    for forbidden in ("--clobber", "gh release upload", "gh release edit",
                      "gh release delete", "git push --force", "git tag -f"):
        if forbidden in source:
            raise ValueError("Mutable published artifact operation: " + forbidden)


class ReleasePolicyTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.workflow = WORKFLOW.read_text(encoding="utf-8")

    def test_current_workflow_source(self):
        check_release_workflow(self.workflow)

    def test_actual_build_job_name_must_match_builder_workflow(self):
        builder = BUILDER.read_text(encoding="utf-8")
        # The stable build workflow has jobs.build, not the FastMachines
        # job name. Do not treat a successful entire run as sufficient if
        # the expected canonical JAR-producing job cannot be identified.
        self.assertIn("\n  build:\n", builder)
        self.assertIn("job['name'] == 'build'", self.workflow)
        self.assertNotIn("build-fastmachines", self.workflow)

    def test_build_job_name_mismatch_is_rejected(self):
        with self.assertRaises(ValueError):
            check_release_workflow(self.workflow.replace(
                "job['name'] == 'build'",
                "job['name'] == 'build-fastmachines'", 1))

    def test_green_master_is_required(self):
        with self.assertRaises(ValueError):
            check_release_workflow(self.workflow.replace(
                "github.event.workflow_run.conclusion == 'success'",
                "github.event.workflow_run.conclusion != 'success'", 1))

    def test_source_sha_pin_is_required(self):
        with self.assertRaises(ValueError):
            check_release_workflow(self.workflow.replace(
                "item.get('workflow_run', {}).get('head_sha') == sys.argv[3]",
                "True", 1))

    def test_no_existing_asset_overwrite(self):
        with self.assertRaises(ValueError):
            check_release_workflow(self.workflow.replace(
                'gh release create "$TAG" "dist/$NAME" --verify-tag',
                'gh release upload "$TAG" "dist/$NAME" --clobber', 1))

    def test_connected_native_gate_cannot_be_removed(self):
        with self.assertRaises(ValueError):
            check_release_workflow(self.workflow.replace(
                "python3 scripts/verify_connected_release_gate.py jobs", "echo skipped", 1))

    def test_source_suite_runs_on_every_build(self):
        build = BUILDER.read_text(encoding="utf-8")
        self.assertIn("run: python3 -m unittest discover -s scripts -p 'test_verified_master_publisher.py' -v", build)
        self.assertIn("run: python3 -m unittest discover -s scripts -p 'test_connected_release_gate.py' -v", build)
        self.assertIn("python3 scripts/verify_immutable_release_jar.py", build)


class RawJarIntegrityTest(unittest.TestCase):
    @staticmethod
    def fixture(folder: Path, java_major: int = 65) -> Path:
        path = folder / "SF_MagicExpansion1.1.20.jar"
        header = b"\xca\xfe\xba\xbe\x00\x00" + java_major.to_bytes(2, "big")
        with zipfile.ZipFile(path, "w") as jar:
            jar.writestr("plugin.yml",
                "name: magicexpansion\nversion: '1.1.20'\n"
                "main: io.Yomicer.magicExpansion.MagicExpansion\n"
                "api-version: '1.21.11'\n")
            jar.writestr("io/Yomicer/magicExpansion/MagicExpansion.class", header)
        return path

    def test_canonical_synthetic_jar_passes(self):
        with tempfile.TemporaryDirectory() as temp:
            file = self.fixture(Path(temp))
            sha = hashlib.sha256(file.read_bytes()).hexdigest()
            verify_jar(file, "1.1.20", sha)

    def test_tampered_raw_jar_is_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            file = self.fixture(Path(temp))
            with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
                verify_jar(file, "1.1.20", "0" * 64)

    def test_newer_than_java21_class_is_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            file = self.fixture(Path(temp), java_major=69)
            with self.assertRaisesRegex(ValueError, "newer than 21"):
                verify_jar(file, "1.1.20", hashlib.sha256(file.read_bytes()).hexdigest())

    def test_wrong_tag_version_is_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            file = self.fixture(Path(temp))
            with self.assertRaises(ValueError):
                verify_jar(file, "1.0.4", hashlib.sha256(file.read_bytes()).hexdigest())


if __name__ == "__main__":
    unittest.main()
