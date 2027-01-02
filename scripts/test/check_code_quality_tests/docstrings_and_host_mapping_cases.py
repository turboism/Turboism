"""Code quality self-test cases."""

from __future__ import annotations

import importlib.util
import re
from pathlib import Path

from check_code_quality_tests.common import (
    CHECKER,
    run,
    write,
)


def case_host_mapping_rejects_hardcoded_obfuscated_mappings(root: Path) -> None:
    samples = [
        (
            "runtime/src/main/java/dev/turboism/sample/ObfuscatedClassBad.java",
            "package dev.turboism.sample;\n"
            "public final class ObfuscatedClassBad {\n"
            '    static final String OWNER = "com/live2d/cubism/view/palette/parameter/Q";\n'
            "}\n",
        ),
        (
            "bootstrap/src/main/java/dev/turboism/sample/ObfuscatedPackageBad.java",
            "package dev.turboism.sample;\n"
            "public final class ObfuscatedPackageBad {\n"
            '    static final String DESC = "Lcom/live2d/cubism/doc/gameData/a/Model;";\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ObfuscatedInnerBad.java",
            "package dev.turboism.sample;\n"
            "public final class ObfuscatedInnerBad {\n"
            '    static final String INNER = "com.live2d.cubism.view.context.action.L$b";\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ObfuscatedReflectBad.java",
            "package dev.turboism.sample;\n"
            "public final class ObfuscatedReflectBad {\n"
            '    Object read(Class<?> c) throws Exception { return c.getDeclaredField("a"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ObfuscatedAsmBad.java",
            "package dev.turboism.sample;\n"
            "public final class ObfuscatedAsmBad {\n"
            "    void emit(Object mv) {\n"
            '        visitMethodInsn(182, "com/live2d/cubism/CEAppCtrl", "aP", "()V", false);\n'
            "    }\n"
            "    void visitMethodInsn(int op, String o, String n, String d, boolean i) {}\n"
            "}\n",
        ),
        (
            "plugins/demo/src/main/java/dev/turboism/plugin/demo/VersionBranchHostBad.java",
            "package dev.turboism.plugin.demo;\n"
            "public final class VersionBranchHostBad {\n"
            "    String resolve(String v) {\n"
            '        if (v.equals("5.3.03")) return "com/live2d/cubism/CEAppCtrl";\n'
            '        return "com/live2d/cubism/CEAppCtrl";\n'
            "    }\n"
            "}\n",
        ),
    ]
    for rel_path, content in samples:
        write(root, rel_path, content)
    result = run(root, "host-mapping-externalization")
    assert result.returncode == 1, f"hardcoded host mappings must fail, got:\n{result.stdout}"
    for rel_path, _ in samples:
        assert rel_path in result.stdout, f"expected {rel_path} in output:\n{result.stdout}"


def case_host_mapping_allows_json_backed_non_obfuscated_and_comments(root: Path) -> None:
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/CleanHostAdapter.java",
        "package dev.turboism.sample;\n"
        "// Legacy obfuscated class com/live2d/cubism/view/palette/parameter/Q lives in JSON now.\n"
        '/* Also ignores getDeclaredMethod("a") in comments. */\n'
        "public final class CleanHostAdapter {\n"
        '    static final String STABLE = "com/live2d/cubism/CEAppCtrl";\n'
        '    static final String UI_CLASS = "com/live2d/ui/control/CButton";\n'
        '    static final String ID_CLASS = "com/live2d/core/id/Id";\n'
        '    Object method(Class<?> c) throws Exception { return c.getDeclaredMethod("getInstance"); }\n'
        "}\n",
    )
    write(
        root,
        "runtime/src/test/java/dev/turboism/sample/HostMappingFixtureTest.java",
        "package dev.turboism.sample;\n"
        "public final class HostMappingFixtureTest {\n"
        '    static final String FIXTURE = "com/live2d/cubism/h";\n'
        "}\n",
    )
    result = run(root, "host-mapping-externalization")
    assert result.returncode == 0, (
        f"clean non-obfuscated code and comments must pass, got:\n{result.stdout}"
    )


