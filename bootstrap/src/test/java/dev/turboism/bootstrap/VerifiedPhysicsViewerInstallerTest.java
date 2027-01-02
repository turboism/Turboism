package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTarget;
import dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerBridge;
import dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerTarget;
import dev.turboism.bootstrap.installer.physics.VerifiedPhysicsViewerInstaller;
import dev.turboism.bootstrap.installer.warp.VerifiedWarpDeformEditAccelerationInstaller;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies the admission gates and the preference wiring of the physics-viewer installer. */
@ReviewedCubismArtifactTest
class VerifiedPhysicsViewerInstallerTest {

    private static final Path MISSING_ARTIFACT = Path.of("missing-cubism-host.jar");
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String JAR_PROPERTY = "turboism.test.cubismEditorJar";
    private static final List<Path> FALLBACK_ARTIFACT_ROOTS = List.of(
            Path.of(System.getProperty("user.home"), ARTIFACTS_DIR_NAME), ReviewedCubismArtifactTestPaths.root());
    private static final int MINIMUM_JVM_FEATURE = 17;
    private static final int SUPPORTED_JVM_FEATURE = 21;
    private static final int UNSUPPORTED_JVM_FEATURE = 16;

    @TempDir
    Path home;

    private String previousPreference;

    @AfterEach
    void restorePreference() {
        if (previousPreference == null) {
            System.clearProperty(PhysicsViewerBridge.ENABLE_PROPERTY);
        } else {
            System.setProperty(PhysicsViewerBridge.ENABLE_PROPERTY, previousPreference);
        }
        PhysicsViewerBridge.setConfiguredDefault(true);
    }

    @Test
    void rejectsUnrequestedSafeModeDisabledHookAndUnboundArtifact() throws Exception {
        final RuntimeStartupConfig normal = new RuntimeStartupConfig(false, false, false, false);
        assertFalse(VerifiedPhysicsViewerInstaller.admitted(MISSING_ARTIFACT, normal, false, MINIMUM_JVM_FEATURE));
        assertFalse(VerifiedPhysicsViewerInstaller.admitted(
                MISSING_ARTIFACT, new RuntimeStartupConfig(true, false, false, false), true, MINIMUM_JVM_FEATURE));
        assertFalse(VerifiedPhysicsViewerInstaller.admitted(
                MISSING_ARTIFACT,
                new RuntimeStartupConfig(
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        Set.of(VerifiedPhysicsViewerInstaller.HOOK_ID)),
                true,
                MINIMUM_JVM_FEATURE));
        assertFalse(VerifiedPhysicsViewerInstaller.admitted(MISSING_ARTIFACT, normal, true, UNSUPPORTED_JVM_FEATURE));
        assertFalse(VerifiedPhysicsViewerInstaller.admitted(MISSING_ARTIFACT, normal, true, MINIMUM_JVM_FEATURE));
    }

    @Test
    void admitsAvailableReviewedCubismArtifacts() throws Exception {
        int checked = 0;
        int admittedCount = 0;
        int rejectedCount = 0;
        final RuntimeStartupConfig normal = new RuntimeStartupConfig(false, false, false, false);
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path jar = findLocalJar(version);
            if (jar == null) {
                continue;
            }
            checked++;
            final boolean expectAdmitted =
                    PhysicsViewerTarget.of(HostArtifactDigest.from(jar)).isPresent();
            if (expectAdmitted) {
                assertTrue(
                        VerifiedPhysicsViewerInstaller.admitted(jar, normal, true, MINIMUM_JVM_FEATURE),
                        "expected admission for Cubism " + version);
                assertTrue(
                        VerifiedPhysicsViewerInstaller.admitted(jar, normal, true, SUPPORTED_JVM_FEATURE),
                        "expected admission on JVM 21 for Cubism " + version);
                admittedCount++;
            } else {
                assertFalse(
                        VerifiedPhysicsViewerInstaller.admitted(jar, normal, true, MINIMUM_JVM_FEATURE),
                        "expected admission rejection for Cubism " + version);
                assertFalse(
                        VerifiedPhysicsViewerInstaller.admitted(jar, normal, true, SUPPORTED_JVM_FEATURE),
                        "expected admission rejection on JVM 21 for Cubism " + version);
                rejectedCount++;
            }
        }
        assumeTrue(checked > 0, "no local reviewed Cubism JARs present");
        assertTrue(admittedCount > 0, "expected at least one admitted reviewed Cubism artifact");
        if (checked == ReviewedHostArtifacts.reviewedCubismVersions().size()) {
            assertTrue(rejectedCount > 0, "expected at least one rejected reviewed Cubism artifact");
        }
    }

    @Test
    void bracketsTheUmbrellaPreferenceAndTheValidationOverride() {
        previousPreference = System.getProperty(PhysicsViewerBridge.ENABLE_PROPERTY);
        System.clearProperty(PhysicsViewerBridge.ENABLE_PROPERTY);
        System.clearProperty(PhysicsViewerBridge.VALIDATION_PROPERTY);
        try {
            PhysicsViewerBridge.setConfiguredDefault(true);
            assertTrue(PhysicsViewerBridge.isEnabled());

            System.setProperty(PhysicsViewerBridge.VALIDATION_PROPERTY, "false");
            assertFalse(PhysicsViewerBridge.refreshEnabled());

            System.clearProperty(PhysicsViewerBridge.VALIDATION_PROPERTY);
            System.setProperty(PhysicsViewerBridge.ENABLE_PROPERTY, "false");
            assertFalse(PhysicsViewerBridge.refreshEnabled());

            System.setProperty(PhysicsViewerBridge.VALIDATION_PROPERTY, "true");
            assertTrue(PhysicsViewerBridge.refreshEnabled());
        } finally {
            System.clearProperty(PhysicsViewerBridge.VALIDATION_PROPERTY);
        }
    }

    @Test
    void sharesTheUmbrellaEditAccelerationPreferenceAndHookIdentity() {
        assertEquals(EditDragResponsivenessTarget.ENABLE_PROPERTY, PhysicsViewerBridge.ENABLE_PROPERTY);
        assertEquals(VerifiedWarpDeformEditAccelerationInstaller.HOOK_ID, VerifiedPhysicsViewerInstaller.HOOK_ID);
        assertEquals(PhysicsViewerTarget.EXPECTED_MATCHES, VerifiedPhysicsViewerInstaller.EXPECTED_MATCHES);
        assertEquals(PhysicsViewerTarget.EXPECTED_OWNERS, VerifiedPhysicsViewerInstaller.EXPECTED_OWNERS);
    }

    private static Path findLocalJar(final String version) {
        final String singleProp = System.getProperty(JAR_PROPERTY);
        if (singleProp != null && !singleProp.isBlank()) {
            final Path candidate = Path.of(singleProp);
            if (Files.isRegularFile(candidate) && candidate.toString().contains(version)) {
                return candidate;
            }
        }
        for (final Path root : FALLBACK_ARTIFACT_ROOTS) {
            final Path candidate = ReviewedCubismArtifactTestPaths.jar(root, version);
            if (candidate != null && Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }
}
