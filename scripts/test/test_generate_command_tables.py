#!/usr/bin/env python3
"""Contract tests for the generate_command_tables.py renderer."""

from __future__ import annotations

import contextlib
import importlib.util
import io
import json
import tempfile
import unittest
from pathlib import Path

from scripts.test.reviewed_releases_fixture import table

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/generate_command_tables.py"
SPEC = importlib.util.spec_from_file_location("generate_command_tables", SCRIPT)
GEN = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(GEN)

VERSIONS = ("5.0.00", "5.1.00", "5.2.00", "5.3.00")

ENUM_HEAD = """package dev.turboism.sdk.cubism.command;

import java.util.Set;

public enum %s {
"""

ENUM_TAIL = """
    ;

    public Set<String> supportedVersions() {
        return supportedVersions;
    }
}
"""

MENU_BODY = """    %s(ReviewedVersions.since("5.0.00")),
    %s_OTHER(ReviewedVersions.since("5.0.00"));"""

FILE_BODY = (
    ",\n".join(
        [
            f'    {name}(UserFileMode.READ, ReviewedVersions.since("5.0.00"))'
            if name == "OPEN"
            else f'    {name}(UserFileMode.WRITE, ReviewedVersions.since("5.0.00"))'
            for name in GEN.FILE_COMMAND_ALIASES
        ]
        + ["    UNIMPLEMENTED_FILE_COMMAND(UserFileMode.WRITE, Set.of())"]
    )
    + ";"
)

FILE_ALIASES = tuple(
    sorted(
        {
            alias
            for aliases in GEN.FILE_COMMAND_ALIASES.values()
            for alias in aliases
            if not alias.startswith("cubism.editor-model.template.")
        }
    )
)

TEMPLATE_ALIASES = tuple(
    sorted(
        {
            alias
            for aliases in GEN.FILE_COMMAND_ALIASES.values()
            for alias in aliases
            if alias.startswith("cubism.editor-model.template.")
        }
    )
)


def record(spans: dict[str, str], family: str = "editor-file-commands") -> dict:
    return {
        "format": "turboism.verification-family/v1",
        "family": family,
        "selectors": [
            {"base": {"alias": alias}, "versions": spec} for alias, spec in spans.items()
        ],
    }


def boundaries(absent: dict[str, list[str]]) -> dict:
    return {
        "format": "turboism.version-boundaries/v1",
        "boundaries": [
            {
                "id": f"command:{name}",
                "absentOn": versions,
                "reason": "fixture",
                "source": "fixture",
            }
            for name, versions in absent.items()
        ],
    }


class Fixture:
    """A minimal reviewed tree: release table, boundaries, record, three enums."""

    def __init__(self, root: Path) -> None:
        self.root = root
        (root / "compatibility/cubism/verification-src").mkdir(parents=True)
        for directory in (GEN.BOUNDARIES.parent,):
            (root / directory).mkdir(parents=True, exist_ok=True)
        enums = root / GEN.ENUM_DIR
        enums.mkdir(parents=True, exist_ok=True)
        (enums / "EditorCommand.java").write_text(
            ENUM_HEAD % "EditorCommand" + MENU_BODY % ("COPY", "COPY") + ENUM_TAIL
        )
        (enums / "EditorParameterizedCommand.java").write_text(
            ENUM_HEAD % "EditorParameterizedCommand" + MENU_BODY % ("RESIZE", "RESIZE") + ENUM_TAIL
        )
        (enums / "EditorFileCommand.java").write_text(
            ENUM_HEAD % "EditorFileCommand" + FILE_BODY + ENUM_TAIL
        )
        self.write_table(table(list(VERSIONS)))
        self.write_boundaries(boundaries({}))
        self.write_record(record({alias: "5.0.00-" for alias in FILE_ALIASES}))
        self.write_template_record(
            record(
                {alias: "5.1.00-" for alias in TEMPLATE_ALIASES},
                family="editor-model-template",
            )
        )

    def write_table(self, text: str) -> None:
        (self.root / GEN.SOURCE_RELATIVE).write_text(text)

    def write_boundaries(self, document: dict) -> None:
        (self.root / GEN.BOUNDARIES).write_text(json.dumps(document))

    def write_record(self, document: dict) -> None:
        (self.root / GEN.FILE_COMMAND_RECORD).write_text(json.dumps(document))

    def write_template_record(self, document: dict) -> None:
        (self.root / GEN.MODEL_TEMPLATE_RECORD).write_text(json.dumps(document))

    def render(self) -> dict[str, str]:
        return GEN.render(self.root)


