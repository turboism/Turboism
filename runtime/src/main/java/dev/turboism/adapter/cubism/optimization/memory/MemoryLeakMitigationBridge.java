package dev.turboism.adapter.cubism.optimization.memory;

import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Coordinates Parts palette lifecycle/reuse, GL buffer/texture deletion and reuse, bounded undo
 * history, and document/inspector/listener cleanup across Cubism 5.0.00 through 5.3.05.
 *
 * <p>All host bytecode reaches this bridge through {@link System#getProperties()} functional-interface
 * slots so woven host classes never link directly against Turboism types.</p>
 */
public final class MemoryLeakMitigationBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = MemoryLeakMitigationTarget.ENABLE_PROPERTY;

    /** Debug opt-in allowing released {@code CImageResource} users to be retained for diagnostics. */
    public static final String RETAIN_DEBUG_IMAGE_USERS_PROPERTY = "turboism.debug.retainImageUsers";

    /** Property key for {@code BiConsumer<Object, Object>} invoked before replacing Parts {@code CTreeTable}. */
    public static final String ON_BEFORE_SET_TREE_SLOT = "turboism.memory-leak.before-set-tree";

    /** Property key for {@code Predicate<Object[]>} invoked on Parts palette update to attempt reuse. */
    public static final String TRY_REUSE_PARTS_SLOT = "turboism.memory-leak.try-reuse-parts";

    /** Property key for {@code Consumer<Object>} invoked when the Parts panel closes. */
    public static final String ON_PARTS_CLOSE_SLOT = "turboism.memory-leak.parts-close";

    /** Property key for {@code BiConsumer<Object, Object>} invoked before replacing Deformer {@code CTreeTable}. */
    public static final String ON_BEFORE_SET_DEFORMER_TREE_SLOT = "turboism.memory-leak.before-set-deformer-tree";

    /** Property key for {@code Predicate<Object[]>} invoked on Deformer palette update to attempt reuse. */
    public static final String TRY_REUSE_DEFORMER_SLOT = "turboism.memory-leak.try-reuse-deformer";

    /** Property key for {@code Consumer<Object>} invoked when the Deformer panel closes. */
    public static final String ON_DEFORMER_CLOSE_SLOT = "turboism.memory-leak.deformer-close";

    /** Property key for {@code Consumer<Object>} draining deferred GL deletes on active GL2ES2. */
    public static final String DRAIN_GL_SLOT = "turboism.memory-leak.drain-gl";

    /** Property key for {@code BiPredicate<Object, Object>} handling same-GL VBO reuse or cross-context gen. */
    public static final String PREPARE_VBO_SLOT = "turboism.memory-leak.prepare-vbo";

    /** Property key for {@code Consumer<Object>} invoked when {@code GEntity.dispose()} runs. */
    public static final String DISPOSE_ENTITY_SLOT = "turboism.memory-leak.dispose-entity";

    /** Property key for {@code Consumer<Object>} invoked on {@code EditableMeshSelectionEntity.reset()}. */
    public static final String RESET_SELECTION_ENTITY_SLOT = "turboism.memory-leak.reset-selection-entity";

    /** Property key for {@code Consumer<Object>} invoked on {@code CEViewContext_MeshEditor.deactivateView()}. */
    public static final String MESH_EDITOR_DEACTIVATE_SLOT = "turboism.memory-leak.mesh-editor-deactivate";

    /** Property key for {@code Consumer<Object>} invoked on {@code CModelingEditMode_MeshEditor.endMode()}. */
    public static final String MESH_EDITOR_END_SLOT = "turboism.memory-leak.mesh-editor-end";

    /** Property key for {@code BiConsumer<Object, Object>} observing {@code GTexture2D.setup_exe}. */
    public static final String OBSERVE_TEXTURE_SLOT = "turboism.memory-leak.observe-texture";

    /** Property key for {@code Consumer<Object>} clearing tracked GL names on {@code releaseGLResource_for41}. */
    public static final String CLEAR_TEXTURE_TRACKING_SLOT = "turboism.memory-leak.clear-texture-tracking";

    /** Property key for {@code Consumer<Object>} disposing {@code GTexture} / {@code GTexture2D}. */
    public static final String DISPOSE_TEXTURE_SLOT = "turboism.memory-leak.dispose-texture";

    /** Property key for {@code Consumer<Object>} draining deletes and pruning dead contexts on GLAutoDrawable dispose. */
    public static final String DISPOSE_GL_CONTEXT_SLOT = "turboism.memory-leak.dispose-gl-context";

    /** Property key for {@code Consumer<Object>} cleaning callbacks/image after {@code glWrapper.a.c()}. */
    public static final String GL_WRAPPER_DESTROY_SLOT = "turboism.memory-leak.gl-wrapper-destroy";

    /** Property key for {@code Consumer<Object>} enforcing {@code CUndoManager.limit}. */
    public static final String UNDO_CLEANUP_SLOT = "turboism.memory-leak.undo-cleanup";

    /** Property key for {@code Consumer<Object>} invoked after {@code CModelingDocument.closeFile} succeeds. */
    public static final String MODEL_DOC_CLOSE_SLOT = "turboism.memory-leak.model-doc-close";

    /** Property key for {@code Consumer<Object>} invoked when {@code CSceneDocument.closeDocument} completes. */
    public static final String SCENE_DOC_CLOSE_SLOT = "turboism.memory-leak.scene-doc-close";

    /** Property key for {@code Predicate<Object>} gating {@code releasedRetainUserData_forDebug.add}. */
    public static final String RETAIN_DEBUG_IMAGE_USER_SLOT = "turboism.memory-leak.retain-debug-image-user";

    /** Property key for {@code Consumer<Object>} clearing retained inspector objects on empty selection. */
    public static final String INSPECTOR_CLEAR_SLOT = "turboism.memory-leak.inspector-clear";

    /** Property key for {@code Consumer<Object>} pruning listeners after {@code CEViewContext.closeView()}. */
    public static final String VIEW_CLOSE_SLOT = "turboism.memory-leak.view-close";

    /** Property key for {@code Consumer<Object>} guarding {@code ParameterGroupRowWidget.renameFolder()} listeners. */
    public static final String PARAM_RENAME_SLOT = "turboism.memory-leak.param-rename";

    /** Property key for {@code Runnable} marking entry into deferred parameter-refresh callback. */
    public static final String PARAM_REFRESH_ENTER_SLOT = "turboism.memory-leak.param-refresh-enter";

    /** Property key for {@code Runnable} marking exit from deferred parameter-refresh callback. */
    public static final String PARAM_REFRESH_EXIT_SLOT = "turboism.memory-leak.param-refresh-exit";

    /** Property key for {@code Consumer<Object>} bumping the palette model epoch on structural/attribute mutation. */
    public static final String MODEL_EPOCH_BUMP_SLOT = "turboism.memory-leak.model-epoch-bump";

    /** Property key for {@code Consumer<Object>} capturing pre-interpolation draw order before zeroing. */
    public static final String DRAW_ORDER_ZERO_SLOT = "turboism.memory-leak.draw-order-zero";

    /** Property key for {@code BiConsumer<Object, Object>} observing draw-order updates and bumping epoch on real change. */
    public static final String DRAW_ORDER_SET_SLOT = "turboism.memory-leak.draw-order-set";

    /** Diagnostic statistics property slot. */
    public static final String STATS_PROPERTY = "turboism.memory-leak.stats";

    private static final int REUSE_PARTS_ARG_COUNT = 3;
    private static final int REUSE_DEFORMER_ARG_COUNT = 2;
    private static final int ARG_PANEL = 0;
    private static final int ARG_SKIP_SEL = 1;
    private static final int ARG_EXPAND_SEL = 2;

    private static final String GRAPHICS_CTX_CLASS = OptimizationPersistenceHostNames.GRAPHICS_CTX_CLASS;
    private static final String INSTALLED_TWICE_MESSAGE = "memory leak mitigation bridge already installed";
    private static final String SLOTS_OCCUPIED_MESSAGE = "memory leak mitigation bridge slots occupied";

    private final AtomicBoolean active = new AtomicBoolean(false);

    private final GlDeleteQueue glDeleteQueue;
    private final PartsPaletteHelper partsPaletteHelper;
    private final DeformerPaletteHelper deformerPaletteHelper;
    private final LifecycleCleanupHelper lifecycleHelper;
    private final MethodHandle graphicsCtxGetGl3;
    private final MethodHandle modelDocGetViewContexts;
    private final MethodHandle editModeGetDoc;
    private final Class<?> meshEditorViewClass;
    private final Class<?> drawableFormClass;
    private final MethodHandle drawableFormGetDrawOrder;
    private final Class<?> partFormClass;
    private final MethodHandle partFormGetDrawOrder;
    private final ThreadLocal<DrawOrderChangeTracker> drawOrderTrackers =
            ThreadLocal.withInitial(DrawOrderChangeTracker::new);
    private final boolean retainDebugImageUsers = Boolean.getBoolean(RETAIN_DEBUG_IMAGE_USERS_PROPERTY);

    private Properties installedProperties;

    private final LongAdder partsTreesDetached = new LongAdder();
    private final LongAdder partsTreesReused = new LongAdder();
    private final LongAdder partsEpochFastHits = new LongAdder();
    private final LongAdder partsFingerprintFallbacks = new LongAdder();
    private final LongAdder deformerTreesDetached = new LongAdder();
    private final LongAdder deformerTreesReused = new LongAdder();
    private final LongAdder deformerEpochFastHits = new LongAdder();
    private final LongAdder deformerFingerprintFallbacks = new LongAdder();
    private final LongAdder modelEpochBumps = new LongAdder();
    private final LongAdder vbosReused = new LongAdder();
    private final LongAdder vbosQueued = new LongAdder();
    private final LongAdder vbosDeleted = new LongAdder();
    private final LongAdder texturesQueued = new LongAdder();
    private final LongAdder glContextsPruned = new LongAdder();
    private final LongAdder undoEntriesEvicted = new LongAdder();
    private final LongAdder undoManagersCleared = new LongAdder();
    private final LongAdder inspectorClears = new LongAdder();
    private final LongAdder staticHoldersCleared = new LongAdder();
    private final LongAdder renameListenersCleaned = new LongAdder();

    // Slot callback references (identity-kept for symmetric removal)
    private final BiConsumer<Object, Object> onBeforeSetTreeSlot = this::onBeforeSetTree;
    private final Predicate<Object[]> tryReusePartsSlot = this::tryReuseParts;
    private final Consumer<Object> onPartsCloseSlot = this::onPartsClose;
    private final BiConsumer<Object, Object> onBeforeSetDeformerTreeSlot = this::onBeforeSetDeformerTree;
    private final Predicate<Object[]> tryReuseDeformerSlot = this::tryReuseDeformer;
    private final Consumer<Object> onDeformerCloseSlot = this::onDeformerClose;
    private final Consumer<Object> drainGlSlot = this::drainGl;
    private final BiPredicate<Object, Object> prepareVboSlot = this::prepareVbo;
    private final Consumer<Object> disposeEntitySlot = this::disposeEntity;
    private final Consumer<Object> resetSelectionEntitySlot = this::resetSelectionEntity;
    private final Consumer<Object> meshEditorDeactivateSlot = this::meshEditorDeactivate;
    private final Consumer<Object> meshEditorEndSlot = this::meshEditorEnd;
    private final BiConsumer<Object, Object> observeTextureSlot = this::observeTexture;
    private final Consumer<Object> clearTextureTrackingSlot = this::clearTextureTracking;
    private final Consumer<Object> disposeTextureSlot = this::disposeTexture;
    private final Consumer<Object> disposeGlContextSlot = this::disposeGlContext;
    private final Consumer<Object> glWrapperDestroySlot = this::glWrapperDestroy;
    private final Consumer<Object> undoCleanupSlot = this::undoCleanup;
    private final Consumer<Object> modelDocCloseSlot = this::modelDocClose;
    private final Consumer<Object> sceneDocCloseSlot = this::sceneDocClose;
    private final Predicate<Object> retainDebugImageUserSlot = ignored -> retainDebugImageUsers;
    private final Consumer<Object> inspectorClearSlot = this::inspectorClear;
    private final Consumer<Object> viewCloseSlot = this::viewClose;
    private final Consumer<Object> paramRenameSlot = this::paramRename;
    private final Runnable paramRefreshEnterSlot = this::paramRefreshEnter;
    private final Runnable paramRefreshExitSlot = this::paramRefreshExit;
    private final Consumer<Object> modelEpochBumpSlot = this::modelEpochBump;
    private final Consumer<Object> drawOrderZeroSlot = this::drawOrderZero;
    private final BiConsumer<Object, Object> drawOrderSetSlot = this::drawOrderSet;
    private final Supplier<Map<String, Long>> statsSlot = this::snapshot;

    /**
     * Resolves all reviewed host handles across the supplied artifact contract.
     *
     * @param loader admitted host class loader
     * @param target reviewed version target contract
     * @throws ReflectiveOperationException when any required host member is absent
     */
    public MemoryLeakMitigationBridge(final ClassLoader loader, final MemoryLeakMitigationTarget target)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(target, "target");

        glDeleteQueue = new GlDeleteQueue(loader, target, new GlDeleteQueue.StatsRecorder() {
            @Override
            public void onVboReused() {
                vbosReused.increment();
            }

            @Override
            public void onVboQueued() {
                vbosQueued.increment();
            }

            @Override
            public void onVboDeleted(final int count) {
                vbosDeleted.add(count);
            }

            @Override
            public void onTextureQueued() {
                texturesQueued.increment();
            }

            @Override
            public void onContextPruned() {
                glContextsPruned.increment();
            }
        });

        final TreeTableSupport.Detacher treeTableDetacher = new TreeTableSupport.Detacher(loader, target);
        partsPaletteHelper =
                new PartsPaletteHelper(loader, target, treeTableDetacher, new PartsPaletteHelper.Listener() {
                    @Override
                    public void onTreeDetached() {
                        partsTreesDetached.increment();
                    }

                    @Override
                    public void onTreeReused() {
                        partsTreesReused.increment();
                    }

                    @Override
                    public void onEpochFastHit() {
                        partsEpochFastHits.increment();
                    }

                    @Override
                    public void onFingerprintFallback() {
                        partsFingerprintFallbacks.increment();
                    }
                });
        deformerPaletteHelper =
                new DeformerPaletteHelper(loader, target, treeTableDetacher, new DeformerPaletteHelper.Listener() {
                    @Override
                    public void onDeformerTreeDetached() {
                        deformerTreesDetached.increment();
                    }

                    @Override
                    public void onDeformerTreeReused() {
                        deformerTreesReused.increment();
                    }

                    @Override
                    public void onDeformerEpochFastHit() {
                        deformerEpochFastHits.increment();
                    }

                    @Override
                    public void onDeformerFingerprintFallback() {
                        deformerFingerprintFallbacks.increment();
                    }
                });

        lifecycleHelper = new LifecycleCleanupHelper(loader, target, new LifecycleCleanupHelper.Listener() {
            @Override
            public void onUndoEvicted(final int count) {
                undoEntriesEvicted.add(count);
            }

            @Override
            public void onUndoManagersCleared(final int count) {
                undoManagersCleared.add(count);
            }

            @Override
            public void onInspectorCleared() {
                inspectorClears.increment();
            }

            @Override
            public void onStaticHolderCleared() {
                staticHoldersCleared.increment();
            }

            @Override
            public void onRenameListenerCleaned() {
                renameListenersCleaned.increment();
            }
        });

        final Class<?> graphicsCtxClass = HostHandles.load(loader, GRAPHICS_CTX_CLASS);
        graphicsCtxGetGl3 = HostHandles.virtual(
                graphicsCtxClass,
                OptimizationPersistenceHostNames.GRAPHICS_CTX_GET_GL3,
                "()Lcom/jogamp/opengl/GL3;",
                MethodType.methodType(Object.class, Object.class));
        final Class<?> modelDocClass = HostHandles.load(loader, MemoryLeakMitigationTarget.MODELING_DOC_OWNER);
        modelDocGetViewContexts = HostHandles.virtual(
                modelDocClass,
                "getViewContexts",
                "()Lcom/live2d/type/CArrayList;",
                MethodType.methodType(Object.class, Object.class));
        final Class<?> meshEditModeClass = HostHandles.load(loader, MemoryLeakMitigationTarget.MESH_EDITOR_EM_OWNER);
        editModeGetDoc = HostHandles.virtual(
                meshEditModeClass,
                "getDoc",
                "()L" + MemoryLeakMitigationTarget.MODELING_DOC_OWNER + ";",
                MethodType.methodType(Object.class, Object.class));
        meshEditorViewClass = HostHandles.load(loader, MemoryLeakMitigationTarget.MESH_EDITOR_VC_OWNER);
        drawableFormClass = HostHandles.load(loader, MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER);
        drawableFormGetDrawOrder = HostHandles.virtual(
                drawableFormClass,
                MemoryLeakMitigationTarget.GET_DRAW_ORDER_METHOD,
                MemoryLeakMitigationTarget.INT_GETTER_DESCRIPTOR,
                MethodType.methodType(int.class, Object.class));
        partFormClass = HostHandles.load(loader, MemoryLeakMitigationTarget.PART_FORM_OWNER);
        partFormGetDrawOrder = HostHandles.virtual(
                partFormClass,
                MemoryLeakMitigationTarget.GET_DRAW_ORDER_METHOD,
                MemoryLeakMitigationTarget.INT_GETTER_DESCRIPTOR,
                MethodType.methodType(int.class, Object.class));
    }

    /** Publishes all mitigation callback slots into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(INSTALLED_TWICE_MESSAGE);
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            final List<String> keys = List.of(
                    ON_BEFORE_SET_TREE_SLOT,
                    TRY_REUSE_PARTS_SLOT,
                    ON_PARTS_CLOSE_SLOT,
                    ON_BEFORE_SET_DEFORMER_TREE_SLOT,
                    TRY_REUSE_DEFORMER_SLOT,
                    ON_DEFORMER_CLOSE_SLOT,
                    DRAIN_GL_SLOT,
                    PREPARE_VBO_SLOT,
                    DISPOSE_ENTITY_SLOT,
                    RESET_SELECTION_ENTITY_SLOT,
                    MESH_EDITOR_DEACTIVATE_SLOT,
                    MESH_EDITOR_END_SLOT,
                    OBSERVE_TEXTURE_SLOT,
                    CLEAR_TEXTURE_TRACKING_SLOT,
                    DISPOSE_TEXTURE_SLOT,
                    DISPOSE_GL_CONTEXT_SLOT,
                    GL_WRAPPER_DESTROY_SLOT,
                    UNDO_CLEANUP_SLOT,
                    MODEL_DOC_CLOSE_SLOT,
                    SCENE_DOC_CLOSE_SLOT,
                    RETAIN_DEBUG_IMAGE_USER_SLOT,
                    INSPECTOR_CLEAR_SLOT,
                    VIEW_CLOSE_SLOT,
                    PARAM_RENAME_SLOT,
                    PARAM_REFRESH_ENTER_SLOT,
                    PARAM_REFRESH_EXIT_SLOT,
                    MODEL_EPOCH_BUMP_SLOT,
                    DRAW_ORDER_ZERO_SLOT,
                    DRAW_ORDER_SET_SLOT,
                    STATS_PROPERTY);
            for (final String key : keys) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException(SLOTS_OCCUPIED_MESSAGE + ": " + key);
                }
            }
            HostSlotRegistry.put(properties, ON_BEFORE_SET_TREE_SLOT, onBeforeSetTreeSlot);
            HostSlotRegistry.put(properties, TRY_REUSE_PARTS_SLOT, tryReusePartsSlot);
            HostSlotRegistry.put(properties, ON_PARTS_CLOSE_SLOT, onPartsCloseSlot);
            HostSlotRegistry.put(properties, ON_BEFORE_SET_DEFORMER_TREE_SLOT, onBeforeSetDeformerTreeSlot);
            HostSlotRegistry.put(properties, TRY_REUSE_DEFORMER_SLOT, tryReuseDeformerSlot);
            HostSlotRegistry.put(properties, ON_DEFORMER_CLOSE_SLOT, onDeformerCloseSlot);
            HostSlotRegistry.put(properties, DRAIN_GL_SLOT, drainGlSlot);
            HostSlotRegistry.put(properties, PREPARE_VBO_SLOT, prepareVboSlot);
            HostSlotRegistry.put(properties, DISPOSE_ENTITY_SLOT, disposeEntitySlot);
            HostSlotRegistry.put(properties, RESET_SELECTION_ENTITY_SLOT, resetSelectionEntitySlot);
            HostSlotRegistry.put(properties, MESH_EDITOR_DEACTIVATE_SLOT, meshEditorDeactivateSlot);
            HostSlotRegistry.put(properties, MESH_EDITOR_END_SLOT, meshEditorEndSlot);
            HostSlotRegistry.put(properties, OBSERVE_TEXTURE_SLOT, observeTextureSlot);
            HostSlotRegistry.put(properties, CLEAR_TEXTURE_TRACKING_SLOT, clearTextureTrackingSlot);
            HostSlotRegistry.put(properties, DISPOSE_TEXTURE_SLOT, disposeTextureSlot);
            HostSlotRegistry.put(properties, DISPOSE_GL_CONTEXT_SLOT, disposeGlContextSlot);
            HostSlotRegistry.put(properties, GL_WRAPPER_DESTROY_SLOT, glWrapperDestroySlot);
            HostSlotRegistry.put(properties, UNDO_CLEANUP_SLOT, undoCleanupSlot);
            HostSlotRegistry.put(properties, MODEL_DOC_CLOSE_SLOT, modelDocCloseSlot);
            HostSlotRegistry.put(properties, SCENE_DOC_CLOSE_SLOT, sceneDocCloseSlot);
            HostSlotRegistry.put(properties, RETAIN_DEBUG_IMAGE_USER_SLOT, retainDebugImageUserSlot);
            HostSlotRegistry.put(properties, INSPECTOR_CLEAR_SLOT, inspectorClearSlot);
            HostSlotRegistry.put(properties, VIEW_CLOSE_SLOT, viewCloseSlot);
            HostSlotRegistry.put(properties, PARAM_RENAME_SLOT, paramRenameSlot);
            HostSlotRegistry.put(properties, PARAM_REFRESH_ENTER_SLOT, paramRefreshEnterSlot);
            HostSlotRegistry.put(properties, PARAM_REFRESH_EXIT_SLOT, paramRefreshExitSlot);
            HostSlotRegistry.put(properties, MODEL_EPOCH_BUMP_SLOT, modelEpochBumpSlot);
            HostSlotRegistry.put(properties, DRAW_ORDER_ZERO_SLOT, drawOrderZeroSlot);
            HostSlotRegistry.put(properties, DRAW_ORDER_SET_SLOT, drawOrderSetSlot);
            HostSlotRegistry.put(properties, STATS_PROPERTY, statsSlot);
            installedProperties = properties;
            active.set(true);
        }
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) {
            return;
        }
        glDeleteQueue.close();
        lifecycleHelper.close();
        drawOrderTrackers.remove();
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, ON_BEFORE_SET_TREE_SLOT, onBeforeSetTreeSlot);
                HostSlotRegistry.remove(properties, TRY_REUSE_PARTS_SLOT, tryReusePartsSlot);
                HostSlotRegistry.remove(properties, ON_PARTS_CLOSE_SLOT, onPartsCloseSlot);
                HostSlotRegistry.remove(properties, ON_BEFORE_SET_DEFORMER_TREE_SLOT, onBeforeSetDeformerTreeSlot);
                HostSlotRegistry.remove(properties, TRY_REUSE_DEFORMER_SLOT, tryReuseDeformerSlot);
                HostSlotRegistry.remove(properties, ON_DEFORMER_CLOSE_SLOT, onDeformerCloseSlot);
                HostSlotRegistry.remove(properties, DRAIN_GL_SLOT, drainGlSlot);
                HostSlotRegistry.remove(properties, PREPARE_VBO_SLOT, prepareVboSlot);
                HostSlotRegistry.remove(properties, DISPOSE_ENTITY_SLOT, disposeEntitySlot);
                HostSlotRegistry.remove(properties, RESET_SELECTION_ENTITY_SLOT, resetSelectionEntitySlot);
                HostSlotRegistry.remove(properties, MESH_EDITOR_DEACTIVATE_SLOT, meshEditorDeactivateSlot);
                HostSlotRegistry.remove(properties, MESH_EDITOR_END_SLOT, meshEditorEndSlot);
                HostSlotRegistry.remove(properties, OBSERVE_TEXTURE_SLOT, observeTextureSlot);
                HostSlotRegistry.remove(properties, CLEAR_TEXTURE_TRACKING_SLOT, clearTextureTrackingSlot);
                HostSlotRegistry.remove(properties, DISPOSE_TEXTURE_SLOT, disposeTextureSlot);
                HostSlotRegistry.remove(properties, DISPOSE_GL_CONTEXT_SLOT, disposeGlContextSlot);
                HostSlotRegistry.remove(properties, GL_WRAPPER_DESTROY_SLOT, glWrapperDestroySlot);
                HostSlotRegistry.remove(properties, UNDO_CLEANUP_SLOT, undoCleanupSlot);
                HostSlotRegistry.remove(properties, MODEL_DOC_CLOSE_SLOT, modelDocCloseSlot);
                HostSlotRegistry.remove(properties, SCENE_DOC_CLOSE_SLOT, sceneDocCloseSlot);
                HostSlotRegistry.remove(properties, RETAIN_DEBUG_IMAGE_USER_SLOT, retainDebugImageUserSlot);
                HostSlotRegistry.remove(properties, INSPECTOR_CLEAR_SLOT, inspectorClearSlot);
                HostSlotRegistry.remove(properties, VIEW_CLOSE_SLOT, viewCloseSlot);
                HostSlotRegistry.remove(properties, PARAM_RENAME_SLOT, paramRenameSlot);
                HostSlotRegistry.remove(properties, PARAM_REFRESH_ENTER_SLOT, paramRefreshEnterSlot);
                HostSlotRegistry.remove(properties, PARAM_REFRESH_EXIT_SLOT, paramRefreshExitSlot);
                HostSlotRegistry.remove(properties, MODEL_EPOCH_BUMP_SLOT, modelEpochBumpSlot);
                HostSlotRegistry.remove(properties, DRAW_ORDER_ZERO_SLOT, drawOrderZeroSlot);
                HostSlotRegistry.remove(properties, DRAW_ORDER_SET_SLOT, drawOrderSetSlot);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statsSlot);
            }
        }
    }

    /** Returns an immutable snapshot of memory and GL mitigation diagnostic counters. */
    public Map<String, Long> snapshot() {
        return Map.ofEntries(
                Map.entry("partsTreesDetached", partsTreesDetached.sum()),
                Map.entry("partsTreesReused", partsTreesReused.sum()),
                Map.entry("partsEpochFastHits", partsEpochFastHits.sum()),
                Map.entry("partsFingerprintFallbacks", partsFingerprintFallbacks.sum()),
                Map.entry("deformerTreesDetached", deformerTreesDetached.sum()),
                Map.entry("deformerTreesReused", deformerTreesReused.sum()),
                Map.entry("deformerEpochFastHits", deformerEpochFastHits.sum()),
                Map.entry("deformerFingerprintFallbacks", deformerFingerprintFallbacks.sum()),
                Map.entry("modelEpochBumps", modelEpochBumps.sum()),
                Map.entry("vbosReused", vbosReused.sum()),
                Map.entry("vbosQueued", vbosQueued.sum()),
                Map.entry("vbosDeleted", vbosDeleted.sum()),
                Map.entry("texturesQueued", texturesQueued.sum()),
                Map.entry("glContextsPruned", glContextsPruned.sum()),
                Map.entry("undoEntriesEvicted", undoEntriesEvicted.sum()),
                Map.entry("undoManagersCleared", undoManagersCleared.sum()),
                Map.entry("inspectorClears", inspectorClears.sum()),
                Map.entry("staticHoldersCleared", staticHoldersCleared.sum()),
                Map.entry("renameListenersCleaned", renameListenersCleaned.sum()));
    }

    private void onBeforeSetTree(final Object panel, final Object nextTree) {
        if (active.get()) {
            partsPaletteHelper.onBeforeSetTreeTable(panel, nextTree);
        }
    }

    private boolean tryReuseParts(final Object[] args) {
        if (!active.get() || args == null || args.length != REUSE_PARTS_ARG_COUNT) {
            return false;
        }
        final Object panel = args[ARG_PANEL];
        final boolean skipSel = args[ARG_SKIP_SEL] instanceof Boolean b && b;
        final boolean expandSel = args[ARG_EXPAND_SEL] instanceof Boolean b && b;
        return partsPaletteHelper.tryReusePartsPalette(panel, skipSel, expandSel);
    }

    private void onPartsClose(final Object panel) {
        if (active.get()) {
            partsPaletteHelper.onPartsPanelClosed(panel);
        }
    }

    private void onBeforeSetDeformerTree(final Object panel, final Object nextTree) {
        if (active.get()) {
            deformerPaletteHelper.onBeforeSetTreeTable(panel, nextTree);
        }
    }

    private boolean tryReuseDeformer(final Object[] args) {
        if (!active.get() || args == null || args.length != REUSE_DEFORMER_ARG_COUNT) {
            return false;
        }
        final Object panel = args[ARG_PANEL];
        final boolean skipSel = args[ARG_SKIP_SEL] instanceof Boolean b && b;
        return deformerPaletteHelper.tryReuseDeformerPalette(panel, skipSel);
    }

    private void onDeformerClose(final Object panel) {
        if (active.get()) {
            deformerPaletteHelper.onPanelClosed(panel);
        }
    }

    private void drainGl(final Object gl) {
        if (active.get()) {
            glDeleteQueue.drainForGl(gl);
        }
    }

    private boolean prepareVbo(final Object meshBuffer, final Object gl) {
        return active.get() && glDeleteQueue.prepareVboHandle(meshBuffer, gl);
    }

    private void disposeEntity(final Object entity) {
        if (active.get()) {
            glDeleteQueue.onEntityDisposing(entity);
        }
    }

    private void resetSelectionEntity(final Object entity) {
        if (active.get()) {
            glDeleteQueue.onSelectionEntityReset(entity);
        }
    }

    private void meshEditorDeactivate(final Object viewCtx) {
        if (active.get()) {
            glDeleteQueue.onMeshEditorDeactivate(viewCtx);
        }
    }

    private void meshEditorEnd(final Object editMode) {
        if (!active.get() || editMode == null) {
            return;
        }
        try {
            final Object doc = (Object) editModeGetDoc.invokeExact(editMode);
            if (doc == null) {
                return;
            }
            final Object contexts = (Object) modelDocGetViewContexts.invokeExact(doc);
            if (contexts instanceof List<?> list) {
                for (final Object vc : list) {
                    if (meshEditorViewClass.isInstance(vc)) {
                        glDeleteQueue.onMeshEditorDeactivate(vc);
                    }
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void observeTexture(final Object texture, final Object graphicsContext) {
        if (!active.get() || texture == null || graphicsContext == null) {
            return;
        }
        try {
            final Object gl = (Object) graphicsCtxGetGl3.invokeExact(graphicsContext);
            glDeleteQueue.observeTexture(texture, gl);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void clearTextureTracking(final Object texture) {
        if (active.get()) {
            glDeleteQueue.clearTextureTracking(texture);
        }
    }

    private void disposeTexture(final Object texture) {
        if (active.get()) {
            glDeleteQueue.onTextureDisposing(texture);
        }
    }

    private void disposeGlContext(final Object glAutoDrawable) {
        if (active.get()) {
            glDeleteQueue.onGlDrawableDisposing(glAutoDrawable);
        }
    }

    private void glWrapperDestroy(final Object wrapper) {
        if (active.get()) {
            glDeleteQueue.onGlWrapperDestroyed(wrapper);
        }
    }

    private void undoCleanup(final Object undoManager) {
        if (active.get()) {
            lifecycleHelper.enforceUndoLimit(undoManager);
        }
    }

    private void modelDocClose(final Object modelingDoc) {
        if (active.get()) {
            OptimizationRuntimeSignals.bumpPaletteDocumentEpoch(modelingDoc);
            lifecycleHelper.onModelingDocumentClosed(modelingDoc);
        }
    }

    private void sceneDocClose(final Object sceneDoc) {
        if (active.get()) {
            lifecycleHelper.onSceneDocumentClosed(sceneDoc);
        }
    }

    private void inspectorClear(final Object inspectorCtrl) {
        if (active.get()) {
            lifecycleHelper.onInspectorCleared(inspectorCtrl);
        }
    }

    private void viewClose(final Object viewContext) {
        if (active.get() && meshEditorViewClass.isInstance(viewContext)) {
            glDeleteQueue.onMeshEditorDeactivate(viewContext);
        }
    }

    private void paramRename(final Object rowWidget) {
        if (active.get()) {
            lifecycleHelper.onParameterRenameStarted(rowWidget);
        }
    }

    private void paramRefreshEnter() {
        if (active.get()) {
            OptimizationRuntimeSignals.enterParameterRefresh();
        }
    }

    private void paramRefreshExit() {
        OptimizationRuntimeSignals.exitParameterRefresh();
    }

    private void modelEpochBump(final Object ignoredSource) {
        if (active.get()) {
            OptimizationRuntimeSignals.bumpPaletteModelEpoch();
            modelEpochBumps.increment();
        }
    }

    private void drawOrderZero(final Object form) {
        if (!active.get() || form == null) {
            return;
        }
        final int currentOrder = readDrawOrder(form);
        if (currentOrder == Integer.MIN_VALUE) {
            return;
        }
        drawOrderTrackers.get().onZero(form, currentOrder);
    }

    private void drawOrderSet(final Object form, final Object nextOrderObj) {
        if (!active.get() || form == null || !(nextOrderObj instanceof Integer nextOrder)) {
            return;
        }
        final int currentOrder = readDrawOrder(form);
        if (drawOrderTrackers.get().onSet(form, nextOrder, currentOrder)) {
            OptimizationRuntimeSignals.bumpPaletteModelEpoch();
            modelEpochBumps.increment();
        }
    }

    private int readDrawOrder(final Object form) {
        try {
            if (drawableFormClass.isInstance(form)) {
                return (int) drawableFormGetDrawOrder.invokeExact(form);
            }
            if (partFormClass.isInstance(form)) {
                return (int) partFormGetDrawOrder.invokeExact(form);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return Integer.MIN_VALUE;
    }

    private static final class DrawOrderChangeTracker {
        private Object zeroForm;
        private int zeroPrevOrder;
        private boolean zeroed;

        private void onZero(final Object form, final int prevOrder) {
            this.zeroForm = form;
            this.zeroPrevOrder = prevOrder;
            this.zeroed = false;
        }

        private boolean onSet(final Object form, final int nextOrder, final int currentOrder) {
            if (form == zeroForm) {
                if (!zeroed && nextOrder == 0) {
                    zeroed = true;
                    return false;
                }
                final int prevOrder = zeroPrevOrder;
                zeroForm = null;
                zeroed = false;
                return nextOrder != prevOrder;
            }
            zeroForm = null;
            zeroed = false;
            return currentOrder == Integer.MIN_VALUE || nextOrder != currentOrder;
        }
    }
}
