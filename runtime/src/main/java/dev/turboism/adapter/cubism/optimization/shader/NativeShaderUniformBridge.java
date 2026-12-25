package dev.turboism.adapter.cubism.optimization.shader;

import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleSignals;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiConsumer;

/**
 * Internal entrypoint for the verified shader uniform-location reuse hook. Host code calls
 * {@link #lookup} instead of a repeated {@code glGetUniformLocation} on every draw; the official
 * query stays the fallback for every ineligible or disabled call. The bridge holds no host type
 * dependency: GL, context and shader members are reached reflectively and cached per class.
 */
public final class NativeShaderUniformBridge {
    private static volatile boolean enabled;
    private static volatile boolean patched;
    private static volatile long invalidationEpoch = 1L;
    private static final int INITIAL_STATE_TABLE_CAPACITY = 64;
    private static final WeakStateTable CACHE = new WeakStateTable(INITIAL_STATE_TABLE_CAPACITY);
    private static final LongAdder HITS = new LongAdder();
    private static final AtomicLong QUERIES = new AtomicLong();
    private static final AtomicLong INVALIDATIONS = new AtomicLong();
    private static final LongAdder MATRIX_HITS = new LongAdder();
    private static final AtomicLong MATRIX_UPLOADS = new AtomicLong();
    static final int MAX_SHADERS = 1024;
    static final int MAX_NAMES = 4096;

    /** Matrix uniform slot identifier for camera {@code projectionMatrix}. */
    public static final int MATRIX_KIND_PROJECTION = 0;

    /** Matrix uniform slot identifier for camera {@code worldToCameraMatrix}. */
    public static final int MATRIX_KIND_WORLD_TO_CAMERA = 1;

    private static final int MATRIX_FLOAT_COUNT = 16;
    private static final int UNKNOWN_LOCATION = Integer.MIN_VALUE;
    private static final int INITIAL_LOCATION_CAPACITY = 16;
    private static final VarHandle STRING_ARRAY_HANDLE = MethodHandles.arrayElementVarHandle(String[].class);

    private static final int INITIAL_ENTRY_CAPACITY = 16;
    private static final int REENTRANT_POOL_LIMIT = 4;
    private static final int USE_PROGRAM_LABEL_CACHE_SIZE = 256;
    private static final String USE_PROGRAM_PREFIX = "use program ";
    private static final String[] USE_PROGRAM_LABELS = buildUseProgramLabels();
    private static final Map.Entry<?, ?>[] EMPTY_ENTRIES = new Map.Entry<?, ?>[0];
    private static final ThreadLocal<EntryPool> ENTRY_POOL = new ThreadLocal<>();
    private static final ThreadLocal<RenderThreadState> THREAD_STATE = new ThreadLocal<>();

    private static final String METHOD_GL_GET_UNIFORM_LOCATION = "glGetUniformLocation";
    private static final String METHOD_GET_CONTEXT = "getContext";
    private static final String METHOD_GET_HANDLE = "getHandle";
    private static final String METHOD_IS_CREATED = "isCreated";
    private static final String METHOD_GET_CURRENT = "getCurrent";
    private static final String METHOD_GET_GL_PROGRAM_ID = "getGlProgramID";
    private static final String METHOD_GET_UNIFORM_MAP = "getUniformMap";

    private static final MethodType GL_QUERY_TYPE =
            MethodType.methodType(int.class, Object.class, int.class, String.class);
    private static final MethodType OBJ_UNARY_TYPE = MethodType.methodType(Object.class, Object.class);
    private static final MethodType LONG_UNARY_TYPE = MethodType.methodType(long.class, Object.class);
    private static final MethodType BOOL_UNARY_TYPE = MethodType.methodType(boolean.class, Object.class);
    private static final MethodType OBJ_ZERO_TYPE = MethodType.methodType(Object.class);
    private static final MethodType INT_UNARY_TYPE = MethodType.methodType(int.class, Object.class);

    static {
        GlFrameLifecycleSignals.registerShaderUniformObserver(new GlFrameLifecycleSignals.ShaderUniformFrameObserver() {
            @Override
            public void beginFrame(final Object gl, final Object context, final long handle) {
                NativeShaderUniformBridge.beginFrame(gl, context, handle);
            }

            @Override
            public void endFrame() {
                NativeShaderUniformBridge.endFrame();
            }

            @Override
            public void invalidateAll() {
                NativeShaderUniformBridge.invalidateAll();
            }
        });
    }

    private NativeShaderUniformBridge() {}

    /**
     * Returns a pre-cached {@code "use program <id>"} label for non-negative small shader program
     * identifiers, falling back to string formatting outside the table.
     *
     * @param programId OpenGL shader program identifier
     * @return exact {@code "use program <programId>"} label
     */
    public static String useProgramLabel(final int programId) {
        return (programId >= 0 && programId < USE_PROGRAM_LABELS.length)
                ? USE_PROGRAM_LABELS[programId]
                : USE_PROGRAM_PREFIX + programId;
    }

