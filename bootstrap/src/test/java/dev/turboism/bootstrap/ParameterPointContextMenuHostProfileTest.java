package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.bytecode.ui.ParameterPointContextMenuNativeMethodTransformer;
import dev.turboism.adapter.cubism.profile.ParameterPointContextMenuHostProfile;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.InputStream;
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

class ParameterPointContextMenuHostProfileTest {

    /**
     * Reviewed owner matrix captured from the pre-refactor Java rows. Every reviewed version must
     * keep resolving exactly this palette owner now that the target-class table owns it.
     */
    private static final String[][] RECORDED_OWNERS = {
        row("5.0.00", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.0.01", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.0.02", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.0.03", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.0.04", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.0.05", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.0.06", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.1.00", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.1.01", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.1.02", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.1.03", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.2.00", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.2.01", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.2.02", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.2.03", "com/live2d/cubism/view/palette/parameter/ui/Q"),
        row("5.3.00", "com/live2d/cubism/view/palette/parameter/ui/ab"),
        row("5.3.01", "com/live2d/cubism/view/palette/parameter/ui/ab"),
        row("5.3.02", "com/live2d/cubism/view/palette/parameter/ui/ab"),
        row("5.3.03", "com/live2d/cubism/view/palette/parameter/ui/ac"),
        row("5.3.04", "com/live2d/cubism/view/palette/parameter/ui/ac"),
        row("5.3.05", "com/live2d/cubism/view/palette/parameter/ui/ac"),
    };

    @Test
    void selectsIndependentExactOwnersForEveryReviewedArtifact() {
        final ParameterPointContextMenuHostProfile v52 = ParameterPointContextMenuHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_2_03)
                .orElseThrow();
        final ParameterPointContextMenuHostProfile v5302 = ParameterPointContextMenuHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_02)
                .orElseThrow();
        final ParameterPointContextMenuHostProfile v5303 = ParameterPointContextMenuHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_03)
                .orElseThrow();

        assertProfile(v52, "Q");
        assertProfile(v5302, "ab");
        assertProfile(v5303, "ac");
    }

    @Test
    void rejectsUnknownArtifacts() {
        assertTrue(ParameterPointContextMenuHostProfile.forArtifact(new HostArtifactDigest(1L, "0".repeat(64)))
                .isEmpty());
    }

    @Test
    void coversAllTwentyReviewedArtifactsConsistently() {
        final List<HostArtifactDigest> artifacts = ReviewedHostArtifacts.all();

        for (final HostArtifactDigest artifact : artifacts) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final ParameterPointContextMenuHostProfile fromArtifact =
                    ParameterPointContextMenuHostProfile.forArtifact(artifact).orElseThrow();
            final ParameterPointContextMenuHostProfile fromVersion =
                    ParameterPointContextMenuHostProfile.forReviewedVersion(version)
                            .orElseThrow();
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
                            ParameterPointContextMenuHostProfileTest.class.getClassLoader());
                    final JarFile jarFile = new JarFile(jarPath.toFile())) {
                final ParameterPointContextMenuHostProfile profile =
                        ParameterPointContextMenuHostProfile.forReviewedVersion(version)
                                .orElseThrow();
                final String owner = profile.owner();
                final JarEntry entry = jarFile.getJarEntry(owner + ".class");
                assertNotNull(entry, "Missing class entry: " + owner + " in " + version);
                final byte[] classBytes;
                try (final InputStream in = jarFile.getInputStream(entry)) {
                    classBytes = in.readAllBytes();
                }

                assertEquals(2, profile.bindings().size(), "Expected two Q-menu bindings for " + version);
                for (final ParameterPointContextMenuHostProfile.Binding binding : profile.bindings()) {
                    assertEquals(owner, binding.owner(), "Binding owner mismatch in " + version);
                    final ParameterPointContextMenuNativeMethodTransformer transformer =
                            new ParameterPointContextMenuNativeMethodTransformer(
                                    binding.owner(),
                                    binding.method(),
                                    binding.descriptor(),
                                    binding.menuGetter(),
                                    loader);
                    final byte[] transformed =
                            transformer.transform(null, loader, binding.owner(), null, null, classBytes);
                    assertNotNull(
                            transformed,
                            "Transform '" + binding.method() + "' failed for " + binding.owner() + " in " + version);
                }
            }
        }
    }

    @Test
    void everyReviewedVersionResolvesTheRecordedOwner() {
        final Map<String, String> expected = new LinkedHashMap<>();
        for (final String[] entry : RECORDED_OWNERS) {
            expected.put(entry[0], entry[1]);
        }
        assertEquals(ReviewedHostArtifacts.all().size(), expected.size());
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final String owner = expected.get(version);
            assertNotNull(owner, "no recorded owner for " + version);
            final ParameterPointContextMenuHostProfile profile =
                    ParameterPointContextMenuHostProfile.forArtifact(artifact).orElseThrow();
            assertEquals(owner, profile.owner(), version);
            assertEquals("L" + owner + "$b;", profile.contextDescriptor(), version);
        }
    }

    private static String[] row(final String... values) {
        return values;
    }

    private static void assertProfile(final ParameterPointContextMenuHostProfile profile, final String ownerSuffix) {
        final String owner = "com/live2d/cubism/view/palette/parameter/ui/" + ownerSuffix;
        assertEquals(owner, profile.owner());
        assertEquals("L" + owner + "$b;", profile.contextDescriptor());
    }
}
