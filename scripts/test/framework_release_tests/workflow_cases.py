from __future__ import annotations

from framework_release_tests.common import (
    IDENTITY,
    ROOT,
    VERSION,
    FrameworkReleaseFixture,
    json,
    os,
    sha256,
    subprocess,
    sys,
    unittest,
    workflow_cli_arguments,
)


class WorkflowCommandExecutionTest(FrameworkReleaseFixture):
    """Run the workflow's own sign/verify command lines against the isolated fixture."""

    def bind(self, command: list[str]) -> list[str]:
        workspace = self.workspace
        substitutions = {
            "--dist": workspace.dist,
            "--identity": self.receipt,
            "--inventory": self.inventory,
            "--output": workspace.documents,
            "--documents": workspace.documents,
            "--evidence-output": workspace.bundle / "framework-bootstrap-evidence.json",
        }
        values = {
            "--key-id": "framework-test",
            "--minimum-updater": "0.68.0",
            "--private-key-env": self.key_variable,
        }
        bound: list[str] = []
        index = 0
        while index < len(command):
            token = command[index]
            bound.append(token)
            if token == "${EVIDENCE[@]}":
                bound.pop()
                bound.extend(["--evidence", str(workspace.candidate())])
            elif token in substitutions:
                bound.append(str(substitutions[token]))
                index += 1
            elif token in values:
                bound.append(values[token])
                index += 1
            index += 1
        return bound

    def run_cli(self, command: list[str]) -> subprocess.CompletedProcess:
        script = ROOT / "scripts/release/prepare-framework-release.py"
        # The extracted line starts with the interpreter/script pair; run it through this interpreter.
        start = next(
            index
            for index, token in enumerate(command)
            if token.endswith("prepare-framework-release.py")
        )
        return subprocess.run(
            [sys.executable, str(script), *command[start + 1 :]],
            cwd=ROOT,
            encoding="utf-8",
            errors="replace",
            capture_output=True,
            env={**os.environ},
        )

    def test_workflow_sign_and_verify_commands_run_without_a_keyring_file(self):
        self.first_pass()
        workflow = ROOT / ".github/workflows/framework-release-signing.yml"
        sign = self.bind(
            workflow_cli_arguments(
                workflow, "Sign the audited payload with the short-lived release key"
            )
        )
        # The shipped agent JAR is the only keyring authority; no extra bundle may be required.
        self.assertNotIn("--client-trusted-keys", sign)
        self.assertFalse((self.workspace.root / "build/framework-signing").exists())
        signed = self.run_cli(sign)
        self.assertEqual(signed.returncode, 0, signed.stdout + signed.stderr)
        packaged = self.workspace.assemble(
            "--bootstrap-receipt-dir", "build/release-orchestrator/framework-update"
        )
        self.assertEqual(packaged.returncode, 0, packaged.stdout + packaged.stderr)
        verify = self.bind(
            workflow_cli_arguments(workflow, "Prove the final payload matches the signature")
        )
        self.assertNotIn("--client-trusted-keys", verify)
        verified = self.run_cli(verify)
        self.assertEqual(verified.returncode, 0, verified.stdout + verified.stderr)
        evidence = self.evidence()
        self.assertEqual(evidence["identity"], IDENTITY)
        self.assertEqual(
            evidence["archive"]["sha256"], sha256(self.workspace.dist / f"turboism-{VERSION}.zip")
        )


