from __future__ import annotations

from model_import_3d_host_validation_tests.common import (
    Path,
    ROOT,
    VERIFY,
    io,
    json,
    load,
    ordinary_fixture,
    patch,
    pixel_entries,
    sys,
    tarfile,
    tempfile,
    unittest,
)


class ProtocolArchiveTest(unittest.TestCase):
    def _archive_main(
        self,
        entries,
        truncate=False,
        pixel=False,
        expected_mode=None,
        cube_transport=False,
        build_override=None,
    ):
        # Isolate transport from build/host lifecycle. Native 72-check semantics still run for valid JSON.
        name = "state/dev.turboism.validation.model-import-3d/report.json"
        reads = []
        real_extract = tarfile.TarFile.extractfile

        class ObservedReader:
            def __init__(self, inner):
                self.inner = inner

            def __enter__(self):
                return self

            def __exit__(self, *args):
                self.inner.close()

            def read(self, size=-1):
                reads.append(size)
                return self.inner.read(size)

        def extract(tar, member):
            return ObservedReader(real_extract(tar, member))

        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            evidence = root / "evidence"
            final = evidence / "final-task"
            final.mkdir(parents=True)
            bound = {
                k: "synthetic"
                for k in (
                    "jobId",
                    "attemptId",
                    "runId",
                    "preparedDigest",
                    "scopeUnit",
                    "cgroupPath",
                    "cgroupDevice",
                    "cgroupInode",
                    "bootId",
                )
            }
            (root / "containment.json").write_text(json.dumps(bound))
            (evidence / "lifecycle-result.json").write_text(json.dumps({"containment": bound}))
            (final / "cubism-console.txt").write_text(
                "Synthetic transport-only console, no host execution.\n"
            )
            archive = final / "turboism-home-logs-state.tar"
            if pixel:
                entries = entries + pixel_entries()
            with tarfile.open(archive, "w", format=tarfile.USTAR_FORMAT) as tar:
                for kind, data, member_name in entries:
                    info = tarfile.TarInfo(name if member_name is None else member_name)
                    info.type = kind
                    info.size = len(data) if kind == tarfile.REGTYPE else 0
                    if kind in (tarfile.SYMTYPE, tarfile.LNKTYPE):
                        info.linkname = "not-a-report"
                    tar.addfile(info, io.BytesIO(data) if kind == tarfile.REGTYPE else None)
            if truncate:
                with archive.open("r+b") as stream:
                    stream.truncate(1024)
            argv = [
                "verify-host.py",
                "--build-run",
                str(root / "build"),
                "--evidence",
                str(evidence),
                "--run-id",
                "synthetic",
            ]
            if expected_mode is not None:
                argv += ["--expected-mode", expected_mode]
            with (
                patch.object(sys, "argv", argv),
                patch.object(
                    VERIFY,
                    "verify_build",
                    return_value=build_override
                    if build_override is not None
                    else {"verifiedCubeInputPath": "synthetic"}
                    if cube_transport
                    else {},
                ),
                patch.dict(
                    VERIFY.WHOLE_IMPORT,
                    {
                        "verify_cube_persistence_report": lambda *a, **kw: None,
                        "verify_cube_atlas_report": lambda *a, **kw: None,
                        "verify_cube_export": lambda *a, **kw: None,
                    }
                    if cube_transport
                    else {},
                ),
                patch.dict(
                    VERIFY.ATLAS_PERSISTENCE,
                    {"report_leg": lambda *a, **kw: None} if cube_transport else {},
                ),
                patch.object(VERIFY, "verify_lifecycle"),
                patch("builtins.print"),
                patch.object(VERIFY, "verify_native", wraps=VERIFY.verify_native) as semantic,
                patch.object(tarfile.TarFile, "extractfile", autospec=True, side_effect=extract),
            ):
                if expected_mode == "cube-atlas-reopen":
                    try:
                        VERIFY.job_result(
                            evidence,
                            "synthetic",
                            {"verifiedCubeInputPath": "synthetic"},
                            expected_mode,
                            atlas_reference={},
                        )
                        rc = 0
                    except (OSError, ValueError, KeyError, TypeError, tarfile.TarError):
                        rc = 1
                else:
                    rc = VERIFY.main()
                return rc, semantic.call_count, reads

    def test_canonical_archive_inventory_and_strict_inventory_routing(self):
        prefix = "state/dev.turboism.validation.model-import-3d/"
        mode = "canonical-warp-textured"
        entries = [(tarfile.REGTYPE, json.dumps(dict(mi3dMode=mode)).encode(), None)]
        entries += [
            (tarfile.REGTYPE, b"xy", prefix + f"canonical-warp-capture/sample-{i}.xy")
            for i in range(22)
        ]
        entries += [
            (tarfile.REGTYPE, b"png", prefix + f"canonical-warp-pixels/{i}.png") for i in range(11)
        ]
        build = dict(
            sourceInventoryVersion="mi3d-canonical-warp-sources-v3",
            verifiedSourceWarpTexturePath="/frozen/provenance/apple-textured.glb",
        )
        admitted = []

        def strict(*args):
            admitted.append(args)

        def run(rows, b=build, requested=mode):
            with patch.object(VERIFY.runpy, "run_path", return_value={"verify": strict}):
                return self._archive_main(rows, expected_mode=requested, build_override=b)[0]

        self.assertEqual(run(entries), 0)
        self.assertEqual(len(admitted), 1)
        self.assertEqual(admitted[0][2], Path("/frozen/canonical-prepare"))
        self.assertEqual(len(admitted[0][3]), 22)
        self.assertEqual(len(admitted[0][4]), 11)
        bad = [
            entries[:-1],
            entries + [entries[1]],
            entries + pixel_entries(),
            entries + [(tarfile.REGTYPE, b"x", prefix + "source-warp-capture/sample-0.xy")],
            entries + [(tarfile.REGTYPE, b"x", prefix + "source-warp-pixels/0.png")],
            entries + [(tarfile.REGTYPE, b"x", prefix + "canonical-warp-capture/extra.xy")],
            entries + [(tarfile.REGTYPE, b"x", prefix + "canonical-warp-pixels/extra.png")],
        ]
        for kind in (tarfile.SYMTYPE, tarfile.LNKTYPE):
            rows = list(entries)
            rows[1] = (kind, b"", rows[1][2])
            bad.append(rows)
        rows = list(entries)
        rows[1] = (tarfile.REGTYPE, b"x" * (65535 * 8 + 1), rows[1][2])
        bad.append(rows)
        for rows in bad:
            with self.subTest(archiveCase=bad.index(rows)):
                self.assertEqual(run(rows), 1)
        self.assertEqual(
            run(entries, {**build, "sourceInventoryVersion": "mi3d-canonical-warp-sources-v1"}), 1
        )
        self.assertEqual(
            run(entries, {**build, "sourceInventoryVersion": "mi3d-canonical-warp-sources-v2"}), 1
        )
        self.assertEqual(
            run(entries, {"sourceInventoryVersion": "mi3d-canonical-warp-sources-v3"}), 1
        )
        self.assertEqual(run(entries, requested="source-warp-textured"), 1)
        self.assertEqual(len(admitted), 1)  # Transport failures never reach the strict checker.

    def test_layered_archive_inventory_and_strict_inventory_routing(self):
        prefix = "state/dev.turboism.validation.model-import-3d/"
        mode = "canonical-warp-layered-textured"
        entries = [(tarfile.REGTYPE, json.dumps(dict(mi3dMode=mode)).encode(), None)]
        entries += [
            (tarfile.REGTYPE, b"xy", prefix + f"canonical-warp-capture/sample-{i}.xy")
            for i in range(1078)
        ]
        entries += [
            (tarfile.REGTYPE, b"xy", prefix + f"canonical-warp-capture/layer-local-{i}.xy")
            for i in range(98)
        ]
        entries += [
            (tarfile.REGTYPE, b"png", prefix + f"canonical-warp-pixels/{i}.png") for i in range(11)
        ]
        build = dict(
            sourceInventoryVersion="mi3d-canonical-layered-sources-v1",
            verifiedSourceWarpTexturePath="/frozen/provenance/apple-textured.glb",
        )
        admitted = []

        def strict(*args):
            admitted.append(args)

        def run(rows, b=build, requested=mode):
            with patch.object(VERIFY.runpy, "run_path", return_value={"verify": strict}):
                return self._archive_main(rows, expected_mode=requested, build_override=b)[0]

        self.assertEqual(run(entries), 0)
        self.assertEqual(len(admitted), 1)
        self.assertEqual(admitted[0][2], Path("/frozen/canonical-prepare"))
        self.assertEqual(len(admitted[0][3]), 1176)
        self.assertEqual(len(admitted[0][4]), 11)
        bad = [
            entries[:1079] + entries[1080:],
            entries[:-1],
            entries + [entries[1]],
            entries + pixel_entries(),
            entries + [(tarfile.REGTYPE, b"x", prefix + "source-warp-capture/sample-0.xy")],
            entries + [(tarfile.REGTYPE, b"x", prefix + "source-warp-pixels/0.png")],
            entries + [(tarfile.REGTYPE, b"x", prefix + "canonical-warp-capture/extra.xy")],
            entries + [(tarfile.REGTYPE, b"x", prefix + "canonical-warp-pixels/extra.png")],
        ]
        for kind in (tarfile.SYMTYPE, tarfile.LNKTYPE):
            rows = list(entries)
            rows[1] = (kind, b"", rows[1][2])
            bad.append(rows)
        rows = list(entries)
        rows[1] = (tarfile.REGTYPE, b"x" * (65535 * 8 + 1), rows[1][2])
        bad.append(rows)
        for rows in bad:
            with self.subTest(archiveCase=bad.index(rows)):
                self.assertEqual(run(rows), 1)
        self.assertEqual(
            run(entries, {**build, "sourceInventoryVersion": "mi3d-canonical-warp-sources-v1"}), 1
        )
        self.assertEqual(
            run(entries, {**build, "sourceInventoryVersion": "mi3d-canonical-warp-sources-v2"}), 1
        )
        self.assertEqual(
            run(entries, {"sourceInventoryVersion": "mi3d-canonical-layered-sources-v1"}), 1
        )
        self.assertEqual(
            run(entries, {**build, "sourceInventoryVersion": "mi3d-canonical-warp-sources-v3"}), 1
        )
        self.assertEqual(run(entries, requested="source-warp-textured"), 1)
        self.assertEqual(len(admitted), 1)  # Transport failures never reach the strict checker.

    def test_cube_persistence_archive_inventory(self):
        # Transport only: report/geometry/PNG semantics have independent positive/negative tests.
        prefix = "state/dev.turboism.validation.model-import-3d/"
        for mode, phases in [
            ("cube-persistence-save", ("before-save", "after-save")),
            ("cube-persistence-reopen", ("reopen",)),
            ("cube-atlas", ("atlas-baseline", "atlas-packed", "atlas-repacked", "atlas-redone")),
            ("cube-export", ("atlas-baseline", "atlas-packed", "atlas-repacked", "atlas-redone")),
            (
                "cube-atlas-save",
                (
                    "atlas-baseline",
                    "atlas-packed",
                    "atlas-repacked",
                    "atlas-redone",
                    "atlas-before-save",
                    "atlas-after-save",
                ),
            ),
            ("cube-atlas-reopen", ("atlas-reopen",)),
        ]:
            entries = [(tarfile.REGTYPE, json.dumps(dict(mi3dMode=mode)).encode(), None)]
            entries += [
                (tarfile.REGTYPE, b"png", prefix + f"cube-persistence-render/{p}-{i}.png")
                for p in phases
                for i in range(9)
            ]
            if mode == "cube-export":
                entries += [
                    (tarfile.REGTYPE, b"moc", prefix + "official-export/model.moc3"),
                    (tarfile.REGTYPE, b"png", prefix + "official-export/texture-0.png"),
                ]
            if mode.endswith("save"):
                entries.append(
                    (tarfile.REGTYPE, b"cmo3", prefix + "persistence/mi3d-cube-model.cmo3")
                )

            def run(rows, *, _mode=mode):
                return self._archive_main(rows, expected_mode=_mode, cube_transport=True)[0]

            self.assertEqual(run(entries), 0)
            self.assertEqual(run(entries[:-1]), 1)
            self.assertEqual(run(entries + [entries[1]]), 1)
            self.assertEqual(
                run(
                    entries
                    + [(tarfile.REGTYPE, b"extra", prefix + "cube-persistence-render/extra.png")]
                ),
                1,
            )
            altered = list(entries)
            kind, data, name = altered[1]
            altered[1] = (tarfile.SYMTYPE, data, name)
            self.assertEqual(run(altered), 1)
            self.assertEqual(run(entries + pixel_entries()), 1)
            if mode.endswith("reopen") or mode in ("cube-atlas", "cube-export"):
                self.assertEqual(
                    run(
                        entries
                        + [(tarfile.REGTYPE, b"extra", prefix + "persistence/mi3d-cube-model.cmo3")]
                    ),
                    1,
                )

    def test_current_source_export_stage_routing(self):
        prefix = "state/dev.turboism.validation.model-import-3d/"
        entries = [(tarfile.REGTYPE, json.dumps(dict(mi3dMode="cube-export")).encode(), None)]
        entries += [
            (tarfile.REGTYPE, b"png", prefix + f"cube-persistence-render/{p}-{i}.png")
            for p in ("atlas-baseline", "atlas-packed", "atlas-repacked", "atlas-redone")
            for i in range(9)
        ]
        entries += [
            (tarfile.REGTYPE, b"moc", prefix + "official-export/model.moc3"),
            (tarfile.REGTYPE, b"png", prefix + "official-export/texture-0.png"),
        ]
        build = dict(
            inputStageVersion="mi3d-surface-render-v2",
            verifiedCubeInputPath="cube",
            verifiedPersistenceTexturePath="texture",
            persistenceTextureSha256="dee63d3d8dcf9f08adf302c6020486385e71929a81dfc674fa2c6aefbe997859",
        )

        def check(b):
            return self._archive_main(
                entries, expected_mode="cube-export", cube_transport=True, build_override=b
            )[0]

        self.assertEqual(check(build), 0)
        for key, value in (
            ("inputStageVersion", "mi3d-surface-render-v1"),
            ("inputStageVersion", "mi3d-pose-drive-geometry-v2"),
            ("persistenceTextureSha256", "wrong"),
            ("verifiedPersistenceTexturePath", None),
        ):
            with self.subTest(field=key, value=value):
                changed = dict(build)
                changed[key] = value
                self.assertEqual(check(changed), 1)

    def test_archive_report_budget_accepts_complete_large_report(self):
        base = json.dumps(ordinary_fixture(), separators=(",", ":")).encode()
        # Real main()/tar route at observed native report sizes, using synthetic values only.
        for size in (3_162_699, 8_405_488):
            with self.subTest(size=size):
                payload = base + b" " * (size - len(base))
                rc, calls, _ = self._archive_main([(tarfile.REGTYPE, payload, None)], pixel=True)
                self.assertEqual((0, 1), (rc, calls))

    def test_archive_budget_boundary_and_bounded_read(self):
        payload = json.dumps(ordinary_fixture(), separators=(",", ":")).encode()
        limit = 32 * 1024 * 1024  # Test-owned declared resource budget, not imported from verifier.
        png_reads = [len(data) + 1 for _, data, _ in pixel_entries()]
        for size in (len(payload), limit):
            with self.subTest(size=size):
                rc, calls, reads = self._archive_main(
                    [(tarfile.REGTYPE, payload + b" " * (size - len(payload)), None)], pixel=True
                )
                self.assertEqual((0, 1), (rc, calls))
                self.assertEqual([limit + 1] + png_reads, reads)
        rc, calls, reads = self._archive_main(
            [(tarfile.REGTYPE, payload + b" " * (limit + 1 - len(payload)), None)]
        )
        self.assertEqual((1, 0, []), (rc, calls, reads))

    def test_joint_archive_budget_requires_explicit_mode_and_keeps_bounded_read(self):
        joint = load(
            "mi3d_joint_fixture", ROOT / "scripts/test/test_model_import_3d_joint_pose.py"
        ).fixture()["jointPose"]
        report = ordinary_fixture()
        report.update(mi3dMode="joint-pose", jointPose=joint)
        payload = json.dumps(report, separators=(",", ":")).encode()
        limit = 128 * 1024 * 1024  # Independent joint-only budget; ordinary budget stays 32 MiB.
        observed_size = 77_228_895
        large = payload + b" " * (observed_size - len(payload))
        rc, calls, reads = self._archive_main(
            [(tarfile.REGTYPE, large, None)], pixel=True, expected_mode="joint-pose"
        )
        self.assertEqual((0, 1), (rc, calls))
        self.assertEqual(limit + 1, reads[0])
        for mode in (None, "normal"):
            rc, calls, reads = self._archive_main(
                [(tarfile.REGTYPE, large, None)], expected_mode=mode
            )
            self.assertEqual((1, 0, []), (rc, calls, reads))
        # A different report mode must not gain semantic admission from the larger budget.
        wrong = json.dumps(ordinary_fixture(), separators=(",", ":")).encode()
        rc, calls, reads = self._archive_main(
            [(tarfile.REGTYPE, wrong, None)], expected_mode="joint-pose"
        )
        self.assertEqual((1, 0, [limit + 1]), (rc, calls, reads))
        for size, expected in ((limit, (0, 1)), (limit + 1, (1, 0))):
            rc, calls, reads = self._archive_main(
                [(tarfile.REGTYPE, payload + b" " * (size - len(payload)), None)],
                pixel=True,
                expected_mode="joint-pose",
            )
            self.assertEqual(expected, (rc, calls))
            if size > limit:
                self.assertEqual([], reads)

    def test_pixel_archive_inventory_rejections(self):
        payload = json.dumps(ordinary_fixture(), separators=(",", ":")).encode()
        report = (tarfile.REGTYPE, payload, None)
        good = pixel_entries()
        pose_names = [name for _, _, name in good]
        cases = [
            good[:-1],  # missing member
            good + [good[0]],  # duplicate name
            good + [(tarfile.REGTYPE, b"x", pose_names[0][:-4] + "-x.png")],  # extra PNG
            good + [(tarfile.REGTYPE, b"x", pose_names[0] + ".alias.png")],  # alias PNG
            [(kind, b"", pose_names[0]) for kind in (tarfile.SYMTYPE, tarfile.LNKTYPE)][0:1]
            + good[1:],  # symlink member
            [(kind, b"", pose_names[0]) for kind in (tarfile.SYMTYPE, tarfile.LNKTYPE)][1:2]
            + good[1:],  # hardlink member
        ]
        for i, entries in enumerate(cases):
            with self.subTest(i=i):
                rc, calls, _ = self._archive_main([report] + entries)
                self.assertEqual((1, 0), (rc, calls))

    def test_archive_identity_type_and_json_rejections(self):
        payload = json.dumps(ordinary_fixture()).encode()
        report = (tarfile.REGTYPE, payload, None)
        cases = [
            [],
            [report, report],
            [(tarfile.REGTYPE, payload, "other/report.json")],
            *[[(kind, b"", None)] for kind in (tarfile.DIRTYPE, tarfile.SYMTYPE, tarfile.LNKTYPE)],
            *[
                [(tarfile.REGTYPE, data, None)]
                for data in (b"", b"{", b'{"x":1,"x":2}', b'{"x":NaN}')
            ],
        ]
        for i, entries in enumerate(cases):
            with self.subTest(i=i):
                rc, calls, _ = self._archive_main(entries)
                self.assertEqual((1, 0), (rc, calls))
        rc, calls, _ = self._archive_main([report], truncate=True)
        self.assertEqual((1, 0), (rc, calls))
        # A well-formed but semantically incomplete report reaches the unchanged oracle and fails.
        incomplete = ordinary_fixture()
        incomplete.pop("order")
        rc, calls, _ = self._archive_main(
            [(tarfile.REGTYPE, json.dumps(incomplete).encode(), None)], pixel=True
        )
        self.assertEqual((1, 1), (rc, calls))
