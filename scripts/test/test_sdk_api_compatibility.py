#!/usr/bin/env python3
"""Unit and integration tests for Java and Python SDK API backward-compatibility checks."""

from __future__ import annotations

import ast
import io
import json
import re
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts" / "sdk-api"))
sys.path.insert(0, str(ROOT / "scripts"))

import sdk_api_compat_python  # noqa: E402
from sdk_api_baseline import canonical_dump  # noqa: E402
from sdk_api_compat_bridge import (  # noqa: E402
    PYTHON_BRIDGE_CONTRACT_REL,
    PYTHON_GATEWAY_SESSION_REL,
    PYTHON_HOST_MANAGER_REL,
    PYTHON_RUNTIME_REL,
    BridgeContractError,
    check_bridge_wire_compatibility,
    load_bridge_contract,
    load_java_package_sources,
    load_python_runtime_sources,
    parse_bridge_contract,
    validate_bridge_wire_contract,
)
from sdk_api_compat_cli import main as compat_cli_main  # noqa: E402
from sdk_api_compat_java import (  # noqa: E402
    COMPAT_POLICY_EXCEPTION_CEILINGS,
    ClosedSealedTypeEntry,
    CompatPolicy,
    CompatPolicyError,
    CubismNarrowingExceptionEntry,
    ExtensibleSealedTypeEntry,
    JavaApiSurface,
    JavaClassRecord,
    JavaNarrowingExceptionEntry,
    PythonConstantExceptionEntry,
    PythonPropertyPromotionExceptionEntry,
    PythonStubExceptionEntry,
    RetirementEntry,
    RetirementManifest,
    RetirementManifestError,
    check_java_compatibility,
    find_unhit_compat_policy_exceptions,
    load_compat_policy,
    load_retirement_manifest,
    load_reviewed_cubism_versions,
    parse_compat_policy,
    parse_cubism_editor_annotation,
    parse_java_surface,
    parse_retirement_manifest,
    resolve_effective_class_cubism_availability,
    resolve_effective_method_cubism_availability,
    validate_compat_policy,
    validate_compat_policy_ratchet,
    validate_retirement_manifest,
)
from sdk_api_compat_python import (  # noqa: E402
    check_python_compatibility,
    extract_python_module_from_source,
    extract_python_package_surface,
    find_record_interface_method_collisions,
    serialize_python_surface,
    validate_python_compat_policy,
)


def _compile_java_surface(tmp: Path, name: str, sources: dict[str, str]):
    """Compile Java sources with javac --release 17 and parse their canonical SDK API surface."""
    root = tmp / name
    src_dir = root / "src"
    cls_dir = root / "classes"
    cls_dir.mkdir(parents=True, exist_ok=True)
    files: list[str] = []
    for rel, content in sources.items():
        path = src_dir / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        files.append(str(path))
    subprocess.run(
        ["javac", "--release", "17", "-parameters", "-d", str(cls_dir), *sorted(files)],
        check=True,
        capture_output=True,
        text=True,
    )
    dump_bytes, _sha, _size = canonical_dump(cls_dir, "dev.turboism.sdk")
    return parse_java_surface(dump_bytes.decode("utf-8"))


BASE_JAVA_SOURCES: dict[str, str] = {
    "dev/turboism/sdk/Marker.java": """package dev.turboism.sdk;
public interface Marker {}
""",
    "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    String compute(String input) throws IOException;
    default boolean available() { return true; }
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
}
""",
    "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
}
""",
    "dev/turboism/sdk/Color.java": """package dev.turboism.sdk;
public enum Color { RED, GREEN }
""",
    "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x, int y) {}
""",
    "dev/turboism/sdk/Event.java": """package dev.turboism.sdk;
public sealed interface Event permits Event.Opened {
    record Opened(String id) implements Event {}
}
""",
    "dev/turboism/sdk/Box.java": """package dev.turboism.sdk;
public class Box<T extends Number> {
    public T value;
}
""",
}


class JavaSdkCompatibilityTest(unittest.TestCase):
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

    def test_retirement_gate_same_major_blocked_and_cross_major_allowed(self) -> None:
        deprecated_baseline = _compile_java_surface(
            self.tmp,
            "retire-base",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.0", forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    @Deprecated(since = "0.70.0", forRemoval = true)
    public int mutableCount;
    public BaseWidget() {}
    @Deprecated(since = "0.70.0", forRemoval = true)
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
@Deprecated(since = "0.70.0", forRemoval = true)
public class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
}
""",
                "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x, @Deprecated(since = "0.70.0", forRemoval = true) int y) {}
