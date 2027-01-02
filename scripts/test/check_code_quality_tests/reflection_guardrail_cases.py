"""Code quality self-test cases."""

from __future__ import annotations

from pathlib import Path

from check_code_quality_tests.common import (
    run,
    write,
)


def case_host_mapping_rejects_long_host_members_and_kotlin_synthetics(root: Path) -> None:
    """host-mapping-externalization rejects >=3-char host member literals and Kotlin $ synthetics."""
    bad_samples = [
        (
            "runtime/src/main/java/dev/turboism/sample/LongHostMemberDirectBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.HostHandleBinder;\n"
            "final class LongHostMemberDirectBad {\n"
            '    Object m(Class<?> c) throws Exception { return HostHandleBinder.publicMethod(c, "getTextureAtlases"); }\n'
            "}\n",
            "hardcoded host reflection member 'getTextureAtlases'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/LongHostMemberConstBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.HostHandleBinder;\n"
            "final class LongHostMemberConstBad {\n"
            '    private static final String M = "setSortingLayer";\n'
            "    Object m(Class<?> c) { return HostHandleBinder.optionalPublicMethod(c, M); }\n"
            "}\n",
            "hardcoded host reflection member 'setSortingLayer' via constant M",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/KotlinSyntheticMemberBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.HostHandleBinder;\n"
            "final class KotlinSyntheticMemberBad {\n"
            '    Object m(Class<?> c) throws Exception { return HostHandleBinder.declaredMethodMember(c, "findSerializer$core"); }\n'
            "}\n",
            "hardcoded Kotlin synthetic host member 'findSerializer$core'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/MethodHandleCacheMethodBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.MethodHandleCache;\n"
            "final class MethodHandleCacheMethodBad {\n"
            '    Object m(Class<?> c) throws Exception { return MethodHandleCache.method(c, "getCompletePack"); }\n'
            "}\n",
            "hardcoded host reflection member 'getCompletePack'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/MethodHandleCacheDeclaredBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.MethodHandleCache;\n"
            "final class MethodHandleCacheDeclaredBad {\n"
            '    Object m(Class<?> c) throws Exception { return MethodHandleCache.declared(c, "setBezierCol", int.class); }\n'
            "}\n",
            "hardcoded host reflection member 'setBezierCol'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/MethodHandleCacheDeclaredUpBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.MethodHandleCache;\n"
            "final class MethodHandleCacheDeclaredUpBad {\n"
            '    Object m(Class<?> c) throws Exception { return MethodHandleCache.declaredUp(c, "getAllDocs"); }\n'
            "}\n",
            "hardcoded host reflection member 'getAllDocs'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/MethodHandleCacheDeclaredByArityBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.MethodHandleCache;\n"
            "final class MethodHandleCacheDeclaredByArityBad {\n"
            '    Object m(Class<?> c) throws Exception { return MethodHandleCache.declaredByArity(c, "getPosOnCanvas", 1); }\n'
            "}\n",
            "hardcoded host reflection member 'getPosOnCanvas'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/MethodHandleCacheDeclaredFieldBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.MethodHandleCache;\n"
            "final class MethodHandleCacheDeclaredFieldBad {\n"
            '    Object m(Class<?> c) throws Exception { return MethodHandleCache.declaredField(c, "mirrorEditFoldingPane"); }\n'
            "}\n",
            "hardcoded host reflection member 'mirrorEditFoldingPane'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/MethodHandleCacheDeclaredFieldUpBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.MethodHandleCache;\n"
            "final class MethodHandleCacheDeclaredFieldUpBad {\n"
            '    Object m(Class<?> c) throws Exception { return MethodHandleCache.declaredFieldUp(c, "currentSubTool"); }\n'
            "}\n",
            "hardcoded host reflection member 'currentSubTool'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/MethodHandleCacheOverloadsKotlinSyntheticBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.MethodHandleCache;\n"
            "final class MethodHandleCacheOverloadsKotlinSyntheticBad {\n"
            '    Object m(Class<?> c) { return MethodHandleCache.overloads(c, "repaintCanvas$default", 3); }\n'
            "}\n",
            "hardcoded Kotlin synthetic host member 'repaintCanvas$default'",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/MethodHandleCacheDeclaredOverloadsKotlinSyntheticBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.core.reflect.MethodHandleCache;\n"
            "final class MethodHandleCacheDeclaredOverloadsKotlinSyntheticBad {\n"
            '    private static final String COMP = "createWidgetMirrorEditForMeshEdit$createComp";\n'
            "    Object m(Class<?> c) { return MethodHandleCache.declaredOverloads(c, COMP, 2); }\n"
            "}\n",
            "hardcoded Kotlin synthetic host member 'createWidgetMirrorEditForMeshEdit$createComp' via constant COMP",
        ),
    ]
    for rel_path, content, expected in bad_samples:
        write(root, rel_path, content)
        res = run(root, "host-mapping-externalization")
        assert res.returncode == 1, f"{rel_path} must fail, got:\n{res.stdout}"
        assert expected in res.stdout, f"expected {expected!r} in:\n{res.stdout}"
        (root / rel_path).unlink()

    # Standard JDK/library members (including third-party WebSocket send) and hostSymbol(...) lookups must pass.
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/LongHostMemberOk.java",
        "package dev.turboism.sample;\n"
        "import dev.turboism.core.reflect.HostHandleBinder;\n"
        "import dev.turboism.core.reflect.MethodHandleCache;\n"
        "final class LongHostMemberOk {\n"
        "    Object ok(Class<?> c) throws Exception {\n"
        '        HostHandleBinder.publicMethod(c, "getName");\n'
        '        MethodHandleCache.method(c, "send", String.class);\n'
        '        MethodHandleCache.overloads(c, hostSymbol("cEUpdateManager.repaintCanvasDefault"), 3);\n'
        '        return HostHandleBinder.publicMethod(c, hostSymbol("textureManager.getTextureAtlases"));\n'
        "    }\n"
        "    static String hostSymbol(String k) { return k; }\n"
        "}\n",
    )
    ok = run(root, "host-mapping-externalization")
    assert ok.returncode == 0, (
        f"standard library and hostSymbol lookups must pass, got:\n{ok.stdout}"
    )


