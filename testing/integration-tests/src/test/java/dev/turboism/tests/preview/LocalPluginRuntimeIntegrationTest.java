package dev.turboism.tests.preview;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.kernel.LocalPluginRuntime;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

class LocalPluginRuntimeIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void loadsARealPluginJarAndIsolatesAnInvalidNeighbor() throws Exception {
        LocalPluginRuntimeLoadScenario.verify(temporaryDirectory);
    }

    @Test
    void hasPreviewPluginContextFactoryExtractionBoundary() throws Exception {
        final Class<?> factory = Class.forName(
                "dev.turboism.kernel.wiring.KernelPluginContextFactory",
                false,
                LocalPluginRuntime.class.getClassLoader());
        assertEquals("dev.turboism.kernel.wiring.KernelPluginContextFactory", factory.getName());
    }

    @Test
    @ResourceLock(PreviewContextServicesPluginJarFixture.MARKER_DIRECTORY_PROPERTY)
    void realPluginJarExposesPreviewContextServicesWithExactResults() throws Exception {
        PreviewContextServicesScenario.verify(temporaryDirectory);
    }
}
