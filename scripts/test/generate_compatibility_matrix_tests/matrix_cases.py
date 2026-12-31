from __future__ import annotations

from generate_compatibility_matrix_tests.common import (
    GEN,
    PLUGIN_DESCRIPTOR,
    Path,
    README_EN,
    VERSIONS,
    _verification_record,
    _write,
    build_tree,
    json,
    tempfile,
    textwrap,
    unittest,
)


class MatrixTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        build_tree(self.root)
        self.matrix = GEN.build_matrix(self.root)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def plugin(self, directory: str = "toy") -> dict:
        return next(p for p in self.matrix["plugins"] if p["directory"] == directory)

    def test_reviewed_versions(self) -> None:
        self.assertEqual(list(VERSIONS), self.matrix["reviewedVersions"])

    def test_capability_verified_and_admitted(self) -> None:
        caps = {c["id"]: c for c in self.matrix["capabilities"]}
        self.assertEqual(list(VERSIONS), caps["cubism.clipmask.read"]["admitted"])
        # Verified on all three but the selector contract narrows admission.
        self.assertEqual(["5.0.00", "5.2.00"], caps["cubism.mesh-tool.session"]["admitted"])
        self.assertEqual(["5.2.00"], caps["cubism.editor-model.write"]["admitted"])

    def test_commands_only_subset_listed(self) -> None:
        names = {c["name"]: c["versions"] for c in self.matrix["commands"]}
        self.assertNotIn("EVERYWHERE", names)
        self.assertEqual(["5.2.00"], names["LATE_ONLY"])
        self.assertEqual([], names["DEAD"])

    def test_sdk_constraints(self) -> None:
        parsed_entries, _ = GEN.parse_sdk_annotations(self.root, list(VERSIONS))
        parsed_by_api = {e["api"]: e["versions"] for e in parsed_entries}
        self.assertEqual(
            list(VERSIONS),
            parsed_by_api["dev.turboism.sdk.cubism.Svc"],
        )
        apis = {e["api"]: e["versions"] for e in self.matrix["sdkApiConstraints"]}
        self.assertEqual(
            ["5.1.00", "5.2.00"],
            apis["dev.turboism.sdk.cubism.CubismFacade#svc()"],
        )
        self.assertNotIn("dev.turboism.sdk.cubism.CubismFacade#reads()", apis)
        self.assertNotIn("dev.turboism.sdk.cubism.Svc", apis)

    def test_parse_sdk_annotations_handles_parameterized_records_and_intermediate_annotations(
        self,
    ) -> None:
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/TopRecord.java",
            textwrap.dedent(
                """
                package dev.turboism.sdk.cubism;
                import dev.turboism.sdk.CubismEditor;
                @CubismEditor(from = "5.1.00")
                public record TopRecord(String id) {
                    @CubismEditor(from = "5.1.00")
                    public enum Status { OK }

                    @CubismEditor(from = "5.2.00")
                    @Override
                    public String id() {
                        return id;
                    }
                }
                """
            ),
        )
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/LifecycleEvent.java",
            textwrap.dedent(
                """
                package dev.turboism.sdk.cubism;
                import dev.turboism.sdk.CubismEditor;
                @CubismEditor(from = "5.0.00")
                public sealed interface LifecycleEvent {
                    @CubismEditor(from = "5.0.00")
                    record Descriptor(String name) {}

                    @CubismEditor(from = "5.2.00")
                    record After(Descriptor descriptor) implements LifecycleEvent {}
                }
                """
            ),
        )
        _write(
            self.root,
            "sdk/src/main/java/dev/turboism/sdk/cubism/Callback.java",
            textwrap.dedent(
                """
                package dev.turboism.sdk.cubism;
                import dev.turboism.sdk.CubismEditor;
                @CubismEditor(from = "5.1.00")
                @FunctionalInterface
                public interface Callback {
                    void run();
                }
                """
            ),
        )

        entries, _ = GEN.parse_sdk_annotations(self.root, list(VERSIONS))
        by_api = {e["api"]: e for e in entries}

        self.assertIn("dev.turboism.sdk.cubism.TopRecord", by_api)
        self.assertEqual("type", by_api["dev.turboism.sdk.cubism.TopRecord"]["kind"])
        self.assertEqual(
            ["5.1.00", "5.2.00"], by_api["dev.turboism.sdk.cubism.TopRecord"]["versions"]
        )
        self.assertNotIn("dev.turboism.sdk.cubism.TopRecord#TopRecord()", by_api)

        self.assertIn("dev.turboism.sdk.cubism.TopRecord.Status", by_api)
        self.assertEqual("type", by_api["dev.turboism.sdk.cubism.TopRecord.Status"]["kind"])

        self.assertIn("dev.turboism.sdk.cubism.TopRecord#id()", by_api)
        self.assertEqual("method", by_api["dev.turboism.sdk.cubism.TopRecord#id()"]["kind"])
        self.assertEqual(["5.2.00"], by_api["dev.turboism.sdk.cubism.TopRecord#id()"]["versions"])

        self.assertIn("dev.turboism.sdk.cubism.LifecycleEvent.Descriptor", by_api)
        self.assertEqual(
            "type", by_api["dev.turboism.sdk.cubism.LifecycleEvent.Descriptor"]["kind"]
        )
        self.assertNotIn("dev.turboism.sdk.cubism.LifecycleEvent#Descriptor()", by_api)

        self.assertIn("dev.turboism.sdk.cubism.LifecycleEvent.After", by_api)
        self.assertEqual("type", by_api["dev.turboism.sdk.cubism.LifecycleEvent.After"]["kind"])
        self.assertEqual(
            ["5.2.00"], by_api["dev.turboism.sdk.cubism.LifecycleEvent.After"]["versions"]
        )

        self.assertIn("dev.turboism.sdk.cubism.Callback", by_api)
        self.assertEqual("type", by_api["dev.turboism.sdk.cubism.Callback"]["kind"])
        self.assertEqual(
            ["5.1.00", "5.2.00"], by_api["dev.turboism.sdk.cubism.Callback"]["versions"]
        )

    def test_plugin_supported_and_deltas(self) -> None:
        plugin = self.plugin()
        self.assertEqual(list(VERSIONS), plugin["supportedVersions"])
        self.assertEqual(["5.2.00"], plugin["fullFeatureVersions"])
        notes = {n["key"]: n["versions"] for n in plugin["partialFeatures"]}
        self.assertEqual(["5.0.00", "5.2.00"], notes["cubism.mesh.custom-tools"])
        # The referenced SDK accessor narrows svc() to 5.1.00+.
        self.assertEqual(
            ["5.1.00", "5.2.00"],
            notes["dev.turboism.sdk.cubism.Svc"],
        )

    def test_full_features_never_include_a_missing_feature(self) -> None:
        for plugin in self.matrix["plugins"]:
            for note in plugin["partialFeatures"]:
                self.assertFalse(set(plugin["fullFeatureVersions"]) & set(note["missingOn"]))

    def test_parameter_interception_requires_every_verified_hook_selector(self) -> None:
        descriptor = json.loads(PLUGIN_DESCRIPTOR)
        descriptor["capabilities"] = ["cubism.model.intercept"]
        _write(self.root, f"plugins/toy/{GEN.PLUGIN_DESCRIPTOR}", json.dumps(descriptor))
        path = self.root / "build/generated/verification/cubism-5.2.00-extra.json"
        record = json.loads(path.read_text())
        aliases = GEN.DECLARED_CAPABILITY_ALIASES["cubism.model.intercept"]["selectors"]
        record["selectors"] = [{"alias": alias, "status": "VERIFIED_STATIC"} for alias in aliases]
        path.write_text(json.dumps(record))
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        self.assertEqual(["5.2.00"], plugin["supportedVersions"])
        self.assertEqual([], plugin["unmappedCapabilities"])

        for alias in aliases:
            with self.subTest(missing=alias):
                incomplete = dict(
                    record, selectors=[s for s in record["selectors"] if s["alias"] != alias]
                )
                path.write_text(json.dumps(incomplete))
                plugin = GEN.build_matrix(self.root)["plugins"][0]
                self.assertEqual([], plugin["supportedVersions"])
                self.assertEqual([], plugin["fullFeatureVersions"])
        unverified = dict(
            record, selectors=[dict(s, status="UNVERIFIED") for s in record["selectors"]]
        )
        path.write_text(json.dumps(unverified))
        self.assertEqual([], GEN.build_matrix(self.root)["plugins"][0]["fullFeatureVersions"])

    def test_model_observation_does_not_drop_missing_project_dependency(self) -> None:
        descriptor = json.loads(PLUGIN_DESCRIPTOR)
        descriptor["capabilities"] = ["cubism.model.observe"]
        _write(self.root, f"plugins/toy/{GEN.PLUGIN_DESCRIPTOR}", json.dumps(descriptor))
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        self.assertEqual([], plugin["supportedVersions"])
        self.assertEqual([], plugin["fullFeatureVersions"])
        self.assertEqual([], plugin["unmappedCapabilities"])
        _write(
            self.root,
            "build/generated/verification/cubism-5.2.00-project-workspace.json",
            _verification_record("5.2.00", "project-workspace", ["cubism.project.read"]),
        )
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        self.assertEqual(["5.2.00"], plugin["supportedVersions"])

    def test_readme_names_exact_reviewed_and_full_feature_versions(self) -> None:
        block = GEN.readme_block(self.plugin(), "zh", list(VERSIONS))
        self.assertIn("5.0.00, 5.1.00, 5.2.00", block)
        self.assertIn("完整功能", block)
        self.assertIn("5.2.00", block)

    def test_readme_does_not_bridge_unreviewed_patch_gaps(self) -> None:
        plugin = dict(
            self.plugin(),
            supportedVersions=["5.0.00", "5.0.02"],
            fullFeatureVersions=["5.0.00", "5.0.02"],
            partialFeatures=[],
        )
        block = GEN.readme_block(plugin, "en", ["5.0.00", "5.0.02"])
        self.assertIn("5.0.00, 5.0.02", block)
        self.assertNotIn("5.0.00–5.0.02", block)

    def test_campaign_normalizes_codes_and_statuses(self) -> None:
        tasks = self.matrix["hostValidation"]["toy"]
        self.assertEqual("PASS", tasks["5.0.00"]["validationStatus"])
        self.assertEqual("FAIL", tasks["5.1.00"]["validationStatus"])
        self.assertNotIn("5.2.00", tasks)  # cancelled jobs are not terminal
        host = self.plugin()["hostValidation"]["toy"]
        self.assertIn("5.1.00", host)

    def test_missing_nature_classification(self) -> None:
        plugin = self.plugin()
        notes = {n["key"]: n for n in plugin["partialFeatures"]}
        nature = notes["cubism.mesh.custom-tools"]["missingNature"]
        # 5.1.00 is an interior hole (admitted on 5.0.00 and 5.2.00); the
        # java-set exception whose site equals the admitted set marks it as
        # pending adaptation.
        self.assertEqual("pending", nature["5.1.00"])

    def test_gap_classification_never_assumes_boundary(self) -> None:
        nature = GEN.classify_gap({"5.0.00", "5.1.00"}, {"5.2.00"}, [], narrowed=False)
        # Missing versions are never asserted to be boundaries without
        # evidence — a leading prefix stays unconfirmed.
        self.assertEqual({"5.0.00": "unknown", "5.1.00": "unknown"}, nature)
        narrowed = GEN.classify_gap({"5.0.00", "5.1.00"}, {"5.2.00"}, [], narrowed=True)
        # A contract/pin-narrowed capability marks missing versions as
        # adaptation-pending, including the leading prefix.
        self.assertEqual({"5.0.00": "pending", "5.1.00": "pending"}, narrowed)
        bounded = GEN.classify_gap(
            {"5.0.00", "5.1.00"},
            {"5.2.00"},
            [],
            key="feat",
            boundaries={"feat": {"5.0.00"}},
        )
        self.assertEqual("boundary", bounded["5.0.00"])
        self.assertEqual("unknown", bounded["5.1.00"])

    def test_triage_bucketing_hides_noise_on_user_page(self) -> None:
        plugin = self.plugin()
        user_cell = GEN._host_cell(
            plugin["hostValidation"],
            self.matrix["reviewedVersions"],
            "en",
            user=True,
        )
        dev_cell = GEN._host_cell(
            plugin["hostValidation"],
            self.matrix["reviewedVersions"],
            "en",
            user=False,
        )
        self.assertIn("host-verified 5.0.00", user_cell)
        # The untriaged FAIL on 5.1.00 is pending noise: hidden on the user
        # page, shown as unconfirmed to developers.
        self.assertNotIn("5.1.00", user_cell)
        self.assertIn("5.1.00", dev_cell)

    def test_official_timeline_in_docs(self) -> None:
        en = GEN.render_capabilities_doc(self.matrix, "en")
        zh = GEN.render_capabilities_doc(self.matrix, "zh")
        self.assertIn("Official introduction", en)
        self.assertIn("官方引入版本", zh)
        self.assertIn("[5.2.00](https://example.com/late)", en)
        self.assertIn("Confirmed version boundaries", en)
        self.assertIn("已确认版本边界", zh)

        # User page delta with official boundary note
        note = {
            "key": "dev.turboism.sdk.cubism.model.AlphaComposition",
            "versions": ["5.2.00"],
            "missingOn": ["5.0.00", "5.1.00"],
            "missingNature": {"5.0.00": "boundary", "5.1.00": "boundary"},
            "officialSource": {
                "version": "5.2.00",
                "url": "https://example.com/alpha",
                "nameZh": "混合模式",
                "nameEn": "blend modes",
            },
        }
        text_zh = GEN._feature_text(note, "zh", list(VERSIONS), user=True)
        self.assertIn("[Cubism 5.2.00 新增混合模式](https://example.com/alpha)", text_zh)
        text_en = GEN._feature_text(note, "en", list(VERSIONS), user=True)
        self.assertIn("[Cubism 5.2.00 added blend modes](https://example.com/alpha)", text_en)

    def test_rendered_docs(self) -> None:
        zh = GEN.render_plugins_doc(self.matrix, "zh")
        self.assertIn("`toy`", zh)
        self.assertIn("全部审核版本", zh)
        en = GEN.render_capabilities_doc(self.matrix, "en")
        self.assertIn("LATE_ONLY", en)
        self.assertIn("cubism.mesh-tool.session", en)

    def test_plugin_cubism_versions_sidecar(self) -> None:
        outputs = GEN.render_all(self.root)
        rel = "plugins/toy/src/main/resources/META-INF/turboism/cubism-versions.json"
        document = json.loads(outputs[rel])
        self.assertEqual("turboism.plugin-cubism-versions/v1", document["format"])
        self.assertEqual("dev.turboism.plugin.toy", document["plugin"])
        self.assertEqual(list(VERSIONS), document["supportedVersions"])
        self.assertEqual(["5.2.00"], document["fullFeatureVersions"])

    def test_readme_block_idempotent(self) -> None:
        plugin = self.plugin()
        once = GEN.update_readme(README_EN, plugin, "README.md", self.matrix["reviewedVersions"])
        self.assertIn(GEN.BLOCK_BEGIN, once)
        self.assertIn(GEN.BLOCK_END, once)
        twice = GEN.update_readme(once, plugin, "README.md", self.matrix["reviewedVersions"])
        self.assertEqual(once, twice)
        # The capability-section body is preserved verbatim.
        self.assertIn("- Turboism API: `[0.67.0,1.0.0)`.", once)
        self.assertIn("## Install and enable", once)

    def test_generate_then_check(self) -> None:
        self.assertEqual(0, GEN.main(["--root", str(self.root)]))
        self.assertEqual(0, GEN.main(["--root", str(self.root), "--check"]))
        (self.root / "compatibility/cubism/plugins.md").write_text("stale")
        self.assertEqual(1, GEN.main(["--root", str(self.root), "--check"]))

    def test_matrix_is_a_generated_build_product(self) -> None:
        self.assertEqual(
            "build/generated/compatibility/cubism/compatibility-matrix.json",
            GEN.MATRIX_JSON.as_posix(),
        )
        self.assertTrue(GEN.is_generated_output(GEN.MATRIX_JSON.as_posix()))
        self.assertFalse(GEN.is_generated_output("compatibility/cubism/plugins.md"))
        self.assertEqual(0, GEN.main(["--root", str(self.root)]))
        self.assertFalse((self.root / "compatibility/cubism/compatibility-matrix.json").exists())
        generated = self.root / GEN.MATRIX_JSON
        document = json.loads(generated.read_text(encoding="utf-8"))
        self.assertEqual("turboism.compatibility-matrix/v1", document["format"])
        self.assertEqual(list(VERSIONS), document["reviewedVersions"])

    def test_check_ignores_the_generated_matrix(self) -> None:
        self.assertEqual(0, GEN.main(["--root", str(self.root)]))
        generated = self.root / GEN.MATRIX_JSON
        # A clean checkout only carries the tracked outputs: a missing build
        # product is not staleness, it is simply not generated here.
        generated.unlink()
        self.assertEqual(0, GEN.main(["--root", str(self.root), "--check"]))
        # The build product is not a committed contract either; its content is
        # pinned by determinism and by the consumers that read the projection.
        generated.parent.mkdir(parents=True, exist_ok=True)
        generated.write_text("{}\n", encoding="utf-8")
        self.assertEqual(0, GEN.main(["--root", str(self.root), "--check"]))

    def _tree_bytes(self) -> dict[str, bytes]:
        return {
            path.relative_to(self.root).as_posix(): path.read_bytes()
            for path in sorted(self.root.rglob("*"))
            if path.is_file()
        }

    def test_generated_only_never_rewrites_committed_outputs(self) -> None:
        self.assertEqual(0, GEN.main(["--root", str(self.root)]))
        generated = self.root / GEN.MATRIX_JSON
        readme = "plugins/toy/README.md"
        committed = self._tree_bytes()
        committed.pop(GEN.MATRIX_JSON.as_posix())

        # A drifted committed output fails the one render instead of being
        # regenerated on the way to being checked.
        (self.root / readme).write_text("stale", encoding="utf-8")
        drifted = (self.root / readme).read_bytes()
        generated.unlink()
        self.assertEqual(
            1,
            GEN.main(["--root", str(self.root), "--check", "--generated-only"]),
        )
        self.assertEqual(drifted, (self.root / readme).read_bytes())
        self.assertFalse(generated.exists())

        # The clean run materializes the build product without touching a single
        # committed file.
        (self.root / readme).write_bytes(committed[readme])
        before = self._tree_bytes()
        self.assertEqual(
            0,
            GEN.main(["--root", str(self.root), "--check", "--generated-only"]),
        )
        first = generated.read_bytes()
        after = self._tree_bytes()
        after.pop(GEN.MATRIX_JSON.as_posix())
        self.assertEqual(before, after)

        # Materialization is deterministic: a second run is byte-identical.
        self.assertEqual(
            0,
            GEN.main(["--root", str(self.root), "--check", "--generated-only"]),
        )
        self.assertEqual(first, generated.read_bytes())

    def test_boundary_contract_missing_or_empty_fails_fast(self) -> None:
        contract_path = self.root / GEN.SDK_BOUNDARY_CAPABILITIES
        contract_path.unlink()
        with self.assertRaises(FileNotFoundError):
            GEN.load_required_capabilities(self.root)
        with self.assertRaises(FileNotFoundError):
            GEN.build_matrix(self.root)

        contract_path.write_text(
            json.dumps(
                {
                    "format": "turboism.sdk-boundary-capabilities/v1",
                    "schemaVersion": 1,
                    "requiredCapabilities": {},
                    "methodCapabilities": [],
                    "textureWrite": {
                        "owner": "dev.turboism.sdk.cubism.model.ModelTextures",
                        "capability": "cubism.editor-model.texture.write",
                        "methods": [],
                    },
                }
            ),
            encoding="utf-8",
        )
        with self.assertRaises(ValueError):
            GEN.load_sdk_boundary_capabilities(self.root)

    def test_interface_capability_narrowing_from_shared_contract(self) -> None:
        _write(
            self.root,
            "plugins/toy/src/main/java/dev/turboism/plugin/toy/ToyPlugin.java",
            textwrap.dedent(
                """
                package dev.turboism.plugin.toy;
                import dev.turboism.sdk.cubism.write.WriteService;
                public final class ToyPlugin {
                    void run(WriteService writer) {
                        writer.apply();
                    }
                }
                """
            ),
        )
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        notes = {n["key"]: n for n in plugin["partialFeatures"]}
        self.assertIn("dev.turboism.sdk.cubism.write.WriteService", notes)
        note = notes["dev.turboism.sdk.cubism.write.WriteService"]
        self.assertEqual(["5.2.00"], note["versions"])
        self.assertEqual([GEN.SDK_BOUNDARY_CAPABILITIES.as_posix()], note["sourceFiles"])
        self.assertEqual(["cubism.editor-model.write"], note["capabilities"])

    def test_method_override_and_empty_allowlist_override(self) -> None:
        # top-menu is admitted only on 5.1.00 and 5.2.00; file-commands only on 5.2.00.
        for version in ("5.1.00", "5.2.00"):
            _write(
                self.root,
                f"build/generated/verification/cubism-{version}-ui-menu.json",
                _verification_record(version, "ui-menu", ["cubism.editor-ui.top-menu"]),
            )
        _write(
            self.root,
            "build/generated/verification/cubism-5.2.00-file-cmd.json",
            _verification_record("5.2.00", "file-cmd", ["cubism.editor-ui.file-commands"]),
        )

        # Calling only isAvailable() is explicitly allowlisted (empty capabilities) and must not narrow.
        _write(
            self.root,
            "plugins/toy/src/main/java/dev/turboism/plugin/toy/ToyPlugin.java",
            textwrap.dedent(
                """
                package dev.turboism.plugin.toy;
                import dev.turboism.sdk.cubism.command.EditorCommandService;
                public final class ToyPlugin {
                    boolean check(EditorCommandService commands) {
                        return commands.isAvailable();
                    }
                }
                """
            ),
        )
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        notes = {n["key"]: n for n in plugin["partialFeatures"]}
        self.assertNotIn("dev.turboism.sdk.cubism.command.EditorCommandService", notes)
        self.assertNotIn(
            "dev.turboism.sdk.cubism.command.EditorCommandService#isAvailable()", notes
        )

        # Calling a non-overridden method alongside isAvailable() applies the interface capability.
        _write(
            self.root,
            "plugins/toy/src/main/java/dev/turboism/plugin/toy/ToyPlugin.java",
            textwrap.dedent(
                """
                package dev.turboism.plugin.toy;
                import dev.turboism.sdk.cubism.command.EditorCommandService;
                public final class ToyPlugin {
                    void run(EditorCommandService commands) {
                        if (commands.isAvailable()) {
                            commands.available();
                        }
                    }
                }
                """
            ),
        )
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        notes = {n["key"]: n for n in plugin["partialFeatures"]}
        self.assertIn("dev.turboism.sdk.cubism.command.EditorCommandService", notes)
        self.assertEqual(
            ["5.1.00", "5.2.00"],
            notes["dev.turboism.sdk.cubism.command.EditorCommandService"]["versions"],
        )

        # Calling execute(EditorFileCommandRequest) applies the method-level file-commands override.
        _write(
            self.root,
            "plugins/toy/src/main/java/dev/turboism/plugin/toy/ToyPlugin.java",
            textwrap.dedent(
                """
                package dev.turboism.plugin.toy;
                import dev.turboism.sdk.cubism.command.EditorCommandService;
                import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
                public final class ToyPlugin {
                    void run(EditorCommandService commands, EditorFileCommandRequest request) {
                        commands.execute(request);
                    }
                }
                """
            ),
        )
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        notes = {n["key"]: n for n in plugin["partialFeatures"]}
        self.assertIn("dev.turboism.sdk.cubism.command.EditorCommandService#execute()", notes)
        execute_note = notes["dev.turboism.sdk.cubism.command.EditorCommandService#execute()"]
        self.assertEqual(["5.2.00"], execute_note["versions"])
        self.assertEqual([GEN.SDK_BOUNDARY_CAPABILITIES.as_posix()], execute_note["sourceFiles"])
        self.assertEqual(["cubism.editor-ui.file-commands"], execute_note["capabilities"])

    def test_texture_write_constraint_narrowing(self) -> None:
        for version in VERSIONS:
            _write(
                self.root,
                f"build/generated/verification/cubism-{version}-tex-read.json",
                _verification_record(version, "tex-read", ["cubism.editor-model.texture.read"]),
            )
        _write(
            self.root,
            "build/generated/verification/cubism-5.2.00-tex-write.json",
            _verification_record("5.2.00", "tex-write", ["cubism.editor-model.texture.write"]),
        )

        # Read-only ModelTextures usage must not trigger texture.write narrowing.
        _write(
            self.root,
            "plugins/toy/src/main/java/dev/turboism/plugin/toy/ToyPlugin.java",
            textwrap.dedent(
                """
                package dev.turboism.plugin.toy;
                import dev.turboism.sdk.cubism.model.ModelTextures;
                public final class ToyPlugin {
                    void inspect(ModelTextures textures) {
                        textures.textureAtlases();
                    }
                }
                """
            ),
        )
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        notes = {n["key"]: n for n in plugin["partialFeatures"]}
        self.assertNotIn("dev.turboism.sdk.cubism.model.ModelTextures#addTextureAtlas()", notes)

        # Calling a texture-write method narrows via cubism.editor-model.texture.write.
        _write(
            self.root,
            "plugins/toy/src/main/java/dev/turboism/plugin/toy/ToyPlugin.java",
            textwrap.dedent(
                """
                package dev.turboism.plugin.toy;
                import dev.turboism.sdk.cubism.model.ModelTextures;
                public final class ToyPlugin {
                    void mutate(ModelTextures textures) {
                        textures.addTextureAtlas("atlas", 1024, 1024);
                    }
                }
                """
            ),
        )
        plugin = GEN.build_matrix(self.root)["plugins"][0]
        notes = {n["key"]: n for n in plugin["partialFeatures"]}
        self.assertIn("dev.turboism.sdk.cubism.model.ModelTextures#addTextureAtlas()", notes)
        tex_note = notes["dev.turboism.sdk.cubism.model.ModelTextures#addTextureAtlas()"]
        self.assertEqual(["5.2.00"], tex_note["versions"])
        self.assertEqual([GEN.SDK_BOUNDARY_CAPABILITIES.as_posix()], tex_note["sourceFiles"])
        self.assertEqual(["cubism.editor-model.texture.write"], tex_note["capabilities"])
