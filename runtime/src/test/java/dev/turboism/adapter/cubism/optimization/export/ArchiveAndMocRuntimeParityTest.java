package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.RuntimeExportScope;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ArchiveAndMocRuntimeParityTest {

    @Test
    void archiveWriterGetFreeFilePathMatchesStockNamingAndScalesLinearly() {
        final Object writer = new Object();
        final HashSet<String> fastSet = new HashSet<>();
        final HashSet<String> stockSet = new HashSet<>();

        final String[] inputs = {
            "image.png",
            "dir\\sub\\image.png",
            "dir.v1/noext",
            "tex.png",
            "image.png",
            "dir/sub/image.png",
            "no_extension"
        };
        for (int round = 0; round < 50; round++) {
            for (final String raw : inputs) {
                final String actual = ArchiveWriterIndexCache.getFreeFilePath(writer, fastSet, raw);
                final String expected = stockGetFreeFilePath(stockSet, raw);
                assertEquals(expected, actual);
            }
        }

        final long startNs = System.nanoTime();
        for (int i = 0; i < 20_000; i++) {
            assertNotNull(ArchiveWriterIndexCache.getFreeFilePath(writer, fastSet, "image.png"));
        }
        final long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        assertTrue(elapsedMs < 1_000L, "Expected O(1) archive naming, took " + elapsedMs + "ms");
    }

    @Test
    void mocIndexAcceleratorPreservesFirstSeenIndexOfAndInternSemantics() {
        MocExportIndexAccelerator.enterExportCacheScope();
        try {
            final List<String> list = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                list.add("item-" + (i % 20));
            }
            assertEquals(list.indexOf("item-0"), MocExportIndexAccelerator.indexOf(list, "item-0"));
            assertEquals(list.indexOf("item-19"), MocExportIndexAccelerator.indexOf(list, "item-19"));
            assertEquals(-1, MocExportIndexAccelerator.indexOf(list, "missing"));

            // Incremental appends invalidate cached bound cleanly.
            list.add("item-new");
            assertEquals(50, MocExportIndexAccelerator.indexOf(list, "item-new"));

            final List<String> internList = new ArrayList<>();
            final String canonical = new String("shared-value");
            final String duplicate = new String("shared-value");
            for (int i = 0; i < 25; i++) {
                final String v = "v-" + i;
                assertSame(v, MocExportIndexAccelerator.intern(internList, v));
            }
            assertSame(canonical, MocExportIndexAccelerator.intern(internList, canonical));
            assertSame(canonical, MocExportIndexAccelerator.intern(internList, duplicate));
            assertEquals(26, internList.size());

            // Verify mutated list identity caching remains O(1) without rehashing the entire list.
            final List<String> growing = new ArrayList<>();
            final long startNs = System.nanoTime();
            for (int i = 0; i < 4_000; i++) {
                final String unique = "entry-" + i;
                assertSame(unique, MocExportIndexAccelerator.intern(growing, unique));
                assertEquals(i, MocExportIndexAccelerator.indexOf(growing, unique));
            }
            final long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
            assertTrue(elapsedMs < 1_000L, "Expected O(1) identity-cached intern/indexOf, took " + elapsedMs + "ms");
        } finally {
            MocExportIndexAccelerator.exitExportCacheScope();
        }
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());
    }

    @Test
    void fastForceCopyPreservesIntArgbPixelsAndHandlesFallback() {
        final BufferedImage src = new BufferedImage(17, 13, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = ((DataBufferInt) src.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (i * 0x01030711) | 0x80000000;
        }
        final BufferedImage copy = RuntimeExportScope.fastForceCopy(src, BufferedImage.TYPE_INT_ARGB);
        assertNotNull(copy);
        assertNotSame(src, copy);
        assertArrayEquals(pixels, ((DataBufferInt) copy.getRaster().getDataBuffer()).getData());

        final BufferedImage wrongTarget = RuntimeExportScope.fastForceCopy(src, BufferedImage.TYPE_4BYTE_ABGR);
        assertEquals(null, wrongTarget);
    }

    @Test
    void scopeAndBufferLifecycleCleanUpProperly() {
        RuntimeExportScope.enter(null);
        assertTrue(RuntimeExportScope.isActive());
        RuntimeExportScope.enter(null);
        RuntimeExportScope.exit();
        assertTrue(RuntimeExportScope.isActive());
        RuntimeExportScope.exit();
        assertFalse(RuntimeExportScope.isActive());

        assertEquals(0, MocExportIndexAccelerator.currentBufferInitialCapacity());
        MocExportIndexAccelerator.enterMocBufferScope();
        assertTrue(MocExportIndexAccelerator.currentBufferInitialCapacity() >= 1024 * 1024);
        MocExportIndexAccelerator.exitMocBufferScope();
        assertEquals(0, MocExportIndexAccelerator.currentBufferInitialCapacity());

        // Export cache scope stays isolated from buffer pre-sizing and nests safely with buffer scope.
        MocExportIndexAccelerator.enterExportCacheScope();
        assertEquals(0, MocExportIndexAccelerator.currentBufferInitialCapacity());
        MocExportIndexAccelerator.enterMocBufferScope();
        assertTrue(MocExportIndexAccelerator.currentBufferInitialCapacity() >= 1024 * 1024);
        MocExportIndexAccelerator.exitMocBufferScope();
        assertEquals(0, MocExportIndexAccelerator.currentBufferInitialCapacity());
        MocExportIndexAccelerator.exitExportCacheScope();
        assertEquals(0, MocExportIndexAccelerator.currentBufferInitialCapacity());
    }

    @Test
    void indexOfAndInternVerifyHitsAcrossInPlaceMutationsAtConstantSize() {
        MocExportIndexAccelerator.enterExportCacheScope();
        try {
            final List<String> list = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                list.add("item-" + i);
            }
            assertEquals(5, MocExportIndexAccelerator.indexOf(list, "item-5"));

            // In-place middle replacement at constant size.
            list.set(5, "replaced-5");
            assertEquals(-1, MocExportIndexAccelerator.indexOf(list, "item-5"));
            assertEquals(5, MocExportIndexAccelerator.indexOf(list, "replaced-5"));

            // In-place swap at constant size.
            Collections.swap(list, 3, 12);
            assertEquals(12, MocExportIndexAccelerator.indexOf(list, "item-3"));
            assertEquals(3, MocExportIndexAccelerator.indexOf(list, "item-12"));

            // Endpoint replacement at index 0.
            list.set(0, "new-first");
            assertEquals(-1, MocExportIndexAccelerator.indexOf(list, "item-0"));
            assertEquals(0, MocExportIndexAccelerator.indexOf(list, "new-first"));

            // Constant-size remove + add shifts elements and changes tail.
            list.remove(8);
            list.add("appended-tail");
            assertEquals(-1, MocExportIndexAccelerator.indexOf(list, "item-8"));
            assertEquals(8, MocExportIndexAccelerator.indexOf(list, "item-9"));
            assertEquals(23, MocExportIndexAccelerator.indexOf(list, "appended-tail"));

            // Duplicate element whose earlier occurrence is overwritten must resolve to the remaining occurrence.
            final List<String> dupList = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                dupList.add(i == 2 || i == 15 ? "dup" : "u-" + i);
            }
            assertEquals(2, MocExportIndexAccelerator.indexOf(dupList, "dup"));
            dupList.set(2, "not-dup");
            assertEquals(15, MocExportIndexAccelerator.indexOf(dupList, "dup"));

            // Interior probe replacement at constant size must be detected immediately on a previously unseen target.
            final int mid = list.size() >>> 1;
            list.set(mid, "interior-brand-new");
            assertEquals(mid, MocExportIndexAccelerator.indexOf(list, "interior-brand-new"));

            final int quarter = list.size() >>> 2;
            list.set(quarter, "quarter-brand-new");
            assertEquals(quarter, MocExportIndexAccelerator.indexOf(list, "quarter-brand-new"));

            // Intern verification under in-place set, swap, and remove+add at constant size.
            final List<String> internList = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                internList.add("val-" + i);
            }
            assertSame(internList.get(5), MocExportIndexAccelerator.intern(internList, new String("val-5")));

            final int internMid = internList.size() >>> 1;
            final String interiorReplaced = new String("intern-interior-new");
            internList.set(internMid, interiorReplaced);
            assertSame(
                    interiorReplaced, MocExportIndexAccelerator.intern(internList, new String("intern-interior-new")));
            assertEquals(24, internList.size());

            final String replacedCanonical = new String("val-5");
            internList.set(5, replacedCanonical);
            assertSame(replacedCanonical, MocExportIndexAccelerator.intern(internList, new String("val-5")));

            internList.set(6, "replaced-6");
            final String freshVal6 = new String("val-6");
            assertSame(freshVal6, MocExportIndexAccelerator.intern(internList, freshVal6));
            assertEquals(25, internList.size());

            Collections.swap(internList, 4, 14);
            assertSame(internList.get(14), MocExportIndexAccelerator.intern(internList, new String("val-4")));
            assertEquals(25, internList.size());

            internList.remove(10);
            final String tailAdded = new String("tail-added");
            internList.add(tailAdded);
            assertSame(tailAdded, MocExportIndexAccelerator.intern(internList, new String("tail-added")));
            final String readdedVal10 = new String("val-10");
            assertSame(readdedVal10, MocExportIndexAccelerator.intern(internList, readdedVal10));
            assertEquals(26, internList.size());
        } finally {
            MocExportIndexAccelerator.exitExportCacheScope();
        }
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());
    }

    private static String stockGetFreeFilePath(final HashSet<String> set, final String rawPath) {
        final String candidate = rawPath.replace('\\', '/');
        if (!set.contains(candidate)) {
            set.add(candidate);
            return candidate;
        }
        final int slash = candidate.lastIndexOf('/');
        int dot = candidate.lastIndexOf('.');
        if (dot < slash) {
            dot = -1;
        }
        final String stem = dot < 0 ? candidate : candidate.substring(0, dot);
        final String ext = dot < 0 ? "" : candidate.substring(dot);
        for (int i = 0; i < 100_000_000; i++) {
            final String probe = stem + i + ext;
            if (!set.contains(probe)) {
                set.add(probe);
                return probe;
            }
        }
        throw new IllegalStateException("too much file");
    }
}
