package dev.turboism.plugin.mcp.domain.visual;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpCaptureStoreTest {

    private static McpCaptureStore.StoredCapture sampleCapture(
            final String id, final int width, final int height, final int argb) {
        final int[] pixels = new int[width * height];
        Arrays.fill(pixels, argb);
        final McpMeshRasterizer.ModelRoi roi = new McpMeshRasterizer.ModelRoi(0.0, 0.0, 100.0, 100.0);
        final McpMeshRasterizer.ViewTransform transform = new McpMeshRasterizer.ViewTransform(
                width / 100.0, 0.0, 0.0, 0.0, 100.0, 0.0, 100.0, roi, width, height);
        return McpCaptureStore.ofCleanArgb(
                id,
                "2026-01-01T00:00:00Z",
                McpVisualInspectDomain.INSPECT,
                Map.of("documentId", "doc-1"),
                width,
                height,
                "origin-top-left,x-right,y-down",
                McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                transform,
                false,
                pixels);
    }

    @Test
    void enforcesSessionIsolationAndDropSessionCleanup() {
        final McpCaptureStore store = new McpCaptureStore();
        store.put("session-a", sampleCapture("cap-a", 4, 4, 0xFFFF0000));
        store.put("session-b", sampleCapture("cap-b", 4, 4, 0xFF00FF00));

        assertTrue(store.get("session-a", "cap-a").isPresent());
        assertTrue(store.get("session-b", "cap-a").isEmpty());
        assertTrue(store.get("session-a", "cap-b").isEmpty());
        assertTrue(store.get("session-b", "cap-b").isPresent());

        store.dropSession("session-a");
        assertTrue(store.get("session-a", "cap-a").isEmpty());
        assertEquals(0, store.size("session-a"));
        assertTrue(store.get("session-b", "cap-b").isPresent());
        assertEquals(1, store.size("session-b"));
    }

    @Test
    void evictsLeastRecentlyUsedByCountPixelAndByteBudgets() {
        // Count budget = 2
        final McpCaptureStore countStore = new McpCaptureStore(2, 1024L, 1024L * 4L);
        countStore.put("s1", sampleCapture("c1", 4, 4, 0xFF111111));
        countStore.put("s1", sampleCapture("c2", 4, 4, 0xFF222222));
        // Touch c1 so c2 becomes LRU
        assertTrue(countStore.get("s1", "c1").isPresent());
        countStore.put("s1", sampleCapture("c3", 4, 4, 0xFF333333));

        assertTrue(countStore.get("s1", "c1").isPresent(), "touched entry c1 should survive LRU eviction");
        assertTrue(countStore.get("s1", "c2").isEmpty(), "untouched entry c2 should be evicted");
        assertTrue(countStore.get("s1", "c3").isPresent());
        assertEquals(2, countStore.size("s1"));

        // Pixel budget = 32 pixels (two 4x4 frames = 32 pixels)
        final McpCaptureStore pixelStore = new McpCaptureStore(10, 32L, 10_000L);
        pixelStore.put("s1", sampleCapture("p1", 4, 4, 0xFF010101));
        pixelStore.put("s1", sampleCapture("p2", 4, 4, 0xFF020202));
        pixelStore.put("s1", sampleCapture("p3", 4, 4, 0xFF030303));
        assertTrue(pixelStore.get("s1", "p1").isEmpty(), "oldest capture should be evicted when pixel budget exceeded");
        assertTrue(pixelStore.get("s1", "p2").isPresent());
        assertTrue(pixelStore.get("s1", "p3").isPresent());
        assertEquals(32L, pixelStore.pixelCount("s1"));

        // Byte budget = 128 bytes (each 4x4 frame = 64 bytes -> max 2 frames)
        final McpCaptureStore byteStore = new McpCaptureStore(10, 10_000L, 128L);
        byteStore.put("s1", sampleCapture("b1", 4, 4, 0xFF010101));
        byteStore.put("s1", sampleCapture("b2", 4, 4, 0xFF020202));
        byteStore.put("s1", sampleCapture("b3", 4, 4, 0xFF030303));
        assertTrue(byteStore.get("s1", "b1").isEmpty());
        assertTrue(byteStore.get("s1", "b2").isPresent());
        assertTrue(byteStore.get("s1", "b3").isPresent());
        assertEquals(128L, byteStore.byteCount("s1"));
    }

    @Test
    void supportsExplicitSingleAndAllRelease() {
        final McpCaptureStore store = new McpCaptureStore();
        store.put("s1", sampleCapture("c1", 4, 4, 0xFF111111));
        store.put("s1", sampleCapture("c2", 4, 4, 0xFF222222));
        store.put("s1", sampleCapture("c3", 4, 4, 0xFF333333));

        final McpCaptureStore.ReleaseResult single = store.release("s1", List.of("c2"));
        assertEquals(1, single.releasedCount());
        assertEquals(2, single.remainingCount());
        assertEquals(List.of("c2"), single.releasedCaptureIds());
        assertTrue(store.get("s1", "c2").isEmpty());

        final McpCaptureStore.ReleaseResult missing = store.release("s1", List.of("c2"));
        assertEquals(0, missing.releasedCount());
        assertEquals(2, missing.remainingCount());

        final McpCaptureStore.ReleaseResult all = store.releaseAll("s1");
        assertEquals(2, all.releasedCount());
        assertEquals(0, all.remainingCount());
        assertEquals(0, store.size("s1"));
    }

    @Test
    void storedCaptureDefensivelyCopiesPixelBuffer() {
        final int[] input = new int[] {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFFFF};
        final McpMeshRasterizer.ModelRoi roi = new McpMeshRasterizer.ModelRoi(0.0, 0.0, 100.0, 100.0);
        final McpMeshRasterizer.ViewTransform transform =
                new McpMeshRasterizer.ViewTransform(0.02, 0.0, 0.0, 0.0, 100.0, 0.0, 100.0, roi, 2, 2);
        final McpCaptureStore.StoredCapture stored = new McpCaptureStore.StoredCapture(
                "cap-defensive",
                "2026-01-01T00:00:00Z",
                McpVisualInspectDomain.INSPECT,
                Map.of("documentId", "doc-1"),
                2,
                2,
                "origin-top-left,x-right,y-down",
                McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                transform,
                "0".repeat(64),
                16,
                false,
                input);

        // Mutating the caller's input array must not affect the stored capture
        input[0] = 0x00000000;
        final int[] firstRead = stored.pixels();
        assertEquals(0xFFFF0000, firstRead[0]);

        // Mutating the returned array must not affect subsequent reads
        firstRead[0] = 0x12345678;
        final int[] secondRead = stored.pixels();
        assertEquals(0xFFFF0000, secondRead[0]);
        assertNotSame(firstRead, secondRead);
    }
}
