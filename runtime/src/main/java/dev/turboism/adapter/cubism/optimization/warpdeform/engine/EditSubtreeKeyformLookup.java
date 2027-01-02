package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.KeyformOps;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;

/**
 * Allocation-free fast keyform lookup and in-range key index resolution engine.
 */
public final class EditSubtreeKeyformLookup {

    private static final float ZERO_F = 0.0f;
    private static final float ONE_F = 1.0f;
    private static final int SEARCH_EXACT_ORDINAL = -1;
    private static final int SEARCH_EQUAL_ORDINAL = 0;
    private static final int SEARCH_LESS_OR_EQUAL_ORDINAL = 1;
    private static final int SEARCH_NEAREST_ORDINAL = 2;
    private static final int KEY_INDEX_MISS = -1;
    private static final int KEY_INDEX_FALLBACK = -2;
    private static final int MAX_REPEAT_WALK_FACTOR = 4;
    private static final int MAX_REPEAT_WALK_SLACK = 16;
    private static final int REPEAT_SCRATCH_INIT_CAP = 32;
    private static final int REPEAT_CANDIDATE_EXTRA = 2;
    private static final float KEY_EPSILON = 0.0001f;
    private static final ThreadLocal<KeyformScratch> KEYFORM_SCRATCH = ThreadLocal.withInitial(KeyformScratch::new);

    private final KeyformOps keyformOps;
    private final Object KEYFORM_UNHANDLED;
    private final BooleanSupplier operationalCheck;
    private final LongAdder keyIndicesInRangeFastCalls;
    private final LongAdder findKeyformFastCalls;
    private final LongAdder failures;

    /**
     * Creates a keyform lookup engine backed by {@code keyformOps}.
     *
     * @param keyformOps compiled or fallback keyform accessor
     * @param keyformUnhandled sentinel returned when host fallback is required
     * @param operationalCheck supplier returning whether the bridge is currently operational
     * @param keyIndicesInRangeFastCalls counter for fast key-indices calls
     * @param findKeyformFastCalls counter for fast keyform-find calls
     * @param failures counter for bridge failures
     */
    public EditSubtreeKeyformLookup(
            final KeyformOps keyformOps,
            final Object keyformUnhandled,
            final BooleanSupplier operationalCheck,
            final LongAdder keyIndicesInRangeFastCalls,
            final LongAdder findKeyformFastCalls,
            final LongAdder failures) {
        this.keyformOps = keyformOps;
        this.KEYFORM_UNHANDLED = keyformUnhandled;
        this.operationalCheck = operationalCheck;
        this.keyIndicesInRangeFastCalls = keyIndicesInRangeFastCalls;
        this.findKeyformFastCalls = findKeyformFastCalls;
        this.failures = failures;
    }

    /** Executes {@code clearThreadLocalScratch}. */
    public static void clearThreadLocalScratch() {
        KEYFORM_SCRATCH.remove();
    }

    /**
     * Executes {@code fastKeyIndicesInRange}.
     * @param binding binding
     * @return result
     */
    public List<Integer> fastKeyIndicesInRange(final Object binding) {
        if (!operationalCheck.getAsBoolean() || binding == null || keyformOps == null) {
            return null;
        }
        try {
            final List<?> keys = keyformOps.bindingGetKeys(binding);
            final Object paramSrc = keyformOps.bindingGetParameter(binding);
            if (keys == null || paramSrc == null) {
                return null;
            }
            keyIndicesInRangeFastCalls.increment();
            final int n = keys.size();
            final ArrayList<Integer> out = new ArrayList<>(n);
            final boolean repeat = keyformOps.paramSourceIsRepeat(paramSrc);
            if (!repeat) {
                for (int i = 0; i < n; i++) {
                    if (!(keys.get(i) instanceof Number)) {
                        return null;
                    }
                    out.add(Integer.valueOf(i));
                }
                return out;
            }
            final float min = keyformOps.paramSourceGetRangeMin(paramSrc);
            final float max = keyformOps.paramSourceGetRangeMax(paramSrc);
            for (int i = 0; i < n; i++) {
                if (!(keys.get(i) instanceof Number num)) {
                    return null;
                }
                final float v = num.floatValue();
                if (min <= v && v <= max) {
                    out.add(Integer.valueOf(i));
                }
            }
            return out;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return null;
        }
    }

