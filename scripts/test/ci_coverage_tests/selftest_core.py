"""Core CI coverage self-tests and affected-selector gate coverage checks."""

from __future__ import annotations

import ast
import re
import subprocess
import sys
from pathlib import Path

from ci_coverage_tests.gate_and_source_checks import (
    check_via_owners,
    ungated_tasks,
)
from ci_coverage_tests.manifest_and_parser import (
    COMPLETED_COMMIT_EVENT_CONDITION,
    FORMAL_RELEASE_GATE,
    PACKAGING_GATE,
    PR_EVENT_CONDITION,
    PR_FAST_GATE,
    ROOT,
    Manifest,
    aggregate_graph,
    balanced,
    dependency_graph,
    gate_commands,
    parse_manifest,
    reachable,
    task_bodies,
)
from ci_coverage_tests.selftest_affected_part1 import self_test_affected_selector_part1
from ci_coverage_tests.selftest_affected_part2 import self_test_affected_selector_part2
from ci_coverage_tests.workflow_checks import (
    _check_shared_inputs_covered,
    check_no_inline_run_expressions,
)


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
    try:
        gate_commands(
            {
                "jobs": {
                    "ci": {
                        "if": "github.ref == 'refs/heads/other'",
                        "steps": [{"run": "./gradlew --no-daemon devCheck"}],
                    }
                }
            },
            PR_FAST_GATE,
            allow_event_partition=True,
        )
    except AssertionError as err:
        assert "conditional CI job" in str(err), str(err)
    else:
        raise AssertionError("arbitrary job condition accepted")
    assert gate_commands(
        {
            "jobs": {
                "ci": {
                    "if": COMPLETED_COMMIT_EVENT_CONDITION,
                    "steps": [{"run": "./gradlew --no-daemon devCheck"}],
                }
            }
        },
        PR_FAST_GATE,
        allow_event_partition=True,
    ) == [["--no-daemon", PR_FAST_GATE]]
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
    select_affected_tests = self_test_affected_selector_part1()
    self_test_affected_selector_part2(select_affected_tests)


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
