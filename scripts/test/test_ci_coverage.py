#!/usr/bin/env python3
"""Structural CI coverage contract: workflow execution, manifest gate graph and sources.

The gate graph is read from `gradle/gates.txt`, the manifest `gradle/verification.gradle.kts`
registers the aggregates from, so gate membership has exactly one statement. The Kotlin in the gate
scripts is still tokenized for one purpose only: the inventory of commands a gate executes, which is
how test-source coverage is proven.
"""

from __future__ import annotations

import ast
import fnmatch
import json
import re
import shlex
import subprocess
import sys
import textwrap
import unittest
from pathlib import Path
from typing import NamedTuple

import yaml

ROOT = Path(__file__).resolve().parents[2]
TOKEN = re.compile(
    r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|/\*[\s\S]*?\*/|//[^\n]*|[A-Za-z_][\w:.-]*|[^\s]'
)
REGISTER = re.compile(
    r"(?:val\s+(\w+)\s+by\s+tasks\.registering(?:\([^\n]*?\))?"
    r'|tasks\.(?:register|named)(?:<[^>]+>)?\("([^"\n]+)"[^\n]*?\)|([A-Za-z_]\w*)\.configure)\s*\{'
)


def balanced(tokens: list[str], start: int, opening: str, closing: str) -> int:
    depth = 1
    for index in range(start + 1, len(tokens)):
        depth += (tokens[index] == opening) - (tokens[index] == closing)
        if depth == 0:
            return index
    raise AssertionError(f"unclosed {opening}")


def kotlin_tokens(text: str) -> list[str]:
    return [t for t in TOKEN.findall(text) if not t.startswith(("//", "/*"))]


def task_bodies(text: str) -> dict[str, list[str]]:
    bodies: dict[str, list[str]] = {}
    # Comments are removed before locating declarations; strings stay atomic when
    # matching braces, so embedded Java/shell fixtures cannot truncate a task.
    text = re.sub(
        r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|/\*[\s\S]*?\*/|//[^\n]*',
        lambda m: "" if m[0].startswith(("//", "/*")) else m[0],
        text,
    )
    for match in REGISTER.finditer(text):
        tokens = kotlin_tokens(text[match.end() - 1 :])
        end = balanced(tokens, 0, "{", "}")
        bodies.setdefault(match[1] or match[2] or match[3], []).extend(tokens[1:end])
    return bodies


def dependency_graph(bodies: dict[str, list[str]]) -> dict[str, set[str]]:
    """Edges between two non-aggregate tasks, read from the script that wires them.

    Aggregate membership comes from the manifest; this is the leaf wiring a member's own
    helper tasks keep local, and the contract needs it to see what a gate really runs.
    """
    graph = {}
    for name, tokens in bodies.items():
        edges = set()
        for index, token in enumerate(tokens[:-1]):
            if token == "dependsOn" and tokens[index + 1] == "(":
                end = balanced(tokens, index + 1, "(", ")")
                edges.update(
                    t.strip('"')
                    for t in tokens[index + 2 : end]
                    if t.strip('"') in bodies or t.startswith('":')
                )
        graph[name] = edges
    return graph


GATES_MANIFEST = Path("gradle/gates.txt")
MAIN_RULESET_CONFIG = Path("tooling/rulesets/main-ruleset.json")
# A first-party plugin module in settings.gradle.kts, and the two distribution rosters that decide
# where it ships. The market manifest must select the same plugins as the market roster. Includes
# are written without a leading colon (`"plugins:demo"`); rosters always carry one.
PLUGIN_INCLUDE = re.compile(r'"(?::)?plugins:([\w-]+)"')
RELEASE_ROSTER = "packaging/release-plugins.txt"
MARKET_ROSTER = "packaging/market-plugins.txt"
MARKET_MANIFEST = "packaging/market-plugins.json"
DEVELOPMENT_ONLY = "development-only"
PUBLISHED_DELIVERY = frozenset({"bundled", "store-candidate"})


class Aggregate(NamedTuple):
    """One declared aggregate gate, in declaration order."""

    name: str
    group: str
    owner: str
    harm: str
    description: str
    release_flags: bool
    require_xvfb: bool
    members: tuple[str, ...]


class Route(NamedTuple):
    """Why a gate is not an aggregate member."""

    task: str
    kind: str
    reason: str
    documentation: str


class Manifest(NamedTuple):
    """The parsed manifest: declaration order, aggregates and routes."""

    aggregates: dict[str, Aggregate]
    order: tuple[str, ...]
    routes: dict[str, Route]

    def is_routed(self, task: str) -> bool:
        return task in self.routes


def strip_comment(line: str) -> str:
    quoted = False
    for index, character in enumerate(line):
        if character == '"':
            quoted = not quoted
        elif character == "#" and not quoted:
            return line[:index]
    return line


def split_words(text: str) -> list[str]:
    """Whitespace split that keeps `key="value with spaces"` atomic."""
    words: list[str] = []
    current: list[str] = []
    quoted = False
    for character in text:
        if character == '"':
            quoted = not quoted
        if not quoted and character.isspace():
            if current:
                words.append("".join(current))
                current = []
            continue
        current.append(character)
    if current:
        words.append("".join(current))
    return words


def parse_manifest(source: str, path: str = str(GATES_MANIFEST)) -> Manifest:
    """Parse the manifest, failing closed on every malformed line at once.

    This mirrors `dev.turboism.gradle.internal.GateManifest`: the Java reader registers the tasks
    from the same file, so both must accept and reject exactly the same declarations.
    """
    declared: dict[str, dict] = {}
    members: dict[str, list[str]] = {}
    routes: dict[str, Route] = {}
    problems: list[str] = []
    for number, raw in enumerate(source.splitlines(), 1):
        where = f"{path}:{number}"
        line = strip_comment(raw).strip()
        if not line:
            continue
        words = split_words(line)
        directive = words[0]
        if len(words) < 2:
            problems.append(f'{where}: "{directive}" needs a name')
            continue
        name = words[1]
        attributes: dict[str, str] = {}
        flags: set[str] = set()
        if directive not in ("aggregate", "member", "manual", "opt-in", "orphan"):
            problems.append(f'{where}: unknown directive "{directive}"')
            continue
        for word in words[2:]:
            key, separator, value = word.partition("=")
            if not separator:
                flags.add(word)
            elif len(value) < 2 or not value.startswith('"') or not value.endswith('"'):
                problems.append(f'{where}: "{word}" must be written as {key}="value"')
            else:
                attributes.setdefault(key, value[1:-1])
        if directive == "aggregate":
            if name in declared:
                problems.append(f'{where}: aggregate "{name}" is declared twice')
                continue
            declared[name] = {"attributes": attributes, "flags": flags, "where": where}
        elif directive == "member":
            if len(words) < 3:
                problems.append(f'{where}: member of "{name}" names no task')
                continue
            members.setdefault(name, []).append(words[2])
        else:
            reason = attributes.get("reason", "")
            if not reason:
                problems.append(f'{where}: {directive} route for "{name}" is missing reason')
            if name in routes:
                problems.append(f'{where}: "{name}" is already routed')
            routes[name] = Route(name, directive, reason, attributes.get("doc", ""))
    for aggregate_name in sorted(members):
        if aggregate_name not in declared:
            problems.append(f'{path}: member belongs to undeclared aggregate "{aggregate_name}"')
    aggregates: dict[str, Aggregate] = {}
    for name, declaration in declared.items():
        attributes = declaration["attributes"]
        for attribute in ("group", "owner", "harm", "description"):
            if not attributes.get(attribute):
                problems.append(
                    f'{declaration["where"]}: aggregate "{name}" is missing {attribute}'
                )
        aggregates[name] = Aggregate(
            name,
            attributes.get("group", ""),
            attributes.get("owner", ""),
            attributes.get("harm", ""),
            attributes.get("description", ""),
            "release-flags" in declaration["flags"],
            "require-xvfb" in declaration["flags"],
            tuple(members.get(name, ())),
        )
    for route in routes.values():
        if any(route.task in aggregate.members for aggregate in aggregates.values()):
            problems.append(f'{path}: routed task "{route.task}" is also an aggregate member')
    if problems:
        raise AssertionError("malformed gate manifest:\n  " + "\n  ".join(problems))
    return Manifest(aggregates, tuple(declared), routes)


def load_manifest(root: Path) -> Manifest:
    return parse_manifest((root / GATES_MANIFEST).read_text(encoding="utf-8"), str(GATES_MANIFEST))


def aggregate_graph(manifest: Manifest) -> dict[str, set[str]]:
    """Declared membership as a graph: a member that is not an aggregate is a leaf."""
    return {name: set(aggregate.members) for name, aggregate in manifest.aggregates.items()}


def reachable(graph: dict[str, set[str]], roots: set[str]) -> set[str]:
    seen = set()
    pending = list(roots)
    while pending:
        name = pending.pop()
        if name not in seen:
            seen.add(name)
            pending.extend(graph.get(name, ()))
    return seen


SIMULATION_FLAGS = {
    "-s",
    "--simulate",
    "--just-print",
    "--dry-run",
    "--recon",
    "--no-act",
    "-d",
    "--download-only",
}


def is_xvfb_install_line(line: str) -> bool:
    if any(x in line for x in ("&&", "||", ";", "`", "$(", "|")):
        return False
    try:
        tokens = shlex.split(line, comments=True)
    except ValueError:
        return False
    if not tokens:
        return False
    cmd_start = 1 if tokens[0] == "sudo" else 0
    if cmd_start < len(tokens) and tokens[cmd_start] in ("apt", "apt-get"):
        sub_tokens = tokens[cmd_start + 1 :]
        subcmd = next((t for t in sub_tokens if not t.startswith("-")), None)
        if subcmd == "install" and "xvfb" in sub_tokens:
            return not any(flag in sub_tokens for flag in SIMULATION_FLAGS)
    return False


# Aggregates a workflow may launch directly. `checkReleasePackaging` is the
# separately invocable release-only gate; the formal candidate keeps the complete
# `checkRelease` gate. These four names are the contract's expectation of the manifest,
# not a copy of it: `check_manifest` asserts gradle/gates.txt declares them.
GATE_TASKS = ("devCheck", "checkCompletedCommit", "checkReleasePackaging", "checkRelease")
ORDINARY_GATES = frozenset({"devCheck", "checkCompletedCommit"})
PR_FAST_GATE = "devCheck"
BUILDSRC_TEST_TASK = ":buildSrc:test"
BUILDSRC_SPOTLESS_TASK = ":buildSrc:spotlessCheck"
PR_EVENT_CONDITION = "github.event_name == 'pull_request'"
COMPLETED_COMMIT_EVENT_CONDITION = (
    "github.event_name == 'push' || github.event_name == 'merge_group'"
)
NON_PR_EVENT_CONDITION = "github.event_name != 'pull_request'"
PR_CONCURRENCY_CANCEL = "${{ github.event_name == 'pull_request' }}"
PUSH_SHA_CONCURRENCY_TOKEN = "github.event_name == 'push' && github.sha || github.ref"
AFFECTED_TEST_SELECTOR = "scripts/select_affected_tests.py"
PR_TASK_ARRAY = "${TASKS[@]}"
MAIN_SAFE_CONCURRENCY_WORKFLOWS = (
    "ci.yml",
    "commit-hygiene-sync.yml",
    "remote-hygiene.yml",
    "unified-channel-checks.yml",
)
SHA_ISOLATED_PUSH_CONCURRENCY_WORKFLOWS = (
    "ci.yml",
    "remote-hygiene.yml",
)
HISTORY_BOUNDARY_WORKFLOWS = (
    ("remote-hygiene.yml", "hashFiles('scripts/check_remote_hygiene.py')"),
    ("release.yml", "hashFiles('scripts/check_remote_hygiene.py')"),
    ("publish-selected-plugins.yml", "hashFiles('scripts/check_remote_hygiene.py')"),
    ("release-github-only.yml", "hashFiles('release-tools/scripts/check_remote_hygiene.py')"),
)
CI_EVENT_PARTITIONS = frozenset({PR_EVENT_CONDITION, COMPLETED_COMMIT_EVENT_CONDITION})
FORBIDDEN_BROAD_CHANNEL_PATHS = frozenset({"release-notes/**", "runtime/**", "scripts/test/**"})
PACKAGING_GATE = "checkReleasePackaging"
FORMAL_RELEASE_GATE = "checkRelease"
ALLOWED_GATE_ARGS = frozenset(
    {
        *GATE_TASKS,
        BUILDSRC_TEST_TASK,
        BUILDSRC_SPOTLESS_TASK,
        "--no-daemon",
        "--offline",
        "--console=plain",
        "--init-script",
        "gradle/init-ci-cache.gradle.kts",
        "--stacktrace",
        "--continue",
    }
)
# Both release gates bind a resolved installer identity and the release flag; only
# the formal candidate gate must also execute under the pinned Xvfb display.
RELEASE_FLAGS = (PACKAGING_GATE, FORMAL_RELEASE_GATE)
XVFB_GATES = (FORMAL_RELEASE_GATE,)


def gate_options(manifest: Manifest) -> dict[str, dict[str, bool]]:
    """The display and identity requirements the manifest declares, per launched gate."""
    return {
        gate: {
            "release_flags": manifest.aggregates[gate].release_flags,
            "require_xvfb": manifest.aggregates[gate].require_xvfb,
        }
        for gate in GATE_TASKS
        if gate in manifest.aggregates
    }


def gate_commands(
    document: dict,
    gate: str | None = None,
    *,
    release_flags: bool = False,
    require_xvfb: bool = False,
    allow_event_partition: bool = False,
) -> list[list[str]]:
    """Validate deterministic Gradle aggregate invocations and return their arguments.

    `gate=None` collects every aggregate invocation. A release gate additionally has
    to bind an explicit installer identity (`-PinstallerVersion` that comes from the
    resolved build identity, never a literal) plus `-PturboismRelease=true`; the
    formal candidate gate also has to execute under the pinned Xvfb display.
    """
    commands: list[list[str]] = []
    for job in document.get("jobs", {}).values():
        assert not job.get("continue-on-error"), "CI job must propagate failures"
        xvfb_installed = False
        for step in job.get("steps", []):
            if "run" not in step:
                continue
            step_condition = step.get("if")
            is_unconditional_step = not step_condition and not step.get("continue-on-error")
            for line in step["run"].replace("\\\n", " ").splitlines():
                if is_unconditional_step and is_xvfb_install_line(line):
                    xvfb_installed = True
                if "./gradlew" not in line:
                    continue
                tokens = shlex.split(line, comments=True)
                if not tokens or "./gradlew" not in tokens:
                    continue
                if gate is None:
                    if (
                        not any(name in tokens for name in GATE_TASKS)
                        and BUILDSRC_TEST_TASK not in tokens
                        and PR_TASK_ARRAY not in tokens
                    ):
                        continue
                elif gate not in tokens:
                    continue
                assert not step.get("continue-on-error"), "conditional gate"
                if step_condition:
                    assert allow_event_partition and step_condition in CI_EVENT_PARTITIONS, (
                        "conditional gate"
                    )
                assert require_xvfb or not job.get("if"), "conditional CI job"
                assert tokens[0] in ("./gradlew", "xvfb-run"), "gate must execute directly"
                assert not any(x in line for x in ("&&", "||", ";", "`", "$(", "|")), (
                    "shell gate bypass"
                )
                prefix = tokens[: tokens.index("./gradlew")]
                if prefix:
                    index = 1
                    while index < len(prefix):
                        option = prefix[index]
                        assert option in {"-a", "--auto-servernum", "-s", "--server-args"}, (
                            "xvfb must execute Gradle"
                        )
                        index += 2 if option in {"-s", "--server-args"} else 1
                    assert index == len(prefix), "missing xvfb option value"
                if require_xvfb:
                    assert prefix and tokens[0] == "xvfb-run", (
                        "release gate must execute under xvfb-run"
                    )
                    assert "-screen 0 1920x1080x24" in prefix, (
                        "xvfb-run must specify standard screen geometry"
                    )
                    assert xvfb_installed, (
                        "release gate requires xvfb to be installed in a preceding unconditional step"
                    )
                args = tokens[tokens.index("./gradlew") + 1 :]
                assert not any(x in args for x in ("-m", "--dry-run", "-x", "--exclude-task")), (
                    "disabled gate"
                )
                if release_flags:
                    identities = [x for x in args if x.startswith("-PinstallerVersion=")]
                    assert len(identities) == 1, "release gate must bind one installer version"
                    assert "$" in identities[0], (
                        "release gate installer identity must come from the build identity"
                    )
                    assert "-PturboismRelease=true" in args, (
                        "release gate must set -PturboismRelease=true"
                    )
                    args = [
                        x for x in args if x not in identities and x != "-PturboismRelease=true"
                    ]
                assert not any(
                    x.startswith(("-P", "-I", "--exclude-task=", "--tests")) for x in args
                ), "filtered gate"
                allowed_args = ALLOWED_GATE_ARGS
                if step_condition == PR_EVENT_CONDITION:
                    allowed_args = allowed_args | {PR_TASK_ARRAY}
                assert set(args) <= allowed_args, "unexpected gate argument"
                commands.append(args)
    return commands


def workflow_document(root: Path, name: str) -> dict:
    return yaml.safe_load((root / ".github/workflows" / name).read_text(encoding="utf-8"))


def job_runs(job: dict) -> str:
    return "\n".join(step.get("run", "") for step in job.get("steps", []))


def workflow_gates(root: Path, options: dict[str, dict[str, bool]]) -> dict[str, set[str]]:
    """Every aggregate gate each workflow really launches, validated for direct execution."""
    gates = {}
    for path in sorted((root / ".github/workflows").glob("*.yml")):
        document = yaml.safe_load(path.read_text(encoding="utf-8"))
        gates[path.name] = {
            gate
            for gate in GATE_TASKS
            if gate_commands(
                document,
                gate,
                allow_event_partition=(path.name == "ci.yml"),
                **options.get(gate, {}),
            )
        }
    return gates


def check_no_inline_run_expressions(document: dict, workflow_name: str = "<workflow>") -> None:
    """Reject GitHub Actions `${{ ... }}` interpolation inside shell `run:` blocks."""
    offenses: list[str] = []
    for job_name, job in (document.get("jobs") or {}).items():
        if not isinstance(job, dict):
            continue
        for index, step in enumerate(job.get("steps") or []):
            if not isinstance(step, dict):
                continue
            run = step.get("run")
            if not isinstance(run, str) or "${{" not in run:
                continue
            step_label = step.get("name") or f"step[{index}]"
            for line in run.splitlines():
                if "${{" in line:
                    offenses.append(f"{workflow_name} ({job_name} / {step_label}): {line.strip()}")
    assert not offenses, (
        "workflow step `run:` blocks must pass `${{ ... }}` values through `env:`, not inline:\n  "
        + "\n  ".join(offenses)
    )


def check_workflow_run_expressions(root: Path) -> None:
    """Every workflow file keeps `${{ ... }}` expressions out of shell `run:` blocks."""
    for path in sorted((root / ".github/workflows").glob("*.yml")):
        check_no_inline_run_expressions(
            yaml.safe_load(path.read_text(encoding="utf-8")) or {}, path.name
        )


# A full regression suite executes once in the repository; a second copy is
# duplication, not extra coverage.
DEDUP_MARKERS = (
    ("node --test distribution/test/*.test.mjs", "the Node distribution suite"),
    ("wrangler@4.127.0 deploy --dry-run", "the Worker dry-run"),
    ("scripts/check_remote_hygiene.py --worktree", "the worktree hygiene scan"),
)

CHANNEL_SWITCH_CHAIN = ["beta", "nightly", "stable"]


