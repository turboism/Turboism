package dev.turboism.distribution;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class PluginPathPolicyTest {
    @Test
    void allowsBundledCoreIoAndArchivePackages() {
        assertFalse(PluginPathPolicy.contamination("dev/turboism/core/io/Sha256.class", false));
        assertFalse(PluginPathPolicy.contamination("dev/turboism/core/io/AtomicFiles.class", false));
        assertFalse(PluginPathPolicy.contamination("dev/turboism/core/archive/StrictZipArchive.class", false));
        assertFalse(PluginPathPolicy.contamination("dev/turboism/core/archive/DeterministicZipWriter.class", false));
    }

    @Test
    void rejectsRuntimeCoreSubpackagesAndContaminatedCoreIoEntries() {
        assertTrue(PluginPathPolicy.contamination("dev/turboism/core/io/png/FastPngEncoder.class", false));
        assertTrue(PluginPathPolicy.contamination("dev/turboism/core/event/RuntimeEventBroker.class", false));
        assertTrue(PluginPathPolicy.contamination("dev/turboism/core/runtime/RuntimeScheduler.class", false));
        assertTrue(PluginPathPolicy.contamination("dev/turboism/core/io/internal/Secret.class", false));
        assertTrue(PluginPathPolicy.contamination("dev/turboism/core/archive/nested.jar", false));
    }
}
