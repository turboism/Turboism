package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.HostArtifactTestLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class NativeSkinningBridgeTest {
    @Test
    void unavailableHostAndInvalidChainsNeverStartAnEdit() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(NativeSkinningBridge.inspect().available());
            assertThrows(IllegalArgumentException.class, () -> NativeSkinningBridge.apply("mesh", List.of("root")));
        });
    }

    @Test
    void reviewedArtifactsLinkTheNonInteractiveEntryWithoutHostInitialization() throws Exception {
        final String root = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        assumeTrue(root != null);
        final Path archive = Path.of(root);
        for (String version : List.of("5.0.00", "5.2.00", "5.3.00", "5.3.03", "5.3.05")) {
            final Path directory = archive.resolve(version);
            assertTrue(Files.isDirectory(directory), version);
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final Class<?> core = Class.forName(NonInteractiveSkinningCore.OWNER.replace('/', '.'), false, loader);
                final var entry = NonInteractiveSkinningCore.resolve(core);
                assertEquals(6, entry.getParameterCount(), version);
                assertTrue(entry.getDeclaringClass().isHidden(), version);
                assertSame(entry, NonInteractiveSkinningCore.resolve(core));
                assertThrows(NoSuchMethodException.class, () -> NonInteractiveSkinningCore.generate(new byte[0]));
            }
        }
    }
}