class WorkflowContractTest(unittest.TestCase):
    def text(self, name):
        return (ROOT / ".github/workflows" / name).read_text(encoding="utf-8")

    def test_candidate_workflow_stays_secretless_and_off_by_default(self):
        workflow = self.text("release.yml")
        self.assertNotIn("secrets.", workflow)
        self.assertIn("vars.FRAMEWORK_UPDATE_SIGNING_ENABLED == 'true'", workflow)
        self.assertIn("uses: ./.github/workflows/framework-release-signing.yml", workflow)
        self.assertIn("uses: ./.github/workflows/framework-nightly-publish.yml", workflow)
        # Candidate workflow stays secretless; Nightly feed admission lives in the protected reusable workflow.
        self.assertNotIn("publish-framework.mjs", workflow)
        self.assertLess(
            workflow.index("Assemble release archives and Windows installer"),
            workflow.index("Upload verified candidate payload"),
        )
        self.assertLess(
            workflow.index("Verify checksums and release metadata"),
            workflow.index("promote-github-release.py candidate-tag"),
        )

    def test_candidate_workflow_never_publishes_to_pypi(self):
        workflow = self.text("release.yml")
        document = __import__("yaml").safe_load(workflow)
        jobs = document["jobs"]
        self.assertNotIn("publish-pypi", jobs)
        self.assertNotIn("pypa/gh-action-pypi-publish", workflow)
        self.assertNotIn("PYPI_PUBLISH_ENABLED", workflow)
        for job_name, job in jobs.items():
            environment = job.get("environment")
            env_name = environment.get("name") if isinstance(environment, dict) else environment
            self.assertNotEqual(env_name, "pypi", job_name)
            for step in job.get("steps", []):
                self.assertNotIn(
                    "pypa/gh-action-pypi-publish",
                    str(step.get("uses", "")),
                    job_name,
                )

    def test_signing_workflow_is_bound_to_this_run_and_keeps_the_key_in_one_step(self):
        workflow = self.text("framework-release-signing.yml")
        document = __import__("yaml").safe_load(workflow)
        job = document["jobs"]["sign"]
        self.assertIn("github.repository == 'turboism/Turboism'", job["if"])
        self.assertIn("inputs.source_sha == github.sha", job["if"])
        self.assertIn("inputs.channel == 'stable'", job["if"])
        self.assertIn("inputs.channel == 'beta'", job["if"])
        self.assertIn("inputs.channel == 'nightly'", job["if"])
        self.assertEqual(job["environment"], "framework-release-signing")
        self.assertEqual(workflow.count("secrets.FRAMEWORK_UPDATE_SIGNING_KEY_B64"), 1)
        self.assertIn("--private-key-env FRAMEWORK_UPDATE_SIGNING_KEY_B64", workflow)
        # The bindings of the allocated receipt are checked before the key is used.
        self.assertLess(
            workflow.index("Verify the signing bindings of this run"),
            workflow.index("Sign the audited payload"),
        )
        self.assertIn("runAttempt", workflow)
        # The updater floor is an explicit operator baseline; it must never follow the target version.
        self.assertIn("FRAMEWORK_UPDATE_MINIMUM_UPDATER", workflow)
        self.assertIn("Set the repository variable FRAMEWORK_UPDATE_MINIMUM_UPDATER", workflow)
        self.assertNotIn("turboismFrameworkVersion", workflow)
        self.assertIn("prepare-framework-release.py verify", workflow)
        self.assertIn("--skip-gradle", workflow)
        self.assertNotIn("prepare-framework-release.py embed", workflow)

    def test_publisher_runs_inside_the_existing_production_job_before_promotion(self):
        workflow = self.text("release-github-only.yml")
        document = __import__("yaml").safe_load(workflow)
        self.assertEqual(sorted(document["jobs"]), ["publish", "publish-pypi"])
        pypi_job = document["jobs"]["publish-pypi"]
        self.assertEqual(pypi_job["environment"], "pypi")
        self.assertEqual(
            pypi_job["permissions"],
            {
                "contents": "read",
                "actions": "read",
                "id-token": "write",
            },
        )
        self.assertIn("vars.PYPI_PUBLISH_ENABLED == 'true'", pypi_job["if"])
        self.assertIn("needs.publish.result == 'success'", pypi_job["if"])
        self.assertIn(
            "startsWith(needs.publish.outputs.artifact_name, 'turboism-release-candidate-')",
            pypi_job["if"],
        )
        self.assertEqual(pypi_job["needs"], ["publish"])
        release_document = __import__("yaml").safe_load(self.text("release.yml"))
        self.assertNotIn("publish-pypi", release_document["jobs"])
        self.assertNotIn("gh-action-pypi-publish", self.text("release.yml"))
        job = document["jobs"]["publish"]
        self.assertEqual(job["environment"], "production-release")
        self.assertEqual(
            job["permissions"],
            {
                "contents": "write",
                "actions": "read",
                "attestations": "write",
                "id-token": "write",
            },
        )
        steps = [step.get("name", "") for step in job["steps"]]
        plugin = steps.index("Verify public signed catalog and planned plugin bytes")
        reject = steps.index("Reject a candidate without signed framework documents")
        recheck = steps.index(
            "Re-verify the framework package against its shipped activation resources"
        )
        admit = steps.index("Stage immutable framework objects and request feed admission")
        promote = steps.index("Verify payload then create or resume official tag and Release")
        self.assertLess(plugin, reject)
        self.assertLess(reject, recheck)
        self.assertLess(recheck, admit)
        self.assertLess(admit, promote)
        expected_framework_if = (
            "startsWith(steps.source.outputs.artifact_name, 'turboism-release-candidate-') "
            "&& inputs.framework_publish != 'none'"
        )
        for name in (
            "Reject a candidate without signed framework documents",
            "Re-verify the framework package against its shipped activation resources",
            "Stage immutable framework objects and request feed admission",
        ):
            step = next(item for item in job["steps"] if item.get("name") == name)
            self.assertEqual(step.get("if"), expected_framework_if, name)
        rollback = next(
            item
            for item in job["steps"]
            if item.get("name") == "Withdraw the feed release when GitHub promotion is refused"
        )
        self.assertEqual(
            rollback.get("if"),
            f"failure() && {expected_framework_if} && steps.feed.outputs.admitted_id != ''",
        )
        preflight = next(
            item
            for item in job["steps"]
            if item.get("name") == "Preflight candidate payload before any remote mutation"
        )
        self.assertIn("--framework-publish", preflight.get("run", ""))
        self.assertIn("--framework-reactivate", preflight.get("run", ""))
        self.assertEqual(
            preflight.get("env", {}).get("FRAMEWORK_PUBLISH"),
            "${{ inputs.framework_publish }}",
        )
        self.assertEqual(
            preflight.get("env", {}).get("FRAMEWORK_REACTIVATE"),
            "${{ inputs.framework_reactivate }}",
        )
        self.assertIn("inputs.framework_publish != 'none'", workflow)
        self.assertIn("node distribution/publish-framework.mjs", workflow)
        self.assertIn(
            'if [ "$FEED_ACTION" = initialize ]; then FLAGS+=(--initialize); fi',
            workflow,
        )
        self.assertIn('if [ "$REACTIVATE" = true ]; then FLAGS+=(--reactivate); fi', workflow)
        self.assertIn("framework_publish", document[True]["workflow_dispatch"]["inputs"])
        self.assertEqual(
            document[True]["workflow_dispatch"]["inputs"]["framework_publish"]["default"],
            "admit",
        )
        # Only the two R2 writers may see the R2 credentials.
        token_steps = [
            step.get("name") for step in job["steps"] if "CLOUDFLARE_API_TOKEN" in json.dumps(step)
        ]
        self.assertEqual(
            token_steps,
            [
                "Mirror the verified active plugin catalog to private R2",
                "Stage immutable framework objects and request feed admission",
            ],
        )

    def test_publish_jobs_attest_all_four_binary_release_assets_and_pin_ast_grep(self):
        yaml = __import__("yaml")
        expected_patterns = (
            "TurboismInstaller-*.exe",
            "turboism-*.zip",
            "turboism-sdk-*.jar",
            "turboism-event-processor-*.jar",
            "turboism_sdk-*.whl",
        )
        sha_action_re = r"^actions/attest-build-provenance@[0-9a-f]{40}$"

        release_doc = yaml.safe_load(self.text("release.yml"))
        nightly_call = release_doc["jobs"]["publish-nightly"]
        self.assertEqual(
            nightly_call.get("uses"), "./.github/workflows/framework-nightly-publish.yml"
        )
        self.assertEqual(nightly_call.get("secrets"), "inherit")
        self.assertEqual(
            nightly_call["permissions"],
            {
                "contents": "write",
                "actions": "read",
                "attestations": "write",
                "id-token": "write",
            },
        )
        nightly_doc = yaml.safe_load(self.text("framework-nightly-publish.yml"))
        nightly = nightly_doc["jobs"]["publish"]
        self.assertEqual(nightly["environment"], "production-release")
        self.assertEqual(
            nightly["permissions"],
            {
                "contents": "write",
                "actions": "read",
                "attestations": "write",
                "id-token": "write",
            },
        )
        nightly_steps = nightly["steps"]
        preflight_idx = next(
            i for i, step in enumerate(nightly_steps) if step.get("id") == "preflight"
        )
        reject_idx = next(
            i for i, step in enumerate(nightly_steps) if step.get("id") == "framework"
        )
        reverify_idx = next(
            i
            for i, step in enumerate(nightly_steps)
            if "prepare-framework-release.py verify" in str(step.get("run", ""))
        )
        feed_idx = next(i for i, step in enumerate(nightly_steps) if step.get("id") == "feed")
        publish_idx = next(
            i
            for i, step in enumerate(nightly_steps)
            if "publish-nightly" in str(step.get("run", ""))
            and "--verify-only" not in str(step.get("run", ""))
        )
        withdraw_idx = next(
            i
            for i, step in enumerate(nightly_steps)
            if "withdrawCandidate" in str(step.get("run", ""))
        )
        attest_idx = next(
            i
            for i, step in enumerate(nightly_steps)
            if str(step.get("uses", "")).startswith("actions/attest-build-provenance@")
        )
        self.assertLess(preflight_idx, reject_idx)
        self.assertLess(reject_idx, reverify_idx)
        self.assertLess(reverify_idx, feed_idx)
        self.assertLess(feed_idx, publish_idx)
        self.assertLess(publish_idx, withdraw_idx)
        self.assertLess(publish_idx, attest_idx)
        self.assertIn("--verify-only", nightly_steps[preflight_idx]["run"])
        self.assertIn("node distribution/publish-framework.mjs", nightly_steps[feed_idx]["run"])
        self.assertIn("--initialize", nightly_steps[feed_idx]["run"])
        self.assertIn("failure()", str(nightly_steps[withdraw_idx].get("if", "")))
        nightly_token_steps = [
            step.get("name") for step in nightly_steps if "CLOUDFLARE_API_TOKEN" in json.dumps(step)
        ]
        self.assertEqual(
            nightly_token_steps,
            ["Stage immutable framework objects and request Nightly feed admission"],
        )
        self.assertRegex(nightly_steps[attest_idx]["uses"], sha_action_re)
        nightly_subjects = nightly_steps[attest_idx]["with"]["subject-path"]
        for pattern in expected_patterns:
            self.assertIn(pattern, nightly_subjects)

        promo_doc = yaml.safe_load(self.text("release-github-only.yml"))
        publish = promo_doc["jobs"]["publish"]
        promo_steps = publish["steps"]
        promote_idx = next(i for i, step in enumerate(promo_steps) if step.get("id") == "promote")
        promo_attest_idx = next(
            i
            for i, step in enumerate(promo_steps)
            if str(step.get("uses", "")).startswith("actions/attest-build-provenance@")
        )
        self.assertLess(promote_idx, promo_attest_idx)
        self.assertEqual(
            promo_steps[promo_attest_idx].get("if"),
            "startsWith(steps.source.outputs.artifact_name, 'turboism-release-candidate-')",
        )
        self.assertRegex(promo_steps[promo_attest_idx]["uses"], sha_action_re)
        promo_subjects = promo_steps[promo_attest_idx]["with"]["subject-path"]
        for pattern in expected_patterns:
            self.assertIn(pattern, promo_subjects)

        ci_text = self.text("ci.yml")
        self.assertRegex(
            ci_text,
            r"ast-grep-cli==\d+\.\d+\.\d+",
            "ci.yml must pin ast-grep-cli to an exact semver version",
        )
        self.assertNotIn("'ast-grep-cli'", ci_text)
        self.assertNotIn("npm install --global '@ast-grep/cli'", ci_text)

        release_text = self.text("release.yml")
        self.assertRegex(
            release_text,
            r"npm install --global '@ast-grep/cli@\d+\.\d+\.\d+'",
            "release.yml must pin @ast-grep/cli to an exact semver version",
        )
        self.assertNotIn("npm install --global '@ast-grep/cli'", release_text)

    def test_ci_splits_completed_commit_into_parallel_shards_behind_devcheck(self):
        yaml = __import__("yaml")
        document = yaml.safe_load(self.text("ci.yml"))
        jobs = document["jobs"]
        aggregator = jobs["dev-check"]
        self.assertEqual(aggregator["name"], "devCheck")
        self.assertEqual(aggregator["if"], "always()")
        self.assertEqual(
            set(aggregator["needs"]),
            {"dev-check-pr", "dev-check-runtime-integration", "dev-check-plugins-gates"},
        )
        self.assertEqual(jobs["dev-check-pr"]["if"], "github.event_name == 'pull_request'")
        for job_id, gate in (
            ("dev-check-runtime-integration", "devCheckRuntimeIntegration"),
            ("dev-check-plugins-gates", "devCheckPluginsGates"),
        ):
            job = jobs[job_id]
            self.assertEqual(
                job["if"], "github.event_name == 'push' || github.event_name == 'merge_group'"
            )
            self.assertEqual(job["runs-on"], "ubuntu-24.04")
            self.assertNotIn("needs", job)
            gradle_steps = [
                step for step in job["steps"] if "./gradlew" in str(step.get("run", ""))
            ]
            self.assertEqual(len(gradle_steps), 1)
            self.assertIn(gate, gradle_steps[0]["run"])
            self.assertIn("ast-grep-cli==", str(job))

    def test_plugin_candidate_jars_are_attested_and_verified_before_promotion(self):
        yaml = __import__("yaml")
        sha_action_re = r"^actions/attest-build-provenance@[0-9a-f]{40}$"

        plugin_doc = yaml.safe_load(self.text("publish-selected-plugins.yml"))
        self.assertEqual(plugin_doc["permissions"], {"contents": "read"})
        builder = plugin_doc["jobs"]["build-plugin-candidate"]
        self.assertEqual(
            builder["permissions"],
            {
                "contents": "read",
                "attestations": "write",
                "id-token": "write",
            },
        )
        builder_steps = builder["steps"]
        stage_idx = next(i for i, step in enumerate(builder_steps) if step.get("id") == "market")
        plugin_attest_idx = next(
            i
            for i, step in enumerate(builder_steps)
            if str(step.get("uses", "")).startswith("actions/attest-build-provenance@")
        )
        upload_idx = next(
            i
            for i, step in enumerate(builder_steps)
            if str(step.get("uses", "")).startswith("actions/upload-artifact@")
        )
        self.assertLess(stage_idx, plugin_attest_idx)
        self.assertLess(plugin_attest_idx, upload_idx)
        plugin_attest = builder_steps[plugin_attest_idx]
        self.assertRegex(plugin_attest["uses"], sha_action_re)
        self.assertEqual(
            plugin_attest.get("if"),
            "steps.market.outputs.staged != '0' && steps.market.outputs.staged != ''",
        )
        self.assertEqual(
            plugin_attest["with"]["subject-path"],
            "build/market-release/*.jar",
        )

        promo_doc = yaml.safe_load(self.text("release-github-only.yml"))
        promo_steps = promo_doc["jobs"]["publish"]["steps"]
        promo_attest = next(
            step
            for step in promo_steps
            if str(step.get("uses", "")).startswith("actions/attest-build-provenance@")
        )
        self.assertEqual(plugin_attest["uses"], promo_attest["uses"])

        market_idx = next(i for i, step in enumerate(promo_steps) if step.get("id") == "market")
        provider_idx = next(i for i, step in enumerate(promo_steps) if step.get("id") == "provider")
        verify_idx = next(
            i
            for i, step in enumerate(promo_steps)
            if "gh attestation verify" in str(step.get("run", ""))
        )
        self.assertLess(market_idx, verify_idx)
        self.assertLess(verify_idx, provider_idx)

        verify_step = promo_steps[verify_idx]
        self.assertEqual(
            verify_step.get("if"),
            "steps.market.outputs.has_plugins == 'true'",
        )
        verify_env = verify_step.get("env") or {}
        self.assertEqual(verify_env.get("GH_TOKEN"), "${{ github.token }}")
        verify_run = verify_step["run"]
        self.assertNotIn("${{", verify_run)
        self.assertIn("build/github-release-fallback/market-release/*.jar", verify_run)
        self.assertIn('--repo "$GITHUB_REPOSITORY"', verify_run)
        self.assertIn(
            '--signer-workflow "$GITHUB_REPOSITORY/.github/workflows/publish-selected-plugins.yml"',
            verify_run,
        )
