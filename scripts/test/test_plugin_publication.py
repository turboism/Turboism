"""Same-source Plugin Directory publication discovery for the product promotion step."""

import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RELEASE_SCRIPTS = str(ROOT / "scripts/release")
if RELEASE_SCRIPTS not in sys.path:
    sys.path.insert(0, RELEASE_SCRIPTS)

from turboism_release.plugin_publication import (
    PluginPublicationError,
    find_staged_candidate,
    market_artifact_name,
    publication_command,
    wait_for_publication,
)

SOURCE_SHA = "4b6fc9778b0d4fc5fdb0c92d5f110ca719a161f0"
RUN_ID = "46579721480"


def run_payload(status="completed", conclusion="success", attempt=1, run_id=RUN_ID):
    return {
        "id": int(run_id),
        "run_attempt": attempt,
        "path": ".github/workflows/publish-selected-plugins.yml",
        "name": "Plugin release candidate",
        "event": "push",
        "head_branch": "main",
        "head_sha": SOURCE_SHA,
        "status": status,
        "conclusion": conclusion,
        "repository": {"full_name": "turboism/Turboism"},
        "head_repository": {"full_name": "turboism/Turboism"},
    }


class FakeGitHub:
    def __init__(self, runs, artifacts, transitions=None, run_statuses=None):
        self.runs = list(runs)
        self.artifacts = artifacts
        self.transitions = transitions or []
        self.run_statuses = list(run_statuses or [])
        self.paths = []

    def api(self, path, **kwargs):
        self.paths.append(path)
        if path.startswith("actions/workflows/"):
            if self.transitions:
                return {"workflow_runs": self.transitions.pop(0)}
            return {"workflow_runs": self.runs}
        if path.endswith("/artifacts?per_page=100"):
            return {"total_count": len(self.artifacts), "artifacts": self.artifacts}
        if path.startswith("actions/runs/"):
            if not self.run_statuses:
                raise AssertionError("unexpected run status poll " + path)
            status = self.run_statuses.pop(0)
            if status is None and kwargs.get("optional"):
                return None
            return status
        raise AssertionError("unexpected API path " + path)


def artifact(expired=False):
    name = market_artifact_name(SOURCE_SHA, RUN_ID, 1)
    return {"name": name, "expired": expired}


class PluginPublicationTest(unittest.TestCase):
    def resolve(self, github, **kwargs):
        return find_staged_candidate(
            github, SOURCE_SHA, sleep=lambda _seconds: None, clock=lambda: 0.0, **kwargs
        )

    def test_staged_candidate_selects_the_market_bundle(self):
        github = FakeGitHub([run_payload()], [artifact()])
        staged = self.resolve(github)
        self.assertEqual(
            staged,
            {
                "runId": RUN_ID,
                "runAttempt": 1,
                "artifact": market_artifact_name(SOURCE_SHA, RUN_ID, 1),
            },
        )

    def test_successful_candidate_without_bundle_publishes_nothing(self):
        self.assertIsNone(self.resolve(FakeGitHub([run_payload()], [])))

    def test_failed_candidate_fails_closed(self):
        github = FakeGitHub([run_payload(conclusion="failure")], [artifact()])
        with self.assertRaises(PluginPublicationError):
            self.resolve(github)

    def test_expired_bundle_fails_closed(self):
        github = FakeGitHub([run_payload()], [artifact(expired=True)])
        with self.assertRaises(PluginPublicationError):
            self.resolve(github)

    def test_running_candidate_is_awaited(self):
        github = FakeGitHub(
            [],
            [artifact()],
            transitions=[[run_payload(status="in_progress", conclusion=None)], [run_payload()]],
        )
        staged = self.resolve(github)
        self.assertEqual(staged["runId"], RUN_ID)

    def test_missing_candidate_dispatches_once_and_polls(self):
        github = FakeGitHub(
            [],
            [artifact()],
            transitions=[[], [run_payload(status="queued", conclusion=None)], [run_payload()]],
        )
        dispatches = []
        staged = self.resolve(github, dispatch=lambda: dispatches.append(1))
        self.assertEqual(len(dispatches), 1)
        self.assertEqual(staged["runId"], RUN_ID)

    def test_dry_run_does_not_wait_for_a_running_candidate(self):
        github = FakeGitHub([run_payload(status="in_progress", conclusion=None)], [artifact()])
        self.assertIsNone(self.resolve(github, settle=False))

    def test_publication_wait_tolerates_a_not_yet_visible_run(self):
        github = FakeGitHub(
            [],
            [],
            run_statuses=[
                None,
                {"status": "in_progress", "conclusion": None},
                {"status": "completed", "conclusion": "success"},
            ],
        )
        wait_for_publication(github, RUN_ID, sleep=lambda _seconds: None, clock=lambda: 0.0)
        self.assertEqual(len(github.paths), 3)

    def test_publication_wait_rejects_a_failed_publisher(self):
        github = FakeGitHub([], [], run_statuses=[{"status": "completed", "conclusion": "failure"}])
        with self.assertRaises(PluginPublicationError):
            wait_for_publication(github, RUN_ID, sleep=lambda _seconds: None, clock=lambda: 0.0)

    def test_publication_command_publishes_plugins_only(self):
        command = publication_command(RUN_ID, 1, SOURCE_SHA)
        self.assertIn("candidate_run_id=" + RUN_ID, command)
        self.assertIn("candidate_run_attempt=1", command)
        self.assertIn("framework_publish=none", command)
        self.assertIn("confirmation=publish-github-only:" + SOURCE_SHA, command)


if __name__ == "__main__":
    unittest.main()
