"""Publish staged Plugin Directory candidates with the framework release of the same source."""

from __future__ import annotations

import time
from collections.abc import Callable
from typing import Any

from .contracts import ReleaseError
from .promotion import REPOSITORY, validate_run

PLUGIN_WORKFLOW_FILE = "publish-selected-plugins.yml"
PUBLISHER_WORKFLOW = "release-github-only.yml"
MAIN_BRANCH = "main"
COMPLETED_STATUS = "completed"
SUCCESS_CONCLUSION = "success"
MARKET_ARTIFACT_PREFIX = "turboism-market-release-"
RUN_DISCOVERY_LIMIT = 20
ARTIFACT_PAGE_SIZE = 100
POLL_MIN_SECONDS = 15.0
POLL_MAX_SECONDS = 60.0
CANDIDATE_WAIT_SECONDS = 1800.0
PUBLICATION_WAIT_SECONDS = 3600.0
FRAMEWORK_PUBLISH_NONE = "none"

Sleep = Callable[[float], None]
Clock = Callable[[], float]


class PluginPublicationError(ReleaseError):
    """A same-source plugin candidate blocks or changes the framework publication."""


def market_artifact_name(source_sha: str, run_id: str, attempt: int) -> str:
    """Name of the immutable bundle that carries staged plugin JARs and the sidecar."""
    return f"{MARKET_ARTIFACT_PREFIX}{source_sha}-{run_id}-{attempt}"


def publication_command(run_id: str, attempt: int, source_sha: str) -> list[str]:
    """Protected publisher invocation that publishes the Plugin Directory catalog only."""
    return [
        "gh",
        "workflow",
        "run",
        PUBLISHER_WORKFLOW,
        "--repo",
        REPOSITORY,
        "--ref",
        MAIN_BRANCH,
        "-f",
        "candidate_run_id=" + str(run_id),
        "-f",
        "candidate_run_attempt=" + str(attempt),
        "-f",
        "source_sha=" + source_sha,
        "-f",
        "confirmation=publish-github-only:" + source_sha,
        "-f",
        "framework_publish=" + FRAMEWORK_PUBLISH_NONE,
    ]


def candidate_command() -> list[str]:
    """Plugin candidate invocation for a source commit that has none yet."""
    return [
        "gh",
        "workflow",
        "run",
        PLUGIN_WORKFLOW_FILE,
        "--repo",
        REPOSITORY,
        "--ref",
        MAIN_BRANCH,
    ]


def _poll_delay(clock: Clock, deadline: float) -> float:
    remaining = max(0.0, deadline - clock())
    return min(POLL_MAX_SECONDS, max(POLL_MIN_SECONDS, remaining / 4.0))


def _plugin_runs(github: Any, source_sha: str) -> list[dict]:
    listing = github.api(
        f"actions/workflows/{PLUGIN_WORKFLOW_FILE}/runs"
        f"?branch={MAIN_BRANCH}&head_sha={source_sha}&per_page={RUN_DISCOVERY_LIMIT}"
    )
    runs = listing.get("workflow_runs") if isinstance(listing, dict) else None
    if not isinstance(runs, list):
        raise PluginPublicationError("Unable to list plugin candidate runs for this commit")
    return [run for run in runs if isinstance(run, dict)]


def _newest(runs: list[dict]) -> dict:
    return max(runs, key=lambda run: (int(run.get("id") or 0), int(run.get("run_attempt") or 0)))


def _market_artifact_state(github: Any, run_id: str, artifact_name: str) -> str:
    """Report whether the staged bundle is present, expired, or absent for one candidate."""
    payload = github.api(f"actions/runs/{run_id}/artifacts?per_page={ARTIFACT_PAGE_SIZE}")
    artifacts = payload.get("artifacts") if isinstance(payload, dict) else None
    total = payload.get("total_count") if isinstance(payload, dict) else None
    if not isinstance(artifacts, list) or not isinstance(total, int) or total > len(artifacts):
        raise PluginPublicationError("Unable to enumerate plugin candidate artifacts")
    for artifact in artifacts:
        if isinstance(artifact, dict) and artifact.get("name") == artifact_name:
            return "expired" if artifact.get("expired") is True else "present"
    return "missing"


def find_staged_candidate(
    github: Any,
    source_sha: str,
    *,
    dispatch: Callable[[], None] | None = None,
    sleep: Sleep = time.sleep,
    clock: Clock = time.monotonic,
    settle: bool = True,
) -> dict[str, Any] | None:
    """Return the staged plugin candidate for one source commit, or None when nothing is staged.

    The newest candidate decides the outcome. A failed candidate fails closed, because a
    framework release must not ship plugin content that never reached the Plugin Directory.
    """
    dispatched = False
    deadline = clock() + CANDIDATE_WAIT_SECONDS
    while True:
        runs = _plugin_runs(github, source_sha)
        if not runs:
            if dispatch is None:
                return None
            if not dispatched:
                dispatch()
                dispatched = True
            elif clock() >= deadline:
                raise PluginPublicationError(
                    f"Plugin candidate for {source_sha} did not start before the publication deadline"
                )
        else:
            candidate = _newest(runs)
            run_id = str(candidate.get("id") or "")
            attempt = candidate.get("run_attempt")
            if candidate.get("status") == COMPLETED_STATUS:
                if candidate.get("conclusion") != SUCCESS_CONCLUSION:
                    raise PluginPublicationError(
                        f"Plugin candidate run {run_id} concluded {candidate.get('conclusion')}; "
                        "re-run it or publish with --plugins none"
                    )
                validate_run(candidate, run_id, source_sha, attempt)
                if not isinstance(attempt, int) or isinstance(attempt, bool):
                    raise PluginPublicationError(
                        f"Plugin candidate run {run_id} has invalid run_attempt"
                    )
                artifact = market_artifact_name(source_sha, run_id, attempt)
                state = _market_artifact_state(github, run_id, artifact)
                if state == "expired":
                    raise PluginPublicationError(
                        f"Plugin candidate run {run_id} bundle expired; re-run the plugin candidate"
                    )
                if state == "missing":
                    return None
                return {"runId": run_id, "runAttempt": attempt, "artifact": artifact}
            if clock() >= deadline:
                raise PluginPublicationError(
                    f"Plugin candidate run {run_id} did not finish before the publication deadline"
                )
            if not settle:
                return None
        if clock() >= deadline:
            raise PluginPublicationError(
                f"Plugin candidate for {source_sha} did not settle before the publication deadline"
            )
        sleep(_poll_delay(clock, deadline))


def wait_for_publication(
    github: Any,
    run_id: str,
    *,
    sleep: Sleep = time.sleep,
    clock: Clock = time.monotonic,
) -> None:
    """Block until the protected publisher run finishes; a non-success conclusion fails.

    A freshly dispatched run is briefly absent from the API, so a missing run is retried
    until the deadline instead of failing the publication.
    """
    deadline = clock() + PUBLICATION_WAIT_SECONDS
    while True:
        run = github.api(f"actions/runs/{run_id}", optional=True)
        status = run.get("status") if isinstance(run, dict) else None
        if status == COMPLETED_STATUS:
            conclusion = run.get("conclusion")
            if conclusion != SUCCESS_CONCLUSION:
                raise PluginPublicationError(
                    f"Plugin Directory publication run {run_id} concluded {conclusion}"
                )
            return
        if clock() >= deadline:
            raise PluginPublicationError(
                f"Plugin Directory publication run {run_id} did not finish before the deadline"
            )
        sleep(_poll_delay(clock, deadline))