def case_adapter_reflection_guardrail_rejects_legacy_facades_class_for_name_and_reflective_invoke(
    root: Path,
) -> None:
    """adapter-reflection-guardrail blocks legacy facades, Class.forName, Method.invoke, and Constructor.newInstance."""
    samples = [
        (
            "LegacyReflectAccessBad.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "import dev.turboism.core.reflect.ReflectAccess;\n"
            "final class LegacyReflectAccessBad {\n"
            '    Object m(Class<?> c) throws Exception { return ReflectAccess.publicMethod(c, "getName"); }\n'
            "}\n",
            "legacy reflection facade",
        ),
        (
            "LegacyReflectHandlesBad.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "import dev.turboism.core.reflect.ReflectHandles;\n"
            "final class LegacyReflectHandlesBad {\n"
            '    Object m(Class<?> c) { return ReflectHandles.zeroArgMember(c, "getName"); }\n'
            "}\n",
            "legacy reflection facade",
        ),
        (
            "RawClassForNameBad.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "final class RawClassForNameBad {\n"
            '    Class<?> load(ClassLoader cl) throws Exception { return Class.forName("java.lang.String", false, cl); }\n'
            "}\n",
            "direct Class.forName(...)",
        ),
        (
            "ReflectiveMethodInvokeBad.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "import java.lang.reflect.Method;\n"
            "final class ReflectiveMethodInvokeBad {\n"
            "    Object call(Method target, Object receiver) throws Exception { return target.invoke(receiver); }\n"
            "}\n",
            "direct Method.invoke(...)",
        ),
        (
            "ReflectiveCtorNewInstanceBad.java",
            "package dev.turboism.adapter.cubism.sample;\n"
            "import java.lang.reflect.Constructor;\n"
            "final class ReflectiveCtorNewInstanceBad {\n"
            "    Object create(Constructor<?> ctor) throws Exception { return ctor.newInstance(); }\n"
            "}\n",
            "direct Constructor.newInstance(...)",
        ),
    ]
    for filename, content, expected_snippet in samples:
        rel_path = f"runtime/src/main/java/dev/turboism/adapter/cubism/sample/{filename}"
        write(root, rel_path, content)
        res = run(root, "adapter-reflection-guardrail")
        assert res.returncode == 1, f"{filename} must be rejected, got:\n{res.stdout}"
        assert expected_snippet in res.stdout, f"expected {expected_snippet!r} in:\n{res.stdout}"
        assert "HostHandleBinder" in res.stdout or "HostClassCache" in res.stdout, (
            f"expected HostHandleBinder/HostClassCache guidance in:\n{res.stdout}"
        )
        (root / rel_path).unlink()


def case_protected_api_declarations(root: Path) -> None:
    """Protected nested types, constructors, methods, fields, and tags are scanned like public API."""
    (root / "sdk/src/main/java/dev/turboism/sample/Sample.java").unlink()
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/ProtectedGaps.java",
        """package dev.turboism.sample;

/** Documented outer base class. */
public abstract class ProtectedGaps {

    protected int undocumentedField;

    protected ProtectedGaps(int seed) {
        this.undocumentedField = seed;
    }

    protected int compute(int value) {
        return value + 1;
    }

    /** Missing param and return tags on protected method. */
    protected String format(int value) {
        return Integer.toString(value);
    }

    /** Missing param tag on protected constructor. */
    protected ProtectedGaps(int a, int b) {
        this.undocumentedField = a + b;
    }

    @Override
    protected Object clone() throws CloneNotSupportedException {
        return super.clone();
    }

    protected static class NestedProtected {

        protected int nestedMethod() {
            return 1;
        }
    }
}
""",
    )
    # Package-private outer class hides its protected members from public/protected Javadoc reachability.
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/PackagePrivateOuter.java",
        """package dev.turboism.sample;

abstract class PackagePrivateOuter {
    protected int hiddenField;
    protected PackagePrivateOuter() {}
    protected int hiddenMethod(int x) { return x; }
    protected static class HiddenNested {
        protected void hiddenNestedMethod() {}
    }
}
""",
    )

    type_method = run(root, "javadoc")
    assert type_method.returncode == 1, "undocumented protected types and methods must fail"
    assert "NestedProtected" in type_method.stdout
    assert "compute" in type_method.stdout
    assert "nestedMethod" in type_method.stdout
    assert "clone" not in type_method.stdout, "@Override protected method must stay exempt"
    assert "PackagePrivateOuter" not in type_method.stdout
    assert "HiddenNested" not in type_method.stdout
    assert "hiddenMethod" not in type_method.stdout

    ctors = run(root, "javadoc-constructors")
    assert ctors.returncode == 1, "undocumented protected constructor must fail"
    assert "ProtectedGaps.java:8" in ctors.stdout
    assert "PackagePrivateOuter" not in ctors.stdout

    members = run(root, "javadoc-members")
    assert members.returncode == 1, "undocumented protected field must fail"
    assert "undocumentedField" in members.stdout
    assert "hiddenField" not in members.stdout

    tags = run(root, "javadoc-tags")
    assert tags.returncode == 1, "missing @param/@return tags on protected declarations must fail"
    assert "missing @param tag for format(value)" in tags.stdout
    assert "missing @return tag for format" in tags.stdout
    assert "missing @param tag for ProtectedGaps(a)" in tags.stdout
    assert "missing @param tag for ProtectedGaps(b)" in tags.stdout

    # Replacing with a fully documented protected API must pass all Javadoc rules.
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/ProtectedGaps.java",
        """package dev.turboism.sample;

/** Documented outer base class. */
public abstract class ProtectedGaps {

    /** Documented protected field. */
    protected int documentedField;

    /**
     * Documented protected constructor.
     *
     * @param seed initial value
     */
    protected ProtectedGaps(int seed) {
        this.documentedField = seed;
    }

    /**
     * Documented protected method.
     *
     * @param value input value
     * @return incremented value
     */
    protected int compute(int value) {
        return value + 1;
    }

    @Override
    protected Object clone() throws CloneNotSupportedException {
        return super.clone();
    }

    /** Documented protected nested type. */
    protected static class NestedProtected {

        /**
         * Documented nested protected method.
         *
         * @return constant value
         */
        protected int nestedMethod() {
            return 1;
        }
    }
}
""",
    )
    clean = run(root, "javadoc,javadoc-constructors,javadoc-members,javadoc-tags")
    assert clean.returncode == 0, f"fully documented protected API must pass, got:\n{clean.stdout}"


