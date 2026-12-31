#!/usr/bin/env python3
"""Self-test for check_code_quality.py: every rule must fail closed on a seeded violation."""

from __future__ import annotations

import importlib.util
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path
from unittest import mock

CHECKER = Path(__file__).resolve().parent / "check_code_quality.py"

DOCUMENTED_TYPE = """package dev.turboism.sample;

/** Documented sample. */
public final class Sample {

    /** Documented method. */
    public int value() {
        return 1;
    }

    @Override
    public String toString() {
        return "sample";
    }
}
"""

UNDOCUMENTED_TYPE = """package dev.turboism.sample;

public final class Undocumented {

    /** Documented method. */
    public int value() {
        return 1;
    }
}
"""

UNDOCUMENTED_METHOD = """package dev.turboism.sample;

/** Documented sample. */
public final class Partial {

    public int value() {
        return 1;
    }
}
"""

# Interface members are public without the keyword: implicit, default and static
# methods are all public API, while a private helper is not. Only the class-level
# Javadoc exists, so implicit(), defaulted() and utility() must be reported.
INTERFACE_GAPS = """package dev.turboism.sample;

/** Documented contract. */
public interface Contract {

    void implicit();

    default int defaulted() {
        return 1;
    }

    static void utility() {
    }

    private void hidden() {
    }
}
"""

DOCUMENTED_INTERFACE = """package dev.turboism.sample;

/** Documented contract. */
public interface Contract {

    /** Documented method. */
    void implicit();

    /** Documented method. */
    default int defaulted() {
        return 1;
    }

    private void hidden() {
    }

    /** Documented nested type. */
    class Nested {
    }
}
"""

# An ordinary block comment is not a doc comment; neither the type nor the
# method may count it as Javadoc.
BLOCK_COMMENTS = """package dev.turboism.sample;

/* An ordinary block comment is not Javadoc. */
public final class Blocked {

    /* Also not Javadoc. */
    public int value() {
        return 1;
    }
}
"""

# Comment-shaped text inside a string literal is not documentation.
STRING_LITERAL = """package dev.turboism.sample;

/** Documented. */
public final class Stringy {

    static final String FAKE = "/** not documentation */";

    public int value() {
        return 1;
    }
}
"""

# Javadoc belongs to the declaration it precedes; first()'s comment does not
# cover second().
PRIOR_MEMBER_DOC = """package dev.turboism.sample;

/** Documented. */
public final class Prior {

    /** Only documents first(). */
    public int first() {
        return 1;
    }

    public int second() {
        return 2;
    }
}
"""

# A public nested type inside a public top-level type is public API: both the
# undocumented nested type and its undocumented public method must be reported.
NESTED_GAPS = """package dev.turboism.sample;

/** Documented outer. */
public final class Outer {

    public static final class Inner {

        public int value() {
            return 1;
        }
    }
}
"""

# Nested types inside an interface are implicitly public static.
INTERFACE_NESTED_GAP = """package dev.turboism.sample;

/** Documented contract. */
public interface Contract {

    class Nested {

        public int value() {
            return 1;
        }
    }
}
"""

# Package-private declarations are not public API; their members are not
# publicly reachable either, even when declared public.
PACKAGE_PRIVATE = """package dev.turboism.sample;

final class Internal {

    public int value() {
        return 1;
    }

    public static class Nested {

        public int inner() {
            return 2;
        }
    }
}
"""

# The @Override exemption also applies to the java.lang.Override spelling.
QUALIFIED_OVERRIDE = """package dev.turboism.sample;

/** Documented. */
public final class Qualified {

    @java.lang.Override
    public String toString() {
        return "q";
    }
}
"""

# Generic signatures and annotations may span multiple lines; a real Javadoc
# comment still documents the declaration.
MULTILINE_DOCUMENTED = """package dev.turboism.sample;

import java.util.List;
import java.util.Map;

/** Documented. */
public final class Generics {

    /** Documented. */
    public <
            T extends Comparable<T>,
            R extends List<T>>
        Map<T, R> convert(
            T input,
            R other) {
        return null;
    }

    /** Documented. */
    @SuppressWarnings(
        "unchecked")
    @Deprecated
    public int value() {
        return 0;
    }
}
"""

# An undocumented public method whose signature spans lines must still be found.
MULTILINE_UNDOCUMENTED = """package dev.turboism.sample;

/** Documented. */
public final class Generics {

    public <
            T extends Comparable<T>>
        T pick(
            T input) {
        return input;
    }
}
"""

# Annotation-type elements are implicitly public interface methods.
ANNOTATION_ELEMENT_GAP = """package dev.turboism.sample;

/** Documented annotation. */
public @interface Marker {

    String value();
}
"""

# Enum, record and sealed declarations follow the same rule: the type and its
# public methods need Javadoc; fields and constructors are not new targets.
JAVA17_SHAPES = """package dev.turboism.sample;

/** Documented. */
public enum Level {
    /** Documented. */
    HIGH,
    /** Documented. */
    LOW;

    /** Documented. */
    public int rank() {
        return 0;
    }
}
"""

RECORD_GAP = """package dev.turboism.sample;

/** Documented. */
public record Point(int x, int y) {

    public int sum() {
        return x + y;
    }
}
"""

SEALED_TREE = """package dev.turboism.sample;

/** Documented. */
public sealed interface Shape permits Circle {

    /** Documented. */
    void draw();
}

final class Circle implements Shape {

    @Override
    public void draw() {
    }
}
"""

BROKEN_SOURCE = """package dev.turboism.sample;

public final class Broken {
    public int value( {
}
"""


def run(
    root: Path,
    rules: str,
    extra: list[str] | None = None,
    env: dict[str, str] | None = None,
) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, str(CHECKER), str(root), "--rules", rules] + (extra or []),
        capture_output=True,
        text=True,
        env=env,
    )


def write(root: Path, relative: str, text: str) -> None:
    path = root / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


