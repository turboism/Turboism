from __future__ import annotations

from prepare_market_release_tests.common import (
    CATALOGS,
    DESCRIPTOR_ENTRY,
    GIT_SHA,
    REPO_ROOT,
    WORKFLOW,
    Fixture,
    Path,
    hashlib,
    json,
    make_jar,
    make_module,
    os,
    run_script,
    shutil,
    tempfile,
    unittest,
    zipfile,
)


class StagingTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.fixture = Fixture(self.tmp)
        self.manifest = self.fixture.root / "packaging/market-plugins.json"
        self.output = self.tmp / "release"
        self.build_root = self.tmp / "build" / "market-publish"

    def tearDown(self):
        self._tmp.cleanup()

    def stage(self, expect_ok=True, *extra):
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
            *extra,
        )
        if expect_ok:
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), "selected=2")
        return result

    def test_stage_skips_withheld_plugins(self):
        self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "preview",
                    "publication": "withheld",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "publication": "approved",
                    "cubismVersions": ["5.2.03", "5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        result = self.stage(False)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=1")
        names = sorted(path.name for path in self.output.iterdir())
        self.assertEqual(names, ["market-release.json", "webdav-backup-0.1.0.jar"])
        sidecar = json.loads((self.output / "market-release.json").read_text())
        self.assertEqual([a["project"] for a in sidecar["artifacts"]], [":plugins:webdav-backup"])
        withheld = self.stage(False, "--project", ":plugins:mcp")
        self.assertNotEqual(withheld.returncode, 0)
        self.assertIn("is not approved for publication", withheld.stderr)

    def test_stage_limits_publication_to_the_requested_project(self):
        project = ":plugins:webdav-backup"
        result = self.stage(False, "--project", project)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=1")
        sidecar = json.loads((self.output / "market-release.json").read_text())
        self.assertEqual([artifact["project"] for artifact in sidecar["artifacts"]], [project])

    def test_approved_plugin_requiring_withheld_plugin_fails_closed(self):
        dependent = make_module(
            self.tmp,
            "dependent",
            "dev.turboism.plugin.dependent",
            requires_cubism=False,
            dependencies=[
                {
                    "id": "dev.turboism.plugin.mcp",
                    "version": "[0.1.0,1.0.0)",
                    "type": "required",
                    "ordering": "after",
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\n'
            'include("plugins:mcp", "plugins:webdav-backup", "plugins:dependent")\n'
        )
        self.fixture.build_modules([("dependent", dependent.read_bytes())])
        self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:dependent",
                    "channel": "stable",
                    "publication": "approved",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/dependent",
                    "support": "https://example.invalid/dependent/support",
                },
                {
                    "project": ":plugins:mcp",
                    "channel": "preview",
                    "publication": "withheld",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
            ]
        )
        result = self.stage(False)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("withholds", result.stderr)
        self.assertFalse(self.output.exists())

    def test_stage_outputs_and_sidecar(self):
        self.stage()
        names = sorted(path.name for path in self.output.iterdir())
        self.assertEqual(names, ["market-release.json", "mcp-0.1.0.jar", "webdav-backup-0.1.0.jar"])
        sidecar = json.loads((self.output / "market-release.json").read_text())
        self.assertEqual(sidecar["schemaVersion"], 1)
        self.assertEqual(sidecar["format"], "turboism.market-release")
        self.assertEqual(sidecar["source"], {"revision": GIT_SHA})
        artifacts = sidecar["artifacts"]
        self.assertEqual(
            [a["project"] for a in artifacts], [":plugins:mcp", ":plugins:webdav-backup"]
        )
        mcp = artifacts[0]
        self.assertEqual(mcp["module"], "mcp")
        self.assertEqual(mcp["asset"], "mcp-0.1.0.jar")
        self.assertEqual(mcp["size"], (self.output / "mcp-0.1.0.jar").stat().st_size)
        self.assertEqual(
            mcp["sha256"], hashlib.sha256((self.output / "mcp-0.1.0.jar").read_bytes()).hexdigest()
        )
        self.assertEqual(
            mcp["descriptorSha256"],
            hashlib.sha256(self.fixture.mcp_descriptor.read_bytes()).hexdigest(),
        )
        self.assertEqual(mcp["policy"]["channel"], "preview")
        self.assertEqual(mcp["policy"]["cubismVersions"], ["5.3.02"])
        self.assertEqual(mcp["descriptor"]["id"], "dev.turboism.plugin.mcp")
        self.assertEqual(mcp["descriptor"]["version"], "0.1.0")
        self.assertEqual(mcp["descriptor"]["category"], "workflow")
        self.assertEqual(mcp["descriptor"]["tags"], ["fixture", "test"])
        self.assertEqual(mcp["descriptor"]["turboismApi"], "[0.67.0,1.0.0)")
        self.assertEqual(mcp["descriptor"]["environment"], {"requiresCubism": True, "ui": "none"})
        self.assertEqual(mcp["descriptor"]["publishedEvents"], [])
        self.assertEqual(mcp["descriptor"]["subscribedEvents"], [])
        self.assertEqual(mcp["descriptor"]["author"], "Turboism Contributors")
        self.assertEqual(mcp["localizations"]["en"]["name"], "en mcp plugin")
        self.assertEqual(
            mcp["localizations"]["en"]["description"],
            "Loopback MCP server for Turboism automation.",
        )
        self.assertEqual(mcp["localizations"]["zh-Hans"]["name"], "zh-Hans mcp plugin")
        self.assertEqual(mcp["localizations"]["zh-Hant"]["name"], "zh-Hant mcp plugin")
        self.assertEqual(mcp["localizations"]["ja"]["name"], "ja mcp plugin")
        self.assertEqual(mcp["localizations"]["ko"]["name"], "ko mcp plugin")
        self.assertEqual(sorted(mcp["localizations"]), ["en", "ja", "ko", "zh-Hans", "zh-Hant"])
        backup = artifacts[1]
        self.assertEqual(backup["policy"]["channel"], "stable")
        self.assertEqual(backup["policy"]["cubismVersions"], ["5.2.03", "5.3.02"])

    def test_schema_v4_sidecar_publishes_event_metadata(self):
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
        self.manifest = self.fixture.write_manifest(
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
        self.fixture.build_modules(
            [
                ("consumer", consumer.read_bytes()),
                ("provider", provider.read_bytes()),
            ]
        )

        self.stage()

        sidecar = json.loads((self.output / "market-release.json").read_text())
        by_id = {item["descriptor"]["id"]: item["descriptor"] for item in sidecar["artifacts"]}
        self.assertEqual(
            by_id["dev.turboism.plugin.provider"]["publishedEvents"],
            [
                {
                    "id": "model.ready",
                    "contractVersion": "1.0.0",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                }
            ],
        )
        self.assertEqual(
            by_id["dev.turboism.plugin.consumer"]["subscribedEvents"],
            [
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": True,
                }
            ],
        )

    def test_byte_identical_rerun(self):
        self.stage()
        first = {p.name: p.read_bytes() for p in self.output.iterdir()}
        self.stage()
        second = {p.name: p.read_bytes() for p in self.output.iterdir()}
        self.assertEqual(first, second)
        self.assertEqual(
            sorted(first), ["market-release.json", "mcp-0.1.0.jar", "webdav-backup-0.1.0.jar"]
        )

    def test_deterministic_across_directories(self):
        self.stage()
        other = self.tmp / "release-other"
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(other),
            "--source-revision",
            GIT_SHA,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        for name in ("mcp-0.1.0.jar", "market-release.json"):
            self.assertEqual((self.output / name).read_bytes(), (other / name).read_bytes())

    def test_ambiguous_jars_rejected_and_output_untouched(self):
        self.output.mkdir(parents=True)
        marker = self.output / "marker"
        marker.write_text("keep")
        extra = self.tmp / "build/market-publish/mcp/libs/extra.jar"
        shutil.copy(
            self.tmp / "build/market-publish/mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar", extra
        )
        result = self.stage(expect_ok=False)
        self.assertIn("ambiguous", result.stderr)
        self.assertEqual(marker.read_text(), "keep")
        self.assertEqual(sorted(p.name for p in self.output.iterdir()), ["marker"])
        self.assertFalse(any(self.tmp.glob("release.tmp-*")))

    def test_symlink_jar_rejected(self):
        libs = self.tmp / "build/market-publish/mcp/libs"
        target = libs / "mcp-0.42.0-SNAPSHOT-market-publish.jar"
        link = libs / "link.jar"
        os.symlink(target, link)
        target.unlink()
        result = self.stage(expect_ok=False)
        self.assertIn("symlink JAR is not allowed", result.stderr)

    def test_oversized_jar_rejected(self):
        libs = self.tmp / "build/market-publish/mcp/libs"
        for stale in libs.glob("*.jar"):
            stale.unlink()
        make_jar(
            self.tmp / "build/market-publish/mcp",
            self.fixture.mcp_descriptor.read_bytes(),
            {},
            "mcp",
            pad=17 * 1024 * 1024,
        )
        result = self.stage(expect_ok=False)
        self.assertIn("exceeds", result.stderr)
        self.assertFalse(self.output.exists())

    def test_missing_jar_rejected(self):
        shutil.rmtree(self.tmp / "build/market-publish/webdav-backup")
        result = self.stage(expect_ok=False)
        self.assertIn("webdav-backup", result.stderr)
        self.assertFalse(self.output.exists())
        self.assertFalse(self.output.exists())

    def test_embedded_descriptor_mismatch_rejected(self):
        libs = self.tmp / "build/market-publish/mcp/libs"
        jar = libs / "mcp-0.42.0-SNAPSHOT-market-publish.jar"
        rewritten = self.tmp / "rewritten.jar"
        with zipfile.ZipFile(jar) as source:
            with zipfile.ZipFile(rewritten, "w") as target:
                for info in source.infolist():
                    data = source.read(info.filename)
                    if info.filename == DESCRIPTOR_ENTRY:
                        data = data.replace(b'"version": "0.1.0"', b'"version": "9.9.9"')
                    target.writestr(info, data)
        jar.unlink()
        rewritten.rename(jar)
        result = self.stage(expect_ok=False)
        self.assertIn("does not match tracked descriptor", result.stderr)
        self.assertFalse(self.output.exists())

    def test_embedded_i18n_incomplete_rejected(self):
        libs = self.tmp / "build/market-publish/mcp/libs"
        jar = libs / "mcp-0.42.0-SNAPSHOT-market-publish.jar"
        rewritten = self.tmp / "rewritten.jar"
        with zipfile.ZipFile(jar) as source:
            with zipfile.ZipFile(rewritten, "w") as target:
                for info in source.infolist():
                    data = source.read(info.filename)
                    if info.filename == CATALOGS["ja"]:
                        data = data.replace(b"plugin.description=", b"other.key=")
                    target.writestr(info, data)
        jar.unlink()
        rewritten.rename(jar)
        result = self.stage(expect_ok=False)
        self.assertIn("plugin.description", result.stderr)
        self.assertFalse(self.output.exists())

    def test_missing_conditional_args_rejected(self):
        manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ]
        )
        for missing, expected in (("--output", "--output"), ("--build-root", "--build-root")):
            args = ["--manifest", str(manifest), "--source-revision", GIT_SHA]
            if missing == "--output":
                args += ["--build-root", str(self.tmp / "build")]
            else:
                args += ["--output", str(self.tmp / "out")]
            result = run_script(self.tmp, *args)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn(f"error: {expected}", result.stderr)
            self.assertNotIn("Traceback", result.stderr)
        # both missing
        result = run_script(self.tmp, "--manifest", str(manifest), "--source-revision", GIT_SHA)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("error: --build-root", result.stderr)
        self.assertNotIn("Traceback", result.stderr)
        self.assertFalse((self.tmp / "out").exists())

    def test_malformed_revision_rejected(self):
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            "not-a-sha",
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("source-revision", result.stderr)

    def test_failure_leaves_no_partial_output(self):
        shutil.rmtree(self.tmp / "build/market-publish/webdav-backup")
        result = self.stage(expect_ok=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.output.exists())
        leftovers = list(self.tmp.glob("release.tmp-*"))
        self.assertEqual(leftovers, [])


