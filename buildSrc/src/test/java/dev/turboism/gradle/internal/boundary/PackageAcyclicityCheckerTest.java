package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link PackageAcyclicityChecker} covering Tarjan SCC graph and source scans. */
class PackageAcyclicityCheckerTest {

    @Test
    void returnsEmptyForEmptyOrSingleNodeGraph() {
        assertEquals(List.of(), PackageAcyclicityChecker.findCycles(Map.of()));
        assertEquals(List.of(), PackageAcyclicityChecker.findCycles(Map.of("a", Set.of())));
        assertEquals(List.of(), PackageAcyclicityChecker.findCycles(Map.of("a", Set.of("a"))));
    }

    @Test
    void returnsEmptyForAcyclicDag() {
        Map<String, Set<String>> dag = Map.of(
                "ui", Set.of("service", "domain"),
                "service", Set.of("domain"),
                "domain", Set.of("support"),
                "support", Set.of());
        assertEquals(List.of(), PackageAcyclicityChecker.findCycles(dag));
    }

    @Test
    void detectsSingleMultiNodeCycleDeterministically() {
        Map<String, Set<String>> graph = Map.of(
                "pkg.c", Set.of("pkg.a"),
                "pkg.a", Set.of("pkg.b"),
                "pkg.b", Set.of("pkg.c"),
                "pkg.leaf", Set.of());
        assertEquals(List.of(List.of("pkg.a", "pkg.b", "pkg.c")), PackageAcyclicityChecker.findCycles(graph));
    }

    @Test
    void detectsMultipleStronglyConnectedComponentsSortedBySizeThenLexicographically() {
        Map<String, Set<String>> graph = Map.of(
                "z.one", Set.of("z.two"),
                "z.two", Set.of("z.one"),
                "a.one", Set.of("a.two"),
                "a.two", Set.of("a.one"),
                "m.x", Set.of("m.y"),
                "m.y", Set.of("m.z"),
                "m.z", Set.of("m.x", "z.one"));
        assertEquals(
                List.of(List.of("m.x", "m.y", "m.z"), List.of("a.one", "a.two"), List.of("z.one", "z.two")),
                PackageAcyclicityChecker.findCycles(graph));
    }

    @Test
    void checkPluginSourcesDetectsCycleAndFormatsExactViolationMessage() {
        JavaSourceScan.SourceFile domainFile = new JavaSourceScan.SourceFile(
                "plugins/demo/src/main/java/dev/turboism/plugin/demo/domain/Model.java",
                List.of(
                        "package dev.turboism.plugin.demo.domain;",
                        "import dev.turboism.plugin.demo.ui.Panel;",
                        "class Model { Panel panel; }"));
        JavaSourceScan.SourceFile uiFile = new JavaSourceScan.SourceFile(
                "plugins/demo/src/main/java/dev/turboism/plugin/demo/ui/Panel.java",
                List.of(
                        "package dev.turboism.plugin.demo.ui;",
                        "import dev.turboism.plugin.demo.domain.Model;",
                        "class Panel { Model model; }"));

        assertEquals(
                List.of("Plugin package cycle detected in :plugins:demo: "
                        + "dev.turboism.plugin.demo.domain <-> dev.turboism.plugin.demo.ui "
                        + "(all multi-package plugins must maintain an acyclic package graph)"),
                PackageAcyclicityChecker.checkPluginSources(":plugins:demo", List.of(domainFile, uiFile)));
    }

    @Test
    void checkPluginSourcesIgnoresCommentsStringsAndSinglePackagePlugins() {
        JavaSourceScan.SourceFile single = new JavaSourceScan.SourceFile(
                "plugins/demo/src/main/java/dev/turboism/plugin/demo/Demo.java",
                List.of("package dev.turboism.plugin.demo;", "class Demo {}"));
        assertEquals(List.of(), PackageAcyclicityChecker.checkPluginSources(":plugins:demo", List.of(single)));

        JavaSourceScan.SourceFile domainFile = new JavaSourceScan.SourceFile(
                "plugins/demo/src/main/java/dev/turboism/plugin/demo/domain/Model.java",
                List.of(
                        "package dev.turboism.plugin.demo.domain;",
                        "// dev.turboism.plugin.demo.ui.Panel",
                        "class Model { String note = \"dev.turboism.plugin.demo.ui.Panel\"; }"));
        JavaSourceScan.SourceFile uiFile = new JavaSourceScan.SourceFile(
                "plugins/demo/src/main/java/dev/turboism/plugin/demo/ui/Panel.java",
                List.of(
                        "package dev.turboism.plugin.demo.ui;",
                        "import dev.turboism.plugin.demo.domain.Model;",
                        "class Panel { Model model; }"));
        assertEquals(
                List.of(), PackageAcyclicityChecker.checkPluginSources(":plugins:demo", List.of(domainFile, uiFile)));
    }
}
