package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.config.RuntimeStartupConfig;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class TurboismAgentShaderUniformPolicyTest {
    static RuntimeStartupConfig policy(boolean safe, Set<String> disabled) {
        return new RuntimeStartupConfig(safe, false, false, false, false, false, false, disabled);
    }

    @Test
    void candidateRequiresExplicitRequest() {
        assertFalse(NativeOptimizationPolicy.shaderUniformAdmitted(policy(false, Set.of()), false));
        assertTrue(NativeOptimizationPolicy.shaderUniformAdmitted(policy(false, Set.of()), true));
    }

    @Test
    void safeModeDisabledHookAndMissingPolicyDecline() {
        assertFalse(NativeOptimizationPolicy.shaderUniformAdmitted(policy(true, Set.of()), true));
        assertFalse(
                NativeOptimizationPolicy.shaderUniformAdmitted(policy(false, Set.of("cubism.shader.uniform")), true));
        assertFalse(NativeOptimizationPolicy.shaderUniformAdmitted(null, true));
    }
}
