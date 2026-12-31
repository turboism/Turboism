package dev.turboism.adapter.cubism.optimization.modelopen;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.SoftReference;
import java.util.List;

/**
 * Provides amortized O(1) registration and swap-removal for {@code CImageResource.cacheList}
 * while preserving the real {@code CArrayList} contents and {@link SoftReference} GC semantics.
 */
public final class ImageCacheListFastBridge {

    static final String GET_CACHE_SLOT_METHOD = "turboism$getCacheSlot";
    static final String SET_CACHE_SLOT_METHOD = "turboism$setCacheSlot";
    static final String ENTRY_REF_METHOD = "turboism$entryRef";

    private static final int UNTRACKED_SLOT = 0;
    private static final int REMOVED_SLOT = -1;
    private static final int SLOT_OFFSET = 1;

    private static final MethodType GET_SLOT_TYPE = MethodType.methodType(int.class, Object.class);
    private static final MethodType SET_SLOT_TYPE = MethodType.methodType(void.class, Object.class, int.class);
    private static final MethodType ENTRY_REF_TYPE = MethodType.methodType(SoftReference.class, Object.class);

    private static final ReflectCaches.PerClassCache<HostOps> HOST_OPS_CACHE = ReflectCaches.perClass(type -> {
        return resolveHostOps(type);
    });

    private ImageCacheListFastBridge() {}

    /**
     * Appends {@code entry} to {@code cacheList} and records its 1-based slot index on {@code owner}.
     *
     * @param cacheList host {@code CImageResource.cacheList} backing list
     * @param entry newly created {@code CImageResource$b} soft-reference wrapper
     * @param owner {@code CImageResource} instance that owns {@code entry}
     */
    public static void addToCacheList(final List<Object> cacheList, final Object entry, final Object owner) {
        if (cacheList == null) {
            return;
        }
        final HostOps ops = owner != null ? HOST_OPS_CACHE.get(owner.getClass()) : null;
        addToCacheList(cacheList, entry, owner, ops);
    }

    /**
     * Removes {@code target} from {@code cacheList} in O(1) via swap-remove when its recorded slot
     * still points to {@code target}, or falls back to a single-pass compaction that resynchronizes
     * all remaining slot indices.
     *
     * @param cacheList host {@code CImageResource.cacheList} backing list
     * @param target {@code CImageResource} instance being disposed
     */
    public static void removeFromCacheList(final List<Object> cacheList, final Object target) {
        if (cacheList == null || target == null) {
            return;
        }
        final HostOps ops = HOST_OPS_CACHE.get(target.getClass());
        if (ops == null) {
            return;
        }
        removeFromCacheList(cacheList, target, ops);
    }

    static void addToCacheList(
            final List<Object> cacheList, final Object entry, final Object owner, final HostOps ops) {
        synchronized (cacheList) {
            final int slot = cacheList.size();
            cacheList.add(entry);
            if (owner != null && ops != null) {
                ops.setSlotPlusOne(owner, slot + SLOT_OFFSET);
            }
        }
    }

    static void removeFromCacheList(final List<Object> cacheList, final Object target, final HostOps ops) {
        synchronized (cacheList) {
            final int slotPlusOne = ops.getSlotPlusOne(target);
            if (slotPlusOne == REMOVED_SLOT) {
                return;
            }
            final int size = cacheList.size();
            if (slotPlusOne > UNTRACKED_SLOT) {
                final int slot = slotPlusOne - SLOT_OFFSET;
                if (slot < size && matchesTarget(cacheList.get(slot), target, ops)) {
                    swapRemoveAt(cacheList, slot, ops);
                    ops.setSlotPlusOne(target, REMOVED_SLOT);
                    return;
                }
            }
            scanRemoveAndReindex(cacheList, target, ops);
        }
    }

    private static boolean matchesTarget(final Object entry, final Object target, final HostOps ops) {
        if (entry == null) {
            return false;
        }
        final SoftReference<?> ref = ops.entryRef(entry);
        return ref != null && ref.get() == target;
    }

