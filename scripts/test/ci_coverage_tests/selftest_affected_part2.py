"""Affected-test selector self-tests (part 2)."""

from __future__ import annotations

import json
import sys

import yaml

from ci_coverage_tests.manifest_and_parser import (
    GATES_MANIFEST,
    MAIN_RULESET_CONFIG,
    ROOT,
    parse_manifest,
    task_bodies,
)
from ci_coverage_tests.ruleset_contract_checks import (
    check_main_ruleset_merge_queue_contract,
)


def self_test_affected_selector_part2(select_affected_tests) -> None:
    # Audit rule check: scripts/check-workflows.py must reject non-literal require_token in release workflows.
    import importlib.util

    from ci_coverage_tests.selftest_core import (
        _git_tracked_files,
        check_affected_selector_integration_gate_coverage,
        check_affected_selector_root_gate_coverage,
        check_code_quality_rule_sync,
        check_python_sdk_bindings_inputs,
    )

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

    # Audit rule check: only the fork-safe self-hosted tw-ci expression may embed ubuntu-latest.
    approved_runner_yaml = (
        "jobs:\n"
        "  dev-check:\n"
        "    runs-on: ${{ (github.event_name != 'pull_request' || "
        "github.event.pull_request.head.repo.full_name == 'turboism/Turboism') && "
        'fromJSON(\'["self-hosted", "linux", "x64", "tw-ci"]\') || \'ubuntu-latest\' }}\n'
        "    steps: []\n"
    )
    assert (
        check_workflows.audit_workflow_text(approved_runner_yaml, ".github/workflows/ci.yml") == []
    )
    unpinned_runner_yaml = "jobs:\n  dev-check:\n    runs-on: ubuntu-latest\n    steps: []\n"
    assert any(
        "unpinned runner 'ubuntu-latest'" in v
        for v in check_workflows.audit_workflow_text(
            unpinned_runner_yaml, ".github/workflows/ci.yml"
        )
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
        "  dev-check-runtime-integration:\n"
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
        "  dev-check-runtime-integration:\n"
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
        "  dev-check-runtime-integration:\n"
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
        "  dev-check-runtime-integration:\n"
        "    runs-on: ubuntu-24.04\n"
        "    steps:\n"
        "      - name: Set up Gradle\n"
        f"        uses: gradle/actions/setup-gradle@{setup_gradle_sha}\n"
        "        with:\n"
        "          cache-read-only: ${{ github.ref != 'refs/heads/main' }}\n"
        "          cache-cleanup: always\n"
    )
    assert check_workflows.audit_workflow_text(good_writer_yaml, ".github/workflows/ci.yml") == []
    former_writer_yaml = good_writer_yaml.replace("dev-check-runtime-integration", "dev-check")
    assert any(
        "cache-read-only: true" in v
        for v in check_workflows.audit_workflow_text(former_writer_yaml, ".github/workflows/ci.yml")
    ), "the aggregator job must not write the Gradle cache"

    # Verify CI uses the CI-only init script and event-driven cache pruning workflow contract.
    ci_text = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
    assert "cache-cleanup: always" in ci_text
    assert ci_text.count("--init-script gradle/init-ci-cache.gradle.kts") == 3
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
