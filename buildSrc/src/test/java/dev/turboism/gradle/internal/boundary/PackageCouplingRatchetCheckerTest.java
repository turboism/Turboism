package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.gradle.internal.boundary.PackageCouplingRatchetChecker.PackageEdgeLimit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link PackageCouplingRatchetChecker}. */
class PackageCouplingRatchetCheckerTest {

    @Test
    void passesWhenOutgoingAndIncomingCountsMatchExactBaseline() {
        Map<String, Set<String>> adjacency = Map.of(
                "dev.turboism.sdk.plugin", Set.of("dev.turboism.sdk.cubism", "dev.turboism.sdk.ui"),
                "dev.turboism.sdk.cubism", Set.of("dev.turboism.sdk.cubism.model"),
                "dev.turboism.sdk.cubism.model", Set.of(),
                "dev.turboism.sdk.ui", Set.of("dev.turboism.sdk.plugin"));
        Map<String, PackageEdgeLimit> limits = Map.of(
                "dev.turboism.sdk.plugin", new PackageEdgeLimit(2, 1),
                "dev.turboism.sdk.cubism", new PackageEdgeLimit(1, 1));

        List<String> violations = PackageCouplingRatchetChecker.checkAdjacency(":sdk", adjacency, limits, true);
        assertTrue(violations.isEmpty(), () -> "Expected no violations, got: " + violations);
    }

    @Test
    void failsWithPackageNameAndCountsWhenOutgoingOrIncomingLimitExceeded() {
        Map<String, Set<String>> adjacency = Map.of(
                "dev.turboism.sdk.plugin",
                Set.of("dev.turboism.sdk.cubism", "dev.turboism.sdk.ui", "dev.turboism.sdk.task"),
                "dev.turboism.sdk.cubism",
                Set.of("dev.turboism.sdk.plugin"),
                "dev.turboism.sdk.ui",
                Set.of("dev.turboism.sdk.plugin"),
                "dev.turboism.sdk.task",
                Set.of());
        Map<String, PackageEdgeLimit> limits = Map.of("dev.turboism.sdk.plugin", new PackageEdgeLimit(2, 1));

        List<String> violations = PackageCouplingRatchetChecker.checkAdjacency(":sdk", adjacency, limits, true);
        assertEquals(2, violations.size());
        assertTrue(violations.get(0).contains("dev.turboism.sdk.plugin"));
        assertTrue(violations.get(0).contains("3 outgoing cross-package edge(s) exceed limit 2"));
        assertTrue(violations.get(1).contains("dev.turboism.sdk.plugin"));
        assertTrue(violations.get(1).contains("2 incoming cross-package edge(s) exceed limit 1"));
    }

    @Test
    void requiresTighteningWhenActualEdgeCountDropsBelowLimitInExactMode() {
        Map<String, Set<String>> adjacency = Map.of(
                "dev.turboism.sdk.plugin", Set.of("dev.turboism.sdk.cubism"),
                "dev.turboism.sdk.cubism", Set.of());
        Map<String, PackageEdgeLimit> limits = Map.of("dev.turboism.sdk.plugin", new PackageEdgeLimit(2, 1));

        List<String> exactViolations = PackageCouplingRatchetChecker.checkAdjacency(":sdk", adjacency, limits, true);
        assertEquals(2, exactViolations.size());
        assertTrue(exactViolations.get(0).contains("can be tightened: actual 1 < limit 2"));
        assertTrue(exactViolations.get(1).contains("can be tightened: actual 0 < limit 1"));

        List<String> relaxedViolations = PackageCouplingRatchetChecker.checkAdjacency(":sdk", adjacency, limits, false);
        assertTrue(relaxedViolations.isEmpty());
    }

    @Test
    void rejectsStalePackageEntryInExactMode() {
        Map<String, Set<String>> adjacency = Map.of("dev.turboism.sdk.plugin", Set.of());
        Map<String, PackageEdgeLimit> limits = Map.of("dev.turboism.sdk.ghost", new PackageEdgeLimit(1, 0));

        List<String> violations = PackageCouplingRatchetChecker.checkAdjacency(":sdk", adjacency, limits, true);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("Stale packageEdgeRatchets entry"));
        assertTrue(violations.get(0).contains("dev.turboism.sdk.ghost"));
    }

    @Test
    void detectsAddedCrossPackageEdgeFromJavaSources() {
        List<JavaSourceScan.SourceFile> sources = List.of(
                new JavaSourceScan.SourceFile(
                        "sdk/src/main/java/dev/turboism/sdk/hub/Hub.java",
                        List.of(
                                "package dev.turboism.sdk.hub;",
                                "import dev.turboism.sdk.leafa.LeafA;",
                                "import dev.turboism.sdk.leafb.LeafB;",
                                "public class Hub { LeafA a; LeafB b; }")),
                new JavaSourceScan.SourceFile(
                        "sdk/src/main/java/dev/turboism/sdk/leafa/LeafA.java",
                        List.of("package dev.turboism.sdk.leafa;", "public class LeafA {}")),
                new JavaSourceScan.SourceFile(
                        "sdk/src/main/java/dev/turboism/sdk/leafb/LeafB.java",
                        List.of("package dev.turboism.sdk.leafb;", "public class LeafB {}")));

        Map<String, PackageEdgeLimit> limits = Map.of("dev.turboism.sdk.hub", new PackageEdgeLimit(1, 0));

        List<String> violations = PackageCouplingRatchetChecker.checkModuleSources(":sdk", sources, limits, true);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("dev.turboism.sdk.hub"));
        assertTrue(violations.get(0).contains("2 outgoing cross-package edge(s) exceed limit 1"));
    }

    @Test
    void enforcesRuntimeAndBootstrapHubCouplingRatchetsIndependently() {
        Map<String, Set<String>> runtimeAdjacency = Map.of(
                "dev.turboism.adapter.cubism.editor",
                Set.of("dev.turboism.adapter.cubism.core", "dev.turboism.adapter.cubism.edit"),
                "dev.turboism.adapter.cubism.core",
                Set.of(),
                "dev.turboism.adapter.cubism.edit",
                Set.of());
        List<String> runtimeViolations = PackageCouplingRatchetChecker.checkAdjacency(
                ":runtime",
                runtimeAdjacency,
                Map.of("dev.turboism.adapter.cubism.editor", new PackageEdgeLimit(1, 0)),
                true);
        assertEquals(1, runtimeViolations.size());
        assertTrue(runtimeViolations.get(0).contains(":runtime"));
        assertTrue(runtimeViolations.get(0).contains("dev.turboism.adapter.cubism.editor"));

        Map<String, Set<String>> bootstrapAdjacency = Map.of(
                "dev.turboism.bootstrap.installer",
                Set.of("dev.turboism.bootstrap"),
                "dev.turboism.bootstrap",
                Set.of());
        List<String> bootstrapViolations = PackageCouplingRatchetChecker.checkAdjacency(
                ":bootstrap", bootstrapAdjacency, Map.of("dev.turboism.bootstrap", new PackageEdgeLimit(0, 1)), true);
        assertTrue(bootstrapViolations.isEmpty());
    }
}
