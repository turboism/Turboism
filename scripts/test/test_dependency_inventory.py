#!/usr/bin/env python3
"""Stdlib runnable suite for scripts/dev/dependency_inventory.py (#70 step 1).

Run:  python3 scripts/test/test_dependency_inventory.py

The inventory is a ratchet: a new module edge or a new `:runtime` package cycle
must fail the gate so that it is reviewed instead of discovered later. These
fixtures pin the failure modes, the import-resolution rule (longest declared
package, not the first one) and byte-for-byte determinism.
"""

import json
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parents[1]
REPO_ROOT = SCRIPTS_DIR.parent
INVENTORY_SCRIPT = SCRIPTS_DIR / "dev" / "dependency_inventory.py"

GRAPH = {
    "format": "turboism-project-graph-v1",
    "modules": {
        ":runtime": {"implementation": [":core-contract", ":sdk"]},
        ":plugins:demo": {"annotationProcessor": [":event-processor"], "compileOnly": [":sdk"]},
    },
}

SOURCES = {
    "dev/turboism/core/Api.java": "package dev.turboism.core;\n\nclass Api {}\n",
    "dev/turboism/core/sub/Impl.java": (
        "package dev.turboism.core.sub;\n\nimport dev.turboism.ui.Panel;\n\nclass Impl {}\n"
    ),
    "dev/turboism/ui/Panel.java": (
        "package dev.turboism.ui;\n\nimport dev.turboism.core.sub.Impl;\n\nclass Panel {}\n"
    ),
}


class InventoryTree:
    """Throwaway repository tree with a deliberately cyclic `:runtime`."""

    def __init__(self, graph=None, sources=None):
        self.root = Path(tempfile.mkdtemp(prefix="dependency-inventory-"))
        (self.root / "scripts" / "dev").mkdir(parents=True)
        shutil.copy2(INVENTORY_SCRIPT, self.root / "scripts" / "dev" / INVENTORY_SCRIPT.name)
        self.script = self.root / "scripts" / "dev" / INVENTORY_SCRIPT.name
        self.sources = self.root / "runtime" / "src" / "main" / "java"
        self.sources.mkdir(parents=True)
        for relative, content in (sources or SOURCES).items():
            target = self.sources / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")
        self.graph = self.root / "build" / "project-graph.json"
        self.graph.parent.mkdir(parents=True, exist_ok=True)
        self.write_graph(graph or GRAPH)
        self.inventory = self.root / "docs" / "architecture" / "dependency-inventory.json"

    def write_graph(self, payload):
        self.graph.write_text(json.dumps(payload), encoding="utf-8")

    def run(self, mode):
        return subprocess.run(
            [sys.executable, str(self.script), mode, "--project-graph", str(self.graph)],
            capture_output=True,
            text=True,
            check=False,
        )

    def write_baseline(self):
        result = self.run("--write")
        assert result.returncode == 0, result.stderr
        return json.loads(self.inventory.read_text(encoding="utf-8"))

    def cleanup(self):
        shutil.rmtree(self.root, ignore_errors=True)


