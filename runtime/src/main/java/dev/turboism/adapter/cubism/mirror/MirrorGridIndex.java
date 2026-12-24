package dev.turboism.adapter.cubism.mirror;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Quantized spatial lookup index over a Cubism {@code KeyformGridSource}'s keyforms.
 *
 * <p>Provides {@code O(1)} lookup by keyform GUID and {@code O(P)} coordinate matching (where
 * {@code P} is the number of bound parameters) while preserving exact {@link #KEY_MATCH_EPSILON}
 * tolerance parity across quantization rounding boundaries.
 */
final class MirrorGridIndex {

    static final float KEY_MATCH_EPSILON = 1.0E-3f;
    private static final double QUANTIZE_STEP = 4.0d * KEY_MATCH_EPSILON;
    private static final double BOUNDARY_MARGIN = KEY_MATCH_EPSILON * 1.01d;
    private static final int MAX_BOUNDARY_AXES = 12;

    static final MirrorGridIndex EMPTY = new MirrorGridIndex(List.of(), Map.of(), Map.of(), new String[0]);

    private final List<GridFormEntry> entries;
    private final Map<String, GridFormEntry> byFormGuid;
    private final Map<QuantizedGridKey, List<GridFormEntry>> buckets;
    private final String[] canonicalParamGuids;

    private MirrorGridIndex(
            final List<GridFormEntry> entries,
            final Map<String, GridFormEntry> byFormGuid,
            final Map<QuantizedGridKey, List<GridFormEntry>> buckets,
            final String[] canonicalParamGuids) {
        this.entries = entries;
        this.byFormGuid = byFormGuid;
        this.buckets = buckets;
        this.canonicalParamGuids = canonicalParamGuids;
    }

    /** Builds a quantized grid lookup index from all keyform entries on a grid in {@code O(K * P)} time. */
    static MirrorGridIndex build(final List<GridFormEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return EMPTY;
        }
        final List<GridFormEntry> copy = List.copyOf(entries);
        final Map<String, GridFormEntry> byGuid = new HashMap<>(copy.size() * 2);
        String[] canonical = sortedKeys(copy.get(0).coords());
        for (final GridFormEntry entry : copy) {
            byGuid.putIfAbsent(entry.formGuid(), entry);
            if (canonical != null && !matchesKeySet(entry.coords(), canonical)) {
                canonical = null;
            }
        }
        final Map<QuantizedGridKey, List<GridFormEntry>> buckets = new HashMap<>(copy.size() * 2);
        for (final GridFormEntry entry : copy) {
            final String[] paramGuids = canonical != null ? canonical : sortedKeys(entry.coords());
            final long[] quantized = new long[paramGuids.length];
            for (int i = 0; i < paramGuids.length; i++) {
                final Float val = entry.coords().get(paramGuids[i]);
                quantized[i] = quantize(val == null ? 0.0f : val);
            }
            final QuantizedGridKey key = new QuantizedGridKey(paramGuids, quantized);
            buckets.computeIfAbsent(key, ignored -> new ArrayList<>(1)).add(entry);
        }
        return new MirrorGridIndex(copy, byGuid, buckets, canonical);
    }

    /** Returns all indexed grid entries in read order. */
    List<GridFormEntry> entries() {
        return entries;
    }

    /** Returns true when this index contains no grid entries. */
    boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Resolves a grid entry by its keyform GUID in {@code O(1)} time, or null when absent. */
    GridFormEntry findByFormGuid(final String formGuid) {
        return formGuid == null ? null : byFormGuid.get(formGuid);
    }

    /**
     * Resolves a keyform whose parameter coordinates match {@code target} within
     * {@link #KEY_MATCH_EPSILON}, probing adjacent quantized buckets whenever a target coordinate
     * lies near a rounding boundary.
     */
    Object findMatchingForm(final Map<String, Float> target) {
        if (entries.isEmpty() || target == null) {
            return null;
        }
        final String[] paramGuids;
        final double[] targetVals;
        if (canonicalParamGuids != null) {
            if (target.size() != canonicalParamGuids.length) {
                return null;
            }
            paramGuids = canonicalParamGuids;
            targetVals = new double[paramGuids.length];
            for (int i = 0; i < paramGuids.length; i++) {
                final Float val = target.get(paramGuids[i]);
                if (val == null) {
                    return null;
                }
                targetVals[i] = val;
            }
        } else {
            paramGuids = sortedKeys(target);
            targetVals = new double[paramGuids.length];
            for (int i = 0; i < paramGuids.length; i++) {
                final Float val = target.get(paramGuids[i]);
                if (val == null) {
                    return null;
                }
                targetVals[i] = val;
            }
        }

        final int dims = paramGuids.length;
        final long[] baseCoords = new long[dims];
        final int[] altAxisIndices = new int[dims];
        final int[] altOffsets = new int[dims];
        int boundaryCount = 0;

        for (int i = 0; i < dims; i++) {
            final double v = targetVals[i];
            final long q = quantize(v);
            baseCoords[i] = q;
            final double upperBoundary = (q + 0.5d) * QUANTIZE_STEP;
            final double lowerBoundary = (q - 0.5d) * QUANTIZE_STEP;
            if (v + BOUNDARY_MARGIN >= upperBoundary) {
                altAxisIndices[boundaryCount] = i;
                altOffsets[boundaryCount] = 1;
                boundaryCount++;
            } else if (v - BOUNDARY_MARGIN <= lowerBoundary) {
                altAxisIndices[boundaryCount] = i;
                altOffsets[boundaryCount] = -1;
                boundaryCount++;
            }
        }

        if (boundaryCount > MAX_BOUNDARY_AXES) {
            return findMatchingFormLinear(target);
        }

        final long[] probeCoords = baseCoords.clone();
        final int combinations = 1 << boundaryCount;
        for (int mask = 0; mask < combinations; mask++) {
            for (int b = 0; b < boundaryCount; b++) {
                final int axis = altAxisIndices[b];
                probeCoords[axis] = (mask & (1 << b)) != 0 ? baseCoords[axis] + altOffsets[b] : baseCoords[axis];
            }
            final List<GridFormEntry> candidates = buckets.get(new QuantizedGridKey(paramGuids, probeCoords));
            if (candidates != null) {
                for (final GridFormEntry candidate : candidates) {
                    if (coordinatesMatch(candidate.coords(), target)) {
                        return candidate.form();
                    }
                }
            }
        }
        return null;
    }

    /** Exact coordinate comparison honoring {@link #KEY_MATCH_EPSILON}. */
    static boolean coordinatesMatch(final Map<String, Float> candidate, final Map<String, Float> target) {
        if (candidate.size() != target.size()) {
            return false;
        }
        for (final Map.Entry<String, Float> entry : target.entrySet()) {
            final Float val = candidate.get(entry.getKey());
            if (val == null || Math.abs(val - entry.getValue()) > KEY_MATCH_EPSILON) {
                return false;
            }
        }
        return true;
    }

    private Object findMatchingFormLinear(final Map<String, Float> target) {
        for (final GridFormEntry candidate : entries) {
            if (coordinatesMatch(candidate.coords(), target)) {
                return candidate.form();
            }
        }
        return null;
    }

    private static long quantize(final double value) {
        return Math.round(value / QUANTIZE_STEP);
    }

    private static String[] sortedKeys(final Map<String, Float> coords) {
        if (coords.isEmpty()) {
            return new String[0];
        }
        final String[] keys = coords.keySet().toArray(new String[0]);
        Arrays.sort(keys);
        return keys;
    }

    private static boolean matchesKeySet(final Map<String, Float> coords, final String[] canonical) {
        if (coords.size() != canonical.length) {
            return false;
        }
        for (final String key : canonical) {
            if (!coords.containsKey(key)) {
                return false;
            }
        }
        return true;
    }

    /** One keyform positioned on a parameter grid along with its parameter coordinate map. */
    record GridFormEntry(String formGuid, Object form, Map<String, Float> coords) {}

    private static final class QuantizedGridKey {
        private final String[] paramGuids;
        private final long[] coords;
        private final int hash;

        private QuantizedGridKey(final String[] paramGuids, final long[] coords) {
            this.paramGuids = paramGuids;
            this.coords = coords;
            this.hash = 31 * Arrays.hashCode(paramGuids) + Arrays.hashCode(coords);
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof QuantizedGridKey other)) {
                return false;
            }
            if (this.hash != other.hash) {
                return false;
            }
            if (!Arrays.equals(this.coords, other.coords)) {
                return false;
            }
            return this.paramGuids == other.paramGuids || Arrays.equals(this.paramGuids, other.paramGuids);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