def case_clean_baseline(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Sample.java", DOCUMENTED_TYPE)
    result = run(root, "javadoc,naming,assets,edt-dispatch,controlchars")
    assert result.returncode == 0, f"clean tree must pass, got:\n{result.stdout}"
    assert "@Override" not in result.stdout


def case_undocumented_type(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Undocumented.java", UNDOCUMENTED_TYPE)
    result = run(root, "javadoc")
    assert result.returncode == 1, "undocumented public type must fail"
    assert "undocumented public type Undocumented" in result.stdout


def case_undocumented_method(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Partial.java", UNDOCUMENTED_METHOD)
    result = run(root, "javadoc")
    assert result.returncode == 1, "undocumented public method must fail"
    assert "undocumented public method value" in result.stdout


def case_interface_implicit_default_and_static_methods(root: Path) -> None:
    """Interface methods are public without the keyword; a private helper is not."""
    write(root, "sdk/src/main/java/dev/turboism/sample/Contract.java", INTERFACE_GAPS)
    result = run(root, "javadoc")
    assert result.returncode == 1, "undocumented interface methods must fail"
    assert result.stdout.count("undocumented public method") == 3
    assert (
        "undocumented public method implicit: sdk/src/main/java/dev/turboism/sample/Contract.java:6"
        in result.stdout
    )
    assert (
        "undocumented public method defaulted: sdk/src/main/java/dev/turboism/sample/Contract.java:8"
        in result.stdout
    )
    assert (
        "undocumented public method utility: sdk/src/main/java/dev/turboism/sample/Contract.java:12"
        in result.stdout
    )
    assert "hidden" not in result.stdout


def case_documented_interface(root: Path) -> None:
    """Documented implicit/default members pass; private interface helpers need no doc."""
    write(root, "sdk/src/main/java/dev/turboism/sample/Contract.java", DOCUMENTED_INTERFACE)
    result = run(root, "javadoc")
    assert result.returncode == 0, f"documented interface must pass, got:\n{result.stdout}"


def case_block_comment_is_not_javadoc(root: Path) -> None:
    """Ordinary /* ... */ comments must not satisfy the Javadoc requirement."""
    write(root, "sdk/src/main/java/dev/turboism/sample/Blocked.java", BLOCK_COMMENTS)
    result = run(root, "javadoc")
    assert result.returncode == 1, "block comments must not count as Javadoc"
    assert (
        "undocumented public type Blocked: sdk/src/main/java/dev/turboism/sample/Blocked.java:4"
        in result.stdout
    )
    assert (
        "undocumented public method value: sdk/src/main/java/dev/turboism/sample/Blocked.java:7"
        in result.stdout
    )


def case_string_literal_is_not_documentation(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Stringy.java", STRING_LITERAL)
    result = run(root, "javadoc")
    assert result.returncode == 1, "comment text inside a string must not count as Javadoc"
    assert "undocumented public method value" in result.stdout


def case_javadoc_is_not_shared_across_declarations(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Prior.java", PRIOR_MEMBER_DOC)
    result = run(root, "javadoc")
    assert result.returncode == 1, "a prior member's Javadoc must not cover the next declaration"
    assert "undocumented public method second" in result.stdout
    assert "undocumented public method first" not in result.stdout


def case_nested_public_type(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Outer.java", NESTED_GAPS)
    result = run(root, "javadoc")
    assert result.returncode == 1, "undocumented public nested type must fail"
    assert (
        "undocumented public type Inner: sdk/src/main/java/dev/turboism/sample/Outer.java:6"
        in result.stdout
    )
    assert (
        "undocumented public method value: sdk/src/main/java/dev/turboism/sample/Outer.java:8"
        in result.stdout
    )


def case_interface_implicit_nested_type(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Contract.java", INTERFACE_NESTED_GAP)
    result = run(root, "javadoc")
    assert result.returncode == 1, "implicitly public nested type in an interface must fail"
    assert (
        "undocumented public type Nested: sdk/src/main/java/dev/turboism/sample/Contract.java:6"
        in result.stdout
    )


def case_package_private_members_are_not_public_api(root: Path) -> None:
    """Members of non-public types are not publicly reachable and need no Javadoc."""
    write(root, "sdk/src/main/java/dev/turboism/sample/Internal.java", PACKAGE_PRIVATE)
    result = run(root, "javadoc")
    assert result.returncode == 0, (
        f"non-public declarations must not be required, got:\n{result.stdout}"
    )


def case_qualified_override_is_exempt(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Qualified.java", QUALIFIED_OVERRIDE)
    result = run(root, "javadoc")
    assert result.returncode == 0, (
        f"java.lang.Override must keep the exemption, got:\n{result.stdout}"
    )


def case_multiline_signature_documented(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Generics.java", MULTILINE_DOCUMENTED)
    result = run(root, "javadoc")
    assert result.returncode == 0, (
        f"multi-line declarations with Javadoc must pass, got:\n{result.stdout}"
    )


def case_multiline_signature_undocumented(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Generics.java", MULTILINE_UNDOCUMENTED)
    result = run(root, "javadoc")
    assert result.returncode == 1, "a multi-line undocumented signature must fail"
    assert (
        "undocumented public method pick: sdk/src/main/java/dev/turboism/sample/Generics.java:6"
        in result.stdout
    )


def case_annotation_type_element(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Marker.java", ANNOTATION_ELEMENT_GAP)
    result = run(root, "javadoc")
    assert result.returncode == 1, "undocumented annotation element must fail"
    assert (
        "undocumented public method value: sdk/src/main/java/dev/turboism/sample/Marker.java:6"
        in result.stdout
    )


def case_java17_declarations(root: Path) -> None:
    """Documented enum/record/sealed shapes pass; an undocumented record method fails."""
    write(root, "sdk/src/main/java/dev/turboism/sample/Level.java", JAVA17_SHAPES)
    write(root, "sdk/src/main/java/dev/turboism/sample/Shape.java", SEALED_TREE)
    result = run(root, "javadoc")
    assert result.returncode == 0, f"documented Java 17 shapes must pass, got:\n{result.stdout}"
    write(root, "sdk/src/main/java/dev/turboism/sample/Point.java", RECORD_GAP)
    result = run(root, "javadoc")
    assert result.returncode == 1, "undocumented record method must fail"
    assert "undocumented public method sum" in result.stdout


def case_parse_error_fails_closed(root: Path) -> None:
    """Unparseable source means the scan cannot be trusted: fail, never zero-gap."""
    write(root, "sdk/src/main/java/dev/turboism/sample/Broken.java", BROKEN_SOURCE)
    result = run(root, "javadoc")
    assert result.returncode != 0, "a parse error must not produce a passing result"
    assert result.returncode != 1 or "Broken.java" not in result.stdout
    assert "Broken.java" in result.stderr


def case_parse_error_fails_closed_in_report(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Broken.java", BROKEN_SOURCE)
    result = run(root, "javadoc", extra=["--report"])
    assert result.returncode != 0, "--report must not mask an unparseable tree as a clean scan"
    assert "Broken.java" in result.stderr


def case_jdk_home_accepts_windows_executable_suffix(root: Path) -> None:
    """Windows JDK homes expose bin/javac.exe and bin/java.exe, not extensionless tools."""
    spec = importlib.util.spec_from_file_location("check_code_quality_under_test", CHECKER)
    assert spec is not None and spec.loader is not None
    checker = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(checker)
    home = root / "fake-jdk"
    (home / "bin").mkdir(parents=True)
    (home / "bin" / "javac.exe").write_bytes(b"")
    (home / "bin" / "java.exe").write_bytes(b"")
    with mock.patch.dict(os.environ, {"TURBOISM_QUALITY_JAVA_HOME": str(home)}, clear=True):
        assert checker._jdk_home() == home
    assert checker._jdk_executable(home, "javac") == home / "bin" / "javac.exe"
    assert checker._jdk_executable(home, "java") == home / "bin" / "java.exe"


def case_missing_jdk_fails_closed(root: Path) -> None:
    """Without a usable JDK the javadoc rule cannot run and must fail closed."""
    env = {"PATH": "/nonexistent-jdk", "TMPDIR": tempfile.gettempdir()}
    result = run(root, "javadoc", env=env)
    assert result.returncode != 0, "a missing JDK must fail closed"
    assert "javac" in result.stderr or "JDK" in result.stderr


def case_missing_jdk_fails_closed_in_report(root: Path) -> None:
    env = {"PATH": "/nonexistent-jdk", "TMPDIR": tempfile.gettempdir()}
    result = run(root, "javadoc", extra=["--report"], env=env)
    assert result.returncode != 0, "--report must not mask a missing JDK as a clean scan"


def case_report_lists_real_findings(root: Path) -> None:
    write(root, "sdk/src/main/java/dev/turboism/sample/Contract.java", INTERFACE_GAPS)
    result = run(root, "javadoc", extra=["--report"])
    assert result.returncode == 0, f"report mode with findings must exit 0, got:\n{result.stderr}"
    assert "javadoc: 3 finding(s)" in result.stdout


def case_version_suffixed_type(root: Path) -> None:
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/ThingManifest52.java",
        "package dev.turboism.sample;\n\n/** Doc. */\npublic final class ThingManifest52 { }\n",
    )
    result = run(root, "naming")
    assert result.returncode == 1, "version-suffixed type name must fail"
    assert "encodes a Cubism version" in result.stdout


def case_version_token_inside_type(root: Path) -> None:
    """A version token embedded anywhere in the name must fail, not only at the suffix."""
    stems = (
        "Cubism52WorkspaceHostProvider",
        "VerifiedCubism5303TextureAtlasLayoutProvider",
        "EditorPartInspector52SelectorContract",
        "ThingManifest520",
        "ThingManifest5203",
        "ThingManifest5302",
        "Manifest5303Thing",
    )
    for stem in stems:
        write(
            root,
            f"runtime/src/main/java/dev/turboism/sample/{stem}.java",
            f"package dev.turboism.sample;\n\n/** Doc. */\npublic final class {stem} {{ }}\n",
        )
    result = run(root, "naming")
    assert result.returncode == 1, "embedded version tokens must fail"
    assert result.stdout.count("encodes a Cubism version") == len(stems)


def case_non_version_digits_pass(root: Path) -> None:
    """Digit runs that are not Cubism-version-shaped must not be flagged."""
    for stem in (
        "Point2",
        "M12ReadSnapshotSource",
        "Utf8PluginCatalog",
        "Sha256Thing",
        "Manifest52030Overflow",
        "Moc5000",
        "V55Component",
        "Moc500Helper",
    ):
        write(
            root,
            f"runtime/src/main/java/dev/turboism/sample/{stem}.java",
            f"package dev.turboism.sample;\n\n/** Doc. */\npublic final class {stem} {{ }}\n",
        )
    result = run(root, "naming")
    assert result.returncode == 0, f"non-version digit names must pass, got:\n{result.stdout}"


def case_version_token_in_declared_type(root: Path) -> None:
    """A version token in any declared type name fails, not only in the file stem."""
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/Helper.java",
        "package dev.turboism.sample;\n\n/** Doc. */\nfinal class Helper {\n"
        "    static final class inner5302 { }\n"
        '    static final String S = "class Fake5302"; // class Fake520\n'
        "}\n",
    )
    result = run(root, "naming")
    assert result.returncode == 1, "a version-shaped declared type name must fail"
    assert result.stdout.count("encodes a Cubism version") == 1


def case_version_token_in_new_production_roots(root: Path) -> None:
    """core-contract/persistence-core/compatibility-policy/event-processor are production roots too."""
    for module in (
        "core/contract",
        "core/persistence",
        "core/compatibility-policy",
        "core/event-processor",
    ):
        write(
            root,
            f"{module}/src/main/java/dev/turboism/sample/ThingManifest52.java",
            "package dev.turboism.sample;\n\n/** Doc. */\npublic final class ThingManifest52 { }\n",
        )
    result = run(root, "naming")
    assert result.returncode == 1, "new production roots must be scanned"
    assert result.stdout.count("encodes a Cubism version") == 4


def case_retired_asset_token(root: Path) -> None:
    write(root, "compatibility/cubism/mapping-packs/draft/cubism-5.3.02-m14-thing.json", "{}\n")
    result = run(root, "assets")
    assert result.returncode == 1, "retired governance token must fail"
    assert "retired governance token" in result.stdout


def case_retired_asset_token_variants(root: Path) -> None:
    """Token variants inside a dash segment or with different case must fail."""
    write(root, "compatibility/cubism/mapping-packs/draft/cubism-5.3.02-x-m14x.json", "{}\n")
    write(root, "compatibility/cubism/mapping-packs/draft/cubism-5.3.02-thing-M15.json", "{}\n")
    result = run(root, "assets")
    assert result.returncode == 1, "retired token variants must fail"
    assert result.stdout.count("retired governance token") == 2


def case_literal_control_character(root: Path) -> None:
    """A raw NUL byte in a Java source must fail; the escaped form must not."""
    path = root / "runtime/src/main/java/dev/turboism/sample/Embedded.java"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(
        b"package dev.turboism.sample;\n\n/** Doc. */\npublic final class Embedded {\n"
        b'    static final String X = "a\x00b";\n}\n'
    )
    result = run(root, "controlchars")
    assert result.returncode == 1, "a literal NUL byte must fail"
    assert "literal control character 0x00 in source: " in result.stdout
    assert "Embedded.java:5" in result.stdout
    path.write_bytes(
        b"package dev.turboism.sample;\n\n/** Doc. */\npublic final class Embedded {\n"
        b'    static final String X = "a\\u0000b";\n}\n'
    )
    result = run(root, "controlchars")
    assert result.returncode == 0, f"an escaped NUL must pass, got:\n{result.stdout}"


def case_control_character_in_script_and_kts(root: Path) -> None:
    """Python and Gradle Kotlin sources are scanned too."""
    script = root / "scripts/tool.py"
    script.parent.mkdir(parents=True, exist_ok=True)
    script.write_bytes(b"MARKER = b'a\x07b'\n")
    kts = root / "gradle/thing.gradle.kts"
    kts.parent.mkdir(parents=True, exist_ok=True)
    kts.write_bytes(b'val marker = "a\x0bb"\n')
    result = run(root, "controlchars")
    assert result.returncode == 1, "control bytes in scripts and kts must fail"
    assert "scripts/tool.py" in result.stdout
    assert "gradle/thing.gradle.kts" in result.stdout


def case_unknown_rule(root: Path) -> None:
    result = run(root, "nonsense")
    assert result.returncode == 2, "unknown rule must fail closed"


def case_direct_invoke_and_wait(root: Path) -> None:
    """A bare invokeAndWait in runtime production code must fail."""
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/Dispatched.java",
        "package dev.turboism.sample;\n\n/** Doc. */\npublic final class Dispatched {\n"
        "    void run() {\n        javax.swing.SwingUtilities.invokeAndWait(() -> { });\n    }\n}\n",
    )
    result = run(root, "edt-dispatch")
    assert result.returncode == 1, "direct invokeAndWait must fail"
    assert "route through EdtDispatch" in result.stdout
    assert "Dispatched.java:6" in result.stdout


def case_plugin_invoke_and_wait_rejected_and_javadoc_allowed(root: Path) -> None:
    """Plugin production invokeAndWait must fail, while Javadoc/comments/strings and plugin tests pass."""
    write(
        root,
        "plugins/perf-stats/src/main/java/dev/turboism/plugin/perfstats/PerfStatsPlugin.java",
        "package dev.turboism.plugin.perfstats;\n\n"
        "/** Host close blocks the calling thread on the Swing EDT (invokeAndWait). */\n"
        "public final class PerfStatsPlugin {\n"
        "    // Another mention of SwingUtilities.invokeAndWait in a line comment.\n"
        '    private static final String DOC = "invokeAndWait";\n'
        "}\n",
    )
    write(
        root,
        "plugins/demo/src/test/java/dev/turboism/plugin/demo/DemoPluginTest.java",
        "package dev.turboism.plugin.demo;\n\n"
        "class DemoPluginTest {\n"
        "    void test() throws Exception {\n"
        "        javax.swing.SwingUtilities.invokeAndWait(() -> { });\n"
        "    }\n"
        "}\n",
    )
    clean = run(root, "edt-dispatch")
    assert clean.returncode == 0, (
        f"Javadoc, comments, strings and plugin tests must pass:\n{clean.stdout}"
    )

    write(
        root,
        "plugins/demo/src/main/java/dev/turboism/plugin/demo/BadPlugin.java",
        "package dev.turboism.plugin.demo;\n\n"
        "/** Doc. */\n"
        "public final class BadPlugin {\n"
        "    void run() throws Exception {\n"
        "        javax.swing.SwingUtilities.invokeAndWait(() -> { });\n"
        "    }\n"
        "}\n",
    )
    write(
        root,
        "plugins/shared/helper/src/main/java/dev/turboism/plugin/shared/BadHelper.java",
        "package dev.turboism.plugin.shared;\n\n"
        "/** Doc. */\n"
        "public final class BadHelper {\n"
        "    void run() throws Exception {\n"
        "        javax.swing.SwingUtilities.invokeAndWait(() -> { });\n"
        "    }\n"
        "}\n",
    )
    bad = run(root, "edt-dispatch")
    assert bad.returncode == 1, "bare invokeAndWait in plugins/**/src/main/java must fail"
    assert "plugins/demo/src/main/java/dev/turboism/plugin/demo/BadPlugin.java:6" in bad.stdout
    assert (
        "plugins/shared/helper/src/main/java/dev/turboism/plugin/shared/BadHelper.java:6"
        in bad.stdout
    )


def case_edt_dispatch_handles_java_text_blocks(root: Path) -> None:
    """Text blocks must not trigger false positives or let /* swallow later invokeAndWait calls."""
    write(
        root,
        "plugins/demo/src/main/java/dev/turboism/plugin/demo/TextBlockClean.java",
        "package dev.turboism.plugin.demo;\n\n"
        "/** Doc. */\n"
        "public final class TextBlockClean {\n"
        '    private static final String DOC = """\n'
        "        SwingUtilities.invokeAndWait(() -> { });\n"
        '        escaped \\"\\"\\" still inside text block invokeAndWait\n'
        '        """;\n'
        "}\n",
    )
    clean = run(root, "edt-dispatch")
    assert clean.returncode == 0, (
        f"invokeAndWait inside a Java text block must pass, got:\n{clean.stdout}"
    )

    write(
        root,
        "plugins/demo/src/main/java/dev/turboism/plugin/demo/TextBlockWithCommentOpen.java",
        "package dev.turboism.plugin.demo;\n\n"
        "/** Doc. */\n"
        "public final class TextBlockWithCommentOpen {\n"
        '    private static final String DOC = """\n'
        "        /* not a real block comment\n"
        '        """;\n'
        "    void run() throws Exception {\n"
        "        javax.swing.SwingUtilities.invokeAndWait(() -> { });\n"
        "    }\n"
        "}\n",
    )
    bad = run(root, "edt-dispatch")
    assert bad.returncode == 1, (
        "/* inside a Java text block must not swallow a real invokeAndWait call later in the file"
    )
    assert (
        "plugins/demo/src/main/java/dev/turboism/plugin/demo/TextBlockWithCommentOpen.java:9"
        in bad.stdout
    ), bad.stdout


def case_invoke_and_wait_exemption_and_async_post(root: Path) -> None:
    """EdtDispatch itself is exempt; invokeLater and non-runtime sources are not scanned."""
    write(
        root,
        "runtime/src/main/java/dev/turboism/ui/host/EdtDispatch.java",
        "package dev.turboism.ui.host;\n\n/** Doc. */\npublic final class EdtDispatch {\n"
        "    static void blocked() throws Exception {\n"
        "        javax.swing.SwingUtilities.invokeAndWait(() -> { });\n    }\n}\n",
    )
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/Posted.java",
        "package dev.turboism.sample;\n\n/** Doc. */\npublic final class Posted {\n"
        "    void run() {\n        javax.swing.SwingUtilities.invokeLater(() -> { });\n    }\n}\n",
    )
    write(
        root,
        "runtime/src/test/java/dev/turboism/sample/TestDispatch.java",
        "package dev.turboism.sample;\n\nfinal class TestDispatch {\n"
        "    void run() throws Exception {\n"
        "        javax.swing.SwingUtilities.invokeAndWait(() -> { });\n    }\n}\n",
    )
    result = run(root, "edt-dispatch")
    assert result.returncode == 0, (
        f"exempt dispatch and async posts must pass, got:\n{result.stdout}"
    )


def case_startup_dialog_forked_responder(root: Path) -> None:
    """License/warning answering outside NativeFreeStartup must fail."""
    write(
        root,
        "validation/probe/src/dev/turboism/validation/probe/ForkedResponder.java",
        "package dev.turboism.validation.probe;\n\n/** Doc. */\npublic final class ForkedResponder {\n"
        '    void click() {\n        if ("newer version".equals(text)) load.doClick();\n    }\n}\n',
    )
    result = run(root, "startup-dialogs")
    assert result.returncode == 1, "a forked prompt responder must fail"
    assert "outside NativeFreeStartup" in result.stdout
    assert "ForkedResponder.java" in result.stdout


def case_startup_dialog_actuation_variants(root: Path) -> None:
    """Synthetic keys, Robot, option-pane setValue, dispatch and dispose all count."""
    for index, primitive in enumerate(
        (
            "keyPress(0)",
            "pane.setValue(option)",
            "new Robot()",
            "dispatchEvent(event)",
            "dialog.dispose()",
        )
    ):
        write(
            root,
            f"validation/probe/src/dev/turboism/validation/probe/Fork{index}.java",
            f"package dev.turboism.validation.probe;\n\n/** Doc. */\npublic final class Fork{index} {{\n"
            f'    String marker() {{ return "Start as FREE version"; }}\n'
            f"    void act() {{ {primitive}; }}\n}}\n",
        )
    result = run(root, "startup-dialogs")
    assert result.returncode == 1, "every actuation variant must fail"
    assert result.stdout.count("outside NativeFreeStartup") == 5


def case_startup_dialog_markers_or_clicks_alone_pass(root: Path) -> None:
    """Prompt fixture text without clicks, and clicks without prompt markers, pass."""
    write(
        root,
        "validation/probe/selfcheck/dev/turboism/validation/probe/SelfCheck.java",
        "package dev.turboism.validation.probe;\n\nfinal class SelfCheck {\n"
        '    static final String TEXT = "Start as FREE version" + "Trial license will expire";\n}\n',
    )
    write(
        root,
        "validation/probe/src/dev/turboism/validation/probe/Unrelated.java",
        "package dev.turboism.validation.probe;\n\n/** Doc. */\npublic final class Unrelated {\n"
        "    void click() { button.doClick(); }\n}\n",
    )
    result = run(root, "startup-dialogs")
    assert result.returncode == 0, f"markers-only and clicks-only must pass, got:\n{result.stdout}"


def case_startup_dialog_exemptions(root: Path) -> None:
    """The responder itself and the documented close-path exception pass."""
    write(
        root,
        "validation/shared/src/dev/turboism/validation/NativeFreeStartup.java",
        "package dev.turboism.validation;\n\n/** Doc. */\npublic final class NativeFreeStartup {\n"
        '    void click() {\n        if ("newer version".equals(text)) load.doClick();\n    }\n}\n',
    )
    write(
        root,
        "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/WindowsHistoryNativeUiHostClose.java",
        "package dev.turboism.tests.plugin;\n\nfinal class WindowsHistoryNativeUiHostClose {\n"
        '    String marker() { return "News and Release Notes"; }\n'
        "    void act() { button.doClick(); }\n}\n",
    )
    result = run(root, "startup-dialogs")
    assert result.returncode == 0, f"exempt implementations must pass, got:\n{result.stdout}"


def case_undocumented_constructor(root: Path) -> None:
    """Public constructors (including compact record constructors) require Javadoc; non-public do not."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Constructed.java",
        "package dev.turboism.sample;\n\n"
        "/** Documented. */\n"
        "public final class Constructed {\n"
        "    public Constructed() { }\n"
        "    /** Documented constructor. */\n"
        "    public Constructed(int x) { }\n"
        "    Constructed(String pkgPrivate) { }\n"
        "    private Constructed(boolean secret) { }\n"
        "}\n",
    )
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/CompactRec.java",
        "package dev.turboism.sample;\n\n"
        "/** Documented. */\n"
        "public record CompactRec(int value) {\n"
        "    public CompactRec { }\n"
        "}\n",
    )
    result = run(root, "javadoc-constructors")
    assert result.returncode == 1, "undocumented public constructors must fail"
    assert (
        "undocumented public constructor Constructed: sdk/src/main/java/dev/turboism/sample/Constructed.java:5"
        in result.stdout
    )
    assert (
        "undocumented public constructor CompactRec: sdk/src/main/java/dev/turboism/sample/CompactRec.java:5"
        in result.stdout
    )
    assert result.stdout.count("undocumented public constructor") == 2


def case_undocumented_enum_constants_and_fields(root: Path) -> None:
    """Enum constants and public fields (including implicit interface constants) require Javadoc."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Mode.java",
        "package dev.turboism.sample;\n\n"
        "/** Documented enum. */\n"
        "public enum Mode {\n"
        "    /** Documented constant. */\n"
        "    FAST,\n"
        "    SAFE;\n"
        "    public static final int DEFAULT_BUDGET = 10;\n"
        "    private static final int HIDDEN = 1;\n"
        "}\n",
    )
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Constants.java",
        "package dev.turboism.sample;\n\n"
        "/** Documented interface. */\n"
        "public interface Constants {\n"
        '    String IMPLICIT_PUBLIC = "x";\n'
        "    /** Documented constant. */\n"
        '    String DOCUMENTED = "y";\n'
        "}\n",
    )
    result = run(root, "javadoc-members")
    assert result.returncode == 1, "undocumented enum constants and public fields must fail"
    assert (
        "undocumented public enum-constant SAFE: sdk/src/main/java/dev/turboism/sample/Mode.java:7"
        in result.stdout
    )
    assert (
        "undocumented public field DEFAULT_BUDGET: sdk/src/main/java/dev/turboism/sample/Mode.java:8"
        in result.stdout
    )
    assert (
        "undocumented public field IMPLICIT_PUBLIC: sdk/src/main/java/dev/turboism/sample/Constants.java:5"
        in result.stdout
    )
    assert "FAST" not in result.stdout
    assert "HIDDEN" not in result.stdout
    assert "DOCUMENTED" not in result.stdout


def case_missing_param_and_return_tags(root: Path) -> None:
    """Documented public methods and constructors must document @param and non-void @return tags."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Sample.java",
        "package dev.turboism.sample;\n\n"
        "/** Documented. */\n"
        "public final class Sample {\n"
        "    /**\n"
        "     * Creates a sample.\n"
        "     * @param keep documented parameter\n"
        "     */\n"
        "    public Sample(int keep, int missing) { }\n"
        "    /**\n"
        "     * Generic method.\n"
        "     * @param <T> type parameter does not satisfy value parameter\n"
        "     */\n"
        "    public <T> T pick(T item) { return item; }\n"
        "    /**\n"
        "     * Void method with documented param.\n"
        "     * @param value the value\n"
        "     */\n"
        "    public void accept(int value) { }\n"
        "    /** {@return inline return satisfies return check} */\n"
        "    public int inlineReturn() { return 1; }\n"
        "    @Override\n"
        '    public String toString() { return "s"; }\n'
        "}\n",
    )
    result = run(root, "javadoc-tags")
    assert result.returncode == 1, "missing @param and @return tags must fail"
    assert (
        "missing @param tag for Sample(missing): sdk/src/main/java/dev/turboism/sample/Sample.java:9"
        in result.stdout
    )
    assert (
        "missing @param tag for pick(item): sdk/src/main/java/dev/turboism/sample/Sample.java:14"
        in result.stdout
    )
    assert (
        "missing @return tag for pick: sdk/src/main/java/dev/turboism/sample/Sample.java:14"
        in result.stdout
    )
    assert "Sample(keep)" not in result.stdout
    assert "accept" not in result.stdout
    assert "inlineReturn" not in result.stdout
    assert "toString" not in result.stdout


def case_deprecated_override_javadoc_and_since_consistency(root: Path) -> None:
    """@Deprecated methods (even with @Override) must carry a non-empty @deprecated tag and match same-unit parent since."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Sample.java",
        "package dev.turboism.sample;\n\n"
        "/** Documented interface. */\n"
        "public interface Sample {\n"
        "    /**\n"
        "     * Legacy operation.\n"
        "     * @deprecated use modern()\n"
        "     * @return value\n"
        "     */\n"
        '    @Deprecated(since = "0.42.0")\n'
        "    String legacy();\n"
        "    /**\n"
        "     * Another legacy operation.\n"
        "     * @deprecated use modernTwo()\n"
        "     * @return value\n"
        "     */\n"
        '    @Deprecated(since = "0.42.0")\n'
        "    String legacyTwo();\n"
        "    /**\n"
        "     * Valid legacy operation.\n"
        "     * @deprecated use modernThree()\n"
        "     * @return value\n"
        "     */\n"
        '    @Deprecated(since = "0.42.0")\n'
        "    String legacyThree();\n"
        "    /** Sentinel implementation. */\n"
        "    enum Unavailable implements Sample {\n"
        "        /** Singleton. */\n"
        "        INSTANCE;\n"
        "        @Override\n"
        '        @Deprecated(since = "0.67.0")\n'
        '        public String legacy() { return ""; }\n'
        "        /**\n"
        "         * @deprecated\n"
        "         */\n"
        "        @Override\n"
        '        @Deprecated(since = "0.42.0")\n'
        '        public String legacyTwo() { return ""; }\n'
        "        /**\n"
        "         * @deprecated use modernThree()\n"
        "         */\n"
        "        @Override\n"
        '        @Deprecated(since = "0.42.0")\n'
        '        public String legacyThree() { return ""; }\n'
        "    }\n"
        "}\n",
    )
    result = run(root, "javadoc-tags")
    assert result.returncode == 1, "missing @deprecated tag and since drift must fail"
    assert "missing @deprecated tag for legacy:" in result.stdout
    assert (
        'mismatched @Deprecated(since) for legacy (expected since="0.42.0", found "0.67.0"):'
        in result.stdout
    )
    assert "missing @deprecated tag for legacyTwo:" in result.stdout
    assert "legacyThree" not in result.stdout


def case_package_info_check(root: Path) -> None:
    """Every non-empty production package directory (including plugins and plugins/shared/*) needs a documented package-info.java."""
    write(
        root,
        "plugins/demo/src/main/java/dev/turboism/demo/PluginOnly.java",
        "package dev.turboism.demo;\n\n/** Doc. */\npublic final class PluginOnly { }\n",
    )
    write(
        root,
        "plugins/shared/psd/src/main/java/dev/turboism/plugin/psd/SharedOnly.java",
        "package dev.turboism.plugin.psd;\n\n/** Doc. */\npublic final class SharedOnly { }\n",
    )
    write(
        root,
        "plugins/demo/src/test/java/dev/turboism/demo/PluginTest.java",
        "package dev.turboism.demo;\n\nclass PluginTest { }\n",
    )
    result = run(root, "javadoc-packages")
    assert result.returncode == 1, "missing package-info.java in sdk and plugins must fail"
    assert "missing package-info.java: sdk/src/main/java/dev/turboism/sample" in result.stdout
    assert (
        "missing package-info.java: plugins/demo/src/main/java/dev/turboism/demo" in result.stdout
    )
    assert (
        "missing package-info.java: plugins/shared/psd/src/main/java/dev/turboism/plugin/psd"
        in result.stdout
    )
    assert "src/test/java" not in result.stdout

    # An undocumented package-info.java must still fail.
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/package-info.java",
        "/* Not Javadoc. */\npackage dev.turboism.sample;\n",
    )
    write(
        root,
        "plugins/demo/src/main/java/dev/turboism/demo/package-info.java",
        "/* Not Javadoc. */\npackage dev.turboism.demo;\n",
    )
    write(
        root,
        "plugins/shared/psd/src/main/java/dev/turboism/plugin/psd/package-info.java",
        "/** Shared PSD package overview. */\npackage dev.turboism.plugin.psd;\n",
    )
    result = run(root, "javadoc-packages")
    assert result.returncode == 1, "undocumented package-info.java must fail"
    assert "undocumented package-info.java for dev.turboism.sample" in result.stdout
    assert "undocumented package-info.java for dev.turboism.demo" in result.stdout

    # Documented package-info.java files across sdk and plugins must pass.
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/package-info.java",
        "/** Sample package overview. */\npackage dev.turboism.sample;\n",
    )
    write(
        root,
        "plugins/demo/src/main/java/dev/turboism/demo/package-info.java",
        "/** Demo plugin package overview. */\npackage dev.turboism.demo;\n",
    )
    result = run(root, "javadoc-packages")
    assert result.returncode == 0, f"documented package-info.java must pass, got:\n{result.stdout}"


def case_no_timers_rejects_forbidden_primitives(root: Path) -> None:
    samples = [
        (
            "runtime/src/main/java/dev/turboism/sample/SwingTimerBad.java",
            "package dev.turboism.sample;\n"
            "import javax.swing.Timer;\n"
            "public final class SwingTimerBad {\n"
            "    void start() { new Timer(100, e -> {}).start(); }\n"
            "}\n",
        ),
        (
            "bootstrap/src/main/java/dev/turboism/sample/UtilTimerBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.Timer;\n"
            "public final class UtilTimerBad { Timer t = new Timer(); }\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/FixedRateBad.java",
            "package dev.turboism.sample;\n"
            "public final class FixedRateBad {\n"
            "    void start(java.util.concurrent.ScheduledExecutorService s) {\n"
            "        s.scheduleAtFixedRate(() -> {}, 1, 1, java.util.concurrent.TimeUnit.SECONDS);\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/FixedDelayBad.java",
            "package dev.turboism.sample;\n"
            "public final class FixedDelayBad {\n"
            "    void start(java.util.concurrent.ScheduledExecutorService s) {\n"
            "        s.scheduleWithFixedDelay(() -> {}, 1, 1, java.util.concurrent.TimeUnit.SECONDS);\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/SleepBad.java",
            "package dev.turboism.sample;\n"
            "public final class SleepBad {\n"
            "    void waitBit() throws InterruptedException { Thread.sleep(10); }\n"
            "}\n",
        ),
        (
            "plugins/demo/src/main/java/dev/turboism/plugin/demo/PluginSleepBad.java",
            "package dev.turboism.plugin.demo;\n"
            "import java.util.concurrent.TimeUnit;\n"
            "public final class PluginSleepBad {\n"
            "    void waitBit() throws InterruptedException { TimeUnit.MILLISECONDS.sleep(10); }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/SingleShotScheduleBad.java",
            "package dev.turboism.sample;\n"
            "public final class SingleShotScheduleBad {\n"
            "    void poll(java.util.concurrent.ScheduledExecutorService s) {\n"
            "        s.schedule(this::pollAgain, 250L, java.util.concurrent.TimeUnit.MILLISECONDS);\n"
            "    }\n"
            "    void pollAgain() {}\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/SerialTimerBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.runtime.exec.RuntimeThreads;\n"
            "public final class SerialTimerBad {\n"
            '    Object lane = RuntimeThreads.serialTimer(RuntimeThreads.daemonThreads("x"));\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/DelayedExecutorBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.CompletableFuture;\n"
            "import java.util.concurrent.TimeUnit;\n"
            "public final class DelayedExecutorBad {\n"
            "    void defer(Runnable r) { CompletableFuture.delayedExecutor(10, TimeUnit.MILLISECONDS).execute(r); }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/SingleScheduledFactoryBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.Executors;\n"
            "public final class SingleScheduledFactoryBad {\n"
            "    Object s = Executors.newSingleThreadScheduledExecutor();\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ScheduledPoolFactoryBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.Executors;\n"
            "public final class ScheduledPoolFactoryBad {\n"
            "    Object s = Executors.newScheduledThreadPool(2);\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ScheduledPoolCtorBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.ScheduledThreadPoolExecutor;\n"
            "public final class ScheduledPoolCtorBad {\n"
            "    Object s = new ScheduledThreadPoolExecutor(1);\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ParkNanosBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.locks.LockSupport;\n"
            "public final class ParkNanosBad {\n"
            "    void pause() { LockSupport.parkNanos(1_000_000L); }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/TimedWaitLoopBad.java",
            "package dev.turboism.sample;\n"
            "public final class TimedWaitLoopBad {\n"
            "    private final Object monitor = new Object();\n"
            "    void poll() throws InterruptedException {\n"
            "        synchronized (monitor) { while (true) { monitor.wait(50L); } }\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/TimedWaitHelperBad.java",
            "package dev.turboism.sample;\n"
            "public final class TimedWaitHelperBad {\n"
            "    private final Object monitor = new Object();\n"
            "    void awaitTick() throws InterruptedException {\n"
            "        synchronized (monitor) { monitor.wait(50L, 0); }\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/TimedTryAcquireBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.Semaphore;\n"
            "import java.util.concurrent.TimeUnit;\n"
            "public final class TimedTryAcquireBad {\n"
            "    private final Semaphore signal = new Semaphore(0);\n"
            "    long intervalMillis() { return 50L; }\n"
            "    void poll() throws InterruptedException {\n"
            "        signal.tryAcquire(intervalMillis(), TimeUnit.MILLISECONDS);\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/TimedTryAcquirePermitsBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.Semaphore;\n"
            "import java.util.concurrent.TimeUnit;\n"
            "public final class TimedTryAcquirePermitsBad {\n"
            "    private final Semaphore signal = new Semaphore(0);\n"
            "    boolean poll() throws InterruptedException {\n"
            "        return signal.tryAcquire(2, 50L, TimeUnit.MILLISECONDS);\n"
            "    }\n"
            "}\n",
        ),
    ]
    for rel_path, content in samples:
        write(root, rel_path, content)
    result = run(root, "no-timers")
    assert result.returncode == 1, (
        f"forbidden timer/sleep primitives must fail, got:\n{result.stdout}"
    )
    for rel_path, _ in samples:
        assert rel_path in result.stdout, f"expected {rel_path} in output:\n{result.stdout}"


def case_no_timers_ignores_comments_strings_and_tests(root: Path) -> None:
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/EventDriven.java",
        "package dev.turboism.sample;\n"
        "// Avoid javax.swing.Timer and Thread.sleep(100) in production.\n"
        "/* Also avoid scheduleAtFixedRate( and java.util.Timer */\n"
        "public final class EventDriven {\n"
        '    static final String NOTE = "Thread.sleep(50) javax.swing.Timer";\n'
        "    private final Object monitor = new Object();\n"
        "    void awaitSignal() throws InterruptedException {\n"
        "        synchronized (monitor) { monitor.wait(); }\n"
        "    }\n"
        "    boolean nonBlockingTryAcquire(java.util.concurrent.Semaphore s) {\n"
        "        return s.tryAcquire() && s.tryAcquire(2) && checkPair(s.tryAcquire(), 1);\n"
        "    }\n"
        "    boolean checkPair(boolean ok, int n) { return ok && n > 0; }\n"
        "    void triggerZeroArg(Runnable r) { this.schedule(); }\n"
        "    void schedule() {}\n"
        "}\n",
    )
    write(
        root,
        "runtime/src/test/java/dev/turboism/sample/EventDrivenTest.java",
        "package dev.turboism.sample;\n"
        "public final class EventDrivenTest {\n"
        "    void test() throws InterruptedException { Thread.sleep(5); }\n"
        "}\n",
    )
    result = run(root, "no-timers")
    assert result.returncode == 0, (
        f"comments/strings/tests must pass no-timers, got:\n{result.stdout}"
    )


def case_no_timers_allowlist_and_stale_entry_rejection(root: Path) -> None:
    rel_path = "runtime/src/main/java/dev/turboism/sample/AllowlistedAnimation.java"
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\n"
        "import javax.swing.Timer;\n"
        "public final class AllowlistedAnimation {\n"
        "    Timer t = new Timer(16, e -> {});\n"
        "}\n",
    )
    write(
        root,
        "scripts/test/timer-guardrail-allowlist.json",
        '{"entries": {"'
        + rel_path
        + '": {"category": "animation", "max_matches": 2, "rationale": "60fps spinner animation"}}}\n',
    )
    allowed = run(root, "no-timers")
    assert allowed.returncode == 0, (
        f"allowlisted file at exact max_matches must pass, got:\n{allowed.stdout}"
    )

    # Adding a second timer call in the allowlisted file must fail with count-exceeded.
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\n"
        "import javax.swing.Timer;\n"
        "public final class AllowlistedAnimation {\n"
        "    Timer t = new Timer(16, e -> {});\n"
        "    Timer extra = new Timer(32, e -> {});\n"
        "}\n",
    )
    exceeded = run(root, "no-timers")
    assert exceeded.returncode == 1, (
        f"exceeding max_matches must fail closed, got:\n{exceeded.stdout}"
    )
    assert "allowlist count exceeded" in exceeded.stdout
    assert rel_path in exceeded.stdout
    assert "L5:new Timer(" in exceeded.stdout

    # Removing a forbidden token without lowering max_matches must fail with stale-count.
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\n"
        "import javax.swing.Timer;\n"
        "public final class AllowlistedAnimation {}\n",
    )
    stale_count = run(root, "no-timers")
    assert stale_count.returncode == 1, (
        f"stale max_matches must fail closed, got:\n{stale_count.stdout}"
    )
    assert "stale timer-guardrail allowlist max_matches" in stale_count.stdout
    assert "lower max_matches from 2 to 1" in stale_count.stdout

    # Removing all timers without removing the allowlist entry must fail closed as stale.
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\npublic final class AllowlistedAnimation {}\n",
    )
    stale = run(root, "no-timers")
    assert stale.returncode == 1, f"stale allowlist entry must fail closed, got:\n{stale.stdout}"
    assert "stale timer-guardrail allowlist entry" in stale.stdout

    # Malformed allowlists (missing max_matches, non-positive, or boolean) must fail closed with rc=2.
    for bad_payload in (
        '{"entries": {"bad": {}}}\n',
        '{"entries": {"'
        + rel_path
        + '": {"category": "animation", "rationale": "missing count"}}}\n',
        '{"entries": {"'
        + rel_path
        + '": {"category": "animation", "max_matches": 0, "rationale": "zero"}}}\n',
        '{"entries": {"'
        + rel_path
        + '": {"category": "animation", "max_matches": true, "rationale": "bool"}}}\n',
    ):
        write(root, "scripts/test/timer-guardrail-allowlist.json", bad_payload)
        malformed = run(root, "no-timers")
        assert malformed.returncode == 2, (
            f"malformed allowlist {bad_payload!r} must fail closed with rc=2, got:\n{malformed.stderr}"
        )


