package dev.turboism.adapter.cubism.optimization.extendedinterpolation;

import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge for the incremental {@code CModelSource.setup()} path.
 *
 * <p>The woven {@code CModelSource.setup()} gate consults JDK functional-interface slots in
 * {@link System#getProperties()}:</p>
 *
 * <ul>
 *   <li>{@link #SCOPE_ENTER_PROPERTY} - {@code Function<Object, Object>} receiving the
 *       {@code CModelSource} instance on {@code setup()} entry and returning an opaque scope token
 *       that enables per-setup shared ancestor-chain caching on the current thread.</li>
 *   <li>{@link #SCOPE_EXIT_PROPERTY} - {@code Function<Object, Object>} receiving the opaque scope
 *       token on normal and exceptional {@code setup()} exit to pop and release the per-setup
 *       cache and drain collected baseline references.</li>
 *   <li>{@link #CONSULT_PROPERTY} - {@code Function<Object, Object>} receiving the
 *       {@code CExtendedInterpolationExtension} the setup entry was about to rebuild. Returning
 *       {@link Boolean#TRUE} means the bridge verified that extended-interpolation enablement,
 *       binding structure, curve type, scale, insert-point count, and morph-target structure match
 *       the extension's retained baseline, then applied {@code updateInterpolatedForms(false)}.</li>
 *   <li>{@link #STATS_PROPERTY} - {@code Supplier<Map<String, Long>>} reporting how often the
 *       incremental path was taken and why the native forced rebuild was kept.</li>
 * </ul>
 *
 * <p>Admission requires an active native-edit intent recorded on the current thread, an already
 * enabled and primed extension, and matching binding/morph-target metadata. Any disabled extension,
 * binding transition, missing member, thrown error, or unexpected host state falls back to the
 * unmodified forced {@code setupFormStructure} call.</p>
 */
public final class ExtendedInterpolationSetupBridge implements AutoCloseable {

    /** Explicit opt-out; the optimization is enabled by default. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.extendedInterpolationIncrementalSetup";

    /** Validation-only switch for host probes. */
    public static final String VALIDATION_PROPERTY = "turboism.validation.extendedInterpolationIncrementalSetup";

    /** Consult slot the woven setup entry calls. */
    public static final String CONSULT_PROPERTY = "turboism.extended-interpolation-setup.consult";

    /** Scope-enter slot the woven {@code CModelSource.setup()} prologue calls. */
    public static final String SCOPE_ENTER_PROPERTY = "turboism.extended-interpolation-setup.scope-enter";

    /** Scope-exit slot the woven {@code CModelSource.setup()} epilogue calls. */
    public static final String SCOPE_EXIT_PROPERTY = "turboism.extended-interpolation-setup.scope-exit";

    /** General incremental switch; when true, admits fingerprint-proven unchanged extensions even without an edit intent. */
    public static final String GENERAL_INCREMENTAL_PROPERTY =
            "turboism.optimization.extendedInterpolationGeneralIncremental";

    /** Statistics slot. */
    public static final String STATS_PROPERTY = "turboism.extended-interpolation-setup.stats";

    /**
     * How long a recorded native-edit intent keeps admitting the incremental path. Every native
     * edit start refreshes it, while hierarchy reparenting and undo/redo transitions invalidate it.
     */
    static final long INTENT_WINDOW_NANOS = TimeUnit.SECONDS.toNanos(30);

    private static final String CONTROLLABLE_SOURCE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    private static final String MODEL_SOURCE_OWNER = "com/live2d/cubism/doc/model/CModelSource";
    private static final String GUID_OWNER = "com/live2d/type/Guid";
    private static final String DEFORMER_GUID_OWNER = "com/live2d/type/CDeformerGuid";
    private static final String DEFORMER_GUID_COMPANION_OWNER =
            OptimizationCommonHostNames.DEFORMER_GUID_COMPANION_OWNER;
    private static final String COMPANION_FIELD = "Companion";
    private static final String FORM_OWNER = "com/live2d/cubism/doc/model/ACForm";
    private static final String KEYFORM_GRID_OWNER = "com/live2d/cubism/doc/model/interpolator/KeyformGridSource";
    private static final String KEYFORM_BINDING_OWNER = "com/live2d/cubism/doc/model/interpolator/KeyformBindingSource";
    private static final String EXT_INTERP_TYPE_OWNER =
            "com/live2d/cubism/doc/model/interpolator/extendedInterpolation/ExtendedInterpolationType";
    private static final String MORPH_TARGET_SET_OWNER =
            "com/live2d/cubism/doc/model/morphTarget/extendedInterpolation/ExtendedKeyFormMorphTargetSet";
    private static final String LINEAR_ENUM_NAME = "LINEAR";
    private static final int MIN_KEYS_FOR_INSERTION = 2;
    private static final int MAX_BITMASK_BINDINGS = Long.SIZE;
    private static final int MAX_ANCESTOR_DEPTH = 64;

    private static final ThreadLocal<long[]> EDIT_INTENT = ThreadLocal.withInitial(() -> new long[1]);
    private static final AtomicLong INVALIDATION_EPOCH = new AtomicLong();

    private final Class<?> extensionType;
    private final Class<?> controllableSourceType;
    private final Class<?> formType;
    private final HostHandles.HostField linearTypeField;
    private final MethodHandle deformerGuidCompanionGetter;
    private final MethodHandle deformerGuidRootAccessor;
    private volatile Object cachedRootDeformerGuid;
    private final MethodHandle updateInterpolatedForms;
    private final MethodHandle isExtendedInterpolationEnabled;
    private final MethodHandle getOwner;
    private final MethodHandle getExtendedKeyformGridSource;
    private final MethodHandle getNormalExtendedKeyforms;
    private final MethodHandle getMorphTargetExtendedKeyforms;
    private final MethodHandle getExtendedKeyformMorphTargetSet;
    private final MethodHandle getOwnerKeyformGridSource;
    private final MethodHandle getOwnerParentGuid;
    private final MethodHandle getTargetDeformerGuid;
    private final MethodHandle getModelSource;
    private final MethodHandle getKeyforms;
    private final MethodHandle getModelObject;
    private final MethodHandle getFormEditVersion;
    private final MethodHandle getKeyformBindings;
    private final MethodHandle getParameterGuid;
    private final MethodHandle getExtendedInterpolationType;
    private final MethodHandle getExtendedInterpolationScale;
    private final MethodHandle getInsertPointCount;
    private final MethodHandle getBindingKeys;
    private final MethodHandle morphIsEnabled;
    private final MethodHandle morphNeedsSetup;

    private final LongAdder consults = new LongAdder();
    private final LongAdder incremental = new LongAdder();
    private final LongAdder nativeFallbacks = new LongAdder();
    private final LongAdder noIntent = new LongAdder();
    private final LongAdder notEnabled = new LongAdder();
    private final LongAdder notPrimed = new LongAdder();
    private final LongAdder bindingChanged = new LongAdder();
    private final LongAdder ancestorChanged = new LongAdder();
    private final LongAdder hostRebuilds = new LongAdder();
    private final LongAdder failures = new LongAdder();

    private final ReferenceQueue<Object> collectedExtensions = new ReferenceQueue<>();
    private final ConcurrentHashMap<BaselineKey, AncestorFingerprint> ancestorBaselines = new ConcurrentHashMap<>();
    private final ThreadLocal<ExtensionLookupKey> baselineLookupProbe =
            ThreadLocal.withInitial(ExtensionLookupKey::new);
    private final ThreadLocal<SetupScope> currentScope = new ThreadLocal<>();

    private final AtomicBoolean active = new AtomicBoolean();
    private Properties installedProperties;

    private final Function<Object, Object> consult = this::onConsult;
    private final Function<Object, Object> scopeEnter = this::onScopeEnter;
    private final Function<Object, Object> scopeExit = this::onScopeExit;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;

    public ExtendedInterpolationSetupBridge(final ClassLoader loader) throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        extensionType = HostHandles.load(loader, ExtendedInterpolationSetupTarget.EXTENSION);
        controllableSourceType = HostHandles.load(loader, CONTROLLABLE_SOURCE_OWNER);
        final Class<?> modelSourceType = HostHandles.load(loader, MODEL_SOURCE_OWNER);
        final Class<?> guidType = HostHandles.load(loader, GUID_OWNER);
        formType = HostHandles.load(loader, FORM_OWNER);
        final Class<?> gridType = HostHandles.load(loader, KEYFORM_GRID_OWNER);
        final Class<?> bindingType = HostHandles.load(loader, KEYFORM_BINDING_OWNER);
        final Class<?> extTypeClass = HostHandles.load(loader, EXT_INTERP_TYPE_OWNER);
        final Class<?> morphSetType = HostHandles.load(loader, MORPH_TARGET_SET_OWNER);

        // Defer static host reads: Cubism caches translated labels during host class initialization,
        // which runs before Environment Settings applies the UI language during bootstrap binding.
        linearTypeField = HostHandles.field(extTypeClass, LINEAR_ENUM_NAME);
        final Class<?> deformerGuidType = HostHandles.load(loader, DEFORMER_GUID_OWNER);
        final Class<?> deformerGuidCompanionType = HostHandles.load(loader, DEFORMER_GUID_COMPANION_OWNER);
        deformerGuidCompanionGetter = HostHandles.getter(
                deformerGuidType,
                COMPANION_FIELD,
                "L" + DEFORMER_GUID_COMPANION_OWNER + ";",
                MethodType.methodType(Object.class));
        deformerGuidRootAccessor = HostHandles.virtual(
                deformerGuidCompanionType,
                OptimizationCommonHostNames.GUID_ROOT_ACCESSOR,
                "()L" + DEFORMER_GUID_OWNER + ";",
                MethodType.methodType(Object.class, Object.class));

        final Method update = ReflectAccess.publicMethod(extensionType, "updateInterpolatedForms", boolean.class);
        updateInterpolatedForms =
                HostHandles.virtual(update, MethodType.methodType(boolean.class, Object.class, boolean.class));
        isExtendedInterpolationEnabled = HostHandles.virtual(
                ReflectAccess.publicMethod(extensionType, "isExtendedInterpolationEnabled"),
                MethodType.methodType(boolean.class, Object.class));
        getOwner = HostHandles.virtual(
                ReflectAccess.publicMethod(extensionType, "getOwner"),
                MethodType.methodType(Object.class, Object.class));
        getExtendedKeyformGridSource = HostHandles.virtual(
                ReflectAccess.publicMethod(extensionType, "getExtendedKeyformGridSource"),
                MethodType.methodType(Object.class, Object.class));
        getNormalExtendedKeyforms = HostHandles.virtual(
                ReflectAccess.publicMethod(extensionType, "getNormalExtendedKeyforms"),
                MethodType.methodType(List.class, Object.class));
        getMorphTargetExtendedKeyforms = HostHandles.virtual(
                ReflectAccess.publicMethod(extensionType, "getMorphTargetExtendedKeyforms"),
                MethodType.methodType(List.class, Object.class));
        getExtendedKeyformMorphTargetSet = HostHandles.virtual(
                ReflectAccess.publicMethod(extensionType, "getExtendedKeyformMorphTargetSet"),
                MethodType.methodType(Object.class, Object.class));
        getOwnerKeyformGridSource = HostHandles.virtual(
                ReflectAccess.publicMethod(controllableSourceType, "getKeyformGridSource"),
                MethodType.methodType(Object.class, Object.class));
        getOwnerParentGuid = HostHandles.virtual(
                ReflectAccess.publicMethod(controllableSourceType, "getParentGuid"),
                MethodType.methodType(Object.class, Object.class));
        getTargetDeformerGuid = HostHandles.virtual(
                ReflectAccess.publicMethod(controllableSourceType, "getTargetDeformerGuid"),
                MethodType.methodType(Object.class, Object.class));
        getModelSource = HostHandles.virtual(
                ReflectAccess.publicMethod(controllableSourceType, "getModelSource"),
                MethodType.methodType(Object.class, Object.class));
        getKeyforms = HostHandles.virtual(
                ReflectAccess.publicMethod(controllableSourceType, "getKeyforms"),
                MethodType.methodType(List.class, Object.class));
        getModelObject = HostHandles.virtual(
                ReflectAccess.publicMethod(modelSourceType, "getObject", guidType, boolean.class),
                MethodType.methodType(Object.class, Object.class, Object.class, boolean.class));
        getFormEditVersion = HostHandles.virtual(
                ReflectAccess.publicMethod(formType, "getEditVersion"), MethodType.methodType(int.class, Object.class));
        getKeyformBindings = HostHandles.virtual(
                ReflectAccess.publicMethod(gridType, "getKeyformBindings"),
                MethodType.methodType(List.class, Object.class));
        getParameterGuid = HostHandles.virtual(
                ReflectAccess.publicMethod(bindingType, "getParameterGuid"),
                MethodType.methodType(Object.class, Object.class));
        getExtendedInterpolationType = HostHandles.virtual(
                ReflectAccess.publicMethod(bindingType, "getExtendedInterpolationType"),
                MethodType.methodType(Object.class, Object.class));
        getExtendedInterpolationScale = HostHandles.virtual(
                ReflectAccess.publicMethod(bindingType, "getExtendedInterpolationScale"),
                MethodType.methodType(float.class, Object.class));
        getInsertPointCount = HostHandles.virtual(
                ReflectAccess.publicMethod(bindingType, "getInsertPointCount"),
                MethodType.methodType(int.class, Object.class));
        getBindingKeys = HostHandles.virtual(
                ReflectAccess.publicMethod(bindingType, "getKeys"), MethodType.methodType(List.class, Object.class));
        morphIsEnabled = HostHandles.virtual(
                ReflectAccess.publicMethod(morphSetType, "isExtendedInterpolationEnabled"),
                MethodType.methodType(boolean.class, Object.class));
        morphNeedsSetup = HostHandles.virtual(
                ReflectAccess.publicMethod(morphSetType, "isNeedSetupFormStructure"),
                MethodType.methodType(boolean.class, Object.class));
    }

    /** {@return whether the feature is requested for this launch; enabled by default} */
    public static boolean enabledByPreference() {
        final String explicit = System.getProperty(ENABLE_PROPERTY);
        if (explicit != null) return Boolean.parseBoolean(explicit);
        return Boolean.parseBoolean(System.getProperty(VALIDATION_PROPERTY, "true"));
    }

    /**
     * Records that a native edit was started on the current thread. Called from the native edit
     * begin hook; it never reads host state and never throws.
     */
    public static void noteNativeEditIntent() {
        try {
            EDIT_INTENT.get()[0] = System.nanoTime();
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Recording must never disturb the host.
        }
    }

    /**
     * Invalidates the current thread's recorded native-edit intent and increments the global
     * invalidation epoch so cached ancestor baselines fall back to native {@code setupFormStructure}
     * on the next consult. Called from hierarchy reparenting and undo/redo transitions; never throws.
     */
    public static void invalidateNativeEditIntent() {
        try {
            EDIT_INTENT.remove();
            INVALIDATION_EPOCH.incrementAndGet();
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Invalidation must never disturb the host.
        }
    }

    /** Removes the current thread's recorded intent; test and teardown support. */
    public static void clearNativeEditIntent() {
        EDIT_INTENT.remove();
    }

    private static boolean nativeEditInFlight() {
        final long recorded = EDIT_INTENT.get()[0];
        return recorded != 0 && System.nanoTime() - recorded <= INTENT_WINDOW_NANOS;
    }

    /** Installs the consult, scope lifecycle, and statistics slots. */
    public synchronized void install() {
        if (!active.compareAndSet(false, true)) {
            throw new IllegalStateException("extended interpolation setup bridge already active");
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(CONSULT_PROPERTY)
                    || properties.containsKey(SCOPE_ENTER_PROPERTY)
                    || properties.containsKey(SCOPE_EXIT_PROPERTY)) {
                active.set(false);
                throw new IllegalStateException("extended interpolation setup slot occupied");
            }
            HostSlotRegistry.put(properties, CONSULT_PROPERTY, consult);
            HostSlotRegistry.put(properties, SCOPE_ENTER_PROPERTY, scopeEnter);
            HostSlotRegistry.put(properties, SCOPE_EXIT_PROPERTY, scopeExit);
            HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
            installedProperties = properties;
        }
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) return;
        ancestorBaselines.clear();
        while (collectedExtensions.poll() != null) {
            // Drain any queued weak keys so references are released immediately.
        }
        currentScope.remove();
        baselineLookupProbe.remove();
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, CONSULT_PROPERTY, consult);
                HostSlotRegistry.remove(properties, SCOPE_ENTER_PROPERTY, scopeEnter);
                HostSlotRegistry.remove(properties, SCOPE_EXIT_PROPERTY, scopeExit);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
            }
        }
    }

    /** {@return one immutable snapshot of the bridge counters} */
    public Map<String, Long> snapshot() {
        final Map<String, Long> values = new LinkedHashMap<>();
        values.put("consults", consults.sum());
        values.put("incremental", incremental.sum());
        values.put("nativeFallbacks", nativeFallbacks.sum());
        values.put("fallback.noIntent", noIntent.sum());
        values.put("fallback.notEnabled", notEnabled.sum());
        values.put("fallback.notPrimed", notPrimed.sum());
        values.put("fallback.bindingChanged", bindingChanged.sum());
        values.put("fallback.ancestorChanged", ancestorChanged.sum());
        values.put("hostRebuilds", hostRebuilds.sum());
        values.put("failures", failures.sum());
        return Collections.unmodifiableMap(values);
    }

    private static boolean generalIncrementalEnabled() {
        return Boolean.getBoolean(GENERAL_INCREMENTAL_PROPERTY);
    }

    private static boolean generalIncrementalEnabled(final SetupScope scope) {
        return scope != null ? scope.generalIncremental : generalIncrementalEnabled();
    }

    /** Returns whether the current thread has an active per-setup scope; test support. */
    boolean hasActiveScope() {
        return currentScope.get() != null;
    }

    private Object onScopeEnter(final Object modelSource) {
        if (!active.get()) {
            return null;
        }
        try {
            final SetupScope scope = new SetupScope(currentScope.get(), modelSource, generalIncrementalEnabled());
            currentScope.set(scope);
            return scope;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Object onScopeExit(final Object token) {
        if (!(token instanceof SetupScope scope)) {
            return null;
        }
        try {
            final SetupScope current = currentScope.get();
            if (current == scope) {
                if (scope.parent == null) {
                    currentScope.remove();
                } else {
                    currentScope.set(scope.parent);
                }
            } else if (current != null) {
                SetupScope cursor = current;
                while (cursor != null && cursor != scope) {
                    cursor = cursor.parent;
                }
                if (cursor == scope) {
                    if (scope.parent == null) {
                        currentScope.remove();
                    } else {
                        currentScope.set(scope.parent);
                    }
                }
            }
            scope.clear();
            expungeCollectedBaselines();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return null;
    }

    private Object onConsult(final Object extension) {
        if (!active.get() || extension == null || !extensionType.isInstance(extension)) {
            return Boolean.FALSE;
        }
        consults.increment();
        final SetupScope scope = currentScope.get();
        if (!nativeEditInFlight() && !generalIncrementalEnabled(scope)) {
            noIntent.increment();
            nativeFallbacks.increment();
            return Boolean.FALSE;
        }
        try {
            // Disabled extensions must run native setupFormStructure so newly enabled bindings activate.
            if (!(boolean) isExtendedInterpolationEnabled.invokeExact(extension)) {
                final Object owner = (Object) getOwner.invokeExact(extension);
                if (hasAnyExtendedBinding(extension, owner)) {
                    refreshAncestorBaselineQuietly(extension, owner, scope);
                } else {
                    removeAncestorBaseline(extension);
                }
                notEnabled.increment();
                nativeFallbacks.increment();
                return Boolean.FALSE;
            }
            final Object owner = (Object) getOwner.invokeExact(extension);
            final Object rebuiltGrid = (Object) getExtendedKeyformGridSource.invokeExact(extension);
            if (owner == null || rebuiltGrid == null || !hasPrimedKeyforms(extension)) {
                refreshAncestorBaselineQuietly(extension, owner, scope);
                notPrimed.increment();
                nativeFallbacks.increment();
                return Boolean.FALSE;
            }
            if (!structureUnchanged(extension, owner, rebuiltGrid)) {
                refreshAncestorBaselineQuietly(extension, owner, scope);
                bindingChanged.increment();
                nativeFallbacks.increment();
                return Boolean.FALSE;
            }
            final AncestorFingerprint currentFingerprint = computeAncestorFingerprint(owner, scope);
            if (currentFingerprint == null) {
                removeAncestorBaseline(extension);
                ancestorChanged.increment();
                nativeFallbacks.increment();
                return Boolean.FALSE;
            }
            if (!matchesAndUpdateBaseline(extension, currentFingerprint)) {
                ancestorChanged.increment();
                nativeFallbacks.increment();
                return Boolean.FALSE;
            }
            final boolean rebuilt = (boolean) updateInterpolatedForms.invokeExact(extension, false);
            if (rebuilt) hostRebuilds.increment();
            incremental.increment();
            return Boolean.TRUE;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            removeAncestorBaseline(extension);
            failures.increment();
            nativeFallbacks.increment();
            return Boolean.FALSE;
        }
    }

    private boolean hasAnyExtendedBinding(final Object extension, final Object owner) throws Throwable {
        if (owner == null) {
            return false;
        }
        final Object ownerGrid = (Object) getOwnerKeyformGridSource.invokeExact(owner);
        if (ownerGrid != null) {
            final List<?> ownerBindings = (List<?>) getKeyformBindings.invokeExact(ownerGrid);
            if (ownerBindings != null) {
                final Object linearType = linearTypeField.get(null);
                final int count = ownerBindings.size();
                for (int i = 0; i < count; i++) {
                    final Object ownerBinding = ownerBindings.get(i);
                    if (ownerBinding == null) {
                        continue;
                    }
                    final Object ownerType = (Object) getExtendedInterpolationType.invokeExact(ownerBinding);
                    if (ownerType != null && ownerType != linearType) {
                        return true;
                    }
                }
            }
        }
        final Object morphTargets = (Object) getExtendedKeyformMorphTargetSet.invokeExact(extension);
        return morphTargets != null && (boolean) morphIsEnabled.invokeExact(morphTargets);
    }

    private void refreshAncestorBaselineQuietly(final Object extension, final Object owner, final SetupScope scope) {
        if (owner == null) {
            removeAncestorBaseline(extension);
            return;
        }
        try {
            final AncestorFingerprint fingerprint = computeAncestorFingerprint(owner, scope);
            if (fingerprint == null) {
                removeAncestorBaseline(extension);
            } else {
                putAncestorBaseline(extension, fingerprint);
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            removeAncestorBaseline(extension);
        }
    }

    private void expungeCollectedBaselines() {
        Reference<?> key;
        while ((key = collectedExtensions.poll()) != null) {
            ancestorBaselines.remove(key);
        }
    }

    private ExtensionLookupKey bindProbe(final Object extension) {
        final ExtensionLookupKey probe = baselineLookupProbe.get();
        probe.bind(extension);
        return probe;
    }

    private void putAncestorBaseline(final Object extension, final AncestorFingerprint fingerprint) {
        expungeCollectedBaselines();
        ancestorBaselines.put(new ExtensionKey(extension, collectedExtensions), fingerprint);
        Reference.reachabilityFence(extension);
    }

    private void removeAncestorBaseline(final Object extension) {
        expungeCollectedBaselines();
        final ExtensionLookupKey probe = bindProbe(extension);
        try {
            ancestorBaselines.remove(probe);
        } finally {
            probe.clear();
        }
        Reference.reachabilityFence(extension);
    }

    private boolean matchesAndUpdateBaseline(final Object extension, final AncestorFingerprint current) {
        final ExtensionLookupKey probe = bindProbe(extension);
        final AncestorFingerprint existing;
        try {
            existing = ancestorBaselines.get(probe);
        } finally {
            probe.clear();
        }
        if (existing != null && existing.matches(current)) {
            Reference.reachabilityFence(extension);
            return true;
        }
        expungeCollectedBaselines();
        final AncestorFingerprint previous =
                ancestorBaselines.put(new ExtensionKey(extension, collectedExtensions), current);
        Reference.reachabilityFence(extension);
        return previous != null && previous.matches(current);
    }

    private Object resolveRootDeformerGuid() throws Throwable {
        Object root = cachedRootDeformerGuid;
        if (root != null) {
            return root;
        }
        final Object companion = (Object) deformerGuidCompanionGetter.invokeExact();
        if (companion == null) {
            return null;
        }
        root = (Object) deformerGuidRootAccessor.invokeExact(companion);
        if (root != null) {
            cachedRootDeformerGuid = root;
        }
        return root;
    }

    private boolean isRootDeformerGuid(final Object targetDeformerGuid) throws Throwable {
        if (targetDeformerGuid == null) {
            return true;
        }
        final Object root = resolveRootDeformerGuid();
        return root != null && Objects.equals(targetDeformerGuid, root);
    }

    private AncestorFingerprint computeAncestorFingerprint(final Object owner, final SetupScope scope)
            throws Throwable {
        final long epoch = INVALIDATION_EPOCH.get();
        final Object ownerParentGuid = (Object) getOwnerParentGuid.invokeExact(owner);
        Object targetDeformerGuid = (Object) getTargetDeformerGuid.invokeExact(owner);
        if (isRootDeformerGuid(targetDeformerGuid)) {
            return new AncestorFingerprint(epoch, ownerParentGuid, null);
        }
        final Object modelSource = (Object) getModelSource.invokeExact(owner);
        if (modelSource == null) {
            return null;
        }
        final boolean canCache = scope != null && scope.modelSource == modelSource;
        if (canCache) {
            final AncestorChainNode cached = scope.getCachedNode(targetDeformerGuid);
            if (cached != null) {
                return new AncestorFingerprint(epoch, ownerParentGuid, cached);
            }
        }

        final List<PendingAncestor> pending = new ArrayList<>(4);
        AncestorChainNode tail = null;
        while (!isRootDeformerGuid(targetDeformerGuid)) {
            if (canCache) {
                final AncestorChainNode cached = scope.getCachedNode(targetDeformerGuid);
                if (cached != null) {
                    if (pending.size() + cached.depth > MAX_ANCESTOR_DEPTH) {
                        return null;
                    }
                    tail = cached;
                    break;
                }
            }
            if (pending.size() >= MAX_ANCESTOR_DEPTH || containsPendingGuid(pending, targetDeformerGuid)) {
                return null;
            }
            final Object ancestor = (Object) getModelObject.invokeExact(modelSource, targetDeformerGuid, false);
            if (ancestor == null || ancestor == owner || !controllableSourceType.isInstance(ancestor)) {
                return null;
            }
            final Object ancestorParentGuid = (Object) getOwnerParentGuid.invokeExact(ancestor);
            final List<?> keyforms = (List<?>) getKeyforms.invokeExact(ancestor);
            if (keyforms == null) {
                return null;
            }
            final int formCount = keyforms.size();
            final int[] editVersions = new int[formCount];
            for (int i = 0; i < formCount; i++) {
                final Object form = keyforms.get(i);
                if (form == null || !formType.isInstance(form)) {
                    return null;
                }
                editVersions[i] = (int) getFormEditVersion.invokeExact(form);
            }
            pending.add(new PendingAncestor(targetDeformerGuid, ancestorParentGuid, editVersions));
            targetDeformerGuid = (Object) getTargetDeformerGuid.invokeExact(ancestor);
        }

        AncestorChainNode chain = tail;
        for (int i = pending.size() - 1; i >= 0; i--) {
            final PendingAncestor entry = pending.get(i);
            final int nodeDepth = chain == null ? 1 : chain.depth + 1;
            chain = new AncestorChainNode(
                    entry.deformerGuid(), entry.parentGuid(), entry.keyformEditVersions(), chain, nodeDepth);
            if (canCache) {
                scope.putCachedNode(entry.deformerGuid(), chain);
            }
        }
        return new AncestorFingerprint(epoch, ownerParentGuid, chain);
    }

    private static boolean containsPendingGuid(final List<PendingAncestor> pending, final Object guid) {
        final int size = pending.size();
        for (int i = 0; i < size; i++) {
            if (Objects.equals(pending.get(i).deformerGuid(), guid)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasPrimedKeyforms(final Object extension) throws Throwable {
        final List<?> normal = (List<?>) getNormalExtendedKeyforms.invokeExact(extension);
        if (normal != null && !normal.isEmpty()) {
            return true;
        }
        final List<?> morph = (List<?>) getMorphTargetExtendedKeyforms.invokeExact(extension);
        return morph != null && !morph.isEmpty();
    }

    private boolean structureUnchanged(final Object extension, final Object owner, final Object rebuiltGrid)
            throws Throwable {
        final Object ownerGrid = (Object) getOwnerKeyformGridSource.invokeExact(owner);
        final Object morphTargets = (Object) getExtendedKeyformMorphTargetSet.invokeExact(extension);
        if (ownerGrid == null || morphTargets == null) {
            return false;
        }
        if ((boolean) morphNeedsSetup.invokeExact(morphTargets)) {
            return false;
        }
        final List<?> ownerBindings = (List<?>) getKeyformBindings.invokeExact(ownerGrid);
        final List<?> rebuiltBindings = (List<?>) getKeyformBindings.invokeExact(rebuiltGrid);
        if (ownerBindings == null || rebuiltBindings == null) {
            return false;
        }
        final int count = ownerBindings.size();
        if (count != rebuiltBindings.size() || count > MAX_BITMASK_BINDINGS) {
            return false;
        }
        long matchedMask = 0L;
        boolean anyExtendedBinding = false;
        for (int i = 0; i < count; i++) {
            final Object ownerBinding = ownerBindings.get(i);
            if (ownerBinding == null) {
                return false;
            }
            final Object ownerGuid = (Object) getParameterGuid.invokeExact(ownerBinding);
            final Object ownerType = (Object) getExtendedInterpolationType.invokeExact(ownerBinding);
            if (ownerGuid == null || ownerType == null) {
                return false;
            }
            final boolean isExtended = ownerType != linearTypeField.get(null);
            if (isExtended) {
                anyExtendedBinding = true;
            }
            final float ownerScale = (float) getExtendedInterpolationScale.invokeExact(ownerBinding);
            final int ownerInsertPoints = (int) getInsertPointCount.invokeExact(ownerBinding);
            final List<?> ownerKeys = (List<?>) getBindingKeys.invokeExact(ownerBinding);
            if (ownerKeys == null) {
                return false;
            }
            final int matchIndex = findMatchingRebuiltBinding(
                    rebuiltBindings,
                    matchedMask,
                    i,
                    ownerGuid,
                    ownerType,
                    isExtended,
                    ownerScale,
                    ownerInsertPoints,
                    ownerKeys);
            if (matchIndex < 0) {
                return false;
            }
            matchedMask |= 1L << matchIndex;
        }
        return anyExtendedBinding || (boolean) morphIsEnabled.invokeExact(morphTargets);
    }

    private int findMatchingRebuiltBinding(
            final List<?> rebuiltBindings,
            final long matchedMask,
            final int preferredIndex,
            final Object ownerGuid,
            final Object ownerType,
            final boolean isExtended,
            final float ownerScale,
            final int ownerInsertPoints,
            final List<?> ownerKeys)
            throws Throwable {
        if ((matchedMask & (1L << preferredIndex)) == 0L
                && bindingMatches(
                        rebuiltBindings.get(preferredIndex),
                        ownerGuid,
                        ownerType,
                        isExtended,
                        ownerScale,
                        ownerInsertPoints,
                        ownerKeys)) {
            return preferredIndex;
        }
        final int count = rebuiltBindings.size();
        for (int j = 0; j < count; j++) {
            if (j == preferredIndex || (matchedMask & (1L << j)) != 0L) {
                continue;
            }
            if (bindingMatches(
                    rebuiltBindings.get(j),
                    ownerGuid,
                    ownerType,
                    isExtended,
                    ownerScale,
                    ownerInsertPoints,
                    ownerKeys)) {
                return j;
            }
        }
        return -1;
    }

    private boolean bindingMatches(
            final Object rebuiltBinding,
            final Object ownerGuid,
            final Object ownerType,
            final boolean isExtended,
            final float ownerScale,
            final int ownerInsertPoints,
            final List<?> ownerKeys)
            throws Throwable {
        if (rebuiltBinding == null) {
            return false;
        }
        final Object rebuiltGuid = (Object) getParameterGuid.invokeExact(rebuiltBinding);
        if (!Objects.equals(ownerGuid, rebuiltGuid)) {
            return false;
        }
        final Object rebuiltType = (Object) getExtendedInterpolationType.invokeExact(rebuiltBinding);
        if (ownerType != rebuiltType) {
            return false;
        }
        final List<?> rebuiltKeys = (List<?>) getBindingKeys.invokeExact(rebuiltBinding);
        if (rebuiltKeys == null) {
            return false;
        }
        final int ownerKeyCount = ownerKeys.size();
        if (!isExtended) {
            if (rebuiltKeys.size() != ownerKeyCount) {
                return false;
            }
            return anchorKeysMatch(ownerKeys, rebuiltKeys, 1);
        }
        final float rebuiltScale = (float) getExtendedInterpolationScale.invokeExact(rebuiltBinding);
        if (Float.floatToRawIntBits(ownerScale) != Float.floatToRawIntBits(rebuiltScale)) {
            return false;
        }
        final int rebuiltInsertPoints = (int) getInsertPointCount.invokeExact(rebuiltBinding);
        if (ownerInsertPoints != rebuiltInsertPoints) {
            return false;
        }
        final int effectiveInsert = ownerKeyCount <= MIN_KEYS_FOR_INSERTION ? 0 : ownerInsertPoints;
        final int expectedRebuiltKeys = (ownerKeyCount - 1) * effectiveInsert + ownerKeyCount;
        if (rebuiltKeys.size() != expectedRebuiltKeys) {
            return false;
        }
        return anchorKeysMatch(ownerKeys, rebuiltKeys, effectiveInsert + 1);
    }

    private static boolean anchorKeysMatch(final List<?> ownerKeys, final List<?> rebuiltKeys, final int anchorStride) {
        final int ownerCount = ownerKeys.size();
        for (int k = 0; k < ownerCount; k++) {
            final int rebuiltIndex = k * anchorStride;
            if (rebuiltIndex >= rebuiltKeys.size()) {
                return false;
            }
            final Object ownerKey = ownerKeys.get(k);
            final Object rebuiltKey = rebuiltKeys.get(rebuiltIndex);
            if (ownerKey instanceof Number ownerNum && rebuiltKey instanceof Number rebuiltNum) {
                if (Float.floatToRawIntBits(ownerNum.floatValue())
                        != Float.floatToRawIntBits(rebuiltNum.floatValue())) {
                    return false;
                }
            } else if (!Objects.equals(ownerKey, rebuiltKey)) {
                return false;
            }
        }
        return true;
    }

    private static final class SetupScope {
        private final SetupScope parent;
        private Object modelSource;
        private final boolean generalIncremental;
        private Map<Object, AncestorChainNode> cachedNodes;

        private SetupScope(final SetupScope parent, final Object modelSource, final boolean generalIncremental) {
            this.parent = parent;
            this.modelSource = modelSource;
            this.generalIncremental = generalIncremental;
        }

        private AncestorChainNode getCachedNode(final Object deformerGuid) {
            return cachedNodes == null ? null : cachedNodes.get(deformerGuid);
        }

        private void putCachedNode(final Object deformerGuid, final AncestorChainNode node) {
            if (cachedNodes == null) {
                cachedNodes = new HashMap<>();
            }
            cachedNodes.put(deformerGuid, node);
        }

        private void clear() {
            modelSource = null;
            if (cachedNodes != null) {
                cachedNodes.clear();
                cachedNodes = null;
            }
        }
    }

    private record PendingAncestor(Object deformerGuid, Object parentGuid, int[] keyformEditVersions) {}

    private record AncestorFingerprint(long invalidationEpoch, Object ownerParentGuid, AncestorChainNode chain) {
        private boolean matches(final AncestorFingerprint other) {
            if (other == null
                    || invalidationEpoch != other.invalidationEpoch
                    || !Objects.equals(ownerParentGuid, other.ownerParentGuid)) {
                return false;
            }
            return Objects.equals(chain, other.chain);
        }
    }

    private static final class AncestorChainNode {
        private final Object deformerGuid;
        private final Object parentGuid;
        private final int[] keyformEditVersions;
        private final AncestorChainNode parentNode;
        private final int depth;

        private AncestorChainNode(
                final Object deformerGuid,
                final Object parentGuid,
                final int[] keyformEditVersions,
                final AncestorChainNode parentNode,
                final int depth) {
            this.deformerGuid = deformerGuid;
            this.parentGuid = parentGuid;
            this.keyformEditVersions = keyformEditVersions;
            this.parentNode = parentNode;
            this.depth = depth;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof AncestorChainNode other)) {
                return false;
            }
            AncestorChainNode left = this;
            AncestorChainNode right = other;
            while (left != right) {
                if (left == null || right == null) {
                    return false;
                }
                if (left.depth != right.depth
                        || !Objects.equals(left.deformerGuid, right.deformerGuid)
                        || !Objects.equals(left.parentGuid, right.parentGuid)
                        || !Arrays.equals(left.keyformEditVersions, right.keyformEditVersions)) {
                    return false;
                }
                left = left.parentNode;
                right = right.parentNode;
            }
            return true;
        }

        @Override
        public int hashCode() {
            int result = 1;
            for (AncestorChainNode cursor = this; cursor != null; cursor = cursor.parentNode) {
                result = 31 * result + Objects.hash(cursor.deformerGuid, cursor.parentGuid);
                result = 31 * result + Arrays.hashCode(cursor.keyformEditVersions);
            }
            return result;
        }
    }

    private sealed interface BaselineKey permits ExtensionKey, ExtensionLookupKey {}

    private static final class ExtensionLookupKey implements BaselineKey {
        private int hash;
        private Object extension;

        private void bind(final Object extension) {
            this.extension = Objects.requireNonNull(extension);
            this.hash = System.identityHashCode(extension);
        }

        private void clear() {
            this.extension = null;
            this.hash = 0;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (other instanceof ExtensionKey key) {
                return extension == key.get();
            }
            return other instanceof ExtensionLookupKey key && extension == key.extension;
        }
    }

    private static final class ExtensionKey extends WeakReference<Object> implements BaselineKey {
        private final int hash;

        private ExtensionKey(final Object extension, final ReferenceQueue<Object> queue) {
            super(Objects.requireNonNull(extension), queue);
            this.hash = System.identityHashCode(extension);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (other instanceof ExtensionLookupKey probe) {
                return probe.extension == get();
            }
            if (!(other instanceof ExtensionKey key)) {
                return false;
            }
            final Object referent = get();
            return referent != null && referent == key.get();
        }
    }
}
