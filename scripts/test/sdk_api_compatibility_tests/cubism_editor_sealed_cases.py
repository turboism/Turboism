"""SDK API compatibility test cases."""

from __future__ import annotations

import io
import json
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

from sdk_api_compatibility_tests.common import (
    CUBISM_ANNOTATION_SOURCE,
    ROOT,
    SAMPLE_REVIEWED_VERSIONS,
    ClosedSealedTypeEntry,
    CompatPolicy,
    CompatPolicyError,
    CubismNarrowingExceptionEntry,
    ExtensibleSealedTypeEntry,
    _compile_java_surface,
    check_java_compatibility,
    compat_cli_main,
    load_compat_policy,
    load_reviewed_cubism_versions,
    parse_compat_policy,
    parse_cubism_editor_annotation,
    parse_java_surface,
    resolve_effective_class_cubism_availability,
    resolve_effective_method_cubism_availability,
    validate_compat_policy,
)


class CubismEditorAndSealedPolicyTest(unittest.TestCase):
    """Verify @CubismEditor narrowing detection, sealed subclass addition guard, and compat-policy.json."""

    @classmethod
    def setUpClass(cls) -> None:
        cls._tmp_ctx = tempfile.TemporaryDirectory()
        cls.tmp = Path(cls._tmp_ctx.name)
        cls.base_sources: dict[str, str] = {
            "dev/turboism/sdk/CubismEditor.java": CUBISM_ANNOTATION_SOURCE,
            "dev/turboism/sdk/ParentApi.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.1.00")
public interface ParentApi {
    @CubismEditor(to = "5.3.02")
    void inheritedMethod();
}
""",
            "dev/turboism/sdk/ChildApi.java": """package dev.turboism.sdk;
@CubismEditor(exclude = {"5.2.00"})
public interface ChildApi extends ParentApi {
    @CubismEditor
    void openMethod();

    @CubismEditor(from = "5.2.00", to = "5.3.05")
    void rangedMethod();

    @CubismEditor(value = {"5.2.03", "5.3.00"})
    void exactMethod();

    @CubismEditor(from = "5.1.00", to = "5.3.99")
    void futureUpperMethod();
}
""",
            "dev/turboism/sdk/OuterApi.java": """package dev.turboism.sdk;
@CubismEditor
public interface OuterApi {
    void topMethod();

    @CubismEditor
    interface InnerApi {
        void nestedMethod();
    }
}
""",
            "dev/turboism/sdk/ClosedEvent.java": """package dev.turboism.sdk;
public sealed interface ClosedEvent permits ClosedEvent.Started {
    record Started() implements ClosedEvent {}
}
""",
            "dev/turboism/sdk/OpenCommand.java": """package dev.turboism.sdk;