    private static void swapRemoveAt(final List<Object> cacheList, final int slot, final HostOps ops) {
        final int lastIndex = cacheList.size() - SLOT_OFFSET;
        if (slot != lastIndex) {
            final Object lastEntry = cacheList.get(lastIndex);
            cacheList.set(slot, lastEntry);
            if (lastEntry != null) {
                final SoftReference<?> ref = ops.entryRef(lastEntry);
                final Object movedOwner = ref != null ? ref.get() : null;
                if (movedOwner != null) {
                    ops.setSlotPlusOne(movedOwner, slot + SLOT_OFFSET);
                }
            }
        }
        cacheList.remove(lastIndex);
    }

    private static void scanRemoveAndReindex(final List<Object> cacheList, final Object target, final HostOps ops) {
        final int size = cacheList.size();
        int writeIndex = 0;
        for (int readIndex = 0; readIndex < size; readIndex++) {
            final Object entry = cacheList.get(readIndex);
            if (entry == null) {
                continue;
            }
            final SoftReference<?> ref = ops.entryRef(entry);
            if (ref == null) {
                continue;
            }
            final Object owner = ref.get();
            if (owner == target) {
                continue;
            }
            if (writeIndex != readIndex) {
                cacheList.set(writeIndex, entry);
            }
            if (owner != null) {
                ops.setSlotPlusOne(owner, writeIndex + SLOT_OFFSET);
            }
            writeIndex++;
        }
        for (int index = size - SLOT_OFFSET; index >= writeIndex; index--) {
            cacheList.remove(index);
        }
        ops.setSlotPlusOne(target, REMOVED_SLOT);
    }

    private static HostOps resolveHostOps(final Class<?> hostClass) {
        try {
            final MethodHandle getSlot = HostHandles.staticCall(
                    hostClass, GET_CACHE_SLOT_METHOD, GET_SLOT_TYPE.descriptorString(), GET_SLOT_TYPE);
            final MethodHandle setSlot = HostHandles.staticCall(
                    hostClass, SET_CACHE_SLOT_METHOD, SET_SLOT_TYPE.descriptorString(), SET_SLOT_TYPE);
            final MethodHandle entryRef = HostHandles.staticCall(
                    hostClass, ENTRY_REF_METHOD, ENTRY_REF_TYPE.descriptorString(), ENTRY_REF_TYPE);
            return new MethodHandleHostOps(getSlot, setSlot, entryRef);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /** Host-class operations for reading and updating per-resource cache slots without strong maps. */
    interface HostOps {

        int getSlotPlusOne(Object owner);

        void setSlotPlusOne(Object owner, int slotPlusOne);

        SoftReference<?> entryRef(Object entry);
    }

    private static final class MethodHandleHostOps implements HostOps {

        private final MethodHandle getSlotHandle;
        private final MethodHandle setSlotHandle;
        private final MethodHandle entryRefHandle;

        private MethodHandleHostOps(
                final MethodHandle getSlotHandle, final MethodHandle setSlotHandle, final MethodHandle entryRefHandle) {
            this.getSlotHandle = getSlotHandle;
            this.setSlotHandle = setSlotHandle;
            this.entryRefHandle = entryRefHandle;
        }

        @Override
        public int getSlotPlusOne(final Object owner) {
            try {
                return (int) this.getSlotHandle.invokeExact(owner);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException(failure);
            }
        }

        @Override
        public void setSlotPlusOne(final Object owner, final int slotPlusOne) {
            try {
                this.setSlotHandle.invokeExact(owner, slotPlusOne);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException(failure);
            }
        }

        @Override
        public SoftReference<?> entryRef(final Object entry) {
            try {
                return (SoftReference<?>) this.entryRefHandle.invokeExact(entry);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException(failure);
            }
        }
    }
}
