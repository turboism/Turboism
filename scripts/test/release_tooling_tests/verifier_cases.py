from __future__ import annotations

from release_tooling_tests.common import (
    ROOT,
    Path,
    archive,
    compatibility_entries,
    event_processor_archive,
    io,
    load,
    python_wheel_archive,
    release,
    sdk_archive,
    sidecar,
    tempfile,
    unittest,
    zipfile,
)


class ReleaseVerifierTest(unittest.TestCase):
    PLUGINS = ("acp", "mcp")

    def fixture(self, version="0.42.0") -> tuple[Path, Path, Path]:
        root = Path(tempfile.mkdtemp(prefix="release-tooling-"))
        dist = root / "dist"
        stage = root / "stage"
        dist.mkdir()
        stage.mkdir()
        roster = root / "release-plugins.txt"
        roster.write_text(
            ":plugins:acp\n:plugins:core\n:plugins:mcp\n",
            encoding="utf-8",
        )
        thin = dist / f"turboism-{version}-thin.zip"
        full = dist / f"turboism-{version}-full.zip"
        full_exe = dist / f"TurboismInstaller-{version}-full.exe"
        thin_exe = dist / f"TurboismInstaller-{version}-thin.exe"
        staged_sdk = stage / "graal" / "lib" / f"sdk-{version}.jar"
        staged_sdk.parent.mkdir(parents=True)
        sdk = dist / f"turboism-sdk-{version}.jar"
        processor = dist / f"turboism-event-processor-{version}.jar"
        from turboism_release.artifact_layout import pep440_version

        wheel = dist / f"turboism_sdk-{pep440_version(version)}-py3-none-any.whl"
        archive(thin, version)
        archive(full, version, self.PLUGINS)
        full_exe.write_bytes(b"exe")
        thin_exe.write_bytes(b"thin")
        sdk_archive(staged_sdk)
        sdk.write_bytes(staged_sdk.read_bytes())
        event_processor_archive(processor)
        python_wheel_archive(wheel, version)
        for path in (thin, full, full_exe, thin_exe, sdk, processor, wheel):
            sidecar(path)
        return dist, roster, stage

    def verify(self, fixture: tuple[Path, Path, Path], version="0.42.0") -> None:
        release.verify(fixture[0], version, fixture[1], fixture[2])

    def standard_fixture(self):
        dist, roster, stage = self.fixture()
        version = "0.42.0"
        (dist / f"turboism-{version}-thin.zip").unlink()
        (dist / f"turboism-{version}-thin.zip.sha256").unlink()
        (dist / f"TurboismInstaller-{version}-thin.exe").unlink()
        (dist / f"TurboismInstaller-{version}-thin.exe.sha256").unlink()
        for old, new in (
            (f"turboism-{version}-full.zip", f"turboism-{version}.zip"),
            (f"TurboismInstaller-{version}-full.exe", f"TurboismInstaller-{version}.exe"),
        ):
            (dist / old).rename(dist / new)
            (dist / (old + ".sha256")).unlink()
        with zipfile.ZipFile(dist / f"turboism-{version}.zip", "a") as z:
            z.writestr(
                f"graal/lib/sdk-{version}.jar",
                (stage / f"graal/lib/sdk-{version}.jar").read_bytes(),
            )
            for name, content in compatibility_entries(version):
                z.writestr(name, content)
        for path in dist.iterdir():
            if not path.name.endswith(".sha256"):
                sidecar(path)
        return dist, roster, stage

    def test_accepts_standard_layout_with_optional_graaljs(self):
        fixture = self.standard_fixture()
        self.verify(fixture)
        self.assertEqual(
            len(
                release.artifact_manifest(fixture[0], "0.42.0", fixture[1], fixture[2])["artifacts"]
            ),
            10,
        )

    def test_unified_zip_build_receipt_is_verified_without_full_thin_archives(self):
        import base64
        import json
        import sys

        sys.path.insert(0, str(ROOT / "scripts/release"))
        from turboism_release.build_identity import identity, verify_receipt

        dist, _, stage = self.standard_fixture()
        source = "a" * 40
        receipt = dict(identity("0.42.0", source, "123", 1), buildNumber=40)
        (dist.parent / "build-identity.json").write_text(json.dumps(receipt))
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w") as z:
            z.writestr(
                "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\nImplementation-Version: 0.42.0\r\nTurboism-Build-Number: 40\r\nTurboism-Source-Revision: "
                + source
                + "\r\n\r\n",
            )
        path = dist / "turboism-0.42.0.zip"
        with zipfile.ZipFile(path) as z:
            entries = [(n, z.read(n)) for n in z.namelist()]
        with zipfile.ZipFile(path, "w") as z:
            for n, value in entries:
                z.writestr(n, data.getvalue() if n == "turboism-agent.jar" else value)

        class Ledger:
            def api(self, path):
                return {
                    "encoding": "base64",
                    "content": base64.b64encode(json.dumps(receipt).encode()).decode(),
                }

        self.assertEqual(
            verify_receipt(Ledger(), stage, dist.parent, "0.42.0", source, "123", 1), receipt
        )
        receipt["buildNumber"] = 41
        with self.assertRaisesRegex(ValueError, "differs from allocated"):
            verify_receipt(Ledger(), stage, dist.parent, "0.42.0", source, "123", 1)

    def test_standard_rejects_incomplete_or_unmarked_compatibility_shims(self):
        for case in ("missing-script", "invalid-script", "missing-host", "invalid-host"):
            with self.subTest(case=case):
                fixture = self.standard_fixture()
                path = fixture[0] / "turboism-0.42.0.zip"
                with zipfile.ZipFile(path) as source:
                    entries = {name: source.read(name) for name in source.namelist()}
                if case == "missing-script":
                    entries.pop("install-script-engine.ps1")
                elif case == "invalid-script":
                    entries["install-script-engine.ps1"] = b"# real engine installer\n"
                elif case == "missing-host":
                    entries.pop("graal/lib/graal-host-0.42.0-turboism.jar")
                else:
                    shim = io.BytesIO()
                    with zipfile.ZipFile(shim, "w") as jar:
                        jar.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n")
                    entries["graal/lib/graal-host-0.42.0-turboism.jar"] = shim.getvalue()
                with zipfile.ZipFile(path, "w") as target:
                    for name, content in entries.items():
                        target.writestr(name, content)
                sidecar(path)
                with self.assertRaisesRegex(ValueError, "compatibility"):
                    self.verify(fixture)

    def test_standard_rejects_bundled_engine_even_with_updated_outer_checksum(self):
        fixture = self.standard_fixture()
        path = fixture[0] / "turboism-0.42.0.zip"
        with zipfile.ZipFile(path, "a") as z:
            z.writestr("graal/lib/truffle-api-25.2.4.jar", b"unexpected engine")
        sidecar(path)
        with self.assertRaisesRegex(ValueError, "contains retired GraalJS"):
            self.verify(fixture)

    def test_standard_rejects_mixed_legacy_and_missing_package(self):
        fixture = self.standard_fixture()
        component = fixture[0] / "turboism-0.42.0.zip"
        component.unlink()
        with self.assertRaises(ValueError):
            self.verify(fixture)
        fixture = self.standard_fixture()
        (fixture[0] / "turboism-0.42.0-thin.zip").write_bytes(b"old")
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_accepts_exact_release(self):
        self.verify(self.fixture())

    def test_emits_manifest_outside_exact_dist_contract(self):
        dist, roster, stage = self.fixture()
        manifest = release.artifact_manifest(dist, "0.42.0", roster, stage)
        self.assertEqual(manifest["format"], "turboism.framework-artifacts")
        self.assertEqual(len(manifest["artifacts"]), 14)
        self.assertEqual(
            sorted(path.name for path in dist.iterdir()),
            sorted(item["name"] for item in manifest["artifacts"]),
        )

    def rewrite_archive(
        self,
        fixture: tuple[Path, Path, Path],
        name: str,
        *,
        version: str = "0.42.0",
        plugins: tuple[str, ...] = (),
        extra: tuple[tuple[str, bytes], ...] = (),
    ) -> None:
        artifact = fixture[0] / name
        archive(artifact, version, plugins, extra)
        sidecar(artifact)

    def test_rejects_snapshot_agent(self):
        fixture = self.fixture()
        self.rewrite_archive(
            fixture,
            "turboism-0.42.0-thin.zip",
            version="0.42.0-SNAPSHOT",
        )
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_rejects_full_missing_release_plugin(self):
        fixture = self.fixture()
        self.rewrite_archive(
            fixture,
            "turboism-0.42.0-full.zip",
            plugins=("mcp",),
        )
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_rejects_full_unexpected_plugin(self):
        fixture = self.fixture()
        self.rewrite_archive(
            fixture,
            "turboism-0.42.0-full.zip",
            plugins=self.PLUGINS + ("unexpected",),
        )
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_rejects_thin_plugin(self):
        fixture = self.fixture()
        self.rewrite_archive(
            fixture,
            "turboism-0.42.0-thin.zip",
            plugins=("acp",),
        )
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_rejects_extra_artifact(self):
        fixture = self.fixture()
        (fixture[0] / "unexpected.txt").write_text("x", encoding="utf-8")
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_rejects_bundled_cubism_runtime_jars(self):
        for name in (
            "Live2D_Cubism.jar",
            "Live2DCubismCore.jar",
            "Live2DCubismMotionSync.jar",
            "Live2DCubismPFUtils.jar",
            "jogl-all.jar",
        ):
            with self.subTest(name=name):
                fixture = self.standard_fixture()
                path = fixture[0] / "turboism-0.42.0.zip"
                with zipfile.ZipFile(path, "a") as z:
                    z.writestr("graal/lib/" + name, b"simulated archive fixture")
                sidecar(path)
                with self.assertRaisesRegex(ValueError, "forbidden Cubism JAR"):
                    self.verify(fixture)
        fixture = self.fixture()
        (fixture[0] / "jogl-all.jar").write_bytes(b"simulated archive fixture")
        with self.assertRaisesRegex(ValueError, "forbidden Cubism JAR"):
            self.verify(fixture)

    def test_rejects_directory_in_dist(self):
        fixture = self.fixture()
        (fixture[0] / "unexpected").mkdir()
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_rejects_symlink_in_dist(self):
        fixture = self.fixture()
        (fixture[0] / "unexpected-link").symlink_to(
            fixture[0] / "TurboismInstaller-0.42.0-full.exe"
        )
        with self.assertRaises(ValueError):
            self.verify(fixture)

    @unittest.skipUnless(hasattr(__import__("os"), "mkfifo"), "FIFO unavailable")
    def test_rejects_special_entry_in_dist(self):
        import os

        fixture = self.fixture()
        os.mkfifo(fixture[0] / "unexpected-fifo")
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_rejects_nonportable_sidecar_path(self):
        fixture = self.fixture()
        artifact = fixture[0] / "TurboismInstaller-0.42.0-full.exe"
        artifact.with_name(artifact.name + ".sha256").write_text(
            f"{release.sha256(artifact)}  build/windows-installer/dist/{artifact.name}\n",
            encoding="utf-8",
        )
        with self.assertRaises(ValueError):
            self.verify(fixture)

    def test_plugin_publication_verifier_marks_artifact_downloads_as_verification(self):
        from unittest import mock

        plugin_verifier = load(
            "verify_plugin_publication",
            ROOT / "scripts/release/verify-plugin-publication.py",
        )
        response = mock.MagicMock()
        response.__enter__.return_value.read.return_value = b"jar-bytes"
        with mock.patch.object(
            plugin_verifier.urllib.request, "urlopen", return_value=response
        ) as urlopen:
            data = plugin_verifier.download_artifact(
                "https://github.com/turboism/Turboism/releases/download/plugin-v1/plugin.jar",
                9,
            )
        self.assertEqual(data, b"jar-bytes")
        request = urlopen.call_args.args[0]
        self.assertEqual(request.get_header("X-turboism-download-purpose"), "verification")

    def test_rejects_event_processor_missing_service_or_class(self):
        for entries in (
            {"META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\r\n\r\n"},
            {
                "META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\r\n\r\n",
                "dev/turboism/eventprocessor/SubscribeEventProcessor.class": b"class",
            },
            {
                "META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\r\n\r\n",
                "dev/turboism/eventprocessor/SubscribeEventProcessor.class": b"class",
                "META-INF/services/javax.annotation.processing.Processor": b"dev.example.Other\n",
            },
        ):
            fixture = self.fixture()
            processor = fixture[0] / "turboism-event-processor-0.42.0.jar"
            with zipfile.ZipFile(processor, "w") as output:
                for name, data in entries.items():
                    output.writestr(name, data)
            sidecar(processor)
            with self.assertRaises(ValueError):
                self.verify(fixture)


