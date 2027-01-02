package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.HashMix64;
import dev.turboism.adapter.cubism.weaving.WeakIdentityMap;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link HashMix64} fingerprinting and {@link WeakIdentityMap} identity semantics. */
final class HashMix64AndWeakIdentityMapTest {

    @Test
    void byteIntAndFloatFingerprintsDetectLengthAndTailMutations() {
        final byte[] payload = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11};
        final long baseline = HashMix64.fingerprintBytes(payload);
        assertEquals(baseline, HashMix64.fingerprintBytes(payload.clone()));

        payload[payload.length - 1] ^= 1;
        assertNotEquals(baseline, HashMix64.fingerprintBytes(payload));
        assertNotEquals(baseline, HashMix64.fingerprintBytes(new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10}));

        final int[] ints = {11, 22, 33, 44, 55};
        final long intHash = HashMix64.fingerprintInts(HashMix64.SPLITMIX_GAMMA, ints);
        ints[4] ^= 1;
        assertNotEquals(intHash, HashMix64.fingerprintInts(HashMix64.SPLITMIX_GAMMA, ints));

        final float[] floats = {1.0f, 2.5f, -3.25f, 4.75f, 0.0f};
        final long floatHash = HashMix64.fingerprintFloats(HashMix64.SPLITMIX_GAMMA, floats);
        floats[4] = -0.0f;
        assertNotEquals(floatHash, HashMix64.fingerprintFloats(HashMix64.SPLITMIX_GAMMA, floats));
    }

    @Test
    void weakIdentityMapUsesReferenceIdentityAndSupportsAtomicRemovalAndCollection() {
        final WeakIdentityMap<List<String>, String> map = new WeakIdentityMap<>();
        final List<String> first = new ArrayList<>();
        final List<String> second = new ArrayList<>();
        final String v1 = new String("v1");
        final String v2 = new String("v2");

        assertEquals(v1, map.getOrCompute(first, () -> v1));
        assertEquals(v2, map.computeIfAbsent(second, ignored -> v2));
        assertEquals(v1, map.get(first));
        assertEquals(v2, map.get(second));
        assertEquals(2, map.size());
        assertFalse(map.isEmpty());

        assertFalse(map.removeIfSame(first, new String("v1")));
        assertTrue(map.removeIfSame(first, v1));
        assertNull(map.get(first));
        assertEquals(1, map.size());

        final List<List<String>> keysOut = new ArrayList<>();
        final List<String> valuesOut = new ArrayList<>();
        map.collectEntries(keysOut, valuesOut);
        assertEquals(1, keysOut.size());
        assertEquals(List.of(v2), valuesOut);

        map.clear();
        assertNull(map.get(second));
    }

    @Test
    void weakIdentityMapRemoveIfValuePrunesMatchingAndCollectedEntries() throws InterruptedException {
        final WeakIdentityMap<Object, Integer> map = new WeakIdentityMap<>();
        final Object kept = new Object();
        final Object pruned = new Object();
        Object collected = new Object();
        final WeakReference<Object> collectedRef = new WeakReference<>(collected);

        map.put(kept, 1);
        map.put(pruned, 2);
        map.put(collected, 1);
        collected = null;

        for (int attempt = 0; attempt < 60 && collectedRef.get() != null; attempt++) {
            System.gc();
            Thread.sleep(15L);
        }
        assertNull(collectedRef.get(), "unreferenced key should be collected");

        assertTrue(map.removeIfValue(value -> value != 1));
        assertEquals(1, map.get(kept));
        assertNull(map.get(pruned));
        assertFalse(map.removeIfValue(value -> value != 1));

        final List<Object> keysOut = new ArrayList<>();
        final List<Integer> valuesOut = new ArrayList<>();
        map.collectEntries(keysOut, valuesOut);
        assertEquals(1, keysOut.size());
        assertEquals(List.of(1), valuesOut);
        Reference.reachabilityFence(kept);
    }
}
