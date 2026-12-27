package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.optimization.modelupdate.DrawableFormDigest;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateTarget.Dep;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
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

    private static final String CM = "com.live2d.cubism.doc.model.CModel";
    private static final String PS = "com.live2d.cubism.doc.model.param.CParameterSet";
    private static final String CP = "com.live2d.cubism.doc.model.param.CParameter";
    private static final String CX = "com.live2d.cubism.view.context.CEViewContext";
    private static final String SOURCE = "com.live2d.cubism.doc.model.CModelSource";
    private static final String DOC = "com.live2d.cubism.doc.modeling.CModelingDocument";
    private static final String EM = "com.live2d.cubism.doc.ACEditMode";
    private static final String ACD = "com.live2d.cubism.doc.model.deformer.ACDeformer";
    private static final String CAM = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh";
    private static final String MF = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm";
    private static final String PF = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm";
    private static final String DR = "com.live2d.cubism.doc.model.drawable.ACDrawable";
    private static final String PP = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint";
    private static final String SP = "com.live2d.graphics.splineCurve.CSplineCurvePoint";
    private static final String GV = "com.live2d.graphics3d.type.GVector2";

    private static volatile boolean configuredDefault = false;
    private static volatile boolean configuredAffecterDefault = true;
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
    private volatile Thread observedThread;
    private int activeDepth;
    private WeakReference<Object> lastViewContext = new WeakReference<>(null);
    private WeakReference<Object> lastModel = new WeakReference<>(null);
    private volatile boolean epochFull = true, epochUnsafe = true, priorSkipInterpolation;
    private volatile boolean pendingHotStateClear;
    private UpdateBaseline completedUpdate;
    private volatile UpdateBaseline pendingUpdate;

    private record UpdateBaseline(
            Object model,
            Object context,
            Object source,
            Object parameters,
            Object document,
            long modified,
            long externalMutationVersion,
            boolean editing,
            boolean enabled) {}

    private record DeformerTopology(
            Object model,
            Object source,
            long documentModified,
            long externalMutationVersion,
            Map<Object, List<Object>> childrenByParent,
            Map<Object, Object> parentByDeformer) {
        boolean matches(
                final Object model,
                final Object source,
                final long documentModified,
                final long externalMutationVersion) {
            return this.model == model
                    && this.source == source
                    && this.documentModified == documentModified
                    && this.externalMutationVersion == externalMutationVersion;
        }
    }

    private volatile byte[] previousDigest, previousInputs, currentInputs;
    private volatile boolean previousNarrowed;
    private volatile Properties installedProperties;
    private boolean mutationVersionAcquired;
    private volatile DeformerTopology deformerTopology;

    /**
     * Resolves every dependency method of {@code target} on {@code loader}'s host classes.
     *
     * @throws ReflectiveOperationException when any reviewed getter is absent or mistyped
     */
    public IncrementalUpdateBridge(final IncrementalUpdateTarget target, final ClassLoader loader)
            throws ReflectiveOperationException {
        this.target = target;
        modelingDocumentType = Class.forName(DOC, false, loader);
        editModeType = Class.forName(EM, false, loader);
        final Class<?> meshFormType = Class.forName(MF, false, loader);
        final Class<?> pathFormType = Class.forName(PF, false, loader);
        final Map<Dep, MethodHandle> handles = resolve(target, loader);
        final String up = target.updater().replace('/', '.');
        getSkipInterpolation = handles.get(dep(up, OptimizationModelHostNames.GET_SKIP_INTERPOLATION, "()Z"));
        setSkipInterpolation = handles.get(dep(up, OptimizationModelHostNames.SET_SKIP_INTERPOLATION, "(Z)V"));
        getAllDeformers = handles.get(dep(CM, "getAllDeformers"));
        getAllArtPaths = handles.get(dep(CM, "getAllArtPaths"));
        getAllAffecters = handles.get(dep(CM, "getAllAffecters"));
        getDeformer = handles.get(dep(CM, "getDeformer"));
        getParameterSet = handles.get(dep(CM, "getParameterSet"));
        getAllDrawables = handles.get(dep(CM, "getAllDrawables"));
        getParameters = handles.get(dep(PS, "getParameters"));
        getUpdateVersion = handles.get(dep(PS, "getUpdateVersion"));
        paramValue = handles.get(dep(CP, "getValue"));
        getLastModifiedTime = handles.get(dep(DOC, "getLastModifiedTime"));
        getDoc = handles.get(dep(CX, "getDoc"));
        getSource = handles.get(dep(CM, "getSource"));
        isModelEditing = handles.get(dep(SOURCE, "isModelEditing"));
        getCurrentEditMode = handles.get(dep(CX, "getCurrentEditMode"));
        isEditModeEditing = handles.get(dep(EM, "isEditing"));
        getDirty = handles.get(dep(ACD, "getDirtyDeformedForm"));
        setDirty = handles.get(dep(ACD, "setDirtyDeformedForm"));
        deformerInterpolatedForm = handles.get(dep(ACD, "getInterpolatedForm"));
        deformerAnimatedForm = handles.get(dep(ACD, "getLocalAnimatedForm"));
        getTargetDeformerGuid = handles.get(dep(ACD, "getTargetDeformerGuid"));
        getDeformerGuid = handles.get(dep(ACD, "getGuid"));
        createTransform = handles.get(dep(ACD, "getCreateLocalToCanvasTransform"));
        meshInterpolatedForm = handles.get(dep(CAM, "getInterpolatedForm"));
        meshAnimatedForm = handles.get(dep(CAM, "getLocalAnimatedForm"));
        meshTransform = handles.get(dep(MF, "transform"));
        getDeformedForm = handles.get(dep(DR, "getDeformedForm"));
        getAffectedForm = handles.get(dep(DR, "getAffectedForm"));
        getDrawOrder = handles.get(dep(DR, "getDrawOrder"));
        formDigest = new DrawableFormDigest(
                meshFormType,
                pathFormType,
                handles.get(dep(MF, "getPositions")),
                handles.get(dep(PF, "getPositions")),
                handles.get(dep(PP, "getCurvePointPosition")),
                handles.get(dep(PP, "getWidth")),
                handles.get(dep(PP, "getOpacity")),
                handles.get(dep(SP, "getPoint")),
                handles.get(dep(SP, "getStartVelocity")),
                handles.get(dep(SP, "getEndVelocity")),
                handles.get(dep(GV, "getX")),
                handles.get(dep(GV, "getY")));
        updaterInstance = ReflectAccess.publicField(
                        Class.forName(up, false, loader), OptimizationModelHostNames.UPDATER_INSTANCE)
                .get(null);
        glueType = optionalClass(loader, "com.live2d.cubism.doc.model.affecter.glue.CGlue");
    }

    /** Optional host type; a missing class only narrows which models may reuse. */
    private static Class<?> optionalClass(final ClassLoader loader, final String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | LinkageError absent) {
            return null;
        }
    }

    private Dep dep(final String owner, final String name, final String descriptor) {
        for (final Dep d : target.dependencies()) {
            if (d.owner().equals(owner)
                    && d.name().equals(name)
                    && d.descriptor().equals(descriptor)) return d;
        }
        throw new IllegalArgumentException("undeclared dependency " + owner + "." + name + descriptor);
    }

    private Dep dep(final String owner, final String name) {
        Dep found = null;
        for (final Dep d : target.dependencies()) {
            if (d.owner().equals(owner) && d.name().equals(name)) {
                if (found != null) throw new IllegalArgumentException("ambiguous dependency " + owner + "." + name);
                found = d;
            }
        }
        if (found == null) throw new IllegalArgumentException("undeclared dependency " + owner + "." + name);
        return found;
    }

    private static Map<Dep, MethodHandle> resolve(final IncrementalUpdateTarget target, final ClassLoader loader)
            throws ReflectiveOperationException {
        final Map<Dep, MethodHandle> handles = new HashMap<>();
        for (final Dep dep : target.dependencies()) {
            final Class<?> owner = Class.forName(HostHandles.toBinaryName(dep.owner()), false, loader);
            final Method method = findVerifiedMethod(owner, dep.name(), dep.descriptor());
            handles.put(dep, HostHandles.virtual(method, invokedType(dep.descriptor(), loader)));
        }
        return Map.copyOf(handles);
    }

    private static Method findVerifiedMethod(final Class<?> owner, final String name, final String descriptor)
            throws NoSuchMethodException {
        final int arity = MethodType.fromMethodDescriptorString(descriptor, owner.getClassLoader())
                .parameterCount();
        for (final Method candidate : MethodHandleCache.declaredOverloads(owner, name, arity)) {
            if (MethodType.methodType(candidate.getReturnType(), candidate.getParameterTypes())
                    .descriptorString()
                    .equals(descriptor)) {
                return candidate;
            }
        }
        for (final Method candidate : MethodHandleCache.overloads(owner, name, arity)) {
            if (MethodType.methodType(candidate.getReturnType(), candidate.getParameterTypes())
                    .descriptorString()
                    .equals(descriptor)) {
                return candidate;
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + name + descriptor);
    }

    /**
     * Erased {@code (Object receiver, Object...)} call shape of one reviewed dependency descriptor.
     *
     * <p>The reviewed table pins every host parameter type exactly, so the descriptor is the only
     * acceptance rule; the bridge then calls each getter on one erased shape and keeps a primitive
     * return primitive.</p>
     */
    private static MethodType invokedType(final String descriptor, final ClassLoader loader) {
        final MethodType declared = MethodType.fromMethodDescriptorString(descriptor, loader);
        final Class<?>[] erased = new Class<?>[declared.parameterCount() + 1];
        Arrays.fill(erased, Object.class);
        final Class<?> type = declared.returnType();
        return MethodType.methodType(type.isPrimitive() ? type : Object.class, erased);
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

    /** Updates the persisted-config fallback used when {@link #ENABLE_PROPERTY} is unset. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
    }

    /** Updates the persisted-config fallback used when {@link #AFFECTER_PROPERTY} is unset. */
    public static void setAffecterConfiguredDefault(final boolean enabled) {
        configuredAffecterDefault = enabled;
    }

    /** Returns true only for an explicit experimental opt-in; missing or malformed values stay native. */
    public static boolean flagEnabled() {
        try {
            final String explicit = System.getProperty(ENABLE_PROPERTY);
            return explicit == null ? configuredDefault : Boolean.parseBoolean(explicit);
        } catch (SecurityException denied) {
            return false;
        }
    }

    private boolean enabled() {
        return active.get() && flagEnabled();
    }

    /**
     * Why glue-affecter models stay on the native path, or {@code null} when this installed
     * bridge admits them. Only meaningful after {@link #install()} succeeded: the host glue
     * class and the affecter switch are both known only once the handles are resolved.
     */
    public String affecterReuseRefusal() {
        if (glueType == null) return "host-glue-class-absent";
        return affecterReuseEnabled() ? null : "preference-disabled";
    }

    /** Invalidates all baseline and pending epoch state so subsequent epochs re-evaluate natively. */
    public synchronized void invalidate() {
        final boolean hadActive = activeDepth > 0;
        activeDepth = 0;
        invalidateEpochState(hadActive);
    }

    private void invalidateEpochState() {
        invalidateEpochState(activeDepth > 0);
    }

    private void invalidateEpochState(final boolean hadActive) {
        completedUpdate = null;
        pendingUpdate = null;
        lastModel = new WeakReference<>(null);
        lastViewContext = new WeakReference<>(null);
        epochFull = true;
        epochUnsafe = true;
        deformerTopology = null;
        final Thread owner = observedThread;
        if (!hadActive || owner == null || Thread.currentThread() == owner) {
            clearHotStateSets();
        } else {
            pendingHotStateClear = true;
        }
    }

    private void clearHotStateSets() {
        changedForms.clear();
        markedDeformers.clear();
        cleanDeformers.clear();
        previousAnimatedObjects.clear();
        currentAnimatedObjects.clear();
        visited.clear();
        descendantQueue.clear();
        pendingHotStateClear = false;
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
        pendingUpdate = null;
        epochFull = true;
        epochUnsafe = true;
        failures.increment();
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
     * Update-core entry: starts a fresh epoch, decides whether probe or active interactive
     * authoring forces a full update, applies the host skip flag and recomputes the per-model
     * unsafe-input check.
     */
    private synchronized void beginUpdate(final Object args) {
        try {
            final Thread current = Thread.currentThread();
            if (activeDepth > 0 && observedThread != null && current != observedThread) {
                completedUpdate = null;
                pendingUpdate = null;
                epochFull = true;
                epochUnsafe = true;
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
                return;
            }
            activeDepth++;
            if (activeDepth > 1) {
                completedUpdate = null;
                pendingUpdate = null;
                epochFull = true;
                epochUnsafe = true;
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
                return;
            }
            epochFull = true;
            epochUnsafe = true;
            UpdateBaseline previous = completedUpdate;
            completedUpdate = null;
            pendingUpdate = null;
            boolean threadSwitched = false;
            if (observedThread == null) {
                observedThread = current;
            } else if (observedThread != current) {
                observedThread = current;
                threadSwitched = true;
            }
            if (threadSwitched) {
                invalidateEpochState();
                previous = null;
            }
            setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
            if (!(args instanceof Object[] pair) || pair.length < 2 || pair[0] == null) return;
            final Object model = pair[0], ctx = pair[1];

            final Object previousModel = lastModel.get();
            final Object previousViewContext = lastViewContext.get();
            final boolean viewContextChanged = ctx != previousViewContext;
            final boolean modelChanged = model != previousModel;

            if (threadSwitched || modelChanged || viewContextChanged) {
                if (!threadSwitched) {
                    invalidateEpochState();
                    previous = null;
                }
                lastModel = new WeakReference<>(model);
                lastViewContext = new WeakReference<>(ctx);
            }

            epochs.increment();
            if (pendingHotStateClear) {
                clearHotStateSets();
            } else {
                changedForms.clear();
                markedDeformers.clear();
                cleanDeformers.clear();
                currentAnimatedObjects.clear();
            }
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
            final boolean authoringFull = previous == null
                    || document == null
                    || parameters == null
                    || previous.model() != model
                    || previous.context() != ctx
                    || previous.source() != source
                    || previous.parameters() != parameters
                    || previous.document() != document
                    || previous.modified() != documentModified
                    || previous.externalMutationVersion() != externalMutationVersion
                    || !previous.enabled()
                    || editing
                    || previous.editing();
            pendingUpdate = new UpdateBaseline(
                    model,
                    ctx,
                    source,
                    parameters,
                    document,
                    documentModified,
                    externalMutationVersion,
                    editing,
                    enabled);
            final boolean probe = Boolean.getBoolean(PROBE_PROPERTY);
            epochUnsafe = !enabled || unsafe(model);
            epochFull = epochUnsafe || authoringFull || (probe && (epochs.sum() & 1L) == 1L);
            setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.valueOf(enabled && !epochFull));
            if (probe) {
                currentInputs = inputsVersion(model, ctx);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            epochFull = true;
            epochUnsafe = true;
            pendingUpdate = null;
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
        if (epochFull || pendingUpdate == null) {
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
                if (pendingUpdate != null && (Object) deformerAnimatedForm.invokeExact(deformer) != null) {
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
            if (animated && pendingUpdate != null) {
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
            if (parentAnimated && pendingUpdate != null) {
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

    /** Cross-frame deformer parent/child topology cache bound to (model, source, documentModified, externalMutationVersion). */
    private DeformerTopology topology(final Object model) throws Throwable {
        final UpdateBaseline current = pendingUpdate;
        final DeformerTopology cached = deformerTopology;
        if (cached != null
                && current != null
                && !current.editing()
                && current.document() != null
                && current.source() != null
                && cached.matches(model, current.source(), current.modified(), current.externalMutationVersion())) {
            return cached;
        }
        final Map<Object, Object> byGuid = new HashMap<>();
        final List<Object> deformers = new ArrayList<>();
        final Object all = (Object) getAllDeformers.invokeExact(model);
        if (all instanceof List<?> list) {
            for (final Object candidate : list) {
                if (candidate == null) continue;
                deformers.add(candidate);
                final Object guid = (Object) getDeformerGuid.invokeExact(candidate);
                if (guid != null) {
                    byGuid.put(guid, candidate);
                }
            }
        }
        final Map<Object, List<Object>> childrenByParent = new IdentityHashMap<>(deformers.size());
        final Map<Object, Object> parentByDeformer = new IdentityHashMap<>(deformers.size());
        for (final Object candidate : deformers) {
            final Object targetGuid = (Object) getTargetDeformerGuid.invokeExact(candidate);
            if (targetGuid == null) {
                parentByDeformer.put(candidate, NO_PARENT);
                continue;
            }
            Object parent = byGuid.get(targetGuid);
            if (parent == null) {
                parent = (Object) getDeformer.invokeExact(model, targetGuid);
            }
            if (parent == null || parent == candidate) {
                parentByDeformer.put(candidate, NO_PARENT);
                continue;
            }
            parentByDeformer.put(candidate, parent);
            childrenByParent.computeIfAbsent(parent, key -> new ArrayList<>(2)).add(candidate);
        }
        final DeformerTopology built = new DeformerTopology(
                model,
                current == null ? null : current.source(),
                current == null ? Long.MIN_VALUE : current.modified(),
                current == null ? Long.MIN_VALUE : current.externalMutationVersion(),
                childrenByParent,
                parentByDeformer);
        if (current != null
                && current.model() == model
                && !current.editing()
                && current.document() != null
                && current.source() != null) {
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
            if (animated && pendingUpdate != null) {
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

    /** Update-core return: probe digest comparison against the next forced-full epoch. */
    private synchronized void afterUpdate(final Object args) {
        if (observedThread != null && Thread.currentThread() != observedThread) {
            return;
        }
        try {
            if (activeDepth > 0) {
                activeDepth--;
            }
            if (!(args instanceof Object[] pair) || pair.length < 2) {
                completedUpdate = null;
                pendingUpdate = null;
                currentAnimatedObjects.clear();
                epochFull = true;
                epochUnsafe = true;
                previousDigest = null;
                previousInputs = null;
                currentInputs = null;
                previousNarrowed = false;
                return;
            }
            if (activeDepth > 0) {
                pendingUpdate = null;
                return;
            }
            final UpdateBaseline completed = pendingUpdate;
            pendingUpdate = null;
            if (pendingHotStateClear) {
                clearHotStateSets();
            } else if (completed != null && pair[0] == completed.model() && pair[1] == completed.context()) {
                completedUpdate = completed;
                previousAnimatedObjects.clear();
                previousAnimatedObjects.addAll(currentAnimatedObjects);
            }
            currentAnimatedObjects.clear();
            if (!Boolean.getBoolean(PROBE_PROPERTY) || pair[0] == null) return;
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
            pendingUpdate = null;
            epochFull = true;
            epochUnsafe = true;
            failures.increment();
        } finally {
            try {
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.increment();
            }
        }
    }

    /**
     * A coarse fingerprint of the inputs that legitimately change drawable output between
     * adjacent epochs: parameter-set version and values plus the document timestamp.
     */
    private static final int TAG_ABSENT_PARAMETER_SET = -1;

    private static final int TAG_ABSENT_PARAMETER = -1;
    private static final int TAG_INVALID_PARAMETERS = -2;
    private static final int TAG_EDITING_TRUE = 1;
    private static final int TAG_EDITING_FALSE = 0;
    private static final long ABSENT_DOCUMENT_TIMESTAMP = Long.MIN_VALUE;

    private byte[] inputsVersion(final Object model, final Object ctx) throws Throwable {
        final MessageDigest md = Sha256.digest();
        final ByteBuffer buffer = DrawableFormDigest.newBuffer();
        final Object parameterSet = (Object) getParameterSet.invokeExact(model);
        if (parameterSet == null) {
            DrawableFormDigest.putInt(md, buffer, TAG_ABSENT_PARAMETER_SET);
        } else {
            DrawableFormDigest.putInt(md, buffer, (int) getUpdateVersion.invokeExact(parameterSet));
            final Object parameters = (Object) getParameters.invokeExact(parameterSet);
            if (parameters instanceof List) {
                DrawableFormDigest.putInt(md, buffer, ((List<?>) parameters).size());
                for (final Object parameter : (List<?>) parameters) {
                    DrawableFormDigest.putInt(
                            md,
                            buffer,
                            parameter == null
                                    ? TAG_ABSENT_PARAMETER
                                    : Float.floatToRawIntBits((float) paramValue.invokeExact(parameter)));
                }
            } else {
                DrawableFormDigest.putInt(md, buffer, TAG_INVALID_PARAMETERS);
            }
        }
        Object document = ctx == null ? null : (Object) getDoc.invokeExact(ctx);
        if (!modelingDocumentType.isInstance(document)) document = null;
        DrawableFormDigest.putLong(
                md,
                buffer,
                document == null ? ABSENT_DOCUMENT_TIMESTAMP : (long) getLastModifiedTime.invokeExact(document));
        final Object editMode = ctx == null ? null : (Object) getCurrentEditMode.invokeExact(ctx);
        final boolean editing = editMode != null
                && editModeType.isInstance(editMode)
                && (boolean) isEditModeEditing.invokeExact(editMode);
        DrawableFormDigest.putInt(md, buffer, editing ? TAG_EDITING_TRUE : TAG_EDITING_FALSE);
        return DrawableFormDigest.finish(md, buffer);
    }

    /**
     * ArtPath drawables stay on the host's native update path (the deform hook only rewrites
     * {@code CArtMesh}), so their presence no longer forces unaffected {@code CArtMesh} instances
     * back to full updates. Glue affecters are recomputed by the host from cleared affected forms
     * and the current deformed forms each update; verified {@code CGlue}-only models are admitted
     * unless {@link #AFFECTER_PROPERTY} (or configured default) disables them. Unknown affecter
     * types, missing {@code CGlue}, and unexpected host shapes fail closed.
     */
    private boolean unsafe(final Object model) throws Throwable {
        final Object paths = (Object) getAllArtPaths.invokeExact(model);
        if (!(paths instanceof List)) return true;
        final Object affecters = (Object) getAllAffecters.invokeExact(model);
        if (!(affecters instanceof List)) return true;
        if (((List<?>) affecters).isEmpty()) return false;
        if (glueType == null || !affecterReuseEnabled()) return true;
        for (final Object affecter : (List<?>) affecters) {
            if (affecter == null || !glueType.isInstance(affecter)) return true;
        }
        return false;
    }

    /** Admits verified glue-affecter models by default unless explicitly opted out. */
    private static boolean affecterReuseEnabled() {
        try {
            final String explicit = System.getProperty(AFFECTER_PROPERTY);
            return explicit == null ? configuredAffecterDefault : Boolean.parseBoolean(explicit);
        } catch (SecurityException denied) {
            return false;
        }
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
        try {
            final String path = System.getProperty(RESULT_PROPERTY);
            if (path == null || path.isBlank()) return;
            final StringBuilder json = new StringBuilder(256).append('{');
            json.append("\"target\":\"").append(target.version()).append('\"');
            if (post != null) {
                json.append(",\"postDigest\":\"")
                        .append(HexFormat.of().formatHex(post))
                        .append('\"');
            }
            if (failure != null) {
                json.append(",\"error\":\"").append(escape(describe(failure))).append('\"');
            }
            json.append("}\n");
            Files.writeString(
                    Path.of(path),
                    json.toString(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            failures.increment();
        }
    }

    /** Exception class/message plus the top frames, for offline diagnosis. */
    private static String describe(final Throwable failure) {
        final StringBuilder text = new StringBuilder(256).append(failure);
        final StackTraceElement[] trace = failure.getStackTrace();
        for (int i = 0; i < Math.min(trace.length, 4); i++) {
            text.append(" @ ").append(trace[i]);
        }
        return text.toString();
    }

    private static String escape(final String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }

    /** Work counts only; no interaction benefit is inferred from them. */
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
        observedThread = null;
        activeDepth = 0;
        invalidateEpochState();
        try {
            setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.valueOf(priorSkipInterpolation));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            pendingUpdate = null;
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