""",
            },
        )
        retired_current = _compile_java_surface(
            self.tmp,
            "retire-current",
            {
                **{
                    k: v
                    for k, v in BASE_JAVA_SOURCES.items()
                    if k != "dev/turboism/sdk/ConcreteTool.java"
                },
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
public interface Service extends Marker {
    String VERSION = "1.0";
    default boolean available() { return true; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    public BaseWidget() {}
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x) {}
""",
            },
        )

        # 1. Empty manifest strictly blocks all removals even across major boundary.
        v_empty = check_java_compatibility(
            deprecated_baseline,
            retired_current,
            current_version="1.0.0",
            baseline_version="0.70.20",
            retirements=RetirementManifest(),
        )
        empty_codes = {v.code for v in v_empty}
        self.assertIn("JAVA_TYPE_REMOVED", empty_codes)
        self.assertIn("JAVA_FIELD_REMOVED", empty_codes)
        self.assertIn("JAVA_METHOD_REMOVED", empty_codes)
        self.assertIn("JAVA_CONSTRUCTOR_REMOVED", empty_codes)
        self.assertIn("JAVA_RECORD_COMPONENT_REMOVED", empty_codes)

        manifest = parse_retirement_manifest(
            {
                "schema_version": 1,
                "entries": [
                    {
                        "symbol": "dev.turboism.sdk.ConcreteTool",
                        "kind": "type",
                        "remove_in_major": 1,
                        "replacement": "BaseWidget",
                        "rationale": "Retired in 1.0.0.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.ConcreteTool$Nested",
                        "kind": "type",
                        "remove_in_major": 1,
                        "replacement": "BaseWidget",
                        "rationale": "Retired with enclosing ConcreteTool in 1.0.0.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
                        "kind": "method",
                        "remove_in_major": 1,
                        "replacement": "Service#available()",
                        "rationale": "Retired in 1.0.0.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.BaseWidget.mutableCount",
                        "kind": "field",
                        "remove_in_major": 1,
                        "replacement": "BaseWidget#label()",
                        "rationale": "Retired in 1.0.0.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.BaseWidget#<init>(I)V",
                        "kind": "constructor",
                        "remove_in_major": 1,
                        "replacement": "BaseWidget()",
                        "rationale": "Retired in 1.0.0.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.Point.y",
                        "kind": "record_component",
                        "remove_in_major": 1,
                        "replacement": "Point(int)",
                        "rationale": "Retired in 1.0.0.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.Point#y()I",
                        "kind": "method",
                        "remove_in_major": 1,
                        "replacement": "Point#x()",
                        "rationale": "Retired with Point.y in 1.0.0.",
                    },
                    {
                        "symbol": "dev.turboism.sdk.Point#<init>(II)V",
                        "kind": "constructor",
                        "remove_in_major": 1,
                        "replacement": "Point(int)",
                        "rationale": "Retired with Point.y in 1.0.0.",
                    },
                ],
            }
        )
        # Note: Point#<init>(II)V itself isn't annotated @Deprecated(forRemoval=true) by javac,
        # so add an explicit @Deprecated(forRemoval=true) on Point canonical constructor in a separate check
        # and verify here that unannotated constructor removal is still blocked!
        v_unannotated_ctor = check_java_compatibility(
            deprecated_baseline,
            retired_current,
            current_version="1.0.0",
            baseline_version="0.70.20",
            retirements=manifest,
        )
        self.assertEqual([v.code for v in v_unannotated_ctor], ["JAVA_CONSTRUCTOR_REMOVED"])
        self.assertEqual(v_unannotated_ctor[0].symbol, "dev.turboism.sdk.Point#<init>(II)V")
        self.assertIn("forRemoval = true", v_unannotated_ctor[0].message)

        # Now annotate Point's canonical constructor too -> all retirements pass on 0.70.20 -> 1.0.0.
        deprecated_baseline_full = _compile_java_surface(
            self.tmp,
            "retire-base-full",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.0", forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    @Deprecated(since = "0.70.0", forRemoval = true)
    public int mutableCount;
    public BaseWidget() {}
    @Deprecated(since = "0.70.0", forRemoval = true)
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
@Deprecated(since = "0.70.0", forRemoval = true)
public class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
}
""",
                "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x, @Deprecated(since = "0.70.0", forRemoval = true) int y) {
    @Deprecated(since = "0.70.0", forRemoval = true)
    public Point(int x, int y) {
        this.x = x;
        this.y = y;
    }
}
""",
            },
        )
        self.assertEqual(
            check_java_compatibility(
                deprecated_baseline_full,
                retired_current,
                current_version="1.0.0",
                baseline_version="0.70.20",
                retirements=manifest,
            ),
            [],
        )

        # 2. Same major (0.70.19 -> 0.70.20) MUST still reject even when declared in manifest.
        v_same_major = check_java_compatibility(
            deprecated_baseline_full,
            retired_current,
            current_version="0.70.20",
            baseline_version="0.70.19",
            retirements=manifest,
        )
        self.assertTrue(v_same_major)
        self.assertTrue(
            all("major version boundary" in v.message for v in v_same_major),
            [v.message for v in v_same_major],
        )

    def test_retirement_gate_blocks_missing_for_removal_and_unelapsed_window(self) -> None:
        non_removal_base = _compile_java_surface(
            self.tmp,
            "retire-non-removal-base",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.0")
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        unelapsed_base = _compile_java_surface(
            self.tmp,
            "retire-unelapsed-base",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "1.0.0", forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        removed_compute = _compile_java_surface(
            self.tmp,
            "retire-removed-compute",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
public interface Service extends Marker {
    String VERSION = "1.0";
    default boolean available() { return true; }
}
""",
            },
        )
        manifest = parse_retirement_manifest(
            {
                "schema_version": 1,
                "entries": [
                    {
                        "symbol": "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
                        "kind": "method",
                        "remove_in_major": 1,
                        "replacement": "Service#available()",
                        "rationale": "Retired in 1.0.0.",
                    }
                ],
            }
        )

        v_non_removal = check_java_compatibility(
            non_removal_base,
            removed_compute,
            current_version="1.0.0",
            baseline_version="0.70.20",
            retirements=manifest,
        )
        self.assertEqual([v.code for v in v_non_removal], ["JAVA_METHOD_REMOVED"])
        self.assertIn("forRemoval = true", v_non_removal[0].message)

        v_unelapsed = check_java_compatibility(
            unelapsed_base,
            removed_compute,
            current_version="1.0.0",
            baseline_version="0.70.20",
            retirements=manifest,
        )
        self.assertEqual([v.code for v in v_unelapsed], ["JAVA_METHOD_REMOVED"])
        self.assertIn("deprecation window", v_unelapsed[0].message)

    def test_retirement_gate_blocks_residual_plugin_callers_and_ignores_comments(self) -> None:
        dep_base = _compile_java_surface(
            self.tmp,
            "retire-callers-base",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.0", forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        removed_current = _compile_java_surface(
            self.tmp,
            "retire-callers-current",
            {
                **BASE_JAVA_SOURCES,
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
public interface Service extends Marker {
    String VERSION = "1.0";
    default boolean available() { return true; }
}
""",
            },
        )
        manifest = parse_retirement_manifest(
            {
                "schema_version": 1,
                "entries": [
                    {
                        "symbol": "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
                        "kind": "method",
                        "remove_in_major": 1,
                        "replacement": "Service#available()",
                        "rationale": "Retired in 1.0.0.",
                    }
                ],
            }
        )

        with tempfile.TemporaryDirectory() as raw_plugins:
            plugins_dir = Path(raw_plugins)
            caller_file = plugins_dir / "demo/src/main/java/DemoPlugin.java"
            caller_file.parent.mkdir(parents=True, exist_ok=True)
            caller_file.write_text(
                "import dev.turboism.sdk.Service;\n"
                'class DemoPlugin { String run(Service s) throws Exception { return s.compute("x"); } }\n',
                encoding="utf-8",
            )
            v_blocked = check_java_compatibility(
                dep_base,
                removed_current,
                current_version="1.0.0",
                baseline_version="0.70.20",
                retirements=manifest,
                plugins_dir=plugins_dir,
            )
            self.assertEqual([v.code for v in v_blocked], ["JAVA_METHOD_REMOVED"])
            self.assertIn("residual callers", v_blocked[0].message)
            self.assertIn("demo/src/main/java/DemoPlugin.java", v_blocked[0].message)

            # Mentioning .compute() only in comments/strings must NOT block retirement.
            caller_file.write_text(
                '// Previously called s.compute("x")\n'
                'class DemoPlugin { String note = "service.compute() removed"; }\n',
                encoding="utf-8",
            )
            self.assertEqual(
                check_java_compatibility(
                    dep_base,
                    removed_current,
                    current_version="1.0.0",
                    baseline_version="0.70.20",
                    retirements=manifest,
                    plugins_dir=plugins_dir,
                ),
                [],
            )

    def test_retirement_manifest_detects_stale_entries_and_same_major_target(self) -> None:
        manifest = parse_retirement_manifest(
            {
                "schema_version": 1,
                "entries": [
                    {
                        "symbol": "dev.turboism.sdk.Service#nonExistent()V",
                        "kind": "method",
                        "remove_in_major": 1,
                        "replacement": "Service#available()",
                        "rationale": "Already removed in previous major.",
                    }
                ],
            }
        )
        v_stale = validate_retirement_manifest(
            manifest,
            [(self.baseline, "0.70.20")],
            current_version="1.0.0",
        )
        self.assertEqual([v.code for v in v_stale], ["JAVA_RETIREMENT_ENTRY_STALE"])

        # Entry targeting major 1 while already on 1.1.0 with baseline 1.0.0 must be rejected.
        same_major_manifest = parse_retirement_manifest(
            {
                "schema_version": 1,
                "entries": [
                    {
                        "symbol": "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
                        "kind": "method",
                        "remove_in_major": 1,
                        "replacement": "Service#available()",
                        "rationale": "Cannot target current same major.",
                    }
                ],
            }
        )
        v_same_major = validate_retirement_manifest(
            same_major_manifest,
            [(self.baseline, "1.0.0")],
            current_version="1.1.0",
        )
        self.assertEqual([v.code for v in v_same_major], ["JAVA_RETIREMENT_INVALID_TARGET_MAJOR"])

    def test_cli_retirement_manifest_end_to_end_git_tags_and_stale_cleanup(self) -> None:
        def _git(cwd: Path, *args: str) -> str:
            res = subprocess.run(
                ["git", *args],
                cwd=cwd,
                check=True,
                capture_output=True,
                text=True,
            )
            return res.stdout.strip()

        def _compile_dump_text(work: Path, name: str, sources: dict[str, str]) -> str:
            root = work / name
            src_dir = root / "src"
            cls_dir = root / "classes"
            cls_dir.mkdir(parents=True, exist_ok=True)
            files: list[str] = []
            for rel, content in sources.items():
                path = src_dir / rel
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(content, encoding="utf-8")
                files.append(str(path))
            subprocess.run(
                ["javac", "--release", "17", "-parameters", "-d", str(cls_dir), *sorted(files)],
                check=True,
                capture_output=True,
                text=True,
            )
            dump_bytes, _sha, _size = canonical_dump(cls_dir, "dev.turboism.sdk")
            return dump_bytes.decode("utf-8")

        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            repo = tmp / "repo"
            repo.mkdir()
            _git(repo, "init")
            _git(repo, "config", "user.email", "test@turboism.dev")
            _git(repo, "config", "user.name", "Test")

            base_dump = _compile_dump_text(
                tmp,
                "cli-base",
                {
                    **BASE_JAVA_SOURCES,
                    "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.70.0", forRemoval = true)
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
                },
            )
            new_dump = _compile_dump_text(
                tmp,
                "cli-new",
                {
                    **BASE_JAVA_SOURCES,
                    "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
public interface Service extends Marker {
    String VERSION = "1.0";
    default boolean available() { return true; }
}
""",
                },
            )

            common_gradle = repo / "gradle/common-java.gradle.kts"
            common_gradle.parent.mkdir(parents=True, exist_ok=True)
            common_gradle.write_text(
                'rootProject.extra["turboismFrameworkVersion"] = "0.70.20"\n',
                encoding="utf-8",
            )
            java_snap = repo / "sdk/api-contracts/current.txt"
            java_snap.parent.mkdir(parents=True, exist_ok=True)
            java_snap.write_text(base_dump, encoding="utf-8")
            manifest_file = repo / "sdk/api-contracts/retirements.json"
            manifest_file.write_text(
                json.dumps({"schema_version": 1, "entries": []}, indent=2) + "\n",
                encoding="utf-8",
            )
            _git(repo, "add", ".")
            _git(repo, "commit", "-m", "v0.70.20")
            _git(repo, "tag", "v0.70.20")

            # Bump to 1.0.0, update current.txt, and register retirement manifest entry.
            common_gradle.write_text(
                'rootProject.extra["turboismFrameworkVersion"] = "1.0.0"\n',
                encoding="utf-8",
            )
            java_snap.write_text(new_dump, encoding="utf-8")
            manifest_file.write_text(
                json.dumps(
                    {
                        "schema_version": 1,
                        "entries": [
                            {
                                "symbol": "dev.turboism.sdk.Service#compute(Ljava/lang/String;)Ljava/lang/String;",
                                "kind": "method",
                                "remove_in_major": 1,
                                "replacement": "Service#available()",
                                "rationale": "Retired in 1.0.0.",
                            }
                        ],
                    },
                    indent=2,
                )
                + "\n",
                encoding="utf-8",
            )
            current_report = tmp / "current.txt"
            current_report.write_text(new_dump, encoding="utf-8")

            out = io.StringIO()
            err = io.StringIO()
            with redirect_stdout(out), redirect_stderr(err):
                rc = compat_cli_main(
                    [
                        "check",
                        "--repo-root",
                        str(repo),
                        "--java-current",
                        str(current_report),
                        "--java-snapshot",
                        str(java_snap),
                        "--retirements-manifest",
                        str(manifest_file),
                    ]
                )
            self.assertEqual(rc, 0, err.getvalue())

            # Once v1.0.0 is tagged (and becomes latest release tag), the entry is stale and MUST fail.
            _git(repo, "add", ".")
            _git(repo, "commit", "-m", "v1.0.0")
            _git(repo, "tag", "v1.0.0")
            out_stale = io.StringIO()
            err_stale = io.StringIO()
            with redirect_stdout(out_stale), redirect_stderr(err_stale):
                rc_stale = compat_cli_main(
                    [
                        "check",
                        "--repo-root",
                        str(repo),
                        "--java-current",
                        str(current_report),
                        "--java-snapshot",
                        str(java_snap),
                        "--retirements-manifest",
                        str(manifest_file),
                    ]
                )
            self.assertEqual(rc_stale, 1)
            self.assertIn("JAVA_RETIREMENT_ENTRY_STALE", err_stale.getvalue())


BASE_PYTHON_MODULE = """from __future__ import annotations
from dataclasses import dataclass
from typing import Any

PROTOCOL_VERSION: int = 2

def active_context(timeout: float = 5.0, *, strict: bool = False) -> Any:
    return None

def register_handler(name: str, callback: Any, *args: Any, **kwargs: Any) -> bool:
    return True

class SdkObject:
    def invoke(self, name: str, payload: dict[str, Any] | None = None) -> str:
        return ""

    @staticmethod
    def from_id(item_id: str) -> SdkObject:
        return SdkObject()

    @property
    def handle_id(self) -> int:
        return 0

@dataclass(frozen=True)
class Point:
    x: int = 0
    y: int = 0
"""


class PythonSdkCompatibilityTest(unittest.TestCase):
    """Verify Python SDK AST surface extraction and compatibility rules."""

    def setUp(self) -> None:
        self.baseline = extract_python_module_from_source("turboism._runtime", BASE_PYTHON_MODULE)

    def _check(self, updated_source: str):
        current = extract_python_module_from_source("turboism._runtime", updated_source)
        return check_python_compatibility(self.baseline, current)

    def test_additive_and_deprecated_shim_changes_pass(self) -> None:
        updated = """from __future__ import annotations
import warnings
from dataclasses import dataclass
from typing import Any

PROTOCOL_VERSION: int = 2
EXTRA_CONSTANT: str = "ok"

def active_context(
    timeout: float | int = 5.0,
    retry: int = 0,
    *,
    strict: bool = False,
    trace: bool = False,
) -> dict[str, Any]:
    warnings.warn("use active_context_v2", DeprecationWarning, stacklevel=2)
    return {}

def register_handler(name: str, callback: Any = None, *args: Any, **kwargs: Any) -> bool:
    return True

def brand_new_helper(x: int) -> int:
    return x

class SdkObject:
    def invoke(self, name: str, payload: dict[str, Any] | None = None, *, dry_run: bool = False) -> str:
        return ""

    @staticmethod
    def from_id(item_id: str) -> SdkObject:
        return SdkObject()

    @property
    def handle_id(self) -> int:
        return 0

    def extra_method(self) -> None:
        pass

@dataclass(frozen=True)
class Point:
    x: int = 0
    y: int = 0
    z: int = 0
"""
        self.assertEqual(self._check(updated), [])

    def test_removed_function_class_method_field_and_constant_fail(self) -> None:
        updated = """from __future__ import annotations
from dataclasses import dataclass
from typing import Any

def register_handler(name: str, callback: Any, *args: Any, **kwargs: Any) -> bool:
    return True

@dataclass(frozen=True)
class Point:
    x: int = 0
"""
        violations = self._check(updated)
        codes = {v.code for v in violations}
        self.assertIn("PY_CONSTANT_REMOVED", codes)
        self.assertIn("PY_FUNCTION_REMOVED", codes)
        self.assertIn("PY_CLASS_REMOVED", codes)
        self.assertIn("PY_FIELD_REMOVED", codes)

    def test_incompatible_python_signature_changes_fail(self) -> None:
        updated = """from __future__ import annotations
from dataclasses import dataclass
from typing import Any

PROTOCOL_VERSION: str = "2"

async def active_context(timeout: float, *, strict: bool = False, extra_required: int) -> Any:
    return None

def register_handler(renamed: str, callback: Any) -> int:
    return 1

class SdkObject:
    def invoke(self, name: str, payload: dict[str, Any] | None = None) -> int:
        return 0

    @classmethod
    def from_id(cls, item_id: str) -> SdkObject:
        return SdkObject()

    def handle_id(self) -> int:
        return 0

@dataclass(frozen=True)
class Point:
    x: str = ""
    y: int = 0
"""
        violations = self._check(updated)
        codes = {v.code for v in violations}
        self.assertIn("PY_CONSTANT_TYPE_CHANGED", codes)
        self.assertIn("PY_FUNCTION_SIGNATURE_CHANGED", codes)
        self.assertIn("PY_METHOD_SIGNATURE_CHANGED", codes)
        self.assertIn("PY_FIELD_TYPE_CHANGED", codes)

    def test_package_extraction_and_cli_integration(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            pkg.mkdir()
            (pkg / "__init__.py").write_text(
                "from turboism._runtime import active_context\nclass Alpha:\n    def ping(self) -> str:\n        return 'ok'\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "from turboism._runtime import active_context as active_context\nclass Alpha:\n    def ping(self) -> str: ...\n",
                encoding="utf-8",
            )
            (pkg / "_runtime.py").write_text(BASE_PYTHON_MODULE, encoding="utf-8")

            baseline_json = tmp / "python-baseline.json"
            baseline_surface = extract_python_package_surface(pkg)
            baseline_json.write_text(serialize_python_surface(baseline_surface), encoding="utf-8")

            # Passing CLI invocation
            out = io.StringIO()
            err = io.StringIO()
            with redirect_stdout(out), redirect_stderr(err):
                rc = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--python-sdk-dir",
                        str(pkg),
                        "--python-snapshot",
                        str(baseline_json),
                    ]
                )
            self.assertEqual(rc, 0, err.getvalue())
            self.assertIn("passed", out.getvalue())

            # Breaking change: remove Alpha.ping -> CLI must exit non-zero with clear diagnostics
            (pkg / "__init__.py").write_text(
                "from turboism._runtime import active_context\nclass Alpha:\n    pass\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "from turboism._runtime import active_context as active_context\nclass Alpha:\n    pass\n",
                encoding="utf-8",
            )
            out2 = io.StringIO()
            err2 = io.StringIO()
            with redirect_stdout(out2), redirect_stderr(err2):
                rc2 = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--python-sdk-dir",
                        str(pkg),
                        "--python-snapshot",
                        str(baseline_json),
                    ]
                )
            self.assertEqual(rc2, 1)
            self.assertIn("PY_METHOD_REMOVED", err2.getvalue())
            self.assertIn("turboism.Alpha.ping", err2.getvalue())
            self.assertIn("DeprecationWarning", err2.getvalue())

    def test_generic_subtyping_for_generator_returns_and_callbacks(self) -> None:
        base_future = """from __future__ import annotations
from collections.abc import Callable, Iterator
from typing import Any

class SdkFuture:
    def add_done_callback(self, fn: Callable[[SdkFuture], Any]) -> None:
        pass

    def __await__(self) -> Iterator[Any]:
        return iter(())
"""
        generic_future = """from __future__ import annotations
from collections.abc import Callable, Generator
from typing import Any, Generic, TypeVar

_T = TypeVar("_T")

class SdkFuture(Generic[_T]):
    def add_done_callback(self, fn: Callable[[SdkFuture[_T]], Any]) -> None:
        pass

    def __await__(self) -> Generator[Any, None, _T]:
        yield None
        raise StopIteration
"""
        incompatible_future = """from __future__ import annotations
from collections.abc import Callable, Generator
from typing import Any, Generic, TypeVar

_T = TypeVar("_T")

class SdkFuture(Generic[_T]):
    def add_done_callback(self, fn: Callable[[SdkFuture[int]], Any]) -> None:
        pass

    def __await__(self) -> Generator[str, None, None]:
        yield ""
"""
        base_surface = extract_python_module_from_source("turboism._runtime", base_future)
        generic_surface = extract_python_module_from_source("turboism._runtime", generic_future)
        self.assertEqual(check_python_compatibility(base_surface, generic_surface), [])

        typed_base = extract_python_module_from_source(
            "turboism._runtime",
            """from __future__ import annotations
from collections.abc import Callable, Iterator
from typing import Any, Generic, TypeVar

_T = TypeVar("_T")

class SdkFuture(Generic[_T]):
    def add_done_callback(self, fn: Callable[[SdkFuture[_T]], Any]) -> None:
        pass

    def __await__(self) -> Iterator[int]:
        return iter(())
""",
        )
        bad_surface = extract_python_module_from_source("turboism._runtime", incompatible_future)
        violations = check_python_compatibility(typed_base, bad_surface)
        self.assertEqual(len(violations), 2)
        self.assertTrue(all(v.code == "PY_METHOD_SIGNATURE_CHANGED" for v in violations))

    def test_backup_open_stream_return_change_is_strictly_rejected_without_allowlist(self) -> None:
        self.assertFalse(hasattr(sdk_api_compat_python, "_ALLOWED_RETURN_TYPE_MIGRATIONS"))
        base_backup = extract_python_module_from_source(
            "turboism.cubism.backup",
            """from __future__ import annotations

class BackupArtifactHandle:
    def open_stream(self) -> bytes | bytearray | memoryview: ...
    def raw_bytes(self) -> bytes | bytearray | memoryview: ...
""",
        )
        changed_backup = extract_python_module_from_source(
            "turboism.cubism.backup",
            """from __future__ import annotations

class BackupArtifactHandle:
    def open_stream(self) -> SdkInputStream: ...
    def raw_bytes(self) -> bytes | bytearray | memoryview: ...
""",
        )
        violations = check_python_compatibility(base_backup, changed_backup)
        self.assertEqual(len(violations), 1)
        self.assertEqual(violations[0].code, "PY_METHOD_SIGNATURE_CHANGED")
        self.assertEqual(
            violations[0].symbol, "turboism.cubism.backup.BackupArtifactHandle.open_stream"
        )

        # Committed python-current.json already exposes SdkInputStream on BackupArtifactHandle.open_stream.
        snapshot_path = ROOT / "sdk" / "api-contracts" / "python-current.json"
        if snapshot_path.is_file():
            data = json.loads(snapshot_path.read_text(encoding="utf-8"))
            methods = (
                data["modules"]
                .get("turboism.cubism.backup", {})
                .get("classes", {})
                .get("BackupArtifactHandle", {})
                .get("methods", {})
            )
            if "open_stream" in methods:
                self.assertEqual(methods["open_stream"][0]["return_annotation"], "SdkInputStream")

    def test_stale_pyi_stub_cannot_mask_removed_runtime_symbols(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            pkg.mkdir()
            py_base = """from __future__ import annotations
from turboism._runtime import active_context

SDK_VERSION: int = 1

def helper(x: int) -> int:
    return x

class Alpha:
    value: int = 0
    def ping(self) -> str:
        return "ok"

class _Nested__Alpha__Inner(Alpha):
    def inner_ping(self) -> str:
        return "inner"

Alpha.Inner = _Nested__Alpha__Inner
del _Nested__Alpha__Inner

class Beta:
    pass
"""
            pyi_base = """from __future__ import annotations
from turboism._runtime import active_context as active_context

SDK_VERSION: int

def helper(x: int) -> int: ...

class Alpha:
    value: int = ...
    class Inner(Alpha):
        def inner_ping(self) -> str: ...
    def ping(self) -> str: ...

class Beta:
    pass
"""
            (pkg / "__init__.py").write_text(py_base, encoding="utf-8")
            (pkg / "__init__.pyi").write_text(pyi_base, encoding="utf-8")
            (pkg / "_runtime.py").write_text(BASE_PYTHON_MODULE, encoding="utf-8")

            baseline = extract_python_package_surface(pkg)
            self.assertIn("Alpha.Inner", baseline["modules"]["turboism"]["classes"])

            # Drop symbols from __init__.py ONLY while leaving __init__.pyi completely unchanged (stale).
            (pkg / "__init__.py").write_text(
                """from __future__ import annotations

class Alpha:
    pass
""",
                encoding="utf-8",
            )
            current = extract_python_package_surface(pkg)
            violations = check_python_compatibility(baseline, current)
            by_code = {(v.code, v.symbol) for v in violations}
            self.assertIn(("PY_EXPORT_REMOVED", "turboism.active_context"), by_code)
            self.assertIn(("PY_CONSTANT_REMOVED", "turboism.SDK_VERSION"), by_code)
            self.assertIn(("PY_FUNCTION_REMOVED", "turboism.helper"), by_code)
            self.assertIn(("PY_CLASS_REMOVED", "turboism.Beta"), by_code)
            self.assertIn(("PY_CLASS_REMOVED", "turboism.Alpha.Inner"), by_code)
            self.assertIn(("PY_METHOD_REMOVED", "turboism.Alpha.ping"), by_code)
            self.assertIn(("PY_FIELD_REMOVED", "turboism.Alpha.value"), by_code)

    def test_dataclass_field_order_defaults_and_required_fields(self) -> None:
        base_src = """from __future__ import annotations
from dataclasses import dataclass
from typing import ClassVar

@dataclass(frozen=True)
class Vec2:
    x: int
    y: int = 0

class PlainConfig:
    first: int = 1
    second: int = 2

class Color:
    RED = "red"
    GREEN = "green"
"""
        baseline = extract_python_module_from_source("turboism.geom", base_src)

        # Compatible: append optional dataclass field, add ClassVar, reorder non-dataclass/enum fields.
        compatible_src = """from __future__ import annotations
from dataclasses import dataclass
from typing import ClassVar

@dataclass(frozen=True)
class Vec2:
    VERSION: ClassVar[int]
    x: int
    y: int = 0
    z: int = 0

class PlainConfig:
    second: int = 2
    first: int = 1
    third: int

class Color:
    GREEN = "green"
    RED = "red"
    BLUE = "blue"
"""
        compatible_current = extract_python_module_from_source("turboism.geom", compatible_src)
        self.assertEqual(check_python_compatibility(baseline, compatible_current), [])

        # Breaking 1: reorder positional dataclass fields.
        reordered_src = """from __future__ import annotations
from dataclasses import dataclass

@dataclass(frozen=True)
class Vec2:
    y: int = 0
    x: int = 0

class PlainConfig:
    first: int = 1
    second: int = 2

class Color:
    RED = "red"
    GREEN = "green"
"""
        reordered_violations = check_python_compatibility(
            baseline,
            extract_python_module_from_source("turboism.geom", reordered_src),
        )
        reordered_codes = {(v.code, v.symbol) for v in reordered_violations}
        self.assertIn(("PY_DATACLASS_FIELD_REORDERED", "turboism.geom.Vec2.x"), reordered_codes)
        self.assertIn(("PY_DATACLASS_FIELD_REORDERED", "turboism.geom.Vec2.y"), reordered_codes)
        self.assertTrue(all(v.remediation for v in reordered_violations))

        # Breaking 2: drop default value and add new required field without default.
        defaults_broken_src = """from __future__ import annotations
from dataclasses import dataclass

@dataclass(frozen=True)
class Vec2:
    x: int
    y: int
    z: int

class PlainConfig:
    first: int = 1
    second: int = 2

class Color:
    RED = "red"
    GREEN = "green"
"""
        default_violations = check_python_compatibility(
            baseline,
            extract_python_module_from_source("turboism.geom", defaults_broken_src),
        )
        default_codes = {(v.code, v.symbol) for v in default_violations}
        self.assertIn(
            ("PY_DATACLASS_FIELD_DEFAULT_REMOVED", "turboism.geom.Vec2.y"),
            default_codes,
        )
        self.assertIn(("PY_DATACLASS_REQUIRED_FIELD_ADDED", "turboism.geom.Vec2.z"), default_codes)
        self.assertTrue(all(v.remediation for v in default_violations))

    def test_non_dataclass_to_dataclass_init_synthesis_scope(self) -> None:
        base_zero_arg = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations

class Req:
    def __init__(self) -> None: ...
""",
        )

        # Compatible: plain @dataclass with all-defaulted fields + field(init=False) excluded from __init__.
        compat_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import dataclass, field

@dataclass(frozen=True)
class Req:
    mode: str = "a"
    derived: int = field(init=False, default=0)
""",
        )
        self.assertEqual(check_python_compatibility(base_zero_arg, compat_dc), [])

        # Breaking: @dataclass(init=False) does not synthesize __init__.
        init_false_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import dataclass

@dataclass(frozen=True, init=False)
class Req:
    mode: str = "a"
""",
        )
        init_false_codes = {
            (v.code, v.symbol) for v in check_python_compatibility(base_zero_arg, init_false_dc)
        }
        self.assertIn(("PY_METHOD_REMOVED", "turboism.cmd.Req.__init__"), init_false_codes)

        # Breaking: InitVar skips synthesis (fail-closed).
        initvar_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import InitVar, dataclass

