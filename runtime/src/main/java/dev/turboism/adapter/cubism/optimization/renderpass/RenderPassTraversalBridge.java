package dev.turboism.adapter.cubism.optimization.renderpass;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.core.reflect.HostAccessorFactory;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Publishes pre-built debug draw labels for {@code rendering/e.b} and {@code rendering/d.b}, a
 * canonical uniform-key resolver eliminating repeated {@code kotlin.Pair} allocations in
 * {@code GMaterial} on Cubism 5.3.x, and event-driven flat renderer cache / sort-prep reuse slots.
 */
public final class RenderPassTraversalBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.renderPassTraversal";

    /** Property key storing the immutable pre-draw label array ({@code String[]}). */
    public static final String PRE_DRAW_LABELS_PROPERTY = "turboism.render-pass.pre-draw-labels";

    /** Property key storing the immutable post-draw label array ({@code String[]}). */
    public static final String POST_DRAW_LABELS_PROPERTY = "turboism.render-pass.post-draw-labels";

    /** Property key storing the canonical {@code BiFunction<Object, Object, Object>} uniform-key resolver. */
    public static final String UNIFORM_PAIR_PROPERTY = "turboism.render-pass.uniform-pair-resolver";

    /** Property key storing the {@link AtomicLong} scene-graph topology/visibility epoch counter. */
    public static final String TOPOLOGY_EPOCH_PROPERTY = "turboism.render-pass.topology-epoch";

    /** Property key storing the {@link AtomicLong} draw-order/sorting-layer epoch counter. */
    public static final String DRAW_ORDER_EPOCH_PROPERTY = "turboism.render-pass.draw-order-epoch";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#tryFillFromCache}. */
    public static final String TRAVERSAL_LOOKUP_PROPERTY = "turboism.render-pass.traversal-lookup";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#storeSnapshot}. */
    public static final String TRAVERSAL_STORE_PROPERTY = "turboism.render-pass.traversal-store";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#evict}. */
    public static final String TRAVERSAL_EVICT_PROPERTY = "turboism.render-pass.traversal-evict";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#invalidateEntity}. */
    public static final String INVALIDATE_ENTITY_PROPERTY = "turboism.render-pass.invalidate-entity";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#invalidateParentChange}. */
    public static final String INVALIDATE_PARENT_CHANGE_PROPERTY = "turboism.render-pass.invalidate-parent-change";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#invalidateDispose}. */
    public static final String INVALIDATE_DISPOSE_PROPERTY = "turboism.render-pass.invalidate-dispose";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#invalidateRendererChanged}. */
    public static final String INVALIDATE_RENDERER_CHANGED_PROPERTY =
            "turboism.render-pass.invalidate-renderer-changed";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#beginNoOpRendererGuard}. */
    public static final String RENDERER_GUARD_BEGIN_PROPERTY = "turboism.render-pass.renderer-guard-begin";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#endNoOpRendererGuard}. */
    public static final String RENDERER_GUARD_END_PROPERTY = "turboism.render-pass.renderer-guard-end";

    /** Property key storing the {@link java.util.concurrent.atomic.AtomicBoolean} sort-key reuse active flag. */
    public static final String SORT_KEY_REUSE_ACTIVE_PROPERTY = "turboism.render-pass.sort-key-reuse-active";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#acquireTraversalStack}. */
    public static final String STACK_ACQUIRE_PROPERTY = "turboism.render-pass.stack-acquire";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#releaseTraversalStack}. */
    public static final String STACK_RELEASE_PROPERTY = "turboism.render-pass.stack-release";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#beginSortPrepCheck}. */
    public static final String SORT_PREP_BEGIN_PROPERTY = "turboism.render-pass.sort-prep-begin";

    /** Property key storing the {@link MethodHandle} for {@link RenderPassRuntimeCache#finishSortPrep}. */
    public static final String SORT_PREP_FINISH_PROPERTY = "turboism.render-pass.sort-prep-finish";

    /** Property key storing a {@code Supplier<Map<String, Long>>} diagnostic snapshot of cache metrics. */
    public static final String RUNTIME_CACHE_STATS_PROPERTY = "turboism.render-pass.cache-stats";

    /** Maximum pre-cached mesh draw index covered without heap concatenation. */
    public static final int LABEL_CACHE_SIZE = 4096;

    private static final String PRE_DRAW_PREFIX = "pre draw[";
    private static final String POST_DRAW_PREFIX = "post draw[";
    private static final String LABEL_SUFFIX = "]";
    private static final String BASE_COLOR_UNIFORM = "baseColor";
    private static final String MULTIPLY_COLOR_UNIFORM = "multiplyColor";
    private static final String SCREEN_COLOR_UNIFORM = "screenColor";

    private static final int UNIFORM_PAIR_CACHE_SIZE = 256;
    private static final int UNIFORM_PAIR_CACHE_MASK = UNIFORM_PAIR_CACHE_SIZE - 1;
    private static final int HASH_MULTIPLIER = 31;
    private static final int HASH_SHIFT = 16;

    private static final String OBJECT_OWNER = "java/lang/Object";
    private static final String OBJECTS_OWNER = "java/util/Objects";
    private static final String OBJECTS_EQUALS = "equals";
    private static final String OBJECTS_EQUALS_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String STRING_OWNER = "java/lang/String";
    private static final String STRING_EQUALS = "equals";
    private static final String STRING_EQUALS_DESC = "(Ljava/lang/Object;)Z";
    private static final String ATOMIC_REF_ARRAY_OWNER = "java/util/concurrent/atomic/AtomicReferenceArray";
    private static final String ATOMIC_REF_ARRAY_DESC = "L" + ATOMIC_REF_ARRAY_OWNER + ";";
    private static final String ATOMIC_REF_ARRAY_INIT_DESC = "(I)V";
    private static final String ATOMIC_REF_ARRAY_GET = "get";
    private static final String ATOMIC_REF_ARRAY_GET_DESC = "(I)Ljava/lang/Object;";
    private static final String ATOMIC_REF_ARRAY_LAZY_SET = "lazySet";
    private static final String ATOMIC_REF_ARRAY_LAZY_SET_DESC = "(ILjava/lang/Object;)V";
    private static final String BI_FUNCTION_OWNER = "java/util/function/BiFunction";
    private static final String BI_FUNCTION_APPLY = "apply";
    private static final String BI_FUNCTION_APPLY_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String PAIR_DOT = "kotlin.Pair";
    private static final String PAIR_OWNER = "kotlin/Pair";
    private static final String PAIR_DESC = "L" + PAIR_OWNER + ";";
    private static final String PAIR_INIT_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String PAIR_GET_FIRST = "getFirst";
    private static final String PAIR_GET_SECOND = "getSecond";
    private static final String VOID_OBJECT_DESC = "()Ljava/lang/Object;";
    private static final String HASH_CODE_METHOD = "hashCode";
    private static final String HASH_CODE_DESC = "()I";
    private static final String CONSTRUCTOR_NAME = "<init>";
    private static final String VOID_DESC = "()V";
    private static final String FIELD_BASE_COLOR = "baseColorPair";
    private static final String FIELD_MULTIPLY_COLOR = "multiplyColorPair";
    private static final String FIELD_SCREEN_COLOR = "screenColorPair";
    private static final String FIELD_CACHE = "cache";

    private static final String[] PRE_DRAW_LABELS = buildLabels(PRE_DRAW_PREFIX);
    private static final String[] POST_DRAW_LABELS = buildLabels(POST_DRAW_PREFIX);

    private final BiFunction<Object, Object, Object> uniformPairResolver;
    private final RenderPassRuntimeCache runtimeCache;
    private final MethodHandle traversalLookupHandle;
    private final MethodHandle traversalStoreHandle;
    private final MethodHandle traversalEvictHandle;
    private final MethodHandle invalidateEntityHandle;
    private final MethodHandle invalidateParentChangeHandle;
    private final MethodHandle invalidateDisposeHandle;
    private final MethodHandle invalidateRendererChangedHandle;
    private final MethodHandle rendererGuardBeginHandle;
    private final MethodHandle rendererGuardEndHandle;
    private final MethodHandle stackAcquireHandle;
    private final MethodHandle stackReleaseHandle;
    private final MethodHandle sortPrepBeginHandle;
    private final MethodHandle sortPrepFinishHandle;
    private final Supplier<Map<String, Long>> cacheStatsSupplier;
    private Properties installedProperties;
    private Object previousPreLabels;
    private Object previousPostLabels;
    private Object previousPairResolver;
    private Object previousTopologyEpoch;
    private Object previousDrawOrderEpoch;
    private Object previousTraversalLookup;
    private Object previousTraversalStore;
    private Object previousTraversalEvict;
    private Object previousInvalidateEntity;
    private Object previousInvalidateParentChange;
    private Object previousInvalidateDispose;
    private Object previousInvalidateRendererChanged;
    private Object previousRendererGuardBegin;
    private Object previousRendererGuardEnd;
    private Object previousSortKeyReuseActive;
    private Object previousStackAcquire;
    private Object previousStackRelease;
    private Object previousSortPrepBegin;
    private Object previousSortPrepFinish;
    private Object previousCacheStats;
    private boolean installed;

    /** Creates a label-table bridge without a host loader (invalidation hooks inactive by default). */
    public RenderPassTraversalBridge() {
        this(null, null, false);
    }

    /**
     * Creates a render-pass bridge with an optional host class loader for canonical uniform keys
     * (invalidation hooks inactive by default for standalone tests).
     *
     * @param hostLoader admitted host class loader, or {@code null} when uniform-key caching is unneeded
     */
    public RenderPassTraversalBridge(final ClassLoader hostLoader) {
        this(hostLoader, null, false);
    }

    /**
     * Creates a render-pass bridge with an optional host class loader, externalized matrix getter,
     * and explicit scene-graph invalidation hook activation state.
     *
     * @param hostLoader admitted host class loader, or {@code null} when unavailable
     * @param matrixValuesMethod externalized {@code GMatrix44} float-array getter name, or {@code null}
     * @param invalidationHooksActive whether all scene-graph and draw-order invalidation hooks are mounted
     */
    public RenderPassTraversalBridge(
            final ClassLoader hostLoader, final String matrixValuesMethod, final boolean invalidationHooksActive) {
        this.uniformPairResolver = compileUniformPairResolver(hostLoader);
        this.runtimeCache = new RenderPassRuntimeCache(hostLoader, matrixValuesMethod, invalidationHooksActive);
        this.traversalLookupHandle = runtimeCache.tryFillFromCacheHandle();
        this.traversalStoreHandle = runtimeCache.storeSnapshotHandle();
        this.traversalEvictHandle = runtimeCache.evictHandle();
        this.invalidateEntityHandle = runtimeCache.invalidateEntityHandle();
        this.invalidateParentChangeHandle = runtimeCache.invalidateParentChangeHandle();
        this.invalidateDisposeHandle = runtimeCache.invalidateDisposeHandle();
        this.invalidateRendererChangedHandle = runtimeCache.invalidateRendererChangedHandle();
        this.rendererGuardBeginHandle = runtimeCache.beginNoOpRendererGuardHandle();
        this.rendererGuardEndHandle = runtimeCache.endNoOpRendererGuardHandle();
        this.stackAcquireHandle = runtimeCache.acquireTraversalStackHandle();
        this.stackReleaseHandle = runtimeCache.releaseTraversalStackHandle();
        this.sortPrepBeginHandle = runtimeCache.beginSortPrepCheckHandle();
        this.sortPrepFinishHandle = runtimeCache.finishSortPrepHandle();
        this.cacheStatsSupplier = runtimeCache::statsSnapshot;
    }

    /**
     * Returns the backing event-driven runtime cache for diagnostics and tests.
     *
     * @return backing {@link RenderPassRuntimeCache} instance
     */
    public RenderPassRuntimeCache runtimeCache() {
        return runtimeCache;
    }

    /**
     * Installs pre-built label tables, optional uniform-key resolver, and runtime cache slots into
     * {@link System#getProperties()}.
     */
    public synchronized void install() {
        if (installed) {
            return;
        }
        runtimeCache.refreshConfig();
        final Properties properties = HostSlotRegistry.backingProperties();
        previousPreLabels = HostSlotRegistry.put(properties, PRE_DRAW_LABELS_PROPERTY, PRE_DRAW_LABELS);
        previousPostLabels = HostSlotRegistry.put(properties, POST_DRAW_LABELS_PROPERTY, POST_DRAW_LABELS);
        if (uniformPairResolver != null) {
            previousPairResolver = HostSlotRegistry.put(properties, UNIFORM_PAIR_PROPERTY, uniformPairResolver);
        }
        previousTopologyEpoch = HostSlotRegistry.put(properties, TOPOLOGY_EPOCH_PROPERTY, runtimeCache.topologyEpoch());
        previousDrawOrderEpoch =
                HostSlotRegistry.put(properties, DRAW_ORDER_EPOCH_PROPERTY, runtimeCache.drawOrderEpoch());
        previousTraversalLookup = HostSlotRegistry.put(properties, TRAVERSAL_LOOKUP_PROPERTY, traversalLookupHandle);
        previousTraversalStore = HostSlotRegistry.put(properties, TRAVERSAL_STORE_PROPERTY, traversalStoreHandle);
        previousTraversalEvict = HostSlotRegistry.put(properties, TRAVERSAL_EVICT_PROPERTY, traversalEvictHandle);
        previousInvalidateEntity = HostSlotRegistry.put(properties, INVALIDATE_ENTITY_PROPERTY, invalidateEntityHandle);
        previousInvalidateParentChange =
                HostSlotRegistry.put(properties, INVALIDATE_PARENT_CHANGE_PROPERTY, invalidateParentChangeHandle);
        previousInvalidateDispose =
                HostSlotRegistry.put(properties, INVALIDATE_DISPOSE_PROPERTY, invalidateDisposeHandle);
        previousInvalidateRendererChanged =
                HostSlotRegistry.put(properties, INVALIDATE_RENDERER_CHANGED_PROPERTY, invalidateRendererChangedHandle);
        previousRendererGuardBegin =
                HostSlotRegistry.put(properties, RENDERER_GUARD_BEGIN_PROPERTY, rendererGuardBeginHandle);
        previousRendererGuardEnd =
                HostSlotRegistry.put(properties, RENDERER_GUARD_END_PROPERTY, rendererGuardEndHandle);
        previousSortKeyReuseActive =
                HostSlotRegistry.put(properties, SORT_KEY_REUSE_ACTIVE_PROPERTY, runtimeCache.sortKeyReuseActiveFlag());
        previousStackAcquire = HostSlotRegistry.put(properties, STACK_ACQUIRE_PROPERTY, stackAcquireHandle);
        previousStackRelease = HostSlotRegistry.put(properties, STACK_RELEASE_PROPERTY, stackReleaseHandle);
        previousSortPrepBegin = HostSlotRegistry.put(properties, SORT_PREP_BEGIN_PROPERTY, sortPrepBeginHandle);
        previousSortPrepFinish = HostSlotRegistry.put(properties, SORT_PREP_FINISH_PROPERTY, sortPrepFinishHandle);
        previousCacheStats = HostSlotRegistry.put(properties, RUNTIME_CACHE_STATS_PROPERTY, cacheStatsSupplier);
        installedProperties = properties;
        installed = true;
    }

    @Override
    public synchronized void close() {
        if (!installed) {
            return;
        }
        final Properties properties = installedProperties;
        if (properties != null) {
            restoreOrRemove(properties, PRE_DRAW_LABELS_PROPERTY, PRE_DRAW_LABELS, previousPreLabels);
            restoreOrRemove(properties, POST_DRAW_LABELS_PROPERTY, POST_DRAW_LABELS, previousPostLabels);
            if (uniformPairResolver != null) {
                restoreOrRemove(properties, UNIFORM_PAIR_PROPERTY, uniformPairResolver, previousPairResolver);
            }
            restoreOrRemove(properties, TOPOLOGY_EPOCH_PROPERTY, runtimeCache.topologyEpoch(), previousTopologyEpoch);
            restoreOrRemove(
                    properties, DRAW_ORDER_EPOCH_PROPERTY, runtimeCache.drawOrderEpoch(), previousDrawOrderEpoch);
            restoreOrRemove(properties, TRAVERSAL_LOOKUP_PROPERTY, traversalLookupHandle, previousTraversalLookup);
            restoreOrRemove(properties, TRAVERSAL_STORE_PROPERTY, traversalStoreHandle, previousTraversalStore);
            restoreOrRemove(properties, TRAVERSAL_EVICT_PROPERTY, traversalEvictHandle, previousTraversalEvict);
            restoreOrRemove(properties, INVALIDATE_ENTITY_PROPERTY, invalidateEntityHandle, previousInvalidateEntity);
            restoreOrRemove(
                    properties,
                    INVALIDATE_PARENT_CHANGE_PROPERTY,
                    invalidateParentChangeHandle,
                    previousInvalidateParentChange);
            restoreOrRemove(
                    properties, INVALIDATE_DISPOSE_PROPERTY, invalidateDisposeHandle, previousInvalidateDispose);
            restoreOrRemove(
                    properties,
                    INVALIDATE_RENDERER_CHANGED_PROPERTY,
                    invalidateRendererChangedHandle,
                    previousInvalidateRendererChanged);
            restoreOrRemove(
                    properties, RENDERER_GUARD_BEGIN_PROPERTY, rendererGuardBeginHandle, previousRendererGuardBegin);
            restoreOrRemove(properties, RENDERER_GUARD_END_PROPERTY, rendererGuardEndHandle, previousRendererGuardEnd);
            restoreOrRemove(
                    properties,
                    SORT_KEY_REUSE_ACTIVE_PROPERTY,
                    runtimeCache.sortKeyReuseActiveFlag(),
                    previousSortKeyReuseActive);
            restoreOrRemove(properties, STACK_ACQUIRE_PROPERTY, stackAcquireHandle, previousStackAcquire);
            restoreOrRemove(properties, STACK_RELEASE_PROPERTY, stackReleaseHandle, previousStackRelease);
            restoreOrRemove(properties, SORT_PREP_BEGIN_PROPERTY, sortPrepBeginHandle, previousSortPrepBegin);
            restoreOrRemove(properties, SORT_PREP_FINISH_PROPERTY, sortPrepFinishHandle, previousSortPrepFinish);
            restoreOrRemove(properties, RUNTIME_CACHE_STATS_PROPERTY, cacheStatsSupplier, previousCacheStats);
        }
        runtimeCache.clearCaches();
        installedProperties = null;
        previousPreLabels = null;
        previousPostLabels = null;
        previousPairResolver = null;
        previousTopologyEpoch = null;
        previousDrawOrderEpoch = null;
        previousTraversalLookup = null;
        previousTraversalStore = null;
        previousTraversalEvict = null;
        previousInvalidateEntity = null;
        previousInvalidateParentChange = null;
        previousInvalidateDispose = null;
        previousInvalidateRendererChanged = null;
        previousRendererGuardBegin = null;
        previousRendererGuardEnd = null;
        previousSortKeyReuseActive = null;
        previousStackAcquire = null;
        previousStackRelease = null;
        previousSortPrepBegin = null;
        previousSortPrepFinish = null;
        previousCacheStats = null;
        installed = false;
    }

    /**
     * Returns whether a canonical uniform-key resolver compiled against the host loader.
     *
     * @return true when {@link #UNIFORM_PAIR_PROPERTY} publishes a compiled resolver
     */
    synchronized boolean hasUniformPairResolver() {
        return uniformPairResolver != null;
    }

    /**
     * Returns whether the pre-draw and post-draw label tables are currently published.
     *
     * @return true when installed and not yet closed
     */
    public synchronized boolean active() {
        return installed;
    }

    /**
     * Returns the cached pre-draw label for {@code index}, or formats it when outside the table.
     *
     * @param index draw call index
     * @return exact {@code "pre draw[<index>]"} label
     */
    public static String preDrawLabel(final int index) {
        return (index >= 0 && index < PRE_DRAW_LABELS.length)
                ? PRE_DRAW_LABELS[index]
                : PRE_DRAW_PREFIX + index + LABEL_SUFFIX;
    }

    /**
     * Returns the cached post-draw label for {@code index}, or formats it when outside the table.
     *
     * @param index draw call index
     * @return exact {@code "post draw[<index>]"} label
     */
    public static String postDrawLabel(final int index) {
        return (index >= 0 && index < POST_DRAW_LABELS.length)
                ? POST_DRAW_LABELS[index]
                : POST_DRAW_PREFIX + index + LABEL_SUFFIX;
    }

    private static String[] buildLabels(final String prefix) {
        final String[] labels = new String[LABEL_CACHE_SIZE];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = prefix + i + LABEL_SUFFIX;
        }
        return labels;
    }

    private static void restoreOrRemove(
            final Properties properties, final String key, final Object expectedValue, final Object previousValue) {
        final Object current = properties.get(key);
        if (current != expectedValue) {
            return;
        }
        if (previousValue == null) {
            HostSlotRegistry.remove(properties, key);
        } else {
            HostSlotRegistry.put(properties, key, Objects.requireNonNull(previousValue));
        }
    }

    // Generated bytecode resolver explicitly implements BiFunction<Object, Object, Object>.
    @SuppressWarnings("unchecked")
    private static BiFunction<Object, Object, Object> compileUniformPairResolver(final ClassLoader hostLoader) {
        if (hostLoader == null) {
            return null;
        }
        try {
            final Class<?> pairClass = HostClassCache.load(hostLoader, PAIR_DOT, false);
            if (!Modifier.isPublic(pairClass.getModifiers())) {
                return null;
            }
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(pairClass, Object.class, Object.class);
            final Method getFirst = HostHandleBinder.publicMethod(pairClass, PAIR_GET_FIRST);
            final Method getSecond = HostHandleBinder.publicMethod(pairClass, PAIR_GET_SECOND);
            if (!Modifier.isPublic(ctor.getModifiers())
                    || !Modifier.isPublic(getFirst.getModifiers())
                    || !Modifier.isPublic(getSecond.getModifiers())
                    || getFirst.getReturnType() != Object.class
                    || getSecond.getReturnType() != Object.class) {
                return null;
            }
            final String internalName = HostAccessorFactory.hiddenClassName(pairClass, "RenderPassUniformPairResolver");
            return HostAccessorFactory.defineHiddenInstance(
                    pairClass, buildAccessorClass(hostLoader, internalName), BiFunction.class);
        } catch (final Throwable unsupported) {
            FatalErrors.rethrowIfFatal(unsupported);
            return null;
        }
    }

    private static byte[] buildAccessorClass(final ClassLoader loader, final String internalName) {
        final ClassWriter writer = HostClassWriters.newFrameWriter(loader);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                internalName,
                null,
                OBJECT_OWNER,
                new String[] {BI_FUNCTION_OWNER});
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, FIELD_BASE_COLOR, PAIR_DESC, null, null)
                .visitEnd();
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, FIELD_MULTIPLY_COLOR, PAIR_DESC, null, null)
                .visitEnd();
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, FIELD_SCREEN_COLOR, PAIR_DESC, null, null)
                .visitEnd();
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, FIELD_CACHE, ATOMIC_REF_ARRAY_DESC, null, null)
                .visitEnd();

        emitInitMethod(writer, internalName);
        emitApplyMethod(writer, internalName);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void emitInitMethod(final ClassWriter writer, final String internalName) {
        final MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, CONSTRUCTOR_NAME, VOID_DESC, null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT_OWNER, CONSTRUCTOR_NAME, VOID_DESC, false);

        emitStoreConstantNullKeyPair(init, internalName, BASE_COLOR_UNIFORM, FIELD_BASE_COLOR);
        emitStoreConstantNullKeyPair(init, internalName, MULTIPLY_COLOR_UNIFORM, FIELD_MULTIPLY_COLOR);
        emitStoreConstantNullKeyPair(init, internalName, SCREEN_COLOR_UNIFORM, FIELD_SCREEN_COLOR);

        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitTypeInsn(Opcodes.NEW, ATOMIC_REF_ARRAY_OWNER);
        init.visitInsn(Opcodes.DUP);
        init.visitIntInsn(Opcodes.SIPUSH, UNIFORM_PAIR_CACHE_SIZE);
        init.visitMethodInsn(
                Opcodes.INVOKESPECIAL, ATOMIC_REF_ARRAY_OWNER, CONSTRUCTOR_NAME, ATOMIC_REF_ARRAY_INIT_DESC, false);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, FIELD_CACHE, ATOMIC_REF_ARRAY_DESC);

        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    private static void emitStoreConstantNullKeyPair(
            final MethodVisitor init, final String internalName, final String uniformName, final String fieldName) {
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitTypeInsn(Opcodes.NEW, PAIR_OWNER);
        init.visitInsn(Opcodes.DUP);
        init.visitLdcInsn(uniformName);
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, PAIR_OWNER, CONSTRUCTOR_NAME, PAIR_INIT_DESC, false);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, fieldName, PAIR_DESC);
    }

    private static void emitApplyMethod(final ClassWriter writer, final String internalName) {
        final MethodVisitor mv =
                writer.visitMethod(Opcodes.ACC_PUBLIC, BI_FUNCTION_APPLY, BI_FUNCTION_APPLY_DESC, null, null);
        mv.visitCode();

        final Label generalLookup = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitJumpInsn(Opcodes.IFNONNULL, generalLookup);

        emitNullIdFastMatch(mv, internalName, BASE_COLOR_UNIFORM, FIELD_BASE_COLOR);
        emitNullIdFastMatch(mv, internalName, MULTIPLY_COLOR_UNIFORM, FIELD_MULTIPLY_COLOR);
        emitNullIdFastMatch(mv, internalName, SCREEN_COLOR_UNIFORM, FIELD_SCREEN_COLOR);

        mv.visitLabel(generalLookup);
        emitHashComponent(mv, 1);
        mv.visitIntInsn(Opcodes.BIPUSH, HASH_MULTIPLIER);
        mv.visitInsn(Opcodes.IMUL);
        emitHashComponent(mv, 2);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.DUP);
        mv.visitIntInsn(Opcodes.BIPUSH, HASH_SHIFT);
        mv.visitInsn(Opcodes.IUSHR);
        mv.visitInsn(Opcodes.IXOR);
        mv.visitIntInsn(Opcodes.SIPUSH, UNIFORM_PAIR_CACHE_MASK);
        mv.visitInsn(Opcodes.IAND);
        mv.visitVarInsn(Opcodes.ISTORE, 3);

        final Label cacheMiss = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, FIELD_CACHE, ATOMIC_REF_ARRAY_DESC);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, ATOMIC_REF_ARRAY_OWNER, ATOMIC_REF_ARRAY_GET, ATOMIC_REF_ARRAY_GET_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitJumpInsn(Opcodes.IFNULL, cacheMiss);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitTypeInsn(Opcodes.CHECKCAST, PAIR_OWNER);
        mv.visitVarInsn(Opcodes.ASTORE, 5);

        emitPairComponentEquals(mv, PAIR_GET_FIRST, 1, cacheMiss);
        emitPairComponentEquals(mv, PAIR_GET_SECOND, 2, cacheMiss);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitInsn(Opcodes.ARETURN);

        mv.visitLabel(cacheMiss);
        mv.visitTypeInsn(Opcodes.NEW, PAIR_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, PAIR_OWNER, CONSTRUCTOR_NAME, PAIR_INIT_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, 6);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, FIELD_CACHE, ATOMIC_REF_ARRAY_DESC);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 6);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                ATOMIC_REF_ARRAY_OWNER,
                ATOMIC_REF_ARRAY_LAZY_SET,
                ATOMIC_REF_ARRAY_LAZY_SET_DESC,
                false);
        mv.visitVarInsn(Opcodes.ALOAD, 6);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitNullIdFastMatch(
            final MethodVisitor mv, final String internalName, final String literal, final String fieldName) {
        final Label next = new Label();
        mv.visitLdcInsn(literal);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, STRING_OWNER, STRING_EQUALS, STRING_EQUALS_DESC, false);
        mv.visitJumpInsn(Opcodes.IFEQ, next);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, PAIR_DESC);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitLabel(next);
    }

    private static void emitHashComponent(final MethodVisitor mv, final int localIndex) {
        final Label isNull = new Label();
        final Label done = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, localIndex);
        mv.visitJumpInsn(Opcodes.IFNULL, isNull);
        mv.visitVarInsn(Opcodes.ALOAD, localIndex);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, OBJECT_OWNER, HASH_CODE_METHOD, HASH_CODE_DESC, false);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(isNull);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitLabel(done);
    }

    private static void emitPairComponentEquals(
            final MethodVisitor mv, final String getter, final int keyLocal, final Label miss) {
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PAIR_OWNER, getter, VOID_OBJECT_DESC, false);
        mv.visitVarInsn(Opcodes.ALOAD, keyLocal);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, OBJECTS_OWNER, OBJECTS_EQUALS, OBJECTS_EQUALS_DESC, false);
        mv.visitJumpInsn(Opcodes.IFEQ, miss);
    }
}
