#!/usr/bin/env python3
"""Structural CI coverage contract: workflow execution, manifest gate graph and sources.

The gate graph is read from `gradle/gates.txt`, the manifest `gradle/verification.gradle.kts`
registers the aggregates from, so gate membership has exactly one statement. The Kotlin in the gate
scripts is still tokenized for one purpose only: the inventory of commands a gate executes, which is
how test-source coverage is proven.
"""

from __future__ import annotations

import re
import shlex
from pathlib import Path
from typing import NamedTuple

import yaml

ROOT = Path(__file__).resolve().parents[3]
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
SHARD_RUNTIME_GATE = "devCheckRuntimeIntegration"
SHARD_PLUGINS_GATE = "devCheckPluginsGates"
SHARD_GATES = (SHARD_RUNTIME_GATE, SHARD_PLUGINS_GATE)
CI_PR_JOB_ID = "dev-check-pr"
CI_RUNTIME_JOB_ID = "dev-check-runtime-integration"
CI_PLUGINS_JOB_ID = "dev-check-plugins-gates"
CI_AGGREGATOR_JOB_ID = "dev-check"
CI_RUNNER_JOB_IDS = (CI_PR_JOB_ID, CI_RUNTIME_JOB_ID, CI_PLUGINS_JOB_ID)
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
        *SHARD_GATES,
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
        for gate in (*GATE_TASKS, *SHARD_GATES)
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
        job_condition = job.get("if")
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
                        not any(name in tokens for name in (*GATE_TASKS, *SHARD_GATES))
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
                if allow_event_partition:
                    assert job_condition in (None, *CI_EVENT_PARTITIONS), "conditional CI job"
                else:
                    assert require_xvfb or not job_condition, "conditional CI job"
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
            for gate in (*GATE_TASKS, *SHARD_GATES)
            if gate_commands(
                document,
                gate,
                allow_event_partition=(path.name == "ci.yml"),
                **options.get(gate, {}),
            )
        }
    return gates
