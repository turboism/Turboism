from __future__ import annotations

from release_promotion_tests.promotion_cases import PromotionTest
from release_promotion_tests.common import (
    FakeGitHub,
    Path,
    ROOT,
    json,
    p,
    subprocess,
    unittest,
)


class TransportAndWorkflowTest(unittest.TestCase):
    def test_only_confirmed_404_means_absent(self):
        from unittest.mock import patch

        for status in [None, 403, 404, 500]:
            with self.subTest(status=status):
                stdout = (
                    ""
                    if status is None
                    else f"HTTP/2.0 {status} Error\r\nContent-Type: application/json\r\n\r\n{{}}"
                )
                result = subprocess.CompletedProcess([], 1, stdout, "not found")
                with patch.object(p.subprocess, "run", return_value=result):
                    if status == 404:
                        self.assertIsNone(p.GitHub().api("git/ref/tags/v1.2.3", optional=True))
                    else:
                        with self.assertRaises(p.ReleaseError):
                            p.GitHub().api("git/ref/tags/v1.2.3", optional=True)

    def test_error_detail_includes_github_message(self):
        from unittest.mock import patch

        stdout = 'HTTP/2.0 403 Forbidden\r\nContent-Type: application/json\r\n\r\n{"message":"Resource not accessible by integration"}'
        result = subprocess.CompletedProcess(
            [], 1, stdout, "gh: Resource not accessible by integration (HTTP 403)"
        )
        with patch.object(p.subprocess, "run", return_value=result):
            with self.assertRaises(p.ReleaseError) as ctx:
                p.GitHub().api(
                    "git/refs", method="POST", data={"ref": "refs/tags/v1.2.3", "sha": "a" * 40}
                )
        self.assertIn("HTTP 403", str(ctx.exception))
        self.assertIn("Resource not accessible by integration", str(ctx.exception))

    def test_transport_parses_success_and_never_force_uploads(self):
        from unittest.mock import patch

        response = subprocess.CompletedProcess(
            [], 0, 'HTTP/2.0 200 OK\nContent-Type: application/json\n\n{"id":123}', ""
        )
        with patch.object(p.subprocess, "run", return_value=response) as run:
            self.assertEqual(p.GitHub().api("actions/runs/123"), {"id": 123})
            p.GitHub().upload("v1.2.3", Path("fixture.zip"))
            self.assertNotIn("--clobber", run.call_args.args[0])

    def test_upload_many_uploads_all_assets(self):
        from unittest.mock import patch

        ok = subprocess.CompletedProcess([], 0, "", "")
        paths = [Path("a.zip"), Path("a.zip.sha256"), Path("b.exe"), Path("b.exe.sha256")]
        with patch.object(p.subprocess, "run", return_value=ok) as run:
            p.GitHub().upload_many("v1.2.3", paths)
            self.assertEqual(run.call_count, 4)
            uploaded = {Path(call.args[0][4]).name for call in run.call_args_list}
            self.assertEqual(uploaded, {path.name for path in paths})

    def test_get_retries_transient_failures_and_succeeds(self):
        from unittest.mock import patch

        fail_res = subprocess.CompletedProcess(
            [], 1, "HTTP/2.0 502 Bad Gateway\r\n\r\n{}", "bad gateway"
        )
        ok_res = subprocess.CompletedProcess(
            [], 0, 'HTTP/2.0 200 OK\r\nContent-Type: application/json\r\n\r\n{"status":"ahead"}', ""
        )
        with patch.object(p.subprocess, "run", side_effect=[fail_res, ok_res]) as mock_run:
            with patch("time.sleep") as mock_sleep:
                res = p.GitHub().api("compare/aaa...bbb")
                self.assertEqual(res, {"status": "ahead"})
                self.assertEqual(mock_run.call_count, 2)
                mock_sleep.assert_called_once_with(1)

    def test_protected_promotion_uses_trusted_tooling_and_exact_artifact(self):
        workflow = (ROOT / ".github/workflows/release-github-only.yml").read_text()
        self.assertIn("if: github.ref == 'refs/heads/main'", workflow)
        self.assertIn("environment: production-release", workflow)
        self.assertIn("group: turboism-production-release", workflow)
        self.assertIn("path: release-tools", workflow)
        self.assertIn("path: release-source", workflow)
        self.assertIn("ref: ${{ github.sha }}", workflow)
        self.assertIn("name: ${{ steps.source.outputs.artifact_name }}", workflow)
        self.assertIn("run-id: ${{ inputs.candidate_run_id }}", workflow)
        self.assertIn('--attempt "$RUN_ATTEMPT"', workflow)
        self.assertNotIn("./gradlew", workflow)
        self.assertNotIn("--clobber", workflow)
        self.assertLess(
            workflow.index("Download verified candidate payload"),
            workflow.index("Preflight candidate payload before any remote mutation"),
        )
        self.assertLess(
            workflow.index("Preflight candidate payload before any remote mutation"),
            workflow.index("Dispatch or resume exact Plugin Directory request"),
        )
        self.assertLess(
            workflow.index("Verify public signed catalog and planned plugin bytes"),
            workflow.index("Verify payload then create or resume official tag and Release"),
        )
        self.assertFalse((ROOT / ".github/workflows/release-publisher.yml").exists())
        self.assertNotIn("turboism/turboism-updates", workflow)
        self.assertNotIn("UPDATES_RELEASE_DISPATCH_TOKEN", workflow)

    def test_verify_only_checks_candidate_without_remote_mutations(self):
        fx = PromotionTest()
        fx.setUp()
        try:
            tag = p.promote(
                fx.gh,
                fx.source,
                fx.bundle,
                "123",
                fx.sha,
                2,
                "publish-github-only:" + fx.sha,
                verify_only=True,
            )
            self.assertEqual(tag, "v1.2.3")
            self.assertEqual(fx.gh.writes, [])
        finally:
            fx.doCleanups()

    def test_verify_only_plugin_candidate_framework_input_validation(self):
        fx = PromotionTest()
        fx.setUp()
        try:
            plugin_run = {
                **fx.run,
                "name": "Plugin release candidate",
                "path": p.PLUGIN_WORKFLOW,
            }
            plugin_bundle = fx.root / "plugin-bundle"
            (plugin_bundle / "release-orchestrator").mkdir(parents=True)
            (plugin_bundle / "release-orchestrator" / "candidate.json").write_text(
                json.dumps(
                    {
                        "format": "turboism.release-candidate",
                        "schemaVersion": 1,
                        "source": {"repository": p.REPOSITORY, "revision": fx.sha, "tag": None},
                        "framework": {"eligible": False},
                        "plugins": {"candidates": []},
                    }
                )
            )
            gh = FakeGitHub(plugin_run)
            for mode in ("admit", "none"):
                with self.subTest(accepted_mode=mode):
                    result = p.promote(
                        gh,
                        fx.source,
                        plugin_bundle,
                        "123",
                        fx.sha,
                        2,
                        "publish-github-only:" + fx.sha,
                        verify_only=True,
                        framework_publish=mode,
                    )
                    self.assertEqual(result, "plugins")
                    self.assertEqual(gh.writes, [])

            with self.assertRaisesRegex(p.ReleaseError, "framework_publish=initialize"):
                p.promote(
                    gh,
                    fx.source,
                    plugin_bundle,
                    "123",
                    fx.sha,
                    2,
                    "publish-github-only:" + fx.sha,
                    verify_only=True,
                    framework_publish="initialize",
                )
            self.assertEqual(gh.writes, [])

            for mode in ("admit", "none"):
                with self.subTest(reactivate_mode=mode):
                    with self.assertRaisesRegex(p.ReleaseError, "framework_reactivate"):
                        p.promote(
                            gh,
                            fx.source,
                            plugin_bundle,
                            "123",
                            fx.sha,
                            2,
                            "publish-github-only:" + fx.sha,
                            verify_only=True,
                            framework_publish=mode,
                            framework_reactivate=True,
                        )
                    self.assertEqual(gh.writes, [])
        finally:
            fx.doCleanups()

    def test_verify_only_product_candidate_requires_framework_documents_unless_none(self):
        fx = PromotionTest()
        fx.setUp()
        try:
            for mode in ("admit", "initialize"):
                with self.subTest(missing_both=mode):
                    with self.assertRaisesRegex(
                        p.ReleaseError, "signed framework update documents"
                    ):
                        p.promote(
                            fx.gh,
                            fx.source,
                            fx.bundle,
                            "123",
                            fx.sha,
                            2,
                            "publish-github-only:" + fx.sha,
                            verify_only=True,
                            framework_publish=mode,
                        )
                    self.assertEqual(fx.gh.writes, [])

            # Product candidate without framework documents is accepted when framework_publish == 'none'.
            tag = p.promote(
                fx.gh,
                fx.source,
                fx.bundle,
                "123",
                fx.sha,
                2,
                "publish-github-only:" + fx.sha,
                verify_only=True,
                framework_publish="none",
            )
            self.assertEqual(tag, "v1.2.3")
            self.assertEqual(fx.gh.writes, [])

            # Missing framework-update directory alone is rejected.
            orch = fx.bundle / "release-orchestrator"
            orch.mkdir(parents=True)
            evidence = orch / "framework-bootstrap-evidence.json"
            evidence.write_text("{}")
            with self.assertRaisesRegex(p.ReleaseError, "signed framework update documents"):
                p.promote(
                    fx.gh,
                    fx.source,
                    fx.bundle,
                    "123",
                    fx.sha,
                    2,
                    "publish-github-only:" + fx.sha,
                    verify_only=True,
                    framework_publish="admit",
                )
            self.assertEqual(fx.gh.writes, [])

            # Missing framework-bootstrap-evidence.json alone is rejected.
            evidence.unlink()
            update_dir = orch / "framework-update"
            update_dir.mkdir()
            with self.assertRaisesRegex(p.ReleaseError, "signed framework update documents"):
                p.promote(
                    fx.gh,
                    fx.source,
                    fx.bundle,
                    "123",
                    fx.sha,
                    2,
                    "publish-github-only:" + fx.sha,
                    verify_only=True,
                    framework_publish="admit",
                )
            self.assertEqual(fx.gh.writes, [])

            # Both present passes preflight for admit and initialize.
            evidence.write_text("{}")
            for mode in ("admit", "initialize"):
                with self.subTest(present_mode=mode):
                    tag = p.promote(
                        fx.gh,
                        fx.source,
                        fx.bundle,
                        "123",
                        fx.sha,
                        2,
                        "publish-github-only:" + fx.sha,
                        verify_only=True,
                        framework_publish=mode,
                    )
                    self.assertEqual(tag, "v1.2.3")
                    self.assertEqual(fx.gh.writes, [])
        finally:
            fx.doCleanups()

    def test_cli_forwards_framework_preflight_options_to_promote(self):
        import importlib.util
        from unittest.mock import patch

        spec = importlib.util.spec_from_file_location(
            "promotion_cli", ROOT / "scripts/release/promote-github-release.py"
        )
        cli = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cli)
        env = {
            "GITHUB_ACTIONS": "true",
            "GITHUB_REPOSITORY": p.REPOSITORY,
            "GITHUB_REF": "refs/heads/main",
            "GITHUB_EVENT_NAME": "workflow_dispatch",
        }
        with (
            patch.dict(cli.os.environ, env, clear=True),
            patch.object(cli, "promote", return_value="v1.2.3") as mock_promote,
        ):
            rc = cli.main(
                [
                    "promote",
                    "--verify-only",
                    "--run-id",
                    "123",
                    "--source-sha",
                    "a" * 40,
                    "--attempt",
                    "1",
                    "--source-root",
                    ".",
                    "--bundle-root",
                    ".",
                    "--confirmation",
                    "publish-github-only:" + "a" * 40,
                    "--framework-publish",
                    "initialize",
                    "--framework-reactivate",
                ]
            )
        self.assertEqual(rc, 0)
        self.assertEqual(mock_promote.call_args.kwargs["verify_only"], True)
        self.assertEqual(mock_promote.call_args.kwargs["framework_publish"], "initialize")
        self.assertEqual(mock_promote.call_args.kwargs["framework_reactivate"], True)

    def test_plugin_publication_polling_retries_with_backoff_until_verified(self):
        import importlib.util
        from unittest.mock import patch

        spec = importlib.util.spec_from_file_location(
            "verify_plugin_pub", ROOT / "scripts/release/verify-plugin-publication.py"
        )
        vpp = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(vpp)
        attempts = []
        sleeps = []
        now = [0.0]

        def clock():
            return now[0]

        def sleeper(seconds):
            sleeps.append(seconds)
            now[0] += seconds

        def fake_verify_once(*_args):
            attempts.append(now[0])
            if len(attempts) < 3:
                raise vpp.ReleaseError("catalog still serving old generation")
            return {
                "schemaVersion": 2,
                "catalogFingerprint": {"catalogVersion": "2"},
                "plugins": [],
            }

        with patch.object(vpp, "verify_once", side_effect=fake_verify_once):
            out = vpp.poll_until_verified(
                [{"id": "dev.turboism.plugin.mcp", "version": "0.67.0"}],
                ROOT,
                vpp.CATALOG_URL,
                vpp.SIGNATURE_URL,
                timeout=300.0,
                initial_interval=5.0,
                clock=clock,
                sleeper=sleeper,
            )
        self.assertEqual(out["catalogFingerprint"]["catalogVersion"], "2")
        self.assertEqual(len(attempts), 3)
        self.assertEqual(sleeps, [5.0, 7.5])

    def test_direct_local_promotion_is_refused_without_remote_calls(self):
        import importlib.util
        from unittest.mock import patch

        spec = importlib.util.spec_from_file_location(
            "promotion_cli", ROOT / "scripts/release/promote-github-release.py"
        )
        cli = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cli)
        with patch.dict(cli.os.environ, {}, clear=True), patch.object(cli.GitHub, "api") as api:
            self.assertEqual(
                cli.main(
                    [
                        "promote",
                        "--run-id",
                        "123",
                        "--source-sha",
                        "a" * 40,
                        "--attempt",
                        "1",
                        "--source-root",
                        ".",
                        "--bundle-root",
                        ".",
                        "--confirmation",
                        "publish-github-only:" + "a" * 40,
                    ]
                ),
                1,
            )
            api.assert_not_called()
