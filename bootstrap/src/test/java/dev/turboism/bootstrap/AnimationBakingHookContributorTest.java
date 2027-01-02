package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTransformer;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTarget;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTransformer;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTarget;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTransformer;
import dev.turboism.bootstrap.installer.lifecycle.VerifiedAnimationBakingInstaller;
import dev.turboism.bootstrap.policy.DeclarativeHookContributor;
import dev.turboism.bootstrap.policy.DeclarativeHooks;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.AgentOptions;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the declarative {@code @verified-animation-baking} contributor identity, phase,
 * preference/kill-switch/validation-override admission gates, and installer admission checks.
 */
final class AnimationBakingHookContributorTest {

    private static final Path MISSING_ARTIFACT = Path.of("missing-cubism-host.jar");

    @AfterEach
    void tearDown() {
        System.clearProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        System.clearProperty(AnimationBakingBridge.ENABLE_PROPERTY);
        AnimationBakingBridge.unpublish();
        AnimationBakingBridge.resetForTesting();
    }

    @Test
    void declaresHostResolvedPhaseAndStableIdentity() {
        final DeclarativeHooks.DeclarativeHook declared =
                DeclarativeHooks.byKey("verified-animation-baking").orElseThrow();
        final DeclarativeHookContributor contributor = DeclarativeHookContributor.of(declared);
        assertEquals("TURBOISM_ANIMATION_BAKING", contributor.id());
        assertEquals(VerifiedAnimationBakingInstaller.HOOK_ID, contributor.policyId());
        assertEquals("cubism.animation.baking", contributor.policyId());
        assertEquals(HookContributor.Phase.HOST_RESOLVED, contributor.phase());
        assertEquals(8, VerifiedAnimationBakingInstaller.EXPECTED_OWNERS);
    }

    @Test
    void respectsPreferencePolicyKillSwitchAndValidationOverride(@TempDir final Path home) throws Exception {
        final DeclarativeHooks.DeclarativeHook declared =
                DeclarativeHooks.byKey("verified-animation-baking").orElseThrow();
        final DeclarativeHookContributor contributor = DeclarativeHookContributor.of(declared);

        final HookEnvironment defaultEnv = HookEnvironment.builder()
                .options(AgentOptions.parse("home=" + home, home))
                .build();
        assertTrue(
                declared.preference().test(defaultEnv),
                "animationBaking preference defaults to true when unset in config.json");

        Files.writeString(home.resolve("config.json"), """
                {"format":"turboism.runtime.config","schemaVersion":1,"worktreeId":"baking-test","launcher":{"animationBaking":false}}
                """);
        final HookEnvironment disabledEnv = HookEnvironment.builder()
                .options(AgentOptions.parse("home=" + home, home))
                .build();
        assertFalse(declared.preference().test(disabledEnv));

        // Kill switch via startup policy refuses even when preference is enabled.
        final HookEnvironment killSwitchedEnv = HookEnvironment.builder()
                .options(AgentOptions.parse("home=" + home, home))
                .startupPolicy(new RuntimeStartupConfig(
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        Set.of(VerifiedAnimationBakingInstaller.HOOK_ID)))
                .build();
        assertNotNull(NativeOptimizationPolicy.startupPolicyRefusal(contributor, killSwitchedEnv));
        assertNull(NativeOptimizationPolicy.startupPolicyRefusal(contributor, defaultEnv));

        // Validation override forces preference in both directions.
        System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "true");
        assertTrue(declared.preference().test(disabledEnv));