def case_no_timers_python_rejects_forbidden_primitives_and_polling_loops(root: Path) -> None:
    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        "import time\n"
        "import threading\n"
        "import asyncio as aio\n"
        "import sched\n"
        "from time import sleep as pause\n"
        "from threading import Timer\n"
        "\n"
        "def bad_runtime(event):\n"
        "    time.sleep(0.1)\n"
        "    pause(0.2)\n"
        "    threading.Timer(1.0, lambda: None)\n"
        "    Timer(2.0, lambda: None)\n"
        "    aio.sleep(0.5)\n"
        "    sched.scheduler()\n"
        "    while not event.is_set():\n"
        "        event.wait(0.05)\n",
    )
    write(
        root,
        "plugins/demo-py/src/main/python/plugin.py",
        "from asyncio import sleep\n"
        "def poll(cond):\n"
        "    for _ in range(3):\n"
        "        cond.wait(timeout=0.1)\n"
        "    return sleep(0.1)\n",
    )
    result = run(root, "no-timers")
    assert result.returncode == 1, (
        f"forbidden Python timer/sleep/polling primitives must fail, got:\n{result.stdout}"
    )
    for expected in (
        "time.sleep()",
        "threading.Timer()",
        "asyncio.sleep()",
        "sched.scheduler()",
        "polling-loop .wait(timeout)",
        "scripts/python_sdk_template/_runtime.py:9",
        "plugins/demo-py/src/main/python/plugin.py:4",
        "use event callbacks or async completion signals instead",
    ):
        assert expected in result.stdout, f"expected {expected!r} in output, got:\n{result.stdout}"