public sealed interface OpenCommand permits OpenCommand.Alpha {
    record Alpha() implements OpenCommand {}
}
""",
        }
        cls.baseline = _compile_java_surface(cls.tmp, "cubism-base", cls.base_sources)

    @classmethod
    def tearDownClass(cls) -> None:
        cls._tmp_ctx.cleanup()

    def _compile_variant(self, name: str, overrides: dict[str, str | None]):
        sources = dict(self.base_sources)
        for rel, content in overrides.items():
            if content is None:
                sources.pop(rel, None)
            else:
                sources[rel] = content
        return _compile_java_surface(self.tmp, name, sources)

    def test_parse_cubism_editor_annotation_and_intersection_semantics(self) -> None:
        child_cls = self.baseline.classes["dev/turboism/sdk/ChildApi"]
        child_ann = parse_cubism_editor_annotation(child_cls.annotations)
        self.assertIsNotNone(child_ann)
        assert child_ann is not None
        self.assertEqual(child_ann.exclude, ("5.2.00",))
        self.assertEqual(child_ann.from_version, "")
        self.assertEqual(child_ann.to_version, "")
        self.assertEqual(child_ann.value, ())

        # ChildApi inherits from="5.1.00" from ParentApi and excludes "5.2.00".
        child_avail = resolve_effective_class_cubism_availability(
            self.baseline, "dev/turboism/sdk/ChildApi", SAMPLE_REVIEWED_VERSIONS
        )
        self.assertEqual(
            child_avail.supported_reviewed,
            frozenset({"5.1.00", "5.2.03", "5.3.00", "5.3.02", "5.3.05"}),
        )

        # ParentApi#inheritedMethod has to="5.3.02", intersected with ParentApi(from="5.1.00")
        # and ChildApi(exclude={"5.2.00"}) when evaluated on ChildApi.
        inherited_meth = self.baseline.methods[
            ("dev/turboism/sdk/ParentApi", "inheritedMethod", "()V")
        ]
        inherited_avail = resolve_effective_method_cubism_availability(
            self.baseline, "dev/turboism/sdk/ChildApi", inherited_meth, SAMPLE_REVIEWED_VERSIONS
        )
        self.assertEqual(
            inherited_avail.supported_reviewed,
            frozenset({"5.1.00", "5.2.03", "5.3.00", "5.3.02"}),
        )

        # exactMethod intersects ChildApi(from="5.1.00", exclude={"5.2.00"}) with value={"5.2.03", "5.3.00"}.
        exact_meth = self.baseline.methods[("dev/turboism/sdk/ChildApi", "exactMethod", "()V")]
        exact_avail = resolve_effective_method_cubism_availability(
            self.baseline, "dev/turboism/sdk/ChildApi", exact_meth, SAMPLE_REVIEWED_VERSIONS
        )
        self.assertTrue(exact_avail.is_exact)
        self.assertEqual(exact_avail.supported_reviewed, frozenset({"5.2.03", "5.3.00"}))

    def test_cubism_narrowing_from_to_exclude_and_exact_value_blocked(self) -> None:
        current = self._compile_variant(
            "cubism-narrow-all",
            {
                "dev/turboism/sdk/ChildApi.java": """package dev.turboism.sdk;
@CubismEditor(exclude = {"5.2.00"})
public interface ChildApi extends ParentApi {
    @CubismEditor(from = "5.3.00")
    void openMethod();

    @CubismEditor(from = "5.2.00", to = "5.3.00")
    void rangedMethod();

    @CubismEditor(value = {"5.3.00"})
    void exactMethod();

    @CubismEditor(from = "5.1.00", to = "5.3.99", exclude = {"5.2.03"})
    void futureUpperMethod();
}
""",
            },
        )
        violations = check_java_compatibility(
            self.baseline, current, reviewed_cubism_versions=SAMPLE_REVIEWED_VERSIONS
        )
        by_symbol = {
            v.symbol: v for v in violations if v.code == "JAVA_CUBISM_VERSION_SUPPORT_NARROWED"
        }
        self.assertIn("dev.turboism.sdk.ChildApi#openMethod()V", by_symbol)
        self.assertIn("5.1.00", by_symbol["dev.turboism.sdk.ChildApi#openMethod()V"].message)
        self.assertIn("5.2.03", by_symbol["dev.turboism.sdk.ChildApi#openMethod()V"].message)

        self.assertIn("dev.turboism.sdk.ChildApi#rangedMethod()V", by_symbol)
        self.assertIn("5.3.02", by_symbol["dev.turboism.sdk.ChildApi#rangedMethod()V"].message)
        self.assertIn("5.3.05", by_symbol["dev.turboism.sdk.ChildApi#rangedMethod()V"].message)

        self.assertIn("dev.turboism.sdk.ChildApi#exactMethod()V", by_symbol)
        self.assertIn("5.2.03", by_symbol["dev.turboism.sdk.ChildApi#exactMethod()V"].message)

        self.assertIn("dev.turboism.sdk.ChildApi#futureUpperMethod()V", by_symbol)
        self.assertIn("5.2.03", by_symbol["dev.turboism.sdk.ChildApi#futureUpperMethod()V"].message)

    def test_cubism_unbounded_lower_upper_and_exact_switch_narrowing_blocked(self) -> None:
        current = self._compile_variant(
            "cubism-unbounded-narrow",
            {
                "dev/turboism/sdk/OuterApi.java": """package dev.turboism.sdk;
@CubismEditor
public interface OuterApi {
    @CubismEditor(to = "5.3.05")
    void topMethod();