@dataclass(frozen=True)
class Req:
    token: InitVar[str]
""",
        )
        initvar_codes = {
            (v.code, v.symbol) for v in check_python_compatibility(base_zero_arg, initvar_dc)
        }
        self.assertIn(("PY_METHOD_REMOVED", "turboism.cmd.Req.__init__"), initvar_codes)

        # Breaking: positional param in old __init__ becomes kw_only via @dataclass(kw_only=True) or KW_ONLY.
        base_one_arg = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations

class Req:
    def __init__(self, mode: str = "a") -> None: ...
""",
        )
        kw_only_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import dataclass

@dataclass(frozen=True, kw_only=True)
class Req:
    mode: str = "a"
""",
        )
        kw_only_codes = {
            (v.code, v.symbol) for v in check_python_compatibility(base_one_arg, kw_only_dc)
        }
        self.assertIn(
            ("PY_METHOD_SIGNATURE_CHANGED", "turboism.cmd.Req.__init__"),
            kw_only_codes,
        )

        kw_sentinel_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import KW_ONLY, dataclass

@dataclass(frozen=True)
class Req:
    _: KW_ONLY
    mode: str = "a"
""",
        )
        kw_sentinel_codes = {
            (v.code, v.symbol) for v in check_python_compatibility(base_one_arg, kw_sentinel_dc)
        }
        self.assertIn(
            ("PY_METHOD_SIGNATURE_CHANGED", "turboism.cmd.Req.__init__"),
            kw_sentinel_codes,
        )

    def test_verify_python_current_cli_passes_and_detects_drift(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            pkg.mkdir()
            (pkg / "__init__.py").write_text(
                "class Alpha:\n    def ping(self) -> str:\n        return 'ok'\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "class Alpha:\n    def ping(self) -> str: ...\n",
                encoding="utf-8",
            )
            snapshot = tmp / "python-current.json"

            # Missing snapshot fails with update instructions.
            out_missing = io.StringIO()
            err_missing = io.StringIO()
            with redirect_stdout(out_missing), redirect_stderr(err_missing):
                rc_missing = compat_cli_main(
                    [
                        "verify-python-current",
                        "--python-sdk-dir",
                        str(pkg),
                        "--current",
                        str(snapshot),
                    ]
                )
            self.assertEqual(rc_missing, 1)
            self.assertIn("updatePythonSdkApiCurrent", err_missing.getvalue())

            # Dump snapshot, then verify exact match exits 0.
            with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                rc_dump = compat_cli_main(
                    [
                        "dump-python",
                        "--python-sdk-dir",
                        str(pkg),
                        "--output",
                        str(snapshot),
                    ]
                )
            self.assertEqual(rc_dump, 0)

            out_ok = io.StringIO()
            err_ok = io.StringIO()
            with redirect_stdout(out_ok), redirect_stderr(err_ok):
                rc_ok = compat_cli_main(
                    [
                        "verify-python-current",
                        "--python-sdk-dir",
                        str(pkg),
                        "--current",
                        str(snapshot),
                    ]
                )
            self.assertEqual(rc_ok, 0, err_ok.getvalue())
            self.assertIn("matches", out_ok.getvalue())

            # Add a compatible method without refreshing snapshot -> verify-python-current must fail with diff.
            (pkg / "__init__.py").write_text(
                "class Alpha:\n    def ping(self) -> str:\n        return 'ok'\n    def pong(self) -> str:\n        return 'ok'\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "class Alpha:\n    def ping(self) -> str: ...\n    def pong(self) -> str: ...\n",
                encoding="utf-8",
            )
            out_drift = io.StringIO()
            err_drift = io.StringIO()
            with redirect_stdout(out_drift), redirect_stderr(err_drift):
                rc_drift = compat_cli_main(
                    [
                        "verify-python-current",
                        "--python-sdk-dir",
                        str(pkg),
                        "--current",
                        str(snapshot),
                    ]
                )
            self.assertEqual(rc_drift, 1)
            self.assertIn("differs", err_drift.getvalue())
            self.assertIn("pong", err_drift.getvalue())
            self.assertIn("./gradlew updatePythonSdkApiCurrent", err_drift.getvalue())

    def test_committed_python_snapshot_has_valid_schema(self) -> None:
        snapshot_path = ROOT / "sdk" / "api-contracts" / "python-current.json"
        if snapshot_path.is_file():
            data = json.loads(snapshot_path.read_text(encoding="utf-8"))
            self.assertEqual(data["format"], "turboism.python-sdk-api-surface")
            self.assertEqual(data["schemaVersion"], 3)
            self.assertIn("turboism", data["modules"])
            self.assertIn("turboism._runtime", data["modules"])
            self.assertIn("turboism.plugin_cli", data["modules"])
            self.assertNotIn("turboism._plugin_cli_data", data["modules"])
            self.assertNotIn("turboism._dispatch_table", data["modules"])
            cli_mod = data["modules"]["turboism.plugin_cli"]
            self.assertEqual(cli_mod["exports"], ["main"])
            self.assertEqual(list(cli_mod["functions"].keys()), ["main"])
            self.assertEqual(cli_mod["classes"], {})
            self.assertEqual(cli_mod["constants"], {})
            self.assertIn(
                "value", data["modules"]["turboism._runtime"]["constants"]["PROTOCOL_VERSION"]
            )
            # Every @dataclass in the committed v3 snapshot records dataclass_options.
            dc_classes = [
                cls
                for mod in data["modules"].values()
                for cls in mod["classes"].values()
                if cls.get("is_dataclass")
            ]
            self.assertGreater(len(dc_classes), 900)
            self.assertTrue(all("dataclass_options" in cls for cls in dc_classes))

    def test_plugin_cli_explicit_all_narrows_surface_and_allows_legacy_transition(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            pkg.mkdir(parents=True)
            (pkg / "__init__.py").write_text("API_VERSION = 1\n", encoding="utf-8")
            for empty_sub in (
                "_plugin_cli_manifest_fields.py",
                "_plugin_cli_manifest.py",
                "_plugin_cli_ast_scan.py",
                "_plugin_cli_ast_audit.py",
                "_plugin_cli_validate.py",
                "_plugin_cli_package.py",
                "_plugin_cli_scaffold.py",
            ):
                (pkg / empty_sub).write_text("", encoding="utf-8")
            (pkg / "_plugin_cli_contracts.py").write_text(
                """MANIFEST_FILE = "plugin.json"
MAX_PERMISSIONS = 100

class ValidationIssue:
    message: str
""",
                encoding="utf-8",
            )
            (pkg / "_plugin_cli_commands.py").write_text(
                """def helper_internal() -> None:
    pass

def main(argv: list[str] | None = None) -> int:
    return 0
""",
                encoding="utf-8",
            )
            # Legacy plugin_cli.py without __all__ leaks all _plugin_cli_*.py symbols.
            (pkg / "plugin_cli.py").write_text(
                '_SUBMODULES = ("_plugin_cli_contracts", "_plugin_cli_commands")\n',
                encoding="utf-8",
            )
            legacy_surface = extract_python_package_surface(pkg)
            legacy_cli = legacy_surface["modules"]["turboism.plugin_cli"]
            self.assertIn("ValidationIssue", legacy_cli["classes"])
            self.assertIn("MANIFEST_FILE", legacy_cli["constants"])
            self.assertIn("helper_internal", legacy_cli["functions"])
            self.assertIn("main", legacy_cli["functions"])

            # Declaring plain-assignment __all__ = ("main",) narrows surface strictly to main.
            (pkg / "plugin_cli.py").write_text(
                '__all__ = ("main",)\n_SUBMODULES = ("_plugin_cli_contracts", "_plugin_cli_commands")\n',
                encoding="utf-8",
            )
            narrowed_surface = extract_python_package_surface(pkg)
            narrowed_cli = narrowed_surface["modules"]["turboism.plugin_cli"]
            self.assertEqual(narrowed_cli["exports"], ["main"])
            self.assertEqual(list(narrowed_cli["functions"].keys()), ["main"])
            self.assertEqual(narrowed_cli["classes"], {})
            self.assertEqual(narrowed_cli["constants"], {})

            # One-time narrowing from legacy leaked baseline to {"main"} is permitted.
            self.assertEqual(check_python_compatibility(legacy_surface, narrowed_surface), [])

            # Breaking main()'s signature during narrowing MUST still be rejected.
            (pkg / "_plugin_cli_commands.py").write_text(
                """def helper_internal() -> None:
    pass

def main(argv: list[str]) -> int:
    return 0
""",
                encoding="utf-8",
            )
            broken_main_surface = extract_python_package_surface(pkg)
            broken_violations = check_python_compatibility(legacy_surface, broken_main_surface)
            self.assertIn(
                ("PY_FUNCTION_SIGNATURE_CHANGED", "turboism.plugin_cli.main"),
                {(v.code, v.symbol) for v in broken_violations},
            )

            # Future non-legacy public additions to plugin_cli.py MUST NOT be silently removable.
            (pkg / "_plugin_cli_commands.py").write_text(
                """def main(argv: list[str] | None = None) -> int:
    return 0

def extra_public() -> int:
    return 1
""",
                encoding="utf-8",
            )
            (pkg / "plugin_cli.py").write_text(
                '__all__ = ("main", "extra_public")\n_SUBMODULES = ("_plugin_cli_contracts", "_plugin_cli_commands")\n',
                encoding="utf-8",
            )
            expanded_surface = extract_python_package_surface(pkg)
            regressed_violations = check_python_compatibility(expanded_surface, narrowed_surface)
            self.assertIn(
                ("PY_FUNCTION_REMOVED", "turboism.plugin_cli.extra_public"),
                {(v.code, v.symbol) for v in regressed_violations},
            )

    def test_synthetic_param_name_upgrade_allowed_but_semantic_renames_rejected(
        self,
    ) -> None:
        synthetic_base = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, arg_0: str, arg_1: int) -> str: ...
""",
        )
        semantic_upgraded = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, model_id: str, max_depth: int) -> str: ...
""",
        )
        # One-way migration from synthetic arg_N -> semantic name is allowed.
        self.assertEqual(check_python_compatibility(synthetic_base, semantic_upgraded), [])

        # Semantic -> different semantic rename MUST be rejected.
        semantic_renamed = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, target_id: str, max_depth: int) -> str: ...
