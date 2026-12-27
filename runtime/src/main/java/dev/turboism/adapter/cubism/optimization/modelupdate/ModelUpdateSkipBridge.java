package dev.turboism.adapter.cubism.optimization.modelupdate;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipTarget.Dep;
import dev.turboism.adapter.cubism.optimization.modelupdate.UnchangedFramePredicate.Decision;
import dev.turboism.adapter.cubism.optimization.modelupdate.UnchangedFramePredicate.Frame;
import dev.turboism.adapter.cubism.optimization.modelupdate.UnchangedFramePredicate.ParamSet;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge for the unchanged-frame model-update skip.
 *
 * <p>Installed as JDK functional-interface values in {@link System#getProperties()} so the
 * injected host bytecode needs no Turboism classes. Every dependent getter is resolved once
 * at construction through the reviewed {@link ModelUpdateSkipTarget} dependency table and
 * cached as a primitive-typed {@link MethodHandle}; steady-state skipped frames evaluate
 * in-place with zero heap allocation (direct handle calls, indexed parameter comparison, and
 * indexed selection comparison), deferring detached selection copying and immutable {@link Frame}
 * construction until a non-skip or probe frame needs to materialize a baseline snapshot. Any
 * failure anywhere returns {@code false}/swallows so the native path always runs.</p>
 */
public final class ModelUpdateSkipBridge implements AutoCloseable {

    /** Opt-out disable switch (enabled unless set to {@code false}), re-read every frame. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.modelUpdateSkip";
    /** Slot for the {@code Predicate<Object[]>} skip callback. */
    public static final String CALLBACK_PROPERTY = "turboism.model-update-skip.callback";
    /** Slot for the {@code Consumer<Object>} after-update callback receiving the CModel. */
    public static final String AFTER_PROPERTY = "turboism.model-update-skip.after";
    /** Payload-free statistics slot. */
    public static final String STATS_PROPERTY = "turboism.model-update-skip.stats";
    /**
     * Slot for an {@link AtomicBoolean} that is {@code true} only while the
     * current frame's model update was actually skipped. Other host hooks read
     * it at render time; it is set {@code false} at every predicate entry and
     * only set {@code true} on the real skip path (never in probe mode).
     */
    public static final String SKIPPED_FRAME_PROPERTY = OptimizationProperties.MODEL_UPDATE_SKIPPED_FRAME;
    /**
     * Slot for a monotonic {@link AtomicLong} incremented immediately before
     * {@link #SKIPPED_FRAME_PROPERTY} becomes {@code true} on each real skipped
     * frame. Render-time hooks use it to cache per-frame validation across meshes
     * in the same render pass.
     */
    public static final String SKIPPED_FRAME_EPOCH_PROPERTY = OptimizationProperties.MODEL_UPDATE_SKIPPED_FRAME_EPOCH;
    /**
     * Slot for an {@link java.util.concurrent.atomic.AtomicLong} incremented by host live-preview
     * hooks (such as {@code CColorChooser}) that mutate model forms without updating the document
     * modification timestamp.
     */
    public static final String MUTATION_VERSION_PROPERTY = ExternalMutationVersion.PROPERTY;
    /** Probe mode: decided skips still run native and diff drawable digests. */
    public static final String PROBE_PROPERTY = "turboism.model-update-skip.probe";
    /** Probe mismatch report path (JSON lines, appended). */
    public static final String RESULT_PROPERTY = "turboism.model-update-skip.probe.result";
    /** Opt-in detailed timing; keep disabled in interaction acceptance runs. */
    public static final String TIMING_PROPERTY = "turboism.model-update-skip.timing";

    private static final Decision[] DECISIONS = Decision.values();

    private static final String SINGLETONS_TABLE = "model-update-skip-singletons";
    private static final String MV = "com.live2d.cubism.view.context.CEViewContext_ModelingView";
    private static final String DOC = "com.live2d.cubism.doc.modeling.CModelingDocument";
    private static final String EM = "com.live2d.cubism.doc.ACEditMode";
    private static final String MF = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm";
    private static final String PF = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm";
    private static final String AS = "com.live2d.cubism.setting.AppSetting";
    private static final String FT = OptimizationModelHostNames.MODEL_UPDATE_SKIP_FT;
    private static final MethodType SINGLETON_GETTER = MethodType.methodType(Object.class);

    private static volatile boolean configuredDefault = false;
    private static volatile boolean enableCached = readEnableFlag(false);
    private static volatile boolean timingCached = readTimingFlag();

    private final ModelUpdateSkipTarget target;
    private final Class<?> modelingViewType, modelingDocumentType, editModeType;
    private final DrawableFormDigest formDigest;
    private final MethodHandle getParameterSet,
            getLastUpdatedParameterSet,
            getAllDrawables,
            getSource,
            getParameters,
            getUpdateVersion,
            paramValue,
            paramId,
            getLastModifiedTime,
            getDoc,
            getDevelopSetting,
            getAppearanceSetting,
            getCurrentEditMode,
            isEditModeEditing,
            isRandomPose,
            isExternalApp,
            isRecording,
            getCurrentViewMode,
            developH,
            developK,
            appearanceD,
            getDraw,
            optimizeArtMesh,
            optimizeDeformer,
            optimizeDrawOrder,
            optimizeHierarchy,
            getGui,
            getWarning,
            maskWarning,
            blendWarning,
            getCanvas,
            hideSelected,
            getDeveloper,
            highLightDeformerChild,
            formAnimationGate,
            isModelEditing,
            ucA,
            ucB,
            ucC,
            ucD,
            ucE,
            ucF,
            ucG,
            ucH,
            ucSelection,
            ucAliasStack,
            ucRenderHash,
            ucRenderCodes,
            getDeformedForm,
            getDrawOrder,
            updaterA,
            updaterB;
    private final MethodHandle getAppSetting, getFormAnimation;
    private final AtomicBoolean active = new AtomicBoolean();
    private final LongAdder calls = new LongAdder(),
            skipped = new LongAdder(),
            passed = new LongAdder(),
            full = new LongAdder(),
            probeMismatch = new LongAdder(),
            failures = new LongAdder(),
            predicateNanos = new LongAdder(),
            digestNanos = new LongAdder();
    private final java.util.concurrent.atomic.AtomicLong predicateMaxNanos =
            new java.util.concurrent.atomic.AtomicLong();
    private final LongAdder[] decisions = newDecisionCounters();
    private final LongAdder readFrameNanos = new LongAdder(),
            decisionNanos = new LongAdder(),
            readFrameSamples = new LongAdder(),
            decisionSamples = new LongAdder();
    private final java.util.concurrent.atomic.AtomicLong readFrameMaxNanos =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong decisionMaxNanos =
            new java.util.concurrent.atomic.AtomicLong();
    private volatile long parameterCount = -1L;
    /**
     * Probe mode is a launch-time diagnostic switch, so it is read once per bridge instead of on
     * every skipped frame. {@code null} until the first decision: the callback is only published by
     * {@link #install()}, and tests configure the flag between install and the first frame.
     */
    private volatile Boolean probeMode;

    private static LongAdder[] newDecisionCounters() {
        final LongAdder[] counters = new LongAdder[DECISIONS.length];
        Arrays.setAll(counters, index -> new LongAdder());
        return counters;
    }

    private final Predicate<Object[]> callback = this::shouldSkip;
    private final Consumer<Object> afterUpdate = this::updateCompleted;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private final Consumer<ProjectFileOperationResult> projectFileCloseListener = this::onProjectFileCompleted;
    private final HostParamSet currentParams = new HostParamSet();
    private final HostParamSet lastUpdatedParams = new HostParamSet();
    private final FrameInputs scratch = new FrameInputs();
    private final AtomicBoolean evaluating = new AtomicBoolean();
    private final AtomicLong invalidationEpoch = new AtomicLong();
    private ProjectFileLifecycleCoordinator projectFileLifecycle;
    private boolean closeListenerRegistered;
    private volatile Thread observedThread;
    private volatile Frame lastFrame;
    private volatile Frame pendingFrame;
    private volatile long pendingEpoch;
    private volatile Object lastSource, pendingSource, lastParameters, pendingParameters;
    private volatile byte[] pendingDigest;
    private volatile boolean pendingProbe;
    private final AtomicBoolean skippedFrame = new AtomicBoolean();
    private final AtomicLong skippedFrameEpoch = new AtomicLong();
    private volatile java.util.concurrent.atomic.AtomicLong mutationVersion;
    private boolean mutationVersionAcquired;
    private Properties installedProperties;

    /**
     * Resolves every dependency method of {@code target} on {@code loader}'s host classes.
     *
     * <p>Each dependency binds by the exact descriptor its reviewed table declares — the same one the
     * verified installer checks against the official artifact — through {@link HostHandles}.</p>
     *
     * @throws ReflectiveOperationException when any reviewed getter is absent or mistyped
     */
    public ModelUpdateSkipBridge(final ModelUpdateSkipTarget target, final ClassLoader loader)
            throws ReflectiveOperationException {
        this(target, loader, null);
    }

    /**
     * Resolves every dependency method of {@code target} on {@code loader}'s host classes and
     * optionally binds document-close baseline eviction to {@code projectFileLifecycle}.
     *
     * <p>Each dependency binds by the exact descriptor its reviewed table declares — the same one the
     * verified installer checks against the official artifact — through {@link HostHandles}.</p>
     *
     * @param target reviewed model-update skip target contract
     * @param loader admitted Cubism host class loader
     * @param projectFileLifecycle optional project-file lifecycle coordinator for document-close eviction
     * @throws ReflectiveOperationException when any reviewed getter is absent or mistyped
     */
    public ModelUpdateSkipBridge(
            final ModelUpdateSkipTarget target,
            final ClassLoader loader,
            final ProjectFileLifecycleCoordinator projectFileLifecycle)
            throws ReflectiveOperationException {
        this.target = target;
        this.projectFileLifecycle = projectFileLifecycle;
        modelingViewType = Class.forName(MV, false, loader);
        modelingDocumentType = Class.forName(DOC, false, loader);
        editModeType = Class.forName(EM, false, loader);
        final Class<?> meshFormType = Class.forName(MF, false, loader);
        final Class<?> pathFormType = Class.forName(PF, false, loader);
        final Map<Dep, MethodHandle> handles = resolve(target, loader);
        getParameterSet = handles.get(dep(CM, "getParameterSet"));
        getLastUpdatedParameterSet = handles.get(dep(CM, "getLastUpdatedParameterSet"));
        getAllDrawables = handles.get(dep(CM, "getAllDrawables"));
        getSource = handles.get(dep(CM, "getSource"));
        getParameters = handles.get(dep(PS, "getParameters"));
        getUpdateVersion = handles.get(dep(PS, "getUpdateVersion"));
        paramValue = handles.get(dep(CP, "getValue"));
        paramId = handles.get(dep(CP, "getId"));
        getLastModifiedTime = handles.get(dep(DOC, "getLastModifiedTime"));
        getDoc = handles.get(dep(CX, "getDoc"));
        getDevelopSetting = handles.get(dep(CX, "getDevelopSetting"));
        getAppearanceSetting = handles.get(dep(CX, "getAppearanceSetting"));
        getCurrentEditMode = handles.get(dep(CX, "getCurrentEditMode"));
        isEditModeEditing = handles.get(dep(EM, "isEditing"));
        isRandomPose = handles.get(dep(MV, "isRandomPoseAnimation"));
        isExternalApp = target.hasExternalApp()
                ? handles.get(dep(MV, "isExternalAppAnimation"))
                : MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0, Object.class);
        isRecording = handles.get(dep(MV, "isRecording"));
        getCurrentViewMode = handles.get(dep(MV, "getCurrentViewMode"));
        developH = handles.get(dep(target.developSetting(), OptimizationModelHostNames.DEVELOP_H));
        developK = handles.get(dep(target.developSetting(), OptimizationModelHostNames.DEVELOP_K));
        appearanceD = handles.get(dep(target.appearanceSetting(), OptimizationModelHostNames.APPEARANCE_D));
        getDraw = handles.get(dep(AS, "getDraw"));
        optimizeArtMesh = handles.get(dep(DS, "getOptimizeArtMesh"));
        optimizeDeformer = handles.get(dep(DS, "getOptimizeDeformer"));
        optimizeDrawOrder = handles.get(dep(DS, "getOptimizeDrawOrder"));
        optimizeHierarchy = handles.get(dep(DS, "getOptimizeHierarchy"));
        getGui = target.appearanceAuxSettings() ? handles.get(dep(AS, "getGui")) : null;
        getWarning = target.appearanceAuxSettings() ? handles.get(dep(GS, "getWarning")) : null;
        maskWarning = target.appearanceAuxSettings() ? handles.get(dep(WARN, "isVisibleMaskWarning")) : null;
        blendWarning = target.appearanceAuxSettings() ? handles.get(dep(WARN, "isBlendModeAppearanceWarning")) : null;
        getCanvas = target.appearanceAuxSettings() ? handles.get(dep(AS, "getCanvas")) : null;
        hideSelected = target.appearanceAuxSettings() ? handles.get(dep(CS, "getHideSelectedState")) : null;
        getDeveloper = handles.get(dep(AS, "getDeveloper"));
        highLightDeformerChild = handles.get(dep(DEVSET, "getHighLightDeformerChild"));
        formAnimationGate = handles.get(dep(FT, OptimizationModelHostNames.FORM_ANIMATION_GATE));
        isModelEditing = handles.get(dep(MS, "isModelEditing"));
        ucA = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_A));
        ucB = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_B));
        ucC = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_C));
        ucD = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_D));
        ucE = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_E));
        ucF = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_F));
        ucG = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_G));
        ucH = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_H));
        ucSelection = handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_SELECTION));
        ucAliasStack = target.extendedUpdateContext()
                ? handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_ALIAS_STACK))
                : null;
        ucRenderHash = target.extendedUpdateContext()
                ? handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_RENDER_HASH))
                : null;
        ucRenderCodes = target.extendedUpdateContext()
                ? handles.get(dep(target.updateContext(), OptimizationModelHostNames.UC_RENDER_CODES))
                : null;
        getDeformedForm = handles.get(dep(DR, "getDeformedForm"));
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
        updaterA = handles.get(dep(target.owner().replace('/', '.'), OptimizationModelHostNames.UPDATER_A));
        updaterB = handles.get(dep(target.owner().replace('/', '.'), OptimizationModelHostNames.UPDATER_B));
        // Defer singleton initialization until a native frame so Cubism can select its user data directory first.
        final HostHandleBinder singletons = HostHandleBinder.forLoader(SINGLETONS_TABLE, loader);
        getAppSetting = singletons.getter("appSettingInstance", SINGLETON_GETTER);
        getFormAnimation = singletons.getter("formAnimationInstance", SINGLETON_GETTER);
    }

    private static final String CM = "com.live2d.cubism.doc.model.CModel";
    private static final String PS = "com.live2d.cubism.doc.model.param.CParameterSet";
    private static final String CP = "com.live2d.cubism.doc.model.param.CParameter";
    private static final String CX = "com.live2d.cubism.view.context.CEViewContext";
    private static final String DS = "com.live2d.cubism.setting.AppSetting$DrawSetting";
    private static final String GS = "com.live2d.cubism.setting.AppSetting$GuiSetting";
    private static final String WARN = "com.live2d.cubism.setting.AppSetting$Warning";
    private static final String CS = "com.live2d.cubism.setting.AppSetting$CanvasSetting";
    private static final String DEVSET = "com.live2d.cubism.setting.AppSetting$DeveloperSetting";
    private static final String MS = "com.live2d.cubism.doc.model.CModelSource";
    private static final String DR = "com.live2d.cubism.doc.model.drawable.ACDrawable";
    private static final String PP = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint";
    private static final String SP = "com.live2d.graphics.splineCurve.CSplineCurvePoint";
    private static final String GV = "com.live2d.graphics3d.type.GVector2";

    private Dep dep(final String owner, final String name) {
        for (final Dep d : target.dependencies()) {
            if (d.owner().equals(owner) && d.name().equals(name)) return d;
        }
        throw new IllegalArgumentException("undeclared dependency " + owner + "." + name);
    }

    private static Map<Dep, MethodHandle> resolve(final ModelUpdateSkipTarget target, final ClassLoader loader)
            throws ReflectiveOperationException {
        final Map<Dep, MethodHandle> handles = new java.util.HashMap<>();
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

    /**
     * Attaches a project-file lifecycle coordinator for document-close baseline eviction.
     *
     * <p>Safe to call before or after {@link #install()}. Passing {@code null} is a no-op so
     * headless or unit-test launches without a lifecycle coordinator continue to work cleanly.</p>
     *
     * @param lifecycle project-file lifecycle coordinator, or {@code null} when unavailable
     */
    public synchronized void attachProjectFileLifecycle(final ProjectFileLifecycleCoordinator lifecycle) {
        if (lifecycle == null || lifecycle == this.projectFileLifecycle) {
            return;
        }
        unregisterCloseListenerLocked();
        this.projectFileLifecycle = lifecycle;
        if (active.get()) {
            registerCloseListenerLocked();
        }
    }

    /** Occupies the callback/after/stats slots; refuses to replace another installation. */
    public synchronized void install() {
        if (active.get()) throw new IllegalStateException("model-update skip already installed");
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(CALLBACK_PROPERTY)
                    || properties.containsKey(AFTER_PROPERTY)
                    || properties.containsKey(STATS_PROPERTY)
                    || properties.containsKey(SKIPPED_FRAME_PROPERTY)
                    || properties.containsKey(SKIPPED_FRAME_EPOCH_PROPERTY)) {
                throw new IllegalStateException("model-update skip slots occupied");
            }
            boolean installed = false;
            try {
                refreshFlags();
                skippedFrame.set(false);
                skippedFrameEpoch.set(0L);
                mutationVersion = ExternalMutationVersion.acquire(properties);
                mutationVersionAcquired = true;
                HostSlotRegistry.put(properties, CALLBACK_PROPERTY, callback);
                HostSlotRegistry.put(properties, AFTER_PROPERTY, afterUpdate);
                HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
                HostSlotRegistry.put(properties, SKIPPED_FRAME_PROPERTY, skippedFrame);
                HostSlotRegistry.put(properties, SKIPPED_FRAME_EPOCH_PROPERTY, skippedFrameEpoch);
                installedProperties = properties;
                registerCloseListenerLocked();
                active.set(true);
                installed = true;
            } finally {
                if (!installed) {
                    unregisterCloseListenerLocked();
                    HostSlotRegistry.remove(properties, CALLBACK_PROPERTY, callback);
                    HostSlotRegistry.remove(properties, AFTER_PROPERTY, afterUpdate);
                    HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
                    HostSlotRegistry.remove(properties, SKIPPED_FRAME_PROPERTY, skippedFrame);
                    HostSlotRegistry.remove(properties, SKIPPED_FRAME_EPOCH_PROPERTY, skippedFrameEpoch);
                    installedProperties = null;
                    if (mutationVersionAcquired) {
                        mutationVersionAcquired = false;
                        mutationVersion = null;
                        ExternalMutationVersion.release(properties);
                    }
                }
            }
        }
    }

    /** Updates the persisted-config fallback used when {@link #ENABLE_PROPERTY} is unset. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        refreshFlags();
    }

    /** Refreshes cached system-property flags ({@link #ENABLE_PROPERTY} and {@link #TIMING_PROPERTY}). */
    public static void refreshFlags() {
        enableCached = readEnableFlag(configuredDefault);
        timingCached = readTimingFlag();
    }

    private static boolean readEnableFlag(final boolean defaultValue) {
        try {
            final String explicit = System.getProperty(ENABLE_PROPERTY);
            return explicit == null ? defaultValue : Boolean.parseBoolean(explicit);
        } catch (SecurityException denied) {
            return false;
        }
    }

    private static boolean readTimingFlag() {
        try {
            return Boolean.getBoolean(TIMING_PROPERTY);
        } catch (SecurityException denied) {
            return false;
        }
    }

    /** Reuse requires an explicit property or persisted opt-in. */
    public static boolean flagEnabled() {
        return enableCached;
    }

    /** Invalidates all baseline and pending frame state so subsequent frames re-evaluate natively. */
    public void invalidate() {
        invalidationEpoch.incrementAndGet();
        final AtomicLong counter = mutationVersion;
        if (counter != null) {
            counter.incrementAndGet();
        } else {
            ExternalMutationVersion.bump();
        }
        clearBaselineState();
    }

    private void clearBaselineState() {
        lastFrame = null;
        pendingFrame = null;
        lastSource = null;
        pendingSource = null;
        lastParameters = null;
        pendingParameters = null;
        pendingDigest = null;
        pendingProbe = false;
        if (!evaluating.get()) {
            currentParams.list = null;
            lastUpdatedParams.list = null;
            scratch.clearReferences();
        }
    }

    private void onProjectFileCompleted(final ProjectFileOperationResult result) {
        if (result != null && result.succeeded() && result.request().operation() == ProjectFileOperationType.CLOSE) {
            invalidate();
        }
    }

    private void registerCloseListenerLocked() {
        if (projectFileLifecycle != null && !closeListenerRegistered) {
            projectFileLifecycle.registerCompletionListener(projectFileCloseListener);
            closeListenerRegistered = true;
        }
    }

    private void unregisterCloseListenerLocked() {
        if (closeListenerRegistered && projectFileLifecycle != null) {
            projectFileLifecycle.unregisterCompletionListener(projectFileCloseListener);
            closeListenerRegistered = false;
        }
    }

    private boolean shouldSkip(final Object[] args) {
        if (!active.get() || !enableCached) {
            skippedFrame.set(false);
            if (lastFrame != null
                    || pendingFrame != null
                    || lastSource != null
                    || pendingSource != null
                    || lastParameters != null
                    || pendingParameters != null
                    || currentParams.list != null
                    || lastUpdatedParams.list != null) {
                invalidationEpoch.incrementAndGet();
                clearBaselineState();
            }
            return false;
        }
        if (!evaluating.compareAndSet(false, true)) {
            invalidate();
            passed.increment();
            skippedFrame.set(false);
            return false;
        }
        try {
            return evaluateShouldSkip(args);
        } finally {
            evaluating.set(false);
        }
    }

    private boolean evaluateShouldSkip(final Object[] args) {
        final long epoch = invalidationEpoch.get();
        skippedFrame.set(false);
        // A missing successful-return callback means native evaluation did not establish a baseline.
        if (pendingFrame != null) lastFrame = null;
        pendingFrame = null;
        pendingDigest = null;
        pendingProbe = false;
        if (!active.get() || !enableCached) {
            lastFrame = null;
            return false;
        }
        final Thread currentThread = Thread.currentThread();
        final Thread previousThread = observedThread;
        if (previousThread == null) {
            observedThread = currentThread;
        } else if (previousThread != currentThread) {
            invalidate();
            observedThread = currentThread;
            passed.increment();
            skippedFrame.set(false);
            return false;
        }
        calls.increment();
        final boolean timed = timingCached;
        final long started = timed ? System.nanoTime() : 0L;
        try {
            final Frame baseline = lastFrame;
            final Object baselineSource = lastSource;
            final Object baselineParameters = lastParameters;
            final long readStarted = timed ? System.nanoTime() : 0L;
            if (args == null || args.length < 7) {
                parameterCount = -1L;
                return shortCircuitMalformedArgs(epoch);
            }
            final Object ctx = args[1];
            final Object model = args[2];
            final Object update = args[4];
            final Object contextParam = args[6];
            final Object view = modelingViewType.isInstance(ctx) ? ctx : null;
            if (model == null || view == null || update == null) {
                return shortCircuitActiveFrame(
                        epoch, baseline, baselineSource, model, view, null, false, Decision.MISSING_REQUIRED_STATE);
            }
            if (contextParam != null) {
                return shortCircuitActiveFrame(
                        epoch, baseline, baselineSource, model, view, null, false, Decision.CONTEXT_PARAM_PRESENT);
            }
            if ((boolean) ucA.invokeExact(update)) {
                return shortCircuitActiveFrame(
                        epoch, baseline, baselineSource, model, view, null, false, Decision.SELECTION_MODE_ACTIVE);
            }
            if ((boolean) isRandomPose.invokeExact(view)
                    || (boolean) isExternalApp.invokeExact(view)
                    || (boolean) isRecording.invokeExact(view)) {
                return shortCircuitActiveFrame(
                        epoch, baseline, baselineSource, model, view, null, false, Decision.TEMPORAL_MODE_ACTIVE);
            }
            final Object editMode = (Object) getCurrentEditMode.invokeExact(view);
            if (!editModeType.isInstance(editMode) || (boolean) isEditModeEditing.invokeExact(editMode)) {
                return shortCircuitActiveFrame(
                        epoch, baseline, baselineSource, model, view, null, false, Decision.TEMPORAL_MODE_ACTIVE);
            }
            final Object source = (Object) getSource.invokeExact(model);
            if (source == null || (boolean) isModelEditing.invokeExact(source)) {
                return shortCircuitActiveFrame(
                        epoch, baseline, baselineSource, model, view, source, true, Decision.TEMPORAL_MODE_ACTIVE);
            }
            if ((boolean) formAnimationGate.invokeExact((Object) getFormAnimation.invokeExact(), ctx)) {
                return shortCircuitActiveFrame(
                        epoch, baseline, baselineSource, model, view, source, true, Decision.TEMPORAL_MODE_ACTIVE);
            }
            final Object developSetting = (Object) getDevelopSetting.invokeExact(ctx);
            if (developSetting != null
                    && ((boolean) developH.invokeExact(developSetting)
                            || (boolean) developK.invokeExact(developSetting))) {
                return shortCircuitActiveFrame(
                        epoch, baseline, baselineSource, model, view, source, true, Decision.TEMPORAL_MODE_ACTIVE);
            }
            if (ucAliasStack != null) {
                final Object stack = (Object) ucAliasStack.invokeExact(update);
                if (stack != null && !((List<?>) stack).isEmpty()) {
                    return shortCircuitActiveFrame(
                            epoch, baseline, baselineSource, model, view, source, true, Decision.MUTABLE_STACKS);
                }
                final Object codes = (Object) ucRenderCodes.invokeExact(update);
                if (codes != null && !((List<?>) codes).isEmpty()) {
                    return shortCircuitActiveFrame(
                            epoch, baseline, baselineSource, model, view, source, true, Decision.MUTABLE_STACKS);
                }
            }
            readFrameInputs(args, view, model, update, editMode, source, scratch);
            if (timed) {
                final long nanos = System.nanoTime() - readStarted;
                readFrameNanos.add(nanos);
                readFrameSamples.increment();
                readFrameMaxNanos.accumulateAndGet(nanos, Math::max);
            }
            parameterCount = currentParams.size();
            if (invalidationEpoch.get() != epoch) {
                clearBaselineState();
                return false;
            }
            final long decisionStarted = timed ? System.nanoTime() : 0L;
            final Decision decision = evaluateDecision(scratch, baseline, baselineSource, baselineParameters);
            if (timed) {
                final long nanos = System.nanoTime() - decisionStarted;
                decisionNanos.add(nanos);
                decisionSamples.increment();
                decisionMaxNanos.accumulateAndGet(nanos, Math::max);
            }
            final boolean skip = decision == Decision.SKIP;
            if (skip && !probeEnabled()) {
                decisions[Decision.SKIP.ordinal()].increment();
                if (invalidationEpoch.get() != epoch) {
                    clearBaselineState();
                    return false;
                }
                skipped.increment();
                pendingFrame = null;
                pendingSource = null;
                pendingParameters = null;
                skippedFrameEpoch.incrementAndGet();
                skippedFrame.set(true);
                return true;
            }
            final Frame current = scratch.toImmutableFrame();
            pendingFrame = current;
            pendingSource = scratch.source;
            pendingParameters = scratch.parameterSet;
            pendingEpoch = epoch;
            pendingProbe = false;
            decisions[decision.ordinal()].increment();
            if (invalidationEpoch.get() != epoch) {
                clearBaselineState();
                return false;
            }
            if (skip) {
                try {
                    pendingDigest = digest(current.model());
                    pendingProbe = true;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    // Undigestable decided-skip frames count as probe mismatches:
                    // the native update still runs and the error is recorded.
                    pendingDigest = null;
                    probeMismatch.increment();
                    writeProbe(current, null, failure);
                }
                return false;
            }
            lastFrame = null;
            skippedFrame.set(false);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            lastFrame = null;
            pendingFrame = null;
            pendingSource = null;
            pendingParameters = null;
            return false;
        } finally {
            scratch.clearReferences();
            currentParams.list = null;
            lastUpdatedParams.list = null;
            if (timed) {
                final long nanos = System.nanoTime() - started;
                predicateNanos.add(nanos);
                predicateMaxNanos.accumulateAndGet(nanos, Math::max);
            }
        }
    }

    private boolean probeEnabled() {
        Boolean enabled = probeMode;
        if (enabled == null) {
            enabled = Boolean.getBoolean(PROBE_PROPERTY);
            probeMode = enabled;
        }
        return enabled;
    }

    private void updateCompleted(final Object model) {
        final Thread expected = observedThread;
        if (expected != null && Thread.currentThread() != expected) {
            return;
        }
        try {
            full.increment();
            final Frame completed = pendingFrame;
            final Object completedSource = pendingSource;
            final Object completedParameters = pendingParameters;
            final long completedEpoch = pendingEpoch;
            pendingFrame = null;
            pendingSource = null;
            pendingParameters = null;
            if (active.get()
                    && completed != null
                    && completed.model() == model
                    && invalidationEpoch.get() == completedEpoch) {
                lastFrame = completed;
                lastSource = completedSource;
                lastParameters = completedParameters;
                if (invalidationEpoch.get() != completedEpoch) {
                    clearBaselineState();
                }
            }
            if (pendingProbe) {
                pendingProbe = false;
                try {
                    final byte[] post = digest(model);
                    if (!Arrays.equals(post, pendingDigest)) {
                        probeMismatch.increment();
                        writeProbe(completed, post, null);
                    }
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    probeMismatch.increment();
                    writeProbe(completed, null, failure);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
    }

    private boolean shortCircuitMalformedArgs(final long epoch) {
        if (invalidationEpoch.get() != epoch) {
            clearBaselineState();
            return false;
        }
        decisions[Decision.MISSING_REQUIRED_STATE.ordinal()].increment();
        lastFrame = null;
        lastSource = null;
        lastParameters = null;
        pendingFrame = null;
        pendingSource = null;
        pendingParameters = null;
        skippedFrame.set(false);
        return false;
    }

    private boolean shortCircuitActiveFrame(
            final long epoch,
            final Frame baseline,
            final Object baselineSource,
            final Object model,
            final Object view,
            final Object source,
            final boolean sourceLoaded,
            final Decision blocker) {
        if (invalidationEpoch.get() != epoch) {
            clearBaselineState();
            return false;
        }
        final Decision decision;
        if (baseline == null || (sourceLoaded && source != baselineSource)) {
            decision = Decision.NO_BASELINE;
        } else if (blocker == Decision.MISSING_REQUIRED_STATE) {
            decision = Decision.MISSING_REQUIRED_STATE;
        } else if (model != baseline.model() || view != baseline.modelingView()) {
            decision = Decision.MODEL_OR_DOCUMENT_CHANGED;
        } else {
            decision = blocker;
        }
        decisions[decision.ordinal()].increment();
        lastFrame = null;
        lastSource = null;
        lastParameters = null;
        pendingFrame = null;
        pendingSource = null;
        pendingParameters = null;
        skippedFrame.set(false);
        return false;
    }

    private void readFrameInputs(
            final Object[] args,
            final Object view,
            final Object model,
            final Object update,
            final Object editMode,
            final Object source,
            final FrameInputs out)
            throws Throwable {
        Object document = null;
        long documentModified = Long.MIN_VALUE;
        final Object doc = (Object) getDoc.invokeExact(view);
        if (modelingDocumentType.isInstance(doc)) {
            document = doc;
            documentModified = (long) getLastModifiedTime.invokeExact(doc);
        }
        final Object viewMode = (Object) getCurrentViewMode.invokeExact(view);
        float appearance = 0f;
        final Object appearanceSetting = (Object) getAppearanceSetting.invokeExact(view);
        if (appearanceSetting != null) appearance = (float) appearanceD.invokeExact(appearanceSetting);
        boolean optArtMesh = false, optDeformer = false, optDrawOrder = false, optHierarchy = false;
        boolean maskWarn = false, blendWarn = false, hideSel = false, highLight = false;
        final Object appSettingInstance = (Object) getAppSetting.invokeExact();
        final Object draw = (Object) getDraw.invokeExact(appSettingInstance);
        if (draw != null) {
            optArtMesh = (boolean) optimizeArtMesh.invokeExact(draw);
            optDeformer = (boolean) optimizeDeformer.invokeExact(draw);
            optDrawOrder = (boolean) optimizeDrawOrder.invokeExact(draw);
            optHierarchy = (boolean) optimizeHierarchy.invokeExact(draw);
        }
        if (getGui != null) {
            final Object gui = (Object) getGui.invokeExact(appSettingInstance);
            final Object warn = gui != null ? (Object) getWarning.invokeExact(gui) : null;
            if (warn != null) {
                maskWarn = (boolean) maskWarning.invokeExact(warn);
                blendWarn = (boolean) blendWarning.invokeExact(warn);
            }
            final Object canvas = (Object) getCanvas.invokeExact(appSettingInstance);
            if (canvas != null) hideSel = (boolean) hideSelected.invokeExact(canvas);
        }
        // Read developer highlight state independently so pre-5.3 targets without appearanceAuxSettings detect toggles.
        if (getDeveloper != null && highLightDeformerChild != null) {
            final Object developer = (Object) getDeveloper.invokeExact(appSettingInstance);
            if (developer != null) {
                highLight = (boolean) highLightDeformerChild.invokeExact(developer);
            }
        }
        final boolean ucBValue = (boolean) ucB.invokeExact(update);
        final float ucCValue = (float) ucC.invokeExact(update);
        final boolean ucDValue = (boolean) ucD.invokeExact(update);
        final boolean ucEValue = (boolean) ucE.invokeExact(update);
        final boolean ucFValue = (boolean) ucF.invokeExact(update);
        final Object ucView = (Object) ucG.invokeExact(update);
        final Object ucEdit = (Object) ucH.invokeExact(update);
        final List<Object> liveSelection = castParameters((Object) ucSelection.invokeExact(update));
        final Object ucHash = ucRenderHash != null ? (Object) ucRenderHash.invokeExact(update) : null;
        final Object parameterSet = (Object) getParameterSet.invokeExact(model);
        final Object lastUpdated = (Object) getLastUpdatedParameterSet.invokeExact(model);
        currentParams.list =
                parameterSet != null ? castParameters((Object) getParameters.invokeExact(parameterSet)) : null;
        lastUpdatedParams.list =
                lastUpdated != null ? castParameters((Object) getParameters.invokeExact(lastUpdated)) : null;
        final int paramVersion =
                parameterSet != null ? (int) getUpdateVersion.invokeExact(parameterSet) : Integer.MIN_VALUE;
        final boolean conflict = args.length > 7 && Boolean.TRUE.equals(args[7]);
        final Object system = args[0];
        final boolean flagA = system != null && (boolean) updaterA.invokeExact(system);
        final boolean flagB = system != null && (boolean) updaterB.invokeExact(system);
        out.model = model;
        out.view = view;
        out.document = document;
        out.documentModified = documentModified;
        out.paramVersion = paramVersion;
        out.viewMode = viewMode;
        out.editMode = editMode;
        out.appearance = appearance;
        out.optArtMesh = optArtMesh;
        out.optDeformer = optDeformer;
        out.optDrawOrder = optDrawOrder;
        out.optHierarchy = optHierarchy;
        out.maskWarn = maskWarn;
        out.blendWarn = blendWarn;
        out.hideSel = hideSel;
        out.highLight = highLight;
        out.flagA = flagA;
        out.flagB = flagB;
        out.ucB = ucBValue;
        out.ucC = ucCValue;
        out.ucD = ucDValue;
        out.ucE = ucEValue;
        out.ucF = ucFValue;
        out.ucView = ucView;
        out.ucEdit = ucEdit;
        out.liveSelection = liveSelection;
        out.ucHash = ucHash;
        out.conflict = conflict;
        out.argAllowAnimation = Boolean.TRUE.equals(args[3]);
        out.argFormAnimation = Boolean.TRUE.equals(args[5]);
        out.externalMutationVersion = ExternalMutationVersion.read();
        out.source = source;
        out.parameterSet = parameterSet;
    }

    /**
     * Zero-allocation in-place equivalent of {@link UnchangedFramePredicate#check} against an
     * existing {@code baseline}. Strict evaluation order matches {@code UnchangedFramePredicate.check}.
     */
    private Decision evaluateDecision(
            final FrameInputs current,
            final Frame baseline,
            final Object baselineSource,
            final Object baselineParameters) {
        if (baseline == null || current.source != baselineSource || current.parameterSet != baselineParameters) {
            return Decision.NO_BASELINE;
        }
        if (current.model == null
                || current.view == null
                || current.document == null
                || current.liveSelection == null) {
            return Decision.MISSING_REQUIRED_STATE;
        }
        if (current.model != baseline.model()
                || current.document != baseline.document()
                || current.view != baseline.modelingView()) {
            return Decision.MODEL_OR_DOCUMENT_CHANGED;
        }
        if (baseline.modelEditing()
                || baseline.randomPoseAnimation()
                || baseline.externalAppAnimation()
                || baseline.recording()
                || baseline.developSettingH()
                || baseline.developSettingK()
                || baseline.formAnimationGate()) {
            return Decision.TEMPORAL_MODE_ACTIVE;
        }
        if (baseline.updateContextA()) {
            return Decision.SELECTION_MODE_ACTIVE;
        }
        if (baseline.contextParam() != null) {
            return Decision.CONTEXT_PARAM_PRESENT;
        }
        if (!baseline.axStacksEmpty()) {
            return Decision.MUTABLE_STACKS;
        }
        if (!UnchangedFramePredicate.parametersEqual(currentParams, lastUpdatedParams)) {
            return Decision.PARAMETERS_CHANGED;
        }
        if (current.paramVersion != baseline.parameterSetUpdateVersion()) {
            return Decision.PARAMETER_VERSION_CHANGED;
        }
        if (current.documentModified != baseline.documentLastModified()) {
            return Decision.DOCUMENT_MODIFIED;
        }
        if (current.externalMutationVersion != baseline.externalMutationVersion()) {
            return Decision.EXTERNAL_MUTATION;
        }
        if (current.viewMode != baseline.viewMode() || current.editMode != baseline.editMode()) {
            return Decision.VIEW_OR_EDIT_MODE_CHANGED;
        }
        if (UnchangedFramePredicate.bits(current.appearance)
                != UnchangedFramePredicate.bits(baseline.appearanceSettingD())) {
            return Decision.APPEARANCE_CHANGED;
        }
        if (current.optArtMesh != baseline.optimizeArtMesh()
                || current.optDeformer != baseline.optimizeDeformer()
                || current.optDrawOrder != baseline.optimizeDrawOrder()
                || current.optHierarchy != baseline.optimizeHierarchy()) {
            return Decision.DRAW_SETTINGS_CHANGED;
        }
        if (current.maskWarn != baseline.maskWarningHint()
                || current.blendWarn != baseline.blendModeWarningHint()
                || current.hideSel != baseline.hideSelectedState()
                || current.highLight != baseline.highLightDeformerChild()) {
            return Decision.VIEW_SETTINGS_CHANGED;
        }
        if (current.ucB != baseline.updateContextB()
                || current.ucD != baseline.updateContextD()
                || current.ucE != baseline.updateContextE()
                || current.ucF != baseline.updateContextF()
                || UnchangedFramePredicate.bits(current.ucC) != UnchangedFramePredicate.bits(baseline.updateContextC())
                || current.ucView != baseline.updateContextView()
                || current.ucEdit != baseline.updateContextEditMode()) {
            return Decision.UPDATE_CONTEXT_CHANGED;
        }
        if (!UnchangedFramePredicate.selectionEquals(current.liveSelection, baseline.updateContextSelection())) {
            return Decision.SELECTION_CHANGED;
        }
        if (!Objects.equals(current.ucHash, baseline.axRenderHash())) {
            return Decision.RENDER_HASH_CHANGED;
        }
        if (current.conflict != baseline.conflictPolygon()) {
            return Decision.CONFLICT_CHANGED;
        }
        if (current.flagA != baseline.updaterFlagA() || current.flagB != baseline.updaterFlagB()) {
            return Decision.UPDATER_FLAGS_CHANGED;
        }
        if (current.argAllowAnimation != baseline.argAllowAnimation()
                || current.argFormAnimation != baseline.argFormAnimation()) {
            return Decision.ARGUMENT_FLAGS_CHANGED;
        }
        return Decision.SKIP;
    }

    /** Reusable per-frame scratch buffer guarded by {@link #evaluating}; cleared in {@code finally}. */
    private static final class FrameInputs {
        Object model;
        Object view;
        Object document;
        long documentModified;
        int paramVersion;
        Object viewMode;
        Object editMode;
        float appearance;
        boolean optArtMesh;
        boolean optDeformer;
        boolean optDrawOrder;
        boolean optHierarchy;
        boolean maskWarn;
        boolean blendWarn;
        boolean hideSel;
        boolean highLight;
        boolean flagA;
        boolean flagB;
        boolean ucB;
        float ucC;
        boolean ucD;
        boolean ucE;
        boolean ucF;
        Object ucView;
        Object ucEdit;
        List<Object> liveSelection;
        Object ucHash;
        boolean conflict;
        boolean argAllowAnimation;
        boolean argFormAnimation;
        long externalMutationVersion;
        Object source;
        Object parameterSet;

        Frame toImmutableFrame() {
            final List<Object> selection = liveSelection == null ? null : List.copyOf(liveSelection);
            return new Frame(
                    model,
                    view,
                    document,
                    documentModified,
                    paramVersion,
                    viewMode,
                    editMode,
                    appearance,
                    optArtMesh,
                    optDeformer,
                    optDrawOrder,
                    optHierarchy,
                    maskWarn,
                    blendWarn,
                    hideSel,
                    highLight,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    flagA,
                    flagB,
                    true,
                    false,
                    ucB,
                    ucC,
                    ucD,
                    ucE,
                    ucF,
                    ucView,
                    ucEdit,
                    selection,
                    ucHash,
                    true,
                    conflict,
                    null,
                    argAllowAnimation,
                    argFormAnimation,
                    externalMutationVersion);
        }

        void clearReferences() {
            model = null;
            view = null;
            document = null;
            viewMode = null;
            editMode = null;
            ucView = null;
            ucEdit = null;
            liveSelection = null;
            ucHash = null;
            source = null;
            parameterSet = null;
        }
    }

    // instanceof List verifies the host parameter collection before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    private static List<Object> castParameters(final Object parameters) {
        return parameters instanceof List ? (List<Object>) parameters : null;
    }

    private byte[] digest(final Object model) throws Throwable {
        final long started = System.nanoTime();
        try {
            return formDigest.digestDrawables(model, getAllDrawables, getDeformedForm, null, getDrawOrder);
        } finally {
            digestNanos.add(System.nanoTime() - started);
        }
    }

    private void writeProbe(final Frame frame, final byte[] post, final Throwable failure) {
        try {
            final String path = System.getProperty(RESULT_PROPERTY);
            if (path == null || path.isBlank()) return;
            final StringBuilder json = new StringBuilder(512).append('{');
            json.append("\"target\":\"").append(target.version()).append('\"');
            json.append(",\"docLastModified\":").append(frame == null ? "null" : frame.documentLastModified());
            json.append(",\"paramSetUpdateVersion\":")
                    .append(frame == null ? "null" : frame.parameterSetUpdateVersion());
            if (post != null)
                json.append(",\"postDigest\":\"")
                        .append(HexFormat.of().formatHex(post))
                        .append('\"');
            if (failure != null)
                json.append(",\"error\":\"").append(escape(describe(failure))).append('\"');
            if (frame != null) {
                json.append(",\"flags\":{");
                json.append("\"modelEditing\":").append(frame.modelEditing());
                json.append(",\"randomPose\":").append(frame.randomPoseAnimation());
                json.append(",\"externalApp\":").append(frame.externalAppAnimation());
                json.append(",\"recording\":").append(frame.recording());
                json.append(",\"developH\":").append(frame.developSettingH());
                json.append(",\"developK\":").append(frame.developSettingK());
                json.append(",\"formGate\":").append(frame.formAnimationGate());
                json.append(",\"updateContextA\":").append(frame.updateContextA());
                json.append(",\"contextParamNull\":").append(frame.contextParam() == null);
                json.append(",\"stacksEmpty\":").append(frame.axStacksEmpty());
                json.append(",\"conflict\":").append(frame.conflictPolygon());
                json.append('}');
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

    /** Exception class/message plus the top bridge frames, for offline diagnosis. */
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
        final Map<String, Long> result = new java.util.LinkedHashMap<>();
        result.put("active", active.get() ? 1L : 0L);
        result.put("calls", calls.sum());
        result.put("passed", passed.sum());
        result.put("skipped", skipped.sum());
        result.put("full", full.sum());
        result.put("probeMismatch", probeMismatch.sum());
        result.put("failures", failures.sum());
        result.put("predicateNanos", predicateNanos.sum());
        result.put("predicateMaxNanos", predicateMaxNanos.get());
        result.put("digestNanos", digestNanos.sum());
        result.put("readFrameNanos", readFrameNanos.sum());
        result.put("readFrameMaxNanos", readFrameMaxNanos.get());
        result.put("readFrameSamples", readFrameSamples.sum());
        result.put("decisionNanos", decisionNanos.sum());
        result.put("decisionMaxNanos", decisionMaxNanos.get());
        result.put("decisionSamples", decisionSamples.sum());
        result.put("parameterCount", parameterCount);
        result.put("decidedSkip", decisions[Decision.SKIP.ordinal()].sum());
        for (final Decision decision : DECISIONS) {
            if (decision != Decision.SKIP) {
                result.put("reject." + decision.name(), decisions[decision.ordinal()].sum());
            }
        }
        return Map.copyOf(result);
    }

    /** Clears owned slots; outstanding callbacks fall back to the native path. */
    @Override
    public synchronized void close() {
        active.set(false);
        unregisterCloseListenerLocked();
        observedThread = null;
        skippedFrame.set(false);
        skippedFrameEpoch.set(0L);
        configuredDefault = false;
        refreshFlags();
        invalidationEpoch.incrementAndGet();
        clearBaselineState();
        currentParams.list = null;
        lastUpdatedParams.list = null;
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null)
            synchronized (properties) {
                HostSlotRegistry.remove(properties, CALLBACK_PROPERTY, callback);
                HostSlotRegistry.remove(properties, AFTER_PROPERTY, afterUpdate);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
                HostSlotRegistry.remove(properties, SKIPPED_FRAME_PROPERTY, skippedFrame);
                HostSlotRegistry.remove(properties, SKIPPED_FRAME_EPOCH_PROPERTY, skippedFrameEpoch);
                if (mutationVersionAcquired) {
                    mutationVersionAcquired = false;
                    mutationVersion = null;
                    ExternalMutationVersion.release(properties);
                }
            }
    }

    private final class HostParamSet implements ParamSet {
        private volatile List<Object> list;

        @Override
        public int size() {
            return list == null ? -1 : list.size();
        }

        @Override
        public Object idAt(final int index) {
            try {
                return (Object) paramId.invokeExact(list.get(index));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException(failure);
            }
        }

        @Override
        public float valueAt(final int index) {
            try {
                return (float) paramValue.invokeExact(list.get(index));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException(failure);
            }
        }
    }
}
