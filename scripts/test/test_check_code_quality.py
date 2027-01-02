#!/usr/bin/env python3
"""Self-test for check_code_quality.py: every rule must fail closed on a seeded violation."""

from __future__ import annotations

import sys
import tempfile
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)
_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from check_code_quality_tests.common import DOCUMENTED_TYPE, write
from check_code_quality_tests.docstrings_and_host_mapping_cases import (
    case_adapter_reflection_guardrail_allowlist_ceilings_and_stale_rejection,
    case_adapter_reflection_guardrail_allows_shared_infra_comments_and_non_reflection_maps,
    case_adapter_reflection_guardrail_rejects_all_five_primitives,
    case_adapter_reflection_guardrail_rejects_plural_reflection_queries,
    case_adapter_reflection_guardrail_scans_all_production_and_plugin_roots_except_core_reflect,
    case_core_reflect_public_signatures_synced_with_guardrail,
    case_host_mapping_allowlist_ceilings_and_stale_rejection,
    case_host_mapping_allows_descriptors_gc_anchors_and_display_strings,
    case_host_mapping_allows_json_backed_non_obfuscated_and_comments,
    case_host_mapping_rejects_constants_jp_live2d_and_short_classes,
    case_host_mapping_rejects_core_reflect_apis_and_externalized_version_branches,
    case_host_mapping_rejects_hardcoded_obfuscated_mappings,
)
from check_code_quality_tests.edt_and_timers_cases import (
    case_buildsrc_javadoc_and_package_info_zero_ceiling,
    case_buildsrc_kdoc_rule,
    case_edt_affinity_guard_enforces_manifest_and_exemptions,
    case_installer_and_test_support_javadoc_coverage,
    case_no_timers_allowlist_and_stale_entry_rejection,
    case_no_timers_ignores_comments_strings_and_tests,
    case_no_timers_python_allowlist_ratchet_and_syntax_error_fail_closed,
    case_no_timers_python_ignores_comments_strings_and_non_production_dirs,
    case_no_timers_python_rejects_forbidden_primitives_and_polling_loops,
    case_no_timers_rejects_forbidden_primitives,
    case_python_runtime_docstrings,
    case_script_path_depth_rejects_parents_indexing_and_allows_marker_lookup,
    case_scripts_templates_javadoc_zero_ceiling,
    case_validation_catalog_passes_and_fails_closed_on_parity_drift,
)
from check_code_quality_tests.javadoc_and_token_cases import (
    case_annotation_type_element,
    case_block_comment_is_not_javadoc,
    case_clean_baseline,
    case_control_character_in_script_and_kts,
    case_deprecated_override_javadoc_and_since_consistency,
    case_direct_invoke_and_wait,
    case_documented_interface,
    case_edt_dispatch_handles_java_text_blocks,
    case_interface_implicit_default_and_static_methods,
    case_interface_implicit_nested_type,
    case_invoke_and_wait_exemption_and_async_post,
    case_java17_declarations,
    case_javadoc_is_not_shared_across_declarations,
    case_jdk_home_accepts_windows_executable_suffix,
    case_literal_control_character,
    case_missing_jdk_fails_closed,
    case_missing_jdk_fails_closed_in_report,
    case_missing_param_and_return_tags,
    case_multiline_signature_documented,
    case_multiline_signature_undocumented,
    case_nested_public_type,
    case_non_version_digits_pass,
    case_package_info_check,
    case_package_private_members_are_not_public_api,
    case_parse_error_fails_closed,
    case_parse_error_fails_closed_in_report,
    case_plugin_invoke_and_wait_rejected_and_javadoc_allowed,
    case_qualified_override_is_exempt,
    case_report_lists_real_findings,
    case_retired_asset_token,
    case_retired_asset_token_variants,
    case_startup_dialog_actuation_variants,
    case_startup_dialog_exemptions,
    case_startup_dialog_forked_responder,
    case_startup_dialog_markers_or_clicks_alone_pass,
    case_string_literal_is_not_documentation,
    case_undocumented_constructor,
    case_undocumented_enum_constants_and_fields,
    case_undocumented_method,
    case_undocumented_type,
    case_unknown_rule,
    case_version_suffixed_type,
    case_version_token_in_declared_type,
    case_version_token_in_new_production_roots,
    case_version_token_inside_type,
)
from check_code_quality_tests.reflection_guardrail_cases import (
    case_adapter_reflection_guardrail_rejects_legacy_facades_class_for_name_and_reflective_invoke,
    case_host_mapping_rejects_long_host_members_and_kotlin_synthetics,
    case_host_mapping_scans_nested_shared_plugin_sources,
    case_no_timers_scans_nested_shared_plugin_sources,
    case_protected_api_declarations,
    case_python_docstrings_covers_all_scripts_module_docstrings_and_ratchet,
    case_python_docstrings_covers_packaging_plugins_testing,
    case_python_docstrings_covers_turboism_dev_and_sdk_api,
    case_shared_utils_allowlist_and_stale_entry_rejection,
    case_shared_utils_rejects_python_duplicate_helpers,
    case_shared_utils_rejects_unexempted_duplication,
)
from check_code_quality_tests.shared_utils_and_ratchet_cases import (
    case_validation_guardrail_ratchet_enforces_host_mapping_reflection_and_timers,
)
from code_quality.swing_ui_test_guard import check_swing_ui_test_guard