def check_workflow(root: Path, gates: dict[str, set[str]]) -> None:
    workflow = workflow_document(root, "ci.yml")
    triggers = workflow.get("on", workflow.get(True, {}))
    assert "pull_request" in triggers and "merge_group" in triggers and "push" in triggers, (
        "missing ordinary CI event (expected pull_request, merge_group, and push)"
    )
    assert not triggers["pull_request"], "pull requests must not be path/branch filtered"
    assert not triggers["merge_group"], "merge queue groups must not be filtered"
    assert triggers["push"] == {"branches": ["main"]}, "main pushes must run CI"
    assert workflow.get("permissions") == {"contents": "read"}, "CI must be read-only"
    assert "secrets." not in str(workflow["jobs"]["dev-check"]), (
        "ordinary devCheck CI must not consume secrets"
    )
    assert "devCheck" in {job.get("name") for job in workflow["jobs"].values()}, (
        "the required devCheck check name must stay"
    )
    assert gates["ci.yml"] == set(ORDINARY_GATES), (
        f"CI must execute both ordinary aggregates: {sorted(gates['ci.yml'])}"
    )
    ci_commands = gate_commands(workflow, allow_event_partition=True)
    assert any(ORDINARY_GATES <= set(command) for command in ci_commands), (
        "CI must execute both aggregates in one main invocation"
    )
    pr_steps = [
        step
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
        if step.get("if") == PR_EVENT_CONDITION and "./gradlew" in step.get("run", "")
    ]
    completed_steps = [
        step
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
        if step.get("if") == COMPLETED_COMMIT_EVENT_CONDITION and "./gradlew" in step.get("run", "")
    ]
    assert len(pr_steps) == 1 and pr_steps[0]["run"].count("./gradlew") == 1, (
        "PR CI must run the selected checks in one Gradle invocation"
    )
    affected_step = pr_steps[0]
    assert f"{AFFECTED_TEST_SELECTOR} --pr --base" in affected_step["run"]
    assert 'mapfile -t TASKS <<< "$SELECTED"' in affected_step["run"]
    assert [
        "--no-daemon",
        PR_TASK_ARRAY,
        "--console=plain",
        "--init-script",
        "gradle/init-ci-cache.gradle.kts",
    ] in ci_commands, "PR CI must pass the selected tasks and CI cache init script to Gradle"
    assert (
        "github.event.pull_request.base.sha" in str(affected_step.get("env", {}))
        or "github.event.pull_request.base.sha" in affected_step["run"]
    ), "PR affected-module step must diff against github.event.pull_request.base.sha"
    assert any(
        step.get("uses", "").startswith("actions/checkout@")
        and (step.get("with") or {}).get("fetch-depth") == 0
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
    ), (
        "CI checkout must set fetch-depth: 0 so PR base commits are reachable for affected-module diffing"
    )
    assert len(completed_steps) == 1 and all(
        t in completed_steps[0]["run"]
        for t in (*ORDINARY_GATES, BUILDSRC_TEST_TASK, BUILDSRC_SPOTLESS_TASK)
    ), (
        "merge_group and main push CI must run :buildSrc:test, :buildSrc:spotlessCheck, devCheck and checkCompletedCommit in one invocation"
    )
    completed_env = completed_steps[0].get("env") or {}
    sdk_base_ref = str(completed_env.get("TURBOISM_SDK_API_BASE_REF", ""))
    assert "github.event.merge_group.base_sha" in sdk_base_ref, (
        "completed-commit CI step must bind TURBOISM_SDK_API_BASE_REF to github.event.merge_group.base_sha on merge_group"
    )
    gifsicle_steps = [
        step
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
        if step.get("if") == COMPLETED_COMMIT_EVENT_CONDITION and "gifsicle" in step.get("run", "")
    ]
    assert len(gifsicle_steps) == 1, (
        "merge_group and main push CI must install gifsicle before running checkCompletedCommit"
    )
    guard_runs = [
        step
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
        if step.get("run", "").strip() == "python3 scripts/test/test_ci_coverage.py"
    ]
    assert guard_runs and all(
        not step.get("if") and not step.get("continue-on-error") for step in guard_runs
    ), "CI must execute its coverage guard"
    for job in workflow["jobs"].values():
        assert not job.get("permissions"), "job must inherit read-only permissions"

    # One owner per responsibility: the required lane, the release-only delta and the
    # formal candidate. Any other workflow launching an aggregate duplicates a closure.
    assert gates["unified-channel-checks.yml"] == {PACKAGING_GATE}, (
        "unified must execute the release packaging gate and no other closure"
    )
    assert gates["release.yml"] == {FORMAL_RELEASE_GATE}, (
        "release.yml must execute the complete release gate"
    )
    assert {name for name, found in gates.items() if found} == {
        "ci.yml",
        "unified-channel-checks.yml",
        "release.yml",
    }, "an extra workflow executes an aggregate gate"

    for marker, label in DEDUP_MARKERS:
        owners = [
            path.name
            for path in sorted((root / ".github/workflows").glob("*.yml"))
            if marker in path.read_text(encoding="utf-8")
        ]
        assert owners == ["unified-channel-checks.yml"], f"{label} must run exactly once: {owners}"
    unified = workflow_document(root, "unified-channel-checks.yml")
    runs = "\n".join(job_runs(job) for job in unified["jobs"].values())
    # Unique archival responsibility: exact source plus the tag history bundle.
    for marker in ("git archive HEAD", "git bundle create artifacts/history.bundle"):
        assert marker in runs, f"unified must keep its source/history archive: {marker}"
    events = unified.get("on", unified.get(True)) or {}
    for event in ("pull_request", "push"):
        event_paths = set((events.get(event) or {}).get("paths") or [])
        forbidden = sorted(event_paths & FORBIDDEN_BROAD_CHANNEL_PATHS)
        assert not forbidden, (
            f"unified {event} paths must stay scoped to channel/release inputs: {forbidden}"
        )
    check_channel_topology(unified)
    check_main_concurrency(root)
    check_job_timeouts(root)
    check_history_gate(root)
    check_plugin_version_bump_workflow(root)
    release_workflow = workflow_document(root, "release.yml")
    host_table_reusable = workflow_document(root, "host-table-jar-verification.yml")
    check_windows_release_gate(release_workflow)
    check_host_table_jar_verification_gate(workflow, release_workflow, host_table_reusable)
    check_fast_stable_promotion(release_workflow)


def _workflow_path_matches(pattern: str, path: str) -> bool:
    """Match a repository-relative path against a GitHub Actions `paths` glob."""
    regex_parts: list[str] = ["^"]
    index = 0
    length = len(pattern)
    while index < length:
        if pattern.startswith("**/", index):
            regex_parts.append("(?:.+/)?")
            index += 3
        elif pattern[index : index + 2] == "**":
            regex_parts.append(".*")
            index += 2
        elif pattern[index] == "*":
            regex_parts.append("[^/]*")
            index += 1
        elif pattern[index] == "?":
            regex_parts.append("[^/]")
            index += 1
        else:
            regex_parts.append(re.escape(pattern[index]))
            index += 1
    regex_parts.append("$")
    return re.match("".join(regex_parts), path) is not None


def _workflow_paths_cover(paths: list[str], candidate: str) -> bool:
    """Return True if an ordered GitHub Actions `paths` list matches `candidate`."""
    matched = False
    for pattern in paths:
        if pattern.startswith("!"):
            if _workflow_path_matches(pattern[1:], candidate):
                matched = False
        elif _workflow_path_matches(pattern, candidate):
            matched = True
    return matched


def _extract_scope_shared_inputs(scope_run: str) -> tuple[set[str], set[str]]:
    """Extract `shared_exact` and `shared_prefixes` literals from the scope Python heredoc."""
    match = re.search(
        r"python3\s+-\s+<<['\"]?([A-Za-z_]\w*)['\"]?[^\n]*\n(.*?)\n[ \t]*\1[ \t]*(?:\n|\Z)",
        scope_run,
        re.DOTALL,
    )
    assert match, "check-plugin-version-bumps.yml scope step must embed a Python heredoc"
    tree = ast.parse(textwrap.dedent(match.group(2)))
    extracted: dict[str, set[str]] = {}
    for node in ast.walk(tree):
        if not isinstance(node, ast.Assign):
            continue
        for target in node.targets:
            if isinstance(target, ast.Name) and target.id in {"shared_exact", "shared_prefixes"}:
                value = ast.literal_eval(node.value)
                assert isinstance(value, (set, frozenset, list, tuple)) and value, (
                    f"check-plugin-version-bumps.yml scope step {target.id} must be a non-empty string collection"
                )
                assert all(isinstance(item, str) and item for item in value), (
                    f"check-plugin-version-bumps.yml scope step {target.id} must contain only non-empty strings"
                )
                extracted[target.id] = set(value)
    assert "shared_exact" in extracted, (
        "check-plugin-version-bumps.yml scope step must define shared_exact"
    )
    assert "shared_prefixes" in extracted, (
        "check-plugin-version-bumps.yml scope step must define shared_prefixes"
    )
    return extracted["shared_exact"], extracted["shared_prefixes"]


def _check_shared_inputs_covered(
    workflow_name: str,
    trigger_label: str,
    paths: list[str],
    shared_exact: set[str],
    shared_prefixes: set[str],
) -> None:
    """Assert every scope shared_exact and shared_prefixes entry is covered by workflow `paths`."""
    missing_exact = sorted(
        entry for entry in shared_exact if not _workflow_paths_cover(paths, entry)
    )
    assert not missing_exact, (
        f"{workflow_name} {trigger_label} does not cover scope shared_exact entries: {missing_exact}"
    )
    missing_prefixes: list[str] = []
    for prefix in sorted(shared_prefixes):
        normalized = prefix if prefix.endswith("/") else f"{prefix}/"
        if not (
            _workflow_paths_cover(paths, f"{normalized}file")
            and _workflow_paths_cover(paths, f"{normalized}nested/file")
        ):
            missing_prefixes.append(prefix)
    assert not missing_prefixes, (
        f"{workflow_name} {trigger_label} does not cover scope shared_prefixes entries: {missing_prefixes}"
    )


def check_plugin_version_bump_workflow(root: Path) -> None:
    """Guard the path-filtered PR live-catalog version-bump dry-run workflow."""
    workflow = workflow_document(root, "check-plugin-version-bumps.yml")
    publish_workflow = workflow_document(root, "publish-selected-plugins.yml")

    triggers = workflow.get("on", workflow.get(True)) or {}
    assert set(triggers) == {"pull_request"}, (
        "version-bump dry-run workflow must trigger on pull_request only"
    )
    pr_path_list = list((triggers.get("pull_request") or {}).get("paths") or [])
    pr_paths = set(pr_path_list)
    publish_triggers = publish_workflow.get("on", publish_workflow.get(True)) or {}
    publish_path_list = list((publish_triggers.get("push") or {}).get("paths") or [])
    publish_paths = set(publish_path_list)
    missing_paths = sorted(publish_paths - pr_paths)
    assert not missing_paths, (
        f"check-plugin-version-bumps.yml missing publish-selected-plugins.yml paths: {missing_paths}"
    )

    assert workflow.get("permissions") == {"contents": "read"}, (
        "PR catalog dry-run must be read-only"
    )
    assert "secrets." not in str(workflow), "PR catalog dry-run must not consume secrets"
    concurrency = workflow.get("concurrency") or {}
    assert concurrency.get("cancel-in-progress") is True, (
        "PR catalog dry-run must set cancel-in-progress: true"
    )
    publish_concurrency = publish_workflow.get("concurrency") or {}
    assert publish_concurrency.get("cancel-in-progress") is False, (
        "publish-selected-plugins.yml must keep cancel-in-progress: false"
    )

    sha_pin = re.compile(r"^[^@]+@[0-9a-f]{40}$")
    all_steps = [step for job in workflow["jobs"].values() for step in job.get("steps", [])]
    for step in all_steps:
        uses = step.get("uses")
        if uses:
            assert sha_pin.match(uses), f"action must be pinned by full 40-char commit SHA: {uses}"
            assert not uses.startswith("actions/upload-artifact@"), (
                "PR catalog dry-run must not upload artifacts"
            )
    checkout_steps = [
        step for step in all_steps if step.get("uses", "").startswith("actions/checkout@")
    ]
    assert checkout_steps and all(
        (step.get("with") or {}).get("persist-credentials") is False for step in checkout_steps
    ), "PR catalog dry-run checkout must set persist-credentials: false"

    runs = "\n".join(job_runs(job) for job in workflow["jobs"].values())
    for marker in (
        "scripts/release/prepare-market-release.py",
        "--plan",
        "--check-only",
        "--catalog https://plugin.turboism.dev/api/v2/catalog.json",
        "validatePluginMeta verifyFirstPartyPluginMetadata",
        ":jar",
    ):
        assert marker in runs, (
            f"check-plugin-version-bumps.yml lost required command marker: {marker}"
        )

    scope_steps = [step for step in all_steps if step.get("id") == "scope"]
    assert len(scope_steps) == 1, (
        "check-plugin-version-bumps.yml must define a single scope selection step"
    )
    scope_env = scope_steps[0].get("env") or {}
    assert scope_env.get("HEAD_SHA") == "${{ github.event.pull_request.head.sha }}", (
        "check-plugin-version-bumps.yml scope step must pass github.event.pull_request.head.sha as HEAD_SHA"
    )
    scope_run = scope_steps[0].get("run", "")
    assert '"HEAD^1", "HEAD"' in scope_run, (
        "check-plugin-version-bumps.yml scope step must diff HEAD^1..HEAD on synthetic PR merge commits"
    )
    for non_plugin_path in (
        '".github/workflows/check-plugin-version-bumps.yml"',
        '".github/workflows/publish-selected-plugins.yml"',
        '"scripts/release/prepare-market-release.py"',
        '"scripts/test/test_prepare_market_release.py"',
    ):
        assert non_plugin_path not in scope_run, (
            f"check-plugin-version-bumps.yml scope step must not force mode=all on non-plugin file {non_plugin_path}"
        )
    assert '"gradle/gates.txt"' in scope_run and "non_plugin_gradle_exact" in scope_run, (
        "check-plugin-version-bumps.yml scope step must exclude verification-only gradle/gates.txt from mode=all"
    )
    for excluded_governance in (
        '"gradle/boundaries/"',
        '"gradle/verification/"',
        '"gradle/module-boundaries.gradle.kts"',
        '"gradle/architecture-governance.gradle.kts"',
        '"gradle/dependency-inventory.gradle.kts"',
    ):
        assert excluded_governance in scope_run, (
            f"check-plugin-version-bumps.yml scope step must exclude non-plugin governance path {excluded_governance}"
        )
    assert "--base-build-root" in runs, (
        "check-plugin-version-bumps.yml must isolate pre-existing base drift via --base-build-root on mode=all"
    )

    shared_exact, shared_prefixes = _extract_scope_shared_inputs(scope_run)
    assert "gradle/" not in shared_prefixes, (
        "check-plugin-version-bumps.yml must not treat the entire gradle/ tree as shared plugin inputs"
    )
    assert {"gradle/common-java.gradle.kts", "gradle/libs.versions.toml"}.issubset(shared_exact), (
        "check-plugin-version-bumps.yml must keep gradle/common-java.gradle.kts and gradle/libs.versions.toml as shared_exact"
    )
    assert "buildSrc/" in shared_prefixes, (
        "check-plugin-version-bumps.yml must include buildSrc/ in shared_prefixes"
    )
    _check_shared_inputs_covered(
        "check-plugin-version-bumps.yml",
        "on.pull_request.paths",
        pr_path_list,
        shared_exact,
        shared_prefixes,
    )
    publish_runs = "\n".join(job_runs(job) for job in publish_workflow["jobs"].values())
    assert (
        "validatePluginMeta verifyFirstPartyPluginMetadata checkOfficialPluginReadmes"
        in publish_runs
    ), "publish-selected-plugins.yml must run checkOfficialPluginReadmes before staging plugin JARs"

    _check_shared_inputs_covered(
        "publish-selected-plugins.yml",
        "on.push.paths",
        publish_path_list,
        shared_exact,
        shared_prefixes,
    )


def check_fast_stable_promotion(workflow: dict) -> None:
    """Guard the fast Beta-to-Stable job so it stays Stable-only and Beta-verified."""
    jobs = workflow["jobs"]
    fast = jobs["build-fast-stable"]
    assert set(fast["needs"]) == {"preflight", "allocate-build"}, (
        "fast stable job must depend on preflight and allocate-build"
    )
    fast_if = fast.get("if", "")
    for required in (
        "needs.preflight.outputs.should_build == 'true'",
        "needs.preflight.outputs.build_mode == 'fast-stable'",
        "needs.preflight.outputs.channel == 'stable'",
    ):
        assert required in fast_if, f"fast stable job condition lost {required}"
    assert fast.get("permissions") == {"contents": "read", "actions": "read"}, (
        "fast stable job must stay read-only with actions:read for Beta verification"
    )
    runs = job_runs(fast)
    for marker in (
        "scripts/release/product-build.py verify-beta-source",
        "packaging/windows-installer/assemble-release.sh",
        "scripts/release/verify-release.py",
        "scripts/release/prepare-market-release.py",
        "scripts/release/promote-github-release.py candidate-tag",
        "scripts/release/turboism-release.py build",
        "scripts/release/build-identity.py receipt",
    ):
        assert marker in runs, f"fast stable job lost required step: {marker}"
    signing = jobs["sign-framework-update"]
    assert "build-fast-stable" in signing["needs"], (
        "framework signing job must accept fast stable candidates"
    )
    assert "!failure() && !cancelled()" in signing.get("if", ""), (
        "framework signing job must fail closed when either build path fails"
    )


def check_windows_release_gate(workflow: dict) -> None:
    """Keep native file locking and installer cases on every publication path."""
    name = "windows-release-verification"
    jobs = workflow["jobs"]
    # The gate reads the source, never the candidate payload, so it belongs beside the
    # Linux build rather than in front of it. Publication and promotion must wait for it.
    assert name not in jobs["build"]["needs"], (
        "native Windows verification must not serialize the candidate build"
    )
    for gated in ("sign-framework-update", "verify-release-candidate", "publish-nightly"):
        assert name in jobs[gated]["needs"], f"{gated} must wait for native Windows verification"
        condition = jobs[gated].get("if", "")
        assert "!failure()" in condition or f"needs.{name}.result" in condition, (
            f"{gated} must fail closed when native Windows verification fails"
        )
    assert "always()" not in jobs["build"].get("if", ""), (
        "candidate packaging must not ignore gate failure"
    )
    job = jobs[name]
    assert job["runs-on"].startswith("windows-"), "native release verification requires Windows"
    assert job["needs"] == "preflight" and job["if"] == jobs["build"]["if"], (
        "test every channel that produces a candidate"
    )
    assert any(
        step.get("uses", "").startswith("actions/checkout@")
        and step.get("with", {}).get("ref") == "${{ github.sha }}"
        for step in job["steps"]
    ), "native verification must use the exact source revision"
    commands = "\n".join(
        step.get("run", "")
        for step in job["steps"]
        if not step.get("if") and not step.get("continue-on-error")
    )
    for verification in (
        "test-installer-import.ps1",
        "test-bat-integration.ps1",
        "test-shortcut-recovery.ps1",
        "FrameworkInstallationReceiptLoaderTest",
        "FrameworkUpdateApplierTest",
        "FrameworkUpdateNextLaunchTest",
    ):
        assert verification in commands, f"Windows release gate lost {verification}"