""",
        )
        v_sem = check_python_compatibility(semantic_upgraded, semantic_renamed)
        self.assertEqual(len(v_sem), 1)
        self.assertEqual(v_sem[0].code, "PY_METHOD_SIGNATURE_CHANGED")
        self.assertIn("model_id", v_sem[0].message)
        self.assertIn("target_id", v_sem[0].message)

        # Semantic -> synthetic arg_N revert MUST be rejected.
        v_revert = check_python_compatibility(semantic_upgraded, synthetic_base)
        self.assertEqual(len(v_revert), 1)
        self.assertEqual(v_revert[0].code, "PY_METHOD_SIGNATURE_CHANGED")

        # Synthetic arg_0 -> different synthetic arg_1 MUST be rejected.
        synthetic_shifted = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, arg_1: str, arg_2: int) -> str: ...
""",
        )
        v_shift = check_python_compatibility(synthetic_base, synthetic_shifted)
        self.assertEqual(len(v_shift), 1)
        self.assertEqual(v_shift[0].code, "PY_METHOD_SIGNATURE_CHANGED")

        # Synthetic -> semantic with incompatible type change MUST still be rejected.
        bad_type_upgrade = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, model_id: int, max_depth: int) -> str: ...
""",
        )
        v_type = check_python_compatibility(synthetic_base, bad_type_upgrade)
        self.assertEqual(len(v_type), 1)
        self.assertEqual(v_type[0].code, "PY_METHOD_SIGNATURE_CHANGED")

    def test_multi_tag_python_baseline_backtracking_and_zero_sha_handling(self) -> None:
        def _git(cwd: Path, *args: str) -> str:
            res = subprocess.run(
                ["git", *args],
                cwd=cwd,
                check=True,
                capture_output=True,
                text=True,
            )
            return res.stdout.strip()

        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            repo = tmp / "repo"
            repo.mkdir()
            _git(repo, "init")
            _git(repo, "config", "user.email", "test@turboism.dev")
            _git(repo, "config", "user.name", "Test")

            runtime_file = repo / "scripts/python_sdk_template/_runtime.py"
            runtime_file.parent.mkdir(parents=True, exist_ok=True)
            runtime_file.write_text(BASE_PYTHON_MODULE, encoding="utf-8")

            # Commit 1: stable v0.70.16 (no python-current.json)
            _git(repo, "add", ".")
            _git(repo, "commit", "-m", "v0.70.16")
            _git(repo, "tag", "v0.70.16")

            # Build a generated package with 2 modules (turboism + turboism._runtime)
            pkg = tmp / "generated" / "turboism"
            pkg.mkdir(parents=True)
            (pkg / "__init__.py").write_text(
                "class GeneratedWidget:\n    def render(self) -> str:\n        return 'ok'\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "class GeneratedWidget:\n    def render(self) -> str: ...\n",
                encoding="utf-8",
            )
            (pkg / "_runtime.py").write_text(BASE_PYTHON_MODULE, encoding="utf-8")
            full_surface = extract_python_package_surface(pkg)

            # Commit 2: v0.70.17-beta.1 HAS full python-current.json
            py_snap = repo / "sdk/api-contracts/python-current.json"
            py_snap.parent.mkdir(parents=True, exist_ok=True)
            py_snap.write_text(serialize_python_surface(full_surface), encoding="utf-8")
            _git(repo, "add", ".")
            _git(repo, "commit", "-m", "v0.70.17-beta.1")
            _git(repo, "tag", "v0.70.17-beta.1")

            # Commit 3: v0.70.18-beta.1 removes python-current.json (simulating tag without snapshot)
            py_snap.unlink()
            _git(repo, "add", "-A")
            _git(repo, "commit", "-m", "v0.70.18-beta.1")
            _git(repo, "tag", "v0.70.18-beta.1")

            # Passing check with all-zero base-ref: must backtrack to v0.70.17-beta.1 full snapshot and log module/class counts
            out = io.StringIO()
            err = io.StringIO()
            with redirect_stdout(out), redirect_stderr(err):
                rc = compat_cli_main(
                    [
                        "check",
                        "--repo-root",
                        str(repo),
                        "--python-sdk-dir",
                        str(pkg),
                        "--base-ref",
                        "0" * 40,
                    ]
                )
            self.assertEqual(rc, 0, err.getvalue())
            stdout_text = out.getvalue()
            self.assertIn("v0.70.16", stdout_text)
            self.assertIn("v0.70.17-beta.1 (sdk/api-contracts/python-current.json)", stdout_text)
            self.assertIn("[2 modules, 3 classes]", stdout_text)

            # Breaking change in generated module (outside _runtime.py) MUST be caught via backtracked v0.70.17-beta.1
            (pkg / "__init__.py").write_text("class GeneratedWidget:\n    pass\n", encoding="utf-8")
            (pkg / "__init__.pyi").write_text(
                "class GeneratedWidget:\n    pass\n", encoding="utf-8"
            )
            out_fail = io.StringIO()
            err_fail = io.StringIO()
            with redirect_stdout(out_fail), redirect_stderr(err_fail):
                rc_fail = compat_cli_main(
                    [
                        "check",
                        "--repo-root",
                        str(repo),
                        "--python-sdk-dir",
                        str(pkg),
                        "--base-ref",
                        "0" * 40,
                    ]
                )
            self.assertEqual(rc_fail, 1)
            self.assertIn("PY_METHOD_REMOVED", err_fail.getvalue())
            self.assertIn("turboism.GeneratedWidget.render", err_fail.getvalue())

    def test_python_deprecation_extraction_governance_and_v1_backward_compat(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)

            def _build_pkg(name: str, py_src: str, pyi_src: str) -> dict:
                pkg = tmp / name / "turboism"
                (pkg / "demo").mkdir(parents=True)
                (pkg / "__init__.py").write_text("", encoding="utf-8")
                (pkg / "demo" / "__init__.py").write_text(py_src, encoding="utf-8")
                (pkg / "demo" / "__init__.pyi").write_text(pyi_src, encoding="utf-8")
                return extract_python_package_surface(pkg)

            base_py = """from __future__ import annotations
from enum import Enum
from typing import Any

class Color(Enum):
    RED = "RED"
    OLD_BLUE = "OLD_BLUE"

class Service:
    MAX_ITEMS: int = 10
    def run(self, x: Any) -> str:
        return ""
"""
            base_pyi = """from __future__ import annotations
from enum import Enum
from typing import overload

class Color(Enum):
    RED = ...
    OLD_BLUE = ...

class Service:
    MAX_ITEMS: int
    @overload
    def run(self, x: int) -> str: ...
    @overload
    def run(self, x: str) -> str: ...
"""
            base_surface = _build_pkg("base", base_py, base_pyi)
            self.assertEqual(base_surface["schemaVersion"], 3)

            # 1. Missing since and invalid since must fail.
            bad_since_py = """from __future__ import annotations
from enum import Enum
from typing import Any
from ._runtime import _SdkDeprecatedConstant, _warn_deprecated

class Color(Enum):
    RED = "RED"
    OLD_BLUE = "OLD_BLUE"
Color.OLD_BLUE = _SdkDeprecatedConstant(Color.OLD_BLUE, "Color.OLD_BLUE", since="")

class Service:
    MAX_ITEMS: int = _SdkDeprecatedConstant(10, "Service.MAX_ITEMS", since="v0.70")
    def run(self, x: Any) -> str:
        _warn_deprecated("Service.run", since="")
        return ""
"""
            bad_since_pyi = """from __future__ import annotations
import sys
from enum import Enum
from typing import overload
if sys.version_info >= (3, 13):
    from warnings import deprecated
else:
    from typing_extensions import deprecated

class Color(Enum):
    RED = ...
    OLD_BLUE = ...

class Service:
    MAX_ITEMS: int
    @deprecated("Service.run is deprecated.")
    @overload
    def run(self, x: int) -> str: ...
    @overload
    def run(self, x: str) -> str: ...
"""
            bad_surface = _build_pkg("bad-since", bad_since_py, bad_since_pyi)
            bad_violations = check_python_compatibility(
                base_surface, bad_surface, current_version="0.70.20"
            )
            bad_pairs = {(v.code, v.symbol) for v in bad_violations}
            self.assertIn(
                ("PY_DEPRECATED_MISSING_SINCE", "turboism.demo.Color.OLD_BLUE"), bad_pairs
            )
            self.assertIn(
                ("PY_DEPRECATED_INVALID_SINCE", "turboism.demo.Service.MAX_ITEMS"), bad_pairs
            )
            self.assertIn(
                ("PY_DEPRECATED_MISSING_SINCE", "turboism.demo.Service.run[overload#0]"), bad_pairs
            )

            # 2. Direct active -> for_removal=True must fail with PY_PREMATURE_FOR_REMOVAL.
            direct_rm_py = """from __future__ import annotations
from enum import Enum
from typing import Any
from ._runtime import _SdkDeprecatedConstant, _warn_deprecated_overload

class Color(Enum):
    RED = "RED"
    OLD_BLUE = "OLD_BLUE"
Color.OLD_BLUE = _SdkDeprecatedConstant(Color.OLD_BLUE, "Color.OLD_BLUE", since="0.70.20", for_removal=True)

class Service:
    MAX_ITEMS: int = 10
    def run(self, x: Any) -> str:
        _warn_deprecated_overload("Service.run", (x,), (("int",),), since="0.70.20", for_removal=True)
        return ""
"""
            direct_rm_pyi = """from __future__ import annotations
import sys
from enum import Enum
from typing import overload
if sys.version_info >= (3, 13):
    from warnings import deprecated
else:
    from typing_extensions import deprecated

class Color(Enum):
    RED = ...
    OLD_BLUE = ...

class Service:
    MAX_ITEMS: int
    @deprecated("Service.run is deprecated since 0.70.20 and is scheduled for removal.")
    @overload
    def run(self, x: int) -> str: ...
    @overload
    def run(self, x: str) -> str: ...
"""
            direct_rm_surface = _build_pkg("direct-rm", direct_rm_py, direct_rm_pyi)
            v_direct = check_python_compatibility(
                base_surface, direct_rm_surface, current_version="0.70.20"
            )
            self.assertIn(
                ("PY_PREMATURE_FOR_REMOVAL", "turboism.demo.Color.OLD_BLUE"),
                {(v.code, v.symbol) for v in v_direct},
            )
            self.assertIn(
                ("PY_PREMATURE_FOR_REMOVAL", "turboism.demo.Service.run[overload#0]"),
                {(v.code, v.symbol) for v in v_direct},
            )

            # 3. Soft deprecation in 0.70.19 -> for_removal in 0.70.20 fails; in 0.71.0 passes.
            soft_dep_py = """from __future__ import annotations
from enum import Enum
from typing import Any
from ._runtime import _SdkDeprecatedConstant

class Color(Enum):
    RED = "RED"
    OLD_BLUE = "OLD_BLUE"
Color.OLD_BLUE = _SdkDeprecatedConstant(Color.OLD_BLUE, "Color.OLD_BLUE", since="0.70.19")

class Service:
    MAX_ITEMS: int = 10
    def run(self, x: Any) -> str:
        return ""
"""
            soft_surface = _build_pkg("soft-dep", soft_dep_py, base_pyi)
            promoted_py = soft_dep_py.replace(
                'since="0.70.19")', 'since="0.70.19", for_removal=True)'
            )
            promoted_surface = _build_pkg("promoted", promoted_py, base_pyi)

            v_same_minor = check_python_compatibility(
                soft_surface, promoted_surface, current_version="0.70.20"
            )
            self.assertEqual([v.code for v in v_same_minor], ["PY_PREMATURE_FOR_REMOVAL"])

            v_next_minor = check_python_compatibility(
                soft_surface, promoted_surface, current_version="0.71.0"
            )
            self.assertEqual(v_next_minor, [])

            # 4. Backward compatibility with schemaVersion=1 baseline skips premature-for-removal transition errors.
            v1_baseline = json.loads(serialize_python_surface(base_surface))
            v1_baseline["schemaVersion"] = 1
            v_v1 = check_python_compatibility(
                v1_baseline, direct_rm_surface, current_version="0.70.20"
            )
            self.assertEqual(v_v1, [])

    def test_bounded_typevar_generalization_is_backward_compatible(self) -> None:
        old_src = (
            "from typing import Callable\n"
            "class EventBus:\n"
            "    class TurboismEvent:\n"
            "        pass\n"
            "    def subscribe(self, type: type[EventBus.TurboismEvent] | str, "
            "listener: Callable[[EventBus.TurboismEvent], None]) -> None: ...\n"
        )
        new_compatible_src = (
            "from typing import Callable, TypeVar\n"
            '_E = TypeVar("_E", bound="EventBus.TurboismEvent")\n'
            "class EventBus:\n"
            "    class TurboismEvent:\n"
            "        pass\n"
            "    def subscribe(self, type: type[_E] | str, "
            "listener: Callable[[_E], None]) -> None: ...\n"
        )
        new_incompatible_src = (
            "from typing import Callable, TypeVar\n"
            '_E = TypeVar("_E", bound="int")\n'
            "class EventBus:\n"
            "    class TurboismEvent:\n"
            "        pass\n"
            "    def subscribe(self, type: type[_E] | str, "
            "listener: Callable[[_E], None]) -> None: ...\n"
        )
        old_surface = extract_python_module_from_source("turboism.event", old_src)
        compat_surface = extract_python_module_from_source("turboism.event", new_compatible_src)
        incompat_surface = extract_python_module_from_source("turboism.event", new_incompatible_src)

        self.assertEqual(check_python_compatibility(old_surface, compat_surface), [])
        violations = check_python_compatibility(old_surface, incompat_surface)
        self.assertEqual(len(violations), 1)
        self.assertEqual(violations[0].code, "PY_METHOD_SIGNATURE_CHANGED")

    def test_public_module_discovery_includes_plugin_cli_and_excludes_private_modules(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            (pkg / "sub").mkdir(parents=True)
            (pkg / "__init__.py").write_text("API_VERSION = 1\n", encoding="utf-8")
            (pkg / "_runtime.py").write_text("PROTOCOL_VERSION = 2\n", encoding="utf-8")
            (pkg / "plugin_cli.py").write_text(
                """MANIFEST_FILE = "plugin.json"

