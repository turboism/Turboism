"""Affected-test selector self-tests (part 1)."""

from __future__ import annotations

import sys

from ci_coverage_tests.manifest_and_parser import (
    BUILDSRC_SPOTLESS_TASK,
    BUILDSRC_TEST_TASK,
    PR_FAST_GATE,
    ROOT,
)


def self_test_affected_selector_part1():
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
    runtime_prod = pr_tasks(["runtime/src/main/java/Example.java"])
    assert {
        ":runtime:swingUiTest",
        ":runtime:test",
        ":runtime:spotlessCheck",
        ":bootstrap:test",
        ":testing:integration-tests:test",
        ":runtime:admissionPreflightTest",
        "checkModuleBoundaries",
    } <= runtime_prod
    assert PR_FAST_GATE not in runtime_prod
    runtime_test = pr_tasks(["runtime/src/test/java/ExampleTest.java"])
    assert {
        ":runtime:swingUiTest",
        ":runtime:test",
        ":runtime:spotlessCheck",
        "checkDuplicateJavaImports",
    } <= runtime_test
    assert not {PR_FAST_GATE, ":bootstrap:test", ":testing:integration-tests:test"} & runtime_test
    assert {
        ":runtime:swingUiTest",
        ":runtime:test",
        "checkPythonSdkApiCurrent",
        "checkPythonSdkSelfTest",
    } <= pr_tasks(["runtime/src/test/java/dev/turboism/script/ExampleTest.java"])
    integration_test = pr_tasks(["testing/integration-tests/src/test/java/ExampleTest.java"])
    assert {
        ":testing:integration-tests:test",
        ":testing:integration-tests:spotlessCheck",
    } <= integration_test
    assert PR_FAST_GATE not in integration_test
    py_script = pr_tasks(["scripts/check_remote_hygiene.py"])
    assert {
        "checkPythonLint",
        "checkPythonTypecheck",
        "checkScriptRatchets",
        "checkRepositoryHygiene",
    } <= py_script
    assert not {PR_FAST_GATE, ":runtime:test"} & py_script
    full = {PR_FAST_GATE, BUILDSRC_TEST_TASK, BUILDSRC_SPOTLESS_TASK, *all_fallback_tasks}
    for change in (
        None,
        [],
        ["sdk/api-contracts/current.txt"],
        ["docs/README.md", "unknown"],
        ["plugins/demo/build.gradle.kts"],
        ["scripts/select_affected_tests.py"],
        ["scripts/release/product.py"],
        ["runtime/src/tooling/java/Tool.java"],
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
        ":runtime:swingUiTest",
        ":runtime:test",
        ":testing:integration-tests:test",
    ]
    assert select(["plugins/demo/README.md", "runtime/src/main/java/App.java"]) == [
        ":bootstrap:test",
        ":plugins:demo:javadoc",
        ":plugins:demo:test",
        ":runtime:swingUiTest",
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
        ":plugins:animation-curve-tools:javadoc",
        ":plugins:animation-curve-tools:test",
        ":plugins:boundingbox-warp-mirror:javadoc",
        ":plugins:boundingbox-warp-mirror:test",
        ":plugins:clipmask-viewer:javadoc",
        ":plugins:clipmask-viewer:test",
        ":plugins:command-palette:javadoc",
        ":plugins:command-palette:test",
        ":plugins:deformer-batch-rename:javadoc",
        ":plugins:deformer-batch-rename:test",
        ":plugins:frame-animation-import:javadoc",
        ":plugins:frame-animation-import:test",
        ":plugins:mirror-relation:javadoc",
        ":plugins:mirror-relation:test",
        ":plugins:model-import-3d:javadoc",
        ":plugins:model-import-3d:test",
        ":plugins:model-template-workbench:javadoc",
        ":plugins:model-template-workbench:test",
        ":plugins:parameter-batch-transfer:javadoc",
        ":plugins:parameter-batch-transfer:test",
        ":plugins:parameter-sync:javadoc",
        ":plugins:parameter-sync:test",
        ":plugins:psd-clip-mask-import:javadoc",
        ":plugins:psd-clip-mask-import:test",
        ":plugins:scene-palette-enhancer:javadoc",
        ":plugins:scene-palette-enhancer:test",
        ":plugins:shape-paste-workbench:javadoc",
        ":plugins:shape-paste-workbench:test",
        ":plugins:shared:swing-utils:javadoc",
        ":plugins:shared:swing-utils:test",
        ":plugins:skinning-weight-tools:javadoc",
        ":plugins:skinning-weight-tools:test",
        ":plugins:texture-atlas-stats:javadoc",
        ":plugins:texture-atlas-stats:test",
        ":plugins:ui-theme:javadoc",
        ":plugins:ui-theme:test",
        ":plugins:webdav-backup:javadoc",
        ":plugins:webdav-backup:test",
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
        ":runtime:swingUiTest",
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
        ":runtime:swingUiTest",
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
        ":runtime:swingUiTest",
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
        ":runtime:swingUiTest",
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

    return select_affected_tests