def case_host_mapping_rejects_constants_jp_live2d_and_short_classes(root: Path) -> None:
    samples = [
        (
            "runtime/src/main/java/dev/turboism/sample/ConstReflectBad.java",
            "package dev.turboism.sample;\n"
            "public final class ConstReflectBad {\n"
            '    private static final String METHOD = "V";\n'
            "    Object read(Class<?> c) throws Exception { return c.getDeclaredMethod(METHOD); }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ConstHostHandlesBad.java",
            "package dev.turboism.sample;\n"
            "public final class ConstHostHandlesBad {\n"
            '    private static final String METHOD = "F";\n'
            '    Object resolve(Class<?> c, Object s) { return HostHandles.virtual(c, METHOD, "()V", s); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ConstAsmEmitBad.java",
            "package dev.turboism.sample;\n"
            "public final class ConstAsmEmitBad {\n"
            '    private static final String FIELD = "aP";\n'
            "    void emit() {\n"
            '        visitFieldInsn(180, "com/live2d/cubism/CEAppCtrl", FIELD, "I");\n'
            "    }\n"
            "    void visitFieldInsn(int op, String o, String n, String d) {}\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ConstAsmCompareBad.java",
            "package dev.turboism.sample;\n"
            "public final class ConstAsmCompareBad {\n"
            '    private static final String ACTION_PACK_DEFORMERS_METHOD = "V";\n'
            "    boolean matched;\n"
            "    public void visitMethodInsn(int op, String owner, String mName, String mDesc, boolean itf) {\n"
            "        if (ACTION_PACK_DEFORMERS_METHOD.equals(mName)) { matched = true; }\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/JpLive2dInternalBad.java",
            "package dev.turboism.sample;\n"
            "public final class JpLive2dInternalBad {\n"
            '    static final String OWNER = "jp/live2d/cubism/aE";\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/JpLive2dBinaryBad.java",
            "package dev.turboism.sample;\n"
            "public final class JpLive2dBinaryBad {\n"
            '    static final String OWNER = "jp.live2d.type_editor.f";\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ShortClassForNameBad.java",
            "package dev.turboism.sample;\n"
            "public final class ShortClassForNameBad {\n"
            '    Class<?> load() throws Exception { return Class.forName("b.c"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ShortClassHostHandlesLoadBad.java",
            "package dev.turboism.sample;\n"
            "public final class ShortClassHostHandlesLoadBad {\n"
            '    Class<?> load(ClassLoader cl) { return HostHandles.load(cl, "b/c"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ShortClassAsmOwnerBad.java",
            "package dev.turboism.sample;\n"
            "public final class ShortClassAsmOwnerBad {\n"
            "    void emit() {\n"
            '        visitMethodInsn(182, "b/c", "getInstance", "()V", false);\n'
            "    }\n"
            "    void visitMethodInsn(int op, String o, String n, String d, boolean i) {}\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ShortClassDescriptorBad.java",
            "package dev.turboism.sample;\n"
            "public final class ShortClassDescriptorBad {\n"
            '    static final String DESC = "()Lb/c;";\n'
            "}\n",
        ),
    ]
    for rel_path, content in samples:
        write(root, rel_path, content)
    result = run(root, "host-mapping-externalization")
    assert result.returncode == 1, (
        f"expanded hardcoded host mappings must fail, got:\n{result.stdout}"
    )
    for rel_path, _ in samples:
        assert rel_path in result.stdout, f"expected {rel_path} in output:\n{result.stdout}"


def case_host_mapping_allows_descriptors_gc_anchors_and_display_strings(root: Path) -> None:
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/NonObfuscatedExclusionsOk.java",
        "package dev.turboism.sample;\n"
        "import java.util.Map;\n"
        "public final class NonObfuscatedExclusionsOk {\n"
        '    private static final String INT_DESC = "I";\n'
        '    private static final String BOOL_DESC = "Z";\n'
        '    private static final String FLOAT_DESC = "F";\n'
        '    private static final String SYSTEM_GC = "gc";\n'
        '    private static final String AXIS_X = "X";\n'
        '    private static final String AXIS_Y = "Y";\n'
        '    private static final String LOCALE_EN = "en";\n'
        '    private static final String LOCALE_JA = "ja";\n'
        '    private static final String CLEAN_JP_LIVE2D = "jp/live2d/cubism/CEAppCtrl";\n'
        "    boolean gcMatched;\n"
        "    String fallback() {\n"
        '        return "n/a";\n'
        "    }\n"
        "    void anchors(Map<String, Integer> a) {\n"
        '        a.merge("i.a", 1, Integer::sum);\n'
        '        a.merge("f.c", 1, Integer::sum);\n'
        "    }\n"
        "    Object descriptors(Class<?> cls, Object shape) {\n"
        '        return HostHandles.getter(cls, hostSymbol("sample.count"), "I", shape);\n'
        "    }\n"
        "    public void visitFieldInsn(int op, String owner, String name, String desc) {\n"
        '        visitFieldInsn(180, "com/live2d/cubism/CEAppCtrl", "enabled", BOOL_DESC);\n'
        '        visitFieldInsn(180, "com/live2d/cubism/CEAppCtrl", "count", INT_DESC);\n'
        '        visitFieldInsn(180, "com/live2d/cubism/CEAppCtrl", "weight", FLOAT_DESC);\n'
        "    }\n"
        "    public void visitMethodInsn(int op, String owner, String mName, String mDesc, boolean itf) {\n"
        '        if ("java/lang/System".equals(owner) && SYSTEM_GC.equals(mName)) {\n'
        "            gcMatched = true;\n"
        "        }\n"
        '        visitMethodInsn(184, "java/lang/System", SYSTEM_GC, "()V", false);\n'
        "    }\n"
        "}\n",
    )
    result = run(root, "host-mapping-externalization")
    assert result.returncode == 0, f"non-obfuscated exclusions must pass, got:\n{result.stdout}"