    @CubismEditor(from = "5.0.00")
    interface InnerApi {
        @CubismEditor(value = {"5.0.00", "5.0.01", "5.1.00", "5.2.00", "5.2.03", "5.3.00", "5.3.02", "5.3.05"})
        void nestedMethod();
    }
}
""",
                "dev/turboism/sdk/ChildApi.java": """package dev.turboism.sdk;
@CubismEditor(exclude = {"5.2.00"})
public interface ChildApi extends ParentApi {
    @CubismEditor(exclude = {"5.4.00"})
    void openMethod();

    @CubismEditor(from = "5.2.00", to = "5.3.05")
    void rangedMethod();

    @CubismEditor(value = {"5.2.03", "5.3.00"})
    void exactMethod();

    @CubismEditor(from = "5.1.00", to = "5.3.05")
    void futureUpperMethod();
}
""",
            },
        )
        violations = check_java_compatibility(
            self.baseline, current, reviewed_cubism_versions=SAMPLE_REVIEWED_VERSIONS
        )
        narrowed = {
            v.symbol: v.message
            for v in violations
            if v.code == "JAVA_CUBISM_VERSION_SUPPORT_NARROWED"
        }
        # bare -> to="5.3.05" narrows upper bound from unbounded
        self.assertIn("dev.turboism.sdk.OuterApi#topMethod()V", narrowed)
        # bare -> from="5.0.00" narrows lower bound from unbounded
        self.assertIn("dev.turboism.sdk.OuterApi$InnerApi", narrowed)
        # bare -> exact value list narrows unrestricted to finite exact list
        self.assertIn("dev.turboism.sdk.OuterApi$InnerApi#nestedMethod()V", narrowed)
        # adding unreviewed future exclusion "5.4.00" narrows open-ended range
        self.assertIn("dev.turboism.sdk.ChildApi#openMethod()V", narrowed)
        self.assertIn("5.4.00", narrowed["dev.turboism.sdk.ChildApi#openMethod()V"])
        # lowering upper bound 5.3.99 -> 5.3.05 narrows unreviewed range (5.3.05, 5.3.99]
        self.assertIn("dev.turboism.sdk.ChildApi#futureUpperMethod()V", narrowed)

    def test_cubism_inherited_enclosing_and_superinterface_narrowing_detected(self) -> None:
        current = self._compile_variant(
            "cubism-inherited-narrow",
            {
                "dev/turboism/sdk/OuterApi.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.3.00")
public interface OuterApi {
    void topMethod();

    @CubismEditor
    interface InnerApi {
        void nestedMethod();
    }
}
""",
                "dev/turboism/sdk/ParentApi.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.2.03")
public interface ParentApi {
    @CubismEditor(to = "5.3.02")
    void inheritedMethod();
}
""",
            },
        )
        violations = check_java_compatibility(
            self.baseline, current, reviewed_cubism_versions=SAMPLE_REVIEWED_VERSIONS
        )
        symbols = {v.symbol for v in violations if v.code == "JAVA_CUBISM_VERSION_SUPPORT_NARROWED"}
        self.assertIn("dev.turboism.sdk.OuterApi", symbols)
        self.assertIn("dev.turboism.sdk.OuterApi$InnerApi", symbols)
        self.assertIn("dev.turboism.sdk.OuterApi$InnerApi#nestedMethod()V", symbols)
        self.assertIn("dev.turboism.sdk.ParentApi", symbols)
        self.assertIn("dev.turboism.sdk.ChildApi", symbols)

    def test_cubism_widening_and_new_restricted_api_pass(self) -> None:
        current = self._compile_variant(
            "cubism-widening",
            {
                "dev/turboism/sdk/ParentApi.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.0.00")
public interface ParentApi {
    @CubismEditor(to = "5.3.05")
    void inheritedMethod();
}
""",
                "dev/turboism/sdk/ChildApi.java": """package dev.turboism.sdk;
@CubismEditor
public interface ChildApi extends ParentApi {
    @CubismEditor
    void openMethod();

    @CubismEditor(from = "5.1.00")
    void rangedMethod();

    @CubismEditor(from = "5.2.03")
    void exactMethod();

    @CubismEditor(from = "5.0.00")
    void futureUpperMethod();

    @CubismEditor(from = "5.3.05")
    default void brandNewMethod() {}
}
""",
                "dev/turboism/sdk/BrandNewRestrictedApi.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.3.05")
