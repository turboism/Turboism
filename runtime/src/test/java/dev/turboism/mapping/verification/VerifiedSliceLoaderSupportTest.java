package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedSliceLoaderSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedSliceLoaderSupportTest {

    private static final String VERIFICATION_DIR_PROPERTY = "turboism.test.verificationDir";
    private static final String REVIEWED_VERSION = "5.3.05";

    @TempDir
    Path temporary;

    @Test
    void loadsFromVerificationDirFallbackCachesHitsAndIsolatesSlices() {
        final Path verificationDir =
                EditorSelectorContractTestPaths.projectRoot().resolve("build/generated/verification");
        final VerifiedMemberResolver editorResolver = editorResolver(REVIEWED_VERSION);

        withVerificationDir(verificationDir, () -> {
            final Optional<VerifiedMemberResolver> deformerFirst =
                    DeformerLifecycleSliceLoader.resolveFor(editorResolver);
            final Optional<VerifiedMemberResolver> swingFirst =
                    EditorSwingHistorySliceLoader.resolveFor(editorResolver);

            assertTrue(deformerFirst.isPresent(), "deformer-lifecycle record should load from verificationDir");
            assertTrue(swingFirst.isPresent(), "editor-swing-history record should load from verificationDir");
            assertNotSame(
                    deformerFirst.orElseThrow(),
                    swingFirst.orElseThrow(),
                    "independent slices must not share cached resolvers");
            assertTrue(DeformerLifecycleVerificationManifest.CAPABILITY_IDS.stream()
                    .allMatch(capability -> deformerFirst
                            .orElseThrow()
                            .authorizesFeature(
                                    DeformerLifecycleVerificationManifest.ADAPTER_SLICE_ID,
                                    capability,
                                    DeformerLifecycleVerificationManifest.REQUIRED_ALIASES)));
            assertTrue(swingFirst
                    .orElseThrow()
                    .authorizesFeature(
                            EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                            EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                            EditorSwingHistorySliceLoader.REQUIRED_INGRESS_ALIASES));

            // Clearing the fallback directory proves subsequent resolveFor calls hit each slice's cache.
            withVerificationDir(null, () -> {
                final Optional<VerifiedMemberResolver> deformerCached =
                        DeformerLifecycleSliceLoader.resolveFor(editorResolver);
                final Optional<VerifiedMemberResolver> swingCached =
                        EditorSwingHistorySliceLoader.resolveFor(editorResolver);

                assertTrue(deformerCached.isPresent());
                assertTrue(swingCached.isPresent());
                assertSame(deformerFirst.orElseThrow(), deformerCached.orElseThrow());
                assertSame(swingFirst.orElseThrow(), swingCached.orElseThrow());
            });
        });
    }

    @Test
    void failsClosedForUnreviewedAndBlankVersions() {
        final Path verificationDir =
                EditorSelectorContractTestPaths.projectRoot().resolve("build/generated/verification");
        final ClassLoader classLoader = getClass().getClassLoader();

        withVerificationDir(verificationDir, () -> {
            assertEquals(Optional.empty(), DeformerLifecycleSliceLoader.loadForVersion("9.9.99", classLoader));
            assertEquals(Optional.empty(), DeformerLifecycleSliceLoader.loadForVersion("   ", classLoader));
            assertEquals(Optional.empty(), EditorSwingHistorySliceLoader.loadForVersion("9.9.99", classLoader));
            assertEquals(Optional.empty(), EditorSwingHistorySliceLoader.loadForVersion("", classLoader));

            final VerifiedMemberResolver unreviewedEditor = editorResolver("9.9.99");
            assertEquals(Optional.empty(), DeformerLifecycleSliceLoader.resolveFor(unreviewedEditor));
            assertEquals(Optional.empty(), EditorSwingHistorySliceLoader.resolveFor(unreviewedEditor));
        });
    }

    @Test
    void failsClosedWhenRecordIsMissingOrCorrupted() throws Exception {
        final ClassLoader classLoader = getClass().getClassLoader();
        final Path emptyDir = Files.createDirectory(temporary.resolve("empty"));

        withVerificationDir(emptyDir, () -> {
            assertEquals(Optional.empty(), DeformerLifecycleSliceLoader.loadForVersion(REVIEWED_VERSION, classLoader));
            assertEquals(Optional.empty(), EditorSwingHistorySliceLoader.loadForVersion(REVIEWED_VERSION, classLoader));
        });

        final Path corruptDir = Files.createDirectory(temporary.resolve("corrupt"));
        Files.writeString(corruptDir.resolve("cubism-" + REVIEWED_VERSION + "-deformer-lifecycle.json"), "{not-json");
        Files.writeString(
                corruptDir.resolve("cubism-" + REVIEWED_VERSION + "-editor-swing-history.json"),
                "{\"schemaVersion\": 1}");

        withVerificationDir(corruptDir, () -> {
            assertEquals(Optional.empty(), DeformerLifecycleSliceLoader.loadForVersion(REVIEWED_VERSION, classLoader));
            assertEquals(Optional.empty(), EditorSwingHistorySliceLoader.loadForVersion(REVIEWED_VERSION, classLoader));
        });
    }

    @Test
    void failsClosedWhenRequiredAliasIsMissingOrSliceDoesNotAuthorizeFeatureSet() throws Exception {
        final Path sourceRecord = EditorSelectorContractTestPaths.projectRoot()
                .resolve("build/generated/verification/cubism-" + REVIEWED_VERSION + "-deformer-lifecycle.json");
        final ObjectMapper mapper = new ObjectMapper();
        final ClassLoader classLoader = getClass().getClassLoader();

        // Remove one required alias from the selectors array.
        final Path missingAliasDir = Files.createDirectory(temporary.resolve("missing-alias"));
        final ObjectNode missingAliasTree = (ObjectNode) mapper.readTree(sourceRecord.toFile());
        final ArrayNode selectors = (ArrayNode) missingAliasTree.get("selectors");
        selectors.remove(0);
        mapper.writeValue(
                missingAliasDir
                        .resolve("cubism-" + REVIEWED_VERSION + "-deformer-lifecycle.json")
                        .toFile(),
                missingAliasTree);

        withVerificationDir(
                missingAliasDir,
                () -> assertEquals(
                        Optional.empty(), DeformerLifecycleSliceLoader.loadForVersion(REVIEWED_VERSION, classLoader)));

        // Change adapterSliceId so VerifiedAccessPlan.authorizesFeatureSet rejects the record.
        final Path wrongSliceDir = Files.createDirectory(temporary.resolve("wrong-slice"));
        final ObjectNode wrongSliceTree = (ObjectNode) mapper.readTree(sourceRecord.toFile());
        wrongSliceTree.put("adapterSliceId", "adapter.cubism.unrelated-slice");
        mapper.writeValue(
                wrongSliceDir
                        .resolve("cubism-" + REVIEWED_VERSION + "-deformer-lifecycle.json")
                        .toFile(),
                wrongSliceTree);

        withVerificationDir(
                wrongSliceDir,
                () -> assertEquals(
                        Optional.empty(), DeformerLifecycleSliceLoader.loadForVersion(REVIEWED_VERSION, classLoader)));
    }

    @Test
    void rejectsNullArguments() {
        final ClassLoader classLoader = getClass().getClassLoader();
        assertThrows(NullPointerException.class, () -> DeformerLifecycleSliceLoader.resolveFor(null));
        assertThrows(NullPointerException.class, () -> DeformerLifecycleSliceLoader.loadForVersion(null, classLoader));
        assertThrows(
                NullPointerException.class, () -> DeformerLifecycleSliceLoader.loadForVersion(REVIEWED_VERSION, null));
        assertThrows(NullPointerException.class, () -> EditorSwingHistorySliceLoader.resolveFor(null));
        assertThrows(NullPointerException.class, () -> EditorSwingHistorySliceLoader.loadForVersion(null, classLoader));
        assertThrows(
                NullPointerException.class, () -> EditorSwingHistorySliceLoader.loadForVersion(REVIEWED_VERSION, null));
    }

    @Test
    void supportHandlesNullReviewedVersionsSupplierResultFailClosed() {
        final VerifiedSliceLoaderSupport support = new VerifiedSliceLoaderSupport(
                "-deformer-lifecycle.json",
                DeformerLifecycleVerificationManifest.ADAPTER_SLICE_ID,
                DeformerLifecycleVerificationManifest.CAPABILITY_IDS,
                DeformerLifecycleVerificationManifest.REQUIRED_ALIASES,
                () -> null);

        assertEquals(
                Optional.empty(),
                support.loadForVersion(REVIEWED_VERSION, getClass().getClassLoader()));
    }

    private static VerifiedMemberResolver editorResolver(final String cubismVersion) {
        return TestVerifiedResolvers.create(
                cubismVersion,
                "adapter.cubism.editor-model",
                Set.of("cubism.editor-model.read"),
                List.of(StaticSelector.classSelector("cubism.editor-model.fixture", "java/lang/Object")),
                VerifiedSliceLoaderSupportTest.class.getClassLoader());
    }

    private static void withVerificationDir(final Path dir, final Runnable action) {
        final String previous = System.getProperty(VERIFICATION_DIR_PROPERTY);
        try {
            if (dir == null) {
                System.clearProperty(VERIFICATION_DIR_PROPERTY);
            } else {
                System.setProperty(VERIFICATION_DIR_PROPERTY, dir.toString());
            }
            action.run();
        } finally {
            if (previous == null) {
                System.clearProperty(VERIFICATION_DIR_PROPERTY);
            } else {
                System.setProperty(VERIFICATION_DIR_PROPERTY, previous);
            }
        }
    }
}
