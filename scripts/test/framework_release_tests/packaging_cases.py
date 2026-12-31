from __future__ import annotations

from framework_release_tests.common import (
    FrameworkReleaseFixture,
    IDENTITY,
    POLICY,
    Path,
    ROSTER,
    RUN_ATTEMPT,
    RUN_ID,
    ReleaseError,
    VERSION,
    Workspace,
    agent_jar,
    base64,
    canonical_bytes,
    client_policy,
    framework_release,
    io,
    json,
    os,
    sha256,
    shutil,
    zipfile,
)


class RepackagingShellTest(FrameworkReleaseFixture):
    """The real release shell data paths, including a ``--skip-gradle`` re-packaging pass."""

    def test_skip_gradle_reuses_verified_developer_assets_and_restores_them(self):
        archive = self.first_pass()
        first_dist = {
            path.name: sha256(path) for path in self.workspace.dist.iterdir() if path.is_file()
        }
        self.assertIn(f"turboism-event-processor-{VERSION}.jar", first_dist)
        self.assertIn(f"turboism-sdk-{VERSION}.jar", first_dist)
        self.assertIn(f"turboism_sdk-{VERSION}-py3-none-any.whl", first_dist)
        with zipfile.ZipFile(archive) as package:
            self.assertNotIn("bootstrap/manifest.json", package.namelist())
        # A signing job has no Gradle build outputs: only the published dist/stage survive.
        shutil.rmtree(self.workspace.root / "build/worktree")
        self.sign()
        second = self.workspace.assemble(
            "--bootstrap-receipt-dir", "build/release-orchestrator/framework-update"
        )
        self.assertEqual(second.returncode, 0, second.stdout + second.stderr)
        second_dist = {
            path.name: sha256(path) for path in self.workspace.dist.iterdir() if path.is_file()
        }
        self.assertEqual(
            first_dist[f"turboism-event-processor-{VERSION}.jar"],
            second_dist[f"turboism-event-processor-{VERSION}.jar"],
        )
        self.assertEqual(
            first_dist[f"turboism-sdk-{VERSION}.jar"],
            second_dist[f"turboism-sdk-{VERSION}.jar"],
        )
        self.assertEqual(
            first_dist[f"turboism_sdk-{VERSION}-py3-none-any.whl"],
            second_dist[f"turboism_sdk-{VERSION}-py3-none-any.whl"],
        )
        self.assertNotEqual(first_dist[archive.name], second_dist[archive.name])
        sidecar = self.workspace.dist / (archive.name + ".sha256")
        self.assertEqual(
            sidecar.read_text(encoding="utf-8").strip(),
            f"{sha256(archive)}  {archive.name}",
        )
        with zipfile.ZipFile(archive) as package:
            names = package.namelist()
        self.assertEqual(
            sorted(name for name in names if name.startswith("bootstrap/")),
            sorted(framework_release.BOOTSTRAP_DOCUMENTS),
        )

    def test_skip_gradle_ignores_a_local_gradle_event_processor(self):
        archive = self.first_pass()
        published = (self.workspace.dist / f"turboism-event-processor-{VERSION}.jar").read_bytes()
        # A different same-version JAR appears in the local Gradle output; skip-gradle must not adopt it.
        (self.workspace.developer / f"event-processor-{VERSION}.jar").write_bytes(
            b"different:" + published
        )
        self.sign()
        result = self.workspace.assemble(
            "--bootstrap-receipt-dir", "build/release-orchestrator/framework-update"
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(
            (self.workspace.dist / f"turboism-event-processor-{VERSION}.jar").read_bytes(),
            published,
        )
        self.assertTrue(archive.is_file())

    def test_normal_build_never_falls_back_to_an_older_dist_artifact(self):
        self.first_pass()
        published = self.workspace.dist / f"turboism-event-processor-{VERSION}.jar"
        self.assertTrue(published.is_file())
        shutil.rmtree(self.workspace.developer)
        result = self.workspace.assemble_normal()
        self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("event-processor", result.stderr)

    def test_final_package_is_owned_plus_excluded_plus_documents(self):
        self.final_package()
        evidence = self.verify()
        self.assertEqual(evidence["identity"], IDENTITY)
        self.assertEqual(evidence["payload"]["entries"], len(self.workspace.payload))
        self.assertEqual(
            evidence["payload"]["excluded"],
            len(POLICY["excludedStateFiles"]) + len(ROSTER),
        )
        with zipfile.ZipFile(self.workspace.dist / f"turboism-{VERSION}.zip") as package:
            names = set(package.namelist())
        # The release ZIP really carries the mutable state and plugin exclusions the producer refuses to own.
        self.assertIn("config.json", names)
        self.assertIn("installed-build.json", names)
        self.assertTrue({f"plugins/{module}.jar" for module in ROSTER} <= names)
        self.assertEqual(
            names
            - set(self.workspace.payload)
            - {"config.json", "installed-build.json"}
            - {f"plugins/{module}.jar" for module in ROSTER},
            set(framework_release.BOOTSTRAP_DOCUMENTS),
        )


class VerificationContractTest(FrameworkReleaseFixture):
    def test_verify_accepts_the_real_release_package(self):
        self.final_package()
        evidence = self.verify()
        self.assertEqual(evidence["format"], framework_release.EVIDENCE_FORMAT)
        self.assertEqual(evidence["keyId"], "framework-test")
        self.assertEqual(
            evidence["archive"]["sha256"],
            sha256(self.workspace.dist / f"turboism-{VERSION}.zip"),
        )
        manifest = self.workspace.documents / f"turboism-{VERSION}-manifest.json"
        self.assertNotIn(b"bootstrap/", manifest.read_bytes())
        self.assertNotIn(b"plugins/", manifest.read_bytes())

    def test_minimum_updater_is_an_explicit_baseline_not_the_target_version(self):
        # Release B must stay applicable to an installation still running the older A, so the floor is
        # the provided compatible baseline and never the version being released.
        self.final_package()
        manifest = json.loads(
            (self.workspace.documents / f"turboism-{VERSION}-manifest.json").read_text(
                encoding="utf-8"
            )
        )
        self.assertEqual(manifest["minimumUpdaterVersion"], "0.68.0")
        self.assertNotEqual(manifest["minimumUpdaterVersion"], VERSION)

    def test_verify_rejects_payload_drift_and_unknown_entries(self):
        archive = self.final_package()
        self.verify()
        original = archive.read_bytes()
        with zipfile.ZipFile(io.BytesIO(original)) as source:
            with zipfile.ZipFile(archive, "w") as package:
                for info in source.infolist():
                    data = source.read(info.filename)
                    package.writestr(
                        info,
                        data + b"tampered" if info.filename == "README.txt" else data,
                    )
        with self.assertRaises(ReleaseError):
            self.verify()
        archive.write_bytes(original)
        self.verify()
        with zipfile.ZipFile(archive, "a") as package:
            package.writestr("bootstrap/extra.json", b"{}")
        with self.assertRaises(ReleaseError):
            self.verify()
        archive.write_bytes(original)
        with zipfile.ZipFile(archive, "a") as package:
            package.writestr("plugins/unknown.jar", b"unexpected")
        with self.assertRaises(ReleaseError):
            self.verify()

    def test_verify_rejects_receipt_and_inventory_mismatch(self):
        self.final_package()
        other = self.workspace.bundle / "other-identity.json"
        other.write_bytes(
            canonical_bytes(
                {
                    "schemaVersion": 1,
                    **{**IDENTITY, "buildNumber": 78},
                    "runId": RUN_ID,
                    "runAttempt": RUN_ATTEMPT,
                }
            )
            + b"\n"
        )
        with self.assertRaises(ReleaseError):
            self.verify(identity_path=other)
        inventory = json.loads(self.inventory.read_text(encoding="utf-8"))
        inventory["excludedPaths"] = sorted(
            [*POLICY["excludedStateFiles"], "plugins/unknown-plugin.jar"]
        )
        self.inventory.write_bytes(canonical_bytes(inventory) + b"\n")
        with self.assertRaises(ReleaseError):
            self.verify()

    def test_beta_candidate_adapts_the_real_identity(self):
        self.first_pass()
        stock = self.sign(evidence=None, prerelease_evidence=self.workspace.prerelease_candidate())
        self.assertEqual(stock["identity"], IDENTITY)

    def test_nightly_candidate_is_signed_and_verified_while_unknown_channel_is_refused(self):
        nightly_version = "0.69.0-0.nightly.77"
        nightly_identity = {
            **IDENTITY,
            "version": nightly_version,
            "channel": "nightly",
        }
        nightly_ws = Workspace(
            self.home / "repo-nightly",
            agent_jar(self.public, client_policy(), self.keyring, identity=nightly_identity),
            version=nightly_version,
            identity=nightly_identity,
        )
        nightly_ws.populate_payload()
        nightly_inventory = nightly_ws.inventory()
        nightly_receipt = nightly_ws.receipt()
        nightly_ws.publish_developer_assets()
        first = nightly_ws.assemble()
        self.assertEqual(first.returncode, 0, first.stdout + first.stderr)

        stock = framework_release.sign(
            dist=nightly_ws.dist,
            identity_path=nightly_receipt,
            inventory=nightly_inventory,
            evidence=None,
            prerelease_evidence=nightly_ws.prerelease_candidate(),
            key_id="framework-test",
            private_key_env=self.key_variable,
            minimum_updater="0.68.0",
            output=nightly_ws.documents,
        )
        self.assertEqual(stock["identity"], nightly_identity)
        repackaged = nightly_ws.assemble(
            "--bootstrap-receipt-dir", "build/release-orchestrator/framework-update"
        )
        self.assertEqual(repackaged.returncode, 0, repackaged.stdout + repackaged.stderr)
        evidence = framework_release.verify(
            dist=nightly_ws.dist,
            documents=nightly_ws.documents,
            inventory=nightly_inventory,
            identity_path=nightly_receipt,
            evidence_output=nightly_ws.bundle / "framework-bootstrap-evidence.json",
        )
        self.assertEqual(evidence["identity"], nightly_identity)
        self.assertEqual(
            evidence["archive"]["sha256"],
            sha256(nightly_ws.dist / f"turboism-{nightly_version}.zip"),
        )

        self.first_pass()
        unknown_receipt = self.workspace.bundle / "canary-identity.json"
        unknown_receipt.write_bytes(
            canonical_bytes(
                {
                    "schemaVersion": 1,
                    **{**IDENTITY, "channel": "canary"},
                    "runId": RUN_ID,
                    "runAttempt": RUN_ATTEMPT,
                }
            )
            + b"\n"
        )
        with self.assertRaises(ReleaseError):
            self.sign(identity_path=unknown_receipt)

    def test_no_key_material_is_written_anywhere(self):
        self.final_package()
        # The fixture key itself lives outside the release workspace on purpose.
        for path in (self.home / "repo").rglob("*"):
            if path.is_file():
                self.assertNotIn(b"PRIVATE KEY", path.read_bytes(), path)


class ShippedActivationTest(FrameworkReleaseFixture):
    """The release refuses to sign or publish a package whose shipped activation is not usable."""

    def shipped_agent_variant(self, policy: dict | None, keyring: dict | None) -> Path:
        archive = self.first_pass()
        self.replace_member(archive, "turboism-agent.jar", agent_jar(self.public, policy, keyring))
        return archive

    def test_missing_client_resources_are_refused_before_any_key_is_read(self):
        archive = self.shipped_agent_variant(None, None)
        os.environ.pop(self.key_variable, None)
        with self.assertRaisesRegex(ReleaseError, "framework update client resources"):
            framework_release.shipped_activation(archive)
        with self.assertRaisesRegex(ReleaseError, "framework update client resources"):
            self.sign()

    def test_disabled_policy_and_foreign_endpoint_are_refused(self):
        for policy, message in (
            (client_policy(enabled=False), "must be enabled"),
            (
                client_policy(endpoint="https://example.invalid/v1/framework/"),
                "reviewed endpoint",
            ),
        ):
            with self.subTest(policy=policy):
                archive = self.shipped_agent_variant(policy, self.keyring)
                with self.assertRaisesRegex(ReleaseError, message):
                    framework_release.shipped_activation(archive)

    def test_keyring_must_authorize_the_signing_key(self):
        other_public = base64.b64encode(self.public).decode("ascii")
        not_provisioned = {
            "schemaVersion": 1,
            "keys": {"framework-other": other_public},
            "revoked": [],
        }
        self.shipped_agent_variant(client_policy(), not_provisioned)
        with self.assertRaisesRegex(ReleaseError, "not provisioned in the shipped client keyring"):
            self.sign()
        revoked = {
            "schemaVersion": 1,
            "keys": {"framework-test": other_public, "framework-other": other_public},
            "revoked": ["framework-test"],
        }
        self.shipped_agent_variant(client_policy(), revoked)
        with self.assertRaisesRegex(ReleaseError, "revoked"):
            self.sign()

    def test_supplied_keyring_must_equal_the_shipped_one(self):
        archive = self.first_pass()
        supplied = self.home / "supplied-keys.json"
        supplied.write_bytes(
            canonical_bytes(
                {
                    "schemaVersion": 1,
                    "keys": {
                        "framework-test": base64.b64encode(
                            b"\x30\x2a\x30\x05\x06\x03\x2b\x65\x70\x03\x21\x00" + b"k" * 32
                        ).decode("ascii")
                    },
                    "revoked": [],
                }
            )
            + b"\n"
        )
        with self.assertRaisesRegex(ReleaseError, "differs from the one shipped"):
            framework_release.sign(
                dist=self.workspace.dist,
                identity_path=self.receipt,
                inventory=self.inventory,
                evidence=self.workspace.candidate(),
                prerelease_evidence=None,
                client_trusted_keys=supplied,
                key_id="framework-test",
                private_key_env=self.key_variable,
                minimum_updater="0.68.0",
                output=self.workspace.documents,
            )
        self.assertTrue(archive.is_file())
