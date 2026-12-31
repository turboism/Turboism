from __future__ import annotations

from bootstrap_receipt_tests.common import (
    Path,
    ROOT,
    json,
    re,
    subprocess,
    sys,
    tempfile,
    unittest,
    zipfile,
)


class BootstrapReceiptStaticContractTest(unittest.TestCase):
    """Static contracts governing bootstrap script packaging, layout, and cross-layer consistency."""

    def test_bootstrap_script_exists_and_declares_standard_parameters(self):
        script = ROOT / "packaging/windows-installer/bootstrap-receipt.ps1"
        self.assertTrue(script.is_file(), "bootstrap-receipt.ps1 must exist")
        text = script.read_text(encoding="utf-8")
        self.assertIn('[Alias("Home")]', text)
        self.assertIn("[string]$HomePath", text)
        self.assertIn("[string]$StagePath", text)
        self.assertIn("[string]$JavaPath", text)
        self.assertIn("[string]$DiscoverySnapshot", text)
        self.assertIn("[string]$DiscoverySnapshotSha256", text)
        self.assertIn("[string[]]$HelperPrefixArgs", text)
        self.assertIn("[switch]$Strict", text)
        self.assertIn("[switch]$RefreshExisting", text)
        self.assertIn("[switch]$PassThru", text)
        self.assertIn("--initialize-receipt", text)
        self.assertIn("--refresh-receipt", text)
        self.assertIn("dev.turboism.update.FrameworkUpdateHelper", text)

    def test_cross_layer_layout_consistency_including_bootstrap_script(self):
        """Cross-layer consistency (Point 7): layout JSON, Java allowlist, Gradle staging, and assemble script."""
        # 1. JSON layout
        layout_file = ROOT / "packaging/framework-update-layout.json"
        layout = json.loads(layout_file.read_text(encoding="utf-8"))
        json_roots = set(layout.get("frameworkRootFiles", []))
        self.assertIn("bootstrap-receipt.ps1", json_roots)
        self.assertEqual(
            layout["frameworkRootFiles"],
            sorted(layout["frameworkRootFiles"]),
            "frameworkRootFiles must remain ASCII sorted",
        )

        # 2. Java UpdateManifestEntry.FRAMEWORK_ROOT_FILES
        java_entry = (
            ROOT / "runtime/src/main/java/dev/turboism/update/UpdateManifestEntry.java"
        ).read_text(encoding="utf-8")
        match = re.search(r"FRAMEWORK_ROOT_FILES\s*=\s*Set\.of\((.*?)\);", java_entry, re.DOTALL)
        self.assertIsNotNone(
            match, "FRAMEWORK_ROOT_FILES must be present in UpdateManifestEntry.java"
        )
        java_roots = {item.strip().strip('"') for item in match.group(1).split(",") if item.strip()}
        self.assertIn("bootstrap-receipt.ps1", java_roots)
        self.assertEqual(
            json_roots, java_roots, "JSON layout and Java FRAMEWORK_ROOT_FILES must match exactly"
        )

        # 3. installer.gradle.kts
        gradle = (ROOT / "packaging/java-installer/installer.gradle.kts").read_text(
            encoding="utf-8"
        )
        self.assertIn('"packaging/windows-installer/bootstrap-receipt.ps1"', gradle)
        self.assertIn('from("packaging/windows-installer/bootstrap-receipt.ps1")', gradle)

        # 4. assemble-release.sh core payload
        assemble = (ROOT / "packaging/windows-installer/assemble-release.sh").read_text(
            encoding="utf-8"
        )
        self.assertIn('("bootstrap-receipt.ps1", stage / "bootstrap-receipt.ps1")', assemble)
        core_block = assemble.split("core_payload = [", 1)[1].split("plugin_payload = [", 1)[0]
        core_roots = set(re.findall(r'\("([^"]+)",\s*stage\s*/\s*"[^"]+"\)', core_block))
        compatibility_roots = set(layout.get("compatibilityRootFiles", []))
        self.assertEqual(
            json_roots | compatibility_roots,
            core_roots,
            "assemble-release.sh core_payload root files must match frameworkRootFiles and compatibility shims",
        )

    def test_assemble_release_embeds_bootstrap_receipt_and_restricts_dist_assets(self):
        """Point 1 & 2: assemble-release handles shared bootstrap stage and does not leak sidecars to dist."""
        assemble = (ROOT / "packaging/windows-installer/assemble-release.sh").read_text(
            encoding="utf-8"
        )
        self.assertIn("--bootstrap-receipt-dir", assemble)
        self.assertIn("bootstrap_bundle_dir", assemble)
        self.assertIn("-DBOOTSTRAP_RECEIPT_DIR", assemble)
        # Point 2: public dist must NOT receive manifest/sha256 sidecars
        self.assertNotIn('cp "$bootstrap_stage/manifest.json" "$dist', assemble)
        self.assertNotIn('sha256sum "turboism-$VER-manifest.json"', assemble)

    def test_installer_nsi_handles_setoutpath_and_uninstall(self):
        """Point 3: NSIS uses SetOutPath for bootstrap extraction and cleans up on uninstall."""
        nsi = (ROOT / "packaging/windows-installer/installer.nsi").read_text(encoding="utf-8")
        self.assertIn("!ifdef BOOTSTRAP_RECEIPT_DIR", nsi)
        self.assertIn('SetOutPath "$INSTDIR\\bootstrap"', nsi)
        self.assertIn('File "/oname=manifest.json"', nsi)
        self.assertIn('File "/oname=manifest.json.sig"', nsi)
        self.assertIn('SetOutPath "$INSTDIR"', nsi)
        self.assertIn('RMDir /r "$INSTDIR\\bootstrap"', nsi)
        self.assertIn('Delete "$INSTDIR\\bootstrap-receipt.ps1"', nsi)

    def test_configurator_dispatches_initialize_receipt_and_propagates_failures(self):
        """Point 4 & 5: configurator passes snapshot digest and propagates failures."""
        configurator = (ROOT / "packaging/windows-installer/configure_turboism.ps1").read_text(
            encoding="utf-8"
        )
        self.assertIn("[switch]$InitializeReceipt", configurator)
        self.assertIn("[switch]$SkipReceipt", configurator)
        self.assertIn("[switch]$ResetUpdateState", configurator)
        self.assertIn("[string]$ReceiptStage", configurator)
        self.assertIn("[string]$ReceiptJava", configurator)
        self.assertIn("DiscoverySnapshotSha256", configurator)
        self.assertIn("Bootstrap receipt initialization failed with exit code", configurator)
        nsi = (ROOT / "packaging/windows-installer/installer.nsi").read_text(encoding="utf-8")
        self.assertIn("-ResetUpdateState", nsi)
        self.assertIn('!define INITIALIZE_RECEIPT_SWITCH "-RefreshReceipt"', nsi)
        self.assertIn('!define INITIALIZE_RECEIPT_SWITCH "-SkipReceipt"', nsi)

    def test_windows_ps1_with_non_ascii_carries_utf8_bom(self):
        """Windows PowerShell 5.1 misparses non-ASCII UTF-8 scripts without a BOM on CJK locales."""
        installer_dir = ROOT / "packaging/windows-installer"
        missing_bom = []
        for script in sorted(installer_dir.glob("*.ps1")):
            raw = script.read_bytes()
            if any(byte > 127 for byte in raw) and not raw.startswith(b"\xef\xbb\xbf"):
                missing_bom.append(script.name)
        self.assertEqual(
            missing_bom, [], f"Non-ASCII .ps1 files must include a UTF-8 BOM: {missing_bom}"
        )

    def test_zip_builder_embeds_bootstrap_receipt_when_provided(self):
        """Point 1 & 4 (Cross-platform): ZIP builder includes bootstrap/manifest.json and .sig when directory is passed."""
        assemble_text = (ROOT / "packaging/windows-installer/assemble-release.sh").read_text(
            encoding="utf-8"
        )
        block = (
            assemble_text.split("zip_dir() {", 1)[1]
            .split("<<'PYEOF'\n", 1)[1]
            .split("\nPYEOF", 1)[0]
        )

        with tempfile.TemporaryDirectory(prefix="turboism-zip-test-") as temp:
            fixture = Path(temp)
            stage = fixture / "zip-stage"
            stage.mkdir()
            (stage / "turboism-agent.jar").write_bytes(b"agent")
            (stage / "plugins").mkdir()
            (stage / "plugins/acp.jar").write_bytes(b"plugin")
            (stage / "config.template.json").write_text("{}", encoding="utf-8")

            bdir = fixture / "zip-bootstrap"
            bdir.mkdir()
            (bdir / "manifest.json").write_text('{"version":"1.0.0"}', encoding="utf-8")
            (bdir / "manifest.json.sig").write_text("test-sig", encoding="utf-8")

            out_zip = fixture / "test-package.zip"
            res = subprocess.run(
                [sys.executable, "-", str(stage), str(out_zip), "1.0.0", str(bdir)],
                input=block,
                text=True,
                capture_output=True,
                check=True,
            )
            self.assertEqual(res.returncode, 0)

            with zipfile.ZipFile(out_zip) as z:
                names = set(z.namelist())
                self.assertIn(
                    "bootstrap/manifest.json",
                    names,
                    "bootstrap/manifest.json must be in standard ZIP",
                )
                self.assertIn(
                    "bootstrap/manifest.json.sig",
                    names,
                    "bootstrap/manifest.json.sig must be in standard ZIP",
                )
                self.assertEqual(z.read("bootstrap/manifest.json"), b'{"version":"1.0.0"}')
                self.assertEqual(z.read("bootstrap/manifest.json.sig"), b"test-sig")