class ValidationIssue:
    message: str

def main(argv: list[str] | None = None) -> int:
    return 0
""",
                encoding="utf-8",
            )
            (pkg / "_plugin_cli_data.py").write_text("INTERNAL_SECRET = 42\n", encoding="utf-8")
            (pkg / "_dispatch_table.py").write_text("TABLE = {}\n", encoding="utf-8")
            (pkg / "sub" / "__init__.py").write_text("", encoding="utf-8")
            (pkg / "sub" / "helper.py").write_text(
                "def assist() -> None:\n    pass\n", encoding="utf-8"
            )
            (pkg / "sub" / "_internal.py").write_text(
                "def hidden() -> None:\n    pass\n", encoding="utf-8"
            )

            base_surface = extract_python_package_surface(pkg)
            self.assertIn("turboism.plugin_cli", base_surface["modules"])
            self.assertIn("turboism.sub.helper", base_surface["modules"])
            self.assertIn("turboism._runtime", base_surface["modules"])
            self.assertNotIn("turboism._plugin_cli_data", base_surface["modules"])
            self.assertNotIn("turboism._dispatch_table", base_surface["modules"])
            self.assertNotIn("turboism.sub._internal", base_surface["modules"])

            # Emptying plugin_cli.py MUST trigger breaking removal violations.
            (pkg / "plugin_cli.py").write_text("", encoding="utf-8")
            emptied_surface = extract_python_package_surface(pkg)
            violations = check_python_compatibility(base_surface, emptied_surface)
            codes = {(v.code, v.symbol) for v in violations}
            self.assertIn(("PY_CONSTANT_REMOVED", "turboism.plugin_cli.MANIFEST_FILE"), codes)
            self.assertIn(("PY_CLASS_REMOVED", "turboism.plugin_cli.ValidationIssue"), codes)
            self.assertIn(("PY_FUNCTION_REMOVED", "turboism.plugin_cli.main"), codes)

    def test_constant_and_enum_literal_value_changes_detected_with_v1_v2_compat(self) -> None:
        base_src = """from __future__ import annotations
from enum import Enum

MANIFEST_FILE: str = "plugin.json"
PROTOCOL_VERSION = 2
NEGATIVE_OFFSET = -1
MAX_FRAME_BYTES = 16 * 1024 * 1024
ZIP_TS = (1980, 1, 1)
FLAG_ENABLED = True
OPTIONAL_MARKER = None

class Color(Enum):
    RED = "red"
    GREEN = 2

class AppearanceBase(SdkEnum):
    NATIVE: Any
    LIGHT: Any

AppearanceBase.NATIVE = AppearanceBase("dev.turboism.sdk.AppearanceBase", "NATIVE")
AppearanceBase.LIGHT = AppearanceBase("dev.turboism.sdk.AppearanceBase", "LIGHT")

class Outer:
    class Mode(SdkEnum):
        FAST: Any
    Mode.FAST = Mode("dev.turboism.sdk.Outer$Mode", "FAST")

class _Nested__Outer__Hidden(SdkEnum):
    ONLY: Any

_Nested__Outer__Hidden.ONLY = _Nested__Outer__Hidden("dev.turboism.sdk.Outer$Hidden", "ONLY")
Outer.Hidden = _Nested__Outer__Hidden
"""
        mutated_src = """from __future__ import annotations
from enum import Enum

MANIFEST_FILE: str = "manifest.json"
PROTOCOL_VERSION = True
NEGATIVE_OFFSET = -2
MAX_FRAME_BYTES = 8 * 1024 * 1024
ZIP_TS = (1981, 1, 1)
FLAG_ENABLED = False
OPTIONAL_MARKER = "set"

class Color(Enum):
    RED = "crimson"
    GREEN = 3

class AppearanceBase(SdkEnum):
    NATIVE: Any
    LIGHT: Any

AppearanceBase.NATIVE = AppearanceBase("dev.turboism.sdk.AppearanceBase", "DEFAULT")
AppearanceBase.LIGHT = AppearanceBase("dev.turboism.sdk.AppearanceBase", "LIGHT")

class Outer:
    class Mode(SdkEnum):
        FAST: Any
    Mode.FAST = Mode("dev.turboism.sdk.Outer$Mode", "TURBO")

class _Nested__Outer__Hidden(SdkEnum):
    ONLY: Any

_Nested__Outer__Hidden.ONLY = _Nested__Outer__Hidden("dev.turboism.sdk.Outer$Hidden", "CHANGED")
Outer.Hidden = _Nested__Outer__Hidden
"""
        base = extract_python_module_from_source("turboism.demo", base_src)
        mutated = extract_python_module_from_source("turboism.demo", mutated_src)

        self.assertEqual(base["schemaVersion"], 3)
        self.assertEqual(
            base["modules"]["turboism.demo"]["constants"]["MAX_FRAME_BYTES"]["value"],
            16 * 1024 * 1024,
        )
        self.assertEqual(
            base["modules"]["turboism.demo"]["constants"]["ZIP_TS"]["value"],
            [1980, 1, 1],
        )
        self.assertEqual(
            base["modules"]["turboism.demo"]["classes"]["Outer.Hidden"]["fields"]["ONLY"]["value"],
            ["dev.turboism.sdk.Outer$Hidden", "ONLY"],
        )

        violations = check_python_compatibility(base, mutated)
        codes = {(v.code, v.symbol) for v in violations}
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.MANIFEST_FILE"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.NEGATIVE_OFFSET"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.MAX_FRAME_BYTES"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.ZIP_TS"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.FLAG_ENABLED"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.OPTIONAL_MARKER"), codes)

        # Audited python_constant_exceptions must pin the exact value transition (from -> to
        # or from -> to_non_literal) so later un-audited changes (e.g. 100 -> 500) still fail.
        const_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_constant_exceptions": [
                    {
                        "symbol": "turboism.demo.PROTOCOL_VERSION",
                        "from": 2,
                        "to": True,
                        "rationale": "Audited constant update 2 -> True.",
                    }
                ],
            }
        )
        self.assertEqual(validate_python_compat_policy(const_policy, mutated), [])
        policy_violations = check_python_compatibility(base, mutated, compat_policy=const_policy)
        policy_codes = {(v.code, v.symbol) for v in policy_violations}
        self.assertNotIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"), policy_codes
        )
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.MANIFEST_FILE"), policy_codes)

        # Negative test: changing the constant to an un-audited value (e.g. 500) must NOT be
        # suppressed by the 2 -> True exception entry and must fail both compat and policy validation.
        further_mutated_src = mutated_src.replace(
            "PROTOCOL_VERSION = True", "PROTOCOL_VERSION = 500"
        )
        further_mutated = extract_python_module_from_source("turboism.demo", further_mutated_src)
        further_policy_violations = validate_python_compat_policy(const_policy, further_mutated)
        self.assertEqual(
            {(v.code, v.symbol) for v in further_policy_violations},
            {("PY_COMPAT_POLICY_INVALID", "turboism.demo.PROTOCOL_VERSION")},
        )
        further_compat_violations = check_python_compatibility(
            base, further_mutated, compat_policy=const_policy
        )
        self.assertIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"),
            {(v.code, v.symbol) for v in further_compat_violations},
        )

        # Negative test: wrong baseline 'from' value must NOT suppress PY_CONSTANT_VALUE_CHANGED.
        wrong_from_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_constant_exceptions": [
                    {
                        "symbol": "turboism.demo.PROTOCOL_VERSION",
                        "from": 99,
                        "to": True,
                        "rationale": "Wrong baseline value.",
                    }
                ],
            }
        )
        wrong_from_violations = check_python_compatibility(
            base, mutated, compat_policy=wrong_from_policy
        )
        self.assertIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"),
            {(v.code, v.symbol) for v in wrong_from_violations},
        )

        # Non-literal transition (e.g. hardcoded 64 -> contract-driven non-literal) passes only when
        # current is non-literal and baseline matches 'from'; later change back to literal 500 fails.
        non_literal_src = mutated_src.replace(
            "PROTOCOL_VERSION = True", "_PROTO = 100\nPROTOCOL_VERSION: int = _PROTO"
        )
        non_literal_surface = extract_python_module_from_source("turboism.demo", non_literal_src)
        non_literal_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_constant_exceptions": [
                    {
                        "symbol": "turboism.demo.PROTOCOL_VERSION",
                        "from": 2,
                        "to_non_literal": True,
                        "rationale": "Transition from hardcoded literal to contract-driven value.",
                    }
                ],
            }
        )
        self.assertEqual(validate_python_compat_policy(non_literal_policy, non_literal_surface), [])
        non_literal_violations = check_python_compatibility(
            base, non_literal_surface, compat_policy=non_literal_policy
        )
        self.assertNotIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"),
            {(v.code, v.symbol) for v in non_literal_violations},
        )
        # If constant later becomes literal 500, to_non_literal exception rejects it.
        self.assertEqual(
            {
                (v.code, v.symbol)
                for v in validate_python_compat_policy(non_literal_policy, further_mutated)
            },
            {("PY_COMPAT_POLICY_INVALID", "turboism.demo.PROTOCOL_VERSION")},
        )
        self.assertIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"),
            {
                (v.code, v.symbol)
                for v in check_python_compatibility(
                    base, further_mutated, compat_policy=non_literal_policy
                )
            },
        )

        # Schema validation rejects missing 'from', missing 'to'/'to_non_literal', both set, or no-op.
        for bad_entry in (
            {"symbol": "turboism.demo.PROTOCOL_VERSION", "to": 2, "rationale": "Missing from."},
            {"symbol": "turboism.demo.PROTOCOL_VERSION", "from": 1, "rationale": "Missing target."},
            {
                "symbol": "turboism.demo.PROTOCOL_VERSION",
                "from": 1,
                "to": 2,
                "to_non_literal": True,
                "rationale": "Both to and to_non_literal.",
            },
            {
                "symbol": "turboism.demo.PROTOCOL_VERSION",
                "from": 1,
                "to": 1,
                "rationale": "No-op transition.",
            },
        ):
            with self.assertRaises(CompatPolicyError):
                parse_compat_policy(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "closed_sealed_types": [],
                        "cubism_narrowing_exceptions": [],
                        "python_constant_exceptions": [bad_entry],
                    }
                )

        stale_const_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_constant_exceptions": [
                    {
                        "symbol": "turboism.demo.DOES_NOT_EXIST",
                        "from": 1,
                        "to": 2,
                        "rationale": "Stale entry test.",
                    }
                ],
            }
        )
        stale_violations = validate_python_compat_policy(stale_const_policy, mutated)
        self.assertEqual(
            {(v.code, v.symbol) for v in stale_violations},
            {("PY_COMPAT_POLICY_INVALID", "turboism.demo.DOES_NOT_EXIST")},
        )
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.Color.RED"), codes)
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.Color.GREEN"), codes)
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.AppearanceBase.NATIVE"), codes)
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.Outer.Mode.FAST"), codes)
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.Outer.Hidden.ONLY"), codes)

        # Historical Schema v1 and v2 baselines must NOT emit false-positive value-changed violations.
        for legacy_ver in (1, 2):
            legacy_base = json.loads(serialize_python_surface(base))
            legacy_base["schemaVersion"] = legacy_ver
            for cinfo in legacy_base["modules"]["turboism.demo"]["constants"].values():
                cinfo.pop("value", None)
            for cls in legacy_base["modules"]["turboism.demo"]["classes"].values():
                for fld in cls["fields"].values():
                    fld.pop("value", None)
            legacy_violations = check_python_compatibility(legacy_base, mutated)
            self.assertEqual(legacy_violations, [], f"unexpected violations for v{legacy_ver}")

    def test_dataclass_modifier_tightening_detected_with_v1_v2_compat(self) -> None:
        base_src = """from dataclasses import dataclass

@dataclass
class Point:
    x: float
    y: float

@dataclass(order=True)
class OrderedPair:
    a: int
    b: int

@dataclass(frozen=True, kw_only=True, slots=True)
class StrictBox:
    value: int
"""
        tightened_src = """from dataclasses import dataclass

@dataclass(frozen=True, kw_only=True, slots=True)
class Point:
    x: float
    y: float

@dataclass(init=False, eq=False, order=False)
class OrderedPair:
    a: int
    b: int

@dataclass(frozen=False, kw_only=False, slots=False, order=True)
class StrictBox:
    value: int
"""
        base = extract_python_module_from_source("turboism.geom", base_src)
        tightened = extract_python_module_from_source("turboism.geom", tightened_src)

        violations = check_python_compatibility(base, tightened)
        mod_violations = [v for v in violations if v.code == "PY_DATACLASS_MODIFIER_CHANGED"]
        point_msgs = [v.message for v in mod_violations if v.symbol == "turboism.geom.Point"]
        pair_msgs = [v.message for v in mod_violations if v.symbol == "turboism.geom.OrderedPair"]
        box_msgs = [v.message for v in mod_violations if v.symbol == "turboism.geom.StrictBox"]

        self.assertEqual(len(point_msgs), 3)
        self.assertTrue(any("frozen" in m for m in point_msgs))
        self.assertTrue(any("kw_only" in m for m in point_msgs))
        self.assertTrue(any("slots" in m for m in point_msgs))

        self.assertEqual(len(pair_msgs), 3)
        self.assertTrue(any("init" in m for m in pair_msgs))
        self.assertTrue(any("eq" in m for m in pair_msgs))
        self.assertTrue(any("order" in m for m in pair_msgs))

        # Relaxing frozen/kw_only/slots or enabling order is backward-compatible.
        self.assertEqual(box_msgs, [])

        # Historical Schema v1 and v2 baselines must NOT emit false-positive modifier violations.
        for legacy_ver in (1, 2):
            legacy_base = json.loads(serialize_python_surface(base))
            legacy_base["schemaVersion"] = legacy_ver
            for cls in legacy_base["modules"]["turboism.geom"]["classes"].values():
                cls.pop("dataclass_options", None)
            self.assertEqual(check_python_compatibility(legacy_base, tightened), [])

    def test_stub_runtime_ast_consistency_and_compat_policy_exceptions(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)

            def _build_pkg(name: str, py_src: str, pyi_src: str) -> tuple[Path, dict]:
                pkg = tmp / name / "turboism"
                pkg.mkdir(parents=True)
                (pkg / "__init__.py").write_text(py_src, encoding="utf-8")
                (pkg / "__init__.pyi").write_text(pyi_src, encoding="utf-8")
                return pkg, extract_python_package_surface(pkg)

            # 1. Valid runtime/stub patterns: *args/**kwargs dispatch, Generic[_T] stub base,
            #    and unannotated static descriptors matching ClassVar in .pyi produce 0 divergences.
            clean_py = """from dataclasses import dataclass
