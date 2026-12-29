package dev.turboism.adapter.cubism.optimization.geometry;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Package-private zero-allocation fallback accessors, thread-confined scratch state, and 4-way
 * PLRU identity cache for {@link MatrixScratchBridge}.
 */
final class MatrixScratchSupport {

    private MatrixScratchSupport() {}

    record FallbackAccessors(
            MethodHandle getEntityHandle,
            MethodHandle getParentEntityHandle,
            MethodHandle getTransformHandle,
            MethodHandle getPositionHandle,
            MethodHandle getEulerAnglesHandle,
            MethodHandle getScaleHandle,
            MethodHandle vectorXHandle,
            MethodHandle vectorYHandle,
            MethodHandle vectorZHandle,
            MethodHandle matrixConstructorHandle,
            MethodHandle matrixDataHandle,
            MethodHandle staticMatrixHandle)
            implements BiPredicate<Object, Object>, BiFunction<Object, Object, Object>, Consumer<Object> {

        @Override
        public boolean test(final Object transform, final Object packetObj) {
            try {
                final Object entity = (Object) getEntityHandle.invokeExact(transform);
                if (entity == null) {
                    return false;
                }
                final Object[] packet = (Object[]) packetObj;
                packet[MatrixScratchBridge.PACKET_PARENT_INDEX] = (Object) getParentEntityHandle.invokeExact(entity);
                return readNode(transform, packet);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }

        @Override
        public Object apply(final Object entity, final Object packetObj) {
            try {
                final Object transform = (Object) getTransformHandle.invokeExact(entity);
                if (transform == null) {
                    return null;
                }
                final Object[] packet = (Object[]) packetObj;
                packet[MatrixScratchBridge.PACKET_PARENT_INDEX] = (Object) getParentEntityHandle.invokeExact(entity);
                return readNode(transform, packet) ? transform : null;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }

        @Override
        public void accept(final Object holderObj) {
            try {
                final Object matrix = (Object) matrixConstructorHandle.invokeExact();
                final Object[] holder = (Object[]) holderObj;
                holder[MatrixScratchBridge.HOLDER_ARRAY_INDEX] = (float[]) matrixDataHandle.invokeExact(matrix);
                holder[MatrixScratchBridge.HOLDER_MATRIX_INDEX] = matrix;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }

        private boolean readNode(final Object transform, final Object[] packet) throws Throwable {
            final Object staticMatrix = (Object) staticMatrixHandle.invokeExact(transform);
            if (staticMatrix != null) {
                packet[MatrixScratchBridge.PACKET_STATIC_MATRIX_INDEX] = staticMatrix;
                packet[MatrixScratchBridge.PACKET_STATIC_DATA_INDEX] =
                        (float[]) matrixDataHandle.invokeExact(staticMatrix);
                return true;
            }
            packet[MatrixScratchBridge.PACKET_STATIC_MATRIX_INDEX] = null;
            final Object position = (Object) getPositionHandle.invokeExact(transform);
            final Object euler = (Object) getEulerAnglesHandle.invokeExact(transform);
            final Object scale = (Object) getScaleHandle.invokeExact(transform);
            if (position == null || euler == null || scale == null) {
                return false;
            }
            final int[] bits = (int[]) packet[MatrixScratchBridge.PACKET_BITS_INDEX];
            writeVectorBits(bits, position, MatrixScratchBridge.PX_BITS);
            writeVectorBits(bits, euler, MatrixScratchBridge.EX_BITS);
            writeVectorBits(bits, scale, MatrixScratchBridge.SX_BITS);
            return true;
        }

        private void writeVectorBits(final int[] bits, final Object vector, final int base) throws Throwable {
            bits[base] = Float.floatToRawIntBits((float) vectorXHandle.invokeExact(vector));
            bits[base + 1] = Float.floatToRawIntBits((float) vectorYHandle.invokeExact(vector));
            bits[base + 2] = Float.floatToRawIntBits((float) vectorZHandle.invokeExact(vector));
        }

        private static RuntimeException wrapThrowable(final Throwable failure) {
            if (failure instanceof RuntimeException runtime) {
                return runtime;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            return new IllegalStateException(failure);
        }
    }

    record FallbackRenderAccessors(
            MethodHandle getMeshContainer,
            MethodHandle getMesh,
            MethodHandle getPositions,
            MethodHandle getStep,
            MethodHandle rendererGetEntity,
            MethodHandle entityGetTransform,
            MethodHandle cameraGetTransform,
            MethodHandle matrixDataReader,
            MethodHandle matrixInvertInto)
            implements BiPredicate<Object, Object>, Function<Object, Object> {

        @Override
        public boolean test(final Object renderer, final Object packetObj) {
            final Object[] packet = (Object[]) packetObj;
            final int[] flags = (int[]) packet[MatrixScratchBridge.SORTING_PACKET_FLAGS_INDEX];
            try {
                final Object container = (Object) getMeshContainer.invokeExact(renderer);
                if (container == null) {
                    flags[MatrixScratchBridge.FLAG_ARRAY_INDEX] = MatrixScratchBridge.SORTING_STATUS_ZERO;
                    return false;
                }
                final Object mesh = (Object) getMesh.invokeExact(container);
                if (mesh == null) {
                    flags[MatrixScratchBridge.FLAG_ARRAY_INDEX] = MatrixScratchBridge.SORTING_STATUS_ZERO;
                    return false;
                }
                final float[] positions = (float[]) getPositions.invokeExact(mesh);
                if (positions == null || positions.length == 0) {
                    flags[MatrixScratchBridge.FLAG_ARRAY_INDEX] = MatrixScratchBridge.SORTING_STATUS_ZERO;
                    return false;
                }
                packet[MatrixScratchBridge.SORTING_PACKET_POSITIONS_INDEX] = positions;
                flags[MatrixScratchBridge.FLAG_ARRAY_INDEX] = (int) getStep.invokeExact(mesh);
                final Object entity = (Object) rendererGetEntity.invokeExact(renderer);
                if (entity == null) {
                    flags[MatrixScratchBridge.FLAG_ARRAY_INDEX] = MatrixScratchBridge.SORTING_STATUS_FALLBACK;
                    return false;
                }
                final Object transform = (Object) entityGetTransform.invokeExact(entity);
                if (transform == null) {
                    flags[MatrixScratchBridge.FLAG_ARRAY_INDEX] = MatrixScratchBridge.SORTING_STATUS_FALLBACK;
                    return false;
                }
                packet[MatrixScratchBridge.SORTING_PACKET_TRANSFORM_INDEX] = transform;
                return true;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw FallbackAccessors.wrapThrowable(failure);
            }
        }

        @Override
        public Object apply(final Object matrix) {
            try {
                return (float[]) matrixDataReader.invokeExact(matrix);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw FallbackAccessors.wrapThrowable(failure);
            }
        }

        Object applyCameraOrInvert(final Object first, final Object second) {
            try {
                if (second == null) {
                    return (Object) cameraGetTransform.invokeExact(first);
                }
                return (Object) matrixInvertInto.invokeExact(first, second);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw FallbackAccessors.wrapThrowable(failure);
            }
        }
    }

    record RenderAccessors(
            Class<?> meshRendererType,
            Class<?> cameraType,
            boolean compiled,
            BiPredicate<Object, Object> rendererProbe,
            Function<Object, Object> matrixDataReader,
            BiFunction<Object, Object, Object> cameraOrInvert) {}

    static final class ScratchMatrix {
        Object instance;
        float[] data;
    }

    static final class ThreadCounters {
        final WeakReference<Thread> owner = new WeakReference<>(Thread.currentThread());
        long calls;
        long cacheHits;
        long identityHits;
        long cacheMisses;
        long staticHits;
        long failures;
        long sortScopeHits;
        long sortScopeFallbacks;

        boolean isDead() {
            final Thread thread = owner.get();
            return thread == null || !thread.isAlive();
        }
    }

    static final class ThreadState {
        final ThreadCounters counters = new ThreadCounters();
        final int[] bits = new int[MatrixScratchBridge.VECTOR_BITS_COUNT];
        final int[] sortingFlags = new int[1];
        final Object[] packet = new Object[MatrixScratchBridge.PACKET_SIZE];
        final Object[] sortingPacket = new Object[MatrixScratchBridge.SORTING_PACKET_SIZE];
        final Object[] matrixOutHolder = new Object[MatrixScratchBridge.HOLDER_SIZE];
        final Object[] staticHolder = new Object[1];
        final float[] scratchA = new float[MatrixScratchBridge.MATRIX_LENGTH];
        final float[] scratchB = new float[MatrixScratchBridge.MATRIX_LENGTH];
        final float[] scratchC = new float[MatrixScratchBridge.MATRIX_LENGTH];
        final ScratchMatrix renderScratch = new ScratchMatrix();
        final ScratchMatrix cameraWorldScratch = new ScratchMatrix();
        final ScratchMatrix cameraInverseScratch = new ScratchMatrix();
        final LocalCache cache = new LocalCache();
        SortScopeFrame[] sortScopeStack = new SortScopeFrame[MatrixScratchBridge.INITIAL_SORT_SCOPE_CAPACITY];
        int sortScopeDepth;
        Object scopedCamera;
        float[] scopedCameraData;

        ThreadState() {
            packet[MatrixScratchBridge.PACKET_BITS_INDEX] = bits;
            sortingPacket[MatrixScratchBridge.SORTING_PACKET_FLAGS_INDEX] = sortingFlags;
        }

        void pushSortScope(final Object camera, final float[] cameraData) {
            if (sortScopeDepth == sortScopeStack.length) {
                sortScopeStack = Arrays.copyOf(sortScopeStack, sortScopeStack.length * 2);
            }
            SortScopeFrame frame = sortScopeStack[sortScopeDepth];
            if (frame == null) {
                frame = new SortScopeFrame();
                sortScopeStack[sortScopeDepth] = frame;
            }
            frame.camera = camera;
            System.arraycopy(cameraData, 0, frame.matrix, 0, MatrixScratchBridge.MATRIX_LENGTH);
            sortScopeDepth++;
            scopedCamera = camera;
            scopedCameraData = frame.matrix;
        }

        void popSortScope() {
            if (sortScopeDepth <= 0) {
                scopedCamera = null;
                scopedCameraData = null;
                return;
            }
            sortScopeDepth--;
            final SortScopeFrame popped = sortScopeStack[sortScopeDepth];
            if (popped != null) {
                popped.camera = null;
            }
            if (sortScopeDepth > 0) {
                final SortScopeFrame parent = sortScopeStack[sortScopeDepth - 1];
                scopedCamera = parent.camera;
                scopedCameraData = parent.matrix;
            } else {
                scopedCamera = null;
                scopedCameraData = null;
            }
        }
    }

    static final class SortScopeFrame {
        Object camera;
        final float[] matrix = new float[MatrixScratchBridge.MATRIX_LENGTH];
    }

    static final class TransformSlot extends WeakReference<Object> {
        boolean valid;
        int pxBits;
        int pyBits;
        int pzBits;
        int exBits;
        int eyBits;
        int ezBits;
        int sxBits;
        int syBits;
        int szBits;
        final float[] matrix;

        TransformSlot(final Object transform, final float[] matrix) {
            super(transform);
            this.matrix = matrix;
        }

        boolean matches(
                final int px,
                final int py,
                final int pz,
                final int ex,
                final int ey,
                final int ez,
                final int sx,
                final int sy,
                final int sz) {
            return pxBits == px
                    && pyBits == py
                    && pzBits == pz
                    && exBits == ex
                    && eyBits == ey
                    && ezBits == ez
                    && sxBits == sx
                    && syBits == sy
                    && szBits == sz;
        }

        void recordState(
                final int px,
                final int py,
                final int pz,
                final int ex,
                final int ey,
                final int ez,
                final int sx,
                final int sy,
                final int sz) {
            pxBits = px;
            pyBits = py;
            pzBits = pz;
            exBits = ex;
            eyBits = ey;
            ezBits = ez;
            sxBits = sx;
            syBits = sy;
            szBits = sz;
            valid = true;
        }
    }

    /**
     * Thread-confined four-way PLRU identity cache preventing 2-way conflict thrashing.
     */
    static final class LocalCache {
        private final TransformSlot[] slots = new TransformSlot[MatrixScratchBridge.CACHE_TOTAL_SLOTS];
        private final int[] hashes = new int[MatrixScratchBridge.CACHE_TOTAL_SLOTS];
        private final byte[] plruBits = new byte[MatrixScratchBridge.CACHE_SET_COUNT];

        TransformSlot findOrBind(final Object transform) {
            final int rawHash = System.identityHashCode(transform);
            final int setIndex = MatrixScratchBridge.mixHash(rawHash) & MatrixScratchBridge.CACHE_SET_MASK;
            final int base = setIndex << MatrixScratchBridge.CACHE_WAY_SHIFT;

            for (int way = 0; way < MatrixScratchBridge.CACHE_WAY_COUNT; way++) {
                final int index = base + way;
                if (hashes[index] == rawHash) {
                    final TransformSlot slot = slots[index];
                    if (slot != null && slot.refersTo(transform)) {
                        markUsed(setIndex, way);
                        return slot;
                    }
                }
            }
            for (int way = 0; way < MatrixScratchBridge.CACHE_WAY_COUNT; way++) {
                final int index = base + way;
                final TransformSlot slot = slots[index];
                if (slot == null || slot.refersTo(null)) {
                    return bindSlot(index, setIndex, way, rawHash, transform, slot);
                }
            }
            final int victimWay = selectVictimWay(setIndex);
            final int victimIndex = base + victimWay;
            return bindSlot(victimIndex, setIndex, victimWay, rawHash, transform, slots[victimIndex]);
        }

        private void markUsed(final int setIndex, final int way) {
            final int bits = plruBits[setIndex] & MatrixScratchBridge.PLRU_BYTE_MASK;
            final int next =
                    switch (way) {
                        case MatrixScratchBridge.WAY_0 -> bits | MatrixScratchBridge.PLRU_SET_WAY0;
                        case MatrixScratchBridge.WAY_1 ->
                            (bits | MatrixScratchBridge.PLRU_SET_WAY1) & MatrixScratchBridge.PLRU_CLEAR_WAY1;
                        case MatrixScratchBridge.WAY_2 ->
                            (bits & MatrixScratchBridge.PLRU_CLEAR_WAY2) | MatrixScratchBridge.PLRU_SET_WAY2;
                        default -> bits & MatrixScratchBridge.PLRU_CLEAR_WAY3;
                    };
            plruBits[setIndex] = (byte) next;
        }

        private int selectVictimWay(final int setIndex) {
            final int bits = plruBits[setIndex] & MatrixScratchBridge.PLRU_BYTE_MASK;
            if ((bits & MatrixScratchBridge.PLRU_RIGHT_MASK) == 0) {
                return (bits & MatrixScratchBridge.PLRU_LEFT_SUB_MASK) == 0
                        ? MatrixScratchBridge.WAY_0
                        : MatrixScratchBridge.WAY_1;
            }
            return (bits & MatrixScratchBridge.PLRU_RIGHT_SUB_MASK) == 0
                    ? MatrixScratchBridge.WAY_2
                    : MatrixScratchBridge.WAY_3;
        }

        private TransformSlot bindSlot(
                final int slotIndex,
                final int setIndex,
                final int way,
                final int rawHash,
                final Object transform,
                final TransformSlot previous) {
            final float[] matrix = previous != null ? previous.matrix : new float[MatrixScratchBridge.MATRIX_LENGTH];
            final TransformSlot bound = new TransformSlot(transform, matrix);
            slots[slotIndex] = bound;
            hashes[slotIndex] = rawHash;
            markUsed(setIndex, way);
            return bound;
        }
    }
}
