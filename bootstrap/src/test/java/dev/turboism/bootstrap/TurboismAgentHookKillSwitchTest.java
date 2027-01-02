package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.turboism.bootstrap.pipeline.HookInstallPipeline;
import dev.turboism.bootstrap.pipeline.HookManifest;
import dev.turboism.bootstrap.pipeline.HookRegistry;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.WeaveRetransform;
import dev.turboism.config.RuntimeStartupConfig;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The agent's central startup-policy gate ({@link NativeOptimizationPolicy#startupPolicyRefusal})
 * covers every contributor the manifest registers: the {@code hooks.disabledIds}
 * kill switch always skips installation, and safe mode skips every contributor
 * not marked {@link HookContributor#requiredInSafeMode()}.
 */
final class TurboismAgentHookKillSwitchTest {

    /**
     * The manifest contributors permitted to install while safe mode is
     * active. Explicit on purpose: a contributor joins this set only after a
     * review concludes that skipping it would break plugin lifecycle
     * correctness or cleanup, so growing or shrinking it must be deliberate.
     */
    private static final Set<String> EXPECTED_SAFE_MODE_REQUIRED = Set.of("TURBOISM_PROJECT_LIFECYCLE_HOOK");

    private static List<HookContributor> manifestContributors() throws Exception {
        return HookManifest.load(TurboismAgentHookKillSwitchTest.class.getClassLoader());
    }

    private static RuntimeStartupConfig policy(final boolean safeMode, final Set<String> disabledIds) {
        return new RuntimeStartupConfig(safeMode, false, false, false, false, false, false, disabledIds);
    }

    private static HookEnvironment environment(final RuntimeStartupConfig policy) {
        return HookEnvironment.builder().startupPolicy(policy).build();
    }

    @Test
    void everyContributorIsSkippedWhenItsPolicyIdIsDisabled() throws Exception {
        for (final HookContributor contributor : manifestContributors()) {
            final HookEnvironment environment = environment(policy(false, Set.of(contributor.policyId())));
            assertNotNull(
                    NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment),
                    contributor.id() + " must honour hooks.disabledIds=" + contributor.policyId());
        }
    }

    @Test
    void disabledContributorNeverReachesInstall() throws Exception {
        // installPhaseHook refuses before admitted() and routes the skip through
        // the same capability-withdrawal path as an installation failure.
        final HookInstallPipeline pipeline = HookInstallPipeline.create(
                HookRegistry::new, message -> {}, message -> {}, WeaveRetransform.instrumentation());
        for (final HookContributor contributor : manifestContributors()) {
            final HookEnvironment environment = environment(policy(false, Set.of(contributor.policyId())));
            assertFalse(
                    pipeline.installPhaseHook(contributor, environment),
                    contributor.id() + " must not install while disabled");
        }
    }

    @Test
    void safeModeSkipsEveryNonEssentialContributor() throws Exception {
        final Set<String> requiredIds = manifestContributors().stream()
                .filter(HookContributor::requiredInSafeMode)
                .map(HookContributor::id)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        assertEquals(
                EXPECTED_SAFE_MODE_REQUIRED,
                requiredIds,
                "the safe-mode-required set changed; confirm the lifecycle justification before updating");
        for (final HookContributor contributor : manifestContributors()) {
            final HookEnvironment environment = environment(policy(true, Set.of()));
            if (contributor.requiredInSafeMode()) {
                assertNull(
                        NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment),
                        contributor.id() + " is required in safe mode");
            } else {
                assertNotNull(
                        NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment),
                        contributor.id() + " must be skipped in safe mode");
            }
        }
    }

    @Test
    void environmentSafeModeAloneSkipsNonEssentialContributors() throws Exception {
        for (final HookContributor contributor : manifestContributors()) {
            final HookEnvironment environment =
                    HookEnvironment.builder().safeMode(true).build();
            if (contributor.requiredInSafeMode()) {
                assertNull(
                        NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment),
                        contributor.id() + " is required in safe mode");
            } else {
                assertNotNull(
                        NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment),
                        contributor.id() + " must be skipped in safe mode");
            }
        }
    }

    @Test
    void essentialContributorsStillHonourTheKillSwitch() throws Exception {
        for (final HookContributor contributor : manifestContributors()) {
            if (!contributor.requiredInSafeMode()) {
                continue;
            }
            final HookEnvironment environment = environment(policy(true, Set.of(contributor.policyId())));
            assertNotNull(
                    NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment),
                    contributor.id() + " must honour hooks.disabledIds even in safe mode");
        }
    }

    @Test
    void enabledPolicyPermitsEveryContributor() throws Exception {
        for (final HookContributor contributor : manifestContributors()) {
            assertNull(
                    NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment(policy(false, Set.of()))),
                    contributor.id() + " must not be refused by an enabled policy");
        }
    }
}
