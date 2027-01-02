from __future__ import annotations

import importlib
import subprocess
import sys

from prepare_market_release_tests.common import (
    DESCRIPTOR_ENTRY,
    REPO_ROOT,
    SCRIPT,
    Fixture,
    Path,
    json,
    load_script,
    make_module,
    run_script,
    tempfile,
    unittest,
)


class PropertiesTest(unittest.TestCase):
    def test_java_parity_cases(self):
        pmr = load_script()
        cases = {
            "a = b": {"a": "b"},
            "a  b": {"a": "b"},
            "a =b": {"a": "b"},
            "a b=c": {"a": "b=c"},
            "a = b = c": {"a": "b = c"},
            "a=b=c=d": {"a": "b=c=d"},
            "a\\ b=1": {"a b": "1"},
            "a=b ": {"a": "b "},
            "a=x\\ny": {"a": "x\ny"},
            "a=\\u26A0x": {"a": "\u26a0x"},
            "a=\\d": {"a": "d"},
            "  a=b": {"a": "b"},
            "\ta=b": {"a": "b"},
            "# comment\n! other\nk=v": {"k": "v"},
            "a=x\\\n  y=2\nb=3": {"a": "xy=2", "b": "3"},
            "k=v \\\n   tail\nb=3": {"k": "v tail", "b": "3"},
            "a=b\f=c": {"a": "b\f=c"},
            "a=b\r=cc": {"a": "b", "": "cc"},
            "a=b\r\nc=d": {"a": "b", "c": "d"},
        }
        for source, expected in cases.items():
            self.assertEqual(pmr.parse_java_properties(source), expected, source)

    def test_malformed_unicode_escape_rejected(self):
        pmr = load_script()
        with self.assertRaises(ValueError):
            pmr.parse_java_properties("a=\\u12")


class ManifestValidationTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.fixture = Fixture(self.tmp)

    def tearDown(self):
        self._tmp.cleanup()

    def plan(self, plugins: list, expect_ok=True):
        manifest = self.fixture.write_manifest(plugins)
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        if expect_ok:
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), f"selected={len(plugins)}")
        return result

    def test_build_root_cache_jars_are_not_mistaken_for_the_artifact(self):
        # The test runtime unpacks its JaCoCo agent under tmp/.cache/expanded. A build-root
        # scan that recurses past libs/ reads that JAR as a second module artifact.
        pmr = load_script()
        build = self.tmp / "build" / self.fixture.build_id
        cache = build / "mcp" / "tmp" / ".cache" / "expanded" / "zip_fixture"
        cache.mkdir(parents=True, exist_ok=True)
        (cache / "jacocoagent.jar").write_bytes(b"agent")
        jar = pmr.find_jar(build, "mcp")
        self.assertEqual(jar.parent.name, "libs")
        self.assertEqual(jar.name, "mcp-0.42.0-SNAPSHOT-market-publish.jar")

    def test_empty_manifest_accepted(self):
        manifest = self.fixture.write_manifest([])
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")
        # staging an empty selection also succeeds without output or build root
        result = run_script(
            self.tmp, "--manifest", str(manifest), "--output", str(self.tmp / "out")
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")
        self.assertFalse((self.tmp / "out").exists())

    def test_default_repo_root_resolves_to_repository_root(self):
        release_dir = str(REPO_ROOT / "scripts/release")
        if release_dir not in sys.path:
            sys.path.insert(0, release_dir)
        manifest_module = importlib.import_module("turboism_release.market_release_manifest")
        default_root = manifest_module.DEFAULT_REPO_ROOT

        self.assertEqual(default_root.resolve(), REPO_ROOT.resolve())
        roster_path = default_root / "packaging/market-plugins.txt"
        self.assertTrue(roster_path.is_file(), f"missing {roster_path}")
        self.assertTrue((default_root / "packaging/market-plugins.json").is_file())
        self.assertTrue((default_root / "settings.gradle.kts").is_file())

        rostered_projects = [
            line.strip()
            for line in roster_path.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.strip().startswith("#") and line.strip() != ":plugins:core"
        ]
        self.assertTrue(rostered_projects, "expected at least one tracked market plugin")
        for project in rostered_projects:
            module = project[len(":plugins:") :]
            descriptor = default_root / "plugins" / module / "src/main/resources" / DESCRIPTOR_ENTRY
            self.assertTrue(
                descriptor.is_file(), f"missing tracked plugin descriptor: {descriptor}"
            )

        self.assertEqual(load_script().DEFAULT_REPO_ROOT, default_root)

    def test_default_repo_root_survives_moving_module_to_deeper_subdirectory(self):
        import importlib.util

        release_dir = str(REPO_ROOT / "scripts/release")
        added_path = release_dir not in sys.path
        if added_path:
            sys.path.insert(0, release_dir)
        src = REPO_ROOT / "scripts/release/turboism_release/market_release_manifest.py"
        try:
            with tempfile.TemporaryDirectory() as directory:
                fake_root = Path(directory).resolve()
                (fake_root / "settings.gradle.kts").write_text("", encoding="utf-8")
                moved = (
                    fake_root
                    / "scripts/release/turboism_release/nested/deeper/market_release_manifest.py"
                )
                moved.parent.mkdir(parents=True, exist_ok=True)
                moved.write_text(src.read_text(encoding="utf-8"), encoding="utf-8")

                spec = importlib.util.spec_from_file_location(
                    "moved_market_release_manifest", moved
                )
                self.assertIsNotNone(spec)
                module = importlib.util.module_from_spec(spec)
                spec.loader.exec_module(module)
                self.assertEqual(module.DEFAULT_REPO_ROOT.resolve(), fake_root)
        finally:
            if added_path and release_dir in sys.path:
                sys.path.remove(release_dir)

    def test_plan_uses_default_repo_root_without_override(self):
        manifest = REPO_ROOT / "packaging/market-plugins.json"
        entries = json.loads(manifest.read_text(encoding="utf-8"))["plugins"]
        expected_count = sum(entry.get("publication") == "approved" for entry in entries)
        with tempfile.TemporaryDirectory() as neutral_cwd:
            result = subprocess.run(
                [sys.executable, str(SCRIPT), "--plan"],
                cwd=neutral_cwd,
                capture_output=True,
                text=True,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), f"selected={expected_count}")
            self.assertEqual(list(Path(neutral_cwd).iterdir()), [])

    def test_real_repo_manifest_plan(self):
        manifest = REPO_ROOT / "packaging/market-plugins.json"
        entries = json.loads(manifest.read_text(encoding="utf-8"))["plugins"]
        expected_count = sum(entry.get("publication") == "approved" for entry in entries)
        result = run_script(REPO_ROOT, "--manifest", str(manifest), "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), f"selected={expected_count}")
        default_result = run_script(REPO_ROOT, "--plan")
        self.assertEqual(default_result.returncode, 0, default_result.stderr)
        self.assertEqual(default_result.stdout.strip(), f"selected={expected_count}")

    def test_market_roster_prefers_market_plugins_txt(self):
        (self.tmp / "packaging/release-plugins.txt").write_text(
            ":plugins:webdav-backup\n",
            encoding="utf-8",
        )
        (self.tmp / "packaging/market-plugins.txt").write_text(
            ":plugins:mcp\n:plugins:webdav-backup\n",
            encoding="utf-8",
        )
        self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "cubismVersions": ["5.2.03", "5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        result = run_script(self.tmp, "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=2")

    def test_release_roster_sync_gate_rejects_drift(self):
        (self.tmp / "packaging/release-plugins.txt").write_text(
            ":plugins:mcp\n:plugins:metrics\n:plugins:webdav-backup\n",
            encoding="utf-8",
        )
        result = run_script(self.tmp, "--plan")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("does not match", result.stderr)

    def test_duplicate_entries_rejected(self):
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_unsorted_entries_rejected(self):
        result = self.plan(
            [
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.2.03"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.assertIn("ASCII-sorted", result.stderr)

    def test_unknown_and_non_plugin_projects_rejected(self):
        for project in (":plugins:nope", ":runtime", "plugins:mcp"):
            self.plan(
                [
                    {
                        "project": project,
                        "channel": "stable",
                        "cubismVersions": ["5.3.02"],
                        "repository": "https://example.invalid/a",
                        "support": "https://example.invalid/b",
                    },
                ],
                expect_ok=False,
            )

    def test_core_rejected(self):
        self.plan(
            [
                {
                    "project": ":plugins:core",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_retired_id_rejected(self):
        make_module(self.tmp, "retired", "dev.turboism.plugin.logfilter", False)
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:retired")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:retired",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_duplicate_descriptor_ids_rejected(self):
        make_module(self.tmp, "mcp2", "dev.turboism.plugin.mcp", True)
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:mcp", "plugins:mcp2")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:mcp2",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_channel_rejected(self):
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "beta",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_urls_rejected(self):
        for url in (
            "http://example.invalid/a",
            "example.invalid/a",
            "https://",
            "https://exa mple.invalid/a",
        ):
            self.plan(
                [
                    {
                        "project": ":plugins:mcp",
                        "channel": "stable",
                        "cubismVersions": ["5.3.02"],
                        "repository": url,
                        "support": "https://example.invalid/b",
                    },
                ],
                expect_ok=False,
            )
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "http://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_cubism_versions_policy(self):
        # requiresCubism=true without versions
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        # requiresCubism=false with versions
        self.plan(
            [
                {
                    "project": ":plugins:metrics",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        # non-strict version string
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02.1"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02-SNAPSHOT"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_descriptor_version_strict(self):
        make_module(self.tmp, "loose", "dev.turboism.plugin.loose", True, version="0.1.0-SNAPSHOT")
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:loose")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:loose",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_schema_v2_rejected(self):
        path = self.fixture.mcp_descriptor
        text = path.read_text().replace('"schemaVersion": 3', '"schemaVersion": 2')
        path.write_text(text)
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_schema_v4_event_routes_accepted(self):
        provider = make_module(
            self.tmp,
            "provider",
            "dev.turboism.plugin.provider",
            False,
            schema_version=4,
            event_exports=[
                {
                    "id": "model.ready",
                    "contractVersion": "1.0.0",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                }
            ],
        )
        consumer = make_module(
            self.tmp,
            "consumer",
            "dev.turboism.plugin.consumer",
            False,
            schema_version=4,
            dependencies=[{"id": "dev.turboism.plugin.provider", "version": "[0.1.0,0.2.0)"}],
            event_imports=[
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": True,
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:consumer", "plugins:provider")\n'
        )
        self.fixture.build_modules(
            [
                ("provider", provider.read_bytes()),
                ("consumer", consumer.read_bytes()),
            ]
        )
        result = self.plan(
            [
                {
                    "project": ":plugins:consumer",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:provider",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ]
        )
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_schema_v4_required_provider_may_already_be_published(self):
        path = make_module(
            self.tmp,
            "consumer",
            "dev.turboism.plugin.consumer",
            False,
            schema_version=4,
            dependencies=[{"id": "dev.turboism.plugin.provider", "version": "[0.1.0,0.2.0)"}],
            event_imports=[
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": True,
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:consumer")\n'
        )
        self.fixture.build_modules([("consumer", path.read_bytes())])
        result = self.plan(
            [
                {
                    "project": ":plugins:consumer",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ]
        )
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_schema_v4_event_import_requires_dependency(self):
        path = make_module(
            self.tmp,
            "consumer",
            "dev.turboism.plugin.consumer",
            False,
            schema_version=4,
            event_imports=[
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": False,
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:consumer")\n'
        )
        self.fixture.build_modules([("consumer", path.read_bytes())])
        result = self.plan(
            [
                {
                    "project": ":plugins:consumer",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.assertIn("declared dependency", result.stderr)

    def test_missing_category_or_tags_rejected(self):
        path = self.fixture.mcp_descriptor
        text = path.read_text().replace('"category": "workflow",', "")
        path.write_text(text)
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.fixture.write_manifest([])  # reset below
        make_module(self.tmp, "notags", "dev.turboism.plugin.notags", False)
        tagless = self.tmp / "plugins/notags/src/main/resources/META-INF/turboism/plugin.json"
        tagless.write_text(tagless.read_text().replace('"tags": ["fixture", "test"],\n', ""))
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:notags")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:notags",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_missing_required_locale_rejected(self):
        make_module(self.tmp, "noja", "dev.turboism.plugin.noja", False, locales=("en", "zh-Hans"))
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:noja")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:noja",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.fixture.write_manifest([])
        make_module(
            self.tmp,
            "noko",
            "dev.turboism.plugin.noko",
            False,
            locales=("en", "ja", "zh-Hans", "zh-Hant"),
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:noko")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:noko",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_incomplete_i18n_rejected(self):
        (
            self.tmp / "plugins/mcp/src/main/resources/META-INF/turboism/i18n/"
            "messages_zh_Hans.properties"
        ).write_text("plugin.name=仅名称\n")
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.fixture.write_manifest([])
        (
            self.tmp / "plugins/mcp/src/main/resources/META-INF/turboism/i18n/"
            "messages_ja.properties"
        ).write_text("plugin.description=説明\n")
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_unknown_manifest_keys_rejected(self):
        path = self.tmp / "packaging/market-plugins.json"
        path.write_text('{"schemaVersion": 1, "plugins": [], "trust": "official"}\n')
        result = run_script(self.tmp, "--manifest", str(path), "--plan")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("unknown manifest keys", result.stderr)
        path.write_text(
            json.dumps(
                {
                    "schemaVersion": 1,
                    "plugins": [
                        {
                            "project": ":plugins:mcp",
                            "channel": "stable",
                            "cubismVersions": ["5.3.02"],
                            "repository": "https://example.invalid/a",
                            "support": "https://example.invalid/b",
                            "trust": "official",
                        }
                    ],
                }
            )
            + "\n"
        )
        result = run_script(self.tmp, "--manifest", str(path), "--plan")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("unknown entry keys", result.stderr)

    def test_bad_schema_version_rejected(self):
        path = self.tmp / "packaging/market-plugins.json"
        path.write_text('{"schemaVersion": 2, "plugins": []}\n')
        result = run_script(self.tmp, "--manifest", str(path), "--plan")
        self.assertNotEqual(result.returncode, 0)

    def test_publication_decision_selects_only_approved_plugins(self):
        manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "publication": "withheld",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "publication": "approved",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=1")

    def test_missing_publication_defaults_to_withheld(self):
        manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ],
            default_publication=None,
        )
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")

    def test_unknown_publication_value_rejected(self):
        manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "publication": "maybe",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("publication", result.stderr)

    def test_committed_manifest_declares_every_publication_decision(self):
        document = json.loads(
            (REPO_ROOT / "packaging/market-plugins.json").read_text(encoding="utf-8")
        )
        for entry in document["plugins"]:
            self.assertIn(entry.get("publication"), ("approved", "withheld"), entry["project"])

    def test_is_contaminated_entry_allows_core_io_and_rejects_runtime_core(self):
        pmr = load_script()
        for allowed in (
            "dev/turboism/core/io/Sha256.class",
            "dev/turboism/core/archive/StrictZipArchive.class",
        ):
            self.assertFalse(pmr.is_contaminated_entry(allowed), allowed)
        for rejected in (
            "dev/turboism/core/io/png/FastPngEncoder.class",
            "dev/turboism/core/event/RuntimeEventBroker.class",
            "dev/turboism/core/io/internal/Secret.class",
            "dev/turboism/core/archive/nested.jar",
        ):
            self.assertTrue(pmr.is_contaminated_entry(rejected), rejected)