def case_host_mapping_allowlist_ceilings_and_stale_rejection(root: Path) -> None:
    rel_path = "runtime/src/main/java/dev/turboism/sample/LegacyHostProfile.java"
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\n"
        "public final class LegacyHostProfile {\n"
        '    static final String OWNER = "com/live2d/cubism/view/palette/parameter/Q";\n'
        "}\n",
    )
    write(
        root,
        "scripts/test/host-mapping-guardrail-allowlist.json",
        '{"entries": {"'
        + rel_path
        + '": {"category": "legacy-host-mapping", "rationale": "pending JSON migration", "maxOccurrences": 1}}}\n',
    )
    allowed = run(root, "host-mapping-externalization")
    assert allowed.returncode == 0, f"allowlisted legacy file must pass, got:\n{allowed.stdout}"

    # Adding a second hardcoded entry must fail when maxOccurrences is 1.
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\n"
        "public final class LegacyHostProfile {\n"
        '    static final String OWNER_A = "com/live2d/cubism/view/palette/parameter/Q";\n'
        '    static final String OWNER_B = "com/live2d/cubism/view/palette/parameter/ab";\n'
        "}\n",
    )
    exceeded = run(root, "host-mapping-externalization")
    assert exceeded.returncode == 1, f"exceeding maxOccurrences must fail, got:\n{exceeded.stdout}"
    assert "exceeds allowlisted maxOccurrences (1)" in exceeded.stdout

    # Shrinking below maxOccurrences must fail so the ceiling stays tight.
    write(
        root,
        "scripts/test/host-mapping-guardrail-allowlist.json",
        '{"entries": {"'
        + rel_path
        + '": {"category": "legacy-host-mapping", "rationale": "pending JSON migration", "maxOccurrences": 3}}}\n',
    )
    under = run(root, "host-mapping-externalization")
    assert under.returncode == 1, f"underutilized maxOccurrences must fail, got:\n{under.stdout}"
    assert "lower maxOccurrences from 3" in under.stdout

    # Removing all hardcoded mappings without removing the allowlist entry must fail closed as stale.
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\npublic final class LegacyHostProfile {}\n",
    )
    stale = run(root, "host-mapping-externalization")
    assert stale.returncode == 1, f"stale allowlist entry must fail closed, got:\n{stale.stdout}"
    assert "stale host-mapping-guardrail allowlist entry" in stale.stdout

    # Malformed allowlist must fail closed with exit code 2.
    write(root, "scripts/test/host-mapping-guardrail-allowlist.json", '{"entries": {"bad": {}}}\n')
    malformed = run(root, "host-mapping-externalization")
    assert malformed.returncode == 2, (
        f"malformed allowlist must fail closed with rc=2, got:\n{malformed.stderr}"
    )