def check_host_table_jar_verification_gate(
    ci_workflow: dict, release_workflow: dict, reusable_workflow: dict
) -> None:
    """Ensure the 21-JAR host table verification reusable workflow is fail-closed and wired into CI and release."""
    name = "host-table-jar-verification"
    reusable_ref = "./.github/workflows/host-table-jar-verification.yml"

    reusable_on = reusable_workflow.get("on", reusable_workflow.get(True)) or {}
    assert "workflow_call" in reusable_on, (
        "host-table-jar-verification.yml must be a workflow_call reusable workflow"
    )
    assert "workflow_dispatch" in reusable_on, (
        "host-table-jar-verification.yml must expose an event-driven manual workflow_dispatch dry-run trigger"
    )
    assert "schedule" not in reusable_on, (
        "host-table-jar-verification.yml must remain strictly event-driven with no schedule/cron polling"
    )
    assert reusable_workflow.get("permissions") == {"contents": "read"}, (
        "host-table-jar-verification.yml must keep minimal contents: read permissions"
    )
    reusable_inputs = (reusable_on["workflow_call"] or {}).get("inputs") or {}
    require_token_input = reusable_inputs.get("require_token") or {}
    assert require_token_input.get("default") is True, (
        "host-table-jar-verification.yml must default require_token to true (fail-closed)"
    )
    dispatch_inputs = (reusable_on["workflow_dispatch"] or {}).get("inputs") or {}
    dispatch_require_token = dispatch_inputs.get("require_token") or {}
    assert dispatch_require_token.get("default") is True, (
        "host-table-jar-verification.yml workflow_dispatch must default require_token to true"
    )
    assert "source_sha" not in dispatch_inputs, (
        "host-table-jar-verification.yml workflow_dispatch must bind source_sha to github.sha without arbitrary override"
    )
    reusable_job = reusable_workflow["jobs"].get("verify-host-tables")
    assert reusable_job is not None, (
        "host-table-jar-verification.yml is missing verify-host-tables job"
    )
    reusable_if = str(reusable_job.get("if", ""))
    assert "github.repository == 'turboism/Turboism'" in reusable_if, (
        "host-table-jar-verification.yml must be restricted to turboism/Turboism"
    )
    assert "inputs.source_sha == github.sha" in reusable_if, (
        "host-table-jar-verification.yml must bind inputs.source_sha to github.sha"
    )
    assert "github.event_name == 'workflow_dispatch'" in reusable_if, (
        "host-table-jar-verification.yml must gate manual workflow_dispatch runs explicitly"
    )
    assert "github.ref == 'refs/heads/main'" in reusable_if, (
        "host-table-jar-verification.yml workflow_dispatch must be restricted to refs/heads/main"
    )
    reusable_runs = job_runs(reusable_job)
    for marker in (
        "verifyReviewedCubismArtifacts",
        "checkCubismVersionCoverage",
        "-PturboismRequireCubismJars=true",
    ):
        assert marker in reusable_runs, f"host-table-jar-verification.yml lost {marker}"
    assert "exit 1" in reusable_runs and "REQUIRE_TOKEN" in reusable_runs, (
        "host-table-jar-verification.yml must fail closed when require_token is true and token is missing"
    )
    for summary_marker in (
        "GITHUB_STEP_SUMMARY",
        "CUBISM_HOST_ARTIFACTS_TOKEN",
        "turboism/cubism-host-artifacts",
        "contents: read",
        "gh workflow run host-table-jar-verification.yml --repo turboism/Turboism --ref main",
    ):
        assert summary_marker in reusable_runs, (
            f"host-table-jar-verification.yml step summary guidance lost {summary_marker}"
        )
    assert 'test "$SOURCE_SHA" = "$GITHUB_SHA"' in reusable_runs, (
        "host-table-jar-verification.yml must verify SOURCE_SHA matches GITHUB_SHA"
    )
    assert 'test "$(git rev-parse HEAD)" = "$SOURCE_SHA"' in reusable_runs, (
        "host-table-jar-verification.yml must verify checked-out HEAD matches SOURCE_SHA"
    )
    assert any(
        step.get("uses", "").startswith("actions/checkout@")
        and (step.get("with") or {}).get("repository") == "turboism/cubism-host-artifacts"
        for step in reusable_job.get("steps", [])
    ), "host-table-jar-verification.yml must check out turboism/cubism-host-artifacts"

    ci_job = ci_workflow["jobs"].get(name)
    assert ci_job is not None, f"ci.yml is missing {name}"
    ci_if = str(ci_job.get("if", ""))
    assert "github.repository == 'turboism/Turboism'" in ci_if, (
        "ci.yml host-table-jar-verification must be restricted to turboism/Turboism"
    )
    assert "github.event_name == 'push'" in ci_if, (
        "ci.yml host-table-jar-verification must run on main pushes"
    )
    assert "github.event_name == 'merge_group'" in ci_if, (
        "ci.yml host-table-jar-verification must run on merge_group events"
    )
    assert "github.event.pull_request.head.repo.full_name == github.repository" in ci_if, (
        "ci.yml host-table-jar-verification must skip fork pull requests"
    )
    assert ci_job.get("uses") == reusable_ref, f"ci.yml {name} must call {reusable_ref}"
    assert ci_job.get("secrets") == "inherit", f"ci.yml {name} must use secrets: inherit"
    assert (ci_job.get("with") or {}).get("source_sha") == "${{ github.sha }}", (
        f"ci.yml {name} must pass source_sha: ${{{{ github.sha }}}}"
    )
    assert (ci_job.get("with") or {}).get("require_token") is False, (
        f"ci.yml {name} must pass require_token: false so PRs without the secret rely on devCheck offline gate"
    )

    release_jobs = release_workflow["jobs"]
    assert name in release_jobs, f"release.yml is missing {name}"
    assert name not in release_jobs["build"]["needs"], (
        "host-table-jar-verification must run beside the candidate build, not serialize it"
    )
    for gated in ("sign-framework-update", "verify-release-candidate", "publish-nightly"):
        assert name in release_jobs[gated]["needs"], f"{gated} must wait for {name}"
        condition = release_jobs[gated].get("if", "")
        assert f"needs.{name}.result" in condition, f"{gated} must fail closed when {name} fails"
    rel_job = release_jobs[name]
    assert rel_job["needs"] == "preflight" and rel_job["if"] == release_jobs["build"]["if"], (
        f"release.yml {name} must test every channel that produces a candidate"
    )
    assert rel_job.get("uses") == reusable_ref, f"release.yml {name} must call {reusable_ref}"
    assert rel_job.get("secrets") == "inherit", f"release.yml {name} must use secrets: inherit"
    assert (rel_job.get("with") or {}).get("source_sha") == "${{ github.sha }}", (
        f"release.yml {name} must pass source_sha: ${{{{ github.sha }}}}"
    )
    assert (rel_job.get("with") or {}).get("require_token") is True, (
        f"release.yml {name} must pass literal require_token: true (fail-closed)"
    )


def check_channel_topology(document: dict) -> None:
    """One serial no-clean channel chain and one real per-channel package matrix."""
    chains = {
        name: job
        for name, job in document["jobs"].items()
        if "FrameworkBuildInfoTest" in job_runs(job)
    }
    assert len(chains) == 1, (
        f"the no-clean channel chain must run in exactly one job: {sorted(chains)}"
    )
    job = next(iter(chains.values()))
    assert not job.get("strategy"), "the channel switch chain must not be duplicated per channel"
    found = re.findall(r"-PturboismChannel=([a-z]+)", job_runs(job))
    assert found == CHANNEL_SWITCH_CHAIN, f"the chain must run beta->nightly->stable once: {found}"
    # A QA identity injected first makes the beta/nightly runs fail the channel
    # consistency check instead of exercising a real switch.
    runs = [step.get("run", "") for step in job["steps"]]
    chain = next(index for index, run in enumerate(runs) if "FrameworkBuildInfoTest" in run)
    identity = next(
        (index for index, run in enumerate(runs) if "TURBOISM_BUILD_CHANNEL=" in run), None
    )
    assert identity is None or chain < identity, (
        "the QA identity must be injected after the no-clean channel chain"
    )

    packages = [
        (name, job)
        for name, job in document["jobs"].items()
        if ((job.get("strategy") or {}).get("matrix") or {}).get("channel")
    ]
    assert len(packages) == 1, (
        f"exactly one channel package matrix is allowed: {[n for n, _ in packages]}"
    )
    name, package = packages[0]
    assert package["strategy"]["matrix"]["channel"] == ["stable", "beta", "nightly"], (
        "channel matrix changed"
    )
    assert package.get("if") == NON_PR_EVENT_CONDITION, (
        "three-channel package matrix must run on main pushes only, never on pull requests"
    )
    assert "release-gates" in str(package.get("needs")), (
        "channel packages must consume the shared upstream gate"
    )
    package_runs = job_runs(package)
    for marker in (
        "assemble-release.sh",
        "scripts/release/verify-release.py",
        "scripts/test/verify_built_identity.py",
    ):
        assert marker in package_runs, (
            f"channel packaging lost real artifact verification: {marker}"
        )


def check_main_concurrency(root: Path) -> None:
    """PR-and-main workflows must cancel superseded PR runs only, and isolate main pushes per commit."""
    for name in MAIN_SAFE_CONCURRENCY_WORKFLOWS:
        document = workflow_document(root, name)
        concurrency = document.get("concurrency") or {}
        assert concurrency.get("cancel-in-progress") == PR_CONCURRENCY_CANCEL, (
            f"{name} must set concurrency.cancel-in-progress to {PR_CONCURRENCY_CANCEL!r} "
            f"so main push builds queue instead of cancelling; got {concurrency.get('cancel-in-progress')!r}"
        )
        if name in SHA_ISOLATED_PUSH_CONCURRENCY_WORKFLOWS:
            group = str(concurrency.get("group", ""))
            assert PUSH_SHA_CONCURRENCY_TOKEN in group, (
                f"{name} must isolate main push concurrency per github.sha "
                f"({PUSH_SHA_CONCURRENCY_TOKEN!r}) so rapid merges cannot evict queued runs; "
                f"got {group!r}"
            )


def check_job_timeouts(root: Path) -> None:
    """Every runner job across .github/workflows/ must declare an explicit timeout-minutes."""
    missing: list[str] = []
    for path in sorted((root / ".github/workflows").glob("*.yml")):
        document = yaml.safe_load(path.read_text(encoding="utf-8"))
        for job_name, job in (document.get("jobs") or {}).items():
            if "runs-on" not in job:
                continue
            timeout = job.get("timeout-minutes")
            if isinstance(timeout, bool) or not isinstance(timeout, int) or timeout <= 0:
                missing.append(f"{path.name}:{job_name} (timeout-minutes={timeout!r})")
    assert not missing, "runner jobs missing explicit positive timeout-minutes: " + ", ".join(
        missing
    )


def check_history_gate(root: Path) -> None:
    """The required history gate scans reachable history and rotates its boundary cache."""
    document = workflow_document(root, "remote-hygiene.yml")
    triggers = document.get("on", document.get(True)) or {}
    assert "pull_request" in triggers, "history hygiene must gate every pull request"
    assert "merge_group" in triggers and not triggers["merge_group"], (
        "history hygiene must gate every merge_group without filters"
    )
    assert triggers.get("push") == {"branches": ["main"]}, (
        "history hygiene push trigger must target main only to avoid duplicate PR branch runs"
    )
    job = next(iter(document["jobs"].values()))
    assert job.get("name") == "scan reachable history", "the required history check name must stay"
    assert "scripts/check_remote_hygiene.py --all" in job_runs(job), (
        "the history gate must scan reachable history"
    )
    for name, fingerprint in HISTORY_BOUNDARY_WORKFLOWS:
        steps = [
            step
            for job in workflow_document(root, name)["jobs"].values()
            for step in job.get("steps", [])
        ]
        assert any("--boundary-file" in step.get("run", "") for step in steps), (
            f"{name} must consume the verified boundary file"
        )
        cache = next(
            step
            for step in steps
            if "remote-hygiene-boundary.json" in str((step.get("with") or {}).get("path", ""))
        )
        key, restore = str(cache["with"]["key"]), str(cache["with"].get("restore-keys", ""))
        for token in (fingerprint, "github.sha", "github.run_id", "github.run_attempt"):
            assert token in key, (
                f"{name} boundary cache key must include {token} to rotate per commit and run"
            )
        assert fingerprint in restore, (
            f"{name} boundary cache must restore by the rules fingerprint"
        )


def check_main_ruleset_merge_queue_contract(
    root: Path,
    ruleset_config: dict | None = None,
    workflows: dict[str, dict] | None = None,
) -> None:
    """Every required status check in protect-main must have an unfiltered merge_group workflow."""
    if ruleset_config is None:
        ruleset_path = root / MAIN_RULESET_CONFIG
        assert ruleset_path.is_file(), (
            f"missing declarative main ruleset config: {MAIN_RULESET_CONFIG}"
        )
        ruleset_config = json.loads(ruleset_path.read_text(encoding="utf-8"))

    baseline = ruleset_config.get("baseline") or {}
    assert baseline.get("ruleset_name") == "protect-main", (
        f"{MAIN_RULESET_CONFIG} must declare ruleset_name='protect-main'"
    )
    assert baseline.get("enforcement") == "active", (
        f"{MAIN_RULESET_CONFIG} must keep protect-main enforcement='active'"
    )
    assert baseline.get("bypass_actors") == [], (
        f"{MAIN_RULESET_CONFIG} must preserve zero bypass actors (bypass_actors: [])"
    )

    rules_by_type = {
        rule["type"]: rule
        for rule in baseline.get("rules") or []
        if isinstance(rule, dict) and rule.get("type")
    }
    assert "merge_queue" in rules_by_type, (
        f"{MAIN_RULESET_CONFIG} must declare an active merge_queue rule"
    )
    mq_params = rules_by_type["merge_queue"].get("parameters") or {}
    assert mq_params.get("grouping_strategy") == "ALLGREEN", (
        f"protect-main merge_queue must use grouping_strategy='ALLGREEN', "
        f"got {mq_params.get('grouping_strategy')!r}"
    )
    mq_timeout = mq_params.get("check_response_timeout_minutes")
    assert isinstance(mq_timeout, int) and not isinstance(mq_timeout, bool) and mq_timeout > 0, (
        f"protect-main merge_queue must set positive check_response_timeout_minutes, got {mq_timeout!r}"
    )
    min_entries = mq_params.get("min_entries_to_merge")
    max_build = mq_params.get("max_entries_to_build")
    max_merge = mq_params.get("max_entries_to_merge")
    assert isinstance(min_entries, int) and not isinstance(min_entries, bool) and min_entries >= 1
    assert isinstance(max_build, int) and not isinstance(max_build, bool) and max_build >= 1
    assert (
        isinstance(max_merge, int) and not isinstance(max_merge, bool) and max_merge >= min_entries
    )

    assert "required_status_checks" in rules_by_type, (
        f"{MAIN_RULESET_CONFIG} must declare required_status_checks"
    )
    required_checks = (rules_by_type["required_status_checks"].get("parameters") or {}).get(
        "required_status_checks"
    ) or []
    assert required_checks, f"{MAIN_RULESET_CONFIG} required_status_checks must not be empty"

    if workflows is None:
        workflows = {
            path.name: yaml.safe_load(path.read_text(encoding="utf-8")) or {}
            for path in sorted((root / ".github/workflows").glob("*.yml"))
        }

    jobs_by_context: dict[str, list[tuple[str, str, dict, dict]]] = {}
    for wf_name, wf_doc in workflows.items():
        for job_id, job_doc in (wf_doc.get("jobs") or {}).items():
            if not isinstance(job_doc, dict):
                continue
            context = str(job_doc.get("name") or job_id)
            jobs_by_context.setdefault(context, []).append((wf_name, job_id, job_doc, wf_doc))

    for check in required_checks:
        context = str(check.get("context", "")).strip()
        assert context, f"{MAIN_RULESET_CONFIG} contains a required status check with empty context"
        matches = jobs_by_context.get(context) or []
        assert matches, (
            f"protect-main required status check {context!r} has no matching job in "
            f".github/workflows/*.yml; add a workflow job named {context!r} with an unfiltered "
            f"`merge_group:` trigger before requiring it in {MAIN_RULESET_CONFIG}"
        )
        for wf_name, job_id, job_doc, wf_doc in matches:
            triggers = wf_doc.get("on", wf_doc.get(True)) or {}
            assert "merge_group" in triggers, (
                f"workflow {wf_name} owns required check {context!r} (job {job_id}) but does not "
                f"declare a `merge_group:` trigger; without `merge_group:` the merge queue will "
                f"stall waiting for {context!r}"
            )
            assert not triggers["merge_group"], (
                f"workflow {wf_name} owns required check {context!r} (job {job_id}) and must not "
                f"filter `merge_group:` (got {triggers['merge_group']!r})"
            )
            concurrency = wf_doc.get("concurrency")
            if isinstance(concurrency, dict) and "cancel-in-progress" in concurrency:
                cancel = concurrency["cancel-in-progress"]
                assert cancel is False or cancel == PR_CONCURRENCY_CANCEL, (
                    f"workflow {wf_name} owns required check {context!r} and must not cancel "
                    f"merge_group runs (set concurrency.cancel-in-progress to "
                    f"{PR_CONCURRENCY_CANCEL!r} or false; got {cancel!r})"
                )
            job_timeout = job_doc.get("timeout-minutes")
            if isinstance(job_timeout, int) and not isinstance(job_timeout, bool):
                assert job_timeout <= mq_timeout, (
                    f"workflow {wf_name} job {job_id} ({context!r}) timeout-minutes={job_timeout} "
                    f"exceeds protect-main merge_queue check_response_timeout_minutes={mq_timeout}"
                )


def check_audit_rulesets_workflow_contract(
    root: Path,
    workflow: dict | None = None,
) -> None:
    """Enforce read-only, least-privilege drift audit invariants on audit-rulesets.yml."""
    wf_name = "audit-rulesets.yml"
    wf_doc = workflow_document(root, wf_name) if workflow is None else workflow
    assert wf_doc.get("permissions") == {"contents": "read"}, (
        f"{wf_name} must fix top-level permissions to contents: read"
    )
    triggers = wf_doc.get("on", wf_doc.get(True)) or {}
    for required_trigger in ("schedule", "workflow_dispatch", "push", "pull_request"):
        assert required_trigger in triggers, f"{wf_name} must declare '{required_trigger}' trigger"
    assert "merge_group" not in triggers, (
        f"{wf_name} is non-required and must not declare a merge_group trigger"
    )
    expected_paths = {
        "tooling/rulesets/**",
        "scripts/sync_downstream_rulesets.py",
        ".github/workflows/audit-rulesets.yml",
    }
    push_trigger = triggers["push"] or {}
    assert push_trigger.get("branches") == ["main"], (
        f"{wf_name} push trigger must target branches: [main]"
    )
    assert expected_paths <= set(push_trigger.get("paths") or ()), (
        f"{wf_name} push paths must include {sorted(expected_paths)}"
    )
    pr_trigger = triggers["pull_request"] or {}
    assert expected_paths <= set(pr_trigger.get("paths") or ()), (
        f"{wf_name} pull_request paths must include {sorted(expected_paths)}"
    )

    jobs = wf_doc.get("jobs") or {}
    assert jobs, f"{wf_name} must declare at least one job"
    all_steps: list[dict] = []
    for job_id, job_doc in jobs.items():
        assert isinstance(job_doc, dict), f"{wf_name} job {job_id} must be a mapping"
        assert "permissions" not in job_doc, (
            f"{wf_name} job {job_id} must not override top-level read-only permissions"
        )
        assert job_doc.get("runs-on") == "ubuntu-24.04", (
            f"{wf_name} job {job_id} must pin runs-on: ubuntu-24.04"
        )
        assert "secrets." not in str(job_doc), f"{wf_name} job {job_id} must not reference secrets"
        for step in job_doc.get("steps") or []:
            assert isinstance(step, dict)
            run_cmd = str(step.get("run") or "")
            assert "--mode apply" not in run_cmd, (
                f"{wf_name} must stay read-only and never invoke --mode apply"
            )
            if str(step.get("uses") or "").startswith("actions/checkout@"):
                assert (step.get("with") or {}).get("persist-credentials") is False, (
                    f"{wf_name} checkout step must set persist-credentials: false"
                )
            all_steps.append(step)

    run_commands = [str(step.get("run") or "") for step in all_steps]
    assert any(
        "scripts/sync_downstream_rulesets.py --main --validate-config" in cmd
        for cmd in run_commands
    ), f"{wf_name} must run --main --validate-config"
    assert any("scripts/test/test_sync_downstream_rulesets.py" in cmd for cmd in run_commands), (
        f"{wf_name} must run scripts/test/test_sync_downstream_rulesets.py"
    )

    audit_steps = [
        step
        for step in all_steps
        if "scripts/sync_downstream_rulesets.py --main --mode audit" in str(step.get("run") or "")
    ]
    assert len(audit_steps) == 1, f"{wf_name} must run --main --mode audit in one step"
    audit_if = str(audit_steps[0].get("if") or "")
    assert (
        "refs/heads/main" in audit_if
        and "schedule" in audit_if
        and "workflow_dispatch" in audit_if
        and "push" in audit_if
    ), f"{wf_name} live audit step must be gated to main schedule/workflow_dispatch/push events"
    assert (audit_steps[0].get("env") or {}).get("GITHUB_TOKEN") == "${{ github.token }}", (
        f"{wf_name} live audit step must pass GITHUB_TOKEN: ${{{{ github.token }}}}"
    )


def build_script_bodies(root: Path) -> dict[str, list[str]]:
    """Every declared task body in the build scripts, keyed by task name.

    The manifest owns aggregate membership; this inventory exists so the contract can see which
    commands a gate executes and which gate tasks a script declares without a manifest line.
    """
    bodies: dict[str, list[str]] = {}
    for file in sorted(root.glob("**/*.gradle.kts")):
        relative = file.relative_to(root).parts
        if "build" in relative or "buildSrc" in relative:
            continue
        for name, tokens in task_bodies(file.read_text(encoding="utf-8")).items():
            bodies.setdefault(name, []).extend(tokens)
    return bodies


def member_names(gates: set[str]) -> set[str]:
    """Members keyed the way a build script declares them: `:module:task` also answers to `task`."""
    return {name.rsplit(":", 1)[-1] for name in gates if not name.startswith("@")}


def check_manifest(manifest: Manifest, graph: dict[str, set[str]]) -> None:
    """The manifest declares the launched aggregates and composes them as the contract expects."""
    for gate in GATE_TASKS:
        assert gate in manifest.aggregates, f"gradle/gates.txt must declare {gate}"
    release = reachable(graph, {FORMAL_RELEASE_GATE})
    assert "checkCompletedCommit" in release, "release gate must include completed commits"
    # The formal gate is exactly the public completed-commit closure plus the
    # separately invocable release-only gate. A release check that is added to one
    # side but not the other fails here instead of silently leaving the PR flow.
    composition = reachable(graph, {"checkCompletedCommit", PACKAGING_GATE}) | {FORMAL_RELEASE_GATE}
    assert composition == release, (
        "checkRelease must equal checkCompletedCommit plus the release packaging gate; "
        f"missing: {sorted(release - composition)}; unexpected: {sorted(composition - release)}"
    )
    # The identity and display requirements stay bound to the gates that need them: the
    # workflow invocation check below is only as strong as these flags.
    options = gate_options(manifest)
    for gate in GATE_TASKS:
        expected = {"release_flags": gate in RELEASE_FLAGS, "require_xvfb": gate in XVFB_GATES}
        assert options[gate] == expected, (
            f"{gate} declares {options[gate]} but the workflow contract requires {expected}"
        )


