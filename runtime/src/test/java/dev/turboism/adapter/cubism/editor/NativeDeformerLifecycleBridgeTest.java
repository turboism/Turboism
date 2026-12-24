package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.DeformerLifecycleSliceLoader;
import dev.turboism.mapping.verification.DeformerLifecycleVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class NativeDeformerLifecycleBridgeTest {

    private static final String VERIFICATION_DIR_PROP = "turboism.test.verificationDir";
    private static String previousVerificationDir;

    @BeforeAll
    static void configureVerificationDir() {
        previousVerificationDir = System.getProperty(VERIFICATION_DIR_PROP);
        if (previousVerificationDir == null || previousVerificationDir.isBlank()) {
            Path dir = Path.of("build/generated/verification").toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                dir = Path.of("../build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
            }
            System.setProperty(VERIFICATION_DIR_PROP, dir.toString());
        }
    }

    @AfterAll
    static void restoreVerificationDir() {
        if (previousVerificationDir == null) {
            System.clearProperty(VERIFICATION_DIR_PROP);
        } else {
            System.setProperty(VERIFICATION_DIR_PROP, previousVerificationDir);
        }
    }

    private static final List<String> ALL_REVIEWED_VERSIONS = List.of(
            "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
            "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04",
            "5.3.05");

    @Test
    void sliceLoaderLoadsAllReviewedVersionsWithExpectedVersionGatedAliases() {
        final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
        for (final String version : ALL_REVIEWED_VERSIONS) {
            final Optional<VerifiedMemberResolver> loaded = DeformerLifecycleSliceLoader.loadForVersion(version, cl);
            assertTrue(loaded.isPresent(), "Expected deformer-lifecycle slice to load for " + version);
            final VerifiedMemberResolver resolver = loaded.get();

            for (final String alias : DeformerLifecycleVerificationManifest.REQUIRED_ALIASES) {
                assertTrue(resolver.hasAlias(alias), "Missing base alias " + alias + " for " + version);
            }

            final boolean is51OrLater = !version.startsWith("5.0.");
            final boolean is52OrLater = version.startsWith("5.2.") || version.startsWith("5.3.");
            final boolean is53OrLater = version.startsWith("5.3.");

            assertAllAliases(resolver, DeformerLifecycleVerificationManifest.AUTO_CREATE_ALIASES, is51OrLater, version);
            assertAllAliases(
                    resolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, is52OrLater, version);
            assertAllAliases(
                    resolver, DeformerLifecycleVerificationManifest.SMART_EXPAND_ALIASES, is53OrLater, version);
            assertAllAliases(
                    resolver, DeformerLifecycleVerificationManifest.ROTATION_PARAM_V50_ALIASES, !is53OrLater, version);
            assertAllAliases(
                    resolver, DeformerLifecycleVerificationManifest.ROTATION_PARAM_V53_ALIASES, is53OrLater, version);
        }
    }

    @Test
    void unsupportedVersionsFailClosedBeforeOpeningTransaction() {
        final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
        final VerifiedMemberResolver editorResolver = dummyEditorResolver(cl);
        final VerifiedMemberResolver v50 =
                DeformerLifecycleSliceLoader.loadForVersion("5.0.00", cl).orElseThrow();
        final VerifiedMemberResolver v51 =
                DeformerLifecycleSliceLoader.loadForVersion("5.1.03", cl).orElseThrow();
        final VerifiedMemberResolver v52 =
                DeformerLifecycleSliceLoader.loadForVersion("5.2.03", cl).orElseThrow();

        // 5.0.00: autoCreate, originalShape (inspect/restore/update/delete), smartExpand all fail closed.
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.autoCreate(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        Map.of(new ArtMeshId("ArtMesh1"), AutoDeformerSlot.FACE)));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.hasOriginalShapeWithLifecycle(v50, new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.restoreOriginalShape(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.updateOriginalShape(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.deleteOriginalShape(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.smartExpand(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object()));

        // 5.1.03: originalShape and smartExpand fail closed.
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.hasOriginalShapeWithLifecycle(v51, new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.smartExpand(
                        editorResolver,
                        v51,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object()));

        // 5.2.03: smartExpand fails closed.
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.smartExpand(
                        editorResolver,
                        v52,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object()));
    }

    @Test
    void argumentValidationRejectsInvalidInputsBeforeHostDispatch() {
        final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
        final VerifiedMemberResolver editorResolver = dummyEditorResolver(cl);
        final VerifiedMemberResolver v53 =
                DeformerLifecycleSliceLoader.loadForVersion("5.3.05", cl).orElseThrow();

        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.autoCreate(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.reshape(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object(),
                        0));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.reshape(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object(),
                        4));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.addRotationParameter(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "R1",
                        new Object(),
                        "   ",
                        new ParameterId("ParamRot"),
                        30.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.addRotationParameter(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "R1",
                        new Object(),
                        "Rot",
                        new ParameterId("ParamRot"),
                        0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.addRotationParameter(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "R1",
                        new Object(),
                        "Rot",
                        new ParameterId("ParamRot"),
                        Float.NaN));
    }

    private static void assertAllAliases(
            final VerifiedMemberResolver resolver,
            final Set<String> aliases,
            final boolean expectedPresent,
            final String version) {
        for (final String alias : aliases) {
            if (expectedPresent) {
                assertTrue(resolver.hasAlias(alias), "Expected alias " + alias + " to be present for " + version);
            } else {
                assertFalse(resolver.hasAlias(alias), "Expected alias " + alias + " to be absent for " + version);
            }
        }
    }

    private static VerifiedMemberResolver dummyEditorResolver(final ClassLoader cl) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "fixture",
                Set.of("cubism.editor-model.objects.read"),
                Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                List.of(EditorTestFixtures.method(
                        "cubism.editor-model.objects.read.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                cl);
    }
}