def case_swing_ui_test_guard_rejects_unannotated_window_tests(root: Path) -> None:
    """Verify swing-ui-test-guard rejects unannotated Swing window tests and allows @SwingUiTest."""
    write(
        root,
        "runtime/src/test/java/dev/turboism/sample/UnannotatedWindowTest.java",
        "package dev.turboism.sample;\n"
        "import javax.swing.JFrame;\n"
        "import org.junit.jupiter.api.Test;\n"
        "class UnannotatedWindowTest {\n"
        "    @Test void opensFrame() { new JFrame().dispose(); }\n"
        "}\n",
    )
    write(
        root,
        "runtime/src/test/java/dev/turboism/sample/AnnotatedWindowTest.java",
        "package dev.turboism.sample;\n"
        "import dev.turboism.test.ui.SwingUiTest;\n"
        "import javax.swing.JDialog;\n"
        "import org.junit.jupiter.api.Test;\n"
        "@SwingUiTest\n"
        "class AnnotatedWindowTest {\n"
        "    @Test void opensDialog() { new JDialog().dispose(); }\n"
        "}\n",
    )
    write(
        root,
        "runtime/src/test/java/dev/turboism/sample/CommentOnlyTest.java",
        "package dev.turboism.sample;\n"
        "import org.junit.jupiter.api.Test;\n"
        "class CommentOnlyTest {\n"
        '    // new JFrame() in a comment and "new JDialog()" in a string must be ignored\n'
        '    @Test void pureUnit() { String s = "new JWindow()"; }\n'
        "}\n",
    )
    write(
        root,
        "sdk/src/test/java/dev/turboism/sdk/UnannotatedSdkWindowTest.java",
        "package dev.turboism.sdk;\n"
        "import javax.swing.JWindow;\n"
        "import org.junit.jupiter.api.Test;\n"
        "class UnannotatedSdkWindowTest {\n"
        "    @Test void opensWindow() { new JWindow().dispose(); }\n"
        "}\n",
    )
    write(
        root,
        "sdk/src/test/java/dev/turboism/sdk/TaggedSdkWindowTest.java",
        "package dev.turboism.sdk;\n"
        "import javax.swing.JWindow;\n"
        "import org.junit.jupiter.api.Tag;\n"
        "import org.junit.jupiter.api.Test;\n"
        '@Tag("swing-ui")\n'
        "class TaggedSdkWindowTest {\n"
        "    @Test void opensWindow() { new JWindow().dispose(); }\n"
        "}\n",
    )
    write(
        root,
        "plugins/demo/src/test/java/dev/turboism/plugin/demo/PluginWindowTest.java",
        "package dev.turboism.plugin.demo;\n"
        "import javax.swing.JDialog;\n"
        "import org.junit.jupiter.api.Test;\n"
        "class PluginWindowTest {\n"
        "    @Test void opensDialog() { new JDialog().dispose(); }\n"
        "}\n",
    )
    findings = check_swing_ui_test_guard(root)
    assert len(findings) == 3, f"expected 3 findings, got {findings}"
    joined = "\n".join(findings)
    assert "UnannotatedWindowTest.java" in joined, joined
    assert "UnannotatedSdkWindowTest.java" in joined, joined
    assert "PluginWindowTest.java" in joined, joined
    assert "AnnotatedWindowTest.java" not in joined, joined
    assert "CommentOnlyTest.java" not in joined, joined
    assert "TaggedSdkWindowTest.java" not in joined, joined


