package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.config.RuntimeStartupConfig;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AnimationBakingHookContributorTest {

    @AfterEach
    void tearDown() {
        System.clearProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        System.clearProperty(AnimationBakingBridge.ENABLE_PROPERTY);
        AnimationBakingBridge.unpublish();
        AnimationBakingBridge.resetForTesting();
    }

    @Test
    void declaresPremainPhaseAndStableIdentity() {
        final AnimationBakingHookContributor contributor = new AnimationBakingHookContributor();
        assertEquals("TURBOISM_ANIMATION_BAKING", contributor.id());
        assertEquals("cubism.animation.baking", contributor.policyId());
        assertEquals(HookContributor.Phase.PREMAIN, contributor.phase());
        assertTrue(contributor.closesOnProcessExit());
    }

    @Test
    void respectsPolicyKillSwitchAndValidationOverride(@TempDir final Path home) {
        final RuntimeStartupConfig enabledPolicy =
                new RuntimeStartupConfig(false, false, false, false, false, false, false, Set.of());
        assertTrue(AnimationBakingHookContributor.enabled(enabledPolicy, home));

        final RuntimeStartupConfig disabledPolicy = new RuntimeStartupConfig(
                false, false, false, false, false, false, false, Set.of(AnimationBakingHookContributor.HOOK_POLICY_ID));
        assertFalse(AnimationBakingHookContributor.enabled(disabledPolicy, home));

        System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "true");
        assertTrue(AnimationBakingHookContributor.enabled(disabledPolicy, home));

        System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "false");
        assertFalse(AnimationBakingHookContributor.enabled(enabledPolicy, home));
    }
}