def case_adapter_reflection_guardrail_rejects_all_five_primitives(root: Path) -> None:
    samples = [
        (
            "DirectReflect.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class DirectReflect {\n"
            '    Object f(Class<?> c) throws Exception { return c.getDeclaredField("x"); }\n'
            "}\n",
            "direct reflection call '.getDeclaredField(...)'",
        ),
        (
            "RawClassValue.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class RawClassValue {\n"
            "    private static final ClassValue<String> C = new ClassValue<>() {\n"
            "        @Override protected String computeValue(Class<?> t) { return t.getName(); }\n"
            "    };\n"
            "}\n",
            "hand-rolled ClassValue cache",
        ),
        (
            "WeakReflectCache.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "import java.lang.ref.SoftReference;\n"
            "import java.util.Map;\n"
            "import java.util.WeakHashMap;\n"
            "final class WeakReflectCache {\n"
            "    private static final Map<ClassLoader, SoftReference<Object>> CACHE = new WeakHashMap<>();\n"
            "}\n",
            "hand-rolled WeakHashMap reflection cache",
        ),
        (
            "DirectSlot.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class DirectSlot {\n"
            '    void publish(Object v) { System.getProperties().put("k", v); }\n'
            "}\n",
            "direct System.getProperties() slot access",
        ),
        (
            "CustomLoader.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class CustomLoader extends ClassLoader {}\n",
            "private extends ClassLoader subclass",
        ),
    ]
    for filename, content, expected_snippet in samples:
        rel_path = f"runtime/src/main/java/dev/turboism/adapter/cubism/sample/{filename}"
        write(root, rel_path, content)
        res = run(root, "adapter-reflection-guardrail")
        assert res.returncode == 1, f"{filename} must be rejected, got:\n{res.stdout}"
        assert expected_snippet in res.stdout, f"expected '{expected_snippet}' in:\n{res.stdout}"
        (root / rel_path).unlink()


def case_adapter_reflection_guardrail_rejects_plural_reflection_queries(root: Path) -> None:
    samples = [
        (
            "PluralMethods.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class PluralMethods {\n"
            "    Object f(Class<?> c) { return c.getMethods(); }\n"
            "}\n",
            "direct reflection call '.getMethods(...)'",
        ),
        (
            "PluralFields.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class PluralFields {\n"
            "    Object f(Class<?> c) { return c.getFields(); }\n"
            "}\n",
            "direct reflection call '.getFields(...)'",
        ),
        (
            "PluralConstructors.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class PluralConstructors {\n"
            "    Object f(Class<?> c) { return c.getConstructors(); }\n"
            "}\n",
            "direct reflection call '.getConstructors(...)'",
        ),
        (
            "PluralDeclaredMethods.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class PluralDeclaredMethods {\n"
            "    Object f(Class<?> c) { return c.getDeclaredMethods(); }\n"
            "}\n",
            "direct reflection call '.getDeclaredMethods(...)'",
        ),
        (
            "PluralDeclaredFields.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class PluralDeclaredFields {\n"
            "    Object f(Class<?> c) { return c.getDeclaredFields(); }\n"
            "}\n",
            "direct reflection call '.getDeclaredFields(...)'",
        ),
        (
            "PluralDeclaredConstructors.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class PluralDeclaredConstructors {\n"
            "    Object f(Class<?> c) { return c.getDeclaredConstructors(); }\n"
            "}\n",
            "direct reflection call '.getDeclaredConstructors(...)'",
        ),
    ]
    for filename, content, expected_snippet in samples:
        rel_path = f"runtime/src/main/java/dev/turboism/adapter/cubism/sample/{filename}"
        write(root, rel_path, content)
        res = run(root, "adapter-reflection-guardrail")
        assert res.returncode == 1, f"{filename} must be rejected, got:\n{res.stdout}"
        assert expected_snippet in res.stdout, f"expected '{expected_snippet}' in:\n{res.stdout}"
        (root / rel_path).unlink()

    # Validation probes must also detect plural declared reflection and enforce exact maxOccurrences.
    val_rel = "validation/sample-probe/src/dev/turboism/validation/sample/DeclaredProbe.java"
    write(
        root,
        val_rel,
        "package dev.turboism.validation.sample;\n"
        "final class DeclaredProbe {\n"
        "    Object a(Class<?> c) { return c.getDeclaredMethods(); }\n"
        "    Object b(Class<?> c) { return c.getDeclaredFields(); }\n"
        "    Object d(Class<?> c) { return c.getDeclaredConstructors(); }\n"
        "}\n",
    )
    unlisted = run(root, "adapter-reflection-guardrail")
    assert unlisted.returncode == 1, (
        f"unlisted validation plural declared reflection must fail, got:\n{unlisted.stdout}"
    )
    assert "direct reflection call '.getDeclaredMethods(...)'" in unlisted.stdout

    # Exact maxOccurrences (3) passes.
    write(
        root,
        "scripts/test/validation-guardrail-allowlist.json",
        '{"reflection": {"' + val_rel + '": {"maxOccurrences": 3, "rationale": "probe"}}}\n',
    )
    exact = run(root, "adapter-reflection-guardrail")
    assert exact.returncode == 0, f"exact validation ceiling must pass, got:\n{exact.stdout}"

    # Too low (2) fails closed.
    write(
        root,
        "scripts/test/validation-guardrail-allowlist.json",
        '{"reflection": {"' + val_rel + '": {"maxOccurrences": 2, "rationale": "probe"}}}\n',
    )
    exceeded = run(root, "adapter-reflection-guardrail")
    assert exceeded.returncode == 1, (
        f"overflowed validation ceiling must fail, got:\n{exceeded.stdout}"
    )
    assert "exceeds allowlisted maxOccurrences (2)" in exceeded.stdout

    # Too high (4) fails closed as stale.
    write(
        root,
        "scripts/test/validation-guardrail-allowlist.json",
        '{"reflection": {"' + val_rel + '": {"maxOccurrences": 4, "rationale": "probe"}}}\n',
    )
    stale = run(root, "adapter-reflection-guardrail")
    assert stale.returncode == 1, (
        f"overestimated validation ceiling must fail, got:\n{stale.stdout}"
    )
    assert "lower maxOccurrences from 4" in stale.stdout