def case_no_timers_scans_nested_shared_plugin_sources(root: Path) -> None:
    clean_main = "plugins/shared/settings-binding/src/main/java/dev/turboism/plugin/settingsbinding/CleanShared.java"
    test_only = "plugins/shared/settings-binding/src/test/java/dev/turboism/plugin/settingsbinding/SharedTimerTest.java"
    write(
        root,
        clean_main,
        "package dev.turboism.plugin.settingsbinding;\n"
        "public final class CleanShared {\n"
        "    int compute(int x) { return x + 1; }\n"
        "}\n",
    )
    write(
        root,
        test_only,
        "package dev.turboism.plugin.settingsbinding;\n"
        "public final class SharedTimerTest {\n"
        "    void test() throws InterruptedException { Thread.sleep(1); }\n"
        "}\n",
    )
    clean_result = run(root, "no-timers")
    assert clean_result.returncode == 0, (
        f"clean nested shared plugin source and test must pass no-timers, got:\n{clean_result.stdout}"
    )

    bad_main = "plugins/shared/declarative-mesh/src/main/java/dev/turboism/plugin/declarativemesh/PollingSharedBad.java"
    write(
        root,
        bad_main,
        "package dev.turboism.plugin.declarativemesh;\n"
        "import javax.swing.Timer;\n"
        "public final class PollingSharedBad {\n"
        "    Timer create() { return new Timer(16, e -> {}); }\n"
        "}\n",
    )
    bad_result = run(root, "no-timers")
    assert bad_result.returncode == 1, (
        f"forbidden timer in plugins/shared/<lib>/src/main/java must fail no-timers, got:\n{bad_result.stdout}"
    )
    assert bad_main in bad_result.stdout, f"expected {bad_main} in output:\n{bad_result.stdout}"