def check_gate_ownership(root: Path, manifest: Manifest, gates: dict[str, set[str]]) -> None:
    """`owner=` names the workflow and line that launch the aggregate, and every gate is reached."""
    for gate in GATE_TASKS:
        owner = manifest.aggregates[gate].owner
        assert not owner.startswith("via:"), (
            f"{gate} is launched by a workflow, not through another gate"
        )
        path, _, line = owner.rpartition(":")
        assert line.isdigit(), f"{gate} owner must be <workflow>:<line>: {owner}"
        workflows = sorted(name for name, found in gates.items() if gate in found)
        assert workflows == [Path(path).name], f"{gate} is launched by {workflows}, not {path}"
        source = (root / path).read_text(encoding="utf-8").splitlines()
        assert int(line) <= len(source), f"{owner} is past the end of {path}"
        invocation = source[int(line) - 1]
        assert "./gradlew" in invocation and gate in invocation, (
            f"{owner} does not launch {gate}: {invocation!r}"
        )
    graph = aggregate_graph(manifest)
    launched = {
        gate for gate in GATE_TASKS if not manifest.aggregates[gate].owner.startswith("via:")
    }
    unreachable = [name for name in manifest.order if name not in reachable(graph, launched)]
    assert not unreachable, f"aggregates no workflow reaches: {unreachable}"


def check_via_owners(manifest: Manifest) -> None:
    """Require a direct launch edge because workflow reachability can hide an incorrect owner."""
    for name in manifest.order:
        owner = manifest.aggregates[name].owner
        if not owner.startswith("via:"):
            continue
        caller = owner.removeprefix("via:")
        assert caller != name, f"{name} cannot be launched via itself: {owner}"
        assert caller in manifest.aggregates, (
            f"{name} is owned via undeclared aggregate {caller!r}: {owner}"
        )
        assert name in manifest.aggregates[caller].members, (
            f"{name} is owned via {caller}, which does not declare it as a member"
        )


def check_declarations(root: Path, manifest: Manifest) -> None:
    """The manifest is the only statement of aggregate membership.

    Every aggregate is registered from gradle/gates.txt in gradle/verification.gradle.kts and no
    other script re-opens one, so a member is added in one place instead of being patched from
    whichever script owns the task. The scan recurses: the leaf tasks live in
    gradle/verification/*.gradle.kts, and a nested script that re-opened an aggregate would
    otherwise escape the rule.
    """
    reopen = re.compile(r'tasks\.(?:named|register|getByName)(?:<[^>]+>)?\(\s*"([\w:]+)"')
    for file in [root / "build.gradle.kts", *sorted((root / "gradle").rglob("*.gradle.kts"))]:
        if file.name == "verification.gradle.kts":
            continue
        patched = sorted(
            {
                name
                for name in reopen.findall(file.read_text(encoding="utf-8"))
                if name in manifest.aggregates
            }
        )
        assert not patched, f"{file.relative_to(root)} re-opens aggregate gates: {patched}"
    verification = (root / "gradle/verification.gradle.kts").read_text(encoding="utf-8")
    assert "GateManifest.load" in verification, (
        "gradle/verification.gradle.kts must register the aggregates from gradle/gates.txt"
    )
    for gate in manifest.order:
        inline = re.search(
            rf"(?:val\s+{gate}\s+by\s+tasks\.registering"
            rf'|tasks\.register(?:<[^>]+>)?\("{gate}"\))',
            verification,
        )
        assert not inline, f"{gate} must be registered from gradle/gates.txt, not declared inline"
        assert not re.search(rf'tasks\.(?:named|getByName)\("{gate}"\)', verification), (
            f"{gate} must not be patched after its registration"
        )


def ungated_tasks(
    bodies: dict[str, list[str]], graph: dict[str, set[str]], manifest: Manifest
) -> list[str]:
    """Declared gate tasks that no aggregate reaches and no route explains.

    The inventory is every `check*`/`*SelfTest`/`verify*` task any build script declares, including
    a module build file, so a gate that nobody wires cannot pass by being unlisted. Reachability
    starts at every declared aggregate; whether an aggregate itself is launched is asserted
    separately, so an aggregate that exists but no workflow starts fails on that line instead.
    """
    members = member_names(reachable(graph, set(manifest.aggregates)))
    return sorted(
        name
        for name in bodies
        if (name.startswith("check") or name.endswith("SelfTest") or name.startswith("verify"))
        and name not in members
        and not manifest.is_routed(name)
    )


def check_gates(
    bodies: dict[str, list[str]], manifest: Manifest, graph: dict[str, set[str]]
) -> set[str]:
    """Every gate task is a member or explicitly routed, so a gate cannot shrink silently.

    The inventory is every `check*`/`*SelfTest`/`verify*` task any build script declares, including
    a module build file: a gate that no aggregate reaches and no route explains fails here, instead
    of passing because nobody looked at it.
    """
    covered = reachable(graph, set(ORDINARY_GATES))
    release = reachable(graph, {FORMAL_RELEASE_GATE})
    orphans = ungated_tasks(bodies, graph, manifest)
    assert not orphans, (
        "ungated gates: add a member line, or a manual/opt-in/orphan route, "
        f"in gradle/gates.txt: {orphans}"
    )
    dev_check = reachable(graph, {"devCheck"})
    assert "checkHostToolingSelfTest" in covered, "host tooling selftest is orphaned"
    assert "checkHostToolingSelfTest" not in dev_check, "host tooling belongs to completed commits"
    assert "@all-module-tests" in covered, "all module tests must run on completed commits"
    assert "@all-module-spotless" in dev_check, "spotless formatting must run in devCheck"
    assert "@shared-plugin-javadoc" in dev_check, (
        "shared plugin library javadoc must run in devCheck"
    )
    assert ":runtime:javadoc" in dev_check, "strict :runtime javadoc must run in devCheck"
    assert ":runtime:checkToolingJavadoc" in dev_check, (
        "runtime tooling strict javadoc must run in devCheck"
    )
    assert "checkBuildSrcJavadoc" in dev_check, "buildSrc strict javadoc must run in devCheck"
    assert ":testing:test-support:javadoc" in dev_check, (
        "test-support strict javadoc must run in devCheck"
    )
    assert ":testing:test-support:javadoc" in covered, (
        "test-support strict javadoc must run on completed commits"
    )
    assert "checkInstallerListenerJavadoc" in dev_check, (
        "installerListener strict javadoc must run in devCheck"
    )
    assert "checkInstallerListenerJavadoc" in covered, (
        "installerListener strict javadoc must run on completed commits"
    )
    assert "@all-plugin-javadoc" not in dev_check, (
        "all-plugin javadoc belongs in checkCompletedCommit, not the fast devCheck gate"
    )
    assert "@all-plugin-javadoc" in covered, (
        "all plugin subproject javadoc tasks must run on completed commits"
    )
    assert "checkPythonLint" in dev_check, "Python lint and formatting must run in devCheck"
    assert "checkPythonTypecheck" in dev_check, "Python static typecheck must run in devCheck"
    typecheck_body = bodies.get("checkPythonTypecheck", [])
    assert '"scripts/check_python_lint.py"' in typecheck_body, (
        "checkPythonTypecheck must declare scripts/check_python_lint.py as an input"
    )
    assert '"scripts/test/python-typecheck-ratchet-allowlist.json"' in typecheck_body, (
        "checkPythonTypecheck must declare scripts/test/python-typecheck-ratchet-allowlist.json as an input"
    )
    for active_dir in ("scripts", "packaging", "plugins", "testing"):
        assert f'"{active_dir}"' in typecheck_body, (
            f"checkPythonTypecheck must track active Python directory {active_dir}/ as an input"
        )
    assert "checkScriptRatchets" in dev_check, "script size ratchet gate must run in devCheck"
    ratchets_body = bodies.get("checkScriptRatchets", [])
    for managed_dir in ("scripts", "packaging"):
        assert f'"{managed_dir}"' in ratchets_body, (
            f"checkScriptRatchets must track managed script directory {managed_dir}/ as an input"
        )
    assert "checkFormattingCoverage" in dev_check, "formatting coverage guard must run in devCheck"
    assert ":runtime:updateUiRegressionTest" in dev_check, (
        "devCheck must cover update and UI regressions"
    )
    for gate in (
        "verifyFirstPartyPluginReadmes",
        "checkOfficialPluginI18nCompleteness",
        "checkOfficialPluginReadmes",
        "checkDraftPackMetadata",
    ):
        assert gate in dev_check, f"{gate} must run in devCheck"
    assert "checkLocalizedChangelogs" in covered, (
        "release-notes data changes must stay gated by the required changelog render check"
    )
    for name in OPT_IN_TESTS:
        assert name in bodies, f"missing opt-in task: {name}"
        assert name not in covered | release, f"opt-in task became gated: {name}"
        assert '"host verification"' in bodies[name], f"opt-in task must be labelled: {name}"
    check_opt_in_gradle_tests(bodies, member_names(covered))
    for name in RETIRED_META_GATE_SELFTESTS:
        assert name not in bodies, f"retired meta-gate selftest is back: {name}"
    return covered


def check_opt_in_gradle_tests(bodies: dict[str, list[str]], covered: set[str]) -> None:
    """Opt-in host-evidence Test tasks must stay registered and stay ungated."""
    module_bodies: dict[str, list[str]] = {}
    for relative in OPT_IN_GRADLE_TEST_SOURCES:
        for name, tokens in task_bodies((ROOT / relative).read_text(encoding="utf-8")).items():
            module_bodies.setdefault(name, []).extend(tokens)
    gated_tokens = set()
    for name in covered:
        gated_tokens.update(bodies.get(name, ()))
    for name, evidence in OPT_IN_GRADLE_TESTS.items():
        assert name not in OPT_IN_TESTS, f"{name} cannot be both an Exec and a Test opt-in lane"
        assert name in module_bodies, f"missing opt-in Gradle test task: {name}"
        assert f":runtime:{name}" not in gated_tokens, f"opt-in Gradle test became gated: {name}"
        body = module_bodies[name]
        assert any(token in ('"verification"', '"host verification"') for token in body), (
            f"opt-in Gradle test must declare a verification group: {name}"
        )
        assert "includeTestsMatching" in body or "excludeTestsMatching" in body, (
            f"opt-in Gradle test must define its own explicit selection: {name}"
        )
        for required in evidence:
            assert f'"{required}"' in body, (
                f"opt-in Gradle test must declare its evidence input: {name} -> {required}"
            )
    # The ordinary runtime suite must keep excluding the opt-in evidence classes so
    # enabling one lane cannot silently double-run them in the default suite.
    ordinary = module_bodies.get("test", [])
    for class_name in ("WarpAltMirrorReviewedArtifactsTest", "ParameterLockReviewedArtifactsTest"):
        assert any(class_name in token for token in ordinary), (
            f"opt-in evidence class must stay excluded from :runtime:test: {class_name}"
        )
    assert any(token.startswith("legacyEvidenceTests") for token in ordinary), (
        "the ordinary runtime suite must keep excluding legacy evidence tests"
    )


def first_party_plugin_modules(root: Path) -> set[str]:
    """Every `:plugins:<slug>` module settings.gradle.kts includes, as a slug."""
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    return set(PLUGIN_INCLUDE.findall(settings))


def roster_projects(root: Path, relative: str) -> set[str]:
    """One `:plugins:<slug>` per line in a packaging roster; `#` comments are free."""
    lines = (root / relative).read_text(encoding="utf-8").splitlines()
    return {
        line.strip().removeprefix(":plugins:")
        for line in lines
        if line.strip() and not line.lstrip().startswith("#")
    }


def readme_delivery(root: Path, slug: str) -> str | None:
    """The `delivery:` value of a plugin README front matter, or None when it declares none."""
    readme = root / "plugins" / slug / "README.md"
    if not readme.is_file():
        return None
    match = re.search(r"^delivery:\s*(\S+)\s*$", readme.read_text(encoding="utf-8"), re.MULTILINE)
    return match.group(1) if match else None


def check_plugin_registry(root: Path) -> None:
    """A first-party plugin's distribution roster is a function of its declared delivery role.

    Adding a plugin module used to require four independent edits (settings, release roster, market
    roster, market manifest) with nothing tying them together, so a new official plugin could ship
    in no package and no directory while every gate stayed green. The invariant: the modules
    missing from every roster are exactly the modules that declare `delivery: development-only`.
    A development-only plugin that reaches a roster fails here too, because that would publish an
    unsupported plugin.

    The two rosters are deliberately not equal: `release-plugins.txt` is what the installer bundles
    and `market-plugins.txt` is what the Plugin Directory publishes, so a bundled-only or
    market-only plugin is a real, reviewable decision. Each roster is asserted against the delivery
    role it implies instead of against the other roster.
    """
    included = first_party_plugin_modules(root)
    assert included, "settings.gradle.kts declares no :plugins: module"
    release = roster_projects(root, RELEASE_ROSTER)
    market = roster_projects(root, MARKET_ROSTER)
    market_manifest = {
        entry["project"].removeprefix(":plugins:")
        for entry in json.loads((root / MARKET_MANIFEST).read_text(encoding="utf-8"))["plugins"]
    }
    for roster, name in (
        (release, RELEASE_ROSTER),
        (market, MARKET_ROSTER),
        (market_manifest, MARKET_MANIFEST),
    ):
        unknown = sorted(roster - included)
        assert not unknown, f"{name} lists modules settings.gradle.kts does not include: {unknown}"
    assert market == market_manifest, (
        f"{MARKET_MANIFEST} and {MARKET_ROSTER} must select the same plugins; "
        f"only in the manifest: {sorted(market_manifest - market)}; "
        f"only in the roster: {sorted(market - market_manifest)}"
    )
    unpublished = included - release - market
    development_only = {
        slug for slug in included if readme_delivery(root, slug) == DEVELOPMENT_ONLY
    }
    assert unpublished == development_only, (
        "a plugin outside every release/market roster must declare "
        f"`delivery: {DEVELOPMENT_ONLY}` in its README, and vice versa; "
        f"unrostered but not development-only: {sorted(unpublished - development_only)}; "
        f"development-only but rostered: {sorted(development_only - unpublished)}"
    )
    # A rostered plugin states one of the published roles, so a copy-pasted development-only README
    # cannot hide behind a roster entry.
    for slug in sorted(release | market):
        delivery = readme_delivery(root, slug)
        assert delivery in PUBLISHED_DELIVERY, (
            f"plugins/{slug} is rostered for publication but its README declares delivery={delivery!r}; "
            f"expected one of {sorted(PUBLISHED_DELIVERY)}"
        )


def check_sources(root: Path, bodies: dict[str, list[str]], covered: set[str]) -> None:
    # Discover patterns are executable selection, rather than mere input files.
    selected = []
    opt_in_commands = {}
    for name in covered | OPT_IN_TESTS.keys():
        body = bodies.get(name, [])
        for index, token in enumerate(body[:-1]):
            if token == "commandLine" and body[index + 1] == "(":
                end = balanced(body, index + 1, "(", ")")
                if name in OPT_IN_TESTS:
                    opt_in_commands[name] = [
                        t.strip('"') for t in body[index + 2 : end] if t.startswith('"')
                    ]
                selected.extend(t.strip('"') for t in body[index + 2 : end] if t.startswith('"'))
    assert opt_in_commands == OPT_IN_TESTS, "missing or changed opt-in execution command"
    runner = root / "scripts/test/run_host_tooling_selftest.py"
    assert runner.relative_to(root).as_posix() in selected, "host tooling runner must execute"
    selected.extend(re.findall(r'"(test_[^"\n]+\.(?:py|sh))"', runner.read_text(encoding="utf-8")))
    # Existing manual/evidence tests are an explicit inventory, never a wildcard:
    # adding a new source requires routing it or deliberately reviewing an exemption.
    manual = set(MANUAL_TESTS.split())
    for file in sorted((root / "scripts").rglob("test_*")):
        if file.suffix not in (".py", ".sh"):
            continue
        relative = file.relative_to(root).as_posix()
        module = relative[:-3].replace("/", ".") if file.suffix == ".py" else ""
        assert (
            relative in selected
            or module in selected
            or any(fnmatch.fnmatchcase(file.name, pattern) for pattern in selected)
            or relative in manual
            or relative == "scripts/test/test_ci_coverage.py"
        ), f"ungated test: {relative}"
    # Java test directories must belong to a module included in settings, where
    # checkCompletedCommit discovers its ordinary Test task automatically.
    # buildSrc is a special Gradle build that settings.gradle.kts cannot list; its
    # tests run through the explicit `:buildSrc:test` CI step instead.
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    ci_workflow = (root / ".github/workflows/ci.yml").read_text(encoding="utf-8")
    # A module may live at a directory other than its include name
    # (`project(":name").projectDir = file("dir")`); resolve those mappings so
    # directory-derived paths are matched against the registered include name.
    dir_includes = {
        match.group(2): match.group(1).lstrip(chr(58))
        for match in re.finditer(
            r'project\("([^"]+)"\)\.projectDir\s*=\s*file\("([^"]+)"\)', settings
        )
    }
    for source in root.glob("**/src/test/java"):
        if "build" in source.relative_to(root).parts:
            continue
        module = source.parents[2]
        relative_module = module.relative_to(root).as_posix()
        path = ":" + relative_module.replace("/", ":")
        assert (module / "build.gradle.kts").is_file(), f"test source without module: {source}"
        if path == ":buildSrc":
            assert ":buildSrc:test" in ci_workflow, (
                "buildSrc tests are not run by CI; add a `:buildSrc:test` step to ci.yml"
            )
            continue
        registered = dir_includes.get(relative_module, path.lstrip(chr(58)))
        assert f'"{registered}"' in settings or f'"{path}"' in settings, (
            f"test module omitted from settings: {path}"
        )


OPT_IN_TESTS = {
    "worktreeIdGateTest": ["bash", "scripts/test/test_worktree_id_gate.sh"],
    "modelImport3dHostToolingTest": [
        "python3",
        "validation/model-import-3d-host-probe/test-tooling.py",
        "test_model_import_3d_*.py",
    ],
}

# Opt-in Gradle Test tasks that need separately supplied Cubism bytecode evidence.
# They are declared in runtime/build.gradle.kts, are unreachable from devCheck,
# checkIntegration and checkCompletedCommit, and stay out of the ordinary `test`
# task through explicit filters. Listing them here keeps each one an intentional,
# reviewable lane instead of an orphaned task nobody runs.
OPT_IN_GRADLE_TESTS = {
    "warpAltMirrorArtifactTest": ["TURBOISM_CUBISM_REF_ROOT"],
    "parameterLockArtifactTest": ["TURBOISM_CUBISM_REF_ROOT"],
    "legacyCubismEvidenceTest": ["turboism.test.cubismEditorJar", "turboism.test.verificationDir"],
}

# Test tasks that are deliberately only reachable through their own opt-in lane.
OPT_IN_GRADLE_TEST_SOURCES = ("runtime/build.gradle.kts",)

# Third-order meta-gates removed by the centralization slice: they proved the wiring
# and negative fixtures of other gates rather than the product. Keeping the names
# here makes an accidental re-introduction a review decision instead of a silent
# return of the task the slice deleted.
RETIRED_META_GATE_SELFTESTS = frozenset(
    """
checkAstGrepSelfTest checkCodeQualitySelfTest checkCompatibilityMatrixSelfTest
checkDependencyInventorySelfTest checkDraftPackMetadataSelfTest
checkEditorModelAliasesSelfTest checkExternalPluginTemplateSelfTest
checkGateWiringSelfTest checkGoldenSnapshotManifestSelfTest
checkInstallerPluginSectionsGateSelfTest checkMaterializedRecordsSelfTest
checkModuleBoundariesSelfTest checkRemoteHygieneSelfTest checkReviewedReleasesSelfTest
checkSdkCubismEditorAnnotationsSelfTest checkTestCorpusSelfTest
checkThrowableContainmentSelfTest checkVerificationSourcesSelfTest
generateClassPinsSelfTest
""".split()
)