public interface BrandNewRestrictedApi {
    void invoke();
}
""",
            },
        )
        violations = check_java_compatibility(
            self.baseline, current, reviewed_cubism_versions=SAMPLE_REVIEWED_VERSIONS
        )
        self.assertEqual(violations, [])

    def test_cubism_narrowing_exception_allows_registered_versions_only(self) -> None:
        current = self._compile_variant(
            "cubism-narrow-exception",
            {
                "dev/turboism/sdk/ChildApi.java": """package dev.turboism.sdk;
@CubismEditor(exclude = {"5.2.00"})
public interface ChildApi extends ParentApi {
    @CubismEditor
    void openMethod();

    @CubismEditor(from = "5.2.00", to = "5.3.00")
    void rangedMethod();

    @CubismEditor(value = {"5.2.03", "5.3.00"})
    void exactMethod();

    @CubismEditor(from = "5.1.00", to = "5.3.99")
    void futureUpperMethod();
}
""",
            },
        )
        # Missing "5.3.05" from exception -> still blocked.
        partial_policy = CompatPolicy(
            cubism_narrowing_exceptions=(
                CubismNarrowingExceptionEntry(
                    symbol="dev.turboism.sdk.ChildApi#rangedMethod()V",
                    kind="method",
                    removed_versions=frozenset({"5.3.02"}),
                    rationale="Partial exception should not mask unlisted 5.3.05.",
                ),
            )
        )
        partial_violations = check_java_compatibility(
            self.baseline,
            current,
            compat_policy=partial_policy,
            reviewed_cubism_versions=SAMPLE_REVIEWED_VERSIONS,
        )
        self.assertEqual(
            {v.code for v in partial_violations}, {"JAVA_CUBISM_VERSION_SUPPORT_NARROWED"}
        )

        # Covering both "5.3.02" and "5.3.05" -> allowed.
        full_policy = CompatPolicy(
            cubism_narrowing_exceptions=(
                CubismNarrowingExceptionEntry(
                    symbol="dev.turboism.sdk.ChildApi#rangedMethod()V",
                    kind="method",
                    removed_versions=frozenset({"5.3.02", "5.3.05"}),
                    rationale="Audited baseline correction.",
                ),
            )
        )
        self.assertEqual(
            check_java_compatibility(
                self.baseline,
                current,
                compat_policy=full_policy,
                reviewed_cubism_versions=SAMPLE_REVIEWED_VERSIONS,
            ),
            [],
        )

    def test_sealed_permitted_subclass_added_blocked_by_default_and_allowed_by_policy(self) -> None:
        added_both = self._compile_variant(
            "sealed-added-both",
            {
                "dev/turboism/sdk/ClosedEvent.java": """package dev.turboism.sdk;
public sealed interface ClosedEvent permits ClosedEvent.Started, ClosedEvent.Stopped {
    record Started() implements ClosedEvent {}
    record Stopped() implements ClosedEvent {}
}
""",
                "dev/turboism/sdk/OpenCommand.java": """package dev.turboism.sdk;
public sealed interface OpenCommand permits OpenCommand.Alpha, OpenCommand.Beta {
    record Alpha() implements OpenCommand {}
    record Beta() implements OpenCommand {}
}
""",
            },
        )
        # Without policy: both blocked.
        default_violations = check_java_compatibility(self.baseline, added_both)
        added_symbols = {
            v.symbol for v in default_violations if v.code == "JAVA_PERMITTED_SUBCLASS_ADDED"
        }
        self.assertEqual(
            added_symbols,
            {"dev.turboism.sdk.ClosedEvent", "dev.turboism.sdk.OpenCommand"},
        )

        # With OpenCommand registered: OpenCommand passes, ClosedEvent still blocked.
        policy = CompatPolicy(
            extensible_sealed_types=(
                ExtensibleSealedTypeEntry(
                    symbol="dev.turboism.sdk.OpenCommand",
                    rationale="Open command family; switch callers must include default.",
                ),
            )
        )
        policy_violations = check_java_compatibility(
            self.baseline, added_both, compat_policy=policy
        )
        self.assertEqual(
            [(v.code, v.symbol) for v in policy_violations],
            [("JAVA_PERMITTED_SUBCLASS_ADDED", "dev.turboism.sdk.ClosedEvent")],
        )

        # Removing a permitted subclass from a registered extensible sealed type is STILL blocked.
        removed_open = self._compile_variant(
            "sealed-removed-open",
            {
                "dev/turboism/sdk/OpenCommand.java": """package dev.turboism.sdk;