from typing import Any

class Base:
    pass

class Handler(Base):
    def dispatch(self, *args: Any, **kwargs: Any) -> Any:
        return None
    def overloaded(self, *args: Any) -> Any:
        return None

@dataclass(frozen=True)
class Record:
    x: int
    y: int
    EMPTY = object()
"""
            clean_pyi = """from dataclasses import dataclass
from typing import ClassVar, Generic, TypeVar, overload

_T = TypeVar("_T")

class Base: ...

class Handler(Base, Generic[_T]):
    @overload
    def dispatch(self, a: int) -> str: ...
    @overload
    def dispatch(self, a: str, *, flag: bool = False) -> str: ...
    @overload
    def overloaded(self, a: int) -> str: ...
    @overload
    def overloaded(self, a: str) -> str: ...

@dataclass(frozen=True)
class Record:
    x: int
    y: int
    EMPTY: ClassVar[Record]
"""
            _, clean_surface = _build_pkg("clean", clean_py, clean_pyi)
            self.assertNotIn("stub_divergences", clean_surface)
            self.assertEqual(check_python_compatibility(clean_surface, clean_surface), [])

            # 2. Tampering with runtime .py while leaving .pyi unchanged MUST fail with PY_STUB_RUNTIME_DIVERGENCE.
            diverged_py = """from dataclasses import dataclass
from typing import Any

class Base:
    pass

class Model:
    def bake_motion_sync(self, request) -> Any:
        return None
    def extra_req(self, a, b) -> Any:
        return None

@dataclass
class Record:
    y: int
    x: int
"""
            diverged_pyi = """from dataclasses import dataclass
from typing import overload

class Base: ...

class Model(Base):
    @overload
    def bake_motion_sync(self, request: int) -> int: ...
    @overload
    def bake_motion_sync(self, arg_0: str) -> int: ...
    def extra_req(self, a: int) -> int: ...

@dataclass(frozen=True)
class Record:
    x: int
    y: int
"""
            div_pkg, diverged_surface = _build_pkg("diverged", diverged_py, diverged_pyi)
            violations = check_python_compatibility(diverged_surface, diverged_surface)
            div_pairs = [
                (v.code, v.symbol, v.message)
                for v in violations
                if v.code == "PY_STUB_RUNTIME_DIVERGENCE"
            ]
            div_syms = {sym for _c, sym, _m in div_pairs}
            self.assertIn("turboism.Model.bake_motion_sync", div_syms)
            self.assertIn("turboism.Model.extra_req", div_syms)
            self.assertIn("turboism.Model", div_syms)
            self.assertIn("turboism.Record", div_syms)
            record_msgs = [m for _c, sym, m in div_pairs if sym == "turboism.Record"]
            self.assertTrue(any("modifiers diverge" in m for m in record_msgs))
            self.assertTrue(any("field order diverges" in m for m in record_msgs))

            # 3. Audited exception in compat-policy.json suppresses ONLY the registered symbol,
            #    and stale entries are rejected by validate_python_compat_policy.
            policy = CompatPolicy(
                python_stub_exceptions=(
                    PythonStubExceptionEntry(
                        symbol="turboism.Model.bake_motion_sync",
                        rationale="Audited legacy overload retained in .pyi.",
                    ),
                )
            )
            filtered = check_python_compatibility(
                diverged_surface, diverged_surface, compat_policy=policy
            )
            filtered_syms = {v.symbol for v in filtered if v.code == "PY_STUB_RUNTIME_DIVERGENCE"}
            self.assertNotIn("turboism.Model.bake_motion_sync", filtered_syms)
            self.assertIn("turboism.Model.extra_req", filtered_syms)

            self.assertEqual(validate_python_compat_policy(policy, diverged_surface), [])
            stale_violations = validate_python_compat_policy(policy, clean_surface)
            self.assertEqual(len(stale_violations), 1)
            self.assertEqual(stale_violations[0].code, "PY_COMPAT_POLICY_INVALID")

            # 4. CLI check with --compat-policy enforces python_stub_exceptions end-to-end.
            single_div_py = (
                "class Model:\n    def bake_motion_sync(self, request):\n        return None\n"
            )
            single_div_pyi = (
                "from typing import overload\n"
                "class Model:\n"
                "    @overload\n"
                "    def bake_motion_sync(self, request: int) -> int: ...\n"
                "    @overload\n"
                "    def bake_motion_sync(self, arg_0: str) -> int: ...\n"
            )
            single_pkg, single_surface = _build_pkg("single_div", single_div_py, single_div_pyi)
            snap_file = tmp / "single-snap.json"
            snap_file.write_text(serialize_python_surface(single_surface), encoding="utf-8")
            policy_file = tmp / "compat-policy.json"
            policy_file.write_text(
                json.dumps(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "cubism_narrowing_exceptions": [],
                        "python_stub_exceptions": [
                            {
                                "symbol": "turboism.Model.bake_motion_sync",
                                "rationale": "Audited legacy overload.",
                            }
                        ],
                    }
                ),
                encoding="utf-8",
            )
            with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                rc_no_policy = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--python-sdk-dir",
                        str(single_pkg),
                        "--python-snapshot",
                        str(snap_file),
                    ]
                )
            self.assertEqual(rc_no_policy, 1)

            err_with_policy = io.StringIO()
            with redirect_stdout(io.StringIO()), redirect_stderr(err_with_policy):
                rc_with_policy = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--python-sdk-dir",
                        str(single_pkg),
                        "--python-snapshot",
                        str(snap_file),
                        "--compat-policy",
                        str(policy_file),
                    ]
                )
            self.assertEqual(rc_with_policy, 0, err_with_policy.getvalue())

            # 5. Malformed python_stub_exceptions in compat-policy.json is rejected.
            with self.assertRaises(CompatPolicyError):
                parse_compat_policy(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "cubism_narrowing_exceptions": [],
                        "python_stub_exceptions": [{"symbol": "turboism.A.b", "rationale": ""}],
                    }
                )
            with self.assertRaises(CompatPolicyError):
                parse_compat_policy(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "cubism_narrowing_exceptions": [],
                        "python_stub_exceptions": [
                            {"symbol": "turboism.A.b", "rationale": "ok"},
                            {"symbol": "turboism.A.b", "rationale": "dup"},
                        ],
                    }
                )


CUBISM_ANNOTATION_SOURCE = """package dev.turboism.sdk;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface CubismEditor {
    String[] value() default {};
    String from() default "";
    String to() default "";
    String[] exclude() default {};
}
"""

SAMPLE_REVIEWED_VERSIONS: tuple[str, ...] = (
    "5.0.00",
    "5.0.01",
    "5.1.00",
    "5.2.00",
    "5.2.03",
    "5.3.00",
    "5.3.02",
    "5.3.05",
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


class BridgeWireContractCompatibilityTest(unittest.TestCase):
    def _load_repo_bridge_inputs(self) -> tuple[dict, list[str], str, str]:
        contract = load_bridge_contract(ROOT / PYTHON_BRIDGE_CONTRACT_REL)
        runtime_src = load_python_runtime_sources(ROOT / PYTHON_RUNTIME_REL)
        host_src = load_java_package_sources(ROOT / PYTHON_HOST_MANAGER_REL)
        gateway_src = load_java_package_sources(ROOT / PYTHON_GATEWAY_SESSION_REL)
        return contract, runtime_src, host_src, gateway_src

    @staticmethod
    def _replace_runtime_source(
        runtime_sources: list[str], old: str, new: str, count: int = -1
    ) -> list[str]:
        if count < 0:
            return [src.replace(old, new) for src in runtime_sources]
        remaining = count
        out: list[str] = []
        for src in runtime_sources:
            if remaining > 0 and old in src:
                replaced = src.replace(old, new, remaining)
                remaining -= src.count(old)
                out.append(replaced)
            else:
                out.append(src)
        return out

    def test_repo_bridge_wire_contract_matches_live_sources(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        violations = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertEqual(violations, [])

        out = io.StringIO()
        err = io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            rc = compat_cli_main(
                [
                    "check",
                    "--bridge-contract",
                    str(ROOT / PYTHON_BRIDGE_CONTRACT_REL),
                    "--repo-root",
                    str(ROOT),
                    "--no-git",
                ]
            )
        self.assertEqual(rc, 0, f"stderr={err.getvalue()} stdout={out.getvalue()}")
        self.assertIn("bridge:snapshot python-bridge-wire-contract.json", out.getvalue())

    def test_bridge_contract_tolerates_non_object_handle_overload_return_type(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        sig_pattern = re.compile(
            r"(?:\b(?:private|public|protected)\s+)?[A-Za-z_][\w$.<>]*\s+handleOverloadInternal\s*\("
        )
        for return_type in ("InvokeResponse", "Object"):
            mutated_gateway_src, count = sig_pattern.subn(
                f"private {return_type} handleOverloadInternal(",
                gateway_src,
                count=1,
            )
            self.assertEqual(count, 1)
            violations = validate_bridge_wire_contract(
                contract,
                runtime_source=runtime_src,
                host_manager_source=host_src,
                gateway_source=mutated_gateway_src,
            )
            self.assertEqual(violations, [])

    def test_bridge_contract_detects_wire_tag_and_payload_field_drift(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()

        # 1. Removing a wire tag in Python _runtime.py
        mutated_py_tags = self._replace_runtime_source(runtime_src, '"$cbm",', "")
        py_tag_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_tags,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_WIRE_TAGS_MISMATCH", {v.code for v in py_tag_violations})

        # 2. Removing a wire tag in Java PythonSdkGatewaySession.java
        mutated_java_tags = gateway_src.replace('"$cbm", ', "")
        java_tag_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=mutated_java_tags,
        )
        self.assertIn("BRIDGE_WIRE_TAGS_MISMATCH", {v.code for v in java_tag_violations})

        # 3. Renaming a subscribeDescriptor payload field in Python _runtime.py
        mutated_py_payload = self._replace_runtime_source(
            runtime_src,
            'descriptor_payload["failureBoundary"]',
            'descriptor_payload["failureZone"]',
        )
        py_payload_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_payload,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_PAYLOAD_FIELDS_MISMATCH", {v.code for v in py_payload_violations})

        # 4. Renaming a subscribeDescriptor payload field in Java PythonSdkGatewaySession.java
        mutated_java_payload = gateway_src.replace(
            'descMap.get("failureBoundary")',
            'descMap.get("failureZone")',
        )
        java_payload_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=mutated_java_payload,
        )
        self.assertIn("BRIDGE_PAYLOAD_FIELDS_MISMATCH", {v.code for v in java_payload_violations})

        # 5. Removing capability from Java HOST_CAPABILITIES
        mutated_java_caps = host_src.replace(
            "List.of(CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR)",
            "List.of()",
        )
        cap_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=mutated_java_caps,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_CAPABILITIES_MISMATCH", {v.code for v in cap_violations})

    def test_bridge_baseline_compatibility_blocks_breaking_and_allows_additive(self) -> None:
        baseline = load_bridge_contract(ROOT / PYTHON_BRIDGE_CONTRACT_REL)

        # Additive change: new optional payload field, new capability, expanded max_version -> OK
        additive = json.loads(json.dumps(baseline))
        additive["capabilities"].append("event_bus.batch_subscribe")
        additive["protocol"]["max_version"] = 4
        additive["synthetic_overloads"]["dev.turboism.sdk.event.EventBus"]["subscribeDescriptor"][
            "payload_fields"
        ]["optional"].append("debounceMs")
        self.assertEqual(check_bridge_wire_compatibility(baseline, additive), [])

        # Breaking change: remove wire tag, remove capability, rename payload field, shrink protocol
        breaking = json.loads(json.dumps(baseline))
        breaking["reserved_wire_tags"].remove("$cbm")
        breaking["capabilities"].remove("event_bus.subscribe_descriptor")
        breaking["protocol"]["min_version"] = 3
        sd_fields = breaking["synthetic_overloads"]["dev.turboism.sdk.event.EventBus"][
            "subscribeDescriptor"
        ]["payload_fields"]
        sd_fields["optional"].remove("failureBoundary")
        sd_fields["required"].append("newMandatoryField")
        codes = {v.code for v in check_bridge_wire_compatibility(baseline, breaking)}
        self.assertIn("BRIDGE_WIRE_TAG_REMOVED", codes)
        self.assertIn("BRIDGE_CAPABILITY_REMOVED", codes)
        self.assertIn("BRIDGE_PROTOCOL_MIN_VERSION_RAISED", codes)
        self.assertIn("BRIDGE_PAYLOAD_FIELD_REMOVED", codes)
        self.assertIn("BRIDGE_PAYLOAD_REQUIRED_FIELD_ADDED", codes)

    def test_cli_blocks_mutated_bridge_runtime_source(self) -> None:
        contract_text = (ROOT / PYTHON_BRIDGE_CONTRACT_REL).read_text(encoding="utf-8")
        runtime_dir = (ROOT / PYTHON_RUNTIME_REL).parent
        java_dirs = (
            (ROOT / PYTHON_HOST_MANAGER_REL).parent,
            (ROOT / PYTHON_GATEWAY_SESSION_REL).parent,
        )

        with tempfile.TemporaryDirectory() as tmp:
            tmp_root = Path(tmp)
            contract_dest = tmp_root / PYTHON_BRIDGE_CONTRACT_REL
            contract_dest.parent.mkdir(parents=True, exist_ok=True)
            contract_dest.write_text(contract_text, encoding="utf-8")

            for py_file in sorted(runtime_dir.glob("_runtime*.py")):
                rel = py_file.relative_to(ROOT)
                dest = tmp_root / rel
                dest.parent.mkdir(parents=True, exist_ok=True)
                content = py_file.read_text(encoding="utf-8").replace('"$cbm",', "")
                dest.write_text(content, encoding="utf-8")

            for java_dir in java_dirs:
                for java_file in sorted(java_dir.glob("*.java")):
                    rel = java_file.relative_to(ROOT)
                    dest = tmp_root / rel
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    dest.write_text(java_file.read_text(encoding="utf-8"), encoding="utf-8")

            out = io.StringIO()
            err = io.StringIO()
            with redirect_stdout(out), redirect_stderr(err):
                rc = compat_cli_main(
                    [
                        "check",
                        "--bridge-contract",
                        str(tmp_root / PYTHON_BRIDGE_CONTRACT_REL),
                        "--repo-root",
                        str(tmp_root),
                        "--no-git",
                    ]
                )
            self.assertNotEqual(rc, 0)
            self.assertIn("BRIDGE_WIRE_TAGS_MISMATCH", err.getvalue())

    def test_python_property_promotion_exceptions_and_collision_audit(self) -> None:
        base_src = """