def case_adapter_reflection_guardrail_allows_shared_infra_comments_and_non_reflection_maps(
    root: Path,
) -> None:
    write(
        root,
        "runtime/src/main/java/dev/turboism/adapter/cubism/sample/CleanBridge.java",
        "package dev.turboism.adapter.cubism.sample;\n"
        "import dev.turboism.core.reflect.HostClassCache;\n"
        "import dev.turboism.core.reflect.HostHandleBinder;\n"
        "import dev.turboism.core.reflect.HostSlotRegistry;\n"
        "import dev.turboism.core.reflect.ReflectCaches;\n"
        "import java.util.Map;\n"
        "import java.util.WeakHashMap;\n"
        "import java.util.concurrent.ThreadPoolExecutor;\n"
        "/** Docs mention System.getProperties(), ClassValue, and getDeclaredField safely. */\n"
        "final class CleanBridge {\n"
        '    private static final String NOTE = "System.getProperties() extends ClassLoader";\n'
        "    private static final Map<ClassLoader, ThreadPoolExecutor> POOLS = new WeakHashMap<>();\n"
        "    private static final ReflectCaches.PerClassCache<String> CACHE = ReflectCaches.perClass(Class::getName);\n"
        "    void ok(Class<?> c) throws Exception {\n"
        '        HostHandleBinder.declaredField(c, "instance");\n'
        '        HostClassCache.load(c.getClassLoader(), "java.lang.String", false);\n'
        '        HostSlotRegistry.put("k", "v");\n'
        "    }\n"
        "}\n",
    )
    res = run(root, "adapter-reflection-guardrail")
    assert res.returncode == 0, f"clean bridge must pass, got:\n{res.stdout}"


def case_adapter_reflection_guardrail_allowlist_ceilings_and_stale_rejection(root: Path) -> None:
    rel_path = "runtime/src/main/java/dev/turboism/adapter/cubism/sample/LegacyBridge.java"
    write(
        root,
        rel_path,
        "package dev.turboism.adapter.cubism.sample;\n"
        "final class LegacyBridge {\n"
        '    void publish(Object v) { System.getProperties().put("k", v); }\n'
        "}\n",
    )
    write(
        root,
        "scripts/test/adapter-reflection-guardrail-allowlist.json",
        '{"entries": {"' + rel_path + '": {"maxOccurrences": 1}}}\n',
    )
    allowed = run(root, "adapter-reflection-guardrail")
    assert allowed.returncode == 0, f"allowlisted file must pass, got:\n{allowed.stdout}"

    write(
        root,
        rel_path,
        "package dev.turboism.adapter.cubism.sample;\n"
        "final class LegacyBridge {\n"
        '    void publish(Object v) { System.getProperties().put("k", v); System.getProperties().remove("k"); }\n'
        "}\n",
    )
    exceeded = run(root, "adapter-reflection-guardrail")
    assert exceeded.returncode == 1, f"exceeding maxOccurrences must fail, got:\n{exceeded.stdout}"
    assert "exceeds allowlisted maxOccurrences (1)" in exceeded.stdout

    write(
        root,
        rel_path,
        "package dev.turboism.adapter.cubism.sample;\nfinal class LegacyBridge {}\n",
    )
    stale = run(root, "adapter-reflection-guardrail")
    assert stale.returncode == 1, f"stale allowlist entry must fail closed, got:\n{stale.stdout}"
    assert "stale adapter-reflection-guardrail allowlist entry" in stale.stdout


