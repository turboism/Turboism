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

    @Test
    void checkModuleSourcesEnforcesStrictZeroCyclesWhenNoBaselineProvided() {
        JavaSourceScan.SourceFile aFile = new JavaSourceScan.SourceFile(
                "runtime/src/main/java/dev/turboism/a/A.java",
                List.of("package dev.turboism.a;", "import dev.turboism.b.B;", "class A { B b; }"));
        JavaSourceScan.SourceFile bFile = new JavaSourceScan.SourceFile(
                "runtime/src/main/java/dev/turboism/b/B.java",
                List.of("package dev.turboism.b;", "import dev.turboism.a.A;", "class B { A a; }"));

        assertEquals(
                List.of("Module package cycle detected in :runtime: dev.turboism.a <-> dev.turboism.b "
                        + "(module must maintain an acyclic package graph)"),
                PackageAcyclicityChecker.checkModuleSources(":runtime", List.of(aFile, bFile)));
    }

    @Test
    void checkCyclesAgainstBaselineAllowsExactMatchAndRejectsNewOrExpandedCycles() {
        List<List<String>> baseline = List.of(List.of("dev.turboism.b", "dev.turboism.a"));

        // Exact match (even with unsorted baseline input) passes in both exact and non-exact modes.
        assertEquals(
                List.of(),
                PackageAcyclicityChecker.checkCyclesAgainstBaseline(
                        ":bootstrap", List.of(List.of("dev.turboism.a", "dev.turboism.b")), baseline, true));

        // New unrelated cycle is rejected.
        List<String> newCycleViolations = PackageAcyclicityChecker.checkCyclesAgainstBaseline(
                ":bootstrap",
                List.of(List.of("dev.turboism.a", "dev.turboism.b"), List.of("dev.turboism.c", "dev.turboism.d")),
                baseline,
                true);
        assertEquals(
                List.of("New module package cycle detected in :bootstrap: dev.turboism.c <-> dev.turboism.d "
                        + "(not in packageCycleBaselines in gradle/boundaries/ratchets.json)"),
                newCycleViolations);

        // Expanding an existing cycle with a new member is rejected and names the added member.
        List<String> expandedViolations = PackageAcyclicityChecker.checkCyclesAgainstBaseline(
                ":bootstrap", List.of(List.of("dev.turboism.a", "dev.turboism.b", "dev.turboism.c")), baseline, true);
        assertEquals(
                List.of("Module package cycle expanded in :bootstrap: "
                        + "dev.turboism.a <-> dev.turboism.b <-> dev.turboism.c "
                        + "(new member(s) outside baseline: dev.turboism.c)"),
                expandedViolations);
    }

    @Test
    void checkCyclesAgainstBaselinePromptsTighteningWhenShrunkOnlyInExactMode() {
        List<List<String>> baseline = List.of(List.of("dev.turboism.a", "dev.turboism.b", "dev.turboism.c"));

        // Eliminating the cycle prompts baseline tightening when enforceExactBaseline is true.
        List<String> eliminated =
                PackageAcyclicityChecker.checkCyclesAgainstBaseline(":bootstrap", List.of(), baseline, true);
        assertEquals(
                List.of("Stale package cycle baseline in :bootstrap: recorded "
                        + "dev.turboism.a <-> dev.turboism.b <-> dev.turboism.c no longer matches actual cycles; "
                        + "tighten packageCycleBaselines in gradle/boundaries/ratchets.json"),
                eliminated);

        // Shrinking the cycle also prompts tightening when enforceExactBaseline is true.
        List<String> shrunk = PackageAcyclicityChecker.checkCyclesAgainstBaseline(
                ":bootstrap", List.of(List.of("dev.turboism.a", "dev.turboism.b")), baseline, true);
        assertEquals(eliminated, shrunk);

        // Non-exact mode (minimal fixture builds) permits fewer/smaller cycles without failing.
        assertEquals(
                List.of(),
                PackageAcyclicityChecker.checkCyclesAgainstBaseline(":bootstrap", List.of(), baseline, false));
        assertEquals(
                List.of(),
                PackageAcyclicityChecker.checkCyclesAgainstBaseline(
                        ":bootstrap", List.of(List.of("dev.turboism.a", "dev.turboism.b")), baseline, false));
    }
}