class GenerateCommandTablesTest(unittest.TestCase):
    def setUp(self) -> None:
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.fixture = Fixture(Path(self.directory.name))

    def test_committed_tables_match_the_verified_evidence(self) -> None:
        self.assertEqual(
            0, GEN.main(["--check", "--root", str(ROOT)]), "committed tables are stale"
        )

    def test_full_coverage_renders_the_first_reviewed_release(self) -> None:
        rendered = self.fixture.render()
        self.assertIn(
            'COPY(ReviewedVersions.since("5.0.00"))',
            rendered["sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"],
        )

    def test_absence_narrows_a_menu_command_to_a_line(self) -> None:
        self.fixture.write_boundaries(boundaries({"COPY": ["5.0.00", "5.1.00", "5.2.00"]}))
        rendered = self.fixture.render()
        self.assertIn(
            'COPY(ReviewedVersions.line("5.3"))',
            rendered["sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"],
        )

    def test_absence_narrows_a_menu_command_to_an_open_tail(self) -> None:
        self.fixture.write_boundaries(boundaries({"COPY": ["5.0.00"]}))
        rendered = self.fixture.render()
        self.assertIn(
            'COPY(ReviewedVersions.since("5.1.00"))',
            rendered["sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"],
        )

    def test_absence_narrows_a_menu_command_to_a_closed_range(self) -> None:
        self.fixture.write_boundaries(boundaries({"COPY": ["5.2.00", "5.3.00"]}))
        rendered = self.fixture.render()
        self.assertIn(
            'COPY(ReviewedVersions.between("5.0.00", "5.1.00"))',
            rendered["sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"],
        )

    def test_file_command_follows_the_selector_span_it_replays(self) -> None:
        spans = {alias: "5.0.00-" for alias in FILE_ALIASES}
        spans["cubism.editor-command.file.save-model"] = "5.1.00-"
        self.fixture.write_record(record(spans))
        rendered = self.fixture.render()[
            "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorFileCommand.java"
        ]
        self.assertIn('OPEN(UserFileMode.READ, ReviewedVersions.since("5.0.00"))', rendered)
        self.assertIn('SAVE_AS(UserFileMode.WRITE, ReviewedVersions.since("5.1.00"))', rendered)
        self.assertIn(
            'MODELING_TEMPLATE(UserFileMode.WRITE, ReviewedVersions.since("5.1.00"))', rendered
        )
        self.assertIn("UNIMPLEMENTED_FILE_COMMAND(UserFileMode.WRITE, Set.of())", rendered)

    def test_export_collected_animation_narrows_when_any_required_selector_narrows(self) -> None:
        required = GEN.FILE_COMMAND_ALIASES["EXPORT_COLLECTED_ANIMATION"]
        self.assertEqual(21, len(required))
        for narrowed_alias in (
            "cubism.editor-command.canvas.scene-view",
            "cubism.editor-command.canvas.scene-doc",
            "cubism.editor-command.file.animation.save-animation",
            "cubism.editor-command.file.serialize.write-xml",
            "cubism.editor-command.file.resource.set-src-file",
        ):
            self.assertIn(narrowed_alias, required)
            spans = {alias: "5.0.00-" for alias in FILE_ALIASES}
            spans[narrowed_alias] = "5.2.00-"
            self.fixture.write_record(record(spans))
            rendered = self.fixture.render()[
                "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorFileCommand.java"
            ]
            self.assertIn(
                'EXPORT_COLLECTED_ANIMATION(UserFileMode.WRITE, ReviewedVersions.since("5.2.00"))',
                rendered,
                f"narrowing {narrowed_alias} must narrow EXPORT_COLLECTED_ANIMATION",
            )

    def test_file_command_without_a_replayed_selector_advertises_nothing(self) -> None:
        rendered = self.fixture.render()[
            "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorFileCommand.java"
        ]
        self.assertIn("UNIMPLEMENTED_FILE_COMMAND(UserFileMode.WRITE, Set.of())", rendered)

    def test_unreviewed_absence_fails_closed(self) -> None:
        self.fixture.write_boundaries(boundaries({"COPY": ["5.9.09"]}))
        with self.assertRaisesRegex(GEN.CommandTableError, "unreviewed releases"):
            self.fixture.render()

    def test_boundary_for_an_unknown_constant_fails_closed(self) -> None:
        self.fixture.write_boundaries(boundaries({"NOT_A_COMMAND": ["5.0.00"]}))
        with self.assertRaisesRegex(GEN.CommandTableError, "unknown command constants"):
            self.fixture.render()

    def test_gapped_absence_fails_closed(self) -> None:
        self.fixture.write_boundaries(boundaries({"COPY": ["5.1.00"]}))
        with self.assertRaisesRegex(GEN.CommandTableError, "not one contiguous reviewed range"):
            self.fixture.render()

    def test_missing_selector_span_fails_closed(self) -> None:
        spans = {alias: "5.0.00-" for alias in FILE_ALIASES}
        del spans["cubism.editor-command.file.open-model"]
        self.fixture.write_record(record(spans))
        with self.assertRaisesRegex(GEN.CommandTableError, "no longer declares"):
            self.fixture.render()

    def test_check_reports_drift_without_writing(self) -> None:
        path = self.fixture.root / GEN.ENUM_DIR / "EditorCommand.java"
        hand_edited = path.read_text().replace(
            'COPY(ReviewedVersions.since("5.0.00"))', 'COPY(ReviewedVersions.since("5.1.00"))'
        )
        path.write_text(hand_edited)
        with contextlib.redirect_stderr(io.StringIO()) as reported:
            self.assertEqual(1, GEN.main(["--check", "--root", str(self.fixture.root)]))
        self.assertIn("EditorCommand.java", reported.getvalue())
        self.assertEqual(hand_edited, path.read_text(), "a failed check must not rewrite the file")
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(0, GEN.main(["--root", str(self.fixture.root)]))
            self.assertEqual(0, GEN.main(["--check", "--root", str(self.fixture.root)]))


if __name__ == "__main__":
    unittest.main()