def case_host_mapping_rejects_core_reflect_apis_and_externalized_version_branches(
    root: Path,
) -> None:
    samples = [
        (
            "runtime/src/main/java/dev/turboism/sample/ReflectAccessMethodBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.ReflectAccess;\n"
            "public final class ReflectAccessMethodBad {\n"
            '    Object resolve(Class<?> c) { return ReflectAccess.findMethod(c, "a"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ReflectAccessFieldBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.ReflectAccess;\n"
            "public final class ReflectAccessFieldBad {\n"
            '    Object resolve(Class<?> c) throws Exception { return ReflectAccess.declaredField(c, "b"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ReflectAccessConstBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.ReflectAccess;\n"
            "public final class ReflectAccessConstBad {\n"
            '    private static final String FIELD = "c";\n'
            "    Object read(Object o) { return ReflectAccess.readField(o, FIELD); }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ReflectHandlesMemberBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.ReflectHandles;\n"
            "public final class ReflectHandlesMemberBad {\n"
            '    Object resolve(Class<?> c) { return ReflectHandles.zeroArgMember(c, "e"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ReflectHandlesReturnTypeBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.ReflectHandles;\n"
            "public final class ReflectHandlesReturnTypeBad {\n"
            '    Object resolve(Class<?> c) { return ReflectHandles.declaredZeroArgByReturnTypeName(c, "a.b"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/HostClassCacheLoadBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.HostClassCache;\n"
            "public final class HostClassCacheLoadBad {\n"
            '    Class<?> resolve(HostClassCache cache) throws Exception { return cache.load("a.b.c"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/HostClassCacheOptionalLoadBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.HostClassCache;\n"
            "public final class HostClassCacheOptionalLoadBad {\n"
            '    Object resolve(HostClassCache cache) { return cache.optionalLoad("a.b.c"); }\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ExternalizedVersionBranchBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.mapping.TargetClassTable;\n"
            "public final class ExternalizedVersionBranchBad {\n"
            "    String resolve(TargetClassTable table, String v) {\n"
            '        if (v.equals("5.3.00")) return table.toString();\n'
            '        if (v.startsWith("5.2")) return "alt";\n'
            '        return "default";\n'
            "    }\n"
            "}\n",
        ),
    ]
    for rel_path, content in samples:
        write(root, rel_path, content)

    result = run(root, "host-mapping-externalization")
    assert result.returncode == 1, (
        f"core/reflect hardcoded names and externalized version branches must fail, got:\n{result.stdout}"
    )
    for rel_path, _ in samples:
        assert rel_path in result.stdout, f"expected {rel_path} in output:\n{result.stdout}"

    # Verify finditer reports multiple version branches within the same file.
    spec = importlib.util.spec_from_file_location("check_code_quality_host_ext", CHECKER)
    assert spec is not None and spec.loader is not None
    checker = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(checker)
    branch_code = (
        root / "runtime/src/main/java/dev/turboism/sample/ExternalizedVersionBranchBad.java"
    ).read_text(encoding="utf-8")
    branch_hits = checker._find_hardcoded_host_mappings(checker._strip_java_comments(branch_code))
    assert len(branch_hits) == 2, f"expected 2 version branch hits via finditer, got: {branch_hits}"