def case_no_timers_python_ignores_comments_strings_and_non_production_dirs(root: Path) -> None:
    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        '"""Docstring mentioning time.sleep(1) and threading.Timer(1, fn)."""\n'
        "# time.sleep(0.5)\n"
        'MSG = "threading.Timer(1.0, cb)"\n'
        "def wait_for_event(event):\n"
        "    while not event.is_set():\n"
        "        event.wait()\n"
        "    event.wait(None)\n"
        "    event.wait(timeout=None)\n"
        "    event.wait(0.5)\n",
    )
    write(
        root,
        "plugins/demo-py/src/test/python/test_plugin.py",
        "import time\ntime.sleep(0.1)\n",
    )
    write(
        root,
        "plugins/demo-py/artwork/generate_icons.py",
        "import time\ntime.sleep(0.1)\n",
    )
    write(
        root,
        "plugins/demo-py/prototypes/exp.py",
        "import threading\nthreading.Timer(1.0, lambda: None)\n",
    )
    result = run(root, "no-timers")
    assert result.returncode == 0, (
        f"Python comments/strings/untimed waits/test/artwork dirs must pass no-timers, got:\n{result.stdout}"
    )


def case_no_timers_python_allowlist_ratchet_and_syntax_error_fail_closed(root: Path) -> None:
    rel_path = "plugins/demo-py/plugin.py"
    write(
        root,
        rel_path,
        "import time\ndef backoff():\n    time.sleep(0.1)\n",
    )
    write(
        root,
        "scripts/test/timer-guardrail-allowlist.json",
        '{"entries": {"'
        + rel_path
        + '": {"category": "host-boundary", "max_matches": 1, "rationale": "audited retry boundary"}}}\n',
    )
    allowed = run(root, "no-timers")
    assert allowed.returncode == 0, (
        f"allowlisted Python file at exact max_matches must pass, got:\n{allowed.stdout}"
    )

    write(
        root,
        rel_path,
        "import time\ndef backoff():\n    time.sleep(0.1)\n    time.sleep(0.2)\n",
    )
    exceeded = run(root, "no-timers")
    assert exceeded.returncode == 1, (
        f"exceeding Python max_matches must fail closed, got:\n{exceeded.stdout}"
    )
    assert "allowlist count exceeded" in exceeded.stdout
    assert "L4:time.sleep()" in exceeded.stdout

    write(root, rel_path, "def clean():\n    return 1\n")
    stale = run(root, "no-timers")
    assert stale.returncode == 1, (
        f"stale Python allowlist entry must fail closed, got:\n{stale.stdout}"
    )
    assert "stale timer-guardrail allowlist entry" in stale.stdout

    write(root, "scripts/test/timer-guardrail-allowlist.json", '{"entries": {}}\n')
    write(root, rel_path, "def broken(:\n")
    syntax_err = run(root, "no-timers")
    assert syntax_err.returncode == 2, (
        f"Python syntax error must fail closed with rc=2, got:\n{syntax_err.stderr}"
    )


