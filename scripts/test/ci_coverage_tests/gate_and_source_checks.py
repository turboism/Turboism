"""Gradle manifest, gate ownership, plugin registry, and test source checks."""

from __future__ import annotations

import fnmatch
import json
import re
from pathlib import Path

from ci_coverage_tests.manifest_and_parser import (
    DEVELOPMENT_ONLY,
    FORMAL_RELEASE_GATE,
    GATE_TASKS,
    MARKET_MANIFEST,
    MARKET_ROSTER,
    ORDINARY_GATES,
    PACKAGING_GATE,
    PLUGIN_INCLUDE,
    PUBLISHED_DELIVERY,
    RELEASE_FLAGS,
    RELEASE_ROSTER,
    ROOT,
    SHARD_GATES,
    SHARD_PLUGINS_GATE,
    SHARD_RUNTIME_GATE,
    XVFB_GATES,
    Manifest,
    aggregate_graph,
    balanced,
    gate_options,
    reachable,
    task_bodies,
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


def subproject_paths(root: Path) -> list[str]:
    """Return every Gradle subproject path that settings.gradle.kts includes."""
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    include_match = re.search(r"\binclude\s*\(([\s\S]*?)\)", settings)
    assert include_match, "settings.gradle.kts must declare include(...)"
    included = re.findall(r'"([^"]+)"', include_match.group(1))
    assert included, "settings.gradle.kts include(...) declares no subprojects"
    return sorted(":" + raw.lstrip(":") for raw in included)


def expand_gate_tasks(root: Path, names: set[str]) -> set[str]:
    """Expand dynamic gate tokens into the concrete task paths Gradle schedules."""
    subprojects = subproject_paths(root)
    production = [path for path in subprojects if path != ":testing:integration-tests"]
    tokens = {
        "@all-module-classes": {f"{path}:classes" for path in production},
        "@non-plugin-module-classes": {
            f"{path}:classes" for path in production if not path.startswith(":plugins:")
        },
        "@plugin-module-classes": {
            f"{path}:classes" for path in production if path.startswith(":plugins:")
        },
        "@all-module-tests": {f"{path}:test" for path in subprojects},
        "@non-plugin-module-tests": {
            f"{path}:test" for path in subprojects if not path.startswith(":plugins:")
        },
        "@plugin-module-tests": {
            f"{path}:test" for path in subprojects if path.startswith(":plugins:")
        },
        "@all-module-spotless": {
            ":spotlessCheck",
            *(f"{path}:spotlessCheck" for path in subprojects),
        },
        "@all-plugin-javadoc": {
            f"{path}:javadoc" for path in subprojects if path.startswith(":plugins:")
        },
        "@shared-plugin-javadoc": {
            f"{path}:javadoc" for path in subprojects if path.startswith(":plugins:shared:")
        },
        "@matching:checkGeneratedSubscriberCatalogs": {":checkGeneratedSubscriberCatalogs"},
    }
    expanded: set[str] = set()
    for name in names:
        assert name in tokens or not name.startswith("@"), f"unexpanded gate token: {name}"
        expanded.update(tokens.get(name, {name}))
    return expanded


def check_shard_partition(root: Path, manifest: Manifest, graph: dict[str, set[str]]) -> None:
    """The two CI shards must partition the exact ordinary gate closure without overlap."""
    for gate in SHARD_GATES:
        assert gate in manifest.aggregates, f"gradle/gates.txt must declare {gate}"
    aggregates = set(manifest.aggregates)
    symbolic = aggregate_graph(manifest)
    ordinary_members = reachable(symbolic, set(ORDINARY_GATES)) - aggregates
    runtime_members = reachable(symbolic, {SHARD_RUNTIME_GATE}) - aggregates
    plugins_members = reachable(symbolic, {SHARD_PLUGINS_GATE}) - aggregates
    for gate in SHARD_GATES:
        assert set(manifest.aggregates[gate].members).isdisjoint(aggregates), (
            f"{gate} must list leaf tasks rather than aggregate members"
        )
    expanded_ordinary = expand_gate_tasks(root, ordinary_members)
    expanded_runtime = expand_gate_tasks(root, runtime_members)
    expanded_plugins = expand_gate_tasks(root, plugins_members)
    overlap = sorted(expanded_runtime & expanded_plugins)
    assert not overlap, f"CI shard aggregates must not share declared tasks: {overlap}"
    missing = sorted(expanded_ordinary - (expanded_runtime | expanded_plugins))
    unexpected = sorted((expanded_runtime | expanded_plugins) - expanded_ordinary)
    assert not missing and not unexpected, (
        "CI shards must partition the exact devCheck plus checkCompletedCommit closure; "
        f"missing: {missing}; unexpected: {unexpected}"
    )
    plugin_tests = {
        f"{path}:test" for path in subproject_paths(root) if path.startswith(":plugins:")
    }
    assert plugin_tests <= expanded_plugins, (
        "every plugin test task must run in the plugins-and-gates shard"
    )
    assert not plugin_tests & expanded_runtime, (
        "plugin test tasks must stay out of the runtime-and-integration shard"
    )
    required_runtime = {
        ":runtime:test",
        ":runtime:swingUiTest",
        ":runtime:updateUiRegressionTest",
        ":testing:integration-tests:test",
        ":bootstrap:test",
        ":sdk:test",
        ":core-contract:test",
        ":core-io:test",
        ":persistence-core:test",
        ":compatibility-policy:test",
        ":event-processor:test",
        ":testing:test-support:test",
    }
    missing_runtime = sorted(required_runtime - expanded_runtime)
    assert not missing_runtime, (
        f"runtime-and-integration shard lost required suites: {missing_runtime}"
    )
    ordinary_closure = expand_gate_tasks(root, reachable(graph, set(ORDINARY_GATES)) - aggregates)
    shard_closure = expand_gate_tasks(root, reachable(graph, set(SHARD_GATES)) - aggregates)
    missing = sorted(ordinary_closure - shard_closure)
    unexpected = sorted(shard_closure - ordinary_closure)
    assert not missing and not unexpected, (
        "CI shard closure must equal the exact devCheck plus checkCompletedCommit closure; "
        f"missing: {missing}; unexpected: {unexpected}"
    )


def check_manifest(manifest: Manifest, graph: dict[str, set[str]]) -> None:
    """The manifest declares the launched aggregates and composes them as the contract expects."""
    for gate in (*GATE_TASKS, *SHARD_GATES):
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
    for gate in SHARD_GATES:
        expected = {"release_flags": False, "require_xvfb": False}
        assert options[gate] == expected, (
            f"{gate} declares {options[gate]} but the workflow contract requires {expected}"
        )


def check_gate_ownership(root: Path, manifest: Manifest, gates: dict[str, set[str]]) -> None:
    """Direct aggregates name their workflow launch line; via-owned gates name their caller."""
    for gate in manifest.order:
        owner = manifest.aggregates[gate].owner
        if owner.startswith("via:"):
            continue
        path, _, line = owner.rpartition(":")
        assert line.isdigit(), f"{gate} owner must be <workflow>:<line>: {owner}"
        workflows = sorted(name for name, found in gates.items() if gate in found)
        assert workflows == [Path(path).name], f"{gate} is launched by {workflows}, not {path}"
        source = (root / path).read_text(encoding="utf-8").splitlines()
        assert int(line) <= len(source), f"{owner} is past the end of {path}"
        invocation = source[int(line) - 1]
        token_pattern = rf"(?<![\w:-]){re.escape(gate)}(?![\w:-])"
        assert "./gradlew" in invocation and re.search(token_pattern, invocation), (
            f"{owner} does not launch {gate}: {invocation!r}"
        )
    graph = aggregate_graph(manifest)
    launched = {
        name for name in manifest.order if not manifest.aggregates[name].owner.startswith("via:")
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
    runtime_shard = reachable(graph, {SHARD_RUNTIME_GATE})
    plugins_shard = reachable(graph, {SHARD_PLUGINS_GATE})
    assert "@non-plugin-module-classes" in runtime_shard
    assert "@non-plugin-module-tests" in runtime_shard
    assert "@plugin-module-classes" not in runtime_shard
    assert "@plugin-module-tests" not in runtime_shard
    assert ":runtime:swingUiTest" in runtime_shard
    assert ":runtime:updateUiRegressionTest" in runtime_shard
    assert ":runtime:swingUiTest" not in plugins_shard
    assert ":bootstrap:test" in runtime_shard
    assert ":testing:integration-tests:previewPluginRuntimeTest" in runtime_shard
    assert "@plugin-module-classes" in plugins_shard
    assert "@plugin-module-tests" in plugins_shard
    assert "@all-plugin-javadoc" in plugins_shard
    assert "@all-module-spotless" in plugins_shard
    assert ":runtime:javadoc" in plugins_shard
    assert "checkHostToolingSelfTest" in covered, "host tooling selftest is orphaned"
    assert "checkHostToolingSelfTest" not in dev_check, "host tooling belongs to completed commits"
    assert "checkHostToolingSelfTest" in plugins_shard
    assert "checkHostToolingSelfTest" not in runtime_shard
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
    assert ":runtime:swingUiTest" in dev_check, (
        "devCheck must run serial Swing UI tests in :runtime:swingUiTest"
    )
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