public sealed interface OpenCommand permits OpenCommand.Beta {
    record Beta() implements OpenCommand {}
}
""",
            },
        )
        removed_violations = check_java_compatibility(
            self.baseline, removed_open, compat_policy=policy
        )
        codes = {v.code for v in removed_violations}
        self.assertIn("JAVA_PERMITTED_SUBCLASS_REMOVED", codes)
        self.assertNotIn("JAVA_PERMITTED_SUBCLASS_ADDED", codes)

    def test_compat_policy_schema_and_staleness_validation(self) -> None:
        # Invalid schema_version
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 99,
                    "extensible_sealed_types": [],
                    "cubism_narrowing_exceptions": [],
                }
            )
        # Missing rationale
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [{"symbol": "dev.turboism.sdk.OpenCommand"}],
                    "cubism_narrowing_exceptions": [],
                }
            )
        # Unknown key
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [],
                    "cubism_narrowing_exceptions": [],
                    "unexpected": True,
                }
            )
        # Duplicate sealed symbol
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [
                        {"symbol": "dev.turboism.sdk.OpenCommand", "rationale": "r1"},
                        {"symbol": "dev.turboism.sdk.OpenCommand", "rationale": "r2"},
                    ],
                    "cubism_narrowing_exceptions": [],
                }
            )
        # Empty removed_versions without allow_bound_narrowing
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [],
                    "cubism_narrowing_exceptions": [
                        {
                            "symbol": "dev.turboism.sdk.ChildApi",
                            "kind": "type",
                            "removed_versions": [],
                            "rationale": "missing versions",
                        }
                    ],
                }
            )

        # Stale / deleted symbol and non-sealed type fail validate_compat_policy
        stale_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [
                    {"symbol": "dev.turboism.sdk.DeletedType", "rationale": "stale"},
                    {"symbol": "dev.turboism.sdk.ParentApi", "rationale": "not sealed"},
                ],
                "cubism_narrowing_exceptions": [
                    {
                        "symbol": "dev.turboism.sdk.DeletedType#gone()V",
                        "kind": "method",
                        "removed_versions": ["5.0.00"],
                        "rationale": "stale method",
                    }
                ],
            }
        )
        stale_violations = validate_compat_policy(
            stale_policy, self.baseline, baselines=[self.baseline]
        )
        self.assertEqual(len(stale_violations), 3)
        self.assertTrue(all(v.code == "JAVA_COMPAT_POLICY_INVALID" for v in stale_violations))

    def test_compat_policy_parses_closed_sealed_types_and_python_stub_exceptions_together(
        self,
    ) -> None:
        combined = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [
                    {
                        "symbol": "dev.turboism.sdk.cubism.export.ExportLifecycleEvent",
                        "rationale": "Extensible export lifecycle event family.",
                    }
                ],
                "closed_sealed_types": [
                    {
                        "symbol": "dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent",
                        "rationale": "Closed three-phase lifecycle family.",
                    }
                ],
                "cubism_narrowing_exceptions": [],
                "python_stub_exceptions": [
                    {
                        "symbol": "turboism.cubism.model.CubismModel.bake_motion_sync",
                        "rationale": "Legacy .pyi overload retained for backward compatibility.",
                    }
                ],
            }
        )
        self.assertTrue(
            combined.is_extensible_sealed_type(
                "dev.turboism.sdk.cubism.export.ExportLifecycleEvent"
            )
        )
        self.assertTrue(
            combined.is_closed_sealed_type(
                "dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent"
            )
        )
        self.assertTrue(
            combined.is_python_stub_exception("turboism.cubism.model.CubismModel.bake_motion_sync")
        )
        self.assertEqual(len(combined.closed_sealed_types), 1)
        self.assertEqual(len(combined.python_stub_exceptions), 1)

    def test_cli_checks_compat_policy_and_reviewed_releases(self) -> None:
        # Verify repo's real reviewed-releases.json and compat-policy.json parse cleanly.
        repo_reviewed = load_reviewed_cubism_versions(
            ROOT / "compatibility" / "cubism" / "reviewed-releases.json"
        )
        self.assertGreaterEqual(len(repo_reviewed), 21)
        self.assertEqual(repo_reviewed[0], "5.0.00")
        repo_policy = load_compat_policy(ROOT / "sdk" / "api-contracts" / "compat-policy.json")
        self.assertTrue(
            repo_policy.is_extensible_sealed_type(
                "dev.turboism.sdk.cubism.command.EditorParameterizedRequest"
            )
        )
        self.assertTrue(
            repo_policy.is_extensible_sealed_type(
                "dev.turboism.sdk.cubism.export.ExportLifecycleEvent"
            )
        )
        self.assertTrue(repo_policy.is_extensible_sealed_type("dev.turboism.sdk.ui.PanelView"))
        self.assertTrue(
            repo_policy.is_closed_sealed_type(
                "dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent"
            )
        )
        self.assertFalse(
            repo_policy.is_python_stub_exception(
                "turboism.cubism.model.CubismModel.bake_motion_sync"
            )
        )
        self.assertEqual(repo_policy.python_stub_exceptions, ())
        self.assertFalse(
            repo_policy.is_extensible_sealed_type(
                "dev.turboism.sdk.action.ActionInvocationEvent$Family"
            )
        )

        # CLI end-to-end: invalid compat-policy.json fails with JAVA_COMPAT_POLICY_INVALID.
        with tempfile.TemporaryDirectory() as tmp_str:
            tmp_dir = Path(tmp_str)
            current_txt = ROOT / "sdk" / "api-contracts" / "current.txt"
            bad_policy = tmp_dir / "bad-policy.json"
            bad_policy.write_text(
                json.dumps(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [
                            {"symbol": "dev.turboism.sdk.DoesNotExist", "rationale": "stale"}
                        ],
                        "cubism_narrowing_exceptions": [],
                    }
                ),
                encoding="utf-8",
            )
            out = io.StringIO()
            err = io.StringIO()
            with redirect_stdout(out), redirect_stderr(err):
                rc = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--java-current",
                        str(current_txt),
                        "--java-snapshot",
                        str(current_txt),
                        "--compat-policy",
                        str(bad_policy),
                        "--reviewed-releases",
                        str(ROOT / "compatibility" / "cubism" / "reviewed-releases.json"),
                        "--repo-root",
                        str(ROOT),
                    ]
                )
            self.assertEqual(rc, 1)
            self.assertIn("JAVA_COMPAT_POLICY_INVALID", err.getvalue())

    def test_cubism_narrowing_on_constructor_field_and_record_component_and_exceptions(
        self,
    ) -> None:
        all_target_cubism_ann = """package dev.turboism.sdk;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({
    ElementType.TYPE,
    ElementType.METHOD,
    ElementType.CONSTRUCTOR,
    ElementType.FIELD,
    ElementType.RECORD_COMPONENT
})
public @interface CubismEditor {
    String[] value() default {};
    String from() default "";
    String to() default "";
    String[] exclude() default {};
}
"""
        member_base_sources = {
            "dev/turboism/sdk/CubismEditor.java": all_target_cubism_ann,
            "dev/turboism/sdk/MemberHolder.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.0.00")
public class MemberHolder {
    public static final String INSTANCE = "default";
    public MemberHolder(String id) {}
}
""",
            "dev/turboism/sdk/MemberRecord.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.0.00")
