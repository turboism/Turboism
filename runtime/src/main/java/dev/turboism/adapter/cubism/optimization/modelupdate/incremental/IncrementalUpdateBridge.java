package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import dev.turboism.adapter.cubism.optimization.modelupdate.DrawableFormDigest;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateTarget.Dep;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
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
     * Admission switch for glue-only affecter models; persisted as the Performance-page
     * {@code launcher.incrementalUpdateAffecters} setting. Glue output is recomputed by the host
     * from cleared {@code affectedForm}s and the current {@code deformedForm}s every update, so
     * reuse of the latter stays valid and is admitted by default when the host glue class is
     * present; setting this property or preference to {@code false}, any other affecter type, or
     * a host without the glue class keeps the whole model on the native path.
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

    private final IncrementalUpdateTarget target;
    private final Class<?> modelingDocumentType, editModeType;
    private final DrawableFormDigest formDigest;
    /** Glue affecter type; {@code null} keeps every affecter model on the native path. */
    private final Class<?> glueType;
    /** ArtPath drawable type; {@code null} keeps every ArtPath model on the native path. */
    private final Class<?> artPathType;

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
            topologyRebuilds = new LongAdder();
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
    private volatile boolean clearOwnedSetsPending;
    private volatile UpdateBaseline completedUpdate, pendingUpdate;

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

    private static final class DeformerTopology {
        final Object model;
        final Object source;
        final long documentModified;
        final long externalMutationVersion;
        final IdentityHashMap<Object, Object> parentByDeformer;
        final IdentityHashMap<Object, List<Object>> childrenByDeformer;
        final Set<Object> knownDeformers;

        DeformerTopology(
                final Object model,
                final Object source,
                final long documentModified,
                final long externalMutationVersion,
                final IdentityHashMap<Object, Object> parentByDeformer,
                final IdentityHashMap<Object, List<Object>> childrenByDeformer,
                final Set<Object> knownDeformers) {
            this.model = model;
            this.source = source;
            this.documentModified = documentModified;
            this.externalMutationVersion = externalMutationVersion;
            this.parentByDeformer = parentByDeformer;
            this.childrenByDeformer = childrenByDeformer;
            this.knownDeformers = knownDeformers;
        }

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
    private volatile DeformerTopology topologyCache;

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
        getSkipInterpolation = handles.get(dep(up, OptimizationHostNames.GET_SKIP_INTERPOLATION, "()Z"));
        setSkipInterpolation = handles.get(dep(up, OptimizationHostNames.SET_SKIP_INTERPOLATION, "(Z)V"));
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
        updaterInstance = Class.forName(up, false, loader)
                .getField(OptimizationHostNames.UPDATER_INSTANCE)
                .get(null);
        glueType = optionalClass(loader, "com.live2d.cubism.doc.model.affecter.glue.CGlue");
        artPathType = optionalClass(loader, "com.live2d.cubism.doc.model.drawable.artPath.CArtPath");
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
            handles.put(
                    dep,
                    HostHandles.virtual(
                            HostHandles.load(loader, dep.owner()),
                            dep.name(),
                            dep.descriptor(),
                            invokedType(dep.descriptor(), loader)));
        }
        return Map.copyOf(handles);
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
        final Properties properties = System.getProperties();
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
                properties.put(BEGIN_PROPERTY, beginCallback);
                properties.put(END_PROPERTY, endCallback);
                properties.put(MARK_PROPERTY, markCallback);
                properties.put(DEFORM_PROPERTY, deformCallback);
                properties.put(FORM_PROPERTY, formCallback);
                properties.put(REINIT_PROPERTY, reinitCallback);
                properties.put(STATS_PROPERTY, statistics);
                installedProperties = properties;
                active.set(true);
                installed = true;
            } finally {
                if (!installed) {
                    properties.remove(BEGIN_PROPERTY, beginCallback);
                    properties.remove(END_PROPERTY, endCallback);
                    properties.remove(MARK_PROPERTY, markCallback);
                    properties.remove(DEFORM_PROPERTY, deformCallback);
                    properties.remove(FORM_PROPERTY, formCallback);
                    properties.remove(REINIT_PROPERTY, reinitCallback);
                    properties.remove(STATS_PROPERTY, statistics);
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
        activeDepth = 0;
        invalidateEpochState();
    }

    private void invalidateEpochState() {
        completedUpdate = null;
        pendingUpdate = null;
        lastModel = new WeakReference<>(null);
        lastViewContext = new WeakReference<>(null);
        epochFull = true;
        epochUnsafe = true;
        topologyCache = null;
        final Thread owner = observedThread;
        if (owner == null || Thread.currentThread() == owner || activeDepth == 0) {
            clearOwnedSets();
        } else {
            clearOwnedSetsPending = true;
        }
    }

    /** Clears all update-thread-owned identity sets without allocating replacements. */
    private void clearOwnedSets() {
        clearOwnedSetsPending = false;
        changedForms.clear();
        markedDeformers.clear();
        cleanDeformers.clear();
        previousAnimatedObjects.clear();
        currentAnimatedObjects.clear();
        visited.clear();
        descendantQueue.clear();
    }

    /**
     * Undo/Redo may rebuild forms in place without a timestamp or interpolation callback.
     *
     * <p>During an active update frame, Cubism's native ArtPath pass calls
     * {@code CArtPathSource.reinitInstance(artPath)} right before checking the host
     * skip-interpolation flag. For that in-frame {@code CArtPath} rebuild, turn off
     * skip-interpolation for the remainder of the frame so ArtPaths always interpolate natively
     * after reinitialization without discarding the ArtMesh/deformer incremental baseline.</p>
     */
    private synchronized void sourceReinitialized(final Object instance) {
        if (!active.get()) return;
        if (activeDepth == 1
                && observedThread != null
                && Thread.currentThread() == observedThread
                && artPathType != null
                && artPathType.isInstance(instance)) {
            try {
                setSkipInterpolation.invokeExact(updaterInstance, (Object) Boolean.FALSE);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                invalidateGeometryState();
                failures.increment();
            }
            return;
        }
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

    /** Replacement callbacks must throw to replay the injected native sequence. */
    private void requireUpdateThread() {
        final Thread owner = observedThread;
        if (owner != null && Thread.currentThread() != owner) {
            invalidateFromForeignThread();
            throw new IllegalStateException("incremental callback outside the observed update thread");
        }
    }

    /** Synchronized slow path when a hot callback is invoked off the observed update thread. */
    private synchronized void invalidateFromForeignThread() {
        invalidateGeometryState();
    }

    /** Synchronized fail-closed path for unexpected exceptions in lock-free hot callbacks. */
    private synchronized void failClosed() {
        pendingUpdate = null;
        epochFull = true;
        epochUnsafe = true;
        failures.increment();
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
            if (clearOwnedSetsPending) {
                clearOwnedSets();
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
            final DeformerTopology cachedTopology = topologyCache;
            if (editing
                    || document == null
                    || cachedTopology == null
                    || !cachedTopology.matches(model, source, documentModified, externalMutationVersion)) {
                topologyCache = null;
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
        if (owner == null || Thread.currentThread() != owner) {
            return;
        }
        if (epochFull) {
            return;
        }
        try {
            if (form != null) {
                changedForms.add(form);
                formsRecorded.increment();
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failClosed();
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
            final boolean animated = (Object) deformerAnimatedForm.invokeExact(deformer) != null;
            if (animated) {
                currentAnimatedObjects.add(deformer);
            }
            if (epochFull) {
                setDirty.invokeExact(deformer, (Object) Boolean.TRUE);
                return;
            }
            if (markedDeformers.contains(deformer)) {
                cleanDeformers.remove(deformer);
                setDirty.invokeExact(deformer, (Object) Boolean.TRUE);
                markedDirty.increment();
                return;
            }
            final boolean dirty = animated
                    || previousAnimatedObjects.contains(deformer)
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
            failClosed();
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
        final DeformerTopology topology = topology(model);
        visited.clear();
        Object current = deformer;
        for (int depth = 0; depth < 256; depth++) {
            if (!visited.add(current)) {
                cleanDeformers.addAll(visited);
                return false;
            }
            final Object parent;
            if (topology.knownDeformers.contains(current)) {
                parent = topology.parentByDeformer.get(current);
            } else {
                final Object guid = (Object) getTargetDeformerGuid.invokeExact(current);
                parent = guid == null ? null : (Object) getDeformer.invokeExact(model, guid);
            }
            if (parent == null || parent == current) {
                cleanDeformers.addAll(visited);
                return false;
            }
            if (cleanDeformers.contains(parent)) {
                cleanDeformers.addAll(visited);
                return false;
            }
            if (markedDeformers.contains(parent)) {
                return true;
            }
            final boolean parentAnimated = (Object) deformerAnimatedForm.invokeExact(parent) != null;
            if (parentAnimated) {
                currentAnimatedObjects.add(parent);
            }
            if (parentAnimated
                    || previousAnimatedObjects.contains(parent)
                    || (boolean) getDirty.invokeExact(parent)
                    || changedForms.contains((Object) deformerInterpolatedForm.invokeExact(parent))) {
                cleanDeformers.remove(parent);
                setDirty.invokeExact(parent, (Object) Boolean.TRUE);
                if (markedDeformers.add(parent)) {
                    markDescendants(parent, model);
                }
                return true;
            }
            current = parent;
        }
        return true;
    }

    /** Eagerly flags every descendant so later-processed children still transform. */
    private void markDescendants(final Object deformer, final Object model) throws Throwable {
        final DeformerTopology topology = topology(model);
        descendantQueue.clear();
        descendantQueue.add(deformer);
        while (!descendantQueue.isEmpty()) {
            final Object parent = descendantQueue.removeFirst();
            final List<Object> kids = topology.childrenByDeformer.get(parent);
            if (kids == null) continue;
            for (int i = 0, size = kids.size(); i < size; i++) {
                final Object child = kids.get(i);
                cleanDeformers.remove(child);
                if (markedDeformers.add(child)) {
                    setDirty.invokeExact(child, (Object) Boolean.TRUE);
                    descendantsMarked.increment();
                    descendantQueue.add(child);
                }
            }
        }
    }

    /** Parent/child deformer topology cached across frames for a static model topology version. */
    private DeformerTopology topology(final Object model) throws Throwable {
        final DeformerTopology cached = topologyCache;
        final UpdateBaseline pending = pendingUpdate;
        if (pending != null
                && cached != null
                && cached.matches(model, pending.source(), pending.modified(), pending.externalMutationVersion())) {
            return cached;
        }
        final Object source = pending == null ? null : pending.source();
        final long modified = pending == null ? Long.MIN_VALUE : pending.modified();
        final long externalVersion = pending == null ? Long.MIN_VALUE : pending.externalMutationVersion();
        final Object all = (Object) getAllDeformers.invokeExact(model);
        final int capacity = all instanceof List<?> list ? Math.max(16, list.size()) : 16;
        final IdentityHashMap<Object, Object> parentByDeformer = new IdentityHashMap<>(capacity);
        final IdentityHashMap<Object, List<Object>> childrenByDeformer = new IdentityHashMap<>(capacity);
        final Set<Object> knownDeformers = Collections.newSetFromMap(new IdentityHashMap<>(capacity));
        if (all instanceof List<?> list) {
            final Map<Object, Object> byGuid = new HashMap<>(capacity);
            for (final Object candidate : list) {
                if (candidate == null) continue;
                knownDeformers.add(candidate);
                final Object guid = (Object) getDeformerGuid.invokeExact(candidate);
                if (guid != null) {
                    byGuid.put(guid, candidate);
                }
            }
            for (final Object candidate : list) {
                if (candidate == null) continue;
                final Object targetGuid = (Object) getTargetDeformerGuid.invokeExact(candidate);
                if (targetGuid == null) continue;
                Object parent = byGuid.get(targetGuid);
                if (parent == null) {
                    parent = (Object) getDeformer.invokeExact(model, targetGuid);
                }
                if (parent != null && parent != candidate) {
                    parentByDeformer.put(candidate, parent);
                    childrenByDeformer
                            .computeIfAbsent(parent, key -> new ArrayList<>(2))
                            .add(candidate);
                }
            }
        }
        topologyRebuilds.increment();
        final DeformerTopology built = new DeformerTopology(
                model, source, modified, externalVersion, parentByDeformer, childrenByDeformer, knownDeformers);
        if (pending != null && !pending.editing() && pending.document() != null) {
            topologyCache = built;
        }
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
            if (animated) {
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
            failClosed();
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
            if (clearOwnedSetsPending) {
                clearOwnedSets();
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
            if (completed != null && pair[0] == completed.model() && pair[1] == completed.context()) {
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
     * Models containing known {@code CArtPath} drawables are admitted so non-ArtPath {@code CArtMesh}
     * objects can reuse cached deformations while ArtPaths continue to run natively (with in-frame
     * {@code CArtPathSource.reinitInstance} disabling skip-interpolation for the ArtPath pass).
     * Glue affecters are recomputed by the host from cleared affected forms and the current
     * deformed forms each update, so glue-only affecter models are admitted by default unless
     * explicitly disabled via {@link #AFFECTER_PROPERTY} or {@link #setAffecterConfiguredDefault}.
     * Unknown path types, unknown affecter types, and unknown host shapes fail closed.
     */
    private boolean unsafe(final Object model) throws Throwable {
        final Object paths = (Object) getAllArtPaths.invokeExact(model);
        if (!(paths instanceof List)) return true;
        if (!((List<?>) paths).isEmpty()) {
            if (artPathType == null) return true;
            for (final Object path : (List<?>) paths) {
                if (path == null || !artPathType.isInstance(path)) return true;
            }
        }
        final Object affecters = (Object) getAllAffecters.invokeExact(model);
        if (!(affecters instanceof List)) return true;
        if (((List<?>) affecters).isEmpty()) return false;
        if (glueType == null || !affecterReuseEnabled()) return true;
        for (final Object affecter : (List<?>) affecters) {
            if (affecter == null || !glueType.isInstance(affecter)) return true;
        }
        return false;
    }

    /** Admits glue affecter models by default unless explicitly disabled by property or config. */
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
                Map.entry("topologyRebuilds", topologyRebuilds.sum()));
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
                properties.remove(BEGIN_PROPERTY, beginCallback);
                properties.remove(END_PROPERTY, endCallback);
                properties.remove(MARK_PROPERTY, markCallback);
                properties.remove(DEFORM_PROPERTY, deformCallback);
                properties.remove(FORM_PROPERTY, formCallback);
                properties.remove(REINIT_PROPERTY, reinitCallback);
                properties.remove(STATS_PROPERTY, statistics);
                if (mutationVersionAcquired) {
                    mutationVersionAcquired = false;
                    ExternalMutationVersion.release(properties);
                }
            }
    }
}
