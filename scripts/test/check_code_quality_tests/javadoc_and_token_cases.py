"""Code quality self-test cases."""

from __future__ import annotations

import importlib.util
import os
import tempfile
from pathlib import Path
from unittest import mock

from check_code_quality_tests.common import (
    ANNOTATION_ELEMENT_GAP,
    BLOCK_COMMENTS,
    BROKEN_SOURCE,
    CHECKER,
    DOCUMENTED_INTERFACE,
    DOCUMENTED_TYPE,
    INTERFACE_GAPS,
    INTERFACE_NESTED_GAP,
    JAVA17_SHAPES,
    MULTILINE_DOCUMENTED,
    MULTILINE_UNDOCUMENTED,
    NESTED_GAPS,
    PACKAGE_PRIVATE,
    PRIOR_MEMBER_DOC,
    QUALIFIED_OVERRIDE,
    RECORD_GAP,
    SEALED_TREE,
    STRING_LITERAL,
    UNDOCUMENTED_METHOD,
    UNDOCUMENTED_TYPE,
    run,
    write,
)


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
    """core-contract/core-io/persistence-core/compatibility-policy/event-processor are production roots too."""
    for module in (
        "core/contract",
        "core/io",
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
    assert result.stdout.count("encodes a Cubism version") == 5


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