# Negative-fixture suites whose meta-gate selftest task was retired above. The
# checker each one exercises is still an executing gate; the fixtures stay an
# explicit on-demand inventory so they can be re-wired deliberately rather than
# reappearing inside devCheck/checkCompletedCommit by accident.
MANUAL_TESTS = """
scripts/monitor/test_release_api_monitor.py
scripts/release/test_build_identity.py
scripts/test/test_asm_supply_chain_admission.sh
scripts/test/test_atlas_host_validation.sh
scripts/test/test_atlas_image_host_validation.sh
scripts/test/test_atlas_image_shadow_host_validation.sh
scripts/test/test_backup_interactive_session_local.sh
scripts/test/test_build_channels.py
scripts/test/test_check_ast_grep.py
scripts/test/test_check_code_quality.py
scripts/test/test_check_commit_hygiene_sync.py
scripts/test/test_check_cubism_version_coverage.py
scripts/test/test_check_doc_language.py
scripts/test/test_check_golden_snapshots.py
scripts/test/test_check_python_typecheck.py
scripts/test/test_check_remote_hygiene.py
scripts/test/test_check_suppress_warnings.py
scripts/test/test_reusable_commit_hygiene.py
scripts/test/test_sync_downstream_rulesets.py
scripts/test/test_check_sdk_cubism_annotations.py
scripts/test/test_check_throwable_containment.py
scripts/test/test_cubism_host_validation_arguments.sh
scripts/test/test_cubism_host_validation_cleanup.sh
scripts/test/test_cubism_host_validation_java_evidence.sh
scripts/test/test_cubism_host_validation_local.sh
scripts/test/test_cubism_host_validation_project_copy.sh
scripts/test/test_dependency_inventory.py
scripts/test/test_alias_vocabulary.py
scripts/test/test_editor_model_aliases.py
scripts/test/test_external_psd_edit_persist_driver.sh
scripts/test/test_external_psd_performance_sampler.sh
scripts/test/test_fps_resize_driver.sh
scripts/test/test_generate_class_pins.py
scripts/test/test_generate_compatibility_matrix.py
scripts/test/test_generate_verification_sources.py
scripts/test/test_graal_preview_launcher_contract.sh
scripts/test/test_host_memory_identity.py
scripts/test/test_host_resource_counters.py
scripts/test/test_host_validation_env.sh
scripts/test/test_mapping_review_wrapper_args.sh
scripts/test/test_materialize_verification_records.py
scripts/test/test_mcp_host_validation_client.py
scripts/test/test_module_boundaries.py
scripts/test/test_nightly.py
scripts/test/test_official_psd_fixture_preparation.sh
scripts/test/test_official_psd_replacement_baseline.sh
scripts/test/test_official_second_document_open.sh
scripts/test/test_prepare_market_release.py
scripts/test/test_plugin_publication.py
scripts/test/test_prerelease.py
scripts/test/test_product_cli.py
scripts/test/test_release_details.py
scripts/test/test_release_orchestrator.py
scripts/test/test_release_promotion.py
scripts/test/test_release_tooling.py
scripts/test/test_render_automesh_dump.py
scripts/test/test_reviewed_releases.py
scripts/test/test_reviewed_releases_r1.py
scripts/test/test_reviewed_releases_r2.py
scripts/test/test_reviewed_releases_r3.py
scripts/test/test_status_bar_host_probe_packaging.sh
scripts/test/test_sync_draft_pack_metadata.py
scripts/test/test_test_corpus.py
scripts/test/test_uniform_location_trial.sh
scripts/test_corpus.py
"""


def self_test() -> None:
    # The manifest grammar: declaration order, route kinds and the fail-closed cases the
    # contract depends on. The Kotlin reader proves the same rules against the same shape.
    source = """
        # A comment, and blank lines, are free.

        aggregate devCheck group="verification" owner=".github/workflows/ci.yml:76" harm="h" description="d"
        member devCheck checkOne
        member devCheck @all-module-tests
        aggregate release group="verification" owner=".github/workflows/release.yml:1" harm="h" description="d" release-flags
        member release devCheck
        member release checkNewSelfTest
        manual checkManual reason="on demand" doc="docs/gates.md:1"
        opt-in verifySelectionBrushJar reason="module check anchor"
        orphan checkLegacyTargetSelection reason="runs nowhere"
    """
    manifest = parse_manifest(source, "gates.txt")
    assert manifest.order == ("devCheck", "release")
    assert manifest.aggregates["release"].release_flags
    assert manifest.aggregates["release"].members == ("devCheck", "checkNewSelfTest")
    assert manifest.routes["checkManual"].kind == "manual"
    assert manifest.routes["checkManual"].documentation == "docs/gates.md:1"
    assert manifest.is_routed("checkLegacyTargetSelection")
    assert not manifest.is_routed("checkOne")
    graph = aggregate_graph(manifest)
    assert reachable(graph, {"release"}) == {
        "release",
        "devCheck",
        "checkOne",
        "@all-module-tests",
        "checkNewSelfTest",
    }
    # An orphan is a tombstone, not a free pass: dropping the route line must redden the rule
    # that keeps every declared gate wired.
    inventory = {
        name: []
        for name in ("checkOne", "checkNewSelfTest", "checkLegacyTargetSelection", "checkManual")
    }
    assert ungated_tasks(inventory, dependency_graph(inventory) | graph, manifest) == []
    unrouted = parse_manifest(
        source.replace('orphan checkLegacyTargetSelection reason="runs nowhere"', ""), "gates.txt"
    )
    assert ungated_tasks(
        inventory, dependency_graph(inventory) | aggregate_graph(unrouted), unrouted
    ) == ["checkLegacyTargetSelection"]
    graph["release"].remove("devCheck")
    assert "checkOne" not in reachable(graph, {"release"})
    full = (
        'aggregate devCheck group="g" owner=".github/workflows/ci.yml:1" harm="h" description="d"'
    )
    for broken, expected in (
        ("member devCheck checkOne", "undeclared aggregate"),
        ("manual checkOne", "missing reason"),
        (full + "\n" + full, "declared twice"),
    ):
        try:
            parse_manifest(broken, "gates.txt")
        except AssertionError as err:
            assert expected in str(err), (broken, expected, str(err))
        else:
            raise AssertionError(f"malformed manifest accepted: {broken}")

    via_source = """
        aggregate outer group="verification" owner=".github/workflows/ci.yml:1" harm="h" description="d"
        aggregate sibling group="verification" owner=".github/workflows/release.yml:1" harm="h" description="d"
        aggregate inner group="verification" owner="via:outer" harm="h" description="d"
        member outer inner
    """
    check_via_owners(parse_manifest(via_source, "gates.txt"))
    for owner, expected in (
        ("via:inner", "via itself"),
        ("via:missing", "undeclared aggregate"),
        ("via:sibling", "does not declare it as a member"),
    ):
        broken = via_source.replace('owner="via:outer"', f'owner="{owner}"')
        try:
            check_via_owners(parse_manifest(broken, "gates.txt"))
        except AssertionError as err:
            assert expected in str(err), (owner, expected, str(err))
        else:
            raise AssertionError(f"via ownership accepted: {owner}")

    for option in ("--dry-run", "-x test", "--tests Foo"):
        workflow = {
            "jobs": {
                "ci": {"steps": [{"run": f"./gradlew devCheck checkCompletedCommit {option}"}]}
            }
        }
        try:
            gate_commands(workflow)
        except AssertionError:
            pass
        else:
            raise AssertionError(f"gate bypass accepted: {option}")

    try:
        gate_commands(
            {
                "jobs": {
                    "ci": {
                        "steps": [
                            {"run": "xvfb-run -a echo ./gradlew devCheck checkCompletedCommit"}
                        ]
                    }
                }
            }
        )
    except AssertionError:
        pass
    else:
        raise AssertionError("xvfb wrapping echo accepted")

    def rejected(steps: list[dict], expected: str, gate: str | None = None, **options) -> None:
        try:
            gate_commands({"jobs": {"gate": {"steps": steps}}}, gate, **options)
        except AssertionError as err:
            assert expected in str(err), (steps, expected, str(err))
        else:
            raise AssertionError(f"gate bypass accepted: {expected}")

    display = "xvfb-run -a -s '-screen 0 1920x1080x24' "
    identity = "-PinstallerVersion=${VERSION} -PturboismRelease=true"
    release = {"run": display + "./gradlew --no-daemon checkRelease " + identity}
    install = {"run": "sudo apt-get install --yes xvfb"}
    formal = dict(gate=FORMAL_RELEASE_GATE, release_flags=True, require_xvfb=True)

    # The formal gate must execute under xvfb-run with xvfb installed beforehand.
    rejected(
        [{"run": "./gradlew --no-daemon checkRelease " + identity}],
        "release gate must execute under xvfb-run",
        **formal,
    )
    for disguise in (
        {"run": "echo sudo apt-get install --yes xvfb"},
        {"run": "false && sudo apt-get install --yes xvfb"},
        {"run": "sudo apt-get install --yes --simulate xvfb"},
        {"run": "sudo apt-get remove install xvfb"},
    ):
        rejected([disguise, release], "release gate requires xvfb to be installed", **formal)
    for steps in ([release, install], [{"run": release["run"] + "\n" + install["run"]}]):
        rejected(steps, "release gate requires xvfb to be installed", **formal)
    assert (
        gate_commands(
            {"jobs": {"release": {"steps": [install, {"run": "# " + release["run"]}]}}}, **formal
        )
        == []
    ), "commented-out checkRelease must yield no executable command"

    # Arbitrary step conditions stay forbidden even when CI event partitioning is allowed.
    rejected(
        [{"if": "github.ref == 'refs/heads/other'", "run": "./gradlew --no-daemon devCheck"}],
        "conditional gate",
        PR_FAST_GATE,
        allow_event_partition=True,
    )
    assert gate_commands(
        {
            "jobs": {
                "ci": {
                    "steps": [{"if": PR_EVENT_CONDITION, "run": "./gradlew --no-daemon devCheck"}]
                }
            }
        },
        PR_FAST_GATE,
        allow_event_partition=True,
    ) == [["--no-daemon", PR_FAST_GATE]]
    assert gate_commands(
        {
            "jobs": {
                "ci": {
                    "steps": [
                        {
                            "if": COMPLETED_COMMIT_EVENT_CONDITION,
                            "run": "./gradlew --no-daemon devCheck checkCompletedCommit",
                        }
                    ]
                }
            }
        },
        "checkCompletedCommit",
        allow_event_partition=True,
    ) == [["--no-daemon", "devCheck", "checkCompletedCommit"]]
    packaging = {
        "run": "./gradlew --no-daemon checkReleasePackaging " + identity + " --console=plain"
    }
    assert gate_commands(
        {"jobs": {"packaging": {"steps": [packaging]}}}, PACKAGING_GATE, release_flags=True
    ) == [["--no-daemon", PACKAGING_GATE, "--console=plain"]]
    assert gate_commands({"jobs": {"packaging": {"steps": [release]}}}, PACKAGING_GATE) == [], (
        "gate filtering must not treat the formal gate as the packaging gate"
    )
    for broken, expected in (
        (
            "./gradlew --no-daemon checkReleasePackaging -PinstallerVersion=1.0.0 -PturboismRelease=true",
            "installer identity must come from the build identity",
        ),
        (
            "./gradlew --no-daemon checkReleasePackaging -PinstallerVersion=${VERSION}",
            "release gate must set -PturboismRelease=true",
        ),
    ):
        rejected([{"run": broken}], expected, PACKAGING_GATE, release_flags=True)

    # Inline `${{ ... }}` expressions inside step `run:` blocks must be rejected,
    # while `env:`, `if:`, and `with:` remain valid places for GitHub Actions expressions.
    try:
        check_no_inline_run_expressions(
            {
                "jobs": {
                    "sign": {"steps": [{"name": "Unsafe", "run": 'echo "${{ inputs.version }}"'}]}
                }
            },
            "fixture.yml",
        )
    except AssertionError as err:
        assert "fixture.yml" in str(err) and "${{ inputs.version }}" in str(err), str(err)
    else:
        raise AssertionError("inline run expression accepted")
    check_no_inline_run_expressions(
        {
            "jobs": {
                "sign": {
                    "if": "${{ inputs.channel == 'stable' }}",
                    "steps": [
                        {
                            "uses": "actions/checkout@v4",
                            "with": {"ref": "${{ inputs.source_sha }}"},
                        },
                        {
                            "name": "Safe",
                            "env": {"VERSION": "${{ inputs.version }}"},
                            "run": 'echo "$VERSION"',
                        },
                    ],
                }
            }
        },
        "safe-fixture.yml",
    )

    # Workflow path coverage contract for scope shared_exact and shared_prefixes.
    sample_exact = {"gradle.properties", "plugins/build.gradle.kts"}
    sample_prefixes = {"sdk/", "plugins/shared/"}
    _check_shared_inputs_covered(
        "fixture.yml",
        "on.pull_request.paths",
        ["gradle.properties", "plugins/**", "sdk/**"],
        sample_exact,
        sample_prefixes,
    )
    for bad_paths, expected in (
        (["plugins/**", "sdk/**"], "gradle.properties"),
        (["gradle.properties", "plugins/**"], "sdk/"),
        (["gradle.properties", "plugins/**", "sdk/*"], "sdk/"),
    ):
        try:
            _check_shared_inputs_covered(
                "fixture.yml",
                "on.pull_request.paths",
                bad_paths,
                sample_exact,
                sample_prefixes,
            )
        except AssertionError as err:
            assert expected in str(err), (bad_paths, expected, str(err))
        else:
            raise AssertionError(f"uncovered shared input accepted: {bad_paths}")

    self_test_affected_selector()


def completed_commit_only_root_gates(manifest: Manifest) -> set[str]:
    """Return root `check*` tasks in `checkCompletedCommit` outside `devCheck` and `checkIntegration`."""
    graph = aggregate_graph(manifest)
    completed = reachable(graph, {"checkCompletedCommit"}) - {"checkCompletedCommit"}
    excluded = reachable(graph, {"devCheck", "checkIntegration"})
    return {
        name
        for name in completed - excluded
        if name.startswith("check") and ":" not in name and not name.startswith("@")
    }


def _git_tracked_files(root: Path = ROOT) -> set[str]:
    """Return normalized repo-relative POSIX paths tracked by git (fail closed)."""
    result = subprocess.run(
        ["git", "ls-files"],
        cwd=root,
        capture_output=True,
        text=True,
        check=False,
    )
    assert result.returncode == 0, f"git ls-files failed in {root}: {result.stderr.strip()}"
    tracked = {
        line.strip().replace("\\", "/").removeprefix("./")
        for line in result.stdout.splitlines()
        if line.strip()
    }
    assert tracked, f"git ls-files returned no tracked files in {root}"
    return tracked


def check_affected_selector_root_gate_coverage(
    manifest: Manifest,
    rules: dict[str, object],
    exclusions: dict[str, str],
    tracked_files: set[str] | None = None,
) -> None:
    """Assert every `checkCompletedCommit`-only root `check*` gate is mapped or explicitly excluded,
    and every `ROOT_GATE_RULES` path matcher hits at least one tracked file."""
    overlap = sorted(set(rules) & set(exclusions))
    assert not overlap, (
        f"select_affected_tests.py cannot both map and exclude the same root gate(s): {overlap}"
    )
    empty_rules = sorted(
        name
        for name, rule in rules.items()
        if not (
            getattr(rule, "exact", None)
            or getattr(rule, "prefixes", None)
            or getattr(rule, "globs", None)
        )
    )
    assert not empty_rules, (
        f"select_affected_tests.py ROOT_GATE_RULES entries must declare at least one path matcher: {empty_rules}"
    )
    blank_exclusions = sorted(
        name
        for name, reason in exclusions.items()
        if not isinstance(reason, str) or not reason.strip()
    )
    assert not blank_exclusions, (
        f"select_affected_tests.py ROOT_GATE_EXCLUSIONS entries must provide a non-empty reason: {blank_exclusions}"
    )

    required = completed_commit_only_root_gates(manifest)
    covered = set(rules) | set(exclusions)
    missing = sorted(required - covered)
    assert not missing, (
        "gradle/gates.txt declares checkCompletedCommit-only root gate(s) missing from "
        "scripts/select_affected_tests.py ROOT_GATE_RULES / ROOT_GATE_EXCLUSIONS: "
        f"{missing}"
    )
    stale = sorted(covered - required)
    assert not stale, (
        "scripts/select_affected_tests.py ROOT_GATE_RULES / ROOT_GATE_EXCLUSIONS lists "
        "stale gate(s) not exclusive to checkCompletedCommit in gradle/gates.txt: "
        f"{stale}"
    )

    if str(ROOT) not in sys.path:
        sys.path.insert(0, str(ROOT))
    from scripts import select_affected_tests

    tracked = _git_tracked_files(ROOT) if tracked_files is None else tracked_files
    dead_matchers: list[str] = []
    for gate_name, rule in sorted(rules.items()):
        for exact_path in sorted(getattr(rule, "exact", ())):
            normalized = select_affected_tests._normalize_repo_path(exact_path)
            if normalized not in tracked:
                dead_matchers.append(f"{gate_name}: exact '{exact_path}'")
        for prefix in getattr(rule, "prefixes", ()):
            bare = select_affected_tests._normalize_repo_path(prefix)
            if not any(path == bare or path.startswith(bare + "/") for path in tracked):
                dead_matchers.append(f"{gate_name}: prefix '{prefix}'")
        for pattern in getattr(rule, "globs", ()):
            if not any(select_affected_tests._glob_matches(pattern, path) for path in tracked):
                dead_matchers.append(f"{gate_name}: glob '{pattern}'")
    assert not dead_matchers, (
        "scripts/select_affected_tests.py ROOT_GATE_RULES contains stale path matcher(s) "
        f"matching 0 tracked files (update ROOT_GATE_RULES): {dead_matchers}"
    )


def check_integration_members(manifest: Manifest) -> set[str]:
    """Return declared members of `checkIntegration` in `gradle/gates.txt` (excluding `devCheck`)."""
    assert "checkIntegration" in manifest.aggregates, (
        "gradle/gates.txt must declare the checkIntegration aggregate"
    )
    return {
        member for member in manifest.aggregates["checkIntegration"].members if member != "devCheck"
    }


def check_affected_selector_integration_gate_coverage(
    manifest: Manifest,
    rules: dict[str, object],
    tracked_files: set[str] | None = None,
) -> None:
    """Assert every `INTEGRATION_GATE_RULES` entry targets a declared `checkIntegration` member
    and every path matcher hits at least one tracked file."""
    empty_rules = sorted(
        name
        for name, rule in rules.items()
        if not (
            getattr(rule, "exact", None)
            or getattr(rule, "prefixes", None)
            or getattr(rule, "globs", None)
        )
    )
    assert not empty_rules, (
        "select_affected_tests.py INTEGRATION_GATE_RULES entries must declare at least one "
        f"path matcher: {empty_rules}"
    )

    allowed_members = check_integration_members(manifest)
    unknown = sorted(set(rules) - allowed_members)
    assert not unknown, (
        "scripts/select_affected_tests.py INTEGRATION_GATE_RULES lists gate(s) not declared as "
        f"checkIntegration members in gradle/gates.txt: {unknown}"
    )

    if str(ROOT) not in sys.path:
        sys.path.insert(0, str(ROOT))
    from scripts import select_affected_tests

    tracked = _git_tracked_files(ROOT) if tracked_files is None else tracked_files
    dead_matchers: list[str] = []
    for gate_name, rule in sorted(rules.items()):
        for exact_path in sorted(getattr(rule, "exact", ())):
            normalized = select_affected_tests._normalize_repo_path(exact_path)
            if normalized not in tracked:
                dead_matchers.append(f"{gate_name}: exact '{exact_path}'")
        for prefix in getattr(rule, "prefixes", ()):
            bare = select_affected_tests._normalize_repo_path(prefix)
            if not any(path == bare or path.startswith(bare + "/") for path in tracked):
                dead_matchers.append(f"{gate_name}: prefix '{prefix}'")
        for pattern in getattr(rule, "globs", ()):
            if not any(select_affected_tests._glob_matches(pattern, path) for path in tracked):
                dead_matchers.append(f"{gate_name}: glob '{pattern}'")
    assert not dead_matchers, (
        "scripts/select_affected_tests.py INTEGRATION_GATE_RULES contains stale path matcher(s) "
        f"matching 0 tracked files (update INTEGRATION_GATE_RULES): {dead_matchers}"
    )


