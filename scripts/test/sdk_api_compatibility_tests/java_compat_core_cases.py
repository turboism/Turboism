"""SDK API compatibility test cases."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from sdk_api_compatibility_tests.common import (
    BASE_JAVA_SOURCES,
    COMPAT_POLICY_EXCEPTION_CEILINGS,
    ROOT,
    CompatPolicy,
    JavaApiSurface,
    JavaClassRecord,
    JavaNarrowingExceptionEntry,
    PythonConstantExceptionEntry,
    PythonPropertyPromotionExceptionEntry,
    RetirementEntry,
    RetirementManifest,
    RetirementManifestError,
    _compile_java_surface,
    check_java_compatibility,
    find_unhit_compat_policy_exceptions,
    load_compat_policy,
    load_retirement_manifest,
    parse_java_surface,
    parse_retirement_manifest,
    validate_compat_policy_ratchet,
    validate_retirement_manifest,
)


class _JavaSdkCompatibilityBase(unittest.TestCase):
    """Verify Java SDK binary/source compatibility rules on real javac-compiled bytecode."""

    @classmethod
    def setUpClass(cls) -> None:
        cls._tmp_ctx = tempfile.TemporaryDirectory()
        cls.tmp = Path(cls._tmp_ctx.name)
        cls.baseline = _compile_java_surface(cls.tmp, "base", BASE_JAVA_SOURCES)

    @classmethod
    def tearDownClass(cls) -> None:
        cls._tmp_ctx.cleanup()

    def _check_variant(self, name: str, overrides: dict[str, str | None]):
        sources = dict(BASE_JAVA_SOURCES)
        for rel, content in overrides.items():
            if content is None:
                sources.pop(rel, None)
            else:
                sources[rel] = content
        current = _compile_java_surface(self.tmp, name, sources)
        return check_java_compatibility(self.baseline, current)


class JavaSdkCompatibilityCoreTest(_JavaSdkCompatibilityBase):
    def test_identical_surface_passes(self) -> None:
        self.assertEqual(check_java_compatibility(self.baseline, self.baseline), [])

    def test_additive_and_deprecated_shim_changes_pass(self) -> None:
        violations = self._check_variant(
            "safe-additive-and-deprecated",
            {
                "dev/turboism/sdk/NewFeature.java": """package dev.turboism.sdk;
public final class NewFeature {
    public String hello() { return "hi"; }
}
""",
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.71.0")
    String compute(String input) throws IOException;
    default String computeV2(String input) throws IOException { return compute(input); }
    default boolean available() { return true; }
    default int priority() { return 0; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    @Deprecated(since = "0.71.0") public int mutableCount;
    public BaseWidget() {}
    public BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    public void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/Color.java": """package dev.turboism.sdk;