    /**
     * Executes {@code findKeyformFast}.
     * @param gridSource gridSource
     * @param paramSet paramSet
     * @param searchTypeOrdinal searchTypeOrdinal
     * @return result
     */
    public Object findKeyformFast(final Object gridSource, final Object paramSet, final int searchTypeOrdinal) {
        if (!operationalCheck.getAsBoolean()
                || gridSource == null
                || paramSet == null
                || keyformOps == null
                || searchTypeOrdinal < SEARCH_EXACT_ORDINAL
                || searchTypeOrdinal > SEARCH_NEAREST_ORDINAL) {
            return KEYFORM_UNHANDLED;
        }
        try {
            final List<?> bindings = keyformOps.gridGetKeyformBindings(gridSource);
            final List<?> keyforms = keyformOps.gridGetKeyformsOnGrid(gridSource);
            if (bindings == null || keyforms == null) {
                return KEYFORM_UNHANDLED;
            }
            findKeyformFastCalls.increment();
            final int nBindings = bindings.size();
            int stride = 1;
            int flatIndex = 0;
            final KeyformScratch scratch = KEYFORM_SCRATCH.get();
            for (int j = 0; j < nBindings; j++) {
                final Object binding = bindings.get(j);
                if (binding == null) {
                    return KEYFORM_UNHANDLED;
                }
                final Object guid = keyformOps.bindingGetParameterGuid(binding);
                if (guid == null) {
                    return KEYFORM_UNHANDLED;
                }
                final Object param = keyformOps.paramSetGet(paramSet, guid);
                if (param == null) {
                    return null;
                }
                final List<?> keys = keyformOps.bindingGetKeys(binding);
                if (keys == null) {
                    return KEYFORM_UNHANDLED;
                }
                final float paramVal = keyformOps.paramGetValue(param);
                final int keyIdx = resolveKeyIndex(binding, keys, paramVal, searchTypeOrdinal, scratch);
                if (keyIdx == KEY_INDEX_FALLBACK) {
                    return KEYFORM_UNHANDLED;
                }
                if (keyIdx < 0) {
                    return null;
                }
                flatIndex += keyIdx * stride;
                stride *= keys.size();
            }
            if (flatIndex < 0 || flatIndex >= keyforms.size()) {
                return null;
            }
            return keyforms.get(flatIndex);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return KEYFORM_UNHANDLED;
        }
    }

    // Returns matched key index, KEY_INDEX_MISS for null result, or KEY_INDEX_FALLBACK to delegate to host code.
    private int resolveKeyIndex(
            final Object binding,
            final List<?> keys,
            final float paramVal,
            final int searchTypeOrdinal,
            final KeyformScratch scratch) {
        final int nKeys = keys.size();
        if (searchTypeOrdinal == SEARCH_EXACT_ORDINAL) {
            final int targetBits = Float.floatToIntBits(paramVal);
            for (int i = 0; i < nKeys; i++) {
                if (keys.get(i) instanceof Number num && Float.floatToIntBits(num.floatValue()) == targetBits) {
                    return i;
                }
            }
            return KEY_INDEX_MISS;
        }
        final Object paramSrc = keyformOps.bindingGetParameter(binding);
        if (paramSrc == null) {
            return KEY_INDEX_FALLBACK;
        }
        if (nKeys == 0) {
            // Host returns null on empty LESS_OR_EQUAL but throws IllegalStateException on EQUAL/NEAREST.
            return searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL ? KEY_INDEX_MISS : KEY_INDEX_FALLBACK;
        }
        final float snapEps = keyformOps.paramSourceGetSnapEpsilon(paramSrc);
        if (Float.isNaN(paramVal) || Float.isNaN(snapEps)) {
            return KEY_INDEX_FALLBACK;
        }
        final boolean repeat = keyformOps.paramSourceIsRepeat(paramSrc);
        if (!repeat) {
            return resolveKeyIndexNonRepeat(keys, nKeys, paramVal, snapEps, searchTypeOrdinal);
        }
        final float rangeMin = keyformOps.paramSourceGetRangeMin(paramSrc);
        final float rangeMax = keyformOps.paramSourceGetRangeMax(paramSrc);
        final float rangeLen = rangeMax - rangeMin;
        if (Float.isNaN(rangeMin) || Float.isNaN(rangeMax) || !(rangeLen > ZERO_F)) {
            return KEY_INDEX_FALLBACK;
        }
        return resolveKeyIndexRepeat(
                keys, nKeys, paramVal, rangeMin, rangeMax, rangeLen, snapEps, searchTypeOrdinal, scratch);
    }

