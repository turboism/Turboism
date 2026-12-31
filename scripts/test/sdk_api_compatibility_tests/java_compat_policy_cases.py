"""SDK API compatibility test cases."""

from __future__ import annotations

import io
import json
import subprocess
import tempfile
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

from sdk_api_compatibility_tests.common import (
    BASE_JAVA_SOURCES,
    RetirementManifest,
    _compile_java_surface,
    canonical_dump,
    check_java_compatibility,
    compat_cli_main,
    parse_retirement_manifest,
    validate_retirement_manifest,
)
from sdk_api_compatibility_tests.java_compat_core_cases import _JavaSdkCompatibilityBase


class JavaSdkCompatibilityPolicyTest(_JavaSdkCompatibilityBase):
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
