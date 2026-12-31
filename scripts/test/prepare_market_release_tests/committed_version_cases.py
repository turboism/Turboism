from __future__ import annotations

from prepare_market_release_tests.common import (
    DESCRIPTOR_ENTRY,
    Fixture,
    GIT_SHA,
    Path,
    hashlib,
    json,
    load_script,
    run_script,
    shutil,
    tempfile,
    unittest,
    zipfile,
)


class CommittedPluginVersionTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.fixture = Fixture(self.tmp)
        self.manifest = self.fixture.write_manifest(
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
        self.build_root = self.tmp / "build" / "market-publish"
        self.output = self.tmp / "release"
        self.catalog_path = self.tmp / "catalog.json"

    def tearDown(self):
        self._tmp.cleanup()

    def write_catalog(self, plugins: list) -> Path:
        doc = {
            "format": "turboism.plugin.catalog",
            "schemaVersion": 2,
            "catalogVersion": 1,
            "publishedAt": "2026-08-16T08:48:40Z",
            "plugins": plugins,
        }
        self.catalog_path.write_text(json.dumps(doc, indent=2) + "\n", encoding="utf-8")
        return self.catalog_path

    def stage_with_dependency(self, version_range):
        descriptor = json.loads(self.fixture.backup_descriptor.read_text())
        descriptor["dependencies"] = [
            {
                "id": "dev.turboism.plugin.mcp",
                "version": version_range,
                "type": "required",
                "ordering": "after",
                "reason": "fixture",
            }
        ]
        self.fixture.backup_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("webdav-backup", self.fixture.backup_descriptor.read_bytes())])
        self.write_catalog([])
        return run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )

    def test_incompatible_published_dependency_preserves_previous_output(self):
        self.output.mkdir()
        marker = self.output / "previous.txt"
        marker.write_text("previous release")
        result = self.stage_with_dependency("[0.2.0,0.3.0)")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("publication provides 0.1.0", result.stderr)
        self.assertEqual(marker.read_text(), "previous release")
        self.assertEqual(list(self.output.iterdir()), [marker])
        self.assertEqual(list(self.tmp.glob("release.tmp-*")), [])

    def test_compatible_published_dependency_succeeds(self):
        result = self.stage_with_dependency("[0.1.0,0.2.0)")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue((self.output / "webdav-backup-0.1.0.jar").exists())

    def test_dependency_range_matches_runtime_boundaries(self):
        pmr = load_script()
        self.assertTrue(pmr.dependency_range_contains("0.67.1", "0.67.1"))
        self.assertFalse(pmr.dependency_range_contains("0.67.1", "0.67.0"))
        self.assertTrue(pmr.dependency_range_contains("[0.1.0,0.68.0)", "0.1.0"))
        self.assertFalse(pmr.dependency_range_contains("[0.1.0,0.68.0)", "0.68.0"))
        self.assertTrue(pmr.dependency_range_contains("[0.1.0,)", "0.1.0"))
        self.assertTrue(pmr.dependency_range_contains("[0.1.0,)", "9.9.9"))
        self.assertFalse(pmr.dependency_range_contains("[0.1.0,)", "0.0.9"))
        for invalid in ("[0.68.0,0.1.0)", "[00.1.0,0.68.0)", ">=0.1.0", "[0.1.0,0.2.0]"):
            with self.subTest(invalid=invalid), self.assertRaises(pmr.MarketError):
                pmr.dependency_range_contains(invalid, "0.67.1")

    def test_first_publish_keeps_tracked_version_independent_of_framework(self):
        self.write_catalog([])
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "stable",
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=2")
        # Source descriptors remain untouched at 0.1.0.
        self.assertEqual(json.loads(self.fixture.mcp_descriptor.read_text())["version"], "0.1.0")
        self.assertEqual(json.loads(self.fixture.backup_descriptor.read_text())["version"], "0.1.0")
        # Staged JARs and sidecar keep the tracked plugin version.
        names = sorted(p.name for p in self.output.iterdir())
        self.assertEqual(names, ["market-release.json", "mcp-0.1.0.jar", "webdav-backup-0.1.0.jar"])
        sidecar = json.loads((self.output / "market-release.json").read_text(encoding="utf-8"))
        for artifact in sidecar["artifacts"]:
            self.assertEqual(artifact["descriptor"]["version"], "0.1.0")
            self.assertEqual(artifact["policy"]["channel"], "stable")
            jar_path = self.output / artifact["asset"]
            with zipfile.ZipFile(jar_path) as archive:
                embedded_raw = archive.read(DESCRIPTOR_ENTRY)
            self.assertEqual(hashlib.sha256(embedded_raw).hexdigest(), artifact["descriptorSha256"])
            self.assertEqual(json.loads(embedded_raw)["version"], "0.1.0")

    def test_changed_plugin_requires_a_committed_version_and_preserves_jar_bytes(self):
        descriptor = json.loads(self.fixture.mcp_descriptor.read_text())
        descriptor["dependencies"] = [
            {
                "id": "dev.turboism.plugin.webdav",
                "version": "[0.1.0,0.2.0)",
                "type": "required",
                "ordering": "after",
                "reason": "fixture",
            }
        ]
        self.fixture.mcp_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        # First publish at 0.67.0
        self.write_catalog([])
        run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        first_sidecar = json.loads(
            (self.output / "market-release.json").read_text(encoding="utf-8")
        )
        catalog_plugins = []
        for art in first_sidecar["artifacts"]:
            published_jar = self.tmp / f"published-{art['asset']}"
            shutil.copy(self.output / art["asset"], published_jar)
            catalog_plugins.append(
                {
                    "id": art["descriptor"]["id"],
                    "releases": [
                        {
                            "version": art["descriptor"]["version"],
                            "channel": "stable",
                            "artifact": {
                                "url": published_jar.as_uri(),
                                "sha256": art["sha256"],
                                "size": art["size"],
                                "descriptorSha256": art["descriptorSha256"],
                            },
                        }
                    ],
                }
            )
        self.write_catalog(catalog_plugins)

        # Modify only mcp's class bytes; leave webdav-backup untouched.
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")

        second_out = self.tmp / "release-2"
        args = (
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(second_out),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        result = run_script(self.tmp, *args)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("commit a version above 0.1.0", result.stderr)
        self.assertFalse(second_out.exists())

        descriptor["version"] = "0.1.1"
        self.fixture.mcp_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")
        result = run_script(self.tmp, *args)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=1")
        self.assertEqual(
            sorted(p.name for p in second_out.iterdir()), ["market-release.json", "mcp-0.1.1.jar"]
        )
        second_sidecar = json.loads(
            (second_out / "market-release.json").read_text(encoding="utf-8")
        )
        self.assertEqual(len(second_sidecar["artifacts"]), 1)
        self.assertEqual(second_sidecar["artifacts"][0]["module"], "mcp")
        self.assertEqual(second_sidecar["artifacts"][0]["descriptor"]["version"], "0.1.1")
        self.assertEqual((second_out / "mcp-0.1.1.jar").read_bytes(), mcp_jar.read_bytes())

    def test_all_unchanged_skips_all_and_removes_output(self):
        self.write_catalog([])
        run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        first_sidecar = json.loads(
            (self.output / "market-release.json").read_text(encoding="utf-8")
        )
        self.write_catalog(
            [
                {
                    "id": art["descriptor"]["id"],
                    "releases": [
                        {
                            "version": art["descriptor"]["version"],
                            "channel": "stable",
                            "artifact": {
                                "sha256": art["sha256"],
                                "size": art["size"],
                                "descriptorSha256": art["descriptorSha256"],
                            },
                        }
                    ],
                }
                for art in first_sidecar["artifacts"]
            ]
        )
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")
        self.assertFalse(self.output.exists())

    def publish_once_then_catalog(self, channel: str) -> dict:
        """Publish the pristine build on one channel, then return a catalog claiming it."""
        self.write_catalog([])
        run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        sidecar = json.loads((self.output / "market-release.json").read_text(encoding="utf-8"))
        self.write_catalog(
            [
                {
                    "id": art["descriptor"]["id"],
                    "releases": [
                        {
                            "version": art["descriptor"]["version"],
                            "channel": channel,
                            "artifact": {
                                "sha256": art["sha256"],
                                "size": art["size"],
                                "descriptorSha256": art["descriptorSha256"],
                            },
                        }
                    ],
                }
                for art in sidecar["artifacts"]
            ]
        )
        return sidecar

    def test_unchanged_preview_content_requires_committed_version_for_stable(self):
        self.publish_once_then_catalog("preview")
        promoted_out = self.tmp / "release-promoted"
        args = (
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(promoted_out),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "stable",
        )
        refused = run_script(self.tmp, *args)
        self.assertNotEqual(refused.returncode, 0)
        self.assertIn("for the channel promotion", refused.stderr)
        descriptors = []
        for module, path in (
            ("mcp", self.fixture.mcp_descriptor),
            ("webdav-backup", self.fixture.backup_descriptor),
        ):
            descriptor = json.loads(path.read_text())
            descriptor["version"] = "0.1.1"
            path.write_text(json.dumps(descriptor) + "\n")
            descriptors.append((module, path.read_bytes()))
        self.fixture.build_modules(descriptors)
        result = run_script(self.tmp, *args)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=2")
        sidecar = json.loads((promoted_out / "market-release.json").read_text(encoding="utf-8"))
        for artifact in sidecar["artifacts"]:
            # A promotion needs a fresh catalog version; the channel is the only intent.
            self.assertEqual(artifact["descriptor"]["version"], "0.1.1")
            self.assertEqual(artifact["policy"]["channel"], "stable")
            self.assertTrue((promoted_out / artifact["asset"]).is_file())

    def test_unchanged_stable_content_is_not_demoted_to_preview(self):
        self.publish_once_then_catalog("stable")
        demoted_out = self.tmp / "release-demoted"
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(demoted_out),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "beta",
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")
        self.assertFalse(demoted_out.exists())

    def test_normalized_digest_skips_when_zip_order_or_timestamps_differ(self):
        pmr = load_script()
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        reordered = self.tmp / "reordered-mcp.jar"
        with zipfile.ZipFile(mcp_jar, "r") as source:
            infos = list(reversed(source.infolist()))
            with zipfile.ZipFile(reordered, "w") as target:
                for info in infos:
                    data = source.read(info.filename)
                    if info.filename == DESCRIPTOR_ENTRY:
                        data = pmr.rewrite_descriptor_version(data, "0.67.3")
                    zinfo = zipfile.ZipInfo(info.filename, date_time=(2025, 6, 1, 12, 0, 0))
                    target.writestr(zinfo, data)
        reordered_bytes = reordered.read_bytes()
        self.assertEqual(
            pmr.jar_content_digest(mcp_jar.read_bytes()), pmr.jar_content_digest(reordered_bytes)
        )
        release_entry = {
            "version": "0.67.3",
            "artifact": {
                "url": reordered.as_uri(),
                "sha256": hashlib.sha256(reordered_bytes).hexdigest(),
                "size": len(reordered_bytes),
                "descriptorSha256": "0" * 64,
            },
        }
        _, loader = pmr.load_catalog(str(self.write_catalog([])))
        self.assertTrue(
            pmr.jar_matches_catalog_release(
                mcp_jar.read_bytes(),
                self.fixture.mcp_descriptor.read_bytes(),
                release_entry,
                loader,
            )
        )

    def test_beta_maps_to_preview_and_nightly_never_publishes(self):
        self.write_catalog([])
        nightly = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "nightly",
        )
        self.assertEqual(nightly.returncode, 0, nightly.stderr)
        self.assertEqual(nightly.stdout.strip(), "selected=0")
        self.assertFalse(self.output.exists())

        beta = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "beta",
        )
        self.assertEqual(beta.returncode, 0, beta.stderr)
        self.assertEqual(beta.stdout.strip(), "selected=2")
        sidecar = json.loads((self.output / "market-release.json").read_text(encoding="utf-8"))
        for artifact in sidecar["artifacts"]:
            self.assertEqual(artifact["descriptor"]["version"], "0.1.0")
            self.assertEqual(artifact["policy"]["channel"], "preview")

    def test_framework_bundle_rejects_an_older_committed_plugin_version(self):
        pmr = load_script()
        bundled = self.tmp / "bundled"
        bundled.mkdir()
        shutil.copy(
            self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar", bundled / "mcp.jar"
        )
        self.publish_once_then_catalog("stable")
        self.assertEqual(
            pmr.verify_bundled_versions(self.tmp, bundled, str(self.catalog_path), None), 1
        )
        catalog = json.loads(self.catalog_path.read_text())
        published = catalog["plugins"][0]
        published["releases"][0]["version"] = "0.1.1"
        self.catalog_path.write_text(json.dumps(catalog) + "\n")
        with self.assertRaisesRegex(pmr.MarketError, "older than catalog version 0.1.1"):
            pmr.verify_bundled_versions(self.tmp, bundled, str(self.catalog_path), None)

    def test_contaminated_jar_entry_is_rejected_before_staging(self):
        self.write_catalog([])
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("native/pi-mcp-extension.mjs", "export default {};\n")
        res = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "beta",
        )
        self.assertNotEqual(res.returncode, 0)
        self.assertIn("contaminated plugin entry 'native/pi-mcp-extension.mjs'", res.stderr)
        self.assertFalse(self.output.exists())

    def test_check_only_rejects_unbumped_changed_jar_without_output_or_revision(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")

        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn(
            "dev.turboism.plugin.mcp: commit a version above 0.1.0 for the changed plugin content",
            result.stderr,
        )
        self.assertFalse((self.tmp / "build/market-release").exists())
        self.assertFalse(self.output.exists())

    def test_check_only_accepts_unchanged_and_bumped_jars_without_writing_files(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        unchanged = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
        )
        self.assertEqual(unchanged.returncode, 0, unchanged.stderr)
        self.assertEqual(unchanged.stdout.strip(), "selected=0")
        self.assertFalse((self.tmp / "build/market-release").exists())
        self.assertFalse(self.output.exists())

        descriptor = json.loads(self.fixture.mcp_descriptor.read_text())
        descriptor["version"] = "0.1.1"
        self.fixture.mcp_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")

        bumped = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
        )
        self.assertEqual(bumped.returncode, 0, bumped.stderr)
        self.assertEqual(bumped.stdout.strip(), "selected=1")
        self.assertFalse((self.tmp / "build/market-release").exists())
        self.assertFalse(self.output.exists())

    def test_check_only_requires_build_root_and_enforces_dependencies(self):
        missing_build_root = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--check-only",
        )
        self.assertNotEqual(missing_build_root.returncode, 0)
        self.assertIn("error: --build-root", missing_build_root.stderr)

        descriptor = json.loads(self.fixture.backup_descriptor.read_text())
        descriptor["dependencies"] = [
            {
                "id": "dev.turboism.plugin.mcp",
                "version": "[0.2.0,0.3.0)",
                "type": "required",
                "ordering": "after",
                "reason": "fixture",
            }
        ]
        self.fixture.backup_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("webdav-backup", self.fixture.backup_descriptor.read_bytes())])
        self.write_catalog([])
        incompatible = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
        )
        self.assertNotEqual(incompatible.returncode, 0)
        self.assertIn("publication provides 0.1.0", incompatible.stderr)

    def test_repeatable_project_selection_in_plan_check_only_and_stage(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        # Empty --project preserves full selection (used by workflow_dispatch blank input).
        blank_plan = run_script(
            self.tmp, "--manifest", str(self.manifest), "--project", "", "--plan"
        )
        self.assertEqual(blank_plan.returncode, 0, blank_plan.stderr)
        self.assertEqual(blank_plan.stdout.strip(), "selected=2")

        # Repeatable --project selects multiple plugins in one invocation.
        multi_plan = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--project",
            ":plugins:mcp",
            "--project",
            ":plugins:webdav-backup",
            "--plan",
        )
        self.assertEqual(multi_plan.returncode, 0, multi_plan.stderr)
        self.assertEqual(multi_plan.stdout.strip(), "selected=2")

        # Modify webdav-backup without bumping; checking only mcp passes while checking both fails.
        backup_jar = (
            self.build_root / "webdav-backup/libs/webdav-backup-0.42.0-SNAPSHOT-market-publish.jar"
        )
        with zipfile.ZipFile(backup_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")

        mcp_only = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
            "--project",
            ":plugins:mcp",
        )
        self.assertEqual(mcp_only.returncode, 0, mcp_only.stderr)
        self.assertEqual(mcp_only.stdout.strip(), "selected=0")

        both = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
            "--project",
            ":plugins:mcp",
            "--project",
            ":plugins:webdav-backup",
        )
        self.assertNotEqual(both.returncode, 0)
        self.assertIn(
            "dev.turboism.plugin.webdav: commit a version above 0.1.0 for the changed plugin content",
            both.stderr,
        )

        # Any unapproved project in a repeatable --project list fails closed.
        unknown = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--project",
            ":plugins:mcp",
            "--project",
            ":plugins:metrics",
            "--plan",
        )
        self.assertNotEqual(unknown.returncode, 0)
        self.assertIn("':plugins:metrics' is not approved for publication", unknown.stderr)

    def test_check_only_and_verify_bundled_aggregate_multiple_drifted_plugins(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)
        for mod in ("mcp", "webdav-backup"):
            jar = self.build_root / f"{mod}/libs/{mod}-0.42.0-SNAPSHOT-market-publish.jar"
            with zipfile.ZipFile(jar, "a") as archive:
                archive.writestr("dev/turboism/plugin/fixture/Drift.class", b"drifted")

        report_path = self.tmp / "check-report.json"
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--report-json",
            str(report_path),
            "--check-only",
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("2 plugin(s) failed release validation", result.stderr)
        self.assertIn("dev.turboism.plugin.mcp", result.stderr)
        self.assertIn("dev.turboism.plugin.webdav", result.stderr)
        report = json.loads(report_path.read_text(encoding="utf-8"))
        self.assertEqual(len(report["errors"]), 2)
        self.assertEqual({item["module"] for item in report["errors"]}, {"mcp", "webdav-backup"})

        bundled = self.tmp / "bundled-plugins"
        bundled.mkdir()
        for mod in ("mcp", "webdav-backup"):
            shutil.copy2(
                self.build_root / f"{mod}/libs/{mod}-0.42.0-SNAPSHOT-market-publish.jar",
                bundled / f"{mod}.jar",
            )
        verify = run_script(
            self.tmp,
            "--verify-bundled",
            str(bundled),
            "--catalog",
            str(self.catalog_path),
        )
        self.assertNotEqual(verify.returncode, 0)
        self.assertIn("2 plugin(s) failed release validation", verify.stderr)
        self.assertIn("dev.turboism.plugin.mcp", verify.stderr)
        self.assertIn("dev.turboism.plugin.webdav", verify.stderr)

    def test_stage_allow_partial_skips_drifted_and_required_dependents(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        # Drift mcp without bumping its version; bump webdav-backup and make it require mcp.
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Drift.class", b"drifted")

        backup_desc = json.loads(self.fixture.backup_descriptor.read_text())
        backup_desc["version"] = "0.1.1"
        backup_desc["dependencies"] = [
            {
                "id": "dev.turboism.plugin.mcp",
                "version": "[0.1.0,1.0.0)",
                "type": "required",
                "ordering": "after",
                "reason": "fixture",
            }
        ]
        self.fixture.backup_descriptor.write_text(json.dumps(backup_desc) + "\n")
        self.fixture.build_modules([("webdav-backup", self.fixture.backup_descriptor.read_bytes())])

        report_path = self.tmp / "partial-report.json"
        res = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            "a" * 40,
            "--catalog",
            str(self.catalog_path),
            "--allow-partial",
            "--report-json",
            str(report_path),
        )
        self.assertEqual(res.returncode, 0, res.stderr)
        self.assertIn("selected=0", res.stdout)
        self.assertIn("skipped=2", res.stdout)
        report = json.loads(report_path.read_text(encoding="utf-8"))
        self.assertEqual(len(report["selected"]), 0)
        self.assertEqual(
            {(item["module"], item["category"]) for item in report["skipped"]},
            {("mcp", "drift"), ("webdav-backup", "dependency")},
        )

        # Now remove the dependency so webdav-backup is healthy and stages while mcp is skipped.
        backup_desc["dependencies"] = []
        self.fixture.backup_descriptor.write_text(json.dumps(backup_desc) + "\n")
        self.fixture.build_modules([("webdav-backup", self.fixture.backup_descriptor.read_bytes())])
        res2 = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            "a" * 40,
            "--catalog",
            str(self.catalog_path),
            "--allow-partial",
            "--report-json",
            str(report_path),
        )
        self.assertEqual(res2.returncode, 0, res2.stderr)
        self.assertIn("selected=1", res2.stdout)
        self.assertIn("skipped=1", res2.stdout)
        sidecar = json.loads((self.output / "market-release.json").read_text(encoding="utf-8"))
        self.assertEqual([a["module"] for a in sidecar["artifacts"]], ["webdav-backup"])
        self.assertTrue((self.output / "webdav-backup-0.1.1.jar").is_file())
        self.assertFalse((self.output / "mcp-0.1.0.jar").exists())

        # --allow-partial must be rejected in --check-only mode.
        bad = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
            "--allow-partial",
        )
        self.assertNotEqual(bad.returncode, 0)
        self.assertIn("--allow-partial is only supported when staging", bad.stderr)

    def test_check_only_base_build_root_isolates_preexisting_main_drift(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        # Simulate pre-existing drift on main: mcp JAR already differs from catalog in BOTH base and head.
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/PreExisting.class", b"main-drift")
        base_build_root = self.tmp / "base-build-root"
        shutil.copytree(self.build_root, base_build_root)

        report_path = self.tmp / "isolated-report.json"
        isolated = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--base-build-root",
            str(base_build_root),
            "--catalog",
            str(self.catalog_path),
            "--report-json",
            str(report_path),
            "--check-only",
        )
        self.assertEqual(isolated.returncode, 0, isolated.stderr)
        self.assertIn("pre-existing base branch drift", isolated.stderr)
        report = json.loads(report_path.read_text(encoding="utf-8"))
        self.assertEqual([item["module"] for item in report["baselineDrifted"]], ["mcp"])
        self.assertEqual(report["errors"], [])

        # If the PR itself modifies webdav-backup without bumping, it must fail while still isolating mcp.
        backup_jar = (
            self.build_root / "webdav-backup/libs/webdav-backup-0.42.0-SNAPSHOT-market-publish.jar"
        )
        with zipfile.ZipFile(backup_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/PrChange.class", b"pr-drift")
        pr_fail = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--base-build-root",
            str(base_build_root),
            "--catalog",
            str(self.catalog_path),
            "--report-json",
            str(report_path),
            "--check-only",
        )
        self.assertNotEqual(pr_fail.returncode, 0)
        self.assertIn("dev.turboism.plugin.webdav", pr_fail.stderr)
        report2 = json.loads(report_path.read_text(encoding="utf-8"))
        self.assertEqual([item["module"] for item in report2["baselineDrifted"]], ["mcp"])
        self.assertEqual([item["module"] for item in report2["errors"]], ["webdav-backup"])

    def test_dual_baseline_manifest_blocks_async_window_unbumped_and_downgrade(self):
        # Live catalog is still at 0.1.0, while a release candidate for mcp@0.1.1 was staged into baseline.
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        mcp_desc = json.loads(self.fixture.mcp_descriptor.read_text())
        mcp_desc["version"] = "0.1.1"
        self.fixture.mcp_descriptor.write_text(json.dumps(mcp_desc) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/V1.class", b"candidate-0.1.1")

        baseline_path = self.tmp / "market-release-baseline.json"
        staged = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            "a" * 40,
            "--catalog",
            str(self.catalog_path),
            "--write-baseline",
            str(baseline_path),
        )
        self.assertEqual(staged.returncode, 0, staged.stderr)
        self.assertTrue(baseline_path.is_file())
        sidecar_path = self.output / "market-release.json"

        # 1. Identical 0.1.1 passes against both baseline manifest and sidecar baseline.
        for candidate_baseline in (baseline_path, sidecar_path):
            ok = run_script(
                self.tmp,
                "--manifest",
                str(self.manifest),
                "--build-root",
                str(self.build_root),
                "--catalog",
                str(self.catalog_path),
                "--baseline-manifest",
                str(candidate_baseline),
                "--check-only",
            )
            self.assertEqual(ok.returncode, 0, ok.stderr)

        # 2. Modifying mcp@0.1.1 in the async window without bumping to 0.1.2 is BLOCKED.
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/V2.class", b"async-window-change")
        blocked = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--baseline-manifest",
            str(baseline_path),
            "--check-only",
        )
        self.assertNotEqual(blocked.returncode, 0)
        self.assertIn("commit a version above 0.1.1", blocked.stderr)
        self.assertIn("locked release baseline", blocked.stderr)

        # 3. Bumping to 0.1.2 passes.
        mcp_desc["version"] = "0.1.2"
        self.fixture.mcp_descriptor.write_text(json.dumps(mcp_desc) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/V2.class", b"async-window-change")
        bumped = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--baseline-manifest",
            str(baseline_path),
            "--check-only",
        )
        self.assertEqual(bumped.returncode, 0, bumped.stderr)
        self.assertEqual(bumped.stdout.strip(), "selected=1")
