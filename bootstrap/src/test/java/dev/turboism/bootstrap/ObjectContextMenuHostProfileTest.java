package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.profile.ContextMenuBindingSpec;
import dev.turboism.adapter.cubism.profile.ObjectContextMenuHostProfile;
import dev.turboism.bootstrap.installer.ui.VerifiedObjectContextMenuHookInstaller;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class ObjectContextMenuHostProfileTest {

    /**
     * Reviewed binding matrix captured from the pre-refactor Java rows. Every reviewed version
     * must keep resolving exactly these bindings now that the target-class table owns them.
     */
    private static final String[][] RECORDED_BINDINGS = {
        // version, workspace owner, deformer append, parameter append, parameter owner,
        // parameter method, parameter appends, parts owner, parts appends, workspace appends,
        // deformer appends, deformer injection point, parts injection point
        row(
                "5.0.00",
                "com/live2d/cubism/view/context/S",
                "a",
                "b",
                "com/live2d/cubism/view/palette/parameter/am",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/O",
                "15",
                "22",
                "6",
                "3",
                "2"),
        row(
                "5.0.01",
                "com/live2d/cubism/view/context/S",
                "a",
                "b",
                "com/live2d/cubism/view/palette/parameter/am",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/O",
                "15",
                "22",
                "6",
                "3",
                "2"),
        row(
                "5.0.02",
                "com/live2d/cubism/view/context/S",
                "a",
                "b",
                "com/live2d/cubism/view/palette/parameter/am",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/O",
                "15",
                "22",
                "6",
                "3",
                "2"),
        row(
                "5.0.03",
                "com/live2d/cubism/view/context/S",
                "a",
                "b",
                "com/live2d/cubism/view/palette/parameter/ap",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/O",
                "15",
                "22",
                "6",
                "3",
                "2"),
        row(
                "5.0.04",
                "com/live2d/cubism/view/context/S",
                "a",
                "b",
                "com/live2d/cubism/view/palette/parameter/ap",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/O",
                "15",
                "22",
                "6",
                "3",
                "2"),
        row(
                "5.0.05",
                "com/live2d/cubism/view/context/S",
                "a",
                "b",
                "com/live2d/cubism/view/palette/parameter/ap",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/O",
                "18",
                "22",
                "9",
                "3",
                "2"),
        row(
                "5.0.06",
                "com/live2d/cubism/view/context/S",
                "a",
                "b",
                "com/live2d/cubism/view/palette/parameter/ap",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/O",
                "18",
                "22",
                "9",
                "3",
                "2"),
        row(
                "5.1.00",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/av",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/Q",
                "19",
                "22",
                "11",
                "3",
                "2"),
        row(
                "5.1.01",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/av",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/Q",
                "19",
                "22",
                "11",
                "3",
                "2"),
        row(
                "5.1.02",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/az",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/Q",
                "19",
                "22",
                "11",
                "3",
                "2"),
        row(
                "5.1.03",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/az",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/Q",
                "19",
                "22",
                "11",
                "3",
                "2"),
        row(
                "5.2.00",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aL",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/Q",
                "19",
                "22",
                "11",
                "3",
                "2"),
        row(
                "5.2.01",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aL",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/Q",
                "19",
                "22",
                "11",
                "3",
                "2"),
        row(
                "5.2.02",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aL",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/Q",
                "19",
                "22",
                "11",
                "3",
                "2"),
        row(
                "5.2.03",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aL",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/R",
                "21",
                "23",
                "11",
                "3",
                "2"),
        row(
                "5.3.00",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aL",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/T",
                "22",
                "22",
                "11",
                "1",
                "1"),
        row(
                "5.3.01",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aL",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/T",
                "22",
                "22",
                "11",
                "1",
                "1"),
        row(
                "5.3.02",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aL",
                "a",
                "7",
                "com/live2d/cubism/view/palette/parts/T",
                "22",
                "22",
                "11",
                "1",
                "1"),
        row(
                "5.3.03",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aM",
                "a",
                "10",
                "com/live2d/cubism/view/palette/parts/T",
                "22",
                "22",
                "11",
                "3",
                "1"),
        row(
                "5.3.04",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aM",
                "b",
                "10",
                "com/live2d/cubism/view/palette/parts/T",
                "22",
                "22",
                "11",
                "3",
                "1"),
        row(
                "5.3.05",
                "com/live2d/cubism/view/context/U",
                "b",
                "c",
                "com/live2d/cubism/view/palette/parameter/aM",
                "b",
                "10",
                "com/live2d/cubism/view/palette/parts/T",
                "22",
                "22",
                "11",
                "3",
                "1"),
    };

    @Test
    void pinsIndependent52And53OwnersAndAppendCardinality() {
        final ObjectContextMenuHostProfile v52 = ObjectContextMenuHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_2_03)
                .orElseThrow();
        final ObjectContextMenuHostProfile v53 = ObjectContextMenuHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_02)
                .orElseThrow();
        final ObjectContextMenuHostProfile v5303 = ObjectContextMenuHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_03)
                .orElseThrow();

        assertProfile(
                v52,
                "com/live2d/cubism/view/palette/parameter/aL",
                7,
                "com/live2d/cubism/view/palette/parts/R",
                21,
                23,
                List.of(3, 3, 2, 1));
        assertProfile(
                v53,
                "com/live2d/cubism/view/palette/parameter/aL",
                7,
                "com/live2d/cubism/view/palette/parts/T",
                22,
                22,
                List.of(1, 3, 1, 1));
        assertProfile(
                v5303,
                "com/live2d/cubism/view/palette/parameter/aM",
                10,
                "com/live2d/cubism/view/palette/parts/T",
                22,
                22,
                List.of(3, 3, 1, 1));
    }

    @Test
    void rejectsUnknownArtifacts() {
        assertTrue(ObjectContextMenuHostProfile.forArtifact(new HostArtifactDigest(1L, "0".repeat(64)))
                .isEmpty());
    }

    @Test
    void coversAllTwentyReviewedArtifactsConsistently() {
        final List<HostArtifactDigest> artifacts = ReviewedHostArtifacts.all();

        for (final HostArtifactDigest artifact : artifacts) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final ObjectContextMenuHostProfile fromArtifact =
                    ObjectContextMenuHostProfile.forArtifact(artifact).orElseThrow();
            final ObjectContextMenuHostProfile fromVersion =
                    ObjectContextMenuHostProfile.forReviewedVersion(version).orElseThrow();
            assertEquals(fromArtifact, fromVersion, "Mismatch for version " + version);
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void transformsRealHostBytecodeForEveryReviewedArtifact() throws Exception {
        final Path refRoot = ReviewedCubismArtifactTestPaths.root();
        Assumptions.assumeTrue(Files.isDirectory(refRoot), () -> "Cubism reference root not present: " + refRoot);

        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final Path jarPath = ReviewedCubismArtifactTestPaths.jar(refRoot, version);
            Assumptions.assumeTrue(jarPath != null, () -> "Missing jar for " + version + " under " + refRoot);

            try (final URLClassLoader loader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()},
                            ObjectContextMenuHostProfileTest.class.getClassLoader());
                    final JarFile jarFile = new JarFile(jarPath.toFile())) {
                final ObjectContextMenuHostProfile profile =
                        ObjectContextMenuHostProfile.forReviewedVersion(version).orElseThrow();
                for (final ContextMenuBindingSpec binding : profile.bindings()) {
                    final String owner = binding.operationOwner();
                    final JarEntry entry = jarFile.getJarEntry(owner + ".class");
                    assertNotNull(entry, "Missing class entry: " + owner + " in " + version);
                    final byte[] classBytes;
                    try (final InputStream in = jarFile.getInputStream(entry)) {
                        classBytes = in.readAllBytes();
                    }

                    final ClassFileTransformer transformer = VerifiedObjectContextMenuHookInstaller.Binding.of(binding)
                            .transformer(loader);
                    final byte[] transformedBytes = transformer.transform(null, loader, owner, null, null, classBytes);
                    assertNotNull(
                            transformedBytes,
                            "Transform failed for " + owner + " in " + version + " (binding " + binding.location()
                                    + ")");
                }
            }
        }
    }

    @Test
    void everyReviewedVersionResolvesTheRecordedBindings() {
        final Map<String, String[]> expected = new LinkedHashMap<>();
        for (final String[] entry : RECORDED_BINDINGS) {
            expected.put(entry[0], entry);
        }
        assertEquals(ReviewedHostArtifacts.all().size(), expected.size());
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final String[] entry = expected.get(version);
            assertNotNull(entry, "no recorded bindings for " + version);
            final List<ContextMenuBindingSpec> bindings = ObjectContextMenuHostProfile.forArtifact(artifact)
                    .orElseThrow()
                    .bindings();
            assertEquals(4, bindings.size(), version);

            final ContextMenuBindingSpec deformer = bindings.get(0);
            assertEquals(entry[2], deformer.appendMethod(), version);
            assertEquals(Integer.parseInt(entry[10]), deformer.expectedAppendPoints(), version);
            assertEquals(Integer.parseInt(entry[11]), deformer.injectionPoint(), version);

            final ContextMenuBindingSpec parameter = bindings.get(1);
            assertEquals(entry[4], parameter.operationOwner(), version);
            assertEquals(entry[5], parameter.operationMethod(), version);
            assertEquals(entry[3], parameter.appendMethod(), version);
            assertEquals(Integer.parseInt(entry[6]), parameter.expectedAppendPoints(), version);

            final ContextMenuBindingSpec parts = bindings.get(2);
            assertEquals(entry[7], parts.operationOwner(), version);
            assertEquals(entry[2], parts.appendMethod(), version);
            assertEquals(Integer.parseInt(entry[8]), parts.expectedAppendPoints(), version);
            assertEquals(Integer.parseInt(entry[12]), parts.injectionPoint(), version);

            final ContextMenuBindingSpec workspace = bindings.get(3);
            assertEquals(entry[1], workspace.operationOwner(), version);
            assertEquals(Integer.parseInt(entry[9]), workspace.expectedAppendPoints(), version);
        }
    }

    private static String[] row(final String... values) {
        return values;
    }

    private static void assertProfile(
            final ObjectContextMenuHostProfile profile,
            final String parameterOwner,
            final int parameterAppends,
            final String partsOwner,
            final int partsAppends,
            final int workspaceAppends,
            final List<Integer> injectionPoints) {
        final List<ContextMenuBindingSpec> bindings = profile.bindings();
        assertEquals(
                List.of(
                        ContextMenuBindingSpec.Location.DEFORMER_TAB,
                        ContextMenuBindingSpec.Location.PARAMETER_TAB,
                        ContextMenuBindingSpec.Location.PART_TAB,
                        ContextMenuBindingSpec.Location.WORKSPACE_OBJECT),
                bindings.stream().map(ContextMenuBindingSpec::location).toList());
        assertEquals(11, bindings.get(0).expectedAppendPoints());
        assertEquals(parameterOwner, bindings.get(1).operationOwner());
        assertEquals(parameterAppends, bindings.get(1).expectedAppendPoints());
        assertEquals("c", bindings.get(1).appendMethod());
        assertEquals(partsOwner, bindings.get(2).operationOwner());
        assertEquals(partsAppends, bindings.get(2).expectedAppendPoints());
        assertEquals(workspaceAppends, bindings.get(3).expectedAppendPoints());
        assertEquals(
                injectionPoints,
                bindings.stream().map(ContextMenuBindingSpec::injectionPoint).toList());
        assertEquals(
                List.of(List.of(2, 3), List.of(2), List.of(5), List.of(1)),
                bindings.stream()
                        .map(binding -> java.util.Arrays.stream(binding.sourceLocals())
                                .boxed()
                                .toList())
                        .toList());
    }
}
