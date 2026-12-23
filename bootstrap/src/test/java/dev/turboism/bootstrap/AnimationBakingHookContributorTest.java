package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.config.RuntimeStartupConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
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
        assertEquals(5, VerifiedAnimationBakingInstaller.EXPECTED_OWNERS);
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
}