def case_host_mapping_scans_nested_shared_plugin_sources(root: Path) -> None:
    clean_main = "plugins/shared/psd/src/main/java/dev/turboism/plugin/psd/CleanPsdShared.java"
    test_only = (
        "plugins/shared/psd/src/test/java/dev/turboism/plugin/psd/PsdSharedHostFixtureTest.java"
    )
    write(
        root,
        clean_main,
        "package dev.turboism.plugin.psd;\n"
        "public final class CleanPsdShared {\n"
        '    static final String EXTENSION = "psd";\n'
        "}\n",
    )
    write(
        root,
        test_only,
        "package dev.turboism.plugin.psd;\n"
        "public final class PsdSharedHostFixtureTest {\n"
        '    static final String FIXTURE = "com/live2d/cubism/h";\n'
        "}\n",
    )
    clean_result = run(root, "host-mapping-externalization")
    assert clean_result.returncode == 0, (
        f"clean nested shared plugin source and test must pass host-mapping-externalization, got:\n{clean_result.stdout}"
    )

    bad_main = (
        "plugins/shared/psd/src/main/java/dev/turboism/plugin/psd/HardcodedHostSharedBad.java"
    )
    write(
        root,
        bad_main,
        "package dev.turboism.plugin.psd;\n"
        "public final class HardcodedHostSharedBad {\n"
        '    static final String OBFUSCATED = "com/live2d/cubism/h";\n'
        "}\n",
    )
    bad_result = run(root, "host-mapping-externalization")
    assert bad_result.returncode == 1, (
        "hardcoded host mapping in plugins/shared/<lib>/src/main/java must fail "
        f"host-mapping-externalization, got:\n{bad_result.stdout}"
    )
    assert bad_main in bad_result.stdout, f"expected {bad_main} in output:\n{bad_result.stdout}"