CASES = (
    case_clean_baseline,
    case_undocumented_type,
    case_undocumented_method,
    case_interface_implicit_default_and_static_methods,
    case_documented_interface,
    case_block_comment_is_not_javadoc,
    case_string_literal_is_not_documentation,
    case_javadoc_is_not_shared_across_declarations,
    case_nested_public_type,
    case_interface_implicit_nested_type,
    case_package_private_members_are_not_public_api,
    case_protected_api_declarations,
    case_qualified_override_is_exempt,
    case_multiline_signature_documented,
    case_multiline_signature_undocumented,
    case_annotation_type_element,
    case_java17_declarations,
    case_parse_error_fails_closed,
    case_parse_error_fails_closed_in_report,
    case_jdk_home_accepts_windows_executable_suffix,
    case_missing_jdk_fails_closed,
    case_missing_jdk_fails_closed_in_report,
    case_report_lists_real_findings,
    case_version_suffixed_type,
    case_version_token_inside_type,
    case_non_version_digits_pass,
    case_retired_asset_token,
    case_retired_asset_token_variants,
    case_version_token_in_declared_type,
    case_version_token_in_new_production_roots,
    case_literal_control_character,
    case_control_character_in_script_and_kts,
    case_unknown_rule,
    case_direct_invoke_and_wait,
    case_plugin_invoke_and_wait_rejected_and_javadoc_allowed,
    case_edt_dispatch_handles_java_text_blocks,
    case_invoke_and_wait_exemption_and_async_post,
    case_startup_dialog_forked_responder,
    case_startup_dialog_actuation_variants,
    case_startup_dialog_markers_or_clicks_alone_pass,
    case_startup_dialog_exemptions,
    case_undocumented_constructor,
    case_undocumented_enum_constants_and_fields,
    case_missing_param_and_return_tags,
    case_deprecated_override_javadoc_and_since_consistency,
    case_package_info_check,
    case_buildsrc_javadoc_and_package_info_zero_ceiling,
    case_scripts_templates_javadoc_zero_ceiling,
    case_installer_and_test_support_javadoc_coverage,
    case_buildsrc_kdoc_rule,
    case_python_runtime_docstrings,
    case_no_timers_rejects_forbidden_primitives,
    case_no_timers_ignores_comments_strings_and_tests,
    case_no_timers_allowlist_and_stale_entry_rejection,
    case_no_timers_scans_nested_shared_plugin_sources,
    case_no_timers_python_rejects_forbidden_primitives_and_polling_loops,
    case_no_timers_python_ignores_comments_strings_and_non_production_dirs,
    case_no_timers_python_allowlist_ratchet_and_syntax_error_fail_closed,
    case_host_mapping_rejects_hardcoded_obfuscated_mappings,
    case_host_mapping_allows_json_backed_non_obfuscated_and_comments,
    case_host_mapping_rejects_constants_jp_live2d_and_short_classes,
    case_host_mapping_allows_descriptors_gc_anchors_and_display_strings,
    case_host_mapping_allowlist_ceilings_and_stale_rejection,
    case_host_mapping_scans_nested_shared_plugin_sources,
    case_host_mapping_rejects_core_reflect_apis_and_externalized_version_branches,
    case_host_mapping_rejects_long_host_members_and_kotlin_synthetics,
    case_adapter_reflection_guardrail_rejects_all_five_primitives,
    case_adapter_reflection_guardrail_rejects_plural_reflection_queries,
    case_adapter_reflection_guardrail_allows_shared_infra_comments_and_non_reflection_maps,
    case_adapter_reflection_guardrail_allowlist_ceilings_and_stale_rejection,
    case_adapter_reflection_guardrail_scans_all_production_and_plugin_roots_except_core_reflect,
    case_adapter_reflection_guardrail_rejects_legacy_facades_class_for_name_and_reflective_invoke,
    case_core_reflect_public_signatures_synced_with_guardrail,
    case_validation_catalog_passes_and_fails_closed_on_parity_drift,
    case_edt_affinity_guard_enforces_manifest_and_exemptions,
    case_script_path_depth_rejects_parents_indexing_and_allows_marker_lookup,
    case_shared_utils_rejects_unexempted_duplication,
    case_shared_utils_allowlist_and_stale_entry_rejection,
    case_python_docstrings_covers_turboism_dev_and_sdk_api,
    case_python_docstrings_covers_all_scripts_module_docstrings_and_ratchet,
    case_python_docstrings_covers_packaging_plugins_testing,
    case_shared_utils_rejects_python_duplicate_helpers,
    case_validation_guardrail_ratchet_enforces_host_mapping_reflection_and_timers,
    case_swing_ui_test_guard_rejects_unannotated_window_tests,
)


def main() -> int:
    for case in CASES:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            # Every case starts from a clean, passing tree.
            write(root, "sdk/src/main/java/dev/turboism/sample/Sample.java", DOCUMENTED_TYPE)
            case(root)
        print(f"ok {case.__name__}")
    print(f"\nPASS: {len(CASES)} code-quality checker selftests")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
