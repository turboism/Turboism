package dev.turboism.adapter.cubism.optimization.extendedinterpolation;

import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge for the incremental {@code CModelSource.setup()} path.
 *
 * <p>The woven {@code CModelSource.setup()} gate consults one JDK functional-interface slot in
 * {@link System#getProperties()}:</p>
 *
 * <ul>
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
    private static final String DEFORMER_GUID_COMPANION_OWNER = OptimizationHostNames.DEFORMER_GUID_COMPANION_OWNER;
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

    private final Map<Object, AncestorFingerprint> ancestorBaselines = new WeakHashMap<>();

    private final AtomicBoolean active = new AtomicBoolean();
    private Properties installedProperties;

    private final Function<Object, Object> consult = this::onConsult;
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
                OptimizationHostNames.GUID_ROOT_ACCESSOR,
                "()L" + DEFORMER_GUID_OWNER + ";",
                MethodType.methodType(Object.class, Object.class));

        final Method update = extensionType.getMethod("updateInterpolatedForms", boolean.class);
        updateInterpolatedForms =
                HostHandles.virtual(update, MethodType.methodType(boolean.class, Object.class, boolean.class));
        isExtendedInterpolationEnabled = HostHandles.virtual(
                extensionType.getMethod("isExtendedInterpolationEnabled"),
                MethodType.methodType(boolean.class, Object.class));
        getOwner = HostHandles.virtual(
                extensionType.getMethod("getOwner"), MethodType.methodType(Object.class, Object.class));
        getExtendedKeyformGridSource = HostHandles.virtual(
                extensionType.getMethod("getExtendedKeyformGridSource"),
                MethodType.methodType(Object.class, Object.class));
        getNormalExtendedKeyforms = HostHandles.virtual(
                extensionType.getMethod("getNormalExtendedKeyforms"), MethodType.methodType(List.class, Object.class));
        getMorphTargetExtendedKeyforms = HostHandles.virtual(
                extensionType.getMethod("getMorphTargetExtendedKeyforms"),
                MethodType.methodType(List.class, Object.class));
        getExtendedKeyformMorphTargetSet = HostHandles.virtual(
                extensionType.getMethod("getExtendedKeyformMorphTargetSet"),
                MethodType.methodType(Object.class, Object.class));
        getOwnerKeyformGridSource = HostHandles.virtual(
                controllableSourceType.getMethod("getKeyformGridSource"),
                MethodType.methodType(Object.class, Object.class));
        getOwnerParentGuid = HostHandles.virtual(
                controllableSourceType.getMethod("getParentGuid"), MethodType.methodType(Object.class, Object.class));
        getTargetDeformerGuid = HostHandles.virtual(
                controllableSourceType.getMethod("getTargetDeformerGuid"),
                MethodType.methodType(Object.class, Object.class));
        getModelSource = HostHandles.virtual(
                controllableSourceType.getMethod("getModelSource"), MethodType.methodType(Object.class, Object.class));
        getKeyforms = HostHandles.virtual(
                controllableSourceType.getMethod("getKeyforms"), MethodType.methodType(List.class, Object.class));
        getModelObject = HostHandles.virtual(
                modelSourceType.getMethod("getObject", guidType, boolean.class),
                MethodType.methodType(Object.class, Object.class, Object.class, boolean.class));
        getFormEditVersion = HostHandles.virtual(
                formType.getMethod("getEditVersion"), MethodType.methodType(int.class, Object.class));
        getKeyformBindings = HostHandles.virtual(
                gridType.getMethod("getKeyformBindings"), MethodType.methodType(List.class, Object.class));
        getParameterGuid = HostHandles.virtual(
                bindingType.getMethod("getParameterGuid"), MethodType.methodType(Object.class, Object.class));
        getExtendedInterpolationType = HostHandles.virtual(
                bindingType.getMethod("getExtendedInterpolationType"),
                MethodType.methodType(Object.class, Object.class));
        getExtendedInterpolationScale = HostHandles.virtual(
                bindingType.getMethod("getExtendedInterpolationScale"),
                MethodType.methodType(float.class, Object.class));
        getInsertPointCount = HostHandles.virtual(
                bindingType.getMethod("getInsertPointCount"), MethodType.methodType(int.class, Object.class));
        getBindingKeys =
                HostHandles.virtual(bindingType.getMethod("getKeys"), MethodType.methodType(List.class, Object.class));
        morphIsEnabled = HostHandles.virtual(
                morphSetType.getMethod("isExtendedInterpolationEnabled"),
                MethodType.methodType(boolean.class, Object.class));
        morphNeedsSetup = HostHandles.virtual(
                morphSetType.getMethod("isNeedSetupFormStructure"), MethodType.methodType(boolean.class, Object.class));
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

    /** Installs the consult and statistics slots. */
    public synchronized void install() {
        if (!active.compareAndSet(false, true)) {
            throw new IllegalStateException("extended interpolation setup bridge already active");
        }
        final Properties properties = System.getProperties();
        synchronized (properties) {
            if (properties.containsKey(CONSULT_PROPERTY)) {
                active.set(false);
                throw new IllegalStateException("extended interpolation setup slot occupied");
            }
            properties.put(CONSULT_PROPERTY, consult);
            properties.put(STATS_PROPERTY, statistics);
            installedProperties = properties;
        }
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) return;
        synchronized (ancestorBaselines) {
            ancestorBaselines.clear();
        }
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                properties.remove(CONSULT_PROPERTY, consult);
                properties.remove(STATS_PROPERTY, statistics);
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

    private Object onConsult(final Object extension) {
        if (!active.get() || extension == null || !extensionType.isInstance(extension)) {
            return Boolean.FALSE;
        }
        consults.increment();
        if (!nativeEditInFlight() && !generalIncrementalEnabled()) {
            noIntent.increment();
            nativeFallbacks.increment();
            return Boolean.FALSE;
        }
        try {
            // Disabled extensions must run native setupFormStructure so newly enabled bindings activate.
            if (!(boolean) isExtendedInterpolationEnabled.invokeExact(extension)) {
                refreshAncestorBaselineQuietly(extension, (Object) getOwner.invokeExact(extension));
                notEnabled.increment();
                nativeFallbacks.increment();
                return Boolean.FALSE;
            }
            final Object owner = (Object) getOwner.invokeExact(extension);
            final Object rebuiltGrid = (Object) getExtendedKeyformGridSource.invokeExact(extension);
            if (owner == null || rebuiltGrid == null || !hasPrimedKeyforms(extension)) {
                refreshAncestorBaselineQuietly(extension, owner);
                notPrimed.increment();
                nativeFallbacks.increment();
                return Boolean.FALSE;
            }
            if (!structureUnchanged(extension, owner, rebuiltGrid)) {
                refreshAncestorBaselineQuietly(extension, owner);
                bindingChanged.increment();
                nativeFallbacks.increment();
                return Boolean.FALSE;
            }
            final AncestorFingerprint currentFingerprint = computeAncestorFingerprint(owner);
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

    private void refreshAncestorBaselineQuietly(final Object extension, final Object owner) {
        if (owner == null) {
            removeAncestorBaseline(extension);
            return;
        }
        try {
            final AncestorFingerprint fingerprint = computeAncestorFingerprint(owner);
            if (fingerprint == null) {
                removeAncestorBaseline(extension);
            } else {
                synchronized (ancestorBaselines) {
                    ancestorBaselines.put(extension, fingerprint);
                }
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            removeAncestorBaseline(extension);
        }
    }

    private void removeAncestorBaseline(final Object extension) {
        synchronized (ancestorBaselines) {
            ancestorBaselines.remove(extension);
        }
    }

    private boolean matchesAndUpdateBaseline(final Object extension, final AncestorFingerprint current) {
        synchronized (ancestorBaselines) {
            final AncestorFingerprint previous = ancestorBaselines.put(extension, current);
            return previous != null && previous.equals(current);
        }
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

    private AncestorFingerprint computeAncestorFingerprint(final Object owner) throws Throwable {
        final long epoch = INVALIDATION_EPOCH.get();
        final Object ownerParentGuid = (Object) getOwnerParentGuid.invokeExact(owner);
        Object targetDeformerGuid = (Object) getTargetDeformerGuid.invokeExact(owner);
        if (isRootDeformerGuid(targetDeformerGuid)) {
            return new AncestorFingerprint(epoch, ownerParentGuid, List.of());
        }
        final Object modelSource = (Object) getModelSource.invokeExact(owner);
        if (modelSource == null) {
            return null;
        }
        final List<AncestorEntry> ancestors = new ArrayList<>();
        final Set<Object> visitedGuids = new HashSet<>();
        int depth = 0;
        while (!isRootDeformerGuid(targetDeformerGuid)) {
            if (depth >= MAX_ANCESTOR_DEPTH || !visitedGuids.add(targetDeformerGuid)) {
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
            ancestors.add(new AncestorEntry(targetDeformerGuid, ancestorParentGuid, editVersions));
            targetDeformerGuid = (Object) getTargetDeformerGuid.invokeExact(ancestor);
            depth++;
        }
        return new AncestorFingerprint(epoch, ownerParentGuid, List.copyOf(ancestors));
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

    private record AncestorFingerprint(long invalidationEpoch, Object ownerParentGuid, List<AncestorEntry> ancestors) {}

    private static final class AncestorEntry {
        private final Object deformerGuid;
        private final Object parentGuid;
        private final int[] keyformEditVersions;

        private AncestorEntry(final Object deformerGuid, final Object parentGuid, final int[] keyformEditVersions) {
            this.deformerGuid = deformerGuid;
            this.parentGuid = parentGuid;
            this.keyformEditVersions = keyformEditVersions;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof AncestorEntry other)) {
                return false;
            }
            return Objects.equals(deformerGuid, other.deformerGuid)
                    && Objects.equals(parentGuid, other.parentGuid)
                    && Arrays.equals(keyformEditVersions, other.keyformEditVersions);
        }

        @Override
        public int hashCode() {
            int result = Objects.hash(deformerGuid, parentGuid);
            result = 31 * result + Arrays.hashCode(keyformEditVersions);
            return result;
        }
    }
}
