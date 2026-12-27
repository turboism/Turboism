package dev.turboism.adapter.cubism.optimization.clipmask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class DualWeakIdentityMapTest {

    private static final class ThrowingIdentityObject {
        @Override
        public int hashCode() {
            throw new AssertionError("host hashCode must never be invoked");
        }

        @Override
        public boolean equals(final Object obj) {
            throw new AssertionError("host equals must never be invoked");
        }
    }

    private static final class EntityWithNonListComponents {
        @SuppressWarnings("unused")
        public List<Object> getComponents() {
            return List.of();
        }

        @SuppressWarnings("unused")
        public Object getComponents(final int ignored) {
            return null;
        }
    }

    private static final class EntityWithCustomComponents {
        @SuppressWarnings("unused")
        public String getComponents() {
            return "components";
        }
    }

    @Test
    void constructorValidatesPowerOfTwoCapacities() {
        assertThrows(IllegalArgumentException.class, () -> new DualWeakIdentityMap<>(String.class, 0, 16, null));
        assertThrows(IllegalArgumentException.class, () -> new DualWeakIdentityMap<>(String.class, 3, 16, null));
        assertThrows(IllegalArgumentException.class, () -> new DualWeakIdentityMap<>(String.class, 16, 8, null));
        assertThrows(IllegalArgumentException.class, () -> new DualWeakIdentityMap<>(String.class, 16, 24, null));
    }

    @Test
    void identityComparisonNeverInvokesEqualsOrHashCode() {
        final DualWeakIdentityMap<String> map = new DualWeakIdentityMap<>(String.class, 16, 16, null);
        final Object key1 = new ThrowingIdentityObject();
        final Object key2 = new ThrowingIdentityObject();
        final Object secondary1 = new ThrowingIdentityObject();
        final Object secondary2 = new ThrowingIdentityObject();

        map.put(key1, secondary1, "v1");
        map.put(key2, secondary2, "v2");

        assertEquals(2, map.size());
        assertEquals("v1", map.get(key1));
        assertEquals("v2", map.get(key2));
        assertEquals("v1", map.getIfSecondaryMatches(key1, secondary1));
        assertNull(map.getIfSecondaryMatches(key1, secondary2));
        assertNull(map.get(null));
        assertNull(map.getIfSecondaryMatches(key1, null));

        map.remove(key1);
        assertNull(map.get(key1));
        assertEquals(1, map.size());
    }

    @Test
    void fixedCapacityNeverGrowsWhileDynamicCapacityGrowsAndCleansDeadEntries() {
        final DualWeakIdentityMap<Integer> fixed = new DualWeakIdentityMap<>(Integer.class, 4, 4, null);
        final List<Object> keys = new ArrayList<>();
        final Object secondary = new Object();
        for (int i = 0; i < 16; i++) {
            final Object key = new Object();
            keys.add(key);
            fixed.put(key, secondary, i);
        }
        assertEquals(4, fixed.tableCapacity());
        assertEquals(16, fixed.size());

        final List<String> evicted = new ArrayList<>();
        final DualWeakIdentityMap<String> growing = new DualWeakIdentityMap<>(String.class, 4, 16, evicted::add);
        final List<Object> liveKeys = new ArrayList<>();
        final WeakReference<Object> deadKeyRef = insertEphemeralEntry(growing, secondary, "ephemeral");
        assertCollected(deadKeyRef, "ephemeral key before grow");

        for (int i = 0; i < 6; i++) {
            final Object key = new Object();
            liveKeys.add(key);
            growing.put(key, secondary, "live-" + i);
        }
        assertEquals(16, growing.tableCapacity());
        assertEquals(6, growing.size());
        assertEquals(List.of("ephemeral"), evicted);
        for (int i = 0; i < liveKeys.size(); i++) {
            assertEquals("live-" + i, growing.get(liveKeys.get(i)));
        }
    }

    @Test
    void updateSecondaryFastPathAndStaleSecondaryOwnershipCheck() {
        final List<String> evicted = new ArrayList<>();
        final DualWeakIdentityMap<String> map = new DualWeakIdentityMap<>(String.class, 16, 64, evicted::add);
        final Object key = new Object();
        final Object replacementSecondary = new Object();

        final WeakReference<Object> firstSecondaryRef =
                insertWithReplaceableSecondary(map, key, "value", replacementSecondary);
        assertCollected(firstSecondaryRef, "replaced secondary");

        // Expunging after the old secondary is GC'd must NOT unlink the live entry because the
        // entry's active SecondaryRef now points to replacementSecondary.
        map.expunge();
        map.expungeAll();
        assertEquals(1, map.size());
        assertEquals("value", map.get(key));
        assertEquals("value", map.getIfSecondaryMatches(key, replacementSecondary));
        assertEquals(List.of(), evicted);
    }

    @Test
    void secondaryGcEvictsEntryAndInvokesOnEvict() {
        final List<String> evicted = new ArrayList<>();
        final DualWeakIdentityMap<String> map = new DualWeakIdentityMap<>(String.class, 16, 16, evicted::add);
        final Object key = new Object();

        final WeakReference<Object> secondaryRef = insertWithEphemeralSecondary(map, key, "v-sec");
        assertEquals(1, map.size());
        assertCollected(secondaryRef, "secondary target");

        map.expungeAll();
        assertEquals(0, map.size());
        assertNull(map.get(key));
        assertEquals(List.of("v-sec"), evicted);
    }

    @Test
    void clearEvictsAllEntriesAndDrainsQueues() {
        final List<String> evicted = new ArrayList<>();
        final DualWeakIdentityMap<String> map = new DualWeakIdentityMap<>(String.class, 8, 32, evicted::add);
        final Object k1 = new Object();
        final Object k2 = new Object();
        final Object sec = new Object();
        map.put(k1, sec, "a");
        map.put(k2, sec, "b");
        assertEquals(2, map.size());

        map.clear();
        assertEquals(0, map.size());
        assertNull(map.get(k1));
        assertNull(map.get(k2));
        assertEquals(2, evicted.size());
    }

    @Test
    void findComponentsGetterSelectsNonListZeroArgOverloadAndPreservesErrorMessage() throws Exception {
        final Method getter = ClipMaskHostHandles.findComponentsGetter(EntityWithCustomComponents.class);
        assertEquals("getComponents", getter.getName());
        assertEquals(String.class, getter.getReturnType());

        final NoSuchMethodException missing = assertThrows(
                NoSuchMethodException.class,
                () -> ClipMaskHostHandles.findComponentsGetter(EntityWithNonListComponents.class));
        assertEquals("getComponents returning non-List Components on GEntity", missing.getMessage());
    }

    private static WeakReference<Object> insertEphemeralEntry(
            final DualWeakIdentityMap<String> map, final Object secondary, final String value) {
        final Object ephemeralKey = new Object();
        map.put(ephemeralKey, secondary, value);
        return new WeakReference<>(ephemeralKey);
    }

    private static WeakReference<Object> insertWithEphemeralSecondary(
            final DualWeakIdentityMap<String> map, final Object key, final String value) {
        final Object ephemeralSecondary = new Object();
        map.put(key, ephemeralSecondary, value);
        return new WeakReference<>(ephemeralSecondary);
    }

    private static WeakReference<Object> insertWithReplaceableSecondary(
            final DualWeakIdentityMap<String> map,
            final Object key,
            final String value,
            final Object replacementSecondary) {
        final Object firstSecondary = new Object();
        final DualWeakIdentityMap.SecondaryRef initialRef = map.put(key, firstSecondary, value);
        final DualWeakIdentityMap.SecondaryRef unchangedRef = map.updateSecondary(key, value, firstSecondary);
        assertSame(initialRef, unchangedRef, "unchanged secondary must return same ref without allocation");

        final DualWeakIdentityMap.SecondaryRef replacedRef = map.updateSecondary(key, value, replacementSecondary);
        assertNotSame(initialRef, replacedRef);
        assertSame(replacementSecondary, replacedRef.get());
        return new WeakReference<>(firstSecondary);
    }

    private static void assertCollected(final WeakReference<?> reference, final String label) {
        for (int attempt = 0; attempt < 40 && reference.get() != null; attempt++) {
            System.gc();
            try {
                Thread.sleep(10L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertNull(reference.get(), label + " should be garbage-collected");
    }
}
