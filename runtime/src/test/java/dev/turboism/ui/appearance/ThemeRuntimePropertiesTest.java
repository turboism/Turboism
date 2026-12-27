package dev.turboism.ui.appearance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Tests for {@link ThemeRuntimeProperties} in-memory publication state and serialized off-EDT I/O. */
class ThemeRuntimePropertiesTest {

    @AfterEach
    void tearDown() {
        ThemeRuntimeProperties.setIoThreadObserverForTest(null);
        ThemeRuntimeProperties.delete();
    }

    @Test
    void isPublishedReadsInMemoryStateWithoutFilesystemStatCalls() throws Exception {
        final AtomicInteger ioOps = new AtomicInteger();
        ThemeRuntimeProperties.setIoThreadObserverForTest(thread -> ioOps.incrementAndGet());
        ThemeRuntimeProperties.delete();
        ioOps.set(0);

        // Even if a stale file exists externally on disk, isPublished() reflects the authoritative
        // in-memory state and never triggers filesystem I/O.
        Files.writeString(ThemeRuntimeProperties.path(), "Panel.background=#000000\n", StandardCharsets.UTF_8);
        for (int i = 0; i < 1_000; i++) {
            assertFalse(ThemeRuntimeProperties.isPublished());
        }
        assertEquals(0, ioOps.get(), "isPublished() must not invoke any disk I/O");

        ThemeRuntimeProperties.enqueueWrite(Map.of("Panel.background", "#112233"));
        for (int i = 0; i < 1_000; i++) {
            assertTrue(ThemeRuntimeProperties.isPublished());
        }
        assertTrue(ThemeRuntimeProperties.flush());
        assertTrue(Files.exists(ThemeRuntimeProperties.path()));
    }

    @Test
    void rapidAlternatingWritesAndDeletesConvergeToFinalStateOffEdt() throws Exception {
        final List<String> ioThreadNames = Collections.synchronizedList(new ArrayList<>());
        ThemeRuntimeProperties.setIoThreadObserverForTest(thread -> ioThreadNames.add(thread.getName()));

        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 50; i++) {
                ThemeRuntimeProperties.enqueueWrite(Map.of("Panel.background", String.format("#0000%02X", i)));
                ThemeRuntimeProperties.enqueueDelete();
            }
        });
        assertFalse(ThemeRuntimeProperties.isPublished());
        assertTrue(ThemeRuntimeProperties.flush());
        assertFalse(
                Files.exists(ThemeRuntimeProperties.path()),
                "an older queued write must never overwrite a newer delete");

        final Map<String, String> ordered = new LinkedHashMap<>();
        ordered.put("Panel.background", "#112233");
        ordered.put("CubismCommon.blue", "#445566");
        SwingUtilities.invokeAndWait(() -> {
            ThemeRuntimeProperties.enqueueDelete();
            ThemeRuntimeProperties.enqueueWrite(ordered);
        });
        assertTrue(ThemeRuntimeProperties.isPublished());
        assertTrue(ThemeRuntimeProperties.flush());
        assertTrue(Files.exists(ThemeRuntimeProperties.path()));
        assertEquals(
                "Panel.background=#112233\nCubismCommon.blue=#445566\n",
                Files.readString(ThemeRuntimeProperties.path(), StandardCharsets.UTF_8));

        assertFalse(ioThreadNames.isEmpty());
        for (final String name : ioThreadNames) {
            assertEquals("turboism-theme-properties-io", name);
        }
    }
}
