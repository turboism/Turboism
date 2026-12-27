package dev.turboism.adapter.cubism.optimization.uploadelision;

import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleHooks;
import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadTracker.ClearKind;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadTracker.Compare;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadTracker.Kind;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.nio.Buffer;
import java.nio.IntBuffer;
import java.util.Map;
import java.util.Properties;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge for the skipped-frame upload elision experiment.
 *
 * <p>Like the model-update skip bridge, the injected host bytecode consults JDK
 * functional-interface values stored in {@link System#getProperties()}, so no
 * Turboism class is referenced by the rewritten wrappers. The predicate slot
 * receives {@code (wrapper, gl)}; the wrapper's name-holder, payload buffer and
 * the reviewed {@code shader/A.a(Buffer)J} size are resolved once through
 * {@link HostHandles} (the host JAR lives in the unnamed module, so it is open to that
 * lookup). Signature extraction failures are counted and fall back to the native upload —
 * see {@link SkippedFrameUploadTracker} for the elision rules.</p>
 */
public final class SkippedFrameUploadElisionBridge implements AutoCloseable {

    /** Slot for the {@code BiPredicate<Object,Object>} upload consult. */
    public static final String PREDICATE_PROPERTY = "turboism.upload-elision.predicate";
    /** Slot for the {@code Consumer<Boolean>} arm/disarm control. */
    public static final String GATE_PROPERTY = "turboism.upload-elision.gate";
    /** Slot for the {@code Runnable} buffer-lifecycle clear notification. */
    public static final String LIFECYCLE_PROPERTY = OptimizationProperties.UPLOAD_ELISION_LIFECYCLE_PROPERTY;
    /** Slot for the {@code Runnable} upload-exception notification. */
    public static final String FAILURE_PROPERTY = "turboism.upload-elision.failure";
    /** Slot for a normal native-upload return; success still requires a real error check. */
    public static final String RETURN_PROPERTY = "turboism.upload-elision.return";
    /** Slot observing an existing real GL error result, never issuing a query. */
    public static final String ERROR_PROPERTY = OptimizationProperties.UPLOAD_ELISION_ERROR_PROPERTY;
    /** Payload-free statistics slot. */
    public static final String STATS_PROPERTY = "turboism.upload-elision.stats";
    /**
     * Baseline matching strategy: {@code identity} (default, object identity +
     * size + region) or {@code content} (meta signature plus a
     * {@code Buffer.mismatch} check against a retained payload snapshot —
     * reports {@code snapshotBytes} and {@code compareNanos}).
     */
    public static final String COMPARE_PROPERTY = "turboism.validation.skippedFrameUploadElision.compare";
    /**
     * Production opt-in: installs the elision in content-compare mode, armed
     * unconditionally (no per-leg gate). Default off.
     */
    public static final String ENABLE_PROPERTY = "turboism.optimization.uploadElision";
    /** Retained-payload ceiling in bytes for content mode. */
    public static final String SNAPSHOT_BUDGET_PROPERTY = "turboism.optimization.uploadElision.snapshotBudget";

    /** {@code getContext()} and {@code static getCurrent()} both answer {@code GLContext}. */
    private static final String GL_CONTEXT_DESCRIPTOR = "()Lcom/jogamp/opengl/GLContext;";

    private static final int MAX_KNOWN_SHARED_CONTEXTS = 16;
    private static final long NO_CONTEXT_HANDLE = 0L;
    private static final WeakReference<Object> NO_REF = new WeakReference<>(null);
    private static final WeakReference<Thread> NO_THREAD_REF = new WeakReference<>(null);
    private static final MethodType BUFFER_GET_TYPE = MethodType.methodType(Buffer.class, Object.class);
    private static final MethodType PAYLOAD_SIZE_TYPE = MethodType.methodType(long.class, Object.class, Buffer.class);

    /** Per-wrapper-class cached payload getter and kind; unknown wrapper classes cache {@code null}. */
    private record WrapperMetadata(MethodHandle bufferHandle, Kind kind) {}

    private static final ReflectCaches.PerClassCache<WrapperMetadata> WRAPPER_METADATA =
            ReflectCaches.perClass(type -> {
                final String internalName = type.getName().replace('.', '/');
                if (!SkippedFrameUploadElisionTarget.OWNERS.contains(internalName)) {
                    return null;
                }
                try {
                    final Method method =
                            ReflectAccess.publicMethod(type, SkippedFrameUploadElisionTarget.PAYLOAD_BUFFER_METHOD);
                    if (!Buffer.class.isAssignableFrom(method.getReturnType())) {
                        return null;
                    }
                    final MethodHandle handle = HostHandles.virtual(method, BUFFER_GET_TYPE);
                    final Kind kind =
                            internalName.equals(SkippedFrameUploadElisionTarget.INDEX_OWNER) ? Kind.INDEX : Kind.FLOAT;
                    return new WrapperMetadata(handle, kind);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    return null;
                }
            });

    private final MethodHandle nameHandle;
    private final MethodHandle sizeHandle;
    private final MethodHandle glContext, currentContext, contextCreated, contextShared, contextHandle;
    private final Object lifecycleLock = new Object();
    private final Object trackerLock = new Object();
    private volatile WeakReference<Object> observedGl = NO_REF, observedContext = NO_REF;
    private volatile long observedHandle;
    private volatile boolean hasObservedLifecycle;
    private volatile long validatedEpoch;
    private volatile WeakReference<Thread> validatedThread = NO_THREAD_REF;
    private volatile boolean inSkippedRun;
    private volatile boolean pendingCandidate;
    private volatile int pendingUploadCount;
    private WeakReference<Object> knownSharedContext;
    private long knownSharedHandle;
    private WeakHashMap<Object, Long> knownSharedContexts;
    private final SkippedFrameUploadTracker tracker;
    private final AtomicBoolean active = new AtomicBoolean();
    private final BiPredicate<Object, Object> predicate = this::test;
    private final Consumer<Boolean> gate = this::setArmed;
    private final Runnable lifecycle = this::lifecycleNotify;
    private final Runnable failureNotify = this::exceptionNotify;
    private final Runnable uploadReturn = this::uploadReturned;
    private final BiConsumer<Object, Integer> errorObserver = this::checkedError;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private volatile boolean armed;
    /**
     * Cached {@link OptimizationProperties#MODEL_UPDATE_SKIPPED_FRAME} slot. The slot is one
     * {@link AtomicBoolean} published once per model-update-skip installation, and this bridge is
     * only admitted alongside that hook, so the per-upload system-properties lookup is resolved
     * once. A missing slot is re-resolved until the publisher appears.
     */
    private volatile AtomicBoolean skippedFrameSlot;

    private volatile AtomicLong skippedFrameEpochSlot;

    private Properties installedProperties;

    /**
     * Resolves the reviewed dependency handles on the host loader, in validation mode (per-leg
     * gate, compare mode from {@link #COMPARE_PROPERTY}).
     *
     * @param sizeOwner the generation's payload-size helper, taken from the resolved target so the
     *     bridge never guesses a class name
     * @throws ReflectiveOperationException when any reviewed member is absent
     */
    public SkippedFrameUploadElisionBridge(final ClassLoader loader, final String sizeOwner)
            throws ReflectiveOperationException {
        this(loader, false, sizeOwner);
    }

    /**
     * @param production true for the production opt-in: content compare, armed
     *                   at install, snapshot budget applied
     * @param sizeOwner the generation's payload-size helper, taken from the resolved target
     */
    public SkippedFrameUploadElisionBridge(final ClassLoader loader, final boolean production, final String sizeOwner)
            throws ReflectiveOperationException {
        final Class<?> base = HostHandles.load(loader, SkippedFrameUploadElisionTarget.BASE_OWNER);
        nameHandle = HostHandles.virtual(
                base,
                SkippedFrameUploadElisionTarget.BUFFER_NAME_METHOD,
                "()Ljava/nio/IntBuffer;",
                MethodType.methodType(IntBuffer.class, Object.class));
        final Class<?> helper = HostHandles.load(loader, sizeOwner);
        final Object singleton = ReflectAccess.publicField(helper, OptimizationCommonHostNames.SINGLETON)
                .get(null);
        // The reviewed size entry is pinned by its Buffer parameter; the helper declares it with a
        // primitive return, so it is discovered by name and parameter type, opened on the discovered
        // descriptor, adapted to an exact (Object, Buffer)long shape, and bound to the shader singleton.
        sizeHandle = HostHandles.virtual(
                        ReflectAccess.publicMethod(
                                helper, SkippedFrameUploadElisionTarget.PAYLOAD_SIZE_METHOD, Buffer.class),
                        PAYLOAD_SIZE_TYPE)
                .bindTo(singleton);
        final Class<?> gl = HostHandles.load(loader, "com/jogamp/opengl/GL");
        final Class<?> context = HostHandles.load(loader, "com/jogamp/opengl/GLContext");
        glContext = HostHandles.virtual(
                gl, "getContext", GL_CONTEXT_DESCRIPTOR, MethodType.methodType(Object.class, Object.class));
        currentContext = HostHandles.staticCall(
                context, "getCurrent", GL_CONTEXT_DESCRIPTOR, MethodType.methodType(Object.class));
        contextCreated =
                HostHandles.virtual(context, "isCreated", "()Z", MethodType.methodType(boolean.class, Object.class));
        contextShared =
                HostHandles.virtual(context, "isShared", "()Z", MethodType.methodType(boolean.class, Object.class));
        contextHandle =
                HostHandles.virtual(context, "getHandle", "()J", MethodType.methodType(long.class, Object.class));
        tracker = new SkippedFrameUploadTracker(
                production || "content".equals(System.getProperty(COMPARE_PROPERTY, "identity"))
                        ? Compare.CONTENT
                        : Compare.IDENTITY,
                snapshotBudget());
        armed = production;
    }

    /** Production preference; only an explicit opt-in enables reuse. */
    public static boolean enabledByPreference() {
        return Boolean.parseBoolean(System.getProperty(ENABLE_PROPERTY, "false"));
    }

    private static long snapshotBudget() {
        try {
            return Long.parseLong(System.getProperty(
                    SNAPSHOT_BUDGET_PROPERTY, Long.toString(SkippedFrameUploadTracker.DEFAULT_SNAPSHOT_BUDGET)));
        } catch (NumberFormatException invalid) {
            return SkippedFrameUploadTracker.DEFAULT_SNAPSHOT_BUDGET;
        }
    }

    private void syncPendingUploadCountLocked() {
        pendingUploadCount = tracker.pendingUploadCount();
    }

    private void lifecycleNotify() {
        synchronized (trackerLock) {
            lifecycleNotifyLocked();
        }
    }

    private void lifecycleNotifyLocked() {
        tracker.clearedExternally(ClearKind.LIFECYCLE);
        clearObservedContextLocked();
        syncPendingUploadCountLocked();
    }

    private void clearObservedContextLocked() {
        observedGl = NO_REF;
        observedContext = NO_REF;
        observedHandle = NO_CONTEXT_HANDLE;
        hasObservedLifecycle = false;
        clearValidatedContextLocked();
        pendingCandidate = false;
        inSkippedRun = false;
        knownSharedContext = null;
        knownSharedHandle = NO_CONTEXT_HANDLE;
    }

    private void clearValidatedContextLocked() {
        validatedEpoch = 0L;
        validatedThread = NO_THREAD_REF;
    }

    private void observerFailedLocked() {
        pendingCandidate = false;
        clearValidatedContextLocked();
        tracker.observerFailed();
        syncPendingUploadCountLocked();
    }

    private void clearObservedLifecycleIfActive() {
        if (!hasObservedLifecycle && validatedEpoch == 0L && !pendingCandidate) {
            return;
        }
        synchronized (trackerLock) {
            clearObservedLifecycleLocked();
        }
    }

    private void clearObservedLifecycleLocked() {
        if (hasObservedLifecycle
                || observedGl != NO_REF
                || observedContext != NO_REF
                || observedHandle != NO_CONTEXT_HANDLE
                || validatedEpoch != 0L
                || pendingCandidate) {
            lifecycleNotifyLocked();
        }
    }

    /** Caches shared contexts weakly because JOGL isShared() allocates a weak lookup key per call. */
    private boolean isKnownOrObservedShared(final Object context, final long handle) throws Throwable {
        final WeakReference<Object> cachedContext = knownSharedContext;
        if (cachedContext != null && context == cachedContext.get() && handle == knownSharedHandle) {
            return true;
        }
        if (knownSharedContexts != null) {
            final Long cachedHandle = knownSharedContexts.get(context);
            if (cachedHandle != null && cachedHandle.longValue() == handle) {
                knownSharedContext = new WeakReference<>(context);
                knownSharedHandle = handle;
                return true;
            }
        }
        final boolean shared = (boolean) contextShared.invokeExact(context);
        if (shared) {
            knownSharedContext = new WeakReference<>(context);
            knownSharedHandle = handle;
            if (knownSharedContexts == null) {
                knownSharedContexts = new WeakHashMap<>();
            } else if (knownSharedContexts.size() >= MAX_KNOWN_SHARED_CONTEXTS
                    && !knownSharedContexts.containsKey(context)) {
                knownSharedContexts.clear();
            }
            knownSharedContexts.put(context, handle);
        }
        return shared;
    }

    /** Invalidates at render boundaries: no content is carried across unproven context generations. */
    public static void invalidateUploads() {
        GlFrameLifecycleHooks.invalidateUploads();
    }

    /** Called only for real host error results, including the real deferred frame-end query. */
    public static void observeError(Object gl, int error) {
        GlFrameLifecycleHooks.observeUploadError(gl, error);
    }

    private Object queryActiveContext(final Object gl) throws Throwable {
        if (gl == null) {
            return null;
        }
        final Object context = (Object) glContext.invokeExact(gl);
        if (context == null
                || context != (Object) currentContext.invokeExact()
                || !(boolean) contextCreated.invokeExact(context)) {
            return null;
        }
        return context;
    }

    private boolean confirmValidContextLocked(final Object gl, final Object context, final long handle)
            throws Throwable {
        if (handle == NO_CONTEXT_HANDLE || isKnownOrObservedShared(context, handle)) {
            clearObservedLifecycleLocked();
            return false;
        }
        if (observedGl.get() != gl || observedContext.get() != context || observedHandle != handle) {
            lifecycleNotifyLocked();
            observedGl = new WeakReference<>(gl);
            observedContext = new WeakReference<>(context);
            observedHandle = handle;
            hasObservedLifecycle = true;
        }
        return true;
    }

    private boolean confirmValidContextLocked(
            final Object gl, final Object context, final long handle, final long epoch, final Thread currentThread)
            throws Throwable {
        if (!confirmValidContextLocked(gl, context, handle)) {
            return false;
        }
        if (epoch != 0L) {
            if (validatedThread.get() != currentThread) {
                validatedThread = new WeakReference<>(currentThread);
            }
            validatedEpoch = epoch;
        } else {
            clearValidatedContextLocked();
        }
        return true;
    }

    private boolean hasValidatedEpochMatch(final Object gl, final long epoch, final Thread currentThread) {
        return epoch != 0L
                && epoch == validatedEpoch
                && observedHandle != NO_CONTEXT_HANDLE
                && observedGl.get() == gl
                && observedContext.get() != null
                && validatedThread.get() == currentThread;
    }

    private void uploadReturned() {
        if (!active.get()) {
            pendingCandidate = false;
            clearObservedLifecycleIfActive();
            return;
        }
        if (!pendingCandidate) {
            return;
        }
        final Object gl;
        final long epoch = skippedFrameEpoch();
        final Thread currentThread = Thread.currentThread();
        synchronized (trackerLock) {
            if (!active.get() || !pendingCandidate) {
                return;
            }
            gl = observedGl.get();
            if (gl == null) {
                clearObservedLifecycleLocked();
                return;
            }
            if (hasValidatedEpochMatch(gl, epoch, currentThread)) {
                pendingCandidate = false;
                tracker.uploadReturned(gl);
                syncPendingUploadCountLocked();
                return;
            }
        }
        try {
            final Object context = queryActiveContext(gl);
            if (context == null) {
                pendingCandidate = false;
                clearObservedLifecycleIfActive();
                return;
            }
            final long handle = (long) contextHandle.invokeExact(context);
            synchronized (trackerLock) {
                pendingCandidate = false;
                if (active.get()
                        && observedGl.get() == gl
                        && confirmValidContextLocked(gl, context, handle, epoch, currentThread)) {
                    tracker.uploadReturned(gl);
                    syncPendingUploadCountLocked();
                } else {
                    clearObservedLifecycleLocked();
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            synchronized (trackerLock) {
                observerFailedLocked();
            }
        }
    }

    private void checkedError(final Object gl, final Integer error) {
        if (error == null) {
            return;
        }
        try {
            if (error != 0) {
                synchronized (trackerLock) {
                    tracker.checkedError(gl, error);
                    clearObservedContextLocked();
                    syncPendingUploadCountLocked();
                }
                return;
            }
            if (!active.get() || !hasObservedLifecycle || pendingUploadCount == 0) {
                return;
            }
            final Object context = queryActiveContext(gl);
            if (context == null) {
                clearObservedLifecycleIfActive();
                return;
            }
            final long handle = (long) contextHandle.invokeExact(context);
            synchronized (trackerLock) {
                if (active.get() && observedGl.get() == gl && confirmValidContextLocked(gl, context, handle)) {
                    tracker.checkedError(gl, error);
                    syncPendingUploadCountLocked();
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            synchronized (trackerLock) {
                observerFailedLocked();
            }
        }
    }

    private void exceptionNotify() {
        synchronized (trackerLock) {
            tracker.clearedExternally(ClearKind.EXCEPTION);
            clearObservedContextLocked();
            syncPendingUploadCountLocked();
        }
    }

    /** Occupies the consult/gate/notify/stats slots; refuses to replace another installation. */
    public void install() {
        synchronized (lifecycleLock) {
            if (active.get()) throw new IllegalStateException("upload elision already installed");
            final Properties properties = HostSlotRegistry.backingProperties();
            synchronized (properties) {
                if (properties.containsKey(PREDICATE_PROPERTY)
                        || properties.containsKey(GATE_PROPERTY)
                        || properties.containsKey(LIFECYCLE_PROPERTY)
                        || properties.containsKey(FAILURE_PROPERTY)
                        || properties.containsKey(RETURN_PROPERTY)
                        || properties.containsKey(ERROR_PROPERTY)
                        || properties.containsKey(STATS_PROPERTY)) {
                    throw new IllegalStateException("upload elision slots occupied");
                }
                try {
                    HostSlotRegistry.put(properties, PREDICATE_PROPERTY, predicate);
                    HostSlotRegistry.put(properties, GATE_PROPERTY, gate);
                    HostSlotRegistry.put(properties, LIFECYCLE_PROPERTY, lifecycle);
                    HostSlotRegistry.put(properties, FAILURE_PROPERTY, failureNotify);
                    HostSlotRegistry.put(properties, RETURN_PROPERTY, uploadReturn);
                    HostSlotRegistry.put(properties, ERROR_PROPERTY, errorObserver);
                    HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
                    installedProperties = properties;
                    active.set(true);
                } catch (RuntimeException | Error failure) {
                    HostSlotRegistry.remove(properties, PREDICATE_PROPERTY, predicate);
                    HostSlotRegistry.remove(properties, GATE_PROPERTY, gate);
                    HostSlotRegistry.remove(properties, LIFECYCLE_PROPERTY, lifecycle);
                    HostSlotRegistry.remove(properties, FAILURE_PROPERTY, failureNotify);
                    HostSlotRegistry.remove(properties, RETURN_PROPERTY, uploadReturn);
                    HostSlotRegistry.remove(properties, ERROR_PROPERTY, errorObserver);
                    HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
                    throw failure;
                }
            }
        }
    }

    private void setArmed(final boolean value) {
        armed = value;
    }

    private boolean frameSkipped() {
        try {
            final AtomicBoolean flag = skippedFrameSlot;
            if (flag != null) return flag.get();
            final Object slot = HostSlotRegistry.get(OptimizationProperties.MODEL_UPDATE_SKIPPED_FRAME);
            if (!(slot instanceof AtomicBoolean published)) return false;
            skippedFrameSlot = published;
            return published.get();
        } catch (Throwable denied) {
            FatalErrors.rethrowIfFatal(denied);
            return false;
        }
    }

    private long skippedFrameEpoch() {
        try {
            final AtomicLong counter = skippedFrameEpochSlot;
            if (counter != null) return counter.get();
            final Object slot = HostSlotRegistry.get(OptimizationProperties.MODEL_UPDATE_SKIPPED_FRAME_EPOCH);
            if (!(slot instanceof AtomicLong published)) return 0L;
            skippedFrameEpochSlot = published;
            return published.get();
        } catch (Throwable denied) {
            FatalErrors.rethrowIfFatal(denied);
            return 0L;
        }
    }

    private void handleGatePass() {
        if (inSkippedRun) {
            synchronized (trackerLock) {
                if (inSkippedRun) {
                    inSkippedRun = false;
                    pendingCandidate = false;
                    clearValidatedContextLocked();
                    tracker.markNonSkippedClear();
                    syncPendingUploadCountLocked();
                }
            }
        }
        tracker.recordFastGatePass();
    }

    /**
     * Consulted before each guarded {@code glBufferData}/{@code glBufferSubData}
     * site: short-circuits active/disarmed frames before GLContext or wrapper
     * reflection, caches validated GLContext state per skipped-frame epoch, and
     * delegates skipped-frame decisions to {@link SkippedFrameUploadTracker#consider}.
     */
    private boolean test(final Object wrapper, final Object gl) {
        if (!active.get()) return false;
        if (!armed || !frameSkipped()) {
            handleGatePass();
            return false;
        }
        try {
            if (gl == null) {
                clearObservedLifecycleIfActive();
                return false;
            }
            final long epoch = skippedFrameEpoch();
            final Thread currentThread = Thread.currentThread();
            if (hasValidatedEpochMatch(gl, epoch, currentThread)) {
                synchronized (trackerLock) {
                    if (!active.get()) {
                        return false;
                    }
                    if (hasValidatedEpochMatch(gl, epoch, currentThread)) {
                        return considerLocked(wrapper, gl);
                    }
                }
            }
            final Object context = queryActiveContext(gl);
            if (context == null) {
                clearObservedLifecycleIfActive();
                return false;
            }
            final long handle = (long) contextHandle.invokeExact(context);
            synchronized (trackerLock) {
                if (!active.get() || !confirmValidContextLocked(gl, context, handle, epoch, currentThread)) {
                    return false;
                }
                return considerLocked(wrapper, gl);
            }
        } catch (Throwable observerFailure) {
            FatalErrors.rethrowIfFatal(observerFailure);
            synchronized (trackerLock) {
                observerFailedLocked();
            }
            return false;
        }
    }

    private boolean considerLocked(final Object wrapper, final Object gl) throws Throwable {
        if (!armed || !frameSkipped()) {
            if (inSkippedRun) {
                inSkippedRun = false;
                pendingCandidate = false;
                clearValidatedContextLocked();
                tracker.markNonSkippedClear();
                syncPendingUploadCountLocked();
            }
            tracker.recordFastGatePass();
            return false;
        }
        if (wrapper == null) {
            observerFailedLocked();
            return false;
        }
        final WrapperMetadata metadata = WRAPPER_METADATA.get(wrapper.getClass());
        if (metadata == null) {
            observerFailedLocked();
            return false;
        }
        final IntBuffer names = (IntBuffer) nameHandle.invokeExact(wrapper);
        final Buffer buffer = (Buffer) metadata.bufferHandle().invokeExact(wrapper);
        if (names == null || names.capacity() < 1 || buffer == null) {
            observerFailedLocked();
            return false;
        }
        final int name = names.get(0);
        final long size = (long) sizeHandle.invokeExact(buffer);
        final int position = buffer.position(), limit = buffer.limit();
        if (name <= 0 || size <= 0L || size > Integer.MAX_VALUE * 4L || position < 0 || limit < position) {
            observerFailedLocked();
            return false;
        }
        inSkippedRun = true;
        final boolean elided = tracker.consider(gl, name, size, buffer, position, limit, true, true, metadata.kind());
        pendingCandidate = tracker.hasPendingCandidate();
        syncPendingUploadCountLocked();
        return elided;
    }

    /** Clears owned slots; outstanding consults fall back to the native path. */
    @Override
    public void close() {
        synchronized (lifecycleLock) {
            active.set(false);
            armed = false;
            skippedFrameSlot = null;
            skippedFrameEpochSlot = null;
            final Properties properties = installedProperties;
            installedProperties = null;
            if (properties != null) {
                synchronized (properties) {
                    HostSlotRegistry.remove(properties, PREDICATE_PROPERTY, predicate);
                    HostSlotRegistry.remove(properties, GATE_PROPERTY, gate);
                    HostSlotRegistry.remove(properties, LIFECYCLE_PROPERTY, lifecycle);
                    HostSlotRegistry.remove(properties, FAILURE_PROPERTY, failureNotify);
                    HostSlotRegistry.remove(properties, RETURN_PROPERTY, uploadReturn);
                    HostSlotRegistry.remove(properties, ERROR_PROPERTY, errorObserver);
                    HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
                }
            }
            synchronized (trackerLock) {
                if (knownSharedContexts != null) {
                    knownSharedContexts.clear();
                }
                lifecycleNotifyLocked();
            }
        }
    }

    /** Work counts only; no interaction benefit is inferred from them. */
    public Map<String, Long> snapshot() {
        synchronized (trackerLock) {
            return tracker.snapshot(armed);
        }
    }
}
