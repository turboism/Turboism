#!/usr/bin/env python3
"""Contract tests for the generate_parameterized_catalog.py renderer."""

from __future__ import annotations

import contextlib
import importlib.util
import io
import shutil
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/generate_parameterized_catalog.py"
SPEC = importlib.util.spec_from_file_location("generate_parameterized_catalog", SCRIPT)
GEN = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(GEN)


class GenerateParameterizedCatalogTest(unittest.TestCase):
    def test_committed_catalogs_are_in_sync(self) -> None:
        self.assertEqual(0, GEN.main(["--check", "--root", str(ROOT)]))

    def test_check_reports_drift_without_writing(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for rel in (
                GEN.SOURCE_RELATIVE,
                GEN.BOUNDARIES,
                GEN.ENUM_PATH,
                GEN.CONTRACT_TSV,
                GEN.EVIDENCE_TSV,
            ):
                dst = root / rel
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(ROOT / rel, dst)

            evidence_path = root / GEN.EVIDENCE_TSV
            drifted = evidence_path.read_text(encoding="utf-8").replace(
                "ENABLED_5.0.00_5.3.05", "ENABLED_5.2.03_5.3.02", 1
            )
            evidence_path.write_text(drifted, encoding="utf-8")

            with contextlib.redirect_stderr(io.StringIO()) as err:
                self.assertEqual(1, GEN.main(["--check", "--root", str(root)]))
            self.assertIn("editor-parameterized-static-evidence.tsv", err.getvalue())
            self.assertEqual(drifted, evidence_path.read_text(encoding="utf-8"))

            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(0, GEN.main(["--root", str(root)]))
                self.assertEqual(0, GEN.main(["--check", "--root", str(root)]))


if __name__ == "__main__":
    unittest.main()