def case_adapter_reflection_guardrail_scans_all_production_and_plugin_roots_except_core_reflect(
    root: Path,
) -> None:
    # core/reflect implementation files are explicitly exempt.
    write(
        root,
        "runtime/src/main/java/dev/turboism/core/reflect/InternalReflectImpl.java",
        "package dev.turboism.core.reflect;\n"
        "public final class InternalReflectImpl {\n"
        '    Object f(Class<?> c) throws Exception { return c.getDeclaredMethod("toString"); }\n'
        "    private static final ClassValue<String> C = new ClassValue<>() {\n"
        "        @Override protected String computeValue(Class<?> t) { return t.getName(); }\n"
        "    };\n"
        '    Object slot() { return System.getProperties().get("k"); }\n'
        "}\n",
    )
    clean = run(root, "adapter-reflection-guardrail")
    assert clean.returncode == 0, f"core/reflect must stay exempt, got:\n{clean.stdout}"

    # Violations outside adapter/cubism (runtime/adapter/ui, bootstrap, plugins) must fail with path:line.
    non_cubism_samples = [
        (
            "runtime/src/main/java/dev/turboism/adapter/ui/UiReflectBad.java",
            "package dev.turboism.adapter.ui;\n"
            "final class UiReflectBad {\n"
            '    Object m(Class<?> c) throws Exception { return c.getDeclaredMethod("paint"); }\n'
            "}\n",
            ":3",
        ),
        (
            "bootstrap/src/main/java/dev/turboism/bootstrap/BootstrapSlotBad.java",
            "package dev.turboism.bootstrap;\n"
            "final class BootstrapSlotBad {\n"
            '    void publish(Object v) { System.getProperties().put("k", v); }\n'
            "}\n",
            ":3",
        ),
        (
            "plugins/demo/src/main/java/dev/turboism/plugin/demo/PluginCacheBad.java",
            "package dev.turboism.plugin.demo;\n"
            "final class PluginCacheBad {\n"
            "    private static final ClassValue<String> C = new ClassValue<>() {\n"
            "        @Override protected String computeValue(Class<?> t) { return t.getName(); }\n"
            "    };\n"
            "}\n",
            ":3",
        ),
    ]
    for rel_path, content, expected_line in non_cubism_samples:
        write(root, rel_path, content)
        res = run(root, "adapter-reflection-guardrail")
        assert res.returncode == 1, f"{rel_path} must be rejected, got:\n{res.stdout}"
        assert f"{rel_path}{expected_line}" in res.stdout, (
            f"expected '{rel_path}{expected_line}' in:\n{res.stdout}"
        )
        (root / rel_path).unlink()

    # Raising maxOccurrences above actual hits must fail closed as stale.
    rel_path = "bootstrap/src/main/java/dev/turboism/bootstrap/LegacyBootstrapBridge.java"
    write(
        root,
        rel_path,
        "package dev.turboism.bootstrap;\n"
        "final class LegacyBootstrapBridge {\n"
        '    void publish(Object v) { System.getProperties().put("k", v); }\n'
        "}\n",
    )
    write(
        root,
        "scripts/test/adapter-reflection-guardrail-allowlist.json",
        '{"entries": {"' + rel_path + '": {"maxOccurrences": 2}}}\n',
    )
    stale_ceiling = run(root, "adapter-reflection-guardrail")
    assert stale_ceiling.returncode == 1, (
        f"raised maxOccurrences must fail closed, got:\n{stale_ceiling.stdout}"
    )
    assert "lower maxOccurrences from 2" in stale_ceiling.stdout


def _extract_public_string_param_methods(java_source: str, strip_comments) -> dict[str, set[int]]:
    """Return {method_name: {0-based param indices typed String}} for public Java methods."""
    code = strip_comments(java_source)
    method_pattern = re.compile(
        r"\bpublic\s+(?:static\s+)?(?:<[^>{}]+>\s+)?(?!(?:class|interface|enum|record)\b)"
        r"[A-Za-z_][\w$.<>,?\[\]\s]*?\s+([a-z][A-Za-z0-9_]*)\s*\(([^)]*)\)\s*(?:throws\s+[^{;]+)?\{"
    )
    found: dict[str, set[int]] = {}
    for match in method_pattern.finditer(code):
        name = match.group(1)
        params_raw = match.group(2).strip()
        if not params_raw:
            continue
        # Split top-level parameters respecting generic angle brackets.
        params: list[str] = []
        depth = 0
        start = 0
        for idx, ch in enumerate(params_raw):
            if ch == "<":
                depth += 1
            elif ch == ">":
                depth -= 1
            elif ch == "," and depth == 0:
                params.append(params_raw[start:idx].strip())
                start = idx + 1
        params.append(params_raw[start:].strip())
        for param_idx, param in enumerate(params):
            tokens = [tok for tok in param.split() if tok != "final"]
            if len(tokens) >= 2 and tokens[-2] == "String":
                found.setdefault(name, set()).add(param_idx)
    return found


