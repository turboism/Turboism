from __future__ import annotations

from model_import_3d_persistence_tests.common import (
    CMO3,
    copy,
    hashlib,
    load,
    px,
    reopen_report,
    save_report,
    unittest,
)


class PersistenceSaveTest(unittest.TestCase):
    def setUp(self):
        self.verify = load("verify-pixel-sampling")
        self.report, self.frames = save_report(CMO3)

    def accept(self):
        self.assertTrue(
            self.verify.verify_persistence_save(
                self.report,
                CMO3,
                self.frames["post-save-p0"],
                {k: v for k, v in self.frames.items() if k != "post-save-p0"},
            )
        )

    def reject(self, mutate=None, cmo3=CMO3, post=None):
        r = copy.deepcopy(self.report)
        if mutate:
            mutate(r)
        post = self.frames["post-save-p0"] if post is None else post
        blobs = {k: v for k, v in self.frames.items() if k != "post-save-p0"}
        with self.assertRaises((ValueError, KeyError, TypeError, IndexError)):
            self.verify.verify_persistence_save(r, cmo3, post, blobs)

    def test_positive_save_section_passes(self):
        self.accept()

    def test_cmo3_sha_mismatch_rejected(self):
        self.reject(cmo3=CMO3 + b"x")

    def test_save_check_missing_rejected(self):
        self.reject(mutate=lambda r: r["persistenceSave"]["checks"].pop())

    def test_save_command_not_executed_rejected(self):
        def m(r):
            r["persistenceSave"]["commandStatus"] = "FAILED"

        self.reject(mutate=m)

    def test_manifest_mutation_across_save_rejected(self):
        def m(r):
            r["persistenceSave"]["manifestAfter"]["sourceUvs"][0] = [1.0, 1.0]

        self.reject(mutate=m)

    def test_saved_manifest_differs_from_bound_frame_rejected(self):
        def m(r):
            r["persistenceSave"]["manifestBefore"]["textureInput"]["modelImageId"] = "other"
            r["persistenceSave"]["manifestAfter"]["textureInput"]["modelImageId"] = "other"

        self.reject(mutate=m)

    def test_wrong_canvas_rejected(self):
        def m(r):
            for key in ("manifestBefore", "manifestAfter"):
                r["persistenceSave"][key]["canvas"]["width"] = 1000.0

        self.reject(mutate=m)

    def test_wrong_artifact_path_rejected(self):
        def m(r):
            r["persistenceSave"]["artifact"] = "persistence/other.cmo3"

        self.reject(mutate=m)

    def test_oversized_cmo3_rejected(self):
        def m(r):
            r["persistenceSave"]["artifactBytes"] = 33 * 1024 * 1024

        self.reject(mutate=m)

    def test_artifact_bytes_not_actual_rejected(self):
        # Controller counterexample: claimed count must equal the archive length.
        def m(r):
            r["persistenceSave"]["artifactBytes"] = 1

        self.reject(mutate=m)

    def test_swapped_cell_forms_rejected(self):
        # Tuple→form swap with identical PNGs must still fail.
        def m(r):
            for key in ("manifestBefore", "manifestAfter"):
                cells = r["persistenceSave"][key]["cells"]
                cells[0]["formGuid"], cells[1]["formGuid"] = (
                    cells[1]["formGuid"],
                    cells[0]["formGuid"],
                )

        self.reject(mutate=m)

    def test_default_keyform_flag_swapped_rejected(self):
        def m(r):
            for key in ("manifestBefore", "manifestAfter"):
                r["persistenceSave"][key]["cells"][0]["defaultKeyform"] = True

        self.reject(mutate=m)

    def test_default_form_not_default_cell_rejected(self):
        def m(r):
            for key in ("manifestBefore", "manifestAfter"):
                r["persistenceSave"][key]["defaultForm"]["formGuid"] = "form-neg"

        self.reject(mutate=m)

    def test_fabricated_material_digest_rejected(self):
        def m(r):
            for key in ("manifestBefore", "manifestAfter"):
                r["persistenceSave"][key]["expectedMaterialSha256"] = "0" * 64

        self.reject(mutate=m)

    def test_observed_material_fabricated_rejected(self):
        def m(r):
            for key in ("manifestBefore", "manifestAfter"):
                r["persistenceSave"][key]["observedMaterialSha256"] = "a" * 64

        self.reject(mutate=m)

    def test_missing_post_save_frame_rejected(self):
        def m(r):
            r["persistenceSave"].pop("postSaveFrame")

        self.reject(mutate=m)

    def test_post_save_pixels_differ_rejected(self):
        mat = px.material()
        self.reject(post=px.png(px.OUT, px.OUT, px.frame(mat, 80)))

    def test_post_save_wrong_pose_rejected(self):
        def m(r):
            r["persistenceSave"]["postSaveFrame"]["pose"] = "bound-p0"

        self.reject(mutate=m)


