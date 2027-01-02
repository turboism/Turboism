package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class IncrementalOptInDefaultTest {
    @Test
    void onlyExplicitTrueEnablesExperimentalIncrementalUpdates() {
        String property = IncrementalUpdateBridge.ENABLE_PROPERTY;
        String previous = System.getProperty(property);
        try {
            System.clearProperty(property);
            IncrementalUpdateBridge.refreshFlags();
            assertFalse(
                    IncrementalUpdateBridge.flagEnabled(),
                    "unreviewed incremental correctness must not become the default");
            for (String disabled : new String[] {"false", "", "invalid", "1"}) {
                System.setProperty(property, disabled);
                IncrementalUpdateBridge.refreshFlags();
                assertFalse(IncrementalUpdateBridge.flagEnabled(), disabled);
            }
            System.setProperty(property, "true");
            IncrementalUpdateBridge.refreshFlags();
            assertTrue(IncrementalUpdateBridge.flagEnabled());
        } finally {
            if (previous == null) System.clearProperty(property);
            else System.setProperty(property, previous);
            IncrementalUpdateBridge.refreshFlags();
        }
    }
}