def case_shared_utils_rejects_unexempted_duplication(root: Path) -> None:
    """shared-utils rejects raw ATOMIC_MOVE, raw MessageDigest.getInstance, and handwritten JSON parsers."""
    atomic_bad = "plugins/sample/src/main/java/dev/turboism/plugin/sample/BadMove.java"
    write(
        root,
        atomic_bad,
        "package dev.turboism.plugin.sample;\n"
        "import java.nio.file.Files;\n"
        "import java.nio.file.Path;\n"
        "import java.nio.file.StandardCopyOption;\n"
        "final class BadMove {\n"
        "    static void move(Path a, Path b) throws Exception {\n"
        "        Files.move(a, b, StandardCopyOption.ATOMIC_MOVE);\n"
        "    }\n"
        "}\n",
    )
    sha_bad = "runtime/src/main/java/dev/turboism/sample/BadSha.java"
    write(
        root,
        sha_bad,
        "package dev.turboism.sample;\n"
        "import java.security.MessageDigest;\n"
        "final class BadSha {\n"
        "    static byte[] hash(byte[] in) throws Exception {\n"
        '        return MessageDigest.getInstance("SHA-256").digest(in);\n'
        "    }\n"
        "}\n",
    )
    json_bad = "plugins/sample/src/main/java/dev/turboism/plugin/sample/BadJson.java"
    write(
        root,
        json_bad,
        "package dev.turboism.plugin.sample;\n"
        "final class BadJson {\n"
        "    private static final class JsonParser {}\n"
        "}\n",
    )
    delete_bad = "runtime/src/main/java/dev/turboism/sample/BadDelete.java"
    write(
        root,
        delete_bad,
        "package dev.turboism.sample;\n"
        "import java.nio.file.Files;\n"
        "import java.nio.file.Path;\n"
        "final class BadDelete {\n"
        "    private static void deleteRecursively(Path root) throws Exception {\n"
        "        Files.deleteIfExists(root);\n"
        "    }\n"
        "}\n",
    )
    delete_delegate_ok = "runtime/src/main/java/dev/turboism/sample/DelegatingDelete.java"
    write(
        root,
        delete_delegate_ok,
        "package dev.turboism.sample;\n"
        "import dev.turboism.core.io.RecursiveDeletes;\n"
        "import java.nio.file.Path;\n"
        "final class DelegatingDelete {\n"
        "    static void deleteRecursively(Path root) throws Exception {\n"
        "        RecursiveDeletes.delete(root, RecursiveDeletes.ErrorPolicy.FAIL_FAST);\n"
        "    }\n"
        "}\n",
    )
    comment_ok = "plugins/sample/src/main/java/dev/turboism/plugin/sample/CommentOnly.java"
    write(
        root,
        comment_ok,
        "package dev.turboism.plugin.sample;\n"
        '// StandardCopyOption.ATOMIC_MOVE and MessageDigest.getInstance("SHA-256") in comments\n'
        "final class CommentOnly {}\n",
    )

    result = run(root, "shared-utils")
    assert result.returncode == 1, f"expected shared-utils failure, got:\n{result.stdout}"
    for path in (atomic_bad, sha_bad, json_bad, delete_bad):
        assert path in result.stdout, f"expected {path} in output:\n{result.stdout}"
    assert delete_delegate_ok not in result.stdout, (
        f"delegating wrapper must be ignored:\n{result.stdout}"
    )
    assert comment_ok not in result.stdout, f"comments must be ignored:\n{result.stdout}"