def self_test_affected_selector() -> None:
    """Verify deterministic PR affected-module test and root-gate selection plus fail-closed fallbacks."""
    if str(ROOT) not in sys.path:
        sys.path.insert(0, str(ROOT))
    from scripts import select_affected_tests

    settings_text = (ROOT / "settings.gradle.kts").read_text(encoding="utf-8")
    dir_to_project = select_affected_tests.parse_subprojects(settings_text)
    all_module_tasks = select_affected_tests.all_module_test_tasks(dir_to_project)
    all_plugin_javadocs = select_affected_tests.all_plugin_javadoc_tasks(dir_to_project)
    all_root_gates = select_affected_tests.all_root_gate_tasks()
    all_integration_gates = select_affected_tests.all_integration_gate_tasks()
    all_fallback_tasks = select_affected_tests.all_fallback_tasks(dir_to_project)
    reverse_deps, external_src_dirs = select_affected_tests.build_project_graph(
        ROOT, dir_to_project
    )

    def select(paths: list[str]) -> list[str]:
        return select_affected_tests.select_test_tasks(
            paths,
            dir_to_project,
            root=ROOT,
            reverse_deps=reverse_deps,
            external_src_dirs=external_src_dirs,
        )

    def pr_tasks(paths: list[str] | None) -> set[str]:
        return set(select_affected_tests.select_pr_tasks(paths, dir_to_project))

    assert pr_tasks(["docs/README.md"]) == {"checkMarkdownLinks", "checkRepositoryHygiene"}
    plugin = pr_tasks(["plugins/shared/psd/src/main/java/Reader.java", "docs/README.md"])
    assert {
        ":plugins:mcp:test",
        ":plugins:mcp:spotlessCheck",
        ":plugins:shared:psd:javadoc",
        "checkPluginPermissionAudit",
    } <= plugin
    assert not {":plugins:demo:test", PR_FAST_GATE} & plugin
    test_only = pr_tasks(["plugins/demo/src/test/java/DemoTest.java"])
    assert {":plugins:demo:test", ":plugins:demo:spotlessCheck"} <= test_only
    assert not {PR_FAST_GATE, "checkPluginBoundaries"} & test_only
    assert {PR_FAST_GATE, ":runtime:test"} <= pr_tasks(["runtime/src/main/java/Example.java"])
    full = {PR_FAST_GATE, BUILDSRC_TEST_TASK, BUILDSRC_SPOTLESS_TASK, *all_fallback_tasks}
    for change in (
        None,
        [],
        ["sdk/api-contracts/current.txt"],
        ["docs/README.md", "unknown"],
        ["plugins/demo/build.gradle.kts"],
    ):
        assert pr_tasks(change) == full

    assert ":plugins:demo:test" in all_module_tasks and ":runtime:test" in all_module_tasks
    assert ":core-contract:test" in all_module_tasks
    assert ":plugins:demo:javadoc" in all_plugin_javadocs
    assert ":plugins:paste-in-place:javadoc" in all_plugin_javadocs
    assert ":plugins:shared:psd:javadoc" in all_plugin_javadocs
    assert ":runtime:javadoc" not in all_plugin_javadocs
    assert (
        "checkFrameworkUpdateTooling" in all_root_gates
        and "checkHostToolingSelfTest" in all_root_gates
    )
    assert "checkPreviewBundleLayout" in all_integration_gates
    assert "checkPreviewBundleLayout" not in all_root_gates
    assert set(all_module_tasks).issubset(all_fallback_tasks)
    assert set(all_plugin_javadocs).issubset(all_fallback_tasks)
    assert set(all_root_gates).issubset(all_fallback_tasks)
    assert set(all_integration_gates).issubset(all_fallback_tasks)

    # Leaf plugin README and Java source stay narrowly scoped (checkSdkApiCurrent runs in devCheck),
    # and always include the plugin's own :javadoc task for immediate PR feedback.
    assert select(["plugins/paste-in-place/README.md"]) == [
        ":plugins:paste-in-place:javadoc",
        ":plugins:paste-in-place:test",
    ]
    assert select(["plugins/paste-in-place/src/main/java/Paste.java"]) == [
        ":plugins:paste-in-place:javadoc",
        ":plugins:paste-in-place:test",
    ]
    # Direct + reverse dependent resolution (including plugin :javadoc for affected plugins).
    assert select(["plugins/demo/src/main/java/Demo.java"]) == [
        ":plugins:demo:javadoc",
        ":plugins:demo:test",
        ":testing:integration-tests:test",
    ]
    assert select(["runtime/src/main/java/App.java"]) == [
        ":bootstrap:test",
        ":runtime:test",
        ":testing:integration-tests:test",
    ]
    assert select(["plugins/demo/README.md", "runtime/src/main/java/App.java"]) == [
        ":bootstrap:test",
        ":plugins:demo:javadoc",
        ":plugins:demo:test",
        ":runtime:test",
        ":testing:integration-tests:test",
    ]
    # Multi-hop reverse plugin dependencies: atlas-maxrects-bssf -> atlas-bitmask-nesting -> atlas-folder-layout (+ integration-tests).
    assert select(["plugins/atlas-maxrects-bssf/src/main/java/Packer.java"]) == [
        ":plugins:atlas-bitmask-nesting:javadoc",
        ":plugins:atlas-bitmask-nesting:test",
        ":plugins:atlas-folder-layout:javadoc",
        ":plugins:atlas-folder-layout:test",
        ":plugins:atlas-maxrects-bssf:javadoc",
        ":plugins:atlas-maxrects-bssf:test",
        ":testing:integration-tests:test",
    ]
    # Shared plugin subprojects under plugins/shared/ map to their own tests/javadoc + consuming plugins + reverse dependents.
    assert select(["plugins/shared/psd/src/main/java/Foo.java"]) == [
        ":plugins:external-psd-edit:javadoc",
        ":plugins:external-psd-edit:test",
        ":plugins:mcp:javadoc",
        ":plugins:mcp:test",
        ":plugins:psd-clip-mask-import:javadoc",
        ":plugins:psd-clip-mask-import:test",
        ":plugins:shared:psd:javadoc",
        ":plugins:shared:psd:test",
        ":testing:integration-tests:test",
    ]
    assert select(["plugins/shared/declarative-mesh/src/main/java/Bar.java"]) == [
        ":plugins:mcp:javadoc",
        ":plugins:mcp:test",
        ":plugins:shared:declarative-mesh:javadoc",
        ":plugins:shared:declarative-mesh:test",
        ":plugins:turbo-mesh:javadoc",
        ":plugins:turbo-mesh:test",
        ":testing:integration-tests:test",
    ]
    assert select(["plugins/shared/settings-binding/src/main/java/Baz.java"]) == [
        ":plugins:acp:javadoc",
        ":plugins:acp:test",
        ":plugins:atlas-bitmask-nesting:javadoc",
        ":plugins:atlas-bitmask-nesting:test",
        ":plugins:atlas-dalsoo-polygon:javadoc",
        ":plugins:atlas-dalsoo-polygon:test",
        ":plugins:atlas-folder-layout:javadoc",
        ":plugins:atlas-folder-layout:test",
        ":plugins:atlas-maxrects-bssf:javadoc",
        ":plugins:atlas-maxrects-bssf:test",
        ":plugins:boundingbox-warp-mirror:javadoc",
        ":plugins:boundingbox-warp-mirror:test",
        ":plugins:external-psd-edit:javadoc",
        ":plugins:external-psd-edit:test",
        ":plugins:frame-animation-import:javadoc",
        ":plugins:frame-animation-import:test",
        ":plugins:main-view-ime-lock:javadoc",
        ":plugins:main-view-ime-lock:test",
        ":plugins:mcp:javadoc",
        ":plugins:mcp:test",
        ":plugins:palette-flyout:javadoc",
        ":plugins:palette-flyout:test",
        ":plugins:protected-export:javadoc",
        ":plugins:protected-export:test",
        ":plugins:shared:settings-binding:javadoc",
        ":plugins:shared:settings-binding:test",
        ":plugins:ui-theme:javadoc",
        ":plugins:ui-theme:test",
        ":plugins:webdav-backup:javadoc",
        ":plugins:webdav-backup:test",
        ":testing:integration-tests:test",
    ]
    assert select(["plugins/shared/digest-utils/src/main/java/Qux.java"]) == [
        ":plugins:acp:javadoc",
        ":plugins:acp:test",
        ":plugins:atlas-dalsoo-polygon:javadoc",
        ":plugins:atlas-dalsoo-polygon:test",
        ":plugins:atlas-folder-layout:javadoc",
        ":plugins:atlas-folder-layout:test",
        ":plugins:mcp:javadoc",
        ":plugins:mcp:test",
        ":plugins:model-import-3d:javadoc",
        ":plugins:model-import-3d:test",
        ":plugins:modeling-guide:javadoc",
        ":plugins:modeling-guide:test",
        ":plugins:parameter-lock:javadoc",
        ":plugins:parameter-lock:test",
        ":plugins:parameter-sync:javadoc",
        ":plugins:parameter-sync:test",
        ":plugins:protected-export:javadoc",
        ":plugins:protected-export:test",
        ":plugins:recent-preview:javadoc",
        ":plugins:recent-preview:test",
        ":plugins:shared:digest-utils:javadoc",
        ":plugins:shared:digest-utils:test",
        ":testing:integration-tests:test",
    ]
    assert select(["plugins/shared/io-utils/src/main/java/Qux.java"]) == [
        ":plugins:acp:javadoc",
        ":plugins:acp:test",
        ":plugins:mcp:javadoc",
        ":plugins:mcp:test",
        ":plugins:physics-gif-recorder:javadoc",
        ":plugins:physics-gif-recorder:test",
        ":plugins:shared:io-utils:javadoc",
        ":plugins:shared:io-utils:test",
        ":testing:integration-tests:test",
    ]
    assert select(["plugins/shared/swing-utils/src/main/java/Swing.java"]) == [
        ":plugins:acp:javadoc",
        ":plugins:acp:test",
        ":plugins:boundingbox-warp-mirror:javadoc",
        ":plugins:boundingbox-warp-mirror:test",
        ":plugins:command-palette:javadoc",
        ":plugins:command-palette:test",
        ":plugins:deformer-batch-rename:javadoc",
        ":plugins:deformer-batch-rename:test",
        ":plugins:mirror-relation:javadoc",
        ":plugins:mirror-relation:test",
        ":plugins:model-import-3d:javadoc",
        ":plugins:model-import-3d:test",
        ":plugins:psd-clip-mask-import:javadoc",
        ":plugins:psd-clip-mask-import:test",
        ":plugins:scene-palette-enhancer:javadoc",
        ":plugins:scene-palette-enhancer:test",
        ":plugins:shared:swing-utils:javadoc",
        ":plugins:shared:swing-utils:test",
        ":plugins:texture-atlas-stats:javadoc",
        ":plugins:texture-atlas-stats:test",
        ":plugins:ui-theme:javadoc",
        ":plugins:ui-theme:test",
        ":testing:integration-tests:test",
    ]
    # External rootProject.file(...) java.srcDir consumer.
    assert select(["validation/shared/src/dev/turboism/validation/shared/Foo.java"]) == [
        ":testing:integration-tests:test",
    ]
    # testing/test-support fans out via buildSrc plugin conventions + direct dependents.
    test_support_tasks = set(select(["testing/test-support/src/main/java/Support.java"]))
    assert {
        ":testing:test-support:test",
        ":bootstrap:test",
        ":runtime:test",
        ":testing:integration-tests:test",
        ":plugins:demo:javadoc",
        ":plugins:demo:test",
        ":plugins:mcp:javadoc",
        ":plugins:mcp:test",
        ":plugins:paste-in-place:javadoc",
        ":plugins:paste-in-place:test",
    }.issubset(test_support_tasks)
    assert ":sdk:test" not in test_support_tasks and ":core-contract:test" not in test_support_tasks

    # Path-to-root-gate mapping checks for checkCompletedCommit-only gates.
    assert select([".github/workflows/release.yml"]) == ["checkFrameworkUpdateTooling"]
    assert select(["./.github/workflows/release-github-only.yml"]) == [
        "checkFrameworkUpdateTooling"
    ]
    assert select(["packaging/framework-update-layout.json"]) == [
        "checkBootstrapReceipt",
        "checkFrameworkUpdateTooling",
    ]
    assert select(["compatibility/cubism/capabilities.md"]) == ["checkHostToolingSelfTest"]
    assert select(["scripts/test/test_host_validation_static_gates.py"]) == [
        "checkHostToolingSelfTest"
    ]
    assert select(["scripts/verification-sources/model-update-targets.json"]) == [
        "checkVerificationSources"
    ]
    # SDK snapshot gates are promoted into devCheck and no longer managed by ROOT_GATE_RULES.
    assert "checkSdkApiCurrent" not in all_root_gates
    assert "checkPythonSdkApiCurrent" not in all_root_gates
    assert select_affected_tests.select_root_gate_tasks(["sdk/api-contracts/current.txt"]) == []
    assert select(["scripts/test/test_sdk_api_baseline.sh"]) == [
        "checkHostToolingSelfTest",
        "checkSdkApiBaselineTool",
    ]
    assert select(["scripts/test/test_bootstrap_receipt.py"]) == [
        "checkBootstrapReceipt",
        "checkHostToolingSelfTest",
    ]
    assert select(["scripts/test/test_render_localized_changelogs.py"]) == [
        "checkHostToolingSelfTest",
        "checkLocalizedChangelogsSelfTest",
    ]
    assert select(["scripts/test/test_structured_changelog.py"]) == [
        "checkHostToolingSelfTest",
        "checkStructuredChangelogSelfTest",
    ]
    assert select(["scripts/test/test_image_performance_probe.py"]) == [
        "checkHostToolingSelfTest",
        "checkPerformanceProbeReports",
    ]
    assert select(["scripts/plugin_event_metadata.py"]) == ["checkPluginEventReference"]
    assert "checkPluginEventReference" in select(
        ["plugins/demo/src/main/resources/META-INF/turboism/plugin.json"]
    )
    assert select(["testing/host-validation/image-archive/test/NativeHookHandlesTest.java"]) == [
        "checkNativeHookHandles",
        "checkNativeTextureFactorySelection",
    ]

    # Integration packaging gate selection for :bootstrap and preview bundle inputs.
    assert select(
        [
            "bootstrap/src/main/java/dev/turboism/bootstrap/installer/PerformanceFpsHookInstaller.java"
        ]
    ) == [
        ":bootstrap:test",
        ":runtime:test",
        ":testing:integration-tests:test",
        "checkPreviewBundleLayout",
    ]
    assert select(["scripts/preview/launch-cubism-turboism.ps1"]) == [
        "checkHostToolingSelfTest",
        "checkPreviewBundleLayout",
    ]
    assert select(["packaging/README-preview.md"]) == [
        "checkFrameworkUpdateTooling",
        "checkPreviewBundleLayout",
    ]
    assert select_affected_tests.select_integration_gate_tasks(
        ["gradle/distribution-preview.gradle.kts"]
    ) == ["checkPreviewBundleLayout"]
    assert "checkPreviewBundleLayout" in select(["gradle/distribution-preview.gradle.kts"])
    assert select(["gradle/distribution-preview.gradle.kts"]) == all_fallback_tasks

    # Host-validation packaging and transport integration gate selection.
    for psd_validation_path in (
        "plugins/psd-clip-mask-import/src/main/java/dev/turboism/plugin/psdclipmaskimport/model/PsdClipMaskPlanner.java",
        "scripts/preview/package-windows-psd-clip-mask-validation.sh",
        "scripts/preview/check-psd-clip-mask-validation-bundle.sh",
        "scripts/preview/windows-psd-clip-mask-validation-plugin.json",
        "scripts/preview/windows-psd-clip-mask-validation-messages.properties",
        "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/WindowsPsdClipMaskValidationProbe.java",
    ):
        assert select_affected_tests.select_integration_gate_tasks([psd_validation_path]) == [
            "checkPsdClipMaskHostValidationBundle"
        ]
        assert "checkPsdClipMaskHostValidationBundle" in select([psd_validation_path])
        assert "checkPsdClipMaskHostValidationBundle" in select_affected_tests.select_pr_tasks(
            [psd_validation_path], dir_to_project, root=ROOT
        )
    assert select_affected_tests.select_integration_gate_tasks(
        ["scripts/preview/package-windows-history-panel-validation.sh"]
    ) == ["checkHistoryValidationProbePackaging"]
    assert "checkHistoryValidationProbePackaging" in select(
        ["scripts/test/test_history_validation_probe_packaging.sh"]
    )
    assert select_affected_tests.select_integration_gate_tasks(
        ["scripts/test/test_cubism_host_validation_local_transport.sh"]
    ) == ["checkCubismHostValidationLocalTransport"]
    assert select_affected_tests.select_integration_gate_tasks(
        ["scripts/preview/host-validation-transport.sh"]
    ) == [
        "checkCubismHostValidationLocalTransport",
        "checkHistoryValidationProbePackaging",
    ]
    assert "checkCubismHostValidationLocalTransport" in select(
        ["scripts/preview/host-validation-transport.sh"]
    )
    assert "checkHistoryValidationProbePackaging" in select(
        ["scripts/preview/host-validation-transport.sh"]
    )
    for host_gate in (
        "checkCubismHostValidationLocalTransport",
        "checkHistoryValidationProbePackaging",
        "checkPsdClipMaskHostValidationBundle",
    ):
        assert host_gate in all_integration_gates
        assert host_gate in all_fallback_tasks
        assert host_gate in select_affected_tests.select_pr_tasks(
            ["sdk/build.gradle.kts"], dir_to_project, root=ROOT
        )

    # Non-code docs outside module directories remain fast (no module tests or root gates).
    assert select(["docs/README.md"]) == []

    # Python SDK generator, runtime template, API tooling, and Python SDK unit tests
    # trigger the targeted Python SDK PR gates without pulling in unrelated module tests
    # (deduplicating checkPythonSdkSelfTest whenever checkHostToolingSelfTest is already selected).
    for gen_path in (
        "scripts/generate_python_sdk.py",
        "scripts/python_sdk_gen/java_render.py",
        "scripts/python_sdk_gen/python_render.py",
    ):
        assert select([gen_path]) == [
            ":runtime:pythonRuntimeTests",
            "checkPythonSdkApiCurrent",
            "checkPythonSdkSelfTest",
        ]
    for host_tooling_python_sdk_path in (
        "scripts/python_sdk_template/_runtime.py",
        "scripts/test/test_generate_python_sdk.py",
        "scripts/test/test_python_event_subscription.py",
        "scripts/test/test_python_worker_sandbox.py",
        "scripts/test/run_host_tooling_selftest.py",
    ):
        assert select([host_tooling_python_sdk_path]) == [
            ":runtime:pythonRuntimeTests",
            "checkHostToolingSelfTest",
            "checkPythonSdkApiCurrent",
        ], (
            f"{host_tooling_python_sdk_path} must select targeted Python runtime + host tooling + Python API gates"
        )

    for sdk_api_tool_path in (
        "scripts/sdk-api/sdk_api_compat.py",
        "scripts/sdk-api/java/SdkJavadocExtractor.java",
    ):
        assert select([sdk_api_tool_path]) == [
            ":runtime:pythonRuntimeTests",
            "checkPythonSdkApiCurrent",
            "checkPythonSdkSelfTest",
            "checkSdkApiBaselineTool",
        ], f"{sdk_api_tool_path} must select targeted Python SDK and SDK API baseline gates"

    # Combining a Python SDK change with a leaf plugin keeps both narrowly scoped.
    assert select(
        ["plugins/paste-in-place/src/main/java/Paste.java", "scripts/generate_python_sdk.py"]
    ) == [
        ":plugins:paste-in-place:javadoc",
        ":plugins:paste-in-place:test",
        ":runtime:pythonRuntimeTests",
        "checkPythonSdkApiCurrent",
        "checkPythonSdkSelfTest",
    ]

    # Python host/gateway changes in :runtime trigger :runtime:test (deduplicating
    # :runtime:pythonRuntimeTests) plus Python SDK unit tests and API snapshot verification.
    runtime_with_python_sdk = [
        ":bootstrap:test",
        ":runtime:test",
        ":testing:integration-tests:test",
        "checkPythonSdkApiCurrent",
        "checkPythonSdkSelfTest",
    ]
    for runtime_python_path in (
        "runtime/src/main/java/dev/turboism/script/host/PythonHost.java",
        "runtime/src/test/java/dev/turboism/script/gateway/PythonSdkGatewaySessionPermissionTest.java",
        "runtime/src/main/java/dev/turboism/kernel/PythonPluginManager.java",
        "runtime/src/test/java/dev/turboism/kernel/PythonPluginRuntimeParityTest.java",
        "runtime/src/main/java/dev/turboism/pluginmanagement/PythonPluginInstaller.java",
        "runtime/src/test/java/dev/turboism/pluginmanagement/PythonPluginZipInstallerTest.java",
    ):
        assert select([runtime_python_path]) == runtime_with_python_sdk, (
            f"{runtime_python_path} must trigger runtime + Python SDK gates (deduplicating pythonRuntimeTests)"
        )

    # Combining a Python SDK template change with a general :runtime change deduplicates both
    # :runtime:pythonRuntimeTests (covered by :runtime:test) and checkPythonSdkSelfTest
    # (covered by checkHostToolingSelfTest).
    assert select(
        ["runtime/src/main/java/App.java", "scripts/python_sdk_template/_runtime.py"]
    ) == [
        ":bootstrap:test",
        ":runtime:test",
        ":testing:integration-tests:test",
        "checkHostToolingSelfTest",
        "checkPythonSdkApiCurrent",
    ]

    # SDK changes (including Python API snapshot contracts) fall back to all module tests +
    # all managed root gates (already covering :runtime:test and checkHostToolingSelfTest
    # without duplicating :runtime:pythonRuntimeTests or checkPythonSdkSelfTest;
    # checkPythonSdkApiCurrent runs in devCheck).
    for sdk_path in (
        "sdk/src/main/java/dev/turboism/sdk/Plugin.java",
        "sdk/api-contracts/python-current.json",
    ):
        assert select([sdk_path]) == all_fallback_tasks, (
            f"{sdk_path} must fall back to all module tests and managed root gates"
        )

    # Shared build inputs and unmapped plugins/shared/ paths fail closed to all module tests + all managed root gates.
    for fallback_path in (
        "build.gradle.kts",
        "settings.gradle.kts",
        "gradle.properties",
        "gradlew",
        "gradle/gates.txt",
        "buildSrc/src/main/java/dev/turboism/gradle/internal/GateManifest.java",
        "core/contract/src/main/java/dev/turboism/core/Contract.java",
        "core/persistence/src/main/java/dev/turboism/core/Persistence.java",
        "plugins/build.gradle.kts",
        "plugins/shared/new-helper/Foo.java",
    ):
        assert select([fallback_path]) == all_fallback_tasks, (
            f"{fallback_path} must fall back to all module tests and managed root gates"
        )
    assert select_affected_tests.git_changed_paths(ROOT, "", "HEAD") is None

    scripts_dir = str(ROOT / "scripts")
    if scripts_dir not in sys.path:
        sys.path.insert(0, scripts_dir)
    import check_formatting_coverage

    sample_subprojects = check_formatting_coverage.parse_subproject_dirs(
        (ROOT / "settings.gradle.kts").read_text(encoding="utf-8")
    )
    for active_py in (
        "scripts/example.py",
        "packaging/windows-installer/example.py",
        "plugins/demo/artwork/example.py",
        "testing/host-validation/example.py",
        "validation/probe/run.py",
    ):
        assert check_formatting_coverage.classify_python_path(active_py) == "active", active_py
    for uncovered_py in ("tools/new_script.py", "stray.py"):
        assert check_formatting_coverage.classify_python_path(uncovered_py) == "uncovered", (
            uncovered_py
        )

    for active_java in (
        "buildSrc/src/main/java/Example.java",
        "runtime/src/main/java/Example.java",
        "core/persistence/src/main/java/Example.java",
        "plugins/shared/psd/src/main/java/Example.java",
        "packaging/java-installer/listener-src/Example.java",
        "scripts/SdkApiRefs.java",
        "scripts/sdk-api/java/Example.java",
        "scripts/test/java/Example.java",
        "scripts/verification-sources/templates/Example.java",
        "testing/host-validation/image-archive/src/Example.java",
        "plugins/turbo-mesh/prototypes/texture-regions/Example.java",
        "validation/probe/Example.java",
    ):
        assert (
            check_formatting_coverage.classify_java_path(active_java, sample_subprojects)
            == "active"
        ), active_java
    for uncovered_java in (
        "tools/Example.java",
        "packaging/other/Example.java",
        "plugins/demo/extra/Example.java",
    ):
        assert (
            check_formatting_coverage.classify_java_path(uncovered_java, sample_subprojects)
            == "uncovered"
        ), uncovered_java

    bad_py, bad_java = check_formatting_coverage.find_uncovered_paths(
        [
            "scripts/ok.py",
            "validation/probe/ok.py",
            "tools/unregistered.py",
            "packaging/java-installer/listener-src/Ok.java",
            "validation/probe/Ok.java",
            "tools/Unregistered.java",
        ],
        sample_subprojects,
    )
    assert bad_py == ["tools/unregistered.py"], bad_py
    assert bad_java == ["tools/Unregistered.java"], bad_java

    # Extended formatting/lint coverage checks for *.gradle.kts, *.json, and Shell scripts.
    root_json_excludes = check_formatting_coverage.parse_root_json_excludes(
        (ROOT / "build.gradle.kts").read_text(encoding="utf-8")
    )
    for active_kts in (
        "build.gradle.kts",
        "settings.gradle.kts",
        "gradle/verification/code-quality.gradle.kts",
        "packaging/java-installer/installer.gradle.kts",
        "buildSrc/build.gradle.kts",
        "buildSrc/src/main/kotlin/turboism.java-conventions.gradle.kts",
        "runtime/build.gradle.kts",
        "plugins/build.gradle.kts",
        "plugins/shared/build.gradle.kts",
        "testing/build.gradle.kts",
    ):
        assert (
            check_formatting_coverage.classify_gradle_kts_path(active_kts, sample_subprojects)
            == "active"
        ), active_kts
    assert (
        check_formatting_coverage.classify_gradle_kts_path(
            "validation/probe/build.gradle.kts", sample_subprojects
        )
        == "uncovered"
    )
    assert (
        check_formatting_coverage.classify_gradle_kts_path(
            "tools/build.gradle.kts", sample_subprojects
        )
        == "uncovered"
    )

    for active_json in (
        "compatibility/cubism/reviewed-releases.json",
        "distribution/changelog.json",
        "distribution/beta-changelog.json",
        "distribution/release-notes/0.70.18.json",
        "docs/architecture/dependency-inventory.json",
        "packaging/market-plugins.json",
        "sdk/api-contracts/python-current.json",
        "runtime/src/main/resources/example.json",
        "scripts/shellcheck-warning-baseline.json",
        "validation/shared/probe-host-mappings.json",
        "validation/probe/src/META-INF/turboism/plugin.json",
        "validation/texture-atlas-current-page/host-ab-summary.json",
        "validation/cubism-version-matrix/inventory.json",
        "validation/atlas-nesting-host-probe/compatibility-evidence.json",
    ):
        assert (
            check_formatting_coverage.classify_json_path(
                active_json, sample_subprojects, root_json_excludes
            )
            == "active"
        ), active_json
    for exempt_json in ("testing/fixtures/sample.json",):
        assert (
            check_formatting_coverage.classify_json_path(
                exempt_json, sample_subprojects, root_json_excludes
            )
            == "exempt"
        ), exempt_json
    assert (
        check_formatting_coverage.classify_json_path(
            "custom-excluded/sample.json", sample_subprojects, ("custom-excluded/**",)
        )
        == "uncovered"
    )

    assert check_formatting_coverage.classify_shell_path("scripts/check_shell_lint.sh") == "active"
    assert (
        check_formatting_coverage.classify_shell_path("packaging/java-installer/uninstall.command")
        == "active"
    )
    assert (
        check_formatting_coverage.classify_shell_path(
            ".githooks/pre-commit", has_posix_shebang=True
        )
        == "active"
    )
    assert check_formatting_coverage.classify_shell_path("tools/untracked.bash") == "uncovered"

    all_uncovered = check_formatting_coverage.find_all_uncovered_paths(
        [
            "scripts/ok.py",
            "tools/unregistered.py",
            "runtime/src/main/java/Ok.java",
            "tools/Unregistered.java",
            "runtime/build.gradle.kts",
            "tools/build.gradle.kts",
            "packaging/market-plugins.json",
            "custom-excluded/data.json",
            "packaging/java-installer/uninstall.command",
            "tools/stray.bash",
        ],
        sample_subprojects,
        root_json_excludes=("custom-excluded/**",),
    )
    assert all_uncovered == {
        "python": ["tools/unregistered.py"],
        "java": ["tools/Unregistered.java"],
        "gradle_kts": ["tools/build.gradle.kts"],
        "json": ["custom-excluded/data.json"],
        "shell": ["tools/stray.bash"],
    }, all_uncovered

    formatting_inputs = check_formatting_coverage.list_tracked_formatting_inputs(
        [
            "scripts/ok.py",
            "tools/stray.dash",
            "tools/stray.ash",
            "tools/custom-bin",
            "tools/script.bash",
            "README.md",
        ],
        shebang_shell_paths={"tools/custom-bin", "tools/script.bash"},
    )
    assert formatting_inputs == [
        "scripts/ok.py",
        "shebang:tools/custom-bin",
        "shebang:tools/script.bash",
        "tools/stray.ash",
        "tools/stray.dash",
    ], formatting_inputs

    # Audit rule check: scripts/check-workflows.py must reject non-literal require_token in release workflows.
    import importlib.util

    wf_spec = importlib.util.spec_from_file_location(
        "check_workflows", ROOT / "scripts/check-workflows.py"
    )
    assert wf_spec is not None and wf_spec.loader is not None
    check_workflows = importlib.util.module_from_spec(wf_spec)
    wf_spec.loader.exec_module(check_workflows)
    bad_release_yaml = (
        "jobs:\n"
        "  host-table-jar-verification:\n"
        "    uses: ./.github/workflows/host-table-jar-verification.yml\n"
        "    with:\n"
        "      source_sha: ${{ github.sha }}\n"
        "      require_token: ${{ vars.HOST_TABLE_JAR_VERIFICATION_REQUIRED == 'true' }}\n"
    )
    bad_violations = check_workflows.audit_workflow_text(
        bad_release_yaml, ".github/workflows/release.yml"
    )
    assert any("require_token: true" in v for v in bad_violations), bad_violations
    good_release_yaml = bad_release_yaml.replace(
        "${{ vars.HOST_TABLE_JAR_VERIFICATION_REQUIRED == 'true' }}", "true"
    )
    assert (
        check_workflows.audit_workflow_text(good_release_yaml, ".github/workflows/release.yml")
        == []
    )

    # Audit rule check: scripts/check-workflows.py must enforce single-writer setup-gradle cache governance.
    setup_gradle_sha = "e8fca55a592a1b6a1217db26eec54c8faaf5aceb"
    bad_non_allowlisted_writable_yaml = (
        "jobs:\n"
        "  release-gates:\n"
        "    runs-on: ubuntu-24.04\n"
        "    steps:\n"
        "      - name: Set up Gradle\n"
        f"        uses: gradle/actions/setup-gradle@{setup_gradle_sha}\n"
        "        with:\n"
        "          cache-read-only: ${{ github.ref != 'refs/heads/main' }}\n"
    )
    non_allowlisted_violations = check_workflows.audit_workflow_text(
        bad_non_allowlisted_writable_yaml, ".github/workflows/unified-channel-checks.yml"
    )
    assert any("cache-read-only: true" in v for v in non_allowlisted_violations), (
        non_allowlisted_violations
    )
    good_non_allowlisted_readonly_yaml = bad_non_allowlisted_writable_yaml.replace(
        "${{ github.ref != 'refs/heads/main' }}", "true"
    )
    assert (
        check_workflows.audit_workflow_text(
            good_non_allowlisted_readonly_yaml, ".github/workflows/unified-channel-checks.yml"
        )
        == []
    )

    bad_ci_other_job_yaml = (
        "jobs:\n"
        "  extra-job:\n"
        "    runs-on: ubuntu-24.04\n"
        "    steps:\n"
        f"      - uses: gradle/actions/setup-gradle@{setup_gradle_sha}\n"
        "        with:\n"
        "          cache-read-only: ${{ github.ref != 'refs/heads/main' }}\n"
        "          cache-cleanup: on-success\n"
    )
    ci_other_job_violations = check_workflows.audit_workflow_text(
        bad_ci_other_job_yaml, ".github/workflows/ci.yml"
    )
    assert any("cache-read-only: true" in v for v in ci_other_job_violations), (
        ci_other_job_violations
    )

    bad_writer_missing_cleanup_yaml = (
        "jobs:\n"
        "  dev-check:\n"
        "    runs-on: ubuntu-24.04\n"
        "    steps:\n"
        "      - name: Set up Gradle\n"
        f"        uses: gradle/actions/setup-gradle@{setup_gradle_sha}\n"
        "        with:\n"
        "          cache-read-only: ${{ github.ref != 'refs/heads/main' }}\n"
    )
    missing_cleanup_violations = check_workflows.audit_workflow_text(
        bad_writer_missing_cleanup_yaml, ".github/workflows/ci.yml"
    )
    assert any("cache-cleanup" in v for v in missing_cleanup_violations), missing_cleanup_violations

    bad_writer_on_success_cleanup_yaml = (
        "jobs:\n"
        "  dev-check:\n"
        "    runs-on: ubuntu-24.04\n"
        "    steps:\n"
        "      - name: Set up Gradle\n"
        f"        uses: gradle/actions/setup-gradle@{setup_gradle_sha}\n"
        "        with:\n"
        "          cache-read-only: ${{ github.ref != 'refs/heads/main' }}\n"
        "          cache-cleanup: on-success\n"
    )
    on_success_cleanup_violations = check_workflows.audit_workflow_text(
        bad_writer_on_success_cleanup_yaml, ".github/workflows/ci.yml"
    )
    assert any("cache-cleanup: always" in v for v in on_success_cleanup_violations), (
        on_success_cleanup_violations
    )

    bad_writer_never_cleanup_yaml = bad_writer_on_success_cleanup_yaml.replace(
        "cache-cleanup: on-success", "cache-cleanup: never"
    )
    never_cleanup_violations = check_workflows.audit_workflow_text(
        bad_writer_never_cleanup_yaml, ".github/workflows/ci.yml"
    )
    assert any("cache-cleanup: always" in v for v in never_cleanup_violations), (
        never_cleanup_violations
    )

    bad_writer_unrestricted_write_yaml = (
        "jobs:\n"
        "  dev-check:\n"
        "    runs-on: ubuntu-24.04\n"
        "    steps:\n"
        "      - name: Set up Gradle\n"
        f"        uses: gradle/actions/setup-gradle@{setup_gradle_sha}\n"
        "        with:\n"
        "          cache-read-only: false\n"
        "          cache-cleanup: always\n"
    )
    unrestricted_write_violations = check_workflows.audit_workflow_text(
        bad_writer_unrestricted_write_yaml, ".github/workflows/ci.yml"
    )
    assert any("refs/heads/main" in v for v in unrestricted_write_violations), (
        unrestricted_write_violations
    )

    good_writer_yaml = (
        "jobs:\n"
        "  dev-check:\n"
        "    runs-on: ubuntu-24.04\n"
        "    steps:\n"
        "      - name: Set up Gradle\n"
        f"        uses: gradle/actions/setup-gradle@{setup_gradle_sha}\n"
        "        with:\n"
        "          cache-read-only: ${{ github.ref != 'refs/heads/main' }}\n"
        "          cache-cleanup: always\n"
    )
    assert check_workflows.audit_workflow_text(good_writer_yaml, ".github/workflows/ci.yml") == []

    # Verify CI uses the CI-only init script and event-driven cache pruning workflow contract.
    ci_text = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
    assert "cache-cleanup: always" in ci_text
    assert ci_text.count("--init-script gradle/init-ci-cache.gradle.kts") == 2
    init_cache_script = (ROOT / "gradle/init-ci-cache.gradle.kts").read_text(encoding="utf-8")
    assert "buildCache.setRemoveUnusedEntriesAfterDays(1)" in init_cache_script

    prune_wf = yaml.safe_load(
        (ROOT / ".github/workflows/prune-gradle-build-cache.yml").read_text(encoding="utf-8")
    )
    assert prune_wf["permissions"] == {"actions": "write", "contents": "read"}
    prune_on = prune_wf.get("on", prune_wf.get(True, {}))
    assert prune_on["workflow_run"]["workflows"] == ["CI"]
    assert prune_on["workflow_run"]["branches"] == ["main"]
    assert prune_on["workflow_run"]["types"] == ["completed"]
    assert "workflow_dispatch" in prune_on

    # Unit-test scripts/prune_gradle_build_cache.py selection, shared-cache preservation, and 404 idempotency.
    prune_spec = importlib.util.spec_from_file_location(
        "prune_gradle_build_cache", ROOT / "scripts/prune_gradle_build_cache.py"
    )
    assert prune_spec is not None and prune_spec.loader is not None
    prune_mod = importlib.util.module_from_spec(prune_spec)
    sys.modules["prune_gradle_build_cache"] = prune_mod
    prune_spec.loader.exec_module(prune_mod)

    sample_entries = [
        prune_mod.CacheEntry(
            101, "gradle-build-cache-v2-old", "refs/heads/main", "2026-12-28T18:00:00Z", 3000
        ),
        prune_mod.CacheEntry(
            103, "gradle-build-cache-v2-new", "refs/heads/main", "2026-12-28T21:00:00Z", 3200
        ),
        prune_mod.CacheEntry(
            102, "gradle-build-cache-v2-mid", "refs/heads/main", "2026-12-28T20:00:00Z", 3100
        ),
        prune_mod.CacheEntry(
            201,
            "gradle-home-v2|Linux-X64|dev-check[a]",
            "refs/heads/main",
            "2026-12-28T17:00:00Z",
            500,
        ),
        prune_mod.CacheEntry(
            202,
            "gradle-home-v2|Linux-X64|dev-check[b]",
            "refs/heads/main",
            "2026-12-28T19:00:00Z",
            510,
        ),
        prune_mod.CacheEntry(
            203,
            "gradle-home-v2|Linux-X64|dev-check[c]",
            "refs/heads/main",
            "2026-12-28T21:05:00Z",
            520,
        ),
        prune_mod.CacheEntry(
            301, "gradle-dependencies-v2-abc", "refs/heads/main", "2026-12-20T00:00:00Z", 400
        ),
        prune_mod.CacheEntry(
            302, "gradle-wrapper-zips-v2-def", "refs/heads/main", "2026-12-20T00:00:00Z", 200
        ),
        prune_mod.CacheEntry(
            303, "gradle-transforms-v2-ghi", "refs/heads/main", "2026-12-20T00:00:00Z", 150
        ),
        prune_mod.CacheEntry(
            304,
            "gradle-generated-gradle-jars-v2-jkl",
            "refs/heads/main",
            "2026-12-20T00:00:00Z",
            100,
        ),
        prune_mod.CacheEntry(
            401, "gradle-build-cache-v2-pr", "refs/pull/42/merge", "2026-12-28T10:00:00Z", 999
        ),
    ]
    plan_default = prune_mod.select_caches_to_delete(sample_entries)
    assert [e.cache_id for e in plan_default.kept] == [103, 203, 202]
    assert [e.cache_id for e in plan_default.to_delete] == [102, 101, 201]
    assert {e.cache_id for e in plan_default.skipped} == {301, 302, 303, 304, 401}

    plan_keep_two = prune_mod.select_caches_to_delete(
        sample_entries, keep_build_cache=2, keep_gradle_home=1
    )
    assert [e.cache_id for e in plan_keep_two.kept] == [103, 102, 203]
    assert [e.cache_id for e in plan_keep_two.to_delete] == [101, 202, 201]

    import io
    import urllib.error

    class _FakeResponse:
        def __init__(self, payload: dict[str, object]) -> None:
            self._data = json.dumps(payload).encode("utf-8")

        def read(self) -> bytes:
            return self._data

        def __enter__(self) -> _FakeResponse:
            return self

        def __exit__(self, *_args: object) -> None:
            return None

    deleted_urls: list[str] = []

    def _fake_opener(req: object) -> _FakeResponse:
        method = req.get_method()  # type: ignore[attr-defined]
        url = req.full_url  # type: ignore[attr-defined]
        if method == "GET":
            return _FakeResponse(
                {
                    "total_count": 3,
                    "actions_caches": [
                        {
                            "id": 103,
                            "key": "gradle-build-cache-v2-new",
                            "ref": "refs/heads/main",
                            "created_at": "2026-12-28T21:00:00Z",
                            "size_in_bytes": 3200,
                        },
                        {
                            "id": 102,
                            "key": "gradle-build-cache-v2-mid",
                            "ref": "refs/heads/main",
                            "created_at": "2026-12-28T20:00:00Z",
                            "size_in_bytes": 3100,
                        },
                        {
                            "id": 101,
                            "key": "gradle-build-cache-v2-old",
                            "ref": "refs/heads/main",
                            "created_at": "2026-12-28T18:00:00Z",
                            "size_in_bytes": 3000,
                        },
                    ],
                }
            )
        assert method == "DELETE"
        deleted_urls.append(url)
        if url.endswith("/101"):
            raise urllib.error.HTTPError(url, 404, "Not Found", {}, io.BytesIO(b""))
        return _FakeResponse({})

    summary = prune_mod.prune_caches(
        "https://api.github.com", "turboism/Turboism", "tok", opener=_fake_opener
    )
    assert summary.kept == 1
    assert summary.deleted == 1
    assert summary.already_gone == 1
    assert summary.reclaimed_bytes == 3100
    assert len(deleted_urls) == 2

    # Audit rule check: reviewedCubismArtifactTest exclusions must match the controlled allowlist.
    assert check_workflows.audit_reviewed_cubism_artifact_exclusions(ROOT) == []
    runtime_gradle_text = (ROOT / "runtime/build.gradle.kts").read_text(encoding="utf-8")
    anchor = 'useJUnitPlatform { includeTags("reviewed-21jar") }'
    assert anchor in runtime_gradle_text
    unregistered_exclude_gradle = runtime_gradle_text.replace(
        anchor,
        f"{anchor}\n"
        '        filter { excludeTestsMatching("dev.turboism.fake.UnapprovedTest.skippedMethod") }',
        1,
    )
    unregistered_violations = check_workflows.audit_reviewed_cubism_artifact_exclusions(
        ROOT,
        build_file_overrides={"runtime/build.gradle.kts": unregistered_exclude_gradle},
    )
    assert any(
        "unregistered excludeTestsMatching('dev.turboism.fake.UnapprovedTest.skippedMethod')" in v
        for v in unregistered_violations
    ), unregistered_violations

    silent_comment_gradle = runtime_gradle_text.replace(
        anchor,
        f"// FooTest has a pre-existing Condy assertion mismatch on main.\n        {anchor}",
        1,
    )
    silent_comment_violations = check_workflows.audit_reviewed_cubism_artifact_exclusions(
        ROOT,
        build_file_overrides={"runtime/build.gradle.kts": silent_comment_gradle},
    )
    assert any("unapproved silent exclusion comment" in v for v in silent_comment_violations), (
        silent_comment_violations
    )

    param_row_rel = (
        "runtime/src/test/java/dev/turboism/adapter/cubism/optimization/paramrow/"
        "ParameterRowRepaintArtifactTest.java"
    )
    param_row_source = (ROOT / param_row_rel).read_text(encoding="utf-8")
    missing_restored_class_source = param_row_source.replace("@ReviewedCubismArtifactTest\n", "", 1)
    missing_restored_violations = check_workflows.audit_reviewed_cubism_artifact_exclusions(
        ROOT,
        test_source_overrides={param_row_rel: missing_restored_class_source},
    )
    assert any("ParameterRowRepaintArtifactTest" in v for v in missing_restored_violations), (
        missing_restored_violations
    )

    narrowed_restored_class_source = param_row_source.replace(
        "public class ParameterRowRepaintArtifactTest {",
        'public class ParameterRowRepaintArtifactTest {\n    @HostAppLibArtifactTest(reason = "fake")',
        1,
    )
    narrowed_restored_violations = check_workflows.audit_reviewed_cubism_artifact_exclusions(
        ROOT,
        test_source_overrides={param_row_rel: narrowed_restored_class_source},
    )
    assert any(
        "ParameterRowRepaintArtifactTest" in v and "@HostAppLibArtifactTest" in v
        for v in narrowed_restored_violations
    ), narrowed_restored_violations

    # Lock the targeted :runtime:pythonRuntimeTests task filters and fail-closed guard.
    runtime_gradle_source = (ROOT / "runtime/build.gradle.kts").read_text(encoding="utf-8")
    runtime_bodies = task_bodies(runtime_gradle_source)
    assert "pythonRuntimeTests" in runtime_bodies, (
        "runtime/build.gradle.kts must register pythonRuntimeTests"
    )
    python_runtime_body = runtime_bodies["pythonRuntimeTests"]
    for required_token in (
        '"dev.turboism.script.*"',
        '"dev.turboism.kernel.Python*"',
        '"dev.turboism.pluginmanagement.Python*"',
        "isFailOnNoMatchingTests",
    ):
        assert required_token in python_runtime_body, (
            f":runtime:pythonRuntimeTests lost required filter/guard token: {required_token}"
        )

    # Negative contract check: dropping any external data file read by packaging.py from
    # generatePythonSdkBindings inputs.files must fail loudly.
    packaging_source = (ROOT / "scripts/python_sdk_gen/packaging.py").read_text(encoding="utf-8")
    check_python_sdk_bindings_inputs(runtime_gradle_source, packaging_source)
    for required_json in (
        "compatibility/cubism/reviewed-releases.json",
        "scripts/python_sdk_template/publish-contract.json",
        "scripts/python_sdk_template/python-ast-rules.json",
    ):
        mutated_runtime_gradle = runtime_gradle_source.replace(
            f'rootProject.file("{required_json}"),\n',
            "",
        )
        assert mutated_runtime_gradle != runtime_gradle_source, (
            f"expected runtime/build.gradle.kts to declare {required_json}"
        )
        try:
            check_python_sdk_bindings_inputs(mutated_runtime_gradle, packaging_source)
        except AssertionError as err:
            assert required_json in str(err), str(err)
        else:
            raise AssertionError(
                f"dropping {required_json} from generatePythonSdkBindings inputs was silently accepted"
            )

    # Negative contract check: an unmapped checkCompletedCommit root gate must fail loudly with its task name.
    manifest_text = (ROOT / GATES_MANIFEST).read_text(encoding="utf-8")
    augmented = parse_manifest(
        manifest_text + "\nmember checkCompletedCommit checkUnmappedExampleGate\n",
        str(GATES_MANIFEST),
    )
    try:
        check_affected_selector_root_gate_coverage(
            augmented,
            select_affected_tests.ROOT_GATE_RULES,
            select_affected_tests.ROOT_GATE_EXCLUSIONS,
        )
    except AssertionError as err:
        assert "checkUnmappedExampleGate" in str(err), str(err)
    else:
        raise AssertionError("unmapped checkCompletedCommit root gate was silently accepted")

    # Negative contract checks: stale exact, prefix, and glob matchers matching 0 tracked files must fail loudly.
    real_manifest = parse_manifest(manifest_text, str(GATES_MANIFEST))
    tracked = _git_tracked_files(ROOT)
    base_rule = select_affected_tests.ROOT_GATE_RULES["checkHostToolingSelfTest"]
    for label, stale_rule, expected_token in (
        (
            "exact",
            select_affected_tests.RootGateRule(
                exact=base_rule.exact | frozenset({"scripts/does-not-exist-selftest.py"}),
                prefixes=base_rule.prefixes,
                globs=base_rule.globs,
            ),
            "scripts/does-not-exist-selftest.py",
        ),
        (
            "prefix",
            select_affected_tests.RootGateRule(
                exact=base_rule.exact,
                prefixes=base_rule.prefixes + ("scripts/nonexistent-prefix/",),
                globs=base_rule.globs,
            ),
            "scripts/nonexistent-prefix/",
        ),
        (
            "glob",
            select_affected_tests.RootGateRule(
                exact=base_rule.exact,
                prefixes=base_rule.prefixes,
                globs=base_rule.globs + ("scripts/nonexistent_*.py",),
            ),
            "scripts/nonexistent_*.py",
        ),
    ):
        mutated_rules = dict(select_affected_tests.ROOT_GATE_RULES)
        mutated_rules["checkHostToolingSelfTest"] = stale_rule
        try:
            check_affected_selector_root_gate_coverage(
                real_manifest,
                mutated_rules,
                select_affected_tests.ROOT_GATE_EXCLUSIONS,
                tracked_files=tracked,
            )
        except AssertionError as err:
            assert expected_token in str(err), f"{label} stale check missing token: {err}"
        else:
            raise AssertionError(f"stale {label} matcher in ROOT_GATE_RULES was silently accepted")

    # Negative contract checks for INTEGRATION_GATE_RULES: non-checkIntegration gates and stale matchers must fail loudly.
    check_affected_selector_integration_gate_coverage(
        real_manifest,
        select_affected_tests.INTEGRATION_GATE_RULES,
        tracked_files=tracked,
    )
    try:
        check_affected_selector_integration_gate_coverage(
            real_manifest,
            {
                **select_affected_tests.INTEGRATION_GATE_RULES,
                "checkNotAnIntegrationGate": select_affected_tests.RootGateRule(
                    prefixes=("bootstrap/",),
                ),
            },
            tracked_files=tracked,
        )
    except AssertionError as err:
        assert "checkNotAnIntegrationGate" in str(err), str(err)
    else:
        raise AssertionError(
            "non-checkIntegration gate in INTEGRATION_GATE_RULES was silently accepted"
        )
    integration_base_rule = select_affected_tests.INTEGRATION_GATE_RULES["checkPreviewBundleLayout"]
    for label, stale_rule, expected_token in (
        (
            "exact",
            select_affected_tests.RootGateRule(
                exact=integration_base_rule.exact
                | frozenset({"gradle/does-not-exist-preview.gradle.kts"}),
                prefixes=integration_base_rule.prefixes,
                globs=integration_base_rule.globs,
            ),
            "gradle/does-not-exist-preview.gradle.kts",
        ),
        (
            "prefix",
            select_affected_tests.RootGateRule(
                exact=integration_base_rule.exact,
                prefixes=integration_base_rule.prefixes + ("bootstrap-nonexistent/",),
                globs=integration_base_rule.globs,
            ),
            "bootstrap-nonexistent/",
        ),
        (
            "glob",
            select_affected_tests.RootGateRule(
                exact=integration_base_rule.exact,
                prefixes=integration_base_rule.prefixes,
                globs=integration_base_rule.globs + ("scripts/preview/nonexistent_*.ps1",),
            ),
            "scripts/preview/nonexistent_*.ps1",
        ),
    ):
        mutated_integration_rules = dict(select_affected_tests.INTEGRATION_GATE_RULES)
        mutated_integration_rules["checkPreviewBundleLayout"] = stale_rule
        try:
            check_affected_selector_integration_gate_coverage(
                real_manifest,
                mutated_integration_rules,
                tracked_files=tracked,
            )
        except AssertionError as err:
            assert expected_token in str(err), f"{label} stale check missing token: {err}"
        else:
            raise AssertionError(
                f"stale {label} matcher in INTEGRATION_GATE_RULES was silently accepted"
            )

    # Negative contract checks: omitting any rule from DEFAULT_CODE_QUALITY_RULES or dropping
    # the reflection guardrail allowlist from checkCodeQuality inputs.files must fail loudly.
    from scripts.test import check_code_quality

    real_code_quality_gradle = (ROOT / "gradle/verification/code-quality.gradle.kts").read_text(
        encoding="utf-8"
    )
    check_code_quality_rule_sync(real_code_quality_gradle, check_code_quality.ALL_RULES)
    try:
        check_code_quality_rule_sync(
            real_code_quality_gradle.replace("adapter-reflection-guardrail,", ""),
            check_code_quality.ALL_RULES,
        )
    except AssertionError as err:
        assert "adapter-reflection-guardrail" in str(err), str(err)
    else:
        raise AssertionError(
            "omitting adapter-reflection-guardrail from DEFAULT_CODE_QUALITY_RULES was silently accepted"
        )
    try:
        check_code_quality_rule_sync(
            real_code_quality_gradle.replace(
                '"scripts/test/adapter-reflection-guardrail-allowlist.json",', ""
            ),
            check_code_quality.ALL_RULES,
        )
    except AssertionError as err:
        assert "adapter-reflection-guardrail-allowlist.json" in str(err), str(err)
    else:
        raise AssertionError(
            "dropping adapter-reflection-guardrail-allowlist.json from checkCodeQuality inputs was silently accepted"
        )

    # Negative contract checks for protect-main merge_queue <-> workflow merge_group coupling.
    real_main_ruleset = json.loads((ROOT / MAIN_RULESET_CONFIG).read_text(encoding="utf-8"))
    real_workflows = {
        path.name: yaml.safe_load(path.read_text(encoding="utf-8")) or {}
        for path in sorted((ROOT / ".github/workflows").glob("*.yml"))
    }
    check_main_ruleset_merge_queue_contract(ROOT, real_main_ruleset, real_workflows)

    # 1. Adding a required check whose workflow lacks `merge_group:` must fail closed.
    missing_mg_ruleset = json.loads(json.dumps(real_main_ruleset))
    for rule in missing_mg_ruleset["baseline"]["rules"]:
        if rule["type"] == "required_status_checks":
            rule["parameters"]["required_status_checks"].append(
                {"context": "missing-merge-group-check", "integration_id": 15368}
            )
    missing_mg_workflows = dict(real_workflows)
    missing_mg_workflows["synthetic-pr-only.yml"] = {
        "on": {"pull_request": None},
        "jobs": {
            "check": {
                "name": "missing-merge-group-check",
                "runs-on": "ubuntu-24.04",
                "timeout-minutes": 10,
            }
        },
    }
    try:
        check_main_ruleset_merge_queue_contract(ROOT, missing_mg_ruleset, missing_mg_workflows)
    except AssertionError as err:
        assert "merge_group" in str(err) and "missing-merge-group-check" in str(err), str(err)
    else:
        raise AssertionError(
            "required check backed by a workflow without merge_group trigger was silently accepted"
        )

    # 2. A required check with filtered `merge_group:` must fail closed.
    filtered_mg_workflows = dict(real_workflows)
    filtered_mg_workflows["synthetic-pr-only.yml"] = {
        "on": {"pull_request": None, "merge_group": {"types": ["checks_requested"]}},
        "jobs": {
            "check": {
                "name": "missing-merge-group-check",
                "runs-on": "ubuntu-24.04",
                "timeout-minutes": 10,
            }
        },
    }
    try:
        check_main_ruleset_merge_queue_contract(ROOT, missing_mg_ruleset, filtered_mg_workflows)
    except AssertionError as err:
        assert "must not filter" in str(err), str(err)
    else:
        raise AssertionError(
            "required check with filtered merge_group trigger was silently accepted"
        )

    # 3. A required check whose workflow cancels merge_group runs in concurrency must fail closed.
    unsafe_cancel_workflows = dict(real_workflows)
    unsafe_cancel_workflows["synthetic-pr-only.yml"] = {
        "on": {"pull_request": None, "merge_group": None},
        "concurrency": {"group": "synthetic-${{ github.ref }}", "cancel-in-progress": True},
        "jobs": {
            "check": {
                "name": "missing-merge-group-check",
                "runs-on": "ubuntu-24.04",
                "timeout-minutes": 10,
            }
        },
    }
    try:
        check_main_ruleset_merge_queue_contract(ROOT, missing_mg_ruleset, unsafe_cancel_workflows)
    except AssertionError as err:
        assert "must not cancel" in str(err), str(err)
    else:
        raise AssertionError("required check with cancel-in-progress: true was silently accepted")

    # 4. A required check with no matching workflow job must fail closed.
    try:
        check_main_ruleset_merge_queue_contract(ROOT, missing_mg_ruleset, real_workflows)
    except AssertionError as err:
        assert "no matching job" in str(err), str(err)
    else:
        raise AssertionError("required check without a matching workflow job was silently accepted")

    # 5. Dropping merge_queue from protect-main baseline must fail closed.
    no_mq_ruleset = json.loads(json.dumps(real_main_ruleset))
    no_mq_ruleset["baseline"]["rules"] = [
        r for r in no_mq_ruleset["baseline"]["rules"] if r["type"] != "merge_queue"
    ]
    try:
        check_main_ruleset_merge_queue_contract(ROOT, no_mq_ruleset, real_workflows)
    except AssertionError as err:
        assert "merge_queue" in str(err), str(err)
    else:
        raise AssertionError("dropping merge_queue from main-ruleset.json was silently accepted")