class PreSigningVerifyTest(unittest.TestCase):
    def test_verify_skip_installer_accepts_six_pre_signing_assets_and_rejects_installer(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            dist = root / "dist"
            stage = root / "staging"
            dist.mkdir()
            (stage / "graal" / "lib").mkdir(parents=True)
            roster = ROOT / "packaging/release-plugins.txt"
            version = "0.70.0-beta.4"
            plugins = tuple(
                line.strip().removeprefix(":plugins:")
                for line in roster.read_text(encoding="utf-8").splitlines()
                if line.strip() and line.strip() != ":plugins:core"
            )
            sdk_path = stage / "graal" / "lib" / f"sdk-{version}.jar"
            sdk_archive(sdk_path)
            extra = (
                (f"graal/lib/sdk-{version}.jar", sdk_path.read_bytes()),
                *compatibility_entries(version),
            )
            archive(dist / f"turboism-{version}.zip", version, plugins=plugins, extra=extra)
            (dist / f"turboism-sdk-{version}.jar").write_bytes(sdk_path.read_bytes())
            event_processor_archive(dist / f"turboism-event-processor-{version}.jar")
            from turboism_release.artifact_layout import pep440_version

            python_wheel_archive(
                dist / f"turboism_sdk-{pep440_version(version)}-py3-none-any.whl", version
            )
            for item in list(dist.iterdir()):
                sidecar(item)

            manifest = release.artifact_manifest(
                dist, version, roster, stage, "beta", include_installer=False
            )
            self.assertEqual(len(manifest["artifacts"]), 8)
            with self.assertRaises(ValueError):
                release.verify(dist, version, roster, stage, "beta", include_installer=True)

            exe = dist / f"TurboismInstaller-{version}.exe"
            exe.write_bytes(b"unexpected-exe")
            sidecar(exe)
            with self.assertRaises(ValueError):
                release.verify(dist, version, roster, stage, "beta", include_installer=False)

    def test_find_scripts_dir_missing_markers_raises_value_error(self):
        with tempfile.TemporaryDirectory() as directory:
            orphan = Path(directory) / "verify-release.py"
            orphan.write_text("# orphan\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "no scripts/turboism_dev directory"):
                release._find_scripts_dir(orphan)
