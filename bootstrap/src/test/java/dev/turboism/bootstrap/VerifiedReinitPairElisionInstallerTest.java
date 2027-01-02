package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.bootstrap.installer.modelupdate.VerifiedReinitPairElisionInstaller;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;

@ReviewedCubismArtifactTest
class VerifiedReinitPairElisionInstallerTest {
    private static final Path MISSING_ARTIFACT = Path.of("missing-cubism-host.jar");

    @Test
    void rejectsUnrequestedSafeModeDisabledHookAndUnboundArtifact() {
        var config = new RuntimeStartupConfig(false, false, false, false);
        assertFalse(VerifiedReinitPairElisionInstaller.admitted(MISSING_ARTIFACT, config, false));
        assertFalse(VerifiedReinitPairElisionInstaller.admitted(
                MISSING_ARTIFACT, new RuntimeStartupConfig(true, false, false, false), true));
        assertFalse(VerifiedReinitPairElisionInstaller.admitted(
                MISSING_ARTIFACT,
                new RuntimeStartupConfig(
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        Set.of(VerifiedReinitPairElisionInstaller.HOOK_ID)),
                true));
        assertFalse(
                VerifiedReinitPairElisionInstaller.admitted(MISSING_ARTIFACT, config, true),
                "an artifact without a reviewed CModel contract must not admit");
    }

    @Test
    void admitsRequestedArtifactWhoseCModelMatchesAReviewedContract() {
        final Path artifact = System.getProperty("turboism.test.cubismEditorJar") == null
                ? null
                : Path.of(System.getProperty("turboism.test.cubismEditorJar"));
        assumeTrue(
                artifact != null && Files.isRegularFile(artifact),
                "no turboism.test.cubismEditorJar evidence supplied");
        assertTrue(VerifiedReinitPairElisionInstaller.admitted(
                artifact, new RuntimeStartupConfig(false, false, false, false), true));
    }

    @Test
    void reinitPairElisionInstallsBeforeRuntimeStartup() throws Exception {
        NativeOptimizationStartupOrder.assertBeforeRuntime();
    }
}
