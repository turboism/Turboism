package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.modelupdate.DrawableFormDigest;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge for per-object incremental model updates (slice B).
 *
 * <p>Installed as JDK functional-interface values in {@link System#getProperties()} so the
 * injected host bytecode needs no Turboism classes. The installer flips the updater
 * singleton's {@code optimize_skipInterpolationIfParameterNotUpdated} flag; the host's own
 * {@code keyformGrid.c()} then skips interpolation for objects whose bound parameters did
 * not change. Rewritten call sites ask this bridge whether each deformer still needs
 * {@code setDirtyDeformedForm(true)} and whether each ArtMesh still needs its deformed
 * transform; unchanged objects keep last frame's {@code interpolatedForm/deformedForm}.</p>
 *
 * <p>Every gate falls back to native: a disabled flag, an unknown object or any thrown error
 * performs the native mark/transform. Complete authoring-write coverage is not proven,
 * so this experiment is opt-in and must not be enabled by a different optimization's default. Per-frame state lives
 * in identity-keyed sets cleared by {@code beginUpdate} at the update-core entry.</p>
 */
public final class IncrementalUpdateBridge implements AutoCloseable {

    /** Experimental opt-in switch; only explicit true enables reuse, re-read every frame. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.incrementalUpdate";
    /**
     * Experimental admission of glue-only affecter models; persisted as the Performance-page
     * {@code launcher.incrementalUpdateAffecters} setting. Glue output is recomputed by the host
     * from cleared {@code affectedForm}s and the current {@code deformedForm}s every update, so
     * reuse of the latter stays valid; any other affecter type or a host without the glue class
     * keeps the whole model on the native path.
     */
    public static final String AFFECTER_PROPERTY = "turboism.optimization.incrementalUpdateAffecters";
    /** Slot for the {@code Consumer<Object>} update-core entry callback ({model, ctx}). */
    public static final String BEGIN_PROPERTY = "turboism.incremental-update.begin";
    /** Slot for the {@code Consumer<Object>} update-core return callback ({model, ctx}). */
    public static final String END_PROPERTY = "turboism.incremental-update.end";
    /** Slot for the {@code BiConsumer<Object,Object>} dirty-mark call site (deformer, model). */
    public static final String MARK_PROPERTY = "turboism.incremental-update.mark";
    /** Slot for the {@code Function<Object[],Object>} artMesh deform call site. */
    public static final String DEFORM_PROPERTY = "turboism.incremental-update.deform";
    /** Slot for the {@code Consumer<Object>} interpolate-entry recorder (form instance). */
    public static final String FORM_PROPERTY = "turboism.incremental-update.form";
    /** Source rebuild callback, independent of document timestamps and interpolation. */
    public static final String REINIT_PROPERTY = "turboism.incremental-update.reinit";
    /** Payload-free statistics slot. */
    public static final String STATS_PROPERTY = "turboism.incremental-update.stats";
    /** Probe mode: alternating forced-full updates whose drawable digests must match. */
    public static final String PROBE_PROPERTY = "turboism.incremental-update.probe";
    /** Probe mismatch report path (JSON lines, appended). */
    public static final String RESULT_PROPERTY = "turboism.incremental-update.probe.result";

    private static final String BINDING_TABLE = "incremental-update";
    private static final MethodType OBJECT_UNARY = MethodType.methodType(Object.class, Object.class);
    private static final MethodType OBJECT_BINARY = MethodType.methodType(Object.class, Object.class, Object.class);
    private static final MethodType OBJECT_TERNARY =
            MethodType.methodType(Object.class, Object.class, Object.class, Object.class);
    private static final MethodType BOOLEAN_UNARY = MethodType.methodType(boolean.class, Object.class);
    private static final MethodType VOID_BINARY = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType INT_UNARY = MethodType.methodType(int.class, Object.class);
    private static final MethodType FLOAT_UNARY = MethodType.methodType(float.class, Object.class);
    private static final MethodType LONG_UNARY = MethodType.methodType(long.class, Object.class);

    private static volatile boolean configuredDefault = false;
    private static volatile boolean configuredAffecterDefault = true;
    private static volatile boolean enableCached = readEnableFlag(false);
    private static volatile boolean affecterCached = readAffecterFlag(true);
    private static volatile boolean probeCached = readProbeFlag();
    private static final Object NO_PARENT = new Object();

    private final IncrementalUpdateTarget target;
    private final Class<?> modelingDocumentType, editModeType;
    private final DrawableFormDigest formDigest;
    /** Glue affecter type; {@code null} keeps every affecter model on the native path. */
    private final Class<?> glueType;

    private final MethodHandle getSkipInterpolation,
            setSkipInterpolation,
            getAllDeformers,
            getAllArtPaths,
            getAllAffecters,
            getDeformer,
            getParameterSet,
            getAllDrawables,
            getParameters,
            getUpdateVersion,
            paramValue,
            getLastModifiedTime,
            getDoc,
            getSource,
            isModelEditing,
            getCurrentEditMode,
            isEditModeEditing,
            getDirty,
            setDirty,
            deformerInterpolatedForm,
            deformerAnimatedForm,
            getTargetDeformerGuid,
            getDeformerGuid,
            createTransform,
            meshInterpolatedForm,
            meshAnimatedForm,
            meshTransform,
            getDeformedForm,
            getAffectedForm,
            getDrawOrder;
    private final Object updaterInstance;
    private final AtomicBoolean active = new AtomicBoolean();
    private final LongAdder epochs = new LongAdder(),
            markCalls = new LongAdder(),
            markedDirty = new LongAdder(),
            markedClean = new LongAdder(),
            descendantsMarked = new LongAdder(),
            meshDeformed = new LongAdder(),
            meshSkipped = new LongAdder(),
            formsRecorded = new LongAdder(),
            probePairs = new LongAdder(),
            probeSkippedPairs = new LongAdder(),
            probeMismatch = new LongAdder(),
            failures = new LongAdder(),
            digestNanos = new LongAdder(),
            topologyBuilds = new LongAdder();
    private final Consumer<Object> beginCallback = this::beginUpdate;
    private final Consumer<Object> endCallback = this::afterUpdate;
    private final BiConsumer<Object, Object> markCallback = this::markDirty;
    private final Function<Object[], Object> deformCallback = this::deformArtMesh;
    private final Consumer<Object> formCallback = this::formInterpolated;
    private final Consumer<Object> reinitCallback = this::sourceReinitialized;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private final Set<Object> changedForms = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> markedDeformers = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> cleanDeformers = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> previousAnimatedObjects = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> currentAnimatedObjects = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ArrayDeque<Object> descendantQueue = new ArrayDeque<>();
    private final AtomicBoolean updateInProgress = new AtomicBoolean();
    private final AtomicLong invalidationEpoch = new AtomicLong();
    private volatile Thread observedThread;
    private volatile int activeDepth;
    private volatile long baselineEpoch = -1L;
    private long activeEpoch = -1L;
    private WeakReference<Object> lastViewContext = new WeakReference<>(null);
    private WeakReference<Object> lastModel = new WeakReference<>(null);
    private volatile boolean epochFull = true, epochUnsafe = true, priorSkipInterpolation;
    private final BaselineSlot completedSlot = new BaselineSlot();
    private final BaselineSlot pendingSlot = new BaselineSlot();

    private volatile byte[] previousDigest, previousInputs, currentInputs;
    private volatile boolean previousNarrowed;
    private volatile Properties installedProperties;
    private boolean mutationVersionAcquired;
    private volatile DeformerTopology deformerTopology;

    /**
     * Resolves every dependency method of {@code target} on {@code loader}'s host classes.
     *
     * @param target the target
     * @param loader the loader
     * @throws ReflectiveOperationException when any reviewed getter is absent or mistyped
     */
    public IncrementalUpdateBridge(final IncrementalUpdateTarget target, final ClassLoader loader)
            throws ReflectiveOperationException {
        this.target = target;
        final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(BINDING_TABLE, loader);
        modelingDocumentType = binder.loadClass("modelingDocument");
        editModeType = binder.loadClass("editMode");
        final Class<?> meshFormType = binder.loadClass("meshForm");
        final Class<?> pathFormType = binder.loadClass("pathForm");
        getSkipInterpolation = binder.virtual("getSkipInterpolation", BOOLEAN_UNARY);
        setSkipInterpolation = binder.virtual("setSkipInterpolation", VOID_BINARY);
        getAllDeformers = binder.virtual("getAllDeformers", OBJECT_UNARY);
        getAllArtPaths = binder.virtual("getAllArtPaths", OBJECT_UNARY);
        getAllAffecters = binder.virtual("getAllAffecters", OBJECT_UNARY);
        getDeformer = binder.virtual("getDeformer", OBJECT_BINARY);
        getParameterSet = binder.virtual("getParameterSet", OBJECT_UNARY);
        getAllDrawables = binder.virtual("getAllDrawables", OBJECT_UNARY);
        getParameters = binder.virtual("getParameters", OBJECT_UNARY);
        getUpdateVersion = binder.virtual("getUpdateVersion", INT_UNARY);
        paramValue = binder.virtual("paramValue", FLOAT_UNARY);
        getLastModifiedTime = binder.virtual("getLastModifiedTime", LONG_UNARY);
        getDoc = binder.virtual("getDoc", OBJECT_UNARY);
        getSource = binder.virtual("getSource", OBJECT_UNARY);
        isModelEditing = binder.virtual("isModelEditing", BOOLEAN_UNARY);
        getCurrentEditMode = binder.virtual("getCurrentEditMode", OBJECT_UNARY);
        isEditModeEditing = binder.virtual("isEditModeEditing", BOOLEAN_UNARY);
        getDirty = binder.virtual("getDirty", BOOLEAN_UNARY);
        setDirty = binder.virtual("setDirty", VOID_BINARY);
        deformerInterpolatedForm = binder.virtual("deformerInterpolatedForm", OBJECT_UNARY);
        deformerAnimatedForm = binder.virtual("deformerAnimatedForm", OBJECT_UNARY);
        getTargetDeformerGuid = binder.virtual("getTargetDeformerGuid", OBJECT_UNARY);
        getDeformerGuid = binder.virtual("getDeformerGuid", OBJECT_UNARY);
        createTransform = binder.virtual("createTransform", OBJECT_UNARY);
        meshInterpolatedForm = binder.virtual("meshInterpolatedForm", OBJECT_UNARY);
        meshAnimatedForm = binder.virtual("meshAnimatedForm", OBJECT_UNARY);
        meshTransform = binder.virtual("meshTransform", OBJECT_TERNARY);
        getDeformedForm = binder.virtual("getDeformedForm", OBJECT_UNARY);
        getAffectedForm = binder.virtual("getAffectedForm", OBJECT_UNARY);
        getDrawOrder = binder.virtual("getDrawOrder", INT_UNARY);
        formDigest = new DrawableFormDigest(
                meshFormType,
                pathFormType,
                binder.virtual("meshPositions", OBJECT_UNARY),
                binder.virtual("pathPositions", OBJECT_UNARY),
                binder.virtual("curvePointPosition", OBJECT_UNARY),
                binder.virtual("pathPointWidth", FLOAT_UNARY),
                binder.virtual("pathPointOpacity", FLOAT_UNARY),
                binder.virtual("splinePoint", OBJECT_UNARY),
                binder.virtual("splineStartVelocity", OBJECT_UNARY),
                binder.virtual("splineEndVelocity", OBJECT_UNARY),
                binder.virtual("vectorX", FLOAT_UNARY),
                binder.virtual("vectorY", FLOAT_UNARY));
        try {
            updaterInstance = binder.field("updaterInstance").get(null);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("updater singleton unavailable", failure);
        }
        glueType = binder.optionalClass("glue");
    }

    /** Occupies the callback slots and keeps native interpolation until a completed baseline; refuses double install. */
    public synchronized void install() {
        if (active.get()) throw new IllegalStateException("incremental update already installed");
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(BEGIN_PROPERTY)
                    || properties.containsKey(END_PROPERTY)
                    || properties.containsKey(MARK_PROPERTY)
                    || properties.containsKey(DEFORM_PROPERTY)
                    || properties.containsKey(FORM_PROPERTY)
                    || properties.containsKey(REINIT_PROPERTY)
                    || properties.containsKey(STATS_PROPERTY)) {
                throw new IllegalStateException("incremental update slots occupied");
            }
            boolean installed = false;
            try {
                ExternalMutationVersion.acquire(properties);
                mutationVersionAcquired = true;
                HostSlotRegistry.put(properties, BEGIN_PROPERTY, beginCallback);
                HostSlotRegistry.put(properties, END_PROPERTY, endCallback);
                HostSlotRegistry.put(properties, MARK_PROPERTY, markCallback);
                HostSlotRegistry.put(properties, DEFORM_PROPERTY, deformCallback);
                HostSlotRegistry.put(properties, FORM_PROPERTY, formCallback);
                HostSlotRegistry.put(properties, REINIT_PROPERTY, reinitCallback);
                HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
                installedProperties = properties;
                refreshFlags();
                active.set(true);
                installed = true;
            } finally {
                if (!installed) {
                    HostSlotRegistry.remove(properties, BEGIN_PROPERTY, beginCallback);
                    HostSlotRegistry.remove(properties, END_PROPERTY, endCallback);
                    HostSlotRegistry.remove(properties, MARK_PROPERTY, markCallback);
                    HostSlotRegistry.remove(properties, DEFORM_PROPERTY, deformCallback);
                    HostSlotRegistry.remove(properties, FORM_PROPERTY, formCallback);
                    HostSlotRegistry.remove(properties, REINIT_PROPERTY, reinitCallback);
                    HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
                    if (mutationVersionAcquired) {
                        mutationVersionAcquired = false;
                        ExternalMutationVersion.release(properties);
                    }
                }
            }
        }
        try {
            priorSkipInterpolation = (boolean) getSkipInterpolation.invokeExact(updaterInstance);
            setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            close();
            throw new IllegalStateException("host skip flag not writable", failure);
        }
    }

    /**
     * Updates the persisted-config fallback used when {@link #ENABLE_PROPERTY} is unset.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        refreshFlags();
    }

    /**
     * Updates the persisted-config fallback used when {@link #AFFECTER_PROPERTY} is unset.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setAffecterConfiguredDefault(final boolean enabled) {
        configuredAffecterDefault = enabled;
        refreshFlags();
    }

    /**
     * Refreshes cached system-property flags ({@link #ENABLE_PROPERTY}, {@link #AFFECTER_PROPERTY},
     * and {@link #PROBE_PROPERTY}).
     */
    public static void refreshFlags() {
        enableCached = readEnableFlag(configuredDefault);
        affecterCached = readAffecterFlag(configuredAffecterDefault);
        probeCached = readProbeFlag();
    }

    private static boolean readEnableFlag(final boolean defaultValue) {
        try {
            final String explicit = System.getProperty(ENABLE_PROPERTY);
            return explicit == null ? defaultValue : Boolean.parseBoolean(explicit);
        } catch (SecurityException denied) {
            return false;
        }
    }

    private static boolean readAffecterFlag(final boolean defaultValue) {
        try {
            final String explicit = System.getProperty(AFFECTER_PROPERTY);
            return explicit == null ? defaultValue : Boolean.parseBoolean(explicit);
        } catch (SecurityException denied) {
            return false;
        }
    }

    private static boolean readProbeFlag() {
        try {
            return Boolean.getBoolean(PROBE_PROPERTY);
        } catch (SecurityException denied) {
            return false;
        }
    }

    /**
     * Returns whether incremental updates are enabled according to the cached property and default.
     *
     * @return {@code true} if flag enabled succeeds
     */
    public static boolean flagEnabled() {
        return enableCached;
    }

    private boolean enabled() {
        return active.get() && enableCached;
    }

    /**
     * Why glue-affecter models stay on the native path, or {@code null} when this installed
     * bridge admits them. Only meaningful after {@link #install()} succeeded: the host glue
     * class and the affecter switch are both known only once the handles are resolved.
     *
     * @return the affecter reuse refusal
     */
    public String affecterReuseRefusal() {
        if (glueType == null) return "host-glue-class-absent";
        return affecterCached ? null : "preference-disabled";
    }

    /** Invalidates all baseline and pending epoch state so subsequent epochs re-evaluate natively. */
    public synchronized void invalidate() {
        invalidationEpoch.incrementAndGet();
        epochFull = true;
        epochUnsafe = true;
        deformerTopology = null;
        if (updateInProgress.compareAndSet(false, true)) {
            try {
                activeDepth = 0;
                clearUpdateThreadOwnedState();
            } finally {
                updateInProgress.set(false);
            }
        } else if (Thread.currentThread() == observedThread) {
            activeDepth = 0;
            clearUpdateThreadOwnedState();
            updateInProgress.set(false);
        }
    }

    private void clearUpdateThreadOwnedState() {
        completedSlot.clear();
        pendingSlot.clear();
        lastModel = new WeakReference<>(null);
        lastViewContext = new WeakReference<>(null);
        clearHotStateSets();
    }

    private void clearHotStateSets() {
        changedForms.clear();
        markedDeformers.clear();
        cleanDeformers.clear();
        previousAnimatedObjects.clear();
        currentAnimatedObjects.clear();
        visited.clear();
        descendantQueue.clear();
    }

    /** Undo/Redo may rebuild forms in place without a timestamp or interpolation callback. */
    private synchronized void sourceReinitialized(final Object instance) {
        if (!active.get()) return;
        invalidateGeometryState();
    }

    /** Called under the bridge monitor when native geometry can no longer be reused. */
    private void invalidateGeometryState() {
        invalidate();
        previousDigest = null;
        previousInputs = null;
        currentInputs = null;
        previousNarrowed = false;
        try {
            // Also protect a rebuild inside an update already in progress.
            setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
    }

    /** Synchronized slow path when a lock-free hot callback observes a foreign thread. */
    private synchronized void invalidateFromForeignThread() {
        invalidateGeometryState();
    }

    /** Synchronized slow path when a lock-free hot callback catches an unexpected failure. */
    private synchronized void failClosedFromHotPath() {
        invalidationEpoch.incrementAndGet();
        epochFull = true;
        epochUnsafe = true;
        failures.increment();
        if (Thread.currentThread() == observedThread) {
            pendingSlot.clear();
        }
    }

    /** Replacement callbacks must throw to replay the injected native sequence. */
    private void requireUpdateThread() {
        final Thread owner = observedThread;
        if (owner != null && Thread.currentThread() != owner) {
            invalidateFromForeignThread();
            throw new IllegalStateException("incremental callback outside the observed update thread");
        }
    }

    /**
     * Update-core entry: lock-free fast path on the steady-state update thread; delegates first
     * frame, re-entrancy, thread switch, and concurrent invalidation to the synchronized slow path.
     */
    private void beginUpdate(final Object args) {
        final Thread current = Thread.currentThread();
        if (current == observedThread
                && active.get()
                && activeDepth == 0
                && updateInProgress.compareAndSet(false, true)) {
            beginUpdateOwned(args, false);
            return;
        }
        beginUpdateSlow(args);
    }

    private synchronized void beginUpdateSlow(final Object args) {
        try {
            final Thread current = Thread.currentThread();
            if (activeDepth > 0 && observedThread != null && current != observedThread) {
                invalidationEpoch.incrementAndGet();
                epochFull = true;
                epochUnsafe = true;
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
                return;
            }
            if (activeDepth > 0 && current == observedThread) {
                activeDepth++;
                invalidationEpoch.incrementAndGet();
                completedSlot.clear();
                pendingSlot.clear();
                epochFull = true;
                epochUnsafe = true;
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
                return;
            }
            if (!updateInProgress.compareAndSet(false, true)) {
                invalidationEpoch.incrementAndGet();
                epochFull = true;
                epochUnsafe = true;
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
                return;
            }
            boolean threadSwitched = false;
            if (observedThread == null) {
                observedThread = current;
            } else if (observedThread != current) {
                observedThread = current;
                threadSwitched = true;
            }
            beginUpdateOwned(args, threadSwitched);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            epochFull = true;
            epochUnsafe = true;
            pendingSlot.clear();
            failures.increment();
        }
    }

    private void beginUpdateOwned(final Object args, final boolean threadSwitched) {
        activeDepth = 1;
        try {
            epochFull = true;
            epochUnsafe = true;
            final long startEpoch = invalidationEpoch.get();
            activeEpoch = startEpoch;
            if (threadSwitched || startEpoch != baselineEpoch) {
                completedSlot.clear();
                deformerTopology = null;
                clearHotStateSets();
            }
            pendingSlot.clear();
            setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
            if (!(args instanceof Object[] pair) || pair.length < 2 || pair[0] == null) {
                completedSlot.clear();
                return;
            }
            final Object model = pair[0], ctx = pair[1];
            final boolean modelChanged = model != lastModel.get();
            final boolean viewContextChanged = ctx != lastViewContext.get();
            if (threadSwitched || modelChanged || viewContextChanged) {
                completedSlot.clear();
                deformerTopology = null;
                clearHotStateSets();
                lastModel = new WeakReference<>(model);
                lastViewContext = new WeakReference<>(ctx);
            }
            epochs.increment();
            changedForms.clear();
            markedDeformers.clear();
            cleanDeformers.clear();
            currentAnimatedObjects.clear();
            final Object editMode = ctx == null ? null : (Object) getCurrentEditMode.invokeExact(ctx);
            final Object source = (Object) getSource.invokeExact(model);
            final Object parameters = (Object) getParameterSet.invokeExact(model);
            // Unknown authoring state cannot prove that cached geometry is reusable.
            final boolean editing = source == null
                    || !editModeType.isInstance(editMode)
                    || (boolean) isModelEditing.invokeExact(source)
                    || (boolean) isEditModeEditing.invokeExact(editMode);
            Object document = ctx == null ? null : (Object) getDoc.invokeExact(ctx);
            if (!modelingDocumentType.isInstance(document)) document = null;
            final long documentModified =
                    document == null ? Long.MIN_VALUE : (long) getLastModifiedTime.invokeExact(document);
            final long externalMutationVersion = readExternalMutationVersion();
            final DeformerTopology cachedTopology = deformerTopology;
            if (cachedTopology != null
                    && (editing
                            || document == null
                            || source == null
                            || !cachedTopology.matches(model, source, documentModified, externalMutationVersion))) {
                deformerTopology = null;
            }
            final boolean enabled = enabled();
            final boolean authoringFull = editing
                    || document == null
                    || parameters == null
                    || !completedSlot.matches(
                            model, ctx, source, parameters, document, documentModified, externalMutationVersion);
            completedSlot.clear();
            pendingSlot.set(
                    model,
                    ctx,
                    source,
                    parameters,
                    document,
                    documentModified,
                    externalMutationVersion,
                    editing,
                    enabled);
            final boolean probe = probeCached;
            epochUnsafe = !enabled || authoringFull || unsafe(model);
            epochFull = epochUnsafe || authoringFull || (probe && (epochs.sum() & 1L) == 1L);
            if (invalidationEpoch.get() != startEpoch || !active.get()) {
                pendingSlot.clear();
                epochFull = true;
                epochUnsafe = true;
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
                return;
            }
            setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.valueOf(enabled && !epochFull));
            if (probe) {
                currentInputs = inputsVersion(model, ctx);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            epochFull = true;
            epochUnsafe = true;
            completedSlot.clear();
            pendingSlot.clear();
            failures.increment();
        }
    }

    private static long readExternalMutationVersion() {
        return ExternalMutationVersion.read();
    }

    /** Records an interpolated form instance; recorded means "parameters changed". */
    private void formInterpolated(final Object form) {
        final Thread owner = observedThread;
        if (owner != null && Thread.currentThread() != owner) {
            return;
        }
        if (epochFull || !pendingSlot.valid) {
            return;
        }
        try {
            if (form != null) {
                changedForms.add(form);
                if (!cleanDeformers.isEmpty()) {
                    cleanDeformers.clear();
                }
                formsRecorded.increment();
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failClosedFromHotPath();
        }
    }

    /**
     * The loop-1 dirty-mark call site: sets the host flag only when this deformer is proven
     * changed, propagated-dirty or animated; anything unknown marks dirty (full fallback).
     */
    private void markDirty(final Object deformer, final Object model) {
        requireUpdateThread();
        markCalls.increment();
        try {
            if (deformer == null || model == null) {
                if (deformer != null) setDirty.invokeExact(deformer, (Object) Boolean.TRUE);
                return;
            }
            if (epochFull) {
                if (pendingSlot.valid && (Object) deformerAnimatedForm.invokeExact(deformer) != null) {
                    currentAnimatedObjects.add(deformer);
                }
                setDirty.invokeExact(deformer, (Object) Boolean.TRUE);
                return;
            }
            if (cleanDeformers.contains(deformer)) {
                markedClean.increment();
                return;
            }
            final boolean animated = (Object) deformerAnimatedForm.invokeExact(deformer) != null;
            if (animated && pendingSlot.valid) {
                currentAnimatedObjects.add(deformer);
            }
            final boolean dirty = animated
                    || previousAnimatedObjects.contains(deformer)
                    || markedDeformers.contains(deformer)
                    || (boolean) getDirty.invokeExact(deformer)
                    || changedForms.contains((Object) deformerInterpolatedForm.invokeExact(deformer))
                    || ancestorChanged(deformer, model);
            if (dirty) {
                cleanDeformers.remove(deformer);
                setDirty.invokeExact(deformer, (Object) Boolean.TRUE);
                markedDeformers.add(deformer);
                markedDirty.increment();
                markDescendants(deformer, model);
            } else {
                cleanDeformers.add(deformer);
                markedClean.increment();
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failClosedFromHotPath();
            try {
                if (deformer != null) setDirty.invokeExact(deformer, (Object) Boolean.TRUE);
            } catch (Throwable nested) {
                FatalErrors.rethrowIfFatal(nested);
                failures.increment();
            }
        }
    }

    /** Any ancestor marked this frame, parameter-changed or animated propagates dirt. */
    private boolean ancestorChanged(final Object deformer, final Object model) throws Throwable {
        visited.clear();
        final DeformerTopology topology = topology(model);
        Object current = deformer;
        for (int depth = 0; depth < 256; depth++) {
            if (!visited.add(current)) {
                cleanDeformers.addAll(visited);
                return false;
            }
            final Object parent = parentOf(current, model, topology);
            if (parent == null || parent == current) {
                cleanDeformers.addAll(visited);
                return false;
            }
            if (cleanDeformers.contains(parent)) {
                cleanDeformers.addAll(visited);
                return false;
            }
            final boolean parentAnimated = (Object) deformerAnimatedForm.invokeExact(parent) != null;
            if (parentAnimated && pendingSlot.valid) {
                currentAnimatedObjects.add(parent);
            }
            if (parentAnimated
                    || previousAnimatedObjects.contains(parent)
                    || markedDeformers.contains(parent)
                    || (boolean) getDirty.invokeExact(parent)
                    || changedForms.contains((Object) deformerInterpolatedForm.invokeExact(parent))) {
                return true;
            }
            current = parent;
        }
        return true;
    }

    private Object parentOf(final Object deformer, final Object model, final DeformerTopology topology)
            throws Throwable {
        final Object cachedParent = topology.parentByDeformer().get(deformer);
        if (cachedParent != null) {
            return cachedParent == NO_PARENT ? null : cachedParent;
        }
        final Object guid = (Object) getTargetDeformerGuid.invokeExact(deformer);
        if (guid == null) return null;
        final Object parent = (Object) getDeformer.invokeExact(model, guid);
        return parent == deformer ? null : parent;
    }

    /** Eagerly flags every descendant so later-processed children still transform. */
    private void markDescendants(final Object deformer, final Object model) throws Throwable {
        final Map<Object, List<Object>> childrenByParent = topology(model).childrenByParent();
        if (childrenByParent.get(deformer) == null) return;
        final ArrayDeque<Object> pending = descendantQueue;
        pending.clear();
        pending.add(deformer);
        while (!pending.isEmpty()) {
            final Object parent = pending.removeFirst();
            final List<Object> kids = childrenByParent.get(parent);
            if (kids == null) continue;
            for (final Object child : kids) {
                if (markedDeformers.add(child)) {
                    cleanDeformers.remove(child);
                    setDirty.invokeExact(child, (Object) Boolean.TRUE);
                    descendantsMarked.increment();
                    pending.add(child);
                }
            }
        }
    }

    /** Cross-frame deformer topology and affecter-safety cache bound to (model, source, documentModified, externalMutationVersion). */
    private DeformerTopology topology(final Object model) throws Throwable {
        final BaselineSlot current = pendingSlot;
        final DeformerTopology cached = deformerTopology;
        if (cached != null
                && current.valid
                && !current.editing
                && current.document != null
                && current.source != null
                && cached.matches(model, current.source, current.modified, current.externalMutationVersion)) {
            return cached;
        }
        final DeformerTopology built = DeformerTopology.build(
                model,
                current,
                NO_PARENT,
                glueType,
                getAllDeformers,
                getDeformerGuid,
                getTargetDeformerGuid,
                getDeformer,
                getAllArtPaths,
                getAllAffecters);
        if (current.valid
                && current.model == model
                && !current.editing
                && current.document != null
                && current.source != null) {
            deformerTopology = built;
        }
        topologyBuilds.increment();
        return built;
    }

    /**
     * The artMesh deform call site: runs the native transform when the mesh, its target
     * deformer or the model's unsafe inputs changed; otherwise keeps last deformedForm.
     *
     * @param args {@code [preDeformForm, targetDeformer, deformedFormOut, artMesh]}
     */
    private Object deformArtMesh(final Object[] args) {
        requireUpdateThread();
        try {
            if (args == null || args.length < 4) {
                throw new IllegalStateException("deform args absent");
            }
            final Object preDeform = args[0], target3 = args[1], out = args[2], mesh = args[3];
            final boolean animated = mesh != null && (Object) meshAnimatedForm.invokeExact(mesh) != null;
            if (animated && pendingSlot.valid) {
                currentAnimatedObjects.add(mesh);
            }
            final boolean deform = epochFull
                    || epochUnsafe
                    || target3 == null
                    || out == null
                    || animated
                    || (mesh != null && previousAnimatedObjects.contains(mesh))
                    || changedForms.contains((Object) meshInterpolatedForm.invokeExact(mesh))
                    || markedDeformers.contains(target3);
            if (!deform) {
                meshSkipped.increment();
                return out;
            }
            meshDeformed.increment();
            final Object transform = (Object) createTransform.invokeExact(target3);
            return (Object) meshTransform.invokeExact(preDeform, transform, out);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failClosedFromHotPath();
            // Rethrow so the injected fallback re-executes the exact native sequence.
            if (failure instanceof RuntimeException runtime) throw runtime;
            if (failure instanceof Error error) throw error;
            throw new IllegalStateException(failure);
        }
    }

    /** Update-core return: lock-free fast path on the steady-state update thread. */
    private void afterUpdate(final Object args) {
        if (Thread.currentThread() == observedThread && activeDepth == 1) {
            afterUpdateFast(args);
            return;
        }
        afterUpdateSlow(args);
    }

    private synchronized void afterUpdateSlow(final Object args) {
        if (observedThread != null && Thread.currentThread() != observedThread) {
            return;
        }
        try {
            if (activeDepth > 1) {
                activeDepth--;
                pendingSlot.clear();
                return;
            }
            if (activeDepth == 1) {
                afterUpdateFast(args);
            }
        } finally {
            try {
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.increment();
            }
        }
    }

    private void afterUpdateFast(final Object args) {
        try {
            if (!(args instanceof Object[] pair) || pair.length < 2) {
                completedSlot.clear();
                pendingSlot.clear();
                currentAnimatedObjects.clear();
                epochFull = true;
                epochUnsafe = true;
                previousDigest = null;
                previousInputs = null;
                currentInputs = null;
                previousNarrowed = false;
                return;
            }
            final long endEpoch = invalidationEpoch.get();
            final boolean unchangedEpoch = endEpoch == activeEpoch && active.get();
            if (unchangedEpoch && pendingSlot.valid && pair[0] == pendingSlot.model && pair[1] == pendingSlot.context) {
                completedSlot.copyFrom(pendingSlot);
                baselineEpoch = endEpoch;
                previousAnimatedObjects.clear();
                previousAnimatedObjects.addAll(currentAnimatedObjects);
            } else {
                completedSlot.clear();
                previousAnimatedObjects.clear();
                if (!unchangedEpoch) {
                    deformerTopology = null;
                }
            }
            pendingSlot.clear();
            currentAnimatedObjects.clear();
            if (!probeCached || !unchangedEpoch || pair[0] == null) return;
            final Object model = pair[0];
            final byte[] digest;
            try {
                digest = digest(model);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                probeMismatch.increment();
                writeProbe(null, failure);
                previousDigest = null;
                previousNarrowed = false;
                return;
            }
            if (invalidationEpoch.get() != endEpoch) {
                return;
            }
            if (previousNarrowed && epochFull && previousDigest != null && previousInputs != null) {
                if (currentInputs != null && Arrays.equals(previousInputs, currentInputs)) {
                    probePairs.increment();
                    if (!Arrays.equals(previousDigest, digest)) {
                        probeMismatch.increment();
                        writeProbe(digest, null);
                    }
                } else {
                    probeSkippedPairs.increment();
                }
            }
            previousDigest = digest;
            previousNarrowed = !epochFull;
            previousInputs = currentInputs;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            completedSlot.clear();
            pendingSlot.clear();
            epochFull = true;
            epochUnsafe = true;
            failures.increment();
        } finally {
            activeDepth = 0;
            updateInProgress.set(false);
            try {
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.increment();
            }
        }
    }

    private byte[] inputsVersion(final Object model, final Object ctx) throws Throwable {
        return IncrementalUpdateProbe.inputsVersion(
                model,
                ctx,
                modelingDocumentType,
                editModeType,
                getParameterSet,
                getUpdateVersion,
                getParameters,
                paramValue,
                getDoc,
                getLastModifiedTime,
                getCurrentEditMode,
                isEditModeEditing);
    }

    /**
     * Evaluates affecter/artPath safety via the cached {@link DeformerTopology} lifecycle bound to
     * {@code (model, source, documentModified, externalMutationVersion)}, avoiding per-frame
     * {@code O(A)} scans while still reacting immediately to {@link #AFFECTER_PROPERTY} changes.
     */
    private boolean unsafe(final Object model) throws Throwable {
        return topology(model).isUnsafe(affecterCached);
    }

    private byte[] digest(final Object model) throws Throwable {
        final long started = System.nanoTime();
        try {
            // Glue writes into affectedForm, which the deformer/mesh reuse never touches.
            return formDigest.digestDrawables(model, getAllDrawables, getDeformedForm, getAffectedForm, getDrawOrder);
        } finally {
            digestNanos.add(System.nanoTime() - started);
        }
    }

    private void writeProbe(final byte[] post, final Throwable failure) {
        IncrementalUpdateProbe.writeProbe(RESULT_PROPERTY, target.version(), post, failure, failures::increment);
    }

    /**
     * Work counts only; no interaction benefit is inferred from them.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        return Map.ofEntries(
                Map.entry("active", active.get() ? 1L : 0L),
                Map.entry("epochs", epochs.sum()),
                Map.entry("markCalls", markCalls.sum()),
                Map.entry("markedDirty", markedDirty.sum()),
                Map.entry("markedClean", markedClean.sum()),
                Map.entry("descendantsMarked", descendantsMarked.sum()),
                Map.entry("meshDeformed", meshDeformed.sum()),
                Map.entry("meshSkipped", meshSkipped.sum()),
                Map.entry("formsRecorded", formsRecorded.sum()),
                Map.entry("probePairs", probePairs.sum()),
                Map.entry("probeSkippedPairs", probeSkippedPairs.sum()),
                Map.entry("probeMismatch", probeMismatch.sum()),
                Map.entry("failures", failures.sum()),
                Map.entry("digestNanos", digestNanos.sum()),
                Map.entry("topologyBuilds", topologyBuilds.sum()));
    }

    /** Clears owned slots and restores the host skip flag to its pre-install value. */
    @Override
    public synchronized void close() {
        active.set(false);
        invalidate();
        observedThread = null;
        try {
            setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.valueOf(priorSkipInterpolation));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            epochFull = true;
            epochUnsafe = true;
            failures.increment();
        }
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null)
            synchronized (properties) {
                HostSlotRegistry.remove(properties, BEGIN_PROPERTY, beginCallback);
                HostSlotRegistry.remove(properties, END_PROPERTY, endCallback);
                HostSlotRegistry.remove(properties, MARK_PROPERTY, markCallback);
                HostSlotRegistry.remove(properties, DEFORM_PROPERTY, deformCallback);
                HostSlotRegistry.remove(properties, FORM_PROPERTY, formCallback);
                HostSlotRegistry.remove(properties, REINIT_PROPERTY, reinitCallback);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
                if (mutationVersionAcquired) {
                    mutationVersionAcquired = false;
                    ExternalMutationVersion.release(properties);
                }
            }
    }
}