def case_buildsrc_javadoc_and_package_info_zero_ceiling(root: Path) -> None:
    """buildSrc/src/main/java is enforced at zero debt for package-info and Javadoc rules."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/package-info.java",
        "/** Sample package. */\npackage dev.turboism.sample;\n",
    )
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Sample.java",
        "package dev.turboism.sample;\n\n"
        "/** Sample. */\n"
        "public final class Sample {\n"
        "    private Sample() {}\n"
        "}\n",
    )
    write(
        root,
        "buildSrc/src/main/java/dev/turboism/gradle/internal/Helper.java",
        "package dev.turboism.gradle.internal;\n\n"
        "/** Internal helper. */\n"
        "public final class Helper {\n"
        "    /** Creates a helper. */\n"
        "    public Helper() {}\n"
        "}\n",
    )
    missing_pkg = run(
        root,
        "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages",
    )
    assert missing_pkg.returncode == 1, "missing buildSrc package-info.java must fail closed"
    assert "buildSrc/src/main/java/dev/turboism/gradle/internal" in missing_pkg.stdout

    write(
        root,
        "buildSrc/src/main/java/dev/turboism/gradle/internal/package-info.java",
        "/** Internal build helpers. */\npackage dev.turboism.gradle.internal;\n",
    )
    clean = run(
        root,
        "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages",
    )
    assert clean.returncode == 0, f"documented buildSrc package must pass, got:\n{clean.stdout}"


def case_scripts_templates_javadoc_zero_ceiling(root: Path) -> None:
    """scripts/verification-sources/templates is enforced at zero debt."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/package-info.java",
        "/** Sample package. */\npackage dev.turboism.sample;\n",
    )
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Sample.java",
        "package dev.turboism.sample;\n\n"
        "/** Sample. */\n"
        "public final class Sample {\n"
        "    private Sample() {}\n"
        "}\n",
    )
    write(
        root,
        "scripts/verification-sources/templates/dev/turboism/mapping/verification/SampleManifest.java",
        "package dev.turboism.mapping.verification;\n\n"
        "/** Sample manifest. */\n"
        "public final class SampleManifest {\n"
        '    public static final String SLICE_ID = "sample";\n'
        "    private SampleManifest() {}\n"
        "}\n",
    )
    regressed = run(
        root,
        "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages",
    )
    assert regressed.returncode == 1, "undocumented template field/package must fail at zero debt"
    assert "undocumented public field SLICE_ID" in regressed.stdout
    assert "missing package-info.java" in regressed.stdout

    write(
        root,
        "scripts/verification-sources/templates/dev/turboism/mapping/verification/package-info.java",
        "/** Verification templates. */\npackage dev.turboism.mapping.verification;\n",
    )
    write(
        root,
        "scripts/verification-sources/templates/dev/turboism/mapping/verification/SampleManifest.java",
        "package dev.turboism.mapping.verification;\n\n"
        "/** Sample manifest. */\n"
        "public final class SampleManifest {\n"
        "    /** Slice identifier. */\n"
        '    public static final String SLICE_ID = "sample";\n'
        "    private SampleManifest() {}\n"
        "}\n",
    )
    clean = run(
        root,
        "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages",
    )
    assert clean.returncode == 0, (
        f"documented verification template must pass, got:\n{clean.stdout}"
    )


