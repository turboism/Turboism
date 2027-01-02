package dev.turboism.tests.mapping;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import dev.turboism.adapter.cubism.bytecode.ui.BoundingBoxOverlayButtonUpdateTransformer;
import dev.turboism.mapping.verification.SliceRegistry;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Runs the complete production resolver workflow (record load, static selector verification
 * against the exact artifact, access-plan admission, host-classloader attestation) for every
 * record packaged by the production bootstrap, against the exact reviewed Cubism artifacts.
 *
 * <p>The exact artifacts are not committed to this repository. The test activates when
 * {@code TURBOISM_EXACT_ARTIFACTS_DIR} (or the {@code turboism.exactArtifactsDir} system
 * property) points at a reviewed reference root containing versioned Cubism jars directories.
 * directories. Skipping is not readiness: the authoritative exact-host gate remains the
 * reviewed real-host matrix.</p>
 */
class ExactArtifactRecordVerificationTest {

    private static final Path ARTIFACTS_ROOT = Path.of(System.getProperty(
            "turboism.exactArtifactsDir", System.getenv().getOrDefault("TURBOISM_EXACT_ARTIFACTS_DIR", "")));

    private static final Path PROJECT_ROOT = Path.of(System.getProperty("projectRoot", System.getProperty("user.dir")));

    private static final Path RECORDS = PROJECT_ROOT.resolve("build/generated/verification");

    private record Slice(String recordFile, ResolverFactory factory) {}

    private interface ResolverFactory {
        VerifiedMemberResolver create(Path record, Path artifact, ClassLoader loader) throws IOException;
    }

    private static final Map<String, List<Slice>> PRODUCTION_RECORDS = Map.of(
            "5.2.03",
                    List.of(
                            new Slice(
                                    "cubism-5.2.03-project-workspace.json",
                                    (r, a, l) -> SliceRegistry.PROJECT_WORKSPACE
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.2.03-editor-model.json",
                                    (r, a, l) -> SliceRegistry.EDITOR_MODEL
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.2.03-ui-main-toolbar.json",
                                    (r, a, l) -> SliceRegistry.MAIN_TOOLBAR
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.2.03-ui-embedded-panel.json",
                                    (r, a, l) -> SliceRegistry.EMBEDDED_PANEL
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.2.03-ui-top-menu.json",
                                    (r, a, l) -> SliceRegistry.TOP_MENU
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.2.03-ui-bounding-box-overlay.json",
                                    (r, a, l) -> SliceRegistry.BOUNDING_BOX_OVERLAY_BUTTON
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.2.03-workspace-control.json",
                                    (r, a, l) -> SliceRegistry.WORKSPACE_CONTROL
                                            .resolverFactory()
                                            .create(r, a, l))),
            "5.3.02",
                    List.of(
                            new Slice(
                                    "cubism-5.3.02-project-workspace.json",
                                    (r, a, l) -> SliceRegistry.PROJECT_WORKSPACE
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.02-editor-model.json",
                                    (r, a, l) -> SliceRegistry.EDITOR_MODEL
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.02-ui-main-toolbar.json",
                                    (r, a, l) -> SliceRegistry.MAIN_TOOLBAR
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.02-ui-embedded-panel.json",
                                    (r, a, l) -> SliceRegistry.EMBEDDED_PANEL
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.02-ui-top-menu.json",
                                    (r, a, l) -> SliceRegistry.TOP_MENU
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.02-ui-bounding-box-overlay.json",
                                    (r, a, l) -> SliceRegistry.BOUNDING_BOX_OVERLAY_BUTTON
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.02-workspace-control.json",
                                    (r, a, l) -> SliceRegistry.WORKSPACE_CONTROL
                                            .resolverFactory()
                                            .create(r, a, l))),
            "5.3.03",
                    List.of(
                            new Slice(
                                    "cubism-5.3.03-project-workspace.json",
                                    (r, a, l) -> SliceRegistry.PROJECT_WORKSPACE
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.03-editor-model.json",
                                    (r, a, l) -> SliceRegistry.EDITOR_MODEL
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.03-ui-main-toolbar.json",
                                    (r, a, l) -> SliceRegistry.MAIN_TOOLBAR
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.03-ui-embedded-panel.json",
                                    (r, a, l) -> SliceRegistry.EMBEDDED_PANEL
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.03-ui-top-menu.json",
                                    (r, a, l) -> SliceRegistry.TOP_MENU
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.03-ui-bounding-box-overlay.json",
                                    (r, a, l) -> SliceRegistry.BOUNDING_BOX_OVERLAY_BUTTON
                                            .resolverFactory()
                                            .create(r, a, l)),
                            new Slice(
                                    "cubism-5.3.03-workspace-control.json",
                                    (r, a, l) -> SliceRegistry.WORKSPACE_CONTROL
                                            .resolverFactory()
                                            .create(r, a, l))));