def case_shared_utils_allowlist_and_stale_entry_rejection(root: Path) -> None:
    """shared-utils honors exact allowlist counts and fails closed on stale or exceeded entries."""
    allowed = "runtime/src/main/java/dev/turboism/sample/AllowedMove.java"
    write(
        root,
        allowed,
        "package dev.turboism.sample;\n"
        "import java.nio.file.Files;\n"
        "import java.nio.file.Path;\n"
        "import java.nio.file.StandardCopyOption;\n"
        "final class AllowedMove {\n"
        "    static void move(Path a, Path b) throws Exception {\n"
        "        Files.move(a, b, StandardCopyOption.ATOMIC_MOVE);\n"
        "    }\n"
        "}\n",
    )
    write(
        root,
        "scripts/test/shared-utils-guardrail-allowlist.json",
        '{"entries": {"'
        + allowed
        + '": {"category": "directory-atomic-move", "max_matches": 1, "rationale": "Directory rename."}}}\n',
    )
    ok_result = run(root, "shared-utils")
    assert ok_result.returncode == 0, f"allowlisted entry should pass:\n{ok_result.stdout}"

    # Stale max_matches (2 instead of 1) must fail closed.
    write(
        root,
        "scripts/test/shared-utils-guardrail-allowlist.json",
        '{"entries": {"'
        + allowed
        + '": {"category": "directory-atomic-move", "max_matches": 2, "rationale": "Directory rename."}}}\n',
    )
    stale_count = run(root, "shared-utils")
    assert stale_count.returncode == 1, f"stale max_matches must fail:\n{stale_count.stdout}"
    assert "stale shared-utils allowlist max_matches" in stale_count.stdout

    # Stale entry pointing to a non-matching file must fail closed.
    write(
        root,
        "scripts/test/shared-utils-guardrail-allowlist.json",
        '{"entries": {"'
        + allowed
        + '": {"category": "directory-atomic-move", "max_matches": 1, "rationale": "Directory rename."},'
        ' "runtime/src/main/java/dev/turboism/sample/Gone.java":'
        ' {"category": "directory-atomic-move", "max_matches": 1, "rationale": "Removed."}}}\n',
    )
    stale_entry = run(root, "shared-utils")
    assert stale_entry.returncode == 1, f"stale allowlist entry must fail:\n{stale_entry.stdout}"
    assert "stale shared-utils allowlist entry" in stale_entry.stdout


def case_python_docstrings_covers_turboism_dev_and_sdk_api(root: Path) -> None:
    """Verify python-runtime-docstrings rejects undocumented public defs in turboism_dev and sdk-api."""
    write(
        root,
        "scripts/turboism_dev/sample_util.py",
        '"""Sample dev helper."""\ndef missing_doc() -> int:\n    return 1\n',
    )
    write(
        root,
        "scripts/sdk-api/sample_compat.py",
        '"""Sample compat helper."""\nclass MissingClassDoc:\n    pass\n',
    )
    res = run(root, "python-runtime-docstrings")
    assert res.returncode == 1, (
        f"expected failure, got rc={res.returncode}\n{res.stdout}\n{res.stderr}"
    )
    assert "scripts/turboism_dev/sample_util.py" in res.stdout, res.stdout
    assert "missing_doc" in res.stdout, res.stdout
    assert "scripts/sdk-api/sample_compat.py" in res.stdout, res.stdout
    assert "MissingClassDoc" in res.stdout, res.stdout

    write(
        root,
        "scripts/turboism_dev/sample_util.py",
        '"""Sample dev helper."""\ndef missing_doc() -> int:\n    """Documented."""\n    return 1\n',
    )
    write(
        root,
        "scripts/sdk-api/sample_compat.py",
        '"""Sample compat helper."""\nclass MissingClassDoc:\n    """Documented."""\n    pass\n',
    )
    res = run(root, "python-runtime-docstrings")
    assert res.returncode == 0, f"expected pass once documented:\n{res.stdout}\n{res.stderr}"