class PersistenceReopenTest(unittest.TestCase):
    def setUp(self):
        self.verify = load("verify-pixel-sampling")
        self.frames = {p: px.blobs()[p] for p in ("bound-p0", "bound-p1", "bound-m1")}
        self.report = reopen_report(self.frames)

    def accept(self):
        self.assertTrue(self.verify.verify_persistence_reopen(self.report, self.frames))

    def reject(self, mutate=None, mutate_frames=None):
        r = copy.deepcopy(self.report)
        f = dict(self.frames)
        if mutate:
            mutate(r)
        if mutate_frames:
            mutate_frames(f)
        with self.assertRaises((ValueError, KeyError, TypeError, IndexError)):
            self.verify.verify_persistence_reopen(r, f)

    def test_positive_reopen_passes(self):
        self.accept()

    def test_wrong_mode_rejected(self):
        self.reject(mutate=lambda r: r.update(mi3dMode="normal"))

    def test_missing_reopen_pose_rejected(self):
        self.reject(mutate_frames=lambda f: f.pop("bound-m1"))

    def test_reopen_canvas_not_persisted_rejected(self):
        def m(r):
            r["persistenceReopen"]["reopenedCanvas"]["width"] = 1000.0

        self.reject(mutate=m)

    def test_persistent_mesh_id_drift_rejected(self):
        def m(r):
            r["persistenceReopen"]["manifest"]["meshId"] = "artmesh-other"

        self.reject(mutate=m)

    def test_axis_persistent_guid_drift_rejected(self):
        def m(r):
            r["persistenceReopen"]["manifest"]["axes"][0]["parameterGuid"] = "axis-other"

        self.reject(mutate=m)

    def test_form_position_rewrite_rejected(self):
        def m(r):
            r["persistenceReopen"]["manifest"]["forms"][0]["positions"][0] = [0.0, 0.0]

        self.reject(mutate=m)

    def test_frame_axis_extra_rejected(self):
        def m(r):
            for row in r["persistenceReopen"]["frames"]:
                for key in ("stateBefore", "stateAfter"):
                    row[key]["mesh"]["axes"].append(
                        {"parameterGuid": "extra", "parameterId": "ParamX", "keys": [0.0]}
                    )

        self.reject(mutate=m)

    def test_param_pose_mismatch_rejected(self):
        def m(r):
            row = r["persistenceReopen"]["frames"][1]
            for key in ("stateBefore", "stateAfter"):
                row[key]["parameter"]["value"] = 0.0

        self.reject(mutate=m)

    def test_wrong_pose_png_rejected(self):
        # Re-sign the mutated frame so the rejection reaches the pixel oracle.
        f = dict(self.frames)
        f["bound-p1"] = f["bound-p0"]
        r = reopen_report(f)  # rebuilt rows carry fresh shas
        with self.assertRaises((ValueError, KeyError, TypeError, IndexError)):
            self.verify.verify_persistence_reopen(r, f)

    def test_stale_frame_identity_rejected(self):
        def m(r):
            row = r["persistenceReopen"]["frames"][0]
            row["stateAfter"] = copy.deepcopy(row["stateBefore"])
            row["stateAfter"]["history"]["documentBindingId"] = "other-doc"

        self.reject(mutate=m)

    def test_process_identity_missing_rejected(self):
        def m(r):
            r["persistenceReopen"]["process"] = {"pid": 0, "startEpochMillis": -1}

        self.reject(mutate=m)

    def test_cross_document_frames_rejected(self):
        # Controller counterexample: each frame on a different document/model/
        # manager must fail even though every frame's before==after holds.
        def m(r):
            for index, frame in enumerate(r["persistenceReopen"]["frames"]):
                for key in ("stateBefore", "stateAfter"):
                    state = frame[key]
                    state["model"] = "different-document-" + str(index)
                    state["textureInput"]["modelId"] = state["model"]
                    state["history"]["documentBindingId"] = "different-history-" + str(index)
                    state["history"]["managerBindingId"] = "different-manager-" + str(index)

        self.reject(mutate=m)

    def test_cross_document_single_frame_rejected(self):
        def m(r):
            frame = r["persistenceReopen"]["frames"][1]
            for key in ("stateBefore", "stateAfter"):
                frame[key]["history"]["documentBindingId"] = "doc-other"

        self.reject(mutate=m)

    def test_typed_input_model_drift_rejected(self):
        def m(r):
            frame = r["persistenceReopen"]["frames"][0]
            for key in ("stateBefore", "stateAfter"):
                frame[key]["textureInput"]["modelId"] = "model-other"

        self.reject(mutate=m)

    def test_evaluated_param_mismatch_rejected(self):
        # Evaluated positions must equal the frozen rect for the ACTUAL
        # parameter value — p1 claims +1 but evaluated stays at 0.
        def m(r):
            frame = r["persistenceReopen"]["frames"][1]
            for key in ("stateBefore", "stateAfter"):
                frame[key]["mesh"]["evaluatedPositions"] = copy.deepcopy(px.SOURCE_POSITIONS)

        self.reject(mutate=m)

    def test_reopen_manifest_cell_swap_rejected(self):
        def m(r):
            cells = r["persistenceReopen"]["manifest"]["cells"]
            cells[0]["formGuid"], cells[1]["formGuid"] = (
                cells[1]["formGuid"],
                cells[0]["formGuid"],
            )
            for frame in r["persistenceReopen"]["frames"]:
                for key in ("stateBefore", "stateAfter"):
                    fcells = frame[key]["mesh"]["cells"]
                    fcells[0]["formGuid"], fcells[1]["formGuid"] = (
                        fcells[1]["formGuid"],
                        fcells[0]["formGuid"],
                    )

        self.reject(mutate=m)

    def test_manifest_extra_key_rejected(self):
        def m(r):
            r["persistenceReopen"]["manifest"]["materialSha256"] = "0" * 64

        self.reject(mutate=m)