from dataclasses import dataclass

class SdkObject:
    pass

class SdkRecord:
    pass

class Event:
    def kind(self) -> str: ...
    def rename(self, new_name: str) -> str: ...

@dataclass(frozen=True)
class EventBefore(SdkRecord, Event):
    kind: str = ...
"""
        promoted_src = """
from dataclasses import dataclass

class SdkObject:
    pass

class SdkRecord:
    pass

class Event:
    @property
    def kind(self) -> str: ...
    def rename(self, new_name: str) -> str: ...

@dataclass(frozen=True)
class EventBefore(SdkRecord, Event):
    kind: str = ...
"""
        broken_ret_src = """
from dataclasses import dataclass

class SdkObject:
    pass

class SdkRecord:
    pass

class Event:
    @property
    def kind(self) -> int: ...
    def rename(self, new_name: str) -> str: ...

@dataclass(frozen=True)
class EventBefore(SdkRecord, Event):
    kind: str = ...
"""
        base_surface = extract_python_module_from_source("turboism.demo", base_src)
        promoted_surface = extract_python_module_from_source("turboism.demo", promoted_src)
        broken_ret_surface = extract_python_module_from_source("turboism.demo", broken_ret_src)

        # 1. Collision audit detects record-field vs interface-method collision before promotion,
        #    and returns empty once promoted to @property.
        self.assertEqual(
            find_record_interface_method_collisions(base_surface),
            [("turboism.demo.EventBefore", "turboism.demo.Event", "kind")],
        )
        self.assertEqual(find_record_interface_method_collisions(promoted_surface), [])

        # 2. Unlisted method -> property promotion is rejected.
        unlisted_violations = check_python_compatibility(base_surface, promoted_surface)
        self.assertEqual([v.code for v in unlisted_violations], ["PY_METHOD_SIGNATURE_CHANGED"])

        # 3. Audited zero-arg method -> property promotion is allowed, and validates cleanly.
        policy = CompatPolicy(
            python_property_promotion_exceptions=(
                PythonPropertyPromotionExceptionEntry(
                    symbol="turboism.demo.Event.kind",
                    rationale="Unified zero-arg accessor with record field.",
                ),
            )
        )
        self.assertEqual(
            check_python_compatibility(base_surface, promoted_surface, compat_policy=policy),
            [],
        )
        self.assertEqual(validate_python_compat_policy(policy, promoted_surface), [])

        # 4. Incompatible return type is still rejected even when listed.
        broken_ret_violations = check_python_compatibility(
            base_surface, broken_ret_surface, compat_policy=policy
        )
        self.assertEqual([v.code for v in broken_ret_violations], ["PY_METHOD_SIGNATURE_CHANGED"])

        # 5. Stale policy entry (symbol is still a regular method) is rejected.
        stale_violations = validate_python_compat_policy(policy, base_surface)
        self.assertEqual([v.code for v in stale_violations], ["PY_COMPAT_POLICY_INVALID"])

        # 6. Malformed policy JSON entries are rejected by parse_compat_policy.
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [],
                    "cubism_narrowing_exceptions": [],
                    "python_property_promotion_exceptions": [
                        {"symbol": "turboism.demo.Event.kind", "rationale": ""}
                    ],
                }
            )
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [],
                    "cubism_narrowing_exceptions": [],
                    "python_property_promotion_exceptions": [
                        {"symbol": "turboism.demo.Event.kind", "rationale": "a"},
                        {"symbol": "turboism.demo.Event.kind", "rationale": "b"},
                    ],
                }
            )

    def test_bridge_contract_declares_all_runtime_frames_envelopes_and_exceptions(self) -> None:
        contract, _runtime_src, _host_src, _gateway_src = self._load_repo_bridge_inputs()
        self.assertEqual(contract["schema_version"], 2)
        expected_frames = {
            "INV",
            "OVL",
            "TXB",
            "RES",
            "FUT_CANCEL",
            "FUT_DONE",
            "STREAM_READ",
            "STREAM_CLOSE",
            "CB",
            "CBR",
            "CB_RELEASE",
            "CB_DIAG",
            "RUN",
            "CANCEL",
            "DONE",
            "PL_RUN_INIT",
            "PL_ENABLE",
            "PL_DISABLE",
            "PL_SHUTDOWN",
            "PL_RES",
            "SHUTDOWN",
            "PL_INIT",
            "PL_LOAD",
            "PING",
            "PONG",
            "BYE",
        }
        self.assertEqual(set(contract["runtime_frames"].keys()), expected_frames)
        self.assertEqual(
            set(contract["envelope_fields"]["python_to_host"]),
            {"owner", "ctx", "cbReq", "shmAck", "rel"},
        )
        self.assertEqual(
            set(contract["envelope_fields"]["host_to_python"]),
            {"relCbs", "err"},
        )
        self.assertEqual(
            set(contract["exception_fields"].keys()),
            {
                "AnimationTimelineEditException",
                "CubismServiceException",
                "EditCancelledException",
                "EmptyVertexWeightsException",
                "ModelObjectOperationException",
                "ConfigRegistrationException",
                "ConfigSchemaValidationException",
                "CubismEditorApiUnavailableException",
                "TextureAtlasPackingException",
                "PluginServiceUnavailableException",
            },
        )

    def test_bridge_contract_detects_runtime_frame_envelope_and_exception_drift(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()

        # 1. Renaming a runtime frame in Python _runtime.py
        mutated_py_frame = self._replace_runtime_source(
            runtime_src, 'self.request("STREAM_READ",', 'self.request("STREAM_FETCH",'
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_frame,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAMES_MISMATCH", {item.code for item in v})

        # 2. Renaming a runtime frame in Java PythonHostManager.java
        mutated_java_frame = host_src.replace(
            'frame.put("t", "PL_RUN_INIT");', 'frame.put("t", "PL_START");'
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=mutated_java_frame,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAMES_MISMATCH", {item.code for item in v})

        # 3. Removing a required field from a runtime frame in Python _runtime.py
        mutated_py_field = self._replace_runtime_source(
            runtime_src, '"elapsedNs": max(0, int(elapsed_ns)),', ""
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_field,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH", {item.code for item in v})

        # 4. Renaming a field on a runtime frame in Java PythonHostManager.java
        mutated_java_field = host_src.replace('frame.put("vendorDir",', 'frame.put("depsDir",')
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=mutated_java_field,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH", {item.code for item in v})

        # 5. Drifting an envelope key in Python _runtime.py
        mutated_py_env = self._replace_runtime_source(
            runtime_src, 'frame["shmAck"] = shm_ack', 'frame["shmSeq"] = shm_ack'
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_env,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_ENVELOPE_FIELDS_MISMATCH", {item.code for item in v})

        # 6. Drifting an envelope key in Java PythonHostManager.java
        mutated_java_env = host_src.replace('frame.get("cbReq")', 'frame.get("cbId")')
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=mutated_java_env,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_ENVELOPE_FIELDS_MISMATCH", {item.code for item in v})

        # 6b. Drifting direct-write RES envelope key in Java MessagePackCodec.java
        codec_src = (
            ROOT / "runtime/src/main/java/dev/turboism/script/msgpack/MessagePackCodec.java"
        ).read_text(encoding="utf-8")
        mutated_codec = codec_src.replace(
            'preencodeFixStr("relCbs")', 'preencodeFixStr("relCallbacks")'
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=gateway_src,
            codec_source=mutated_codec,
        )
        self.assertIn("BRIDGE_ENVELOPE_FIELDS_MISMATCH", {item.code for item in v})
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH", {item.code for item in v})

        # 7. Drifting a snake_case exception field in Java PythonSdkGatewaySession.java
        mutated_java_exc = gateway_src.replace(
            'fields.put("committed_reference", session.toWire(ex.committedReference()));',
            'fields.put("committedRef", session.toWire(ex.committedReference()));',
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=mutated_java_exc,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

        # 8. Removing a nested exception subclass branch (EditCancelledException)
        mutated_java_exc_type = gateway_src.replace(
            "if (failure instanceof EditCancelledException cancelled) {\n"
            '                    fields.put("source", session.toWire(cancelled.source()));\n'
            "                }",
            "",
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=mutated_java_exc_type,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

    def test_bridge_baseline_compatibility_runtime_envelope_and_exceptions(self) -> None:
        baseline = load_bridge_contract(ROOT / PYTHON_BRIDGE_CONTRACT_REL)

        # Additive changes: new runtime frame, new optional field, new envelope key, new exception field -> OK
        additive = json.loads(json.dumps(baseline))
        additive["runtime_frames"]["HEARTBEAT"] = {
            "direction": "host_to_python",
            "sides": ["host", "python"],
            "fields": {"required": ["t"], "optional": ["seq"]},
        }
        additive["runtime_frames"]["INV"]["fields"]["optional"].append("traceId")
        additive["runtime_frames"]["PING"]["sides"].append("host")
        additive["runtime_frames"]["PING"].pop("legacy_receive_only", None)
        additive["envelope_fields"]["python_to_host"].append("traceId")
        additive["envelope_fields"]["err_payload_fields"]["optional"].append("causeChain")
        additive["exception_fields"]["TextureAtlasPackingException"].append("atlas_index")
        additive["exception_fields"]["NewSdkException"] = ["detail_code"]
        self.assertEqual(
            check_bridge_wire_compatibility(baseline, parse_bridge_contract(additive)), []
        )

        # Breaking changes across runtime_frames, envelope_fields, and exception_fields
        breaking = json.loads(json.dumps(baseline))
        del breaking["runtime_frames"]["TXB"]
        breaking["runtime_frames"]["DONE"]["direction"] = "host_to_python"
        breaking["runtime_frames"]["CB_DIAG"]["sides"].remove("host")
        breaking["runtime_frames"]["INV"]["fields"]["required"].remove("m")
        breaking["runtime_frames"]["PL_LOAD"]["fields"]["optional"].remove("vendorDir")
        breaking["runtime_frames"]["RES"]["fields"]["optional"].remove("v")
        breaking["runtime_frames"]["RES"]["fields"]["required"].append("v")
        breaking["envelope_fields"]["python_to_host"].remove("shmAck")
        breaking["envelope_fields"]["err_payload_fields"]["required"].append("stackTrace")
        del breaking["exception_fields"]["EditCancelledException"]
        breaking["exception_fields"]["ModelObjectOperationException"].remove("committed_reference")

        codes = {
            v.code
            for v in check_bridge_wire_compatibility(baseline, parse_bridge_contract(breaking))
        }
        self.assertIn("BRIDGE_RUNTIME_FRAME_REMOVED", codes)
        self.assertIn("BRIDGE_RUNTIME_FRAME_DIRECTION_CHANGED", codes)
        self.assertIn("BRIDGE_RUNTIME_FRAME_SIDE_REMOVED", codes)
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELD_REMOVED", codes)
        self.assertIn("BRIDGE_RUNTIME_FRAME_REQUIRED_FIELD_ADDED", codes)
        self.assertIn("BRIDGE_ENVELOPE_FIELD_REMOVED", codes)
        self.assertIn("BRIDGE_ENVELOPE_REQUIRED_FIELD_ADDED", codes)
        self.assertIn("BRIDGE_EXCEPTION_TYPE_REMOVED", codes)
        self.assertIn("BRIDGE_EXCEPTION_FIELD_REMOVED", codes)

    def test_bridge_legacy_schema_v1_baseline_compatibility(self) -> None:
        current_v2 = load_bridge_contract(ROOT / PYTHON_BRIDGE_CONTRACT_REL)

        # Build a historical schema_version 1 baseline (no runtime_frames / envelope_fields / exception_fields)
        legacy_v1_raw = {
            "format": current_v2["format"],
            "schema_version": 1,
            "protocol": current_v2["protocol"],
            "handshake": current_v2["handshake"],
            "capabilities": current_v2["capabilities"],
            "reserved_wire_tags": current_v2["reserved_wire_tags"],
            "synthetic_overloads": current_v2["synthetic_overloads"],
        }
        legacy_v1 = parse_bridge_contract(legacy_v1_raw)
        self.assertEqual(legacy_v1["schema_version"], 1)
        self.assertNotIn("runtime_frames", legacy_v1)
        self.assertNotIn("envelope_fields", legacy_v1)
        self.assertNotIn("exception_fields", legacy_v1)

        # Comparing v1 baseline against expanded v2 contract must have zero false positives
        self.assertEqual(check_bridge_wire_compatibility(legacy_v1, current_v2), [])

        # Downgrading schema_version (2 -> 1) must be rejected
        downgrade_codes = {v.code for v in check_bridge_wire_compatibility(current_v2, legacy_v1)}
        self.assertIn("BRIDGE_SCHEMA_VERSION_DOWNGRADED", downgrade_codes)

        # Real breaking changes in v1-covered sections must still be caught against v1 baseline
        broken_v2 = json.loads(json.dumps(current_v2))
        broken_v2["reserved_wire_tags"].remove("$fut")
        broken_v2["handshake"]["hello_fields"].remove("tok")
        codes = {v.code for v in check_bridge_wire_compatibility(legacy_v1, broken_v2)}
        self.assertIn("BRIDGE_WIRE_TAG_REMOVED", codes)
        self.assertIn("BRIDGE_HANDSHAKE_FIELD_REMOVED", codes)

        # Schema v2 parser must reject missing new sections, non-snake_case exception keys,
        # or receive-only frames that omit legacy_receive_only
        missing_section = json.loads(json.dumps(current_v2))
        del missing_section["runtime_frames"]
        with self.assertRaises(BridgeContractError):
            parse_bridge_contract(missing_section)

        bad_case_exc = json.loads(json.dumps(current_v2))
        bad_case_exc["exception_fields"]["ModelObjectOperationException"] = ["committedRef"]
        with self.assertRaises(BridgeContractError):
            parse_bridge_contract(bad_case_exc)

        missing_legacy_flag = json.loads(json.dumps(current_v2))
        missing_legacy_flag["runtime_frames"]["PING"].pop("legacy_receive_only", None)
        with self.assertRaises(BridgeContractError):
            parse_bridge_contract(missing_legacy_flag)

        misused_legacy_flag = json.loads(json.dumps(current_v2))
        misused_legacy_flag["runtime_frames"]["INV"]["legacy_receive_only"] = True
        with self.assertRaises(BridgeContractError):
            parse_bridge_contract(misused_legacy_flag)

    def test_bridge_contract_fail_closed_java_map_of_and_send_frame(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        anchor = 'active.worker().sendFrame(Map.of("t", "CANCEL", "execId", id.value()));'
        self.assertIn(anchor, host_src)

        # 1. Reordered Map.of("execId", "x", "t", "SNEAK") must be detected as undeclared frame
        reordered_host = host_src.replace(
            anchor,
            anchor
            + '\n                    active.worker().sendFrame(Map.of("execId", "x", "t", "SNEAK"));',
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=reordered_host,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAMES_MISMATCH", {item.code for item in v})

        # 2. Map.of with nested call/commas and undeclared field must be caught
        nested_comma_host = host_src.replace(
            anchor,
            'active.worker().sendFrame(Map.of("execId", String.join(",", "a", "b"), "t", "CANCEL", "extra", "1"));',
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=nested_comma_host,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH", {item.code for item in v})

        # 3. Unclassified dynamic sendFrame(...) / Map.of(...) must fail closed
        for injected in (
            'active.worker().sendFrame(Map.of("t", dynamicType));',
            "active.worker().sendFrame(buildSneakFrame());",
            "active.worker().sendFrame(unknownMapVar);",
        ):
            mutated_host = host_src.replace(anchor, anchor + "\n" + injected, 1)
            v = validate_bridge_wire_contract(
                contract,
                runtime_source=runtime_src,
                host_manager_source=mutated_host,
                gateway_source=gateway_src,
            )
            self.assertIn(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                {item.code for item in v},
                f"Expected fail-closed violation for: {injected}",
            )

    def test_bridge_contract_fail_closed_python_non_literal_sends(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        anchor = 'self.send_frame({"t": "BYE"})'
        self.assertTrue(any(anchor in src for src in runtime_src))

        for injected in (
            'sneak = {}\n                    sneak["t"] = "SNEAK"\n                    self.send_frame(sneak)',
            'sneak = {}\n                    sneak.update({"t": "SNEAK"})\n                    self.send_frame(sneak)',
            "sneak = {}\n                    sneak.update(dynamic_payload)\n                    self.send_frame(sneak)",
            "self.send_frame(build_sneak_frame())",
            'self.request(dynamic_op, {"x": 1})',
            'self.request("INV", build_inv_body())',
        ):
            mutated_py = self._replace_runtime_source(
                runtime_src, anchor, anchor + "\n                    " + injected, 1
            )
            v = validate_bridge_wire_contract(
                contract,
                runtime_source=mutated_py,
                host_manager_source=host_src,
                gateway_source=gateway_src,
            )
            self.assertIn(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                {item.code for item in v},
                f"Expected fail-closed violation for Python injection: {injected}",
            )

    def test_bridge_contract_fail_closed_java_receiver_type_comparisons(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        anchor = 'if ("CB_DIAG".equals(type)) {'
        self.assertIn(anchor, host_src)

        # 1. Reversed type.equals("SNEAK") branch reading frame.get("zzz")
        reversed_eq = host_src.replace(
            anchor,
            'if (type.equals("SNEAK")) {\n            frame.get("zzz");\n            return;\n        }\n        '
            + anchor,
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=reversed_eq,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAMES_MISMATCH", {item.code for item in v})

        # 2. switch (type) colon and arrow case labels
        for switch_snippet in (
            'switch (type) { case "SNEAK": frame.get("zzz"); return; default: break; }',
            'switch (type) { case "SNEAK" -> { frame.get("zzz"); return; } default -> {} }',
            "switch (type) { case DYNAMIC_TYPE: return; default: break; }",
            "if (type.equals(dynamicType)) { return; }",
            'if (type.startsWith("SNEAK")) { return; }',
        ):
            mutated_host = host_src.replace(anchor, switch_snippet + "\n        " + anchor, 1)
            v = validate_bridge_wire_contract(
                contract,
                runtime_source=runtime_src,
                host_manager_source=mutated_host,
                gateway_source=gateway_src,
            )
            self.assertIn(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                {item.code for item in v},
                f"Expected fail-closed violation for Java receiver snippet: {switch_snippet}",
            )

    def test_bridge_contract_fail_closed_java_exception_fields(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        anchor = "if (failure instanceof EditCancelledException cancelled) {"
        self.assertIn(anchor, gateway_src)

        # 1. Unbound instanceof introducing an undeclared exception class
        unbound_exc = gateway_src.replace(
            anchor,
            'if (failure instanceof SneakException) {\n                    fields.put("sneak_code", "x");\n                }\n                '
            + anchor,
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=unbound_exc,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

        # 2. Unbraced instanceof branch must fail closed
        unbraced_exc = gateway_src.replace(
            anchor,
            'if (failure instanceof SneakException sneak) fields.put("sneak_code", sneak.code());\n                '
            + anchor,
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=unbraced_exc,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

        # 3. Trailing else branch in encodeExceptionFields must fail closed
        else_target = (
            "if (failure instanceof EditCancelledException cancelled) {\n"
            '                    fields.put("source", session.toWire(cancelled.source()));\n'
            "                }"
        )
        self.assertIn(else_target, gateway_src)
        else_exc = gateway_src.replace(
            else_target,
            else_target
            + ' else {\n                    fields.put("fallback", "x");\n                }',
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=else_exc,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

    def test_python_transitive_base_class_and_narrowing_exceptions(self) -> None:
        baseline = {
            "format": "turboism.python-sdk-api-surface",
            "schemaVersion": 3,
            "modules": {
                "turboism._runtime": {
                    "exports": ["SdkObject"],
                    "classes": {
                        "SdkObject": {
                            "bases": [],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {
                                "close": [
                                    {
                                        "is_async": False,
                                        "kind": "method",
                                        "params": [],
                                        "return_annotation": "None",
                                    }
                                ],
                                "__enter__": [
                                    {
                                        "is_async": False,
                                        "kind": "method",
                                        "params": [],
                                        "return_annotation": "Any",
                                    }
                                ],
                            },
                        }
                    },
                    "functions": {},
                    "constants": {},
                },
                "turboism.plugin": {
                    "exports": ["Registration"],
                    "classes": {
                        "Registration": {
                            "bases": ["SdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {},
                        }
                    },
                    "functions": {},
                    "constants": {},
                },
            },
            "stub_divergences": [],
        }
        current = {
            "format": "turboism.python-sdk-api-surface",
            "schemaVersion": 3,
            "modules": {
                "turboism._runtime": {
                    "exports": ["ClosableSdkObject", "SdkObject"],
                    "classes": {
                        "SdkObject": {
                            "bases": [],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {},
                        },
                        "ClosableSdkObject": {
                            "bases": ["SdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {
                                "close": [
                                    {
                                        "is_async": False,
                                        "kind": "method",
                                        "params": [],
                                        "return_annotation": "None",
                                    }
                                ],
                                "__enter__": [
                                    {
                                        "is_async": False,
                                        "kind": "method",
                                        "params": [],
                                        "return_annotation": "_TClosable",
                                    }
                                ],
                            },
                        },
                    },
                    "functions": {},
                    "constants": {},
                },
                "turboism.plugin": {
                    "exports": ["Registration"],
                    "classes": {
                        "Registration": {
                            "bases": ["ClosableSdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {},
                        }
                    },
                    "functions": {},
                    "constants": {},
                },
            },
            "stub_divergences": [],
        }

        # Without policy: transitive base ClosableSdkObject(SdkObject) passes, only removed methods fail.
        violations_no_policy = check_python_compatibility(baseline, current)
        self.assertEqual(
            sorted((v.code, v.symbol) for v in violations_no_policy),
            [
                ("PY_METHOD_REMOVED", "turboism._runtime.SdkObject.__enter__"),
                ("PY_METHOD_REMOVED", "turboism._runtime.SdkObject.close"),
            ],
        )

        # With audited python_narrowing_exceptions: check passes and policy validation passes.
        policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_narrowing_exceptions": [
                    {
                        "symbol": "turboism._runtime.SdkObject.close",
                        "rationale": "Moved to ClosableSdkObject.",
                    },
                    {
                        "symbol": "turboism._runtime.SdkObject.__enter__",
                        "rationale": "Moved to ClosableSdkObject.",
                    },
                ],
            }
        )
        self.assertEqual(
            check_python_compatibility(baseline, current, compat_policy=policy),
            [],
        )
        self.assertEqual(validate_python_compat_policy(policy, current), [])

        # Stale narrowing exception (method still exists on target class) is rejected.
        stale_violations = validate_python_compat_policy(policy, baseline)
        self.assertEqual(
            sorted((v.code, v.symbol) for v in stale_violations),
            [
                ("PY_COMPAT_POLICY_INVALID", "turboism._runtime.SdkObject.__enter__"),
                ("PY_COMPAT_POLICY_INVALID", "turboism._runtime.SdkObject.close"),
            ],
        )

    def test_python_param_narrowing_exceptions_and_validation(self) -> None:
        base_surface = {
            "schema_version": 1,
            "modules": {
                "turboism.demo": {
                    "exports": ["Exporter"],
                    "constants": {},
                    "functions": {},
                    "classes": {
                        "Exporter": {
                            "bases": ["SdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {
                                "write_png": [
                                    {
                                        "kind": "method",
                                        "is_async": False,
                                        "params": [
                                            {
                                                "name": "output",
                                                "kind": "pos_or_kw",
                                                "annotation": "Any",
                                                "has_default": False,
                                            }
                                        ],
                                        "return_annotation": "None",
                                    }
                                ],
                                "strict_op": [
                                    {
                                        "kind": "method",
                                        "is_async": False,
                                        "params": [
                                            {
                                                "name": "value",
                                                "kind": "pos_or_kw",
                                                "annotation": "int",
                                                "has_default": False,
                                            }
                                        ],
                                        "return_annotation": "None",
                                    }
                                ],
                            },
                        }
                    },
                }
            },
            "stub_divergences": [],
        }
        narrowed_surface = {
            "schema_version": 1,
            "modules": {
                "turboism.demo": {
                    "exports": ["Exporter"],
                    "constants": {},
                    "functions": {},
                    "classes": {
                        "Exporter": {
                            "bases": ["SdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {
                                "write_png": [
                                    {
                                        "kind": "method",
                                        "is_async": False,
                                        "params": [
                                            {
                                                "name": "output",
                                                "kind": "pos_or_kw",
                                                "annotation": "SdkWritableStream",
                                                "has_default": False,
                                            }
                                        ],
                                        "return_annotation": "None",
                                    }
                                ],
                                "strict_op": [
                                    {
                                        "kind": "method",
                                        "is_async": False,
                                        "params": [
                                            {
                                                "name": "value",
                                                "kind": "pos_or_kw",
                                                "annotation": "int",
                                                "has_default": False,
                                            }
                                        ],
                                        "return_annotation": "None",
                                    }
                                ],
                            },
                        }
                    },
                }
            },
            "stub_divergences": [],
        }

        # Without policy: Any -> SdkWritableStream fails.
        self.assertEqual(
            [
                (v.code, v.symbol)
                for v in check_python_compatibility(base_surface, narrowed_surface)
            ],
            [("PY_METHOD_SIGNATURE_CHANGED", "turboism.demo.Exporter.write_png")],
        )

        # With audited policy: Any -> SdkWritableStream passes and validates cleanly.
        policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_param_narrowing_exceptions": [
                    {
                        "symbol": "turboism.demo.Exporter.write_png",
                        "rationale": "Mapped OutputStream from Any to SdkWritableStream.",
                    },
                    {
                        "symbol": "turboism.demo.Exporter.strict_op",
                        "rationale": "Test non-Any narrowing rejection.",
                    },
                ],
            }
        )
        self.assertEqual(
            check_python_compatibility(base_surface, narrowed_surface, compat_policy=policy),
            [],
        )
        self.assertEqual(validate_python_compat_policy(policy, narrowed_surface), [])

        # Non-Any parameter change (int -> str) is STILL rejected even when listed.
        bad_surface = json.loads(json.dumps(narrowed_surface))
        bad_surface["modules"]["turboism.demo"]["classes"]["Exporter"]["methods"]["strict_op"][0][
            "params"
        ][0]["annotation"] = "str"
        self.assertEqual(
            [
                (v.code, v.symbol)
                for v in check_python_compatibility(base_surface, bad_surface, compat_policy=policy)
            ],
            [("PY_METHOD_SIGNATURE_CHANGED", "turboism.demo.Exporter.strict_op")],
        )

        # Stale entry referring to non-existent callable is rejected.
        stale_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_param_narrowing_exceptions": [
                    {
                        "symbol": "turboism.demo.Exporter.missing_method",
                        "rationale": "Stale entry.",
                    }
                ],
            }
        )
        self.assertEqual(
            [
                (v.code, v.symbol)
                for v in validate_python_compat_policy(stale_policy, narrowed_surface)
            ],
            [("PY_COMPAT_POLICY_INVALID", "turboism.demo.Exporter.missing_method")],
        )

    def test_python_runtime_submodule_loader_fails_closed_on_missing_or_unexpected_submodule(
        self,
    ) -> None:
        from sdk_api_compat_bridge import (
            PYTHON_RUNTIME_SUBMODULE_FILENAMES,
            resolve_python_runtime_files,
        )

        # Ensure the shared manifest matches _runtime.py's _SUBMODULES tuple exactly.
        runtime_path = ROOT / PYTHON_RUNTIME_REL
        runtime_tree = ast.parse(runtime_path.read_text(encoding="utf-8"))
        submodules_tuple: tuple[str, ...] | None = None
        for node in runtime_tree.body:
            if (
                isinstance(node, ast.AnnAssign)
                and isinstance(node.target, ast.Name)
                and node.target.id == "_SUBMODULES"
                and isinstance(node.value, ast.Tuple)
            ):
                submodules_tuple = tuple(
                    f"{elt.value}.py"
                    for elt in node.value.elts
                    if isinstance(elt, ast.Constant) and isinstance(elt.value, str)
                )
                break
        self.assertEqual(submodules_tuple, PYTHON_RUNTIME_SUBMODULE_FILENAMES)

        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            (tmp_dir / "_runtime.py").write_text('"""Runtime facade."""\n', encoding="utf-8")
            for name in PYTHON_RUNTIME_SUBMODULE_FILENAMES:
                if name != "_runtime_sandbox.py":
                    (tmp_dir / name).write_text('"""Submodule."""\n', encoding="utf-8")
            with self.assertRaises(FileNotFoundError) as ctx:
                load_python_runtime_sources(tmp_dir / "_runtime.py")
            self.assertIn("_runtime_sandbox.py", str(ctx.exception))

            (tmp_dir / "_runtime_sandbox.py").write_text('"""Sandbox."""\n', encoding="utf-8")
            loaded = resolve_python_runtime_files(tmp_dir / "_runtime.py")
            self.assertEqual(
                [p.name for p in loaded],
                ["_runtime.py", *PYTHON_RUNTIME_SUBMODULE_FILENAMES],
            )

            (tmp_dir / "_runtime_extra.py").write_text('"""Extra."""\n', encoding="utf-8")
            with self.assertRaises(ValueError) as extra_ctx:
                resolve_python_runtime_files(tmp_dir / "_runtime.py")
            self.assertIn("_runtime_extra.py", str(extra_ctx.exception))


if __name__ == "__main__":
    unittest.main()