def case_python_docstrings_covers_all_scripts_module_docstrings_and_ratchet(root: Path) -> None:
    """Verify python-runtime-docstrings covers all non-test scripts/, enforces module docstrings, and ratchets symbols by directory."""
    # Test files under scripts/test/ and test_*.py must be excluded.
    write(root, "scripts/test/test_ignored.py", "def ignored_fn() -> int:\n    return 1\n")
    write(root, "scripts/release/test_ignored.py", "def ignored_rel() -> int:\n    return 1\n")

    # Missing module docstring fails in both strict and --ratchet modes.
    write(
        root,
        "scripts/release/no_mod_doc.py",
        'def documented_fn() -> int:\n    """Has doc."""\n    return 1\n',
    )
    strict_mod = run(root, "python-runtime-docstrings")
    assert strict_mod.returncode == 1, (
        f"expected strict failure on missing module docstring:\n{strict_mod.stdout}"
    )
    assert "missing Python module docstring: scripts/release/no_mod_doc.py:1" in strict_mod.stdout

    ratchet_mod = run(
        root,
        "python-runtime-docstrings",
        ["--ratchet", "--python-docstring-backlog-maximums", '{"release": 0}'],
    )
    assert ratchet_mod.returncode == 1, (
        f"missing module docstring must fail even in --ratchet mode:\n{ratchet_mod.stdout}"
    )
    assert "missing Python module docstring" in ratchet_mod.stdout

    # Add module docstring, add 1 undocumented public function in scripts/release/ and 1 in scripts/<root>.
    write(
        root,
        "scripts/release/no_mod_doc.py",
        '"""Release helper."""\n\ndef undoc_release_fn() -> int:\n    return 1\n',
    )
    write(
        root,
        "scripts/root_helper.py",
        '"""Root helper."""\n\ndef undoc_root_fn() -> int:\n    return 1\n',
    )

    # Matching ceilings pass in --ratchet mode.
    hold = run(
        root,
        "python-runtime-docstrings",
        ["--ratchet", "--python-docstring-backlog-maximums", '{"<root>": 1, "release": 1}'],
    )
    assert hold.returncode == 0, (
        f"expected ratchet pass at exact counts:\n{hold.stdout}\n{hold.stderr}"
    )

    # Exceeding ceiling fails closed.
    exceed = run(
        root,
        "python-runtime-docstrings",
        ["--ratchet", "--python-docstring-backlog-maximums", '{"<root>": 1, "release": 0}'],
    )
    assert exceed.returncode == 1, f"expected ratchet failure on overflow:\n{exceed.stdout}"
    assert "scripts/release" in exceed.stdout

    # Stale ceiling (measured < recorded) fails closed.
    stale = run(
        root,
        "python-runtime-docstrings",
        ["--ratchet", "--python-docstring-backlog-maximums", '{"<root>": 2, "release": 1}'],
    )
    assert stale.returncode == 1, f"expected ratchet failure on stale ceiling:\n{stale.stdout}"
    assert "PYTHON_DOCSTRING_BACKLOG_BY_DIR['<root>']" in stale.stdout

    # --tighten-ratchet lowers PYTHON_DOCSTRING_BACKLOG_BY_DIR in place and refuses increases.
    checker_copy = root / "scripts/test/check_code_quality.py"
    checker_copy.parent.mkdir(parents=True, exist_ok=True)
    checker_copy.write_text(
        "PYTHON_DOCSTRING_BACKLOG_BY_DIR: dict[str, int] = {\n"
        '    "<root>": 2,\n'
        '    "release": 1,\n'
        "}\n",
        encoding="utf-8",
    )
    tighten = run(root, "python-runtime-docstrings", ["--tighten-ratchet"])
    assert tighten.returncode == 0, (
        f"expected tighten-ratchet pass:\n{tighten.stdout}\n{tighten.stderr}"
    )
    assert '"<root>": 1' in checker_copy.read_text(encoding="utf-8")

    # Regression refuses to raise ceiling.
    write(
        root,
        "scripts/root_helper.py",
        '"""Root helper."""\n\ndef undoc_root_fn() -> int:\n    return 1\n\n'
        "def undoc_root_fn2() -> int:\n    return 2\n",
    )
    refused = run(root, "python-runtime-docstrings", ["--tighten-ratchet"])
    assert refused.returncode == 1, f"expected tighten-ratchet refusal:\n{refused.stdout}"
    assert "refusing to raise PYTHON_DOCSTRING_BACKLOG_BY_DIR['<root>']" in refused.stdout