def case_core_reflect_public_signatures_synced_with_guardrail(_root: Path) -> None:
    """Fail closed if ReflectAccess/HostHandleBinder/HostClassCache add untracked String entries."""
    repo_root = CHECKER.parent.parent.parent
    spec = importlib.util.spec_from_file_location("check_code_quality_sig_sync", CHECKER)
    assert spec is not None and spec.loader is not None
    checker = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(checker)

    reflect_dir = repo_root / checker.CORE_REFLECT_ROOT
    access_methods = _extract_public_string_param_methods(
        (reflect_dir / "ReflectAccess.java").read_text(encoding="utf-8"),
        checker._strip_java_comments,
    )
    binder_methods = _extract_public_string_param_methods(
        (reflect_dir / "HostHandleBinder.java").read_text(encoding="utf-8"),
        checker._strip_java_comments,
    )
    cache_methods = _extract_public_string_param_methods(
        (reflect_dir / "HostClassCache.java").read_text(encoding="utf-8"),
        checker._strip_java_comments,
    )
    mh_cache_methods = _extract_public_string_param_methods(
        (reflect_dir / "MethodHandleCache.java").read_text(encoding="utf-8"),
        checker._strip_java_comments,
    )

    expected_access = {name for name, idxs in access_methods.items() if 1 in idxs}
    assert expected_access == set(checker.HOST_REFLECT_ACCESS_MEMBER_METHODS), (
        f"ReflectAccess public String-arg1 methods drifted from check_code_quality.py: "
        f"missing={sorted(expected_access - set(checker.HOST_REFLECT_ACCESS_MEMBER_METHODS))}, "
        f"extra={sorted(set(checker.HOST_REFLECT_ACCESS_MEMBER_METHODS) - expected_access)}"
    )

    expected_binder = {name for name, idxs in binder_methods.items() if 1 in idxs}
    tracked_binder = (
        set(checker.HOST_HANDLE_BINDER_MEMBER_METHODS)
        | set(checker.HOST_REFLECT_HANDLES_CLASS_METHODS)
        | set(checker.HOST_HANDLE_BINDER_DESCRIPTOR_METHODS)
    )
    assert expected_binder == tracked_binder, (
        f"HostHandleBinder public String-arg1 methods drifted from check_code_quality.py: "
        f"missing={sorted(expected_binder - tracked_binder)}, "
        f"extra={sorted(tracked_binder - expected_binder)}"
    )

    expected_cache = {name for name, idxs in cache_methods.items() if 0 in idxs or 1 in idxs}
    assert expected_cache == set(checker.HOST_CLASS_CACHE_LOAD_METHODS), (
        f"HostClassCache public String load methods drifted from check_code_quality.py: "
        f"missing={sorted(expected_cache - set(checker.HOST_CLASS_CACHE_LOAD_METHODS))}, "
        f"extra={sorted(set(checker.HOST_CLASS_CACHE_LOAD_METHODS) - expected_cache)}"
    )

    expected_mh_cache = {name for name, idxs in mh_cache_methods.items() if 1 in idxs}
    assert expected_mh_cache == set(checker.HOST_METHOD_HANDLE_CACHE_MEMBER_METHODS), (
        f"MethodHandleCache public String-arg1 methods drifted from check_code_quality.py: "
        f"missing={sorted(expected_mh_cache - set(checker.HOST_METHOD_HANDLE_CACHE_MEMBER_METHODS))}, "
        f"extra={sorted(set(checker.HOST_METHOD_HANDLE_CACHE_MEMBER_METHODS) - expected_mh_cache)}"
    )

    # Verify every single tracked entry catches a synthetic hardcoded obfuscated name.
    for method_name in checker.HOST_REFLECT_ACCESS_MEMBER_METHODS:
        hits = checker._find_hardcoded_host_mappings(f'ReflectAccess.{method_name}(c, "a");')
        assert hits, f"ReflectAccess.{method_name} must catch hardcoded obfuscated member"
    for method_name in checker.HOST_HANDLE_BINDER_MEMBER_METHODS:
        hits = checker._find_hardcoded_host_mappings(f'HostHandleBinder.{method_name}(c, "a");')
        assert hits, f"HostHandleBinder.{method_name} must catch hardcoded obfuscated member"
    for method_name in checker.HOST_METHOD_HANDLE_CACHE_MEMBER_METHODS:
        hits = checker._find_hardcoded_host_mappings(f'MethodHandleCache.{method_name}(c, "a");')
        assert hits, f"MethodHandleCache.{method_name} must catch hardcoded obfuscated member"
    for method_name in checker.HOST_REFLECT_HANDLES_CLASS_METHODS:
        hits = checker._find_hardcoded_host_mappings(f'HostHandleBinder.{method_name}(c, "a.b");')
        assert hits, f"HostHandleBinder.{method_name} must catch hardcoded obfuscated class"
    for method_name in checker.HOST_CLASS_CACHE_LOAD_METHODS:
        hits = checker._find_hardcoded_host_mappings(f'cache.{method_name}("a.b.c");')
        assert hits, f"HostClassCache.{method_name} must catch hardcoded obfuscated class"
        static_hits = checker._find_hardcoded_host_mappings(
            f'HostClassCache.{method_name}(cl, "a.b.c", false);'
        )
        assert static_hits, (
            f"HostClassCache.{method_name}(cl, ...) must catch hardcoded obfuscated class"
        )