    @Test
    void everyPackagedProductionRecordVerifiesAgainstTheExactArtifact() throws Exception {
        Assumptions.assumeTrue(
                Files.isDirectory(ARTIFACTS_ROOT),
                "TURBOISM_EXACT_ARTIFACTS_DIR is not set to the reviewed cubism-ref root; "
                        + "exact-artifact record verification skipped (not a readiness gate).");
        for (Map.Entry<String, List<Slice>> profile : PRODUCTION_RECORDS.entrySet()) {
            final String profileId = profile.getKey();
            final Path jars = ARTIFACTS_ROOT.resolve("Cubism-" + profileId).resolve("jars");
            Assumptions.assumeTrue(
                    Files.isDirectory(jars), "Exact artifact jars directory is missing for profile " + profileId);
            final Path artifact = jars.resolve("Live2D_Cubism.jar");
            Assumptions.assumeTrue(Files.isRegularFile(artifact), "Exact artifact is missing for profile " + profileId);
            try (URLClassLoader hostLoader = hostClassLoader(jars)) {
                for (Slice slice : profile.getValue()) {
                    final Path record = RECORDS.resolve(slice.recordFile());
                    final VerifiedMemberResolver resolver = slice.factory().create(record, artifact, hostLoader);
                    assertNotNull(resolver, "resolver must be created for " + slice.recordFile());
                    if (slice.recordFile().endsWith("-ui-bounding-box-overlay.json")) {
                        verifyOverlayTransformation(hostLoader, resolver);
                    }
                }
            }
        }
    }

    private static void verifyOverlayTransformation(
            final URLClassLoader hostLoader, final VerifiedMemberResolver resolver) throws IOException {
        final var update = resolver.verifiedSelector("cubism.ui-bounding-box-overlay.bounding-box.update");
        final var setup = resolver.verifiedSelector("cubism.ui-bounding-box-overlay.bounding-box.setup-button");
        final var times = resolver.verifiedSelector("cubism.ui-bounding-box-overlay.vector.times");
        final var plus = resolver.verifiedSelector("cubism.ui-bounding-box-overlay.vector.plus");
        final String classResource = update.ownerInternalName() + ".class";
        final byte[] original;
        try (var input = hostLoader.getResourceAsStream(classResource)) {
            assertNotNull(input, "exact overlay owner bytes must be readable");
            original = input.readAllBytes();
        }
        final byte[] transformed = new BoundingBoxOverlayButtonUpdateTransformer(hostLoader, update, setup, times, plus)
                .transform(null, hostLoader, update.ownerInternalName(), null, null, original);
        assertNotNull(transformed, "exact overlay owner must match the reviewed native setup shape");
        assertFalse(
                new String(transformed, StandardCharsets.ISO_8859_1).contains("dev/turboism/"),
                "transformed host bytecode must remain loader-neutral");
    }

    private static URLClassLoader hostClassLoader(final Path jars) throws IOException {
        try (Stream<Path> paths = Files.list(jars)) {
            final List<Path> jarPaths = paths.filter(
                            path -> path.getFileName().toString().endsWith(".jar"))
                    .sorted(Comparator.comparing(path -> {
                        // The reviewed Live2D_Cubism.jar must win owner resolution: the 5.3.02
                        // directory also ships Live2D_Cubism_ANGLE.jar, an alternate binary that
                        // duplicates the same com.live2d classes. The production app classpath
                        // loads from the reviewed artifact, and attestation requires the defining
                        // code source to equal it.
                        return path.getFileName().toString().equals("Live2D_Cubism.jar") ? 0 : 1;
                    }))
                    .toList();
            final URL[] urls = new URL[jarPaths.size()];
            for (int index = 0; index < jarPaths.size(); index++) {
                urls[index] = jarPaths.get(index).toUri().toURL();
            }
            // Isolated (parent=null) host classloader: the test classpath contains fake host
            // classes (testframework), and parent-first delegation would resolve com.live2d
            // owners to the fake definitions and fail code-source attestation. Production uses
            // the real Cubism app classloader, which has no such shadowing.
            return new URLClassLoader(urls, null);
        }
    }
}