def case_python_docstrings_covers_packaging_plugins_testing(root: Path) -> None:
    """Verify python-runtime-docstrings covers packaging/, plugins/, and testing/ while excluding validation/."""
    # validation/ remains excluded from active docstring scans.
    write(root, "validation/legacy_probe.py", "def ignored_probe() -> int:\n    return 1\n")

    # Missing module docstring in packaging/ fails closed in both strict and --ratchet modes.
    write(
        root,
        "packaging/windows-installer/no_mod_doc.py",
        'def documented_fn() -> int:\n    """Has doc."""\n    return 1\n',
    )
    ratchet_mod = run(
        root,
        "python-runtime-docstrings",
        ["--ratchet", "--python-docstring-backlog-maximums", '{"packaging": 0}'],
    )
    assert ratchet_mod.returncode == 1, (
        f"missing module docstring in packaging/ must fail in --ratchet mode:\n{ratchet_mod.stdout}"
    )
    assert (
        "missing Python module docstring: packaging/windows-installer/no_mod_doc.py:1"
        in ratchet_mod.stdout
    )

    # Add module docstrings + 1 undocumented public function in each of packaging/, plugins/, testing/.
    write(
        root,
        "packaging/windows-installer/no_mod_doc.py",
        '"""Installer helper."""\n\ndef undoc_pkg_fn() -> int:\n    return 1\n',
    )
    write(
        root,
        "plugins/sample-plugin/artwork/gen.py",
        '"""Plugin artwork."""\n\ndef undoc_plugin_fn() -> int:\n    return 1\n',
    )
    write(
        root,
        "testing/host-validation/bench.py",
        '"""Benchmark helper."""\n\ndef undoc_testing_fn() -> int:\n    return 1\n',
    )

    hold = run(
        root,
        "python-runtime-docstrings",
        [
            "--ratchet",
            "--python-docstring-backlog-maximums",
            '{"packaging": 1, "plugins": 1, "testing": 1}',
        ],
    )
    assert hold.returncode == 0, (
        f"expected ratchet pass at exact counts:\n{hold.stdout}\n{hold.stderr}"
    )

    exceed = run(
        root,
        "python-runtime-docstrings",
        [
            "--ratchet",
            "--python-docstring-backlog-maximums",
            '{"packaging": 1, "plugins": 0, "testing": 1}',
        ],
    )
    assert exceed.returncode == 1, f"expected ratchet failure on overflow:\n{exceed.stdout}"
    assert "plugins/" in exceed.stdout

    stale = run(
        root,
        "python-runtime-docstrings",
        [
            "--ratchet",
            "--python-docstring-backlog-maximums",
            '{"packaging": 2, "plugins": 1, "testing": 1}',
        ],
    )
    assert stale.returncode == 1, f"expected ratchet failure on stale ceiling:\n{stale.stdout}"
    assert "PYTHON_DOCSTRING_BACKLOG_BY_DIR['packaging']" in stale.stdout


def case_shared_utils_rejects_python_duplicate_helpers(root: Path) -> None:
    """Verify shared-utils rejects duplicate Python sha256, comment-stripping, and JSON helpers."""
    write(
        root,
        "scripts/dup_helper.py",
        (
            "import hashlib\n"
            "import json\n"
            "from pathlib import Path\n\n"
            "def sha256_file(path: Path) -> str:\n"
            "    return hashlib.sha256(path.read_bytes()).hexdigest()\n\n"
            "def strip_java_comments(text: str) -> str:\n"
            "    return text\n\n"
            "def mask_java_source(text: str):\n"
            "    return text, []\n\n"
            "def read_json(path: Path):\n"
            "    return json.loads(path.read_text(encoding='utf-8'))\n"
        ),
    )
    res = run(root, "shared-utils")
    assert res.returncode == 1, (
        f"expected failure, got rc={res.returncode}\n{res.stdout}\n{res.stderr}"
    )
    assert "turboism_dev.hashing" in res.stdout, res.stdout
    assert "turboism_dev.java_source" in res.stdout, res.stdout
    assert "mask_java_source" in res.stdout, res.stdout
    assert "turboism_dev.json_io" in res.stdout, res.stdout

    # Preview scripts are enforced by shared-utils just like other production scripts.
    (root / "scripts/dup_helper.py").unlink()
    write(
        root,
        "scripts/preview/standalone_probe.py",
        "import hashlib\ndef sha256_file(p):\n    return hashlib.sha256(p.read_bytes()).hexdigest()\n",
    )
    res = run(root, "shared-utils")
    assert res.returncode == 1, (
        f"expected failure for duplicate helper in scripts/preview:\n{res.stdout}\n{res.stderr}"
    )
    assert "scripts/preview/standalone_probe.py" in res.stdout, res.stdout

    # Canonical turboism_dev modules and test files remain exempt.
    (root / "scripts/preview/standalone_probe.py").unlink()
    write(
        root,
        "scripts/test/test_helper_fixture.py",
        "import hashlib\ndef sha256_file(p):\n    return hashlib.sha256(p.read_bytes()).hexdigest()\n",
    )
    res = run(root, "shared-utils")
    assert res.returncode == 0, f"expected pass for test files:\n{res.stdout}\n{res.stderr}"