        System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "false");
        assertFalse(declared.preference().test(defaultEnv));
    }

    @Test
    void installerRejectsUnrequestedSafeModeDisabledHookJvm16AndUnboundArtifact() throws Exception {
        final RuntimeStartupConfig normal = new RuntimeStartupConfig(false, false, false, false);
        assertFalse(VerifiedAnimationBakingInstaller.admitted(MISSING_ARTIFACT, normal, false, 17));
        assertFalse(VerifiedAnimationBakingInstaller.admitted(
                MISSING_ARTIFACT, new RuntimeStartupConfig(true, false, false, false), true, 17));
        assertFalse(VerifiedAnimationBakingInstaller.admitted(
                MISSING_ARTIFACT,
                new RuntimeStartupConfig(
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        Set.of(VerifiedAnimationBakingInstaller.HOOK_ID)),
                true,
                17));
        assertFalse(VerifiedAnimationBakingInstaller.admitted(MISSING_ARTIFACT, normal, true, 16));
        assertFalse(VerifiedAnimationBakingInstaller.admitted(MISSING_ARTIFACT, normal, true, 17));
    }

    @Test
    @ReviewedCubismArtifactTest
    void reviewedArtifactsAdmitAndWeaveAllEightOwnersAcrossAllTwentyOneReleases() throws Exception {
        final String root = System.getProperty(
                "turboism.cubismRefRoot", System.getenv().getOrDefault("TURBOISM_CUBISM_REF_ROOT", ""));
        assumeTrue(!root.isBlank(), "Set TURBOISM_CUBISM_REF_ROOT to verify against real Cubism JARs");

        final Path refRoot = Path.of(root);
        final RuntimeStartupConfig normal = new RuntimeStartupConfig(false, false, false, false);
        int verifiedReleases = 0;

        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            assertTrue(Files.isRegularFile(jarPath), "Missing reviewed Cubism JAR: " + jarPath);
            assertTrue(
                    VerifiedAnimationBakingInstaller.admitted(jarPath, normal, true, 17),
                    "VerifiedAnimationBakingInstaller must admit " + version);

            final AnimationBakingTarget bakingTarget =
                    AnimationBakingTarget.forReviewedVersion(version).orElseThrow();
            final EditDragResponsivenessTarget dragTarget =
                    EditDragResponsivenessTarget.forReviewedVersion(version).orElseThrow();
            final AnimationAccelerationTarget animTarget =
                    AnimationAccelerationTarget.forReviewedVersion(version).orElseThrow();

            final Set<String> allOwners = new LinkedHashSet<>();
            allOwners.addAll(bakingTarget.rewrittenOwners());
            allOwners.addAll(dragTarget.targetClasses());
            allOwners.addAll(animTarget.rewrittenOwners());

            final Map<String, byte[]> rawBytes = new LinkedHashMap<>();
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                for (final String owner : allOwners) {
                    final JarEntry entry = jar.getJarEntry(owner + ".class");
                    assertNotNull(entry, "Missing " + owner + " in " + version);
                    try (InputStream in = jar.getInputStream(entry)) {
                        rawBytes.put(owner, in.readAllBytes());
                    }
                }
            }

            final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
            final ProtectionDomain domain =
                    new ProtectionDomain(new CodeSource(jarPath.toUri().toURL(), (Certificate[]) null), null);

            final Map<String, byte[]> dragRefs = new LinkedHashMap<>();
            for (final String owner : dragTarget.targetClasses()) {
                dragRefs.put(owner, rawBytes.get(owner));
            }
            final Map<String, byte[]> animRefs = new LinkedHashMap<>();
            for (final String owner : animTarget.rewrittenOwners()) {
                animRefs.put(owner, rawBytes.get(owner));
            }
            final Map<String, byte[]> bakingRefs = new LinkedHashMap<>();
            for (final String owner : bakingTarget.rewrittenOwners()) {
                bakingRefs.put(owner, rawBytes.get(owner));
            }

            final EditDragResponsivenessTransformer drag =
                    new EditDragResponsivenessTransformer(loader, jarPath, dragRefs, dragTarget);
            final AnimationAccelerationTransformer anim =
                    new AnimationAccelerationTransformer(loader, jarPath, animRefs, animTarget);
            final AnimationBakingTransformer baking = new AnimationBakingTransformer(
                    loader,
                    jarPath,
                    bakingRefs,
                    bakingTarget,
                    VerifiedAnimationBakingInstaller.buildComposedShapes(bakingRefs, bakingTarget));

            for (final String owner : bakingTarget.rewrittenOwners()) {
                byte[] current = rawBytes.get(owner);
                if (dragTarget.targetClasses().contains(owner)) {
                    final byte[] afterDrag = drag.transform(null, loader, owner, null, domain, current);
                    if (afterDrag != null) {
                        current = afterDrag;
                    }
                }
                if (animTarget.rewrittenOwners().contains(owner)) {
                    final byte[] afterAnim = anim.transform(null, loader, owner, null, domain, current);
                    if (afterAnim != null) {
                        current = afterAnim;
                    }
                }
                final byte[] woven = baking.transform(null, loader, owner, null, domain, current);
                assertNotNull(woven, "AnimationBakingTransformer must weave " + owner + " for " + version);
                assertNull(
                        baking.failure(),
                        "AnimationBakingTransformer failure on " + owner + " for " + version + ": " + baking.failure());
                assertEquals(1, baking.matchesFor(owner), "Expected 1 class match on " + owner + " for " + version);
            }
            assertEquals(8, baking.transformedClasses(), "Expected all 8 owners transformed for " + version);
            assertEquals(
                    baking.expectedTotalSites(),
                    baking.transformedSites(),
                    "Expected all attested sites across 8 owners for " + version);
            assertTrue(
                    baking.transformedSites() >= 10,
                    "Expected >=10 rewritten sites across 8 owners for " + version + ", got "
                            + baking.transformedSites());
            verifiedReleases++;
        }
        assertEquals(
                ReviewedHostArtifacts.reviewedCubismVersions().size(),
                verifiedReleases,
                "Expected all reviewed Cubism releases to be verified");
    }
}
