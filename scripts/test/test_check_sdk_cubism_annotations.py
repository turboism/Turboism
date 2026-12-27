#!/usr/bin/env python3
"""Fail-closed fixtures for the SDK @CubismEditor annotation baseline gate."""

from __future__ import annotations

import importlib.util
import json
import tempfile
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/check_sdk_cubism_annotations.py"
SPEC = importlib.util.spec_from_file_location("check_sdk_cubism_annotations", SCRIPT)
CHECK = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(CHECK)

ANNOTATED_SERVICE = """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.2.00")
public interface AnnotatedService {
    void work();
}
"""

UNANNOTATED_SERVICE = """
package dev.turboism.sdk.cubism;
public interface PlainService {
    void work();
}
"""

CHILD_OF_ANNOTATED = """
package dev.turboism.sdk.cubism;
public interface ChildService extends AnnotatedService {
}
"""

NESTED_TYPES = """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor({"5.2.00", "5.3.00"})
public interface Outer {
    interface Nested {
        void work();
    }
    enum Kind {
        A,
        B
    }
    record Payload(String id) {
    }
}
"""

OUTSIDE_SCOPE = """
package dev.turboism.sdk.action;
public interface PlainActionService {
    void work();
}
"""

PACKAGE_PRIVATE = """
package dev.turboism.sdk.cubism;
interface HiddenService {
    void work();
}
"""


def _write(root: Path, rel: str, content: str) -> None:
    path = root / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def _write_json(root: Path, rel: str, payload: dict) -> None:
    _write(root, rel, json.dumps(payload, indent=2) + "\n")


def _base_tree(root: Path) -> None:
    _write(
        root,
        "sdk/src/main/java/dev/turboism/sdk/cubism/AnnotatedService.java",
        ANNOTATED_SERVICE,
    )
    _write(
        root,
        "sdk/src/main/java/dev/turboism/sdk/action/PlainActionService.java",
        OUTSIDE_SCOPE,
    )
    _write(
        root,
        "sdk/src/main/java/dev/turboism/sdk/cubism/HiddenService.java",
        PACKAGE_PRIVATE,
    )
    _write_json(
        root,
        "compatibility/cubism/reviewed-releases.json",
        {
            "releases": [
                {"version": "5.0.00"},
                {"version": "5.1.03"},
                {"version": "5.2.00"},
                {"version": "5.3.00"},
            ]
        },
    )
    _write_json(
        root,
        "compatibility/cubism/version-boundaries.json",
        {
            "format": "turboism.version-boundaries/v1",
            "boundaries": [
                {
                    "id": "dev.turboism.sdk.cubism.AnnotatedService",
                    "absentOn": ["5.0.00", "5.1.03"],
                    "reason": "Synthetic 5.2.00+ boundary.",
                },
                {
                    "id": "dev.turboism.sdk.cubism.Outer",
                    "absentOn": ["5.0.00", "5.1.03"],
                    "reason": "Synthetic 5.2.00+ boundary.",
                },
            ],
        },
    )
    _write_json(
        root,
        "scripts/version-monotonicity-exceptions.json",
        {
            "format": "turboism.version-monotonicity-exceptions/v1",
            "exceptions": [],
        },
    )


class AnnotationGateTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        _base_tree(self.root)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _baseline(self, *fqns: str) -> None:
        CHECK.write_baseline(self.root, sorted(fqns))

    def test_clean_tree_passes_with_empty_baseline(self) -> None:
        self._baseline()
        self.assertEqual(0, CHECK.run(self.root, False))

    def test_new_unannotated_type_fails(self) -> None:
        self._baseline()
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/PlainService.java",
            UNANNOTATED_SERVICE,
        )
        self.assertEqual(1, CHECK.run(self.root, False))

    def test_unannotated_type_passes_once_registered(self) -> None:
        fqn = "dev.turboism.sdk.cubism.PlainService"
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/PlainService.java",
            UNANNOTATED_SERVICE,
        )
        self._baseline(fqn)
        self.assertEqual(0, CHECK.run(self.root, False))

    def test_interface_parent_annotation_covers_child(self) -> None:
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/ChildService.java",
            CHILD_OF_ANNOTATED,
        )
        self._baseline()
        self.assertEqual(0, CHECK.run(self.root, False))

    def test_enclosing_type_annotation_covers_nested_types(self) -> None:
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/Outer.java",
            NESTED_TYPES,
        )
        index = CHECK.SdkTypeIndex()
        index.load(self.root)
        observed = index.unannotated_public_types()
        self.assertEqual([], observed)

    def test_stale_entry_after_annotation_fails(self) -> None:
        fqn = "dev.turboism.sdk.cubism.PlainService"
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/PlainService.java",
            UNANNOTATED_SERVICE,
        )
        self._baseline(fqn)
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/PlainService.java",
            UNANNOTATED_SERVICE.replace(
                "public interface PlainService",
                "@dev.turboism.sdk.CubismEditor public interface PlainService",
            ),
        )
        self.assertEqual(1, CHECK.run(self.root, False))

    def test_stale_entry_after_removal_fails(self) -> None:
        self._baseline("dev.turboism.sdk.cubism.Gone")
        self.assertEqual(1, CHECK.run(self.root, False))

    def test_method_annotation_does_not_cover_type(self) -> None:
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/PlainService.java",
            UNANNOTATED_SERVICE.replace(
                "void work();",
                '@dev.turboism.sdk.CubismEditor(from = "5.2.00") void work();',
            ),
        )
        self._baseline()
        self.assertEqual(1, CHECK.run(self.root, False))

    def test_unbacked_restrictive_type_annotation_fails(self) -> None:
        self._baseline()
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/UnbackedService.java",
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.2.00")
public interface UnbackedService {
    void work();
}
""",
        )
        self.assertEqual(1, CHECK.run(self.root, False))

    def test_unbacked_restrictive_ui_type_annotation_fails(self) -> None:
        self._baseline()
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/ui/UnbackedPanel.java",
            """