def case_installer_and_test_support_javadoc_coverage(root: Path) -> None:
    """packaging/java-installer/listener-src and testing/test-support/src/main/java are enforced."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/package-info.java",
        "/** Sample package. */\npackage dev.turboism.sample;\n",
    )
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Sample.java",
        "package dev.turboism.sample;\n\n"
        "/** Sample. */\n"
        "public final class Sample {\n"
        "    private Sample() {}\n"
        "}\n",
    )
    write(
        root,
        "packaging/java-installer/listener-src/dev/turboism/installer/InstallerHook.java",
        "package dev.turboism.installer;\n\npublic final class InstallerHook {}\n",
    )
    write(
        root,
        "testing/test-support/src/main/java/dev/turboism/test/FixtureHelper.java",
        "package dev.turboism.test;\n\npublic final class FixtureHelper {}\n",
    )
    rules = "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages"
    failed = run(root, rules)
    assert failed.returncode == 1, "undocumented installer and test-support types must fail"
    assert "packaging/java-installer/listener-src/dev/turboism/installer/InstallerHook.java" in (
        failed.stdout
    )
    assert "testing/test-support/src/main/java/dev/turboism/test/FixtureHelper.java" in (
        failed.stdout
    )

    write(
        root,
        "packaging/java-installer/listener-src/dev/turboism/installer/package-info.java",
        "/** Installer hooks. */\npackage dev.turboism.installer;\n",
    )
    write(
        root,
        "packaging/java-installer/listener-src/dev/turboism/installer/InstallerHook.java",
        "package dev.turboism.installer;\n\n/** Installer hook. */\npublic final class InstallerHook {\n"
        "    private InstallerHook() {}\n}\n",
    )
    write(
        root,
        "testing/test-support/src/main/java/dev/turboism/test/package-info.java",
        "/** Test fixtures. */\npackage dev.turboism.test;\n",
    )
    write(
        root,
        "testing/test-support/src/main/java/dev/turboism/test/FixtureHelper.java",
        "package dev.turboism.test;\n\n/** Fixture helper. */\npublic final class FixtureHelper {\n"
        "    private FixtureHelper() {}\n}\n",
    )
    clean = run(root, rules)
    assert clean.returncode == 0, (
        f"documented installer and test-support must pass:\n{clean.stdout}"
    )


def case_buildsrc_kdoc_rule(root: Path) -> None:
    """kdoc enforces KDoc on public Kotlin types/functions in buildSrc/src/main/kotlin."""
    write(
        root,
        "buildSrc/src/main/kotlin/dev/turboism/gradle/SampleTask.kt",
        "package dev.turboism.gradle\n\n"
        "abstract class SampleTask {\n"
        "    fun executeWork() {}\n"
        "    private fun internalHelper() {}\n"
        '    override fun toString(): String = "SampleTask"\n'
        "}\n",
    )
    # Convention scripts (*.gradle.kts) are outside kdoc scope.
    write(
        root,
        "buildSrc/src/main/kotlin/turboism.sample.gradle.kts",
        "fun helperInScript() {}\n",
    )
    failed = run(root, "kdoc")
    assert failed.returncode == 1, "undocumented public Kotlin class/fun must fail"
    assert "undocumented public Kotlin class SampleTask" in failed.stdout
    assert "undocumented public Kotlin fun executeWork" in failed.stdout
    assert "internalHelper" not in failed.stdout
    assert "toString" not in failed.stdout
    assert "helperInScript" not in failed.stdout

    write(
        root,
        "buildSrc/src/main/kotlin/dev/turboism/gradle/SampleTask.kt",
        "package dev.turboism.gradle\n\n"
        "/** Sample Gradle task. */\n"
        '@Suppress("unused")\n'
        "abstract class SampleTask {\n"
        "    /** Runs the task work. */\n"
        '    @Deprecated("example")\n'
        "    fun executeWork() {}\n"
        "    private fun internalHelper() {}\n"
        "    internal fun moduleOnly() {}\n"
        '    override fun toString(): String = "SampleTask"\n'
        "}\n",
    )
    clean = run(root, "kdoc")
    assert clean.returncode == 0, f"documented Kotlin declarations must pass:\n{clean.stdout}"


def case_python_runtime_docstrings(root: Path) -> None:
    """python-runtime-docstrings rejects undocumented public classes or callables in _runtime.py."""
    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        '"""Runtime module."""\n\n'
        "class PublicClass:\n"
        "    def missing_method(self) -> None:\n"
        "        pass\n"
        "    def _private_method(self) -> None:\n"
        "        pass\n\n"
        "def missing_func() -> None:\n"
        "    pass\n",
    )
    bad = run(root, "python-runtime-docstrings")
    assert bad.returncode == 1, "undocumented _runtime.py symbols must fail"
    assert "undocumented public Python runtime class PublicClass" in bad.stdout
    assert "undocumented public Python runtime callable missing_method" in bad.stdout
    assert "undocumented public Python runtime callable missing_func" in bad.stdout
    assert "_private_method" not in bad.stdout

    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        '"""Runtime module."""\n\n'
        "class PublicClass:\n"
        '    """Documented class."""\n'
        "    def documented_method(self) -> None:\n"
        '        """Documented method."""\n'
        "        pass\n"
        "    def _private_method(self) -> None:\n"
        "        pass\n\n"
        "def documented_func() -> None:\n"
        '    """Documented function."""\n'
        "    pass\n",
    )
    good = run(root, "python-runtime-docstrings")
    assert good.returncode == 0, f"fully documented _runtime.py must pass, got:\n{good.stdout}"

    write(
        root,
        "scripts/python_sdk_template/plugin_cli.py",
        '"""Plugin CLI."""\n\ndef cli_undocumented() -> None:\n    pass\n',
    )
    write(
        root,
        "scripts/generate_python_sdk.py",
        '"""Generator."""\n\ndef gen_undocumented() -> None:\n    pass\n',
    )
    write(
        root,
        "scripts/python_sdk_gen/helper.py",
        '"""Helper."""\n\nclass HelperUndocumented:\n    pass\n',
    )
    expanded_bad = run(root, "python-runtime-docstrings")
    assert expanded_bad.returncode == 1, "undocumented plugin_cli / generator symbols must fail"
    assert "undocumented public Python runtime callable cli_undocumented" in expanded_bad.stdout
    assert "undocumented public Python runtime callable gen_undocumented" in expanded_bad.stdout
    assert "undocumented public Python runtime class HelperUndocumented" in expanded_bad.stdout

    write(
        root,
        "scripts/python_sdk_template/plugin_cli.py",
        '"""Plugin CLI."""\n\ndef cli_documented() -> None:\n    """Documented CLI fn."""\n    pass\n',
    )
    write(
        root,
        "scripts/generate_python_sdk.py",
        '"""Generator."""\n\ndef gen_documented() -> None:\n    """Documented gen fn."""\n    pass\n',
    )
    write(
        root,
        "scripts/python_sdk_gen/helper.py",
        '"""Helper."""\n\nclass HelperDocumented:\n    """Documented helper class."""\n    pass\n',
    )
    expanded_good = run(root, "python-runtime-docstrings")
    assert expanded_good.returncode == 0, (
        f"documented runtime, plugin_cli, and generator modules must pass, got:\n{expanded_good.stdout}"
    )

    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        '"""Runtime facade."""\n_SUBMODULES = ("_runtime_wire", "_runtime_sandbox")\n',
    )
    missing_sub = run(root, "python-runtime-docstrings")
    assert missing_sub.returncode != 0, "split _runtime.py facade with missing submodules must fail"
    assert "_runtime_sandbox.py" in (missing_sub.stdout + missing_sub.stderr)


def case_validation_catalog_passes_and_fails_closed_on_parity_drift(root: Path) -> None:
    write(
        root,
        "plugins/alpha/src/main/resources/META-INF/turboism/plugin.json",
        '{"id": "dev.turboism.plugin.alpha"}\n',
    )
    write(
        root,
        "scripts/preview/host-validation-tasks.json",
        '{"schemaVersion": 1, "tasks": {"alpha": {"plugin": "alpha", "command": "scripts/preview/run-alpha.sh"}}}\n',
    )
    write(
        root,
        "scripts/compat_matrix/constants.py",
        'TASK_PLUGIN_ALIASES = {"alpha": "alpha"}\n',
    )
    passing = run(root, "validation-catalog")
    assert passing.returncode == 0, f"matching plugin catalog must pass, got:\n{passing.stdout}"

    # Adding a second plugin without a catalog task must fail closed.
    write(
        root,
        "plugins/beta/src/main/resources/META-INF/turboism/plugin.json",
        '{"id": "dev.turboism.plugin.beta"}\n',
    )
    unmapped = run(root, "validation-catalog")
    assert unmapped.returncode == 1, f"unmapped plugin must fail closed, got:\n{unmapped.stdout}"
    assert "plugins/beta" in unmapped.stdout

    # Pointing a catalog task or alias to a deleted plugin module must also fail closed.
    write(
        root,
        "scripts/preview/host-validation-tasks.json",
        '{"schemaVersion": 1, "tasks": {'
        '"alpha": {"plugin": "alpha", "command": "scripts/preview/run-alpha.sh"}, '
        '"beta": {"plugin": "beta", "command": "scripts/preview/run-beta.sh"}, '
        '"ghost": {"plugin": "deleted-module", "command": "scripts/preview/run-ghost.sh"}'
        "}}\n",
    )
    write(
        root,
        "scripts/compat_matrix/constants.py",
        'TASK_PLUGIN_ALIASES = {"alpha": "alpha", "beta": "beta", "ghost": "deleted-alias"}\n',
    )
    stale = run(root, "validation-catalog")
    assert stale.returncode == 1, f"stale plugin references must fail closed, got:\n{stale.stdout}"
    assert "deleted-module" in stale.stdout
    assert "deleted-alias" in stale.stdout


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
    ]
    for filename, content, expected_snippet in samples:
        rel_path = f"runtime/src/main/java/dev/turboism/adapter/cubism/sample/{filename}"
        write(root, rel_path, content)
        res = run(root, "adapter-reflection-guardrail")
        assert res.returncode == 1, f"{filename} must be rejected, got:\n{res.stdout}"
        assert expected_snippet in res.stdout, f"expected '{expected_snippet}' in:\n{res.stdout}"
        (root / rel_path).unlink()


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

    # Verify every single tracked entry catches a synthetic hardcoded obfuscated name.
    for method_name in checker.HOST_REFLECT_ACCESS_MEMBER_METHODS:
        hits = checker._find_hardcoded_host_mappings(f'ReflectAccess.{method_name}(c, "a");')
        assert hits, f"ReflectAccess.{method_name} must catch hardcoded obfuscated member"
    for method_name in checker.HOST_HANDLE_BINDER_MEMBER_METHODS:
        hits = checker._find_hardcoded_host_mappings(f'HostHandleBinder.{method_name}(c, "a");')
        assert hits, f"HostHandleBinder.{method_name} must catch hardcoded obfuscated member"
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
    ]
    for rel_path, content, expected in bad_samples:
        write(root, rel_path, content)
        res = run(root, "host-mapping-externalization")
        assert res.returncode == 1, f"{rel_path} must fail, got:\n{res.stdout}"
        assert expected in res.stdout, f"expected {expected!r} in:\n{res.stdout}"
        (root / rel_path).unlink()

    # Standard JDK/library members and hostSymbol(...) lookups must pass.
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/LongHostMemberOk.java",
        "package dev.turboism.sample;\n"
        "import dev.turboism.core.reflect.HostHandleBinder;\n"
        "final class LongHostMemberOk {\n"
        "    Object ok(Class<?> c) throws Exception {\n"
        '        HostHandleBinder.publicMethod(c, "getName");\n'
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


def case_validation_guardrail_ratchet_enforces_host_mapping_reflection_and_timers(
    root: Path,
) -> None:
    rel_path = "validation/sample-probe/src/dev/turboism/validation/sample/SampleProbe.java"
    write(
        root,
        rel_path,
        "package dev.turboism.validation.sample;\n"
        "public final class SampleProbe {\n"
        '    static final String OWNER = "com.live2d.cubism.doc.webSocket.y";\n'
        "    void probe() throws Exception {\n"
        '        Class.forName(OWNER).getDeclaredField("a");\n'
        "        Thread.sleep(50L);\n"
        "    }\n"
        "}\n",
    )

    # Without a validation allowlist entry, all three guardrails must fail closed.
    for rule in ("host-mapping-externalization", "adapter-reflection-guardrail", "no-timers"):
        res = run(root, rule)
        assert res.returncode == 1, (
            f"{rule} must reject unallowlisted validation/ hit:\n{res.stdout}"
        )
        assert rel_path in res.stdout, f"{rule} output must mention {rel_path}:\n{res.stdout}"

    # With exact maxOccurrences in validation-guardrail-allowlist.json, all three pass.
    # Both the obfuscated class literal and getDeclaredField("a") count as hostMapping hits.
    allowlist_path = "scripts/test/validation-guardrail-allowlist.json"
    write(
        root,
        allowlist_path,
        '{"schemaVersion": 1, '
        '"hostMapping": {"' + rel_path + '": {"maxOccurrences": 2, "rationale": "seeded"}}, '
        '"reflection": {"' + rel_path + '": {"maxOccurrences": 2, "rationale": "seeded"}}, '
        '"timers": {"' + rel_path + '": {"maxOccurrences": 1, "rationale": "seeded"}}, '
        '"obfuscatedClasses": {}}\n',
    )
    for rule in ("host-mapping-externalization", "adapter-reflection-guardrail", "no-timers"):
        res = run(root, rule)
        assert res.returncode == 0, f"{rule} must pass with exact validation ratchet:\n{res.stdout}"

    # Exceeding the ceiling must fail.
    write(
        root,
        rel_path,
        "package dev.turboism.validation.sample;\n"
        "public final class SampleProbe {\n"
        '    static final String OWNER_A = "com.live2d.cubism.doc.webSocket.y";\n'
        '    static final String OWNER_B = "com.live2d.cubism.doc.webSocket.z";\n'
        "    void probe() throws Exception {\n"
        '        Class.forName(OWNER_A).getDeclaredField("a");\n'
        "        Thread.sleep(50L);\n"
        "    }\n"
        "}\n",
    )
    exceeded = run(root, "host-mapping-externalization")
    assert exceeded.returncode == 1, f"exceeding validation ceiling must fail:\n{exceeded.stdout}"

    # Underutilized ceiling (stale maxOccurrences) must fail so the ratchet tightens.
    write(
        root,
        rel_path,
        "package dev.turboism.validation.sample;\n"
        "public final class SampleProbe {\n"
        '    static final String OWNER = "com.live2d.cubism.doc.webSocket.y";\n'
        "    void probe() throws Exception {\n"
        "        Class.forName(OWNER);\n"
        "        Thread.sleep(50L);\n"
        "    }\n"
        "}\n",
    )
    stale_ceiling = run(root, "adapter-reflection-guardrail")
    assert stale_ceiling.returncode == 1, (
        f"underutilized validation ceiling must fail:\n{stale_ceiling.stdout}"
    )

    # Zero hits on an allowlisted file (stale entry) must fail.
    write(
        root,
        rel_path,
        "package dev.turboism.validation.sample;\n"
        "public final class SampleProbe {\n"
        "    void probe() {}\n"
        "}\n",
    )
    stale_entry = run(root, "no-timers")
    assert stale_entry.returncode == 1, (
        f"stale zero-hit validation allowlist entry must fail:\n{stale_entry.stdout}"
    )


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
    case_shared_utils_rejects_unexempted_duplication,
    case_shared_utils_allowlist_and_stale_entry_rejection,
    case_python_docstrings_covers_turboism_dev_and_sdk_api,
    case_python_docstrings_covers_all_scripts_module_docstrings_and_ratchet,
    case_python_docstrings_covers_packaging_plugins_testing,
    case_shared_utils_rejects_python_duplicate_helpers,
    case_validation_guardrail_ratchet_enforces_host_mapping_reflection_and_timers,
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