class DependencyInventoryTest(unittest.TestCase):
    def setUp(self):
        self.tree = InventoryTree()
        self.addCleanup(self.tree.cleanup)

    def test_write_records_modules_packages_and_cycles(self):
        inventory = self.tree.write_baseline()
        self.assertEqual(inventory["format"], "turboism-dependency-inventory-v1")
        self.assertEqual(
            inventory["modules"][":plugins:demo"],
            {"annotationProcessor": [":event-processor"], "compileOnly": [":sdk"]},
        )
        self.assertEqual(
            inventory["runtime"]["topPackages"],
            ["dev.turboism.core", "dev.turboism.ui"],
        )
        self.assertEqual(
            inventory["runtime"]["packageCycles"],
            [["dev.turboism.core.sub", "dev.turboism.ui"]],
        )

    def test_write_is_byte_for_byte_deterministic(self):
        self.tree.write_baseline()
        first = self.tree.inventory.read_bytes()
        self.tree.write_baseline()
        self.assertEqual(first, self.tree.inventory.read_bytes())

    def test_intra_package_imports_do_not_create_cycles(self):
        tree = InventoryTree(
            sources={
                "dev/turboism/core/Api.java": "package dev.turboism.core;\n\nclass Api {}\n",
                "dev/turboism/core/sub/Impl.java": (
                    "package dev.turboism.core.sub;\n\nimport dev.turboism.core.Api;\n\nclass Impl {}\n"
                ),
            }
        )
        self.addCleanup(tree.cleanup)
        tree.write_baseline()
        target = tree.sources / "dev/turboism/core/sub/Other.java"
        target.write_text(
            "package dev.turboism.core.sub;\n\nimport dev.turboism.core.sub.Impl;\n\nclass Other {}\n",
            encoding="utf-8",
        )
        result = tree.run("--check")
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_check_rejects_cycles_even_when_baseline_matches(self):
        self.tree.write_baseline()
        result = self.tree.run("--check")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("dependency inventory zero-cycle violation", result.stderr)
        self.assertIn("topPackageCycle: dev.turboism.core, dev.turboism.ui", result.stderr)
        self.assertIn("packageCycle: dev.turboism.core.sub, dev.turboism.ui", result.stderr)

    def test_imports_resolve_to_the_longest_declared_package(self):
        inventory = self.tree.write_baseline()
        # `dev.turboism.core` is declared too, but the imported type lives in
        # `dev.turboism.core.sub`; a first-prefix match would produce that broader cycle.
        self.assertEqual(
            inventory["runtime"]["packageCycles"],
            [["dev.turboism.core.sub", "dev.turboism.ui"]],
        )

    def test_top_package_edges_skip_intra_package_imports(self):
        inventory = self.tree.write_baseline()
        # Both directions exist (that is the cycle); the self edge core -> core must not.
        self.assertEqual(
            inventory["runtime"]["topPackageEdges"],
            [["dev.turboism.core", "dev.turboism.ui"], ["dev.turboism.ui", "dev.turboism.core"]],
        )

    def test_new_cycle_fails_the_gate(self):
        self.tree.write_baseline()
        for relative, content in (
            (
                "dev/turboism/alpha/A.java",
                "package dev.turboism.alpha;\n\nimport dev.turboism.beta.B;\n\nclass A {}\n",
            ),
            (
                "dev/turboism/beta/B.java",
                "package dev.turboism.beta;\n\nimport dev.turboism.alpha.A;\n\nclass B {}\n",
            ),
        ):
            target = self.tree.sources / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")
        result = self.tree.run("--check")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("dependency inventory drift", result.stderr)
        self.assertIn(
            "new :runtime package cycle: dev.turboism.alpha, dev.turboism.beta", result.stderr
        )

    def test_resolved_cycle_fails_the_gate(self):
        self.tree.write_baseline()
        (self.tree.sources / "dev/turboism/ui/Panel.java").write_text(
            "package dev.turboism.ui;\n\nclass Panel {}\n", encoding="utf-8"
        )
        result = self.tree.run("--check")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("resolved :runtime package cycle", result.stderr)

    def test_module_edge_change_fails_the_gate(self):
        self.tree.write_baseline()
        self.tree.write_graph(
            {
                "format": "turboism-project-graph-v1",
                "modules": {
                    ":runtime": {"implementation": [":core-contract", ":sdk"]},
                    ":plugins:demo": {"compileOnly": [":sdk", ":runtime"]},
                },
            }
        )
        result = self.tree.run("--check")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn(":plugins:demo", result.stderr)
        self.assertIn(":runtime", result.stderr)

    def test_new_module_fails_the_gate(self):
        self.tree.write_baseline()
        payload = json.loads(json.dumps(GRAPH))
        payload["modules"][":plugins:new"] = {"compileOnly": [":sdk"]}
        self.tree.write_graph(payload)
        result = self.tree.run("--check")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("module added without inventory review", result.stderr)

    def test_missing_baseline_fails_closed(self):
        result = self.tree.run("--check")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("dependency inventory missing", result.stderr)

    def test_unexpected_project_graph_format_fails_closed(self):
        self.tree.write_baseline()
        self.tree.write_graph({"format": "something-else", "modules": {":runtime": {}}})
        result = self.tree.run("--check")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("unexpected project graph format", result.stderr)

    def test_missing_runtime_sources_fail_closed(self):
        self.tree.write_baseline()
        shutil.rmtree(self.tree.sources)
        self.tree.sources.mkdir(parents=True)
        result = self.tree.run("--check")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("no sources", result.stderr)

    def test_report_mode_does_not_write_and_reports_cycles(self):
        self.tree.write_baseline()
        before = self.tree.inventory.read_bytes()
        result = self.tree.run("--report")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("leaf-package cycles: 1", result.stdout)
        self.assertEqual(before, self.tree.inventory.read_bytes())

    def test_report_classifies_plugin_shared_edges_as_production(self):
        self.tree.write_graph(
            {
                "format": "turboism-project-graph-v1",
                "modules": {
                    ":plugins:demo": {
                        "pluginShared": [":plugins:shared:io-utils"],
                        "testImplementation": [":runtime"],
                    },
                },
            }
        )
        result = self.tree.run("--report")
        self.assertEqual(result.returncode, 0, result.stderr)
        production, marker, test_only = result.stdout.partition(
            "== cross-module test-only edges =="
        )
        self.assertEqual(marker, "== cross-module test-only edges ==", result.stdout)
        self.assertIn("pluginShared -> :plugins:shared:io-utils", production)
        self.assertNotIn("pluginShared", test_only)
        self.assertIn("testImplementation -> :runtime", test_only)

    def test_inline_fqn_leaf_and_top_cycles_are_detected(self):
        tree = InventoryTree(
            sources={
                "dev/turboism/alpha/sub/A.java": (
                    "package dev.turboism.alpha.sub;\n\n"
                    "class A {\n"
                    "    Object make() {\n"
                    "        java.util.function.Supplier<Object> s = dev.turboism.beta.B::new;\n"
                    "        return s.get();\n"
                    "    }\n"
                    "}\n"
                ),
                "dev/turboism/beta/B.java": (
                    "package dev.turboism.beta;\n\n"
                    "class B {\n"
                    "    void call() {\n"
                    "        dev.turboism.alpha.sub.A.ping();\n"
                    "    }\n"
                    "}\n"
                ),
            }
        )
        self.addCleanup(tree.cleanup)
        inventory = tree.write_baseline()
        self.assertEqual(
            inventory["runtime"]["packageCycles"],
            [["dev.turboism.alpha.sub", "dev.turboism.beta"]],
        )
        self.assertEqual(
            inventory["runtime"]["topPackageCycles"],
            [["dev.turboism.alpha", "dev.turboism.beta"]],
        )
        self.assertEqual(
            inventory["runtime"]["topPackageEdges"],
            [
                ["dev.turboism.alpha", "dev.turboism.beta"],
                ["dev.turboism.beta", "dev.turboism.alpha"],
            ],
        )

    def test_inline_fqn_leaf_cycle_under_same_top_package(self):
        tree = InventoryTree(
            sources={
                "dev/turboism/adapter/mesh/MeshBridge.java": (
                    "package dev.turboism.adapter.mesh;\n\n"
                    "class MeshBridge {\n"
                    "    void notifyMode() {\n"
                    "        dev.turboism.adapter.modeling.ModelingBridge.afterModeChanged();\n"
                    "    }\n"
                    "}\n"
                ),
                "dev/turboism/adapter/modeling/ModelingBridge.java": (
                    "package dev.turboism.adapter.modeling;\n\n"
                    "class ModelingBridge {\n"
                    "    static void afterModeChanged() {\n"
                    "        Runnable r = dev.turboism.adapter.mesh.MeshBridge::new;\n"
                    "        r.run();\n"
                    "    }\n"
                    "}\n"
                ),
            }
        )
        self.addCleanup(tree.cleanup)
        inventory = tree.write_baseline()
        self.assertEqual(
            inventory["runtime"]["packageCycles"],
            [["dev.turboism.adapter.mesh", "dev.turboism.adapter.modeling"]],
        )
        self.assertEqual(inventory["runtime"]["topPackageCycles"], [])

    def test_comments_and_literals_do_not_create_fqn_edges(self):
        tree = InventoryTree(
            sources={
                "dev/turboism/alpha/A.java": (
                    "package dev.turboism.alpha;\n\n"
                    "/** Mentions dev.turboism.beta.B::new in Javadoc. */\n"
                    "class A {\n"
                    "    // dev.turboism.beta.B.call();\n"
                    "    /* dev.turboism.beta.B */\n"
                    '    static final String S1 = "dev.turboism.beta.B";\n'
                    '    static final String S2 = """\n'
                    "        dev.turboism.beta.B.call()\n"
                    '        """;\n'
                    "    static final char C = 'x';\n"
                    "}\n"
                ),
                "dev/turboism/beta/B.java": (
                    "package dev.turboism.beta;\n\n"
                    "class B {\n"
                    "    void call() {\n"
                    "        dev.turboism.alpha.A a = new dev.turboism.alpha.A();\n"
                    "    }\n"
                    "}\n"
                ),
            }
        )
        self.addCleanup(tree.cleanup)
        inventory = tree.write_baseline()
        self.assertEqual(
            inventory["runtime"]["topPackageEdges"],
            [["dev.turboism.beta", "dev.turboism.alpha"]],
        )
        self.assertEqual(inventory["runtime"]["packageCycles"], [])
        self.assertEqual(inventory["runtime"]["topPackageCycles"], [])

    def test_plugin_multi_package_inventory_and_zero_cycle_enforcement(self):
        tree = InventoryTree(
            sources={
                "dev/turboism/core/Api.java": "package dev.turboism.core;\n\nclass Api {}\n",
            }
        )
        self.addCleanup(tree.cleanup)
        # Single-package plugin is omitted from the multi-package plugin inventory.
        single_pkg = (
            tree.root / "plugins/single/src/main/java/dev/turboism/plugin/single/SinglePlugin.java"
        )
        single_pkg.parent.mkdir(parents=True, exist_ok=True)
        single_pkg.write_text(
            "package dev.turboism.plugin.single;\n\nclass SinglePlugin {}\n", encoding="utf-8"
        )

        # Acyclic multi-package plugin is recorded and passes --check.
        plugin_root = tree.root / "plugins/demo/src/main/java/dev/turboism/plugin/demo"
        (plugin_root / "domain").mkdir(parents=True, exist_ok=True)
        (plugin_root / "DemoPlugin.java").write_text(
            "package dev.turboism.plugin.demo;\n\nimport dev.turboism.plugin.demo.domain.Model;\n\nclass DemoPlugin {}\n",
            encoding="utf-8",
        )
        (plugin_root / "domain/Model.java").write_text(
            "package dev.turboism.plugin.demo.domain;\n\nclass Model {}\n",
            encoding="utf-8",
        )
        inventory = tree.write_baseline()
        self.assertNotIn(":plugins:single", inventory["plugins"])
        self.assertEqual(
            inventory["plugins"][":plugins:demo"],
            {
                "packages": ["dev.turboism.plugin.demo", "dev.turboism.plugin.demo.domain"],
                "packageCycles": [],
            },
        )
        ok = tree.run("--check")
        self.assertEqual(ok.returncode, 0, ok.stderr)

        # Introducing a cycle into the plugin fails --check as drift.
        (plugin_root / "domain/Model.java").write_text(
            "package dev.turboism.plugin.demo.domain;\n\nimport dev.turboism.plugin.demo.DemoPlugin;\n\nclass Model {}\n",
            encoding="utf-8",
        )
        drift = tree.run("--check")
        self.assertEqual(drift.returncode, 1, drift.stdout + drift.stderr)
        self.assertIn("new :plugins:demo package cycle", drift.stderr)

        # Even if the cyclic baseline is rewritten, --check still fails closed on zero-cycle violation.
        tree.write_baseline()
        zero_cycle = tree.run("--check")
        self.assertEqual(zero_cycle.returncode, 1, zero_cycle.stdout + zero_cycle.stderr)
        self.assertIn("plugins must have 0 package cycles", zero_cycle.stderr)
        self.assertIn(":plugins:demo packageCycle", zero_cycle.stderr)


if __name__ == "__main__":
    unittest.main(verbosity=2)
