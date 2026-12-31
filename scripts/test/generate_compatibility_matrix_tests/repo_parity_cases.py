from __future__ import annotations

from generate_compatibility_matrix_tests.common import (
    GEN,
    ROOT,
    json,
    unittest,
)


class RepoAliasParityTest(unittest.TestCase):
    def _plugin_dirs(self) -> set[str]:
        return {
            descriptor.parents[5].name
            for descriptor in (ROOT / "plugins").glob(f"*/{GEN.PLUGIN_DESCRIPTOR.as_posix()}")
        }

    def _catalog_tasks(self) -> dict[str, dict]:
        catalog = json.loads(
            (ROOT / "scripts/preview/host-validation-tasks.json").read_text(encoding="utf-8")
        )
        return catalog["tasks"]

    def test_every_plugin_tagged_task_is_aliased_to_its_plugin(self) -> None:
        plugin_dirs = self._plugin_dirs()
        tasks = self._catalog_tasks()
        for task_id, entry in sorted(tasks.items()):
            plugin = entry.get("plugin")
            if plugin is None:
                continue
            with self.subTest(task=task_id):
                self.assertIn(
                    plugin,
                    plugin_dirs,
                    f"task {task_id!r} references unknown plugin {plugin!r}",
                )
                self.assertIn(
                    task_id,
                    GEN.TASK_PLUGIN_ALIASES,
                    f"task {task_id!r} is missing from TASK_PLUGIN_ALIASES",
                )
                self.assertEqual(
                    plugin,
                    GEN.TASK_PLUGIN_ALIASES[task_id],
                    f"TASK_PLUGIN_ALIASES[{task_id!r}] disagrees with catalog plugin {plugin!r}",
                )

    def test_every_first_party_plugin_has_alias_and_runnable_task(self) -> None:
        plugin_dirs = self._plugin_dirs()
        tasks = self._catalog_tasks()
        aliased_plugins = set(GEN.TASK_PLUGIN_ALIASES.values())
        runnable_plugins = {
            entry["plugin"]
            for entry in tasks.values()
            if entry.get("plugin") and entry.get("runnable", True)
        }
        missing_aliases = sorted(plugin_dirs - aliased_plugins)
        missing_tasks = sorted(plugin_dirs - runnable_plugins)
        self.assertEqual([], missing_aliases)
        self.assertEqual([], missing_tasks)

    def test_all_alias_targets_exist_as_first_party_plugins(self) -> None:
        plugin_dirs = self._plugin_dirs()
        for task_id, plugin in sorted(GEN.TASK_PLUGIN_ALIASES.items()):
            if task_id == "toy":
                continue
            with self.subTest(task=task_id):
                self.assertIn(
                    plugin,
                    plugin_dirs,
                    f"TASK_PLUGIN_ALIASES[{task_id!r}] points to unknown plugin {plugin!r}",
                )


class RepoSdkBoundaryCapabilitiesTest(unittest.TestCase):
    def _known_verification_capabilities(self) -> set[str]:
        known: set[str] = set()
        for path in sorted((ROOT / "compatibility/cubism/verification-src").glob("*.json")):
            doc = json.loads(path.read_text(encoding="utf-8"))
            base = doc.get("base") or {}
            known.update(base.get("capabilityIds", []))
            for version_entry in (doc.get("versions") or {}).values():
                if isinstance(version_entry, dict):
                    known.update(version_entry.get("capabilityIds", []))
                    known.update(version_entry.get("addCapabilityIds", []))
        return known

    def test_repo_contract_exists_and_loads_all_three_sections(self) -> None:
        contract_path = ROOT / GEN.SDK_BOUNDARY_CAPABILITIES
        self.assertTrue(contract_path.is_file(), f"Missing shared contract: {contract_path}")

        required = GEN.load_required_capabilities(ROOT)
        methods = GEN.load_method_capabilities(ROOT)
        texture = GEN.load_texture_write_capabilities(ROOT)

        self.assertEqual(17, len(required))
        self.assertEqual(14, len(methods))
        self.assertEqual("dev.turboism.sdk.cubism.model.ModelTextures", texture["owner"])
        self.assertEqual("cubism.editor-model.texture.write", texture["capability"])
        self.assertEqual(7, len(texture["methods"]))

        empty_overrides = [(m["owner"], m["method"]) for m in methods if not m["capabilities"]]
        self.assertIn(
            ("dev.turboism.sdk.cubism.command.EditorCommandService", "isAvailable"),
            empty_overrides,
        )

        known_caps = self._known_verification_capabilities()
        self.assertTrue(known_caps, "Expected verification-src capability catalog to be non-empty")
        referenced: set[str] = set()
        for caps in required.values():
            self.assertTrue(caps)
            referenced.update(caps)
        for entry in methods:
            referenced.update(entry["capabilities"])
        referenced.add(texture["capability"])

        unknown = sorted(referenced - known_caps)
        self.assertEqual([], unknown, f"Shared contract references unknown capabilities: {unknown}")