public enum Color { RED, GREEN, BLUE }
""",
                "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x, int y, int z) {
    @Deprecated(since = "0.71.0")
    public Point(int x, int y) { this(x, y, 0); }
}
""",
            },
        )
        self.assertEqual(violations, [])

    def test_removing_public_type_fails(self) -> None:
        violations = self._check_variant(
            "remove-type", {"dev/turboism/sdk/ConcreteTool.java": None}
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_TYPE_REMOVED", codes)
        self.assertIn("@Deprecated", violations[0].remediation)

    def test_removing_or_renaming_method_fails(self) -> None:
        violations = self._check_variant(
            "remove-method",
            {
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    String computeRenamed(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_METHOD_REMOVED", codes)

    def test_changing_method_parameter_or_return_type_fails(self) -> None:
        violations = self._check_variant(
            "change-sig",
            {
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    CharSequence compute(CharSequence input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_METHOD_SIGNATURE_CHANGED", codes)

    def test_narrowing_visibility_fails(self) -> None:
        violations = self._check_variant(
            "narrow-vis",
            {
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    protected int mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    protected String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public class ConcreteTool extends BaseWidget implements Marker {
    protected static class Nested {}
    public ConcreteTool(String name) {}
}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_TYPE_VISIBILITY_NARROWED", codes)
        self.assertIn("JAVA_METHOD_VISIBILITY_NARROWED", codes)
        self.assertIn("JAVA_FIELD_VISIBILITY_NARROWED", codes)

    def test_adding_abstract_method_without_default_fails(self) -> None:
        violations = self._check_variant(
            "add-abstract",
            {
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    String compute(String input) throws IOException;
    default boolean available() { return true; }
    int breakingNewMethod();
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    public int mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
    public abstract void mustImplement();
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
    @Override public void mustImplement() {}
}
""",
            },
        )
        abstract_violations = [v for v in violations if v.code == "JAVA_ABSTRACT_METHOD_ADDED"]
        self.assertEqual(len(abstract_violations), 2)

    def test_superinterface_injected_abstract_method_fails_and_default_passes(self) -> None:
        # 1. Injecting a superinterface with an unimplemented abstract method into both a
        #    non-sealed public interface and an extensible public class MUST fail.
        breaking_violations = self._check_variant(
            "superinterface-abstract-break",
            {
                "dev/turboism/sdk/ExtraContract.java": """package dev.turboism.sdk;
public interface ExtraContract {
    String extraRequired();
}
""",
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker, ExtraContract {
    String VERSION = "1.0";
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget implements ExtraContract {
    public int mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
    @Override public String extraRequired() { return "ok"; }
}
""",
            },
        )
        abstract_by_symbol = {
            v.symbol: v for v in breaking_violations if v.code == "JAVA_ABSTRACT_METHOD_ADDED"
        }
        self.assertIn(
            "dev.turboism.sdk.Service#extraRequired()Ljava/lang/String;", abstract_by_symbol
        )
        self.assertIn(
            "dev.turboism.sdk.ExtraContract",
            abstract_by_symbol[
                "dev.turboism.sdk.Service#extraRequired()Ljava/lang/String;"
            ].message,
        )
        self.assertIn(
            "dev.turboism.sdk.BaseWidget#extraRequired()Ljava/lang/String;", abstract_by_symbol
        )
        self.assertIn(
            "dev.turboism.sdk.ExtraContract",
            abstract_by_symbol[
                "dev.turboism.sdk.BaseWidget#extraRequired()Ljava/lang/String;"
            ].message,
        )
        # ConcreteTool overrides extraRequired() concretely, so it must NOT be reported.
        self.assertNotIn(
            "dev.turboism.sdk.ConcreteTool#extraRequired()Ljava/lang/String;", abstract_by_symbol
        )

        # 2. Injecting a superinterface with ONLY a default method MUST pass with 0 violations.
        safe_violations = self._check_variant(
            "superinterface-default-safe",
            {
                "dev/turboism/sdk/SafeExtraContract.java": """package dev.turboism.sdk;
public interface SafeExtraContract {
    default String extraOptional() { return "default"; }
}
""",
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker, SafeExtraContract {
    String VERSION = "1.0";
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget implements SafeExtraContract {
    public int mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
            },
        )
        self.assertEqual(safe_violations, [])

        # 3. Cyclic supertype graph and external JDK interfaces must not raise or loop infinitely.
        cyclic_cls_a = JavaClassRecord(
            name="dev/turboism/sdk/CycleA",
            flags=frozenset({"public", "interface", "abstract"}),
            super_name="java/lang/Object",
            interfaces=("dev/turboism/sdk/CycleB", "java/io/Serializable"),
            signature="-",
            permitted=(),
            annotations="",
        )
        cyclic_cls_b = JavaClassRecord(
            name="dev/turboism/sdk/CycleB",
            flags=frozenset({"public", "interface", "abstract"}),
            super_name="java/lang/Object",
            interfaces=("dev/turboism/sdk/CycleA",),
            signature="-",
            permitted=(),
            annotations="",
        )
        cyclic_surface = JavaApiSurface(
            classes={
                "dev/turboism/sdk/CycleA": cyclic_cls_a,
                "dev/turboism/sdk/CycleB": cyclic_cls_b,
            },
            fields={},
            methods={},
            record_components={},
        )
        self.assertEqual(check_java_compatibility(cyclic_surface, cyclic_surface), [])

    def test_public_annotation_default_change_target_narrowing_and_retention_downgrade_fail(
        self,
    ) -> None:
        ann_base_sources = {
            "dev/turboism/sdk/ThreadMode.java": """package dev.turboism.sdk;
public enum ThreadMode { ASYNC, EDT }
""",
            "dev/turboism/sdk/SampleEvent.java": """package dev.turboism.sdk;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface SampleEvent {
    ThreadMode thread() default ThreadMode.ASYNC;
    String tag() default "v1";
}
""",
            "dev/turboism/sdk/UnrestrictedMark.java": """package dev.turboism.sdk;
public @interface UnrestrictedMark {}
""",
        }
        ann_baseline = _compile_java_surface(self.tmp, "ann-base", ann_base_sources)

        # Breaking changes: default changed, @Target narrowed (both subset & unannotated->explicit),
        # and @Retention downgraded (RUNTIME->CLASS and implicit CLASS->SOURCE).
        ann_broken = _compile_java_surface(
            self.tmp,
            "ann-broken",
            {
                **ann_base_sources,
                "dev/turboism/sdk/SampleEvent.java": """package dev.turboism.sdk;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.CLASS)
@Target({ElementType.METHOD})
public @interface SampleEvent {
    ThreadMode thread() default ThreadMode.EDT;
    String tag() default "v2";
}
""",
                "dev/turboism/sdk/UnrestrictedMark.java": """package dev.turboism.sdk;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.SOURCE)
@Target({ElementType.METHOD})
public @interface UnrestrictedMark {}
""",
            },
        )
        violations = check_java_compatibility(ann_baseline, ann_broken)
        pairs = {(v.code, v.symbol) for v in violations}
        self.assertIn(
            (
                "JAVA_ANNOTATION_DEFAULT_CHANGED",
                "dev.turboism.sdk.SampleEvent#thread()Ldev/turboism/sdk/ThreadMode;",
            ),
            pairs,
        )
        self.assertIn(
            (
                "JAVA_ANNOTATION_DEFAULT_CHANGED",
                "dev.turboism.sdk.SampleEvent#tag()Ljava/lang/String;",
            ),
            pairs,
        )
        self.assertIn(("JAVA_ANNOTATION_TARGET_NARROWED", "dev.turboism.sdk.SampleEvent"), pairs)
        self.assertIn(
            ("JAVA_ANNOTATION_RETENTION_DOWNGRADED", "dev.turboism.sdk.SampleEvent"), pairs
        )
        self.assertIn(
            ("JAVA_ANNOTATION_TARGET_NARROWED", "dev.turboism.sdk.UnrestrictedMark"), pairs
        )
        self.assertIn(
            ("JAVA_ANNOTATION_RETENTION_DOWNGRADED", "dev.turboism.sdk.UnrestrictedMark"), pairs
        )

        # Compatible changes: widening @Target and upgrading @Retention (CLASS->RUNTIME) MUST pass.
        ann_widened = _compile_java_surface(
            self.tmp,
            "ann-widened",
            {
                **ann_base_sources,
                "dev/turboism/sdk/SampleEvent.java": """package dev.turboism.sdk;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
public @interface SampleEvent {
    ThreadMode thread() default ThreadMode.ASYNC;
    String tag() default "v1";
}
""",
                "dev/turboism/sdk/UnrestrictedMark.java": """package dev.turboism.sdk;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Retention(RetentionPolicy.RUNTIME)
public @interface UnrestrictedMark {}
""",
            },
        )
        self.assertEqual(check_java_compatibility(ann_baseline, ann_widened), [])

    def test_hierarchy_modifier_and_field_breaks_fail(self) -> None:
        violations = self._check_variant(
            "hierarchy-and-field-breaks",
            {
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service {
    String VERSION = "2.0";
    String compute(String input) throws IOException, InterruptedException;
    default boolean available() { return true; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    public long mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) {}
    public final String label() { return "widget"; }
    protected void hook() {}
    public void tags(String[] values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public final class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
}
""",
                "dev/turboism/sdk/Color.java": """package dev.turboism.sdk;
public enum Color { GREEN, RED }
""",
                "dev/turboism/sdk/Box.java": """package dev.turboism.sdk;
public class Box<T extends Integer> {
    public T value;
}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_INTERFACE_REMOVED", codes)
        self.assertIn("JAVA_CONSTANT_VALUE_CHANGED", codes)
        self.assertIn("JAVA_METHOD_THROWS_ADDED", codes)
        self.assertIn("JAVA_FIELD_TYPE_CHANGED", codes)
        self.assertIn("JAVA_METHOD_MADE_FINAL", codes)
        self.assertIn("JAVA_METHOD_VARARGS_REMOVED", codes)
        self.assertIn("JAVA_TYPE_MADE_FINAL", codes)
        self.assertIn("JAVA_ENUM_ORDINAL_CHANGED", codes)
        self.assertIn("JAVA_TYPE_GENERIC_SIGNATURE_CHANGED", codes)

    def test_record_component_addition_without_delegating_ctor_fails(self) -> None:
        violations = self._check_variant(
            "record-no-shim",
            {
                "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x, int y, int z) {}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_CONSTRUCTOR_REMOVED", codes)

    def test_deprecated_without_since_or_invalid_since_fails(self) -> None:
        violations = self._check_variant(
            "deprecated-missing-and-invalid-since",
            {
                "dev/turboism/sdk/Marker.java": """package dev.turboism.sdk;
@Deprecated
public interface Marker {}
""",
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "v0.70")
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    @Deprecated
    public int mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
            },
        )
        by_code = {(v.code, v.symbol) for v in violations}
        self.assertIn(("JAVA_DEPRECATED_MISSING_SINCE", "dev.turboism.sdk.Marker"), by_code)
        self.assertIn(
            (
                "JAVA_DEPRECATED_MISSING_SINCE",
                "dev.turboism.sdk.BaseWidget.mutableCount",
            ),
            by_code,
        )
        self.assertIn(
            (
                "JAVA_DEPRECATED_INVALID_SINCE",
                "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
            ),
            by_code,
        )

    def test_premature_for_removal_rejected_and_elapsed_window_allowed(self) -> None:
        # 1. Direct active -> forRemoval=true without prior non-removal deprecation must fail.
        direct_for_removal = _compile_java_surface(
            self.tmp,
            "direct-for-removal",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.20", forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        v_direct = check_java_compatibility(
            self.baseline, direct_for_removal, current_version="0.70.20"
        )
        self.assertEqual([v.code for v in v_direct], ["JAVA_PREMATURE_FOR_REMOVAL"])

        # 2. Deprecated in 0.70.19 -> promoted to forRemoval=true in 0.70.20 (same minor) must fail.
        deprecated_base = _compile_java_surface(
            self.tmp,
            "deprecated-base-07019",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.19")
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        promoted_same_minor = _compile_java_surface(
            self.tmp,
            "promoted-same-minor",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.19", forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        v_same_minor = check_java_compatibility(
            deprecated_base, promoted_same_minor, current_version="0.70.20"
        )
        self.assertEqual([v.code for v in v_same_minor], ["JAVA_PREMATURE_FOR_REMOVAL"])

        # 3. Same promotion in 0.71.0 (>= 1 minor version elapsed) passes.
        v_next_minor = check_java_compatibility(
            deprecated_base, promoted_same_minor, current_version="0.71.0"
        )
        self.assertEqual(v_next_minor, [])

        # 4. Pre-existing forRemoval=true in baseline with valid since added in current passes.
        legacy_for_removal_base = _compile_java_surface(
            self.tmp,
            "legacy-for-removal-base",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        v_legacy_backfill = check_java_compatibility(
            legacy_for_removal_base,
            promoted_same_minor,
            current_version="0.70.20",
        )
        self.assertEqual(v_legacy_backfill, [])

    def test_committed_retirements_manifest_is_valid_and_covers_for_removal_apis(self) -> None:
        manifest_path = ROOT / "sdk" / "api-contracts" / "retirements.json"
        self.assertTrue(manifest_path.is_file(), f"Missing {manifest_path}")
        manifest = load_retirement_manifest(manifest_path)
        self.assertEqual(manifest.schema_version, 1)
        self.assertEqual(
            {(entry.symbol, entry.kind) for entry in manifest.entries},
            {
                (
                    "dev.turboism.sdk.plugin.PluginPaths#logsDir()Ljava/nio/file/Path;",
                    "method",
                ),
                (
                    "dev.turboism.sdk.cubism.physics.PhysicsEditorService$GifCommand",
                    "type",
                ),
                (
                    "dev.turboism.sdk.cubism.physics.PhysicsEditorService#gifCommand(Ldev/turboism/sdk/cubism/physics/PhysicsEditorService$GifCommand;)V",
                    "method",
                ),
            },
        )
        for entry in manifest.entries:
            self.assertGreater(entry.remove_in_major, 0)
            self.assertTrue(entry.check_plugin_callers)
        repo_surface = parse_java_surface(
            (ROOT / "sdk" / "api-contracts" / "current.txt").read_text(encoding="utf-8")
        )
        violations = validate_retirement_manifest(
            manifest,
            [(repo_surface, "0.70.20")],
            current=repo_surface,
            current_version="0.70.20",
            plugins_dir=ROOT / "plugins",
        )
        self.assertEqual(violations, [])

    def test_validate_retirement_manifest_rejects_unregistered_for_removal_and_plugin_callers(
        self,
    ) -> None:
        for_removal_surface = _compile_java_surface(
            self.tmp,
            "for-removal-reverse-check",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.0", forRemoval = true)
    enum LegacyMode { OLD }
    @Deprecated(since = "0.70.0", forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        # Even when manifest.entries is empty, unregistered forRemoval = true declarations MUST fail.
        empty_violations = validate_retirement_manifest(
            RetirementManifest(),
            [(for_removal_surface, "0.70.19")],
            current=for_removal_surface,
            current_version="0.70.20",
        )
        self.assertEqual(
            {(v.code, v.symbol) for v in empty_violations},
            {
                ("JAVA_FOR_REMOVAL_UNREGISTERED", "dev.turboism.sdk.Service$LegacyMode"),
                (
                    "JAVA_FOR_REMOVAL_UNREGISTERED",
                    "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
                ),
            },
        )

        # Once registered, validation passes when plugins/ has no callers and fails when a caller exists.
        registered = RetirementManifest(
            entries=(
                RetirementEntry(
                    symbol="dev.turboism.sdk.Service$LegacyMode",
                    kind="type",
                    remove_in_major=1,
                    replacement="Use modern mode",
                    rationale="Scheduled for 1.0 removal.",
                    check_plugin_callers=True,
                ),
                RetirementEntry(
                    symbol="dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
                    kind="method",
                    remove_in_major=1,
                    replacement="Service#available()",
                    rationale="Scheduled for 1.0 removal.",
                    check_plugin_callers=True,
                ),
            )
        )
        with tempfile.TemporaryDirectory() as tmp_plugins:
            plugins_dir = Path(tmp_plugins)
            self.assertEqual(
                validate_retirement_manifest(
                    registered,
                    [(for_removal_surface, "0.70.19")],
                    current=for_removal_surface,
                    current_version="0.70.20",
                    plugins_dir=plugins_dir,
                ),
                [],
            )
            caller_file = plugins_dir / "demo" / "src" / "main" / "java" / "Demo.java"
            caller_file.parent.mkdir(parents=True, exist_ok=True)
            caller_file.write_text(
                "import dev.turboism.sdk.Service;\n"
                'class Demo { String run(Service s) throws Exception { return s.compute("x"); } }\n',
                encoding="utf-8",
            )
            caller_violations = validate_retirement_manifest(
                registered,
                [(for_removal_surface, "0.70.19")],
                current=for_removal_surface,
                current_version="0.70.20",
                plugins_dir=plugins_dir,
            )
            self.assertEqual(
                [(v.code, v.symbol) for v in caller_violations],
                [
                    (
                        "JAVA_RETIREMENT_PLUGIN_CALLERS_REMAIN",
                        "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
                    )
                ],
            )

    def test_compat_policy_ratchet_and_unhit_exception_detection(self) -> None:
        repo_policy = load_compat_policy(ROOT / "sdk" / "api-contracts" / "compat-policy.json")
        self.assertEqual(validate_compat_policy_ratchet(repo_policy), [])

        # Exceeding a category ceiling MUST be blocked with COMPAT_POLICY_RATCHET_EXCEEDED.
        java_over_count = COMPAT_POLICY_EXCEPTION_CEILINGS["java_narrowing_exceptions"] + 1
        python_const_over_count = COMPAT_POLICY_EXCEPTION_CEILINGS["python_constant_exceptions"] + 1
        over_java = CompatPolicy(
            java_narrowing_exceptions=tuple(
                JavaNarrowingExceptionEntry(
                    symbol=f"dev.turboism.sdk.Extra#extra{idx}()V",
                    kind="method",
                    rationale="Unauthorized extra narrowing exception.",
                )
                for idx in range(java_over_count)
            ),
            python_constant_exceptions=tuple(
                PythonConstantExceptionEntry(
                    symbol=f"turboism.extra.CONST_{idx}",
                    from_value=1,
                    to_value=2,
                    rationale="Unauthorized extra constant exception.",
                )
                for idx in range(python_const_over_count)
            ),
        )
        ratchet_violations = validate_compat_policy_ratchet(over_java)
        self.assertEqual(
            {(v.code, v.symbol) for v in ratchet_violations},
            {
                ("COMPAT_POLICY_RATCHET_EXCEEDED", "java_narrowing_exceptions"),
                ("COMPAT_POLICY_RATCHET_EXCEEDED", "python_constant_exceptions"),
            },
        )
        self.assertEqual(
            COMPAT_POLICY_EXCEPTION_CEILINGS,
            {
                "python_property_promotion_exceptions": 176,
                "java_narrowing_exceptions": 19,
                "cubism_narrowing_exceptions": 18,
                "python_narrowing_exceptions": 15,
                "python_param_narrowing_exceptions": 2,
                "python_constant_exceptions": 0,
            },
        )

        # Hit tracking + find_unhit_compat_policy_exceptions identifies unhit entries and clears hit ones.
        sample_policy = CompatPolicy(
            java_narrowing_exceptions=(
                JavaNarrowingExceptionEntry(
                    symbol="dev.turboism.sdk.A#used()V",
                    kind="method",
                    rationale="Hit on baseline.",
                ),
                JavaNarrowingExceptionEntry(
                    symbol="dev.turboism.sdk.A#obsolete()V",
                    kind="method",
                    rationale="No longer hit.",
                ),
            ),
            python_property_promotion_exceptions=(
                PythonPropertyPromotionExceptionEntry(
                    symbol="turboism.demo.Obj.stale_prop",
                    rationale="Already promoted in baseline.",
                ),
            ),
        )
        tracked, hits = sample_policy.with_hit_tracking()
        self.assertTrue(tracked.is_java_narrowing_exception("dev.turboism.sdk.A#used()V", "method"))
        self.assertEqual(
            find_unhit_compat_policy_exceptions(sample_policy, hits),
            [
                ("java_narrowing_exceptions", "dev.turboism.sdk.A#obsolete()V"),
                ("python_property_promotion_exceptions", "turboism.demo.Obj.stale_prop"),
            ],
        )
        self.assertEqual(
            find_unhit_compat_policy_exceptions(
                sample_policy,
                hits,
                categories=("java_narrowing_exceptions",),
            ),
            [("java_narrowing_exceptions", "dev.turboism.sdk.A#obsolete()V")],
        )

    def test_retirement_manifest_parsing_rejects_malformed_and_duplicate_entries(self) -> None:
        valid_entry = {
            "symbol": "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
            "kind": "method",
            "remove_in_major": 1,
            "replacement": "Service#computeV2(String)",
            "rationale": "Retired after 0.70.x deprecation window.",
        }
        parsed = parse_retirement_manifest({"schema_version": 1, "entries": [valid_entry]})
        self.assertEqual(len(parsed.entries), 1)
        self.assertTrue(parsed.entries[0].check_plugin_callers)

        invalid_payloads: list[object] = [
            [],
            {"schema_version": 2, "entries": []},
            {"schema_version": True, "entries": []},
            {"schema_version": 1, "entries": "not-a-list"},
            {"schema_version": 1, "check_plugin_callers": "yes", "entries": []},
            {"schema_version": 1, "entries": ["not-a-dict"]},
            {"schema_version": 1, "entries": [{**valid_entry, "symbol": ""}]},
            {"schema_version": 1, "entries": [valid_entry, dict(valid_entry)]},
            {"schema_version": 1, "entries": [{**valid_entry, "kind": "package"}]},
            {"schema_version": 1, "entries": [{**valid_entry, "kind": "type"}]},
            {"schema_version": 1, "entries": [{**valid_entry, "kind": "constructor"}]},
            {"schema_version": 1, "entries": [{**valid_entry, "remove_in_major": 0}]},
            {"schema_version": 1, "entries": [{**valid_entry, "remove_in_major": -1}]},
            {"schema_version": 1, "entries": [{**valid_entry, "remove_in_major": True}]},
            {"schema_version": 1, "entries": [{**valid_entry, "replacement": "   "}]},
            {"schema_version": 1, "entries": [{**valid_entry, "rationale": ""}]},
            {"schema_version": 1, "entries": [{**valid_entry, "check_plugin_callers": 1}]},
        ]
        for payload in invalid_payloads:
            with self.assertRaises(
                RetirementManifestError, msg=f"Expected failure for {payload!r}"
            ):
                parse_retirement_manifest(payload)