public record MemberRecord(String actionId) {}
""",
        }
        member_baseline = _compile_java_surface(self.tmp, "cubism-member-base", member_base_sources)
        member_narrowed = _compile_java_surface(
            self.tmp,
            "cubism-member-narrowed",
            {
                "dev/turboism/sdk/CubismEditor.java": all_target_cubism_ann,
                "dev/turboism/sdk/MemberHolder.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.0.00")
public class MemberHolder {
    @CubismEditor(from = "5.3.00")
    public static final String INSTANCE = "default";
    @CubismEditor(from = "5.3.00")
    public MemberHolder(String id) {}
}
""",
                "dev/turboism/sdk/MemberRecord.java": """package dev.turboism.sdk;
@CubismEditor(from = "5.0.00")
public record MemberRecord(@CubismEditor(from = "5.3.00") String actionId) {}
""",
            },
        )
        violations = check_java_compatibility(
            member_baseline,
            member_narrowed,
            reviewed_cubism_versions=SAMPLE_REVIEWED_VERSIONS,
        )
        narrowed_symbols = {
            v.symbol for v in violations if v.code == "JAVA_CUBISM_VERSION_SUPPORT_NARROWED"
        }
        self.assertIn("dev.turboism.sdk.MemberHolder#<init>(Ljava/lang/String;)V", narrowed_symbols)
        self.assertIn("dev.turboism.sdk.MemberHolder.INSTANCE", narrowed_symbols)
        self.assertIn("dev.turboism.sdk.MemberRecord.actionId", narrowed_symbols)

        # Audited exceptions for constructor, field, and record_component allow the narrowed members.
        removed = ["5.0.00", "5.0.01", "5.1.00", "5.2.00", "5.2.03"]
        policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [
                    {
                        "symbol": "dev.turboism.sdk.MemberHolder#<init>(Ljava/lang/String;)V",
                        "kind": "constructor",
                        "removed_versions": removed,
                        "rationale": "Audited constructor baseline correction.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.MemberHolder.INSTANCE",
                        "kind": "field",
                        "removed_versions": removed,
                        "rationale": "Audited field baseline correction.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.MemberRecord.actionId",
                        "kind": "record_component",
                        "removed_versions": removed,
                        "rationale": "Audited record component baseline correction.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.MemberRecord#actionId()Ljava/lang/String;",
                        "kind": "method",
                        "removed_versions": removed,
                        "rationale": "Audited record accessor baseline correction.",
                    },
                ],
            }
        )
        self.assertEqual(
            validate_compat_policy(policy, member_narrowed, baselines=[member_baseline]), []
        )
        self.assertEqual(
            check_java_compatibility(
                member_baseline,
                member_narrowed,
                compat_policy=policy,
                reviewed_cubism_versions=SAMPLE_REVIEWED_VERSIONS,
            ),
            [],
        )

        # Invalid symbol formats for constructor/field/record_component are rejected.
        for bad_entry in (
            {
                "symbol": "dev.turboism.sdk.MemberHolder#notACtor()V",
                "kind": "constructor",
                "removed_versions": ["5.0.00"],
                "rationale": "bad ctor",
            },
            {
                "symbol": "dev.turboism.sdk.MemberHolder#INSTANCE",
                "kind": "field",
                "removed_versions": ["5.0.00"],
                "rationale": "bad field",
            },
            {
                "symbol": "dev.turboism.sdk.MemberRecord#actionId()Ljava/lang/String;",
                "kind": "record_component",
                "removed_versions": ["5.0.00"],
                "rationale": "bad record_component",
            },
        ):
            with self.assertRaises(CompatPolicyError):
                parse_compat_policy(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "cubism_narrowing_exceptions": [bad_entry],
                    }
                )

    def test_sealed_lifecycle_event_policy_coverage_and_overlap_validation(self) -> None:
        lifecycle_surface = _compile_java_surface(
            self.tmp,
            "sealed-lifecycle-policy",
            {
                "dev/turboism/sdk/SampleLifecycleEvent.java": """package dev.turboism.sdk;
public sealed interface SampleLifecycleEvent permits SampleLifecycleEvent.Before {
    record Before() implements SampleLifecycleEvent {}
}
""",
            },
        )
        # Unregistered sealed *LifecycleEvent MUST fail validate_compat_policy.
        empty_policy = CompatPolicy()
        missing_violations = validate_compat_policy(empty_policy, lifecycle_surface)
        self.assertEqual(
            [(v.code, v.symbol) for v in missing_violations],
            [("JAVA_COMPAT_POLICY_INVALID", "dev.turboism.sdk.SampleLifecycleEvent")],
        )

        # Explicitly classified in closed_sealed_types passes validation.
        closed_policy = CompatPolicy(
            closed_sealed_types=(
                ClosedSealedTypeEntry(
                    symbol="dev.turboism.sdk.SampleLifecycleEvent",
                    rationale="Closed lifecycle event family.",
                ),
            )
        )
        self.assertEqual(validate_compat_policy(closed_policy, lifecycle_surface), [])

        # Overlap between extensible_sealed_types and closed_sealed_types fails parse and validate.
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [
                        {
                            "symbol": "dev.turboism.sdk.SampleLifecycleEvent",
                            "rationale": "extensible",
                        }
                    ],
                    "closed_sealed_types": [
                        {
                            "symbol": "dev.turboism.sdk.SampleLifecycleEvent",
                            "rationale": "closed",
                        }
                    ],
                    "cubism_narrowing_exceptions": [],
                }
            )
        overlap_policy = CompatPolicy(
            extensible_sealed_types=(
                ExtensibleSealedTypeEntry(
                    symbol="dev.turboism.sdk.SampleLifecycleEvent", rationale="extensible"
                ),
            ),
            closed_sealed_types=(
                ClosedSealedTypeEntry(
                    symbol="dev.turboism.sdk.SampleLifecycleEvent", rationale="closed"
                ),
            ),
        )
        overlap_violations = validate_compat_policy(overlap_policy, lifecycle_surface)
        self.assertEqual(
            [(v.code, v.symbol) for v in overlap_violations],
            [("JAVA_COMPAT_POLICY_INVALID", "dev.turboism.sdk.SampleLifecycleEvent")],
        )

        # Real repo compat-policy.json covers all public sealed *LifecycleEvent types,
        # and removing any single one triggers JAVA_COMPAT_POLICY_INVALID.
        repo_surface = parse_java_surface(
            (ROOT / "sdk" / "api-contracts" / "current.txt").read_text(encoding="utf-8")
        )
        repo_policy = load_compat_policy(ROOT / "sdk" / "api-contracts" / "compat-policy.json")
        self.assertEqual(validate_compat_policy(repo_policy, repo_surface), [])
        self.assertTrue(
            repo_policy.is_extensible_sealed_type(
                "dev.turboism.sdk.cubism.export.ExportLifecycleEvent"
            )
        )
        self.assertTrue(
            repo_policy.is_extensible_sealed_type(
                "dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent"
            )
        )
        self.assertTrue(
            repo_policy.is_extensible_sealed_type(
                "dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent"
            )
        )
        self.assertTrue(
            repo_policy.is_closed_sealed_type(
                "dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent"
            )
        )
        self.assertTrue(
            repo_policy.is_closed_sealed_type(
                "dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent"
            )
        )

        lifecycle_symbols = sorted(
            cls.display_name
            for cls in repo_surface.classes.values()
            if "sealed" in cls.flags and cls.display_name.endswith("LifecycleEvent")
        )
        self.assertGreaterEqual(len(lifecycle_symbols), 11)
        self.assertIn(
            "dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent",
            lifecycle_symbols,
        )
        self.assertIn(
            "dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent",
            lifecycle_symbols,
        )
        self.assertIn(
            "dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent",
            lifecycle_symbols,
        )
        for omitted in lifecycle_symbols:
            trimmed = CompatPolicy(
                schema_version=repo_policy.schema_version,
                extensible_sealed_types=tuple(
                    e for e in repo_policy.extensible_sealed_types if e.symbol != omitted
                ),
                closed_sealed_types=tuple(
                    e for e in repo_policy.closed_sealed_types if e.symbol != omitted
                ),
                cubism_narrowing_exceptions=repo_policy.cubism_narrowing_exceptions,
            )
            trimmed_violations = validate_compat_policy(trimmed, repo_surface)
            self.assertIn(
                ("JAVA_COMPAT_POLICY_INVALID", omitted),
                {(v.code, v.symbol) for v in trimmed_violations},
            )