package dev.turboism.sdk.ui;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.2.00")
public interface UnbackedPanel {
    void attach();
}
""",
        )
        self.assertEqual(1, CHECK.run(self.root, False))

    def test_unbacked_restrictive_method_annotation_fails(self) -> None:
        self._baseline()
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/FullService.java",
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.0.00")
public interface FullService {
    @CubismEditor(from = "5.2.00")
    void gated();
}
""",
        )
        self.assertEqual(1, CHECK.run(self.root, False))

    def test_non_restrictive_from_first_reviewed_version_passes_without_boundary(self) -> None:
        self._baseline()
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/FullService.java",
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.0.00")
public interface FullService {
    void work();
}
""",
        )
        self.assertEqual(0, CHECK.run(self.root, False))

    def test_restrictive_annotation_backed_by_monotonicity_exception_passes(self) -> None:
        self._baseline()
        rel = "sdk/src/main/java/dev/turboism/sdk/cubism/ExceptionBackedService.java"
        _write(
            self.root,
            rel,
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.2.00")
public interface ExceptionBackedService {
    void work();
}
""",
        )
        _write_json(
            self.root,
            "scripts/version-monotonicity-exceptions.json",
            {
                "format": "turboism.version-monotonicity-exceptions/v1",
                "exceptions": [
                    {
                        "kind": "java-annotation",
                        "path": rel,
                        "site": "5.2.00",
                        "missing": ["5.0.00", "5.1.03"],
                        "reason": "Synthetic exception.",
                    }
                ],
            },
        )
        self.assertEqual(0, CHECK.run(self.root, False))

    def test_parameterized_record_and_functional_interface_checked_as_types(self) -> None:
        self._baseline()
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/RestrictedRecord.java",
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.2.00")
public record RestrictedRecord(String value) {}
""",
        )
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/RestrictedCallback.java",
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.2.00")
@FunctionalInterface
public interface RestrictedCallback {
    void onEvent();
}
""",
        )
        _write_json(
            self.root,
            "compatibility/cubism/version-boundaries.json",
            {
                "format": "turboism.version-boundaries/v1",
                "boundaries": [
                    {
                        "id": "dev.turboism.sdk.cubism.AnnotatedService",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "Synthetic 5.2.00+ boundary.",
                    },
                    {
                        "id": "dev.turboism.sdk.cubism.RestrictedRecord",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "Synthetic 5.2.00+ record boundary.",
                    },
                    {
                        "id": "dev.turboism.sdk.cubism.RestrictedCallback",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "Synthetic 5.2.00+ callback boundary.",
                    },
                ],
            },
        )
        self.assertEqual(0, CHECK.run(self.root, False))

    def test_overpromising_type_annotation_fails(self) -> None:
        self._baseline()
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/OverpromisedService.java",
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor
public interface OverpromisedService {
    void work();
}
""",
        )
        _write_json(
            self.root,
            "compatibility/cubism/version-boundaries.json",
            {
                "format": "turboism.version-boundaries/v1",
                "boundaries": [
                    {
                        "id": "dev.turboism.sdk.cubism.AnnotatedService",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "Synthetic 5.2.00+ boundary.",
                    },
                    {
                        "id": "dev.turboism.sdk.cubism.OverpromisedService",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "Service absent before 5.2.00.",
                    },
                ],
            },
        )
        self.assertEqual(1, CHECK.run(self.root, False))

    def test_overpromising_inherited_member_annotation_fails_and_narrowing_passes(self) -> None:
        self._baseline()
        rel = "sdk/src/main/java/dev/turboism/sdk/cubism/CoreFlags.java"
        _write(
            self.root,
            rel,
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor
public record CoreFlags(boolean lateFeature) {}
""",
        )
        _write_json(
            self.root,
            "compatibility/cubism/version-boundaries.json",
            {
                "format": "turboism.version-boundaries/v1",
                "boundaries": [
                    {
                        "id": "dev.turboism.sdk.cubism.AnnotatedService",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "Synthetic 5.2.00+ boundary.",
                    },
                    {
                        "id": "dev.turboism.sdk.cubism.CoreFlags#lateFeature",
                        "absentOn": ["5.0.00", "5.1.03", "5.2.00"],
                        "reason": "lateFeature is 5.3.00-only.",
                    },
                ],
            },
        )
        self.assertEqual(1, CHECK.run(self.root, False))

        _write(
            self.root,
            rel,
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor
public record CoreFlags(boolean lateFeature) {
    @CubismEditor(from = "5.3.00")
    @Override
    public boolean lateFeature() {
        return lateFeature;
    }
}
""",
        )
        self.assertEqual(0, CHECK.run(self.root, False))

    def test_overpromising_nested_record_and_parent_interface_inheritance(self) -> None:
        self._baseline()
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/HostService.java",
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.0.00")
public interface HostService {
    record LatePayload(String id) {}
}
""",
        )
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/InheritedBoundedChild.java",
            """
package dev.turboism.sdk.cubism;
public interface InheritedBoundedChild extends AnnotatedService {}
""",
        )
        _write_json(
            self.root,
            "compatibility/cubism/version-boundaries.json",
            {
                "format": "turboism.version-boundaries/v1",
                "boundaries": [
                    {
                        "id": "dev.turboism.sdk.cubism.AnnotatedService",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "Synthetic 5.2.00+ boundary.",
                    },
                    {
                        "id": "dev.turboism.sdk.cubism.InheritedBoundedChild",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "Inherits 5.2.00+ from AnnotatedService.",
                    },
                    {
                        "id": "dev.turboism.sdk.cubism.HostService.LatePayload",
                        "absentOn": ["5.0.00", "5.1.03"],
                        "reason": "LatePayload absent before 5.2.00.",
                    },
                ],
            },
        )
        # HostService.LatePayload inherits 5.0.00+ and overpromises; InheritedBoundedChild is covered.
        failures = CHECK.check_overpromising_annotations(self.root)
        self.assertEqual(1, len(failures))
        self.assertIn("HostService.LatePayload", failures[0])
        self.assertEqual(1, CHECK.run(self.root, False))

        # Annotating LatePayload with from = "5.2.00" resolves the overpromise.
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/HostService.java",
            """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor(from = "5.0.00")
public interface HostService {
    @CubismEditor(from = "5.2.00")
    record LatePayload(String id) {}
}
""",
        )
        self.assertEqual(0, CHECK.run(self.root, False))

    def test_real_repository_passes(self) -> None:
        self.assertEqual(0, CHECK.run(ROOT, False))


if __name__ == "__main__":
    unittest.main()