    private static String[] buildUseProgramLabels() {
        final String[] labels = new String[USE_PROGRAM_LABEL_CACHE_SIZE];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = USE_PROGRAM_PREFIX + i;
        }
        return labels;
    }

    /** Installer lifecycle switch. Disabling leaves transformed calls on the official path. */
    public static void enabled(boolean value) {
        enabled = value;
        if (!value) {
            CACHE.clearAndAdvanceEpoch();
            final RenderThreadState rs = THREAD_STATE.get();
            if (rs != null) {
                rs.clearAll();
            }
            THREAD_STATE.remove();
            ENTRY_POOL.remove();
        }
    }

    /**
     * Returns whether verified uniform-location reuse is active.
     *
     * @return {@code true} while an admitted installation owns the hook
     */
    public static boolean enabled() {
        return enabled;
    }

    /**
     * Returns whether the exact reviewed host shader definition was transformed.
     *
     * @return {@code true} once the transformer emitted the patched first definition
     */
    public static boolean patched() {
        return patched;
    }

    /**
     * @return total cache hits served without a native uniform query
     */
    public static long hits() {
        return HITS.sum();
    }

    /**
     * @return total calls that reached the official {@code glGetUniformLocation}
     */
    public static long queries() {
        return QUERIES.get();
    }

    /**
     * @return total shader lifecycle invalidations observed
     */
    public static long invalidations() {
        return INVALIDATIONS.get();
    }

    /**
     * Returns total camera-matrix uploads skipped because the shader program already held matching
     * matrix coefficients.
     *
     * @return elided camera-matrix upload count
     */
    public static long matrixHits() {
        return MATRIX_HITS.sum();
    }

    /**
     * Returns total camera-matrix uploads executed through {@code glUniformMatrix4fv}.
     *
     * @return performed camera-matrix upload count
     */
    public static long matrixUploads() {
        return MATRIX_UPLOADS.get();
    }

    static void patched(boolean value) {
        patched = value;
    }

    /**
     * Copies map entries into a thread-local scratch array without allocating iterators.
     *
     * <p>Callers must pair each non-empty result with {@link #releaseMapEntries(Map.Entry[])} to
     * clear retained entry references and return the buffer to the current thread pool.</p>
     *
     * @param map host hash map to snapshot
     * @return a null-terminated scratch entry array, or an empty array when {@code map} is empty
     */
    public static Map.Entry<?, ?>[] borrowMapEntries(final HashMap<?, ?> map) {
        if (map == null || map.isEmpty()) {
            return EMPTY_ENTRIES;
        }
        EntryPool pool = ENTRY_POOL.get();
        if (pool == null) {
            pool = new EntryPool();
            ENTRY_POOL.set(pool);
        }
        return pool.borrow(map);
    }

    /**
     * Returns a previously borrowed entry buffer to the current thread pool and clears references.
     *
     * @param entries scratch entry array previously returned by {@link #borrowMapEntries(HashMap)}
     */
    public static void releaseMapEntries(final Map.Entry<?, ?>[] entries) {
        if (entries == null || entries.length == 0) {
            return;
        }
        final EntryPool pool = ENTRY_POOL.get();
        if (pool == null) {
            return;
        }
        pool.release(entries);
        if (!enabled && !pool.hasInUse()) {
            ENTRY_POOL.remove();
        }
    }

    /**
     * Opens a render-thread frame scope for an already validated OpenGL context so warm per-draw
     * cache hits on this thread and {@code gl} instance skip redundant reflective context checks.
     *
     * @param gl validated host GL instance for this render frame
     * @param context validated current host GL context
     * @param handle non-zero native GL context handle
     */
    public static void beginFrame(final Object gl, final Object context, final long handle) {
        if (!enabled) {
            final RenderThreadState rs = THREAD_STATE.get();
            if (rs != null) {
                rs.clearAll();
                THREAD_STATE.remove();
            }
            return;
        }
        if (gl == null || context == null || handle == 0L) {
            final RenderThreadState rs = THREAD_STATE.get();
            if (rs != null) {
                rs.clearFrame();
            }
            return;
        }
        final RenderThreadState rs = threadState();
        final long epoch = invalidationEpoch;
        rs.syncEpoch(epoch);
        rs.beginFrame(gl, context, handle, epoch);
    }

    /**
     * Closes the active render-thread frame scope and clears frame-retained host references.
     */
    public static void endFrame() {
        final RenderThreadState rs = THREAD_STATE.get();
        if (rs == null) {
            return;
        }
        if (!enabled) {
            rs.clearAll();
            THREAD_STATE.remove();
            return;
        }
        rs.clearFrame();
        rs.syncEpoch(invalidationEpoch);
    }

    /**
     * Resolves a uniform location, reusing the recorded location while the same shader, GL
     * context identity and handle, and program stay current. Every ineligible call (disabled,
     * missing or empty host uniform table, mismatched program, inactive or non-current context)
     * delegates to the official query; the original exception is preserved exactly.
     *
     * @param gl host GL implementation object
     * @param program host program identifier
     * @param name uniform name as passed by the host draw path
     * @param shader host shader instance holding the uniform table
     * @return the uniform location
     */
    public static int lookup(Object gl, int program, String name, Object shader) {
        if (!enabled || program <= 0 || name == null || gl == null || shader == null) {
            return original(gl, program, name);
        }
        final RenderThreadState rs = threadState();
        final long epoch = invalidationEpoch;
        rs.syncEpoch(epoch);
        if (rs.isFrameValid(gl, epoch)) {
            final State warmState = findValidState(rs, shader, rs.frameContext, rs.frameHandle, program, epoch);
            if (warmState != null) {
                final int cached = warmState.lookupLocation(name);
                if (cached != UNKNOWN_LOCATION) {
                    HITS.increment();
                    return cached;
                }
            }
        }
        if (!verifyContextStamp(rs, gl, program, shader)) {
            return original(rs, gl, program, name);
        }
        final Object context = rs.verifiedContext;
        final long handle = rs.verifiedHandle;
        rs.clearVerified();
        final long currentEpoch = invalidationEpoch;
        rs.syncEpoch(currentEpoch);
        State state = findValidState(rs, shader, context, handle, program, currentEpoch);
        if (state != null) {
            final int cached = state.lookupLocation(name);
            if (cached != UNKNOWN_LOCATION) {
                HITS.increment();
                return cached;
            }
        } else {
            state = CACHE.getOrCreate(shader, context, handle, program);
            rs.lastState = state;
        }
        final int location = original(rs, gl, program, name);
        if (!state.invalidated
                && state.epoch == invalidationEpoch
                && location != UNKNOWN_LOCATION
                && CACHE.get(shader) == state) {
            state.putLocation(name, location);
        }
        return location;
    }

    /**
     * Reports whether a camera-invariant 4x4 matrix upload must run for the current shader program
     * and OpenGL context.
     *
     * <p>When the shader program on the current context already holds an identical 16-float matrix
     * at {@code location}, both {@code glUniformMatrix4fv} and its trailing {@code glGetError}
     * check can be skipped safely. Disabled or ineligible contexts fall back to returning
     * {@code true}.</p>
     *
     * @param gl host GL implementation object
     * @param program active host shader program identifier
     * @param shader host shader instance
     * @param kind {@link #MATRIX_KIND_PROJECTION} or {@link #MATRIX_KIND_WORLD_TO_CAMERA}
     * @param location resolved uniform location
     * @param values 16-element column-major matrix coefficients
     * @return {@code true} to execute the native upload, {@code false} to skip it
     */
    public static boolean shouldUploadCameraMatrix(
            final Object gl,
            final int program,
            final Object shader,
            final int kind,
            final int location,
            final float[] values) {
        if (!enabled
                || program <= 0
                || location < 0
                || values == null
                || values.length < MATRIX_FLOAT_COUNT
                || !validMatrixKind(kind)
                || gl == null
                || shader == null) {
            return true;
        }
        final RenderThreadState rs = threadState();
        final long epoch = invalidationEpoch;
        rs.syncEpoch(epoch);
        if (rs.isFrameValid(gl, epoch)) {
            final State warmState = findValidState(rs, shader, rs.frameContext, rs.frameHandle, program, epoch);
            if (warmState != null) {
                if (warmState.matchesMatrix(kind, location, values)) {
                    MATRIX_HITS.increment();
                    return false;
                }
                return true;
            }
        }
        if (!verifyContextStampSafely(rs, gl, program, shader)) {
            return true;
        }
        final Object context = rs.verifiedContext;
        final long handle = rs.verifiedHandle;
        rs.clearVerified();
        final long currentEpoch = invalidationEpoch;
        rs.syncEpoch(currentEpoch);
        final State state = findValidState(rs, shader, context, handle, program, currentEpoch);
        if (state != null && state.matchesMatrix(kind, location, values)) {
            MATRIX_HITS.increment();
            return false;
        }
        return true;
    }

    /**
     * Records a completed camera-matrix upload after both {@code glUniformMatrix4fv} and the host's
     * check return normally.
     *
     * @param gl host GL implementation object
     * @param program active host shader program identifier
     * @param shader host shader instance
     * @param kind {@link #MATRIX_KIND_PROJECTION} or {@link #MATRIX_KIND_WORLD_TO_CAMERA}
     * @param location resolved uniform location
     * @param values 16-element column-major matrix coefficients
     */
    public static void recordCameraMatrix(
            final Object gl,
            final int program,
            final Object shader,
            final int kind,
            final int location,
            final float[] values) {
        MATRIX_UPLOADS.incrementAndGet();
        if (!enabled
                || program <= 0
                || location < 0
                || values == null
                || values.length < MATRIX_FLOAT_COUNT
                || !validMatrixKind(kind)
                || gl == null
                || shader == null) {
            return;
        }
        final RenderThreadState rs = threadState();
        final long epoch = invalidationEpoch;
        rs.syncEpoch(epoch);
        if (rs.isFrameValid(gl, epoch)) {
            final State warmState = findValidState(rs, shader, rs.frameContext, rs.frameHandle, program, epoch);
            if (warmState != null) {
                warmState.storeMatrix(kind, location, values);
                return;
            }
        }
        if (!verifyContextStampSafely(rs, gl, program, shader)) {
            return;
        }
        final Object context = rs.verifiedContext;
        final long handle = rs.verifiedHandle;
        rs.clearVerified();
        final long currentEpoch = invalidationEpoch;
        rs.syncEpoch(currentEpoch);
        State state = findValidState(rs, shader, context, handle, program, currentEpoch);
        if (state == null) {
            state = CACHE.getOrCreate(shader, context, handle, program);
            rs.lastState = state;
        }
        state.storeMatrix(kind, location, values);
    }

    private static State findValidState(
            final RenderThreadState rs,
            final Object shader,
            final Object context,
            final long handle,
            final int program,
            final long epoch) {
        State state = rs.lastState;
        if (state != null
                && !state.invalidated
                && state.epoch == epoch
                && state.shaderRef.get() == shader
                && state.same(context, handle, program)) {
            return state;
        }
        state = CACHE.get(shader);
        if (state != null && !state.invalidated && state.epoch == epoch && state.same(context, handle, program)) {
            rs.lastState = state;
            return state;
        }
        return null;
    }

    private static boolean validMatrixKind(final int kind) {
        return kind == MATRIX_KIND_PROJECTION || kind == MATRIX_KIND_WORLD_TO_CAMERA;
    }

    private static boolean verifyContextStampSafely(
            final RenderThreadState rs, final Object gl, final int program, final Object shader) {
        try {
            return verifyContextStamp(rs, gl, program, shader);
        } catch (RuntimeException | Error ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            rs.clearVerified();
            return false;
        }
    }

    private static boolean verifyContextStamp(
            final RenderThreadState rs, final Object gl, final int program, final Object shader) {
        if (gl == null || shader == null) {
            return false;
        }
        try {
            final GlAccess glApi = rs.glAccess(gl);
            final Object context = (Object) glApi.getContext().invokeExact(gl);
            if (context == null) {
                return false;
            }
            final ContextAccess ctxApi = rs.contextAccess(context);
            final long handle = (long) ctxApi.getHandle().invokeExact(context);
            final ShaderAccess shaderApi = rs.shaderAccess(shader);
            final boolean eligible = handle != 0
                    && (boolean) ctxApi.isCreated().invokeExact(context)
                    && (Object) ctxApi.getCurrent().invokeExact() == context
                    && (int) shaderApi.getProgramId().invokeExact(shader) == program
                    && (Object) shaderApi.getUniformMap().invokeExact(shader) instanceof Map<?, ?> uniforms
                    && !uniforms.isEmpty();
            if (!eligible) {
                return false;
            }
            rs.assignVerified(context, handle);
            return true;
        } catch (IllegalStateException rejected) {
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw wrapOrRethrow(failure);
        }
    }

    /**
     * Drops every recorded location for a shader that reinitializes or changes program.
     *
     * @param shader host shader instance
     */
    public static void invalidate(Object shader) {
        if (shader != null) {
            CACHE.remove(shader);
            final RenderThreadState rs = THREAD_STATE.get();
            if (rs != null && rs.lastState != null && rs.lastState.shaderRef.get() == shader) {
                rs.lastState = null;
            }
        }
        INVALIDATIONS.incrementAndGet();
    }

    /**
     * Drops every recorded uniform location across all shaders when GL programs mutate.
     */
    public static void invalidateAll() {
        CACHE.clearAndAdvanceEpoch();
        final RenderThreadState rs = THREAD_STATE.get();
        if (rs != null) {
            rs.syncEpoch(invalidationEpoch);
        }
        INVALIDATIONS.incrementAndGet();
    }

    private static RenderThreadState threadState() {
        RenderThreadState rs = THREAD_STATE.get();
        if (rs == null) {
            rs = new RenderThreadState();
            THREAD_STATE.set(rs);
        }
        return rs;
    }

    static boolean hasThreadState() {
        return THREAD_STATE.get() != null;
    }

    static boolean hasEntryPool() {
        return ENTRY_POOL.get() != null;
    }

    static boolean hasRetainedThreadStateReferences() {
        final RenderThreadState rs = THREAD_STATE.get();
        return rs != null && rs.hasRetainedReferences();
    }

    private static final class EntryPool {
        private final EntryBuffer[] buffers = new EntryBuffer[REENTRANT_POOL_LIMIT];

        EntryPool() {
            buffers[0] = new EntryBuffer();
        }

        Map.Entry<?, ?>[] borrow(final HashMap<?, ?> map) {
            for (int i = 0; i < REENTRANT_POOL_LIMIT; i++) {
                EntryBuffer buffer = buffers[i];
                if (buffer == null) {
                    buffer = new EntryBuffer();
                    buffers[i] = buffer;
                }
                if (!buffer.inUse) {
                    return buffer.fill(map);
                }
            }
            return allocateFallbackEntries(map);
        }

        void release(final Map.Entry<?, ?>[] entries) {
            for (int i = 0; i < REENTRANT_POOL_LIMIT; i++) {
                final EntryBuffer buffer = buffers[i];
                if (buffer == null) {
                    return;
                }
                if (buffer.entries == entries) {
                    buffer.release();
                    return;
                }
            }
        }

        boolean hasInUse() {
            for (int i = 0; i < REENTRANT_POOL_LIMIT; i++) {
                final EntryBuffer buffer = buffers[i];
                if (buffer == null) {
                    return false;
                }
                if (buffer.inUse) {
                    return true;
                }
            }
            return false;
        }

        private static Map.Entry<?, ?>[] allocateFallbackEntries(final HashMap<?, ?> map) {
            final Map.Entry<?, ?>[] snapshot = new Map.Entry<?, ?>[map.size() + 1];
            final int[] index = {0};
            map.forEach((key, value) -> snapshot[index[0]++] = Map.entry(key, value));
            return snapshot;
        }
    }

    private static final class EntryBuffer implements BiConsumer<Object, Object> {
        boolean inUse;
        private MutableEntry[] nodes;
        Map.Entry<?, ?>[] entries;
        private int size;

        EntryBuffer() {
            this.nodes = new MutableEntry[INITIAL_ENTRY_CAPACITY];
            this.entries = new Map.Entry<?, ?>[INITIAL_ENTRY_CAPACITY + 1];
            for (int i = 0; i < INITIAL_ENTRY_CAPACITY; i++) {
                this.nodes[i] = new MutableEntry();
            }
        }

        Map.Entry<?, ?>[] fill(final HashMap<?, ?> map) {
            inUse = true;
            size = 0;
            try {
                map.forEach(this);
                entries[size] = null;
                return entries;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                release();
                throw wrapOrRethrow(failure);
            }
        }

        @Override
        public void accept(final Object key, final Object value) {
            if (size >= nodes.length) {
                grow();
            }
            final MutableEntry node = nodes[size];
            node.key = key;
            node.value = value;
            entries[size] = node;
            size++;
        }

        void release() {
            for (int i = 0; i < size; i++) {
                entries[i] = null;
                nodes[i].clear();
            }
            size = 0;
            inUse = false;
        }

        private void grow() {
            final int oldCap = nodes.length;
            final int newCap = oldCap << 1;
            final MutableEntry[] newNodes = new MutableEntry[newCap];
            System.arraycopy(nodes, 0, newNodes, 0, oldCap);
            for (int i = oldCap; i < newCap; i++) {
                newNodes[i] = new MutableEntry();
            }
            final Map.Entry<?, ?>[] newEntries = new Map.Entry<?, ?>[newCap + 1];
            System.arraycopy(entries, 0, newEntries, 0, size);
            nodes = newNodes;
            entries = newEntries;
        }
    }

    private static final class MutableEntry implements Map.Entry<Object, Object> {
        Object key;
        Object value;

        void clear() {
            key = null;
            value = null;
        }

        @Override
        public Object getKey() {
            return key;
        }

        @Override
        public Object getValue() {
            return value;
        }

        @Override
        public Object setValue(final Object newValue) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class RenderThreadState {
        private long cachedEpoch;
        private Class<?> lastGlClass;
        private GlAccess lastGlAccess;
        private Class<?> lastContextClass;
        private ContextAccess lastContextAccess;
        private Class<?> lastShaderClass;
        private ShaderAccess lastShaderAccess;

        boolean frameActive;
        Object frameGl;
        Object frameContext;
        long frameHandle;
        long frameEpoch;

        Object verifiedContext;
        long verifiedHandle;

        State lastState;

        void syncEpoch(final long epoch) {
            if (cachedEpoch == epoch) {
                return;
            }
            clearCachedAccessors();
            clearFrame();
            clearVerified();
            cachedEpoch = epoch;
        }

        void clearCachedAccessors() {
            this.lastGlClass = null;
            this.lastGlAccess = null;
            this.lastContextClass = null;
            this.lastContextAccess = null;
            this.lastShaderClass = null;
            this.lastShaderAccess = null;
        }

        void clearAll() {
            clearCachedAccessors();
            clearFrame();
            clearVerified();
            this.cachedEpoch = 0L;
        }

        boolean hasRetainedReferences() {
            return lastGlClass != null
                    || lastGlAccess != null
                    || lastContextClass != null
                    || lastContextAccess != null
                    || lastShaderClass != null
                    || lastShaderAccess != null
                    || frameGl != null
                    || frameContext != null
                    || verifiedContext != null
                    || lastState != null;
        }

        GlAccess glAccess(final Object gl) {
            final Class<?> type = gl.getClass();
            if (type == lastGlClass) {
                return lastGlAccess;
            }
            final GlAccess resolved = GL.get(type);
            lastGlClass = type;
            lastGlAccess = resolved;
            return resolved;
        }

        ContextAccess contextAccess(final Object context) {
            final Class<?> type = context.getClass();
            if (type == lastContextClass) {
                return lastContextAccess;
            }
            final ContextAccess resolved = CONTEXT.get(type);
            lastContextClass = type;
            lastContextAccess = resolved;
            return resolved;
        }

        ShaderAccess shaderAccess(final Object shader) {
            final Class<?> type = shader.getClass();
            if (type == lastShaderClass) {
                return lastShaderAccess;
            }
            final ShaderAccess resolved = SHADER.get(type);
            lastShaderClass = type;
            lastShaderAccess = resolved;
            return resolved;
        }

        void beginFrame(final Object gl, final Object context, final long handle, final long epoch) {
            this.frameGl = gl;
            this.frameContext = context;
            this.frameHandle = handle;
            this.frameEpoch = epoch;
            this.frameActive = true;
        }

        void clearFrame() {
            this.frameActive = false;
            this.frameGl = null;
            this.frameContext = null;
            this.frameHandle = 0L;
            this.frameEpoch = 0L;
            this.lastState = null;
        }

        boolean isFrameValid(final Object gl, final long epoch) {
            if (!frameActive) {
                return false;
            }
            if (frameEpoch != epoch) {
                clearFrame();
                return false;
            }
            return frameGl == gl;
        }

        void assignVerified(final Object context, final long handle) {
            this.verifiedContext = context;
            this.verifiedHandle = handle;
        }

        void clearVerified() {
            this.verifiedContext = null;
            this.verifiedHandle = 0L;
        }
    }

    private static final class LocationTable {
        final String[] names;
        final int[] locations;
        final int mask;

        LocationTable(final int capacity) {
            this.names = new String[capacity];
            this.locations = new int[capacity];
            this.mask = capacity - 1;
        }
    }

    private static final class State {
        final WeakReference<Object> shaderRef;
        final WeakReference<Object> context;
        final long handle;
        final int program;
        final long epoch;
        volatile boolean invalidated;
        volatile LocationTable locations;
        private int locationCount;

        private volatile int matrixSeq;
        private int projectionLocation = UNKNOWN_LOCATION;
        private float[] projectionValues;
        private int worldToCameraLocation = UNKNOWN_LOCATION;
        private float[] worldToCameraValues;

        State(final Object shader, final Object context, final long handle, final int program, final long epoch) {
            this.shaderRef = new WeakReference<>(shader);
            this.context = new WeakReference<>(context);
            this.handle = handle;
            this.program = program;
            this.epoch = epoch;
        }

        void invalidate() {
            this.invalidated = true;
        }

        boolean same(final Object context, final long handle, final int program) {
            return this.context.get() == context && this.handle == handle && this.program == program;
        }

        int lookupLocation(final String name) {
            final LocationTable table = this.locations;
            if (table == null) {
                return UNKNOWN_LOCATION;
            }
            final String[] names = table.names;
            final int mask = table.mask;
            for (int slot = smearNameHash(name) & mask; ; slot = (slot + 1) & mask) {
                final String key = (String) STRING_ARRAY_HANDLE.getAcquire(names, slot);
                if (key == null) {
                    return UNKNOWN_LOCATION;
                }
                if (key.equals(name)) {
                    return table.locations[slot];
                }
            }
        }

        synchronized void putLocation(final String name, final int location) {
            if (invalidated || location == UNKNOWN_LOCATION) {
                return;
            }
            LocationTable table = this.locations;
            if (table == null) {
                table = new LocationTable(INITIAL_LOCATION_CAPACITY);
                final int slot = smearNameHash(name) & table.mask;
                table.locations[slot] = location;
                table.names[slot] = name;
                locationCount = 1;
                this.locations = table;
                return;
            }
            final int mask = table.mask;
            int slot = smearNameHash(name) & mask;
            while (table.names[slot] != null) {
                final String existing = table.names[slot];
                if (existing.equals(name)) {
                    return;
                }
                slot = (slot + 1) & mask;
            }
            if (locationCount >= MAX_NAMES) {
                return;
            }
            if ((locationCount + 1) * 2 > table.names.length) {
                final LocationTable next = new LocationTable(table.names.length << 1);
                final int nextMask = next.mask;
                for (int i = 0; i < table.names.length; i++) {
                    final String existing = table.names[i];
                    if (existing != null) {
                        int dst = smearNameHash(existing) & nextMask;
                        while (next.names[dst] != null) {
                            dst = (dst + 1) & nextMask;
                        }
                        next.locations[dst] = table.locations[i];
                        next.names[dst] = existing;
                    }
                }
                int dst = smearNameHash(name) & nextMask;
                while (next.names[dst] != null) {
                    dst = (dst + 1) & nextMask;
                }
                next.locations[dst] = location;
                next.names[dst] = name;
                locationCount++;
                this.locations = next;
                return;
            }
            table.locations[slot] = location;
            STRING_ARRAY_HANDLE.setRelease(table.names, slot, name);
            locationCount++;
        }

        boolean matchesMatrix(final int kind, final int location, final float[] values) {
            for (int attempt = 0; attempt < 2; attempt++) {
                final int seqBefore = matrixSeq;
                if ((seqBefore & 1) != 0) {
                    return false;
                }
                final int storedLocation;
                final float[] storedValues;
                if (kind == MATRIX_KIND_PROJECTION) {
                    storedLocation = projectionLocation;
                    storedValues = projectionValues;
                } else {
                    storedLocation = worldToCameraLocation;
                    storedValues = worldToCameraValues;
                }
                final boolean matched = storedLocation == location
                        && storedValues != null
                        && Arrays.equals(storedValues, 0, MATRIX_FLOAT_COUNT, values, 0, MATRIX_FLOAT_COUNT);
                VarHandle.loadLoadFence();
                final int seqAfter = matrixSeq;
                if (seqBefore == seqAfter) {
                    return matched;
                }
            }
            return false;
        }

        synchronized void storeMatrix(final int kind, final int location, final float[] values) {
            if (invalidated) {
                return;
            }
            final int seq = matrixSeq;
            matrixSeq = seq + 1;
            if (kind == MATRIX_KIND_PROJECTION) {
                if (projectionValues == null) {
                    projectionValues = new float[MATRIX_FLOAT_COUNT];
                }
                projectionLocation = location;
                System.arraycopy(values, 0, projectionValues, 0, MATRIX_FLOAT_COUNT);
            } else {
                if (worldToCameraValues == null) {
                    worldToCameraValues = new float[MATRIX_FLOAT_COUNT];
                }
                worldToCameraLocation = location;
                System.arraycopy(values, 0, worldToCameraValues, 0, MATRIX_FLOAT_COUNT);
            }
            matrixSeq = seq + 2;
        }

        private static int smearNameHash(final String name) {
            final int hash = name.hashCode();
            return hash ^ (hash >>> 16);
        }
    }

    /** Lock-free open-addressed weak-key table mapping live shaders to their uniform/matrix state. */
    private static final class WeakStateTable {
        private static final int LOAD_DENOMINATOR = 2;
        private static final int GROW_THRESHOLD_DENOMINATOR = 4;
        private static final int IDENTITY_HASH_SHIFT = 16;
        private static final int GOLDEN_RATIO_MIX = 0x9E3779B9;
        private static final WeakKey DEAD_KEY = new WeakKey(null, 0, null);
        private static final WeakKey MOVED_KEY = new WeakKey(null, 0, null);

        private final int initialCapacity;
        private final Object writeLock = new Object();
        private volatile BucketTable currentTable;

        WeakStateTable(final int initialCapacity) {
            this.initialCapacity = initialCapacity;
            this.currentTable = new BucketTable(initialCapacity);
        }

        State get(final Object shader) {
            final int hash = smearIdentityHash(shader);
            BucketTable table = this.currentTable;
            for (; ; ) {
                final AtomicReferenceArray<WeakKey> slots = table.slots;
                final int mask = table.mask;
                boolean moved = false;
                for (int idx = hash & mask, step = 0; step <= mask; idx = (idx + 1) & mask, step++) {
                    final WeakKey key = slots.get(idx);
                    if (key == null) {
                        return null;
                    }
                    if (key == MOVED_KEY) {
                        table = advanceTable(table);
                        moved = true;
                        break;
                    }
                    if (key != DEAD_KEY && key.identityHash == hash && key.get() == shader) {
                        return key.state;
                    }
                }
                if (!moved) {
                    return null;
                }
            }
        }

        State getOrCreate(final Object shader, final Object context, final long handle, final int program) {
            final int hash = smearIdentityHash(shader);
            synchronized (writeLock) {
                final long epoch = invalidationEpoch;
                BucketTable table = this.currentTable;
                for (; ; ) {
                    final AtomicReferenceArray<WeakKey> slots = table.slots;
                    final int mask = table.mask;
                    int firstReusable = -1;
                    boolean exhausted = true;
                    boolean cleared = false;
                    for (int idx = hash & mask, step = 0; step <= mask; idx = (idx + 1) & mask, step++) {
                        final WeakKey key = slots.get(idx);
                        if (key == null) {
                            if (table.used >= MAX_SHADERS && countLiveLocked(table) >= MAX_SHADERS) {
                                table = clearTableLocked(table);
                                cleared = true;
                                break;
                            }
                            if (firstReusable >= 0) {
                                final State created = new State(shader, context, handle, program, epoch);
                                slots.set(firstReusable, new WeakKey(shader, hash, created));
                                return created;
                            }
                            if ((table.used + 1) * LOAD_DENOMINATOR > mask + 1) {
                                exhausted = false;
                                break;
                            }
                            final State created = new State(shader, context, handle, program, epoch);
                            slots.set(idx, new WeakKey(shader, hash, created));
                            table.used++;
                            return created;
                        }
                        if (key == DEAD_KEY || key.get() == null) {
                            if (firstReusable < 0) {
                                firstReusable = idx;
                            }
                            continue;
                        }
                        if (key.identityHash == hash && key.get() == shader) {
                            final State existing = key.state;
                            if (existing != null
                                    && !existing.invalidated
                                    && existing.epoch == epoch
                                    && existing.same(context, handle, program)) {
                                return existing;
                            }
                            if (existing != null) {
                                existing.invalidate();
                            }
                            final State replacement = new State(shader, context, handle, program, epoch);
                            key.state = replacement;
                            return replacement;
                        }
                    }
                    if (cleared) {
                        continue;
                    }
                    if (exhausted && firstReusable >= 0) {
                        if (table.used >= MAX_SHADERS && countLiveLocked(table) >= MAX_SHADERS) {
                            table = clearTableLocked(table);
                            continue;
                        }
                        final State created = new State(shader, context, handle, program, epoch);
                        slots.set(firstReusable, new WeakKey(shader, hash, created));
                        return created;
                    }
                    table = rehashLocked(table);
                }
            }
        }

        void remove(final Object shader) {
            final int hash = smearIdentityHash(shader);
            synchronized (writeLock) {
                final BucketTable table = this.currentTable;
                final AtomicReferenceArray<WeakKey> slots = table.slots;
                final int mask = table.mask;
                for (int idx = hash & mask, step = 0; step <= mask; idx = (idx + 1) & mask, step++) {
                    final WeakKey key = slots.get(idx);
                    if (key == null) {
                        return;
                    }
                    if (key != DEAD_KEY && key != MOVED_KEY && key.identityHash == hash && key.get() == shader) {
                        final State existing = key.state;
                        if (existing != null) {
                            existing.invalidate();
                        }
                        key.state = null;
                        slots.set(idx, DEAD_KEY);
                        return;
                    }
                }
            }
        }

        void clearAndAdvanceEpoch() {
            synchronized (writeLock) {
                invalidationEpoch = invalidationEpoch + 1L;
                clearTableLocked(this.currentTable);
            }
        }

        private BucketTable clearTableLocked(final BucketTable oldTable) {
            final BucketTable emptyTable = new BucketTable(initialCapacity);
            oldTable.next = emptyTable;
            for (int i = 0; i <= oldTable.mask; i++) {
                oldTable.slots.set(i, MOVED_KEY);
            }
            this.currentTable = emptyTable;
            return emptyTable;
        }

        private static int countLiveLocked(final BucketTable table) {
            int live = 0;
            for (int i = 0; i <= table.mask; i++) {
                final WeakKey key = table.slots.get(i);
                if (key != null && key != DEAD_KEY && key != MOVED_KEY && key.get() != null) {
                    live++;
                }
            }
            return live;
        }

        private BucketTable rehashLocked(final BucketTable oldTable) {
            final int capacity = oldTable.mask + 1;
            final int live = countLiveLocked(oldTable);
            if (live >= MAX_SHADERS) {
                return clearTableLocked(oldTable);
            }
            final int nextCapacity = live * GROW_THRESHOLD_DENOMINATOR >= capacity ? capacity << 1 : capacity;
            final BucketTable nextTable = new BucketTable(Math.max(initialCapacity, nextCapacity));
            oldTable.next = nextTable;
            for (int i = 0; i <= oldTable.mask; i++) {
                final WeakKey key = oldTable.slots.getAndSet(i, MOVED_KEY);
                if (key != null && key != DEAD_KEY && key != MOVED_KEY && key.get() != null) {
                    insertMigrated(nextTable, key);
                }
            }
            this.currentTable = nextTable;
            return nextTable;
        }

        private static void insertMigrated(final BucketTable target, final WeakKey key) {
            final int mask = target.mask;
            for (int idx = key.identityHash & mask; ; idx = (idx + 1) & mask) {
                if (target.slots.get(idx) == null) {
                    target.slots.set(idx, key);
                    target.used++;
                    return;
                }
            }
        }

        private BucketTable advanceTable(final BucketTable table) {
            final BucketTable next = table.next;
            return next != null ? next : this.currentTable;
        }

        private static int smearIdentityHash(final Object shader) {
            final int raw = System.identityHashCode(shader) * GOLDEN_RATIO_MIX;
            return raw ^ (raw >>> IDENTITY_HASH_SHIFT);
        }

        private static final class BucketTable {
            final int mask;
            final AtomicReferenceArray<WeakKey> slots;
            int used;
            volatile BucketTable next;

            BucketTable(final int capacity) {
                this.mask = capacity - 1;
                this.slots = new AtomicReferenceArray<>(capacity);
            }
        }

        private static final class WeakKey extends WeakReference<Object> {
            final int identityHash;
            volatile State state;

            WeakKey(final Object referent, final int identityHash, final State state) {
                super(referent);
                this.identityHash = identityHash;
                this.state = state;
            }
        }
    }

    private record GlAccess(MethodHandle glGetUniformLocation, MethodHandle getContext) {}

    private record ContextAccess(MethodHandle getHandle, MethodHandle isCreated, MethodHandle getCurrent) {}

    private record ShaderAccess(MethodHandle getProgramId, MethodHandle getUniformMap) {}

    private static MethodHandle unreflectHandle(
            final Class<?> type, final String name, final MethodType exactType, final Class<?>... args) {
        try {
            final Method target = findPublicMethod(type, name, args);
            final MethodHandle raw;
            if (target != null) {
                raw = MethodHandles.publicLookup().unreflect(target);
            } else {
                final Method fallback = type.getMethod(name, args);
                fallback.setAccessible(true);
                raw = MethodHandles.lookup().unreflect(fallback);
            }
            return raw.asType(exactType);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static Method findPublicMethod(final Class<?> type, final String name, final Class<?>... args) {
        if (type == null) {
            return null;
        }
        if (Modifier.isPublic(type.getModifiers())) {
            try {
                final Method method = type.getMethod(name, args);
                if (Modifier.isPublic(method.getDeclaringClass().getModifiers())) {
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
                return null;
            }
        }
        for (final Class<?> iface : type.getInterfaces()) {
            final Method candidate = findPublicMethod(iface, name, args);
            if (candidate != null) {
                return candidate;
            }
        }
        return findPublicMethod(type.getSuperclass(), name, args);
    }

    private static final ClassValue<GlAccess> GL = new ClassValue<>() {
        @Override
        protected GlAccess computeValue(final Class<?> type) {
            return new GlAccess(
                    unreflectHandle(type, METHOD_GL_GET_UNIFORM_LOCATION, GL_QUERY_TYPE, int.class, String.class),
                    unreflectHandle(type, METHOD_GET_CONTEXT, OBJ_UNARY_TYPE));
        }
    };

    private static final ClassValue<ContextAccess> CONTEXT = new ClassValue<>() {
        @Override
        protected ContextAccess computeValue(final Class<?> type) {
            return new ContextAccess(
                    unreflectHandle(type, METHOD_GET_HANDLE, LONG_UNARY_TYPE),
                    unreflectHandle(type, METHOD_IS_CREATED, BOOL_UNARY_TYPE),
                    unreflectHandle(type, METHOD_GET_CURRENT, OBJ_ZERO_TYPE));
        }
    };

    private static final ClassValue<ShaderAccess> SHADER = new ClassValue<>() {
        @Override
        protected ShaderAccess computeValue(final Class<?> type) {
            return new ShaderAccess(
                    unreflectHandle(type, METHOD_GET_GL_PROGRAM_ID, INT_UNARY_TYPE),
                    unreflectHandle(type, METHOD_GET_UNIFORM_MAP, OBJ_UNARY_TYPE));
        }
    };

    private static RuntimeException wrapOrRethrow(final Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new IllegalStateException(failure);
    }

    private static int original(final Object gl, final int program, final String name) {
        QUERIES.incrementAndGet();
        try {
            return (int) GL.get(gl.getClass()).glGetUniformLocation().invokeExact(gl, program, name);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw wrapOrRethrow(failure);
        }
    }

    private static int original(final RenderThreadState rs, final Object gl, final int program, final String name) {
        QUERIES.incrementAndGet();
        try {
            return (int) rs.glAccess(gl).glGetUniformLocation().invokeExact(gl, program, name);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw wrapOrRethrow(failure);
        }
    }
}
