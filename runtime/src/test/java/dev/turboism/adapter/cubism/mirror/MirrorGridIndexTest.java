package dev.turboism.adapter.cubism.mirror;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.mirror.MirrorGridIndex.GridFormEntry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class MirrorGridIndexTest {

    @Test
    void matchesCoordinatesAcrossQuantizationRoundingBoundariesWithinEpsilon() {
        final Object formBoundaryPos = new Object();
        final Object formBoundaryNeg = new Object();
        final Object formMultiAxis = new Object();

        // QUANTIZE_STEP is 0.004, so rounding boundaries occur at +-0.002, +-0.006, etc.
        final List<GridFormEntry> entries = List.of(
                new GridFormEntry("f-pos", formBoundaryPos, Map.of("p1", 0.00199f)),
                new GridFormEntry("f-neg", formBoundaryNeg, Map.of("p1", -0.00201f)),
                new GridFormEntry("f-multi", formMultiAxis, Map.of("p1", 0.00195f, "p2", -0.00595f, "p3", 1.0f)));

        final MirrorGridIndex index = MirrorGridIndex.build(entries);

        // Straddling +0.002 boundary within KEY_MATCH_EPSILON (0.001)
        assertSame(formBoundaryPos, index.findMatchingForm(Map.of("p1", 0.00201f)));
        assertSame(formBoundaryPos, index.findMatchingForm(Map.of("p1", 0.00295f)));
        assertSame(formBoundaryPos, index.findMatchingForm(Map.of("p1", 0.00105f)));

        // Straddling -0.002 boundary within KEY_MATCH_EPSILON
        assertSame(formBoundaryNeg, index.findMatchingForm(Map.of("p1", -0.00199f)));
        assertSame(formBoundaryNeg, index.findMatchingForm(Map.of("p1", -0.00105f)));

        // Straddling boundaries on two axes simultaneously
        assertSame(formMultiAxis, index.findMatchingForm(Map.of("p1", 0.00205f, "p2", -0.00605f, "p3", 1.0005f)));

        // Outside KEY_MATCH_EPSILON must NOT match even when close
        assertNull(index.findMatchingForm(Map.of("p1", 0.00305f)));
        assertNull(index.findMatchingForm(Map.of("p1", 0.00090f)));
        assertNull(index.findMatchingForm(Map.of("p1", 0.00205f, "p2", -0.00720f, "p3", 1.0f)));

        // Mismatched parameter set size or parameter GUIDs must NOT match
        assertNull(index.findMatchingForm(Map.of("p1", 0.00199f, "p2", 0.0f)));
        assertNull(index.findMatchingForm(Map.of("p_other", 0.00199f)));

        // O(1) lookup by form GUID
        final GridFormEntry byGuid = index.findByFormGuid("f-multi");
        assertNotNull(byGuid);
        assertSame(formMultiAxis, byGuid.form());
        assertNull(index.findByFormGuid("missing"));
    }

    @Test
    void matchesLargeGridInLinearTimeWithExactParityAgainstLinearScan() {
        // 13 * 13 * 12 = 2028 keyforms across 3 parameters
        final int dimA = 13;
        final int dimB = 13;
        final int dimC = 12;
        final List<GridFormEntry> entries = new ArrayList<>(dimA * dimB * dimC);
        final List<Map<String, Float>> queries = new ArrayList<>(dimA * dimB * dimC);
        int idx = 0;
        for (int a = 0; a < dimA; a++) {
            final float va = -30.0f + a * 5.0f;
            for (int b = 0; b < dimB; b++) {
                final float vb = -1.0f + b * (2.0f / (dimB - 1));
                for (int c = 0; c < dimC; c++) {
                    final float vc = c * 0.1f;
                    final Map<String, Float> coords = new LinkedHashMap<>();
                    coords.put("param-a", va);
                    coords.put("param-b", vb);
                    coords.put("param-c", vc);
                    entries.add(new GridFormEntry("form-" + idx, new Object(), coords));

                    // Slight jitter within KEY_MATCH_EPSILON to exercise quantized matching
                    final Map<String, Float> query = new LinkedHashMap<>();
                    query.put("param-a", va + 0.0004f);
                    query.put("param-b", vb - 0.0004f);
                    query.put("param-c", vc + 0.0002f);
                    queries.add(query);
                    idx++;
                }
            }
        }

        // Warmup
        final MirrorGridIndex index = MirrorGridIndex.build(entries);
        for (int i = 0; i < 100; i++) {
            assertSame(entries.get(i).form(), index.findMatchingForm(queries.get(i)));
        }

        // Measure indexed O(K * P)
        final long indexedStart = System.nanoTime();
        final MirrorGridIndex built = MirrorGridIndex.build(entries);
        int indexedHits = 0;
        for (int i = 0; i < queries.size(); i++) {
            final Object found = built.findMatchingForm(queries.get(i));
            assertSame(entries.get(i).form(), found);
            indexedHits++;
        }
        final long indexedNs = System.nanoTime() - indexedStart;

        // Measure linear O(K^2 * P)
        final long linearStart = System.nanoTime();
        int linearHits = 0;
        for (int i = 0; i < queries.size(); i++) {
            Object found = null;
            for (final GridFormEntry candidate : entries) {
                if (MirrorGridIndex.coordinatesMatch(candidate.coords(), queries.get(i))) {
                    found = candidate.form();
                    break;
                }
            }
            assertSame(entries.get(i).form(), found);
            linearHits++;
        }
        final long linearNs = System.nanoTime() - linearStart;

        assertEquals(entries.size(), indexedHits);
        assertEquals(entries.size(), linearHits);
        assertTrue(
                indexedNs < linearNs,
                "Expected quantized grid reconciliation ("
                        + (indexedNs / 1_000_000.0)
                        + " ms) to be faster than linear scan ("
                        + (linearNs / 1_000_000.0)
                        + " ms)");
    }
}