def _extract_default_code_quality_rules(gradle_source: str) -> tuple[str, ...]:
    """Extract the comma-separated DEFAULT_CODE_QUALITY_RULES string from code-quality.gradle.kts."""
    match = re.search(
        r"val\s+DEFAULT_CODE_QUALITY_RULES\s*=\s*((?:\"[^\"]*\"\s*(?:\+\s*)?)+)",
        gradle_source,
    )
    assert match, (
        "gradle/verification/code-quality.gradle.kts must define DEFAULT_CODE_QUALITY_RULES"
    )
    parts = re.findall(r'"([^"]*)"', match.group(1))
    joined = "".join(parts)
    rules = tuple(rule.strip() for rule in joined.split(",") if rule.strip())
    assert rules, "DEFAULT_CODE_QUALITY_RULES must not be empty"
    return rules


def check_code_quality_rule_sync(
    gradle_source: str,
    all_rules: tuple[str, ...],
    required_allowlist_inputs: tuple[str, ...] = (
        "scripts/test/adapter-reflection-guardrail-allowlist.json",
    ),
) -> None:
    """Assert DEFAULT_CODE_QUALITY_RULES matches ALL_RULES and checkCodeQuality tracks allowlists."""
    default_rules = _extract_default_code_quality_rules(gradle_source)
    default_set = set(default_rules)
    all_set = set(all_rules)
    assert len(default_rules) == len(default_set), (
        f"duplicate entries in DEFAULT_CODE_QUALITY_RULES: {default_rules}"
    )
    missing = sorted(all_set - default_set)
    extra = sorted(default_set - all_set)
    assert not missing and not extra, (
        "DEFAULT_CODE_QUALITY_RULES in gradle/verification/code-quality.gradle.kts drifted from "
        f"ALL_RULES in scripts/test/check_code_quality.py; missing={missing}, extra={extra}"
    )
    bodies = task_bodies(gradle_source)
    assert "checkCodeQuality" in bodies, (
        "gradle/verification/code-quality.gradle.kts must register checkCodeQuality"
    )
    body_tokens = set(bodies["checkCodeQuality"])
    for allowlist_path in required_allowlist_inputs:
        assert f'"{allowlist_path}"' in body_tokens, (
            f"checkCodeQuality inputs.files must declare {allowlist_path}"
        )