class PersistencePairTest(unittest.TestCase):
    def setUp(self):
        self.pixel = load("verify-pixel-sampling")
        self.pair = load("verify-persistence-pair")
        self.a_report, self.a_frames = save_report(CMO3)
        self.b_frames = {p: self.a_frames[p] for p in ("bound-p0", "bound-p1", "bound-m1")}
        self.b_report = reopen_report(self.b_frames)
        self.seed_sha = hashlib.sha256(CMO3).hexdigest()

    def accept(self):
        self.assertTrue(
            self.pair.verify_pair(
                self.a_report, CMO3, self.a_frames, self.b_report, self.b_frames, self.seed_sha
            )
        )

    def reject(self, a=None, b=None, cmo3=CMO3, a_frames=None, b_frames=None, seed=None):
        a = copy.deepcopy(self.a_report) if a is None else a
        b = copy.deepcopy(self.b_report) if b is None else b
        af = self.a_frames if a_frames is None else a_frames
        bf = self.b_frames if b_frames is None else b_frames
        seed = self.seed_sha if seed is None else seed
        with self.assertRaises((ValueError, KeyError, TypeError, IndexError)):
            self.pair.verify_pair(a, cmo3, af, b, bf, seed)

    def test_positive_pair_passes(self):
        self.accept()

    def test_post_save_png_missing_rejected(self):
        self.reject(a_frames={k: v for k, v in self.a_frames.items() if k != "post-save-p0"})

    def test_cross_job_cell_swap_rejected(self):
        # The original controller counterexample: swap tuple→form in every
        # manifest and every frame — PNGs untouched, must still fail.
        a, af = save_report(CMO3)
        b_frames = {p: af[p] for p in ("bound-p0", "bound-p1", "bound-m1")}
        b = reopen_report(b_frames)

        def swap(m):
            cells = m["cells"]
            cells[0]["formGuid"], cells[1]["formGuid"] = (
                cells[1]["formGuid"],
                cells[0]["formGuid"],
            )

        for key in ("manifestBefore", "manifestAfter"):
            swap(a["persistenceSave"][key])
        swap(b["persistenceReopen"]["manifest"])
        for report, section in ((a, "pixelSampling"), (b, "persistenceReopen")):
            for frame in report[section]["frames"]:
                for key in ("stateBefore", "stateAfter"):
                    if frame[key]["mesh"] is not None:
                        swap(frame[key]["mesh"])
        with self.assertRaises((ValueError, KeyError, TypeError, IndexError)):
            self.pair.verify_pair(a, CMO3, af, b, b_frames, self.seed_sha)

    def test_same_process_pair_rejected(self):
        # The e2e single-JVM pair must NOT be accepted as a real reopen.
        a = copy.deepcopy(self.a_report)
        b = copy.deepcopy(self.b_report)
        b["persistenceReopen"]["process"] = copy.deepcopy(a["persistenceSave"]["process"])
        self.reject(a=a, b=b)

    def test_same_run_id_rejected(self):
        b = copy.deepcopy(self.b_report)
        b["runId"] = "run-b"
        a = copy.deepcopy(self.a_report)
        a["runId"] = "run-b"
        self.reject(a=a, b=b)

    def test_wrong_seed_sha_rejected(self):
        self.reject(seed=hashlib.sha256(b"other").hexdigest())

    def test_manifest_drift_rejected(self):
        b = copy.deepcopy(self.b_report)
        b["persistenceReopen"]["manifest"]["sourceGuid"] = "source-other"
        self.reject(b=b)

    def test_pixel_drift_rejected(self):
        mat = px.material()
        different = {
            p: px.png(px.OUT, px.OUT, px.frame(mat, 80))
            for p in ("bound-p0", "bound-p1", "bound-m1")
        }
        # Rebuild the report rows so shas match but pixels differ on bound-p0.
        bf = dict(self.b_frames)
        bf["bound-p0"] = different["bound-p0"]
        b = reopen_report(bf)
        with self.assertRaises((ValueError, KeyError, TypeError, IndexError)):
            self.pair.verify_pair(self.a_report, CMO3, self.a_frames, b, bf, self.seed_sha)

    def test_missing_save_artifact_rejected(self):
        with self.assertRaises((ValueError, KeyError, TypeError, IndexError)):
            self.pair.verify_pair(
                self.a_report, b"", self.a_frames, self.b_report, self.b_frames, self.seed_sha
            )