    private static int resolveKeyIndexNonRepeat(
            final List<?> keys,
            final int nKeys,
            final float paramVal,
            final float snapEps,
            final int searchTypeOrdinal) {
        if (searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL) {
            final float limit = paramVal + snapEps;
            for (int i = nKeys - 1; i >= 0; i--) {
                if (!(keys.get(i) instanceof Number num)) {
                    return KEY_INDEX_FALLBACK;
                }
                final float kVal = num.floatValue();
                if (Float.isNaN(kVal)) {
                    return KEY_INDEX_FALLBACK;
                }
                if (kVal < limit) {
                    return i;
                }
            }
            return KEY_INDEX_MISS;
        }
        int bestIdx = KEY_INDEX_MISS;
        float bestDist = Float.POSITIVE_INFINITY;
        for (int i = 0; i < nKeys; i++) {
            if (!(keys.get(i) instanceof Number num)) {
                return KEY_INDEX_FALLBACK;
            }
            final float kVal = num.floatValue();
            if (Float.isNaN(kVal)) {
                return KEY_INDEX_FALLBACK;
            }
            final float dist = Math.abs(kVal - paramVal);
            if (bestIdx < 0 || Float.compare(bestDist, dist) > 0) {
                bestDist = dist;
                bestIdx = i;
            }
        }
        if (searchTypeOrdinal == SEARCH_EQUAL_ORDINAL && !(bestDist < snapEps)) {
            return KEY_INDEX_MISS;
        }
        return bestIdx;
    }

    private static int resolveKeyIndexRepeat(
            final List<?> keys,
            final int nKeys,
            final float paramVal,
            final float rangeMin,
            final float rangeMax,
            final float rangeLen,
            final float snapEps,
            final int searchTypeOrdinal,
            final KeyformScratch scratch) {
        scratch.ensureCapacity(nKeys);
        final float[] keyVals = scratch.keyVals;
        final int[] inRange = scratch.inRange;
        int rangeCount = 0;
        for (int i = 0; i < nKeys; i++) {
            if (!(keys.get(i) instanceof Number num)) {
                return KEY_INDEX_FALLBACK;
            }
            final float v = num.floatValue();
            if (Float.isNaN(v)) {
                return KEY_INDEX_FALLBACK;
            }
            keyVals[i] = v;
            if (rangeMin <= v && v <= rangeMax) {
                inRange[rangeCount++] = i;
            }
        }
        if (rangeCount == 0) {
            return KEY_INDEX_MISS;
        }
        final float ratio = (paramVal - rangeMin) / rangeLen;
        final int loopCount = ratio == ONE_F ? 0 : (int) (float) Math.floor((double) ratio);
        if (searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL) {
            return findRepeatLessOrEqualIndex(keyVals, inRange, rangeCount, rangeLen, loopCount, paramVal, snapEps);
        }
        return findRepeatNearestIndex(
                scratch, keyVals, inRange, rangeCount, rangeLen, loopCount, paramVal, snapEps, searchTypeOrdinal);
    }