def _extract_root_relative_paths(python_source: str) -> set[str]:
    """Return all static ``ROOT / "..."`` (including chained ``/``) relative paths in ``python_source``."""
    tree = ast.parse(python_source)
    paths: set[str] = set()

    def _root_chain_parts(node: ast.AST) -> list[str] | None:
        if isinstance(node, ast.Name) and node.id == "ROOT":
            return []
        if (
            isinstance(node, ast.BinOp)
            and isinstance(node.op, ast.Div)
            and isinstance(node.right, ast.Constant)
            and isinstance(node.right.value, str)
        ):
            prefix = _root_chain_parts(node.left)
            if prefix is not None:
                return [*prefix, node.right.value]
        return None

    class _Visitor(ast.NodeVisitor):
        def visit_BinOp(self, node: ast.BinOp) -> None:
            parts = _root_chain_parts(node)
            if parts:
                paths.add("/".join(part.strip("/") for part in parts))
                return
            self.generic_visit(node)

    _Visitor().visit(tree)
    return paths


def check_python_sdk_bindings_inputs(
    runtime_gradle_source: str,
    packaging_source: str,
) -> None:
    """Assert generatePythonSdkBindings declares all ROOT-relative data files read by packaging.py."""
    required_paths = _extract_root_relative_paths(packaging_source)
    expected_core_paths = {
        "compatibility/cubism/reviewed-releases.json",
        "scripts/python_sdk_template/publish-contract.json",
        "scripts/python_sdk_template/python-ast-rules.json",
        "sdk/src/main/resources/dev/turboism/sdk/permission/permission-ids.txt",
    }
    missing_from_packaging = sorted(expected_core_paths - required_paths)
    assert not missing_from_packaging, (
        "scripts/python_sdk_gen/packaging.py ROOT / extraction missed expected data files: "
        f"{missing_from_packaging}"
    )

    runtime_bodies = task_bodies(runtime_gradle_source)
    assert "generatePythonSdkBindings" in runtime_bodies, (
        "runtime/build.gradle.kts must register generatePythonSdkBindings"
    )
    tokens = runtime_bodies["generatePythonSdkBindings"]
    input_tokens: set[str] = set()
    for index, token in enumerate(tokens[:-1]):
        if token in {"inputs.files", "inputs.file"} and tokens[index + 1] == "(":
            end = balanced(tokens, index + 1, "(", ")")
            input_tokens.update(tokens[index + 2 : end])
    assert input_tokens, "generatePythonSdkBindings must declare inputs.files(...)"

    missing_inputs = sorted(path for path in required_paths if f'"{path}"' not in input_tokens)
    assert not missing_inputs, (
        "generatePythonSdkBindings inputs.files is missing external files read via ROOT / in "
        f"scripts/python_sdk_gen/packaging.py: {missing_inputs}"
    )


def contract(root: Path) -> None:
    self_test()
    check_workflow_run_expressions(root)
    manifest = load_manifest(root)
    gates = workflow_gates(root, gate_options(manifest))
    check_workflow(root, gates)
    check_main_ruleset_merge_queue_contract(root)
    check_audit_rulesets_workflow_contract(root)
    check_declarations(root, manifest)
    check_gate_ownership(root, manifest, gates)
    check_via_owners(manifest)
    bodies = build_script_bodies(root)
    # The manifest owns what an aggregate covers; the scripts still own the edges between two
    # non-aggregate tasks, so a member's own helper chain stays visible without a manifest line.
    graph = dependency_graph(bodies) | aggregate_graph(manifest)
    check_manifest(manifest, graph)
    covered = check_gates(bodies, manifest, graph)
    # The pull-request flow must execute the complete formal release closure between
    # ci.yml and the merged channel workflow, and nothing outside it.
    executed = reachable(graph, gates["ci.yml"] | gates["unified-channel-checks.yml"]) | {
        FORMAL_RELEASE_GATE
    }
    release = reachable(graph, {FORMAL_RELEASE_GATE})
    assert executed == release, (
        "PR workflows must cover the complete release closure; "
        f"missing: {sorted(release - executed)}; unexpected: {sorted(executed - release)}"
    )
    check_sources(root, bodies, member_names(covered))
    check_plugin_registry(root)
    if str(root) not in sys.path:
        sys.path.insert(0, str(root))
    from scripts import select_affected_tests
    from scripts.test import check_code_quality

    check_code_quality_rule_sync(
        (root / "gradle/verification/code-quality.gradle.kts").read_text(encoding="utf-8"),
        check_code_quality.ALL_RULES,
    )
    check_python_sdk_bindings_inputs(
        (root / "runtime/build.gradle.kts").read_text(encoding="utf-8"),
        (root / "scripts/python_sdk_gen/packaging.py").read_text(encoding="utf-8"),
    )
    check_affected_selector_root_gate_coverage(
        manifest,
        select_affected_tests.ROOT_GATE_RULES,
        select_affected_tests.ROOT_GATE_EXCLUSIONS,
    )
    check_affected_selector_integration_gate_coverage(
        manifest,
        select_affected_tests.INTEGRATION_GATE_RULES,
    )


class CiCoverageContractTest(unittest.TestCase):
    """Runs the structural contract under `python3 -m unittest scripts/test/test_ci_coverage.py`."""

    def test_ci_coverage_contract(self) -> None:
        contract(ROOT)


def main() -> int:
    root = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else ROOT
    contract(root)
    print(
        "PASS: workflow gate ownership, release closure equivalence, channel topology and test source coverage"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
