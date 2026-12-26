"""SDK first-release tracking decides the lowest API a plugin can declare."""

import importlib.util
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
spec = importlib.util.spec_from_file_location("sdk_api_since", ROOT / "scripts/sdk_api_since.py")
SINCE = importlib.util.module_from_spec(spec)
spec.loader.exec_module(SINCE)

OLD = "dev.turboism.sdk.Old"
NEW = "dev.turboism.sdk.New"


class SdkApiSinceTest(unittest.TestCase):
    def table(self):
        return SINCE.build_since(
            [
                ("0.67.0", [OLD, f"{OLD}#run:()V"]),
                ("0.68.0", [OLD, f"{OLD}#run:()V", f"{OLD}#extra:()V", NEW, f"{NEW}#make:()V"]),
            ]
        )

    def test_release_tags_freeze_at_stable_or_at_the_first_beta(self):
        tags = [
            "v0.66.0",
            "v0.67.0-beta.1",
            "v0.67.0",
            "v0.68.0-beta.1",
            "v0.68.0-beta.2",
            "v0.68.0-0.nightly.71",
            "v0.69.0-beta.1",
        ]
        self.assertEqual(
            SINCE.release_tags(tags),
            [("0.67.0", "v0.67.0"), ("0.68.0", "v0.68.0-beta.1"), ("0.69.0", "v0.69.0-beta.1")],
        )

    def test_members_inherit_their_class_release_and_baseline_is_omitted(self):
        table = self.table()
        self.assertEqual(table["classes"], {NEW: "0.68.0"})
        self.assertEqual(table["members"], {f"{OLD}#extra:()V": "0.68.0"})
        self.assertEqual(SINCE.since_of(table, f"{OLD}#run:()V"), "0.67.0")
        self.assertEqual(SINCE.since_of(table, f"{NEW}#make:()V"), "0.68.0")

    def test_floor_takes_newest_link_but_accepts_older_inherited_declaration(self):
        table = self.table()
        lines = [
            f"toy\t{OLD}\t{OLD} {OLD}#run:()V",
            f"toy\t{OLD}\t{OLD} UNRESOLVED:{OLD}#getClass:()V",
            f"other\t{OLD}\t{OLD} {OLD}#extra:()V",
        ]
        floors = SINCE.plugin_floors(table, lines)
        self.assertEqual(floors["toy"][0], "0.67.0")
        self.assertEqual(floors["other"][0], "0.68.0")
        self.assertEqual(SINCE.plugin_floors(table, [f"x\t{NEW}\t{NEW}"])["x"][0], "0.68.0")

    def test_member_added_after_the_first_release_belongs_to_the_next_base(self):
        baseline = [OLD, f"{OLD}#run:()V"]
        later = baseline + [NEW, f"{NEW}#make:()V"]
        table = SINCE.build_since([("0.67.0", baseline), ("0.70.3", baseline), ("0.70.4", later)])
        self.assertEqual(SINCE.since_of(table, NEW), "0.70.4")
        self.assertEqual(SINCE.since_of(table, f"{OLD}#run:()V"), "0.67.0")

    def test_surface_change_inside_a_released_base_names_the_version_bump(self):
        frozen = "class\tname=dev/turboism/sdk/Old\tflags=public\n"
        current = frozen + "class\tname=dev/turboism/sdk/New\tflags=public\n"
        failures = SINCE.surface_failures(frozen, current, "0.70.3", "v0.70.3-beta.1")
        self.assertEqual(len(failures), 1)
        self.assertIn("v0.70.3-beta.1", failures[0])
        self.assertIn("turboismFrameworkVersion", failures[0])
        self.assertEqual(SINCE.surface_failures(frozen, frozen, "0.70.3", "v0.70.3-beta.1"), [])

    def test_python_surface_change_inside_a_released_base_names_the_version_bump(self):
        frozen = '{"schemaVersion": 2, "modules": {"turboism.a": {"classes": {}, "functions": {}, "constants": {}}}}\n'
        current = '{"schemaVersion": 2, "modules": {"turboism.a": {"classes": {}, "functions": {"new_fn": {}}, "constants": {}}}}\n'
        failures = SINCE.python_surface_failures(frozen, current, "0.70.20", "v0.70.20-beta.1")
        self.assertEqual(len(failures), 1)
        self.assertIn("v0.70.20-beta.1", failures[0])
        self.assertIn("turboismFrameworkVersion", failures[0])
        self.assertIn("python-current.json", failures[0])
        self.assertEqual(
            SINCE.python_surface_failures(frozen, frozen, "0.70.20", "v0.70.20-beta.1"), []
        )

    def test_python_since_indexing_and_plugin_floor_validation(self):
        import json
        import tempfile

        snap_067 = {
            "schemaVersion": 2,
            "modules": {
                "turboism.demo": {
                    "classes": {
                        "Service": {
                            "methods": {"old_call": {}},
                            "fields": {},
                            "constants": {},
                            "enumMembers": [],
                        }
                    },
                    "functions": {},
                    "constants": {},
                }
            },
        }
        snap_070 = {
            "schemaVersion": 2,
            "modules": {
                "turboism.demo": {
                    "classes": {
                        "Service": {
                            "methods": {"old_call": {}, "new_call": {}},
                            "fields": {},
                            "constants": {},
                            "enumMembers": [],
                        },
                        "NewWidget": {
                            "methods": {"ping": {}},
                            "fields": {},
                            "constants": {},
                            "enumMembers": [],
                        },
                    },
                    "functions": {},
                    "constants": {},
                }
            },
        }
        table = SINCE.build_python_since(
            [
                ("0.67.0", SINCE.enumerate_python_surface(snap_067)),
                ("0.70.20", SINCE.enumerate_python_surface(snap_070)),
            ],
            baseline="0.67.0",
        )
        self.assertEqual(SINCE.python_since_of(table, "turboism.demo.Service"), "0.67.0")
        self.assertEqual(SINCE.python_since_of(table, "turboism.demo.Service#new_call"), "0.70.20")
        self.assertEqual(SINCE.python_since_of(table, "turboism.demo.NewWidget"), "0.70.20")
        self.assertEqual(SINCE.python_since_of(table, "turboism.demo.NewWidget#ping"), "0.70.20")

        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            bad_plugin = tmp / "bad-py"
            bad_plugin.mkdir()
            (bad_plugin / "plugin.json").write_text(
                json.dumps(
                    {
                        "schemaVersion": 3,
                        "id": "com.example.bad-py",
                        "name": "Bad Py",
                        "version": "1.0.0",
                        "language": "py",
                        "entry": "main.py:Plugin",
                        "turboismApi": "[0.67.0,1.0.0)",
                        "environment": {"requiresCubism": False},
                    }
                ),
                encoding="utf-8",
            )
            (bad_plugin / "main.py").write_text(
                "from turboism.demo import NewWidget\n\nclass Plugin:\n    def run(self):\n        return NewWidget\n",
                encoding="utf-8",
            )

            good_plugin = tmp / "good-py"
            good_plugin.mkdir()
            (good_plugin / "plugin.json").write_text(
                json.dumps(
                    {
                        "schemaVersion": 3,
                        "id": "com.example.good-py",
                        "name": "Good Py",
                        "version": "1.0.0",
                        "language": "py",
                        "entry": "main.py:Plugin",
                        "turboismApi": "[0.70.20,1.0.0)",
                        "environment": {"requiresCubism": False},
                    }
                ),
                encoding="utf-8",
            )
            (good_plugin / "main.py").write_text(
                "from turboism.demo import NewWidget\n\nclass Plugin:\n    def run(self):\n        return NewWidget\n",
                encoding="utf-8",
            )

            refs = SINCE.extract_python_plugin_sdk_refs(bad_plugin)
            self.assertIn("turboism.demo.NewWidget", refs)

            failures = SINCE.check_python_plugins(
                table,
                [f"bad-py={bad_plugin}", f"good-py={good_plugin}"],
            )
            self.assertEqual(len(failures), 1)
            self.assertIn("bad-py", failures[0])
            self.assertIn("0.70.20", failures[0])
            self.assertIn("turboism.demo.NewWidget", failures[0])


if __name__ == "__main__":
    unittest.main()