class WorkflowStaticTest(unittest.TestCase):
    def test_all_checkouts_drop_persisted_credentials(self):
        for name in (
            "publish-selected-plugins.yml",
            "macos-packaging-verification.yml",
            "windows-managed-launch-verification.yml",
        ):
            text = (REPO_ROOT / ".github/workflows" / name).read_text()
            self.assertIn("persist-credentials: false", text, name)
            self.assertNotIn("persist-credentials: true", text, name)

    def test_publication_serialization_is_non_cancelling(self):
        text = WORKFLOW.read_text()
        self.assertIn("concurrency:", text)
        self.assertIn("${{ github.ref }}", text)
        self.assertNotIn("cancel-in-progress: true", text)
        self.assertIn("cancel-in-progress: false", text)

    def test_workflow_builds_candidate_without_publication_secrets(self):
        text = WORKFLOW.read_text()
        self.assertIn("name: Plugin release candidate", text)
        self.assertIn("push:", text)
        self.assertIn("workflow_dispatch:", text)
        self.assertIn("contents: read", text)
        self.assertNotIn("contents: write", text)
        self.assertIn("python3 scripts/check_remote_hygiene.py --all", text)
        self.assertIn("TURBOISM_WORKTREE_ID: market-publish", text)
        self.assertIn(
            "validatePluginMeta verifyFirstPartyPluginMetadata checkOfficialPluginReadmes",
            text,
        )
        self.assertIn("Stage all eligible plugin candidates", text)
        self.assertIn("turboism-release.py build", text)
        self.assertIn("build/release-orchestrator/candidate.json", text)
        market_name = "turboism-market-release-${{ github.sha }}-${{ github.run_id }}-${{ github.run_attempt }}"
        candidate_name = "turboism-plugin-candidate-${{ github.sha }}-${{ github.run_id }}-${{ github.run_attempt }}"
        self.assertEqual(text.count(market_name), 1)
        self.assertEqual(text.count(candidate_name), 1)
        self.assertIn("Upload release-plan candidate", text)
        self.assertIn("Upload market publication bundle", text)
        self.assertGreaterEqual(text.count("retention-days: 7"), 2)
        self.assertNotIn("secrets.", text)
        self.assertNotIn("Dispatch plugin directory", text)
        self.assertNotIn("publish-plugin-directory-v2.yml/dispatches", text)
        self.assertNotIn("gh release", text)
        self.assertNotIn(".tplugin", text)
        self.assertNotIn("package-plugin.py", text)

    def test_empty_policy_short_circuits_java_but_still_emits_candidate(self):
        text = WORKFLOW.read_text()
        guard = "steps.policy.outputs.eligible != '0'"
        for step in ("Set up Java", "Validate and build eligible", "Stage all eligible"):
            index = text.index(step)
            self.assertIn(guard, text[index : index + 800])
        candidate_index = text.index("Generate deterministic release candidate")
        self.assertGreater(candidate_index, text.index("Validate store eligibility policy"))
        self.assertNotIn(guard, text[candidate_index : candidate_index + 200])

    def test_workflow_does_not_build_extra_gates(self):
        text = WORKFLOW.read_text()
        self.assertNotIn("checkRelease", text)
        self.assertNotIn("checkIntegration", text)

    def test_workflow_attests_staged_plugin_jars_with_scoped_job_permissions(self):
        yaml = __import__("yaml")
        doc = yaml.safe_load(WORKFLOW.read_text(encoding="utf-8"))
        self.assertEqual(doc["permissions"], {"contents": "read"})
        job = doc["jobs"]["build-plugin-candidate"]
        self.assertEqual(
            job["permissions"],
            {
                "contents": "read",
                "attestations": "write",
                "id-token": "write",
            },
        )
        steps = job["steps"]
        stage_idx = next(i for i, step in enumerate(steps) if step.get("id") == "market")
        attest_idx = next(
            i
            for i, step in enumerate(steps)
            if str(step.get("uses", "")).startswith("actions/attest-build-provenance@")
        )
        upload_candidate_idx = next(
            i for i, step in enumerate(steps) if step.get("name") == "Upload release-plan candidate"
        )
        upload_market_idx = next(
            i
            for i, step in enumerate(steps)
            if step.get("name") == "Upload market publication bundle"
        )
        self.assertLess(stage_idx, attest_idx)
        self.assertLess(attest_idx, upload_candidate_idx)
        self.assertLess(attest_idx, upload_market_idx)
        attest_step = steps[attest_idx]
        self.assertRegex(
            attest_step["uses"],
            r"^actions/attest-build-provenance@[0-9a-f]{40}$",
        )
        self.assertEqual(
            attest_step.get("if"),
            "steps.market.outputs.staged != '0' && steps.market.outputs.staged != ''",
        )
        self.assertEqual(
            attest_step["with"]["subject-path"],
            "build/market-release/*.jar",
        )
        stage_run = steps[stage_idx].get("run", "")
        self.assertIn("--allow-partial", stage_run)
        self.assertIn("--report-json build/market-release-report.json", stage_run)
        self.assertIn("skipped=", stage_run)
        self.assertIn("GITHUB_STEP_SUMMARY", stage_run)