    private static int findRepeatLessOrEqualIndex(
            final float[] keyVals,
            final int[] inRange,
            final int rangeCount,
            final float rangeLen,
            final int loopCount,
            final float paramVal,
            final float snapEps) {
        final int vStart = inRange[rangeCount - 1] + loopCount * rangeCount;
        final float valStart = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, vStart);
        final float valStep = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, vStart + 1);
        int curV = valStep != valStart ? vStart + 1 : vStart;
        final float limit = paramVal + snapEps;
        final int maxSteps = rangeCount * MAX_REPEAT_WALK_FACTOR + MAX_REPEAT_WALK_SLACK;
        for (int step = 0; step < maxSteps; step++) {
            final float curVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, curV);
            if (curVal < limit) {
                return repeatActualIdx(inRange, rangeCount, curV);
            }
            curV--;
        }
        return KEY_INDEX_FALLBACK;
    }

    private static int findRepeatNearestIndex(
            final KeyformScratch scratch,
            final float[] keyVals,
            final int[] inRange,
            final int rangeCount,
            final float rangeLen,
            final int loopCount,
            final float paramVal,
            final float snapEps,
            final int searchTypeOrdinal) {
        final int[] candV = scratch.candV;
        final float[] candVals = scratch.candVals;
        for (int i = 0; i < rangeCount; i++) {
            final int v = inRange[i] + loopCount * rangeCount;
            candV[i] = v;
            candVals[i] = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, v);
        }
        int candCount = rangeCount;
        final int prevV = candV[0] - 1;
        final float prevVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, prevV);
        if (!containsFloat(candVals, candCount, prevVal)) {
            candV[candCount] = prevV;
            candVals[candCount++] = prevVal;
        }
        final int nextV = candV[rangeCount - 1] + 1;
        final float nextVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, nextV);
        if (!containsFloat(candVals, candCount, nextVal)) {
            candV[candCount] = nextV;
            candVals[candCount++] = nextVal;
        }
        int bestV = candV[0];
        float bestDist = Math.abs(candVals[0] - paramVal);
        final boolean ascending = loopCount >= 0;
        for (int k = 1; k < candCount; k++) {
            final int cv = candV[k];
            final float dist = Math.abs(candVals[k] - paramVal);
            final int cmp = Float.compare(dist, bestDist);
            if (cmp < 0 || (cmp == 0 && (ascending ? cv < bestV : cv > bestV))) {
                bestDist = dist;
                bestV = cv;
            }
        }
        if (searchTypeOrdinal == SEARCH_EQUAL_ORDINAL && !(bestDist < snapEps)) {
            return KEY_INDEX_MISS;
        }
        return repeatActualIdx(inRange, rangeCount, bestV);
    }

    private static float repeatVirtualVal(
            final float[] keyVals, final int[] inRange, final int rangeCount, final float rangeLen, final int v) {
        final int actualIdx = repeatActualIdx(inRange, rangeCount, v);
        final int wrapLoop = (int) (float) Math.floor((double) ((float) v / (float) rangeCount));
        return keyVals[actualIdx] + (float) wrapLoop * rangeLen;
    }

    private static int repeatActualIdx(final int[] inRange, final int rangeCount, final int virtualIdx) {
        int mod = virtualIdx % rangeCount;
        if (mod < 0) {
            mod += rangeCount;
        }
        return inRange[mod];
    }

    private static boolean containsFloat(final float[] values, final int count, final float target) {
        for (int i = 0; i < count; i++) {
            if (values[i] == target) {
                return true;
            }
        }
        return false;
    }

    private static final class KeyformScratch {
        private float[] keyVals = new float[REPEAT_SCRATCH_INIT_CAP];
        private int[] inRange = new int[REPEAT_SCRATCH_INIT_CAP];
        private int[] candV = new int[REPEAT_SCRATCH_INIT_CAP + REPEAT_CANDIDATE_EXTRA];
        private float[] candVals = new float[REPEAT_SCRATCH_INIT_CAP + REPEAT_CANDIDATE_EXTRA];

        private void ensureCapacity(final int needed) {
            if (keyVals.length < needed) {
                keyVals = new float[needed];
                inRange = new int[needed];
                candV = new int[needed + REPEAT_CANDIDATE_EXTRA];
                candVals = new float[needed + REPEAT_CANDIDATE_EXTRA];
            }
        }
    }
}
