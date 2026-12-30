package dev.turboism.adapter.cubism.textureatlas;

import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.IMPL_CONTAINER;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.STATISTICS_VIEW_DATA_MODEL;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasAutoLayoutOptions;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemTransform;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSizeBucket;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import dev.turboism.sdk.plugin.Registration;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JRootPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

/**
 * Framework capability over the active native texture-atlas editor view.
 * Every operation uses one generation-bound resolver/view snapshot supplied by
 * {@link RuntimeTextureAtlasEditorUi}.
 */
public final class RuntimeTextureAtlasEditorSession implements TextureAtlasEditorSession, AutoCloseable {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_AUTO_LAYOUT_ALLOW_ROTATION_SETTER = hostSymbol("autoLayoutAllowRotationSetter");

    private static final String HOST_AUTO_LAYOUT_BOUNDS_SETTER = hostSymbol("autoLayoutBoundsSetter");
    private static final String HOST_AUTO_LAYOUT_MARGIN_SETTER = hostSymbol("autoLayoutMarginSetter");
    private static final String HOST_AUTO_LAYOUT_SCALE_SETTER = hostSymbol("autoLayoutScaleSetter");
    private static final String HOST_PAGE_STATE_PRIMARY_ACCESSOR = hostSymbol("pageStatePrimaryAccessor");
    private static final String HOST_PAGE_STATE_SECONDARY_ACCESSOR = hostSymbol("pageStateSecondaryAccessor");
    private static final String CMD_TEXTURE_ATLAS = "CMD_TEXTURE_ATLAS";
    private static final String EDIT_LAYER_IMAGE = "cubism.texture-atlas.scale-lock.edit-layer-image";
    private static final String IMAGE_GUID = "cubism.texture-atlas.image.guid";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String IMAGE_WIDTH = "cubism.texture-atlas.image.width";
    private static final String IMAGE_HEIGHT = "cubism.texture-atlas.image.height";
    private static final String ATLAS_NAME = "cubism.texture-atlas.atlas.name";
    private static final String ATLAS_WIDTH = "cubism.texture-atlas.atlas.width";
    private static final String ATLAS_HEIGHT = "cubism.texture-atlas.atlas.height";
    private static final String ATLAS_ENTRIES = "cubism.texture-atlas.atlas.entries";
    private static final String ATLAS_CREATE = "cubism.texture-atlas.atlas.create";
    private static final String DATA_MODEL_MODEL_SOURCE = "cubism.texture-atlas.data-model.model-source";
    private static final String ENTRY_IMAGE = "cubism.texture-atlas.entry.image";
    private static final String ENTRY_TRANSFORM = "cubism.texture-atlas.entry.transform";
    private static final String PAGE_EDIT_DATA_MODEL_PAGES = "cubism.texture-atlas.page-edit.data-model.pages";
    private static final String PAGE_EDIT_DATA_MODEL_UNDO_MANAGER =
            "cubism.texture-atlas.page-edit.data-model.undo-manager";
    private static final String PAGE_EDIT_UNDO_MANAGER_ADD_EDIT =
            "cubism.texture-atlas.page-edit.undo-manager.add-edit";
    private static final String PAGE_EDIT_PAGE_STATE_CREATE = "cubism.texture-atlas.page-edit.page-state.create";
    private static final String PAGE_EDIT_PAGE_STATE_WIDTH = "cubism.texture-atlas.page-edit.page-state.width";
    private static final String PAGE_EDIT_PAGE_STATE_HEIGHT = "cubism.texture-atlas.page-edit.page-state.height";
    private static final String PAGE_EDIT_CONTAINER_CHILD_COUNT =
            "cubism.texture-atlas.page-edit.container.child-count";
    private static final String PAGE_EDIT_CONTAINER_SET_DIRTY = "cubism.texture-atlas.page-edit.container.set-dirty";
    private static final String PAGE_EDIT_COMMAND_ADD_CREATE = "cubism.texture-atlas.page-edit.command.add.create";
    private static final String PAGE_EDIT_COMMAND_ADD_REDO = "cubism.texture-atlas.page-edit.command.add.redo";
    private static final String PAGE_EDIT_COMMAND_DELETE_CREATE =
            "cubism.texture-atlas.page-edit.command.delete.create";
    private static final String PAGE_EDIT_COMMAND_DELETE_REDO = "cubism.texture-atlas.page-edit.command.delete.redo";
    private static final String PAGE_EDIT_COMMAND_RESIZE_CREATE =
            "cubism.texture-atlas.page-edit.command.resize.create";
    private static final String PAGE_EDIT_COMMAND_RESIZE_REDO = "cubism.texture-atlas.page-edit.command.resize.redo";
    private static final String PAGE_EDIT_COMMAND_SET_CAN_REDO = "cubism.texture-atlas.page-edit.command.set-can-redo";
    private static final String PAGE_EDIT_COMMAND_ADD_LISTENER = "cubism.texture-atlas.page-edit.command.add-listener";
    private static final String PAGE_EDIT_VIEW_REBUILD_TABS = "cubism.texture-atlas.page-edit.view.rebuild-tabs";
    private static final Set<String> REQUIRED_PAGE_EDIT_ALIASES = buildRequiredPageEditAliases();
    private static final long OPEN_WAIT_TIMEOUT_MS = 8_000L;
    private static final long CLOSE_WAIT_TIMEOUT_MS = 30_000L;
    private static final Set<String> OK_LABELS = Set.of("ok", "确定", "確定", "확인");
    private static final Set<String> CANCEL_LABELS = Set.of("cancel", "取消", "キャンセル", "취소");

    private final Supplier<GenerationBinding> binding;
    private final Function<Consumer<Object>, Registration> viewBindRegistrar;
    private final long openWaitTimeoutMs;
    private final long closeWaitTimeoutMs;
    private final Object handlesLock = new Object();
    private VerifiedMemberResolver boundResolver;
    private GeneratedTextureAtlasCallSites boundHandles;

    /**
     * Creates a session over an atomically captured host generation. The supplier must return
     * {@code null} while no matching resolver and editor view are live.
     *
     * @param binding the binding
     */
    public RuntimeTextureAtlasEditorSession(final Supplier<GenerationBinding> binding) {
        this(binding, ignored -> () -> {}, OPEN_WAIT_TIMEOUT_MS, CLOSE_WAIT_TIMEOUT_MS);
    }

    /**
     * Creates a session over an atomically captured host generation with a view-bind callback
     * registrar used to observe newly constructed Texture Atlas editor views without polling.
     *
     * @param binding supplier of the current generation-bound resolver and view
     * @param viewBindRegistrar registrar for view-bind notifications
     */
    public RuntimeTextureAtlasEditorSession(
            final Supplier<GenerationBinding> binding,
            final Function<Consumer<Object>, Registration> viewBindRegistrar) {
        this(binding, viewBindRegistrar, OPEN_WAIT_TIMEOUT_MS, CLOSE_WAIT_TIMEOUT_MS);
    }

    RuntimeTextureAtlasEditorSession(
            final Supplier<GenerationBinding> binding,
            final Function<Consumer<Object>, Registration> viewBindRegistrar,
            final long openWaitTimeoutMs,
            final long closeWaitTimeoutMs) {
        this.binding = Objects.requireNonNull(binding, "binding");
        this.viewBindRegistrar = Objects.requireNonNull(viewBindRegistrar, "viewBindRegistrar");
        if (openWaitTimeoutMs <= 0L || closeWaitTimeoutMs <= 0L) {
            throw new IllegalArgumentException("wait timeouts must be positive");
        }
        this.openWaitTimeoutMs = openWaitTimeoutMs;
        this.closeWaitTimeoutMs = closeWaitTimeoutMs;
    }

    /**
     * Returns a permanently detached session for hosts where the texture-atlas editor could not
     * be verified.
     *
     * @return the unavailable
     */
    public static RuntimeTextureAtlasEditorSession unavailable() {
        return new RuntimeTextureAtlasEditorSession(() -> null);
    }

    private GeneratedTextureAtlasCallSites handlesFor(final VerifiedMemberResolver resolver) {
        synchronized (handlesLock) {
            if (boundResolver == resolver && boundHandles != null) {
                return boundHandles;
            }
            if (boundHandles != null) {
                boundHandles.close();
            }
            boundResolver = resolver;
            boundHandles = GeneratedTextureAtlasCallSites.bind(resolver);
            return boundHandles;
        }
    }

    @Override
    public void close() {
        synchronized (handlesLock) {
            if (boundHandles != null) {
                boundHandles.close();
                boundHandles = null;
            }
            boundResolver = null;
        }
    }

    @Override
    public boolean isAvailable() {
        return binding.get() != null;
    }

    @Override
    public boolean isWindowOpen() {
        final GenerationBinding current = binding.get();
        if (current == null) return false;
        return !(current.view() instanceof Component component) || component.isShowing();
    }

    @Override
    public boolean openEditor() {
        if (isWindowOpen()) return true;
        final AtomicBoolean triggered = new AtomicBoolean(false);
        final Runnable trigger = () -> {
            final JMenuItem item = findMenuItem(CMD_TEXTURE_ATLAS);
            if (item != null && item.isEnabled()) {
                triggered.set(true);
                // Post doClick asynchronously so a modal Texture Atlas dialog does not block the caller.
                SwingUtilities.invokeLater(() -> item.doClick(0));
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            trigger.run();
            return isWindowOpen();
        }
        final CompletableFuture<Boolean> opened = new CompletableFuture<>();
        final AtomicBoolean waiting = new AtomicBoolean(true);
        final List<Map.Entry<Component, HierarchyListener>> attachedListeners = new CopyOnWriteArrayList<>();
        final Consumer<Object> attachOpenListener = view -> {
            if (!waiting.get() || opened.isDone() || view == null) {
                return;
            }
            if (!(view instanceof Component component)) {
                if (isWindowOpen()) {
                    opened.complete(Boolean.TRUE);
                }
                return;
            }
            if (isWindowOpen()) {
                opened.complete(Boolean.TRUE);
                return;
            }
            final HierarchyListener listener = event -> {
                if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isWindowOpen()) {
                    opened.complete(Boolean.TRUE);
                }
            };
            component.addHierarchyListener(listener);
            attachedListeners.add(Map.entry(component, listener));
            if (!waiting.get()) {
                component.removeHierarchyListener(listener);
                return;
            }
            if (isWindowOpen()) {
                opened.complete(Boolean.TRUE);
            }
        };
        final Registration bindRegistration = viewBindRegistrar.apply(attachOpenListener);
        try {
            final GenerationBinding existing = binding.get();
            if (existing != null) {
                attachOpenListener.accept(existing.view());
            }
            try {
                dev.turboism.ui.host.EdtDispatch.call("open Texture Atlas editor", () -> {
                    trigger.run();
                    return null;
                });
            } catch (RuntimeException failure) {
                return false;
            }
            if (!triggered.get()) return false;
            if (isWindowOpen()) return true;
            return awaitFuture(opened, openWaitTimeoutMs, true);
        } finally {
            waiting.set(false);
            bindRegistration.close();
            for (final Map.Entry<Component, HierarchyListener> entry : attachedListeners) {
                entry.getKey().removeHierarchyListener(entry.getValue());
            }
            opened.cancel(false);
        }
    }

    @Override
    public boolean confirmEditor() {
        return closeEditorDialog(true);
    }

    @Override
    public boolean cancelEditor() {
        return closeEditorDialog(false);
    }

    @Override
    public Optional<TextureAtlasSummary> summary() {
        final GenerationBinding current = binding.get();
        if (current == null) return Optional.empty();
        return wholeAtlasSummary(handlesFor(current.resolver()), current.view());
    }

    @Override
    public Optional<TextureAtlasSummary> selectedTexture() {
        final GenerationBinding current = binding.get();
        if (current == null) return Optional.empty();
        return selectedTextureSummary(handlesFor(current.resolver()), current.view());
    }

    @Override
    public List<TextureAtlasEditorPage> pages() {
        final GenerationBinding current = binding.get();
        if (current == null) return List.of();
        final GeneratedTextureAtlasCallSites handles = handlesFor(current.resolver());
        final List<LivePage> livePages = collectLivePages(current, handles);
        final List<TextureAtlasEditorPage> result = new ArrayList<>(livePages.size());
        for (LivePage page : livePages) {
            final List<TextureAtlasEditorItem> items = readPageItems(handles, page);
            result.add(new TextureAtlasEditorPage(
                    page.index(), page.name(), page.width(), page.height(), page.selected(), items));
        }
        return List.copyOf(result);
    }

    @Override
    public int selectedPageIndex() {
        final GenerationBinding current = binding.get();
        if (current == null) return -1;
        final JTabbedPane tabs = findTabbedPane(current.view());
        if (tabs != null && tabs.getTabCount() > 0) {
            return tabs.getSelectedIndex();
        }
        final List<LivePage> livePages = collectLivePages(current, handlesFor(current.resolver()));
        for (LivePage page : livePages) {
            if (page.selected()) return page.index();
        }
        return -1;
    }

    @Override
    public boolean selectPage(final int pageIndex) {
        final GenerationBinding current = binding.get();
        if (current == null || pageIndex < 0) return false;
        final JTabbedPane tabs = findTabbedPane(current.view());
        if (tabs == null || pageIndex >= tabs.getTabCount()) return false;
        tabs.setSelectedIndex(pageIndex);
        if (current.view() instanceof Component component) {
            component.revalidate();
            component.repaint();
        }
        return tabs.getSelectedIndex() == pageIndex;
    }

    @Override
    public int addPage(final String name, final int widthPixels, final int heightPixels) {
        if (widthPixels < 1 || heightPixels < 1 || widthPixels > 16384 || heightPixels > 16384) {
            throw new IllegalArgumentException("Atlas page dimensions must be between 1 and 16384");
        }
        return runOnEdt("add Texture Atlas page", () -> addPageOnEdt(name, widthPixels, heightPixels));
    }

    @Override
    public boolean deletePage(final int pageIndex) {
        if (pageIndex < 0) return false;
        return runOnEdt("delete Texture Atlas page", () -> deletePageOnEdt(pageIndex));
    }

    @Override
    public boolean resizePage(final int pageIndex, final int widthPixels, final int heightPixels) {
        if (widthPixels < 1 || heightPixels < 1 || widthPixels > 16384 || heightPixels > 16384) {
            throw new IllegalArgumentException("Atlas page dimensions must be between 1 and 16384");
        }
        if (pageIndex < 0) return false;
        return runOnEdt("resize Texture Atlas page", () -> resizePageOnEdt(pageIndex, widthPixels, heightPixels));
    }

    private int addPageOnEdt(final String name, final int widthPixels, final int heightPixels) {
        final GenerationBinding current = binding.get();
        if (current == null || !hasPageEditSupport(current.resolver())) return -1;
        final VerifiedMemberResolver resolver = current.resolver();
        final GeneratedTextureAtlasCallSites handles = handlesFor(resolver);
        final Object view = current.view();
        final Object dataModel = safeInvoke(handles::statisticsViewDataModel, view);
        if (dataModel == null) return -1;
        final Object rawPages = safeInvoke(handles::pageEditDataModelPages, dataModel);
        if (!(rawPages instanceof List<?> pages)) return -1;
        if (pages.size() >= 32) {
            throw new IllegalArgumentException("Atlas page count exceeds maximum of 32");
        }
        final Object undoManager = safeInvoke(handles::pageEditDataModelUndoManager, dataModel);
        final Object modelSource = safeInvoke(handles::dataModelModelSource, dataModel);
        if (undoManager == null || modelSource == null) return -1;
        final String pageName = (name != null && !name.isBlank()) ? name.strip() : "Texture " + pages.size();
        final Object newAtlas = handles.atlasCreate().construct(modelSource, pageName, widthPixels, heightPixels);
        if (newAtlas == null) return -1;
        final Object pageState = handles.pageEditPageStateCreate()
                .construct(newAtlas, pages.size(), pageName, widthPixels, heightPixels, undoManager);
        final Object command = handles.pageEditCommandAddCreate().construct(dataModel, pageState, -1);
        handles.pageEditCommandSetCanRedo().invoke(command, Boolean.TRUE);
        handles.pageEditCommandAddRedo().invoke(command);
        handles.pageEditUndoManagerAddEdit().invoke(undoManager, command);
        attachTabRebuildOnUndoRedo(resolver, handles, view, command);
        handles.pageEditViewRebuildTabs().invoke(view);
        final int addedIndex = pages.size() - 1;
        final JTabbedPane tabs = findTabbedPane(view);
        if (tabs != null && addedIndex >= 0 && addedIndex < tabs.getTabCount()) {
            tabs.setSelectedIndex(addedIndex);
        }
        repaintView(view);
        return addedIndex;
    }

    private boolean deletePageOnEdt(final int pageIndex) {
        final GenerationBinding current = binding.get();
        if (current == null || !hasPageEditSupport(current.resolver())) return false;
        final VerifiedMemberResolver resolver = current.resolver();
        final GeneratedTextureAtlasCallSites handles = handlesFor(resolver);
        final Object view = current.view();
        final Object dataModel = safeInvoke(handles::statisticsViewDataModel, view);
        if (dataModel == null) return false;
        final Object rawPages = safeInvoke(handles::pageEditDataModelPages, dataModel);
        if (!(rawPages instanceof List<?> pages)) return false;
        if (pageIndex >= pages.size() || pages.size() <= 1) return false;
        final Object targetPageState = pages.get(pageIndex);
        if (targetPageState == null) return false;
        final Object container = safeInvoke(handles::nativeImplContainer, targetPageState);
        if (container == null) return false;
        if (intValue(handles.pageEditContainerChildCount().invoke(container)) > 0) return false;
        final Object undoManager = safeInvoke(handles::pageEditDataModelUndoManager, dataModel);
        if (undoManager == null) return false;
        final Object command = handles.pageEditCommandDeleteCreate().construct(dataModel, targetPageState);
        handles.pageEditCommandSetCanRedo().invoke(command, Boolean.TRUE);
        handles.pageEditCommandDeleteRedo().invoke(command);
        handles.pageEditUndoManagerAddEdit().invoke(undoManager, command);
        attachTabRebuildOnUndoRedo(resolver, handles, view, command);
        handles.pageEditViewRebuildTabs().invoke(view);
        repaintView(view);
        return true;
    }

    private boolean resizePageOnEdt(final int pageIndex, final int widthPixels, final int heightPixels) {
        final GenerationBinding current = binding.get();
        if (current == null || !hasPageEditSupport(current.resolver())) return false;
        final VerifiedMemberResolver resolver = current.resolver();
        final GeneratedTextureAtlasCallSites handles = handlesFor(resolver);
        final Object view = current.view();
        final Object dataModel = safeInvoke(handles::statisticsViewDataModel, view);
        if (dataModel == null) return false;
        final Object rawPages = safeInvoke(handles::pageEditDataModelPages, dataModel);
        if (!(rawPages instanceof List<?> pages)) return false;
        if (pageIndex >= pages.size()) return false;
        final Object targetPageState = pages.get(pageIndex);
        if (targetPageState == null) return false;
        final Object undoManager = safeInvoke(handles::pageEditDataModelUndoManager, dataModel);
        if (undoManager == null) return false;
        final int oldWidth = intValue(handles.pageEditPageStateWidth().invoke(targetPageState));
        final int oldHeight = intValue(handles.pageEditPageStateHeight().invoke(targetPageState));
        final Object command = handles.pageEditCommandResizeCreate()
                .construct(targetPageState, oldWidth, oldHeight, widthPixels, heightPixels);
        handles.pageEditCommandSetCanRedo().invoke(command, Boolean.TRUE);
        handles.pageEditCommandResizeRedo().invoke(command);
        attachTabRebuildOnUndoRedo(resolver, handles, view, command);
        handles.pageEditUndoManagerAddEdit().invoke(undoManager, command);
        final Object container = safeInvoke(handles::nativeImplContainer, targetPageState);
        if (container != null) {
            safeInvoke(handles::pageEditContainerSetDirty, container);
        }
        final JTabbedPane tabs = findTabbedPane(view);
        final int previousSelectedIndex = tabs != null ? tabs.getSelectedIndex() : -1;
        handles.pageEditViewRebuildTabs().invoke(view);
        if (tabs != null && previousSelectedIndex >= 0 && previousSelectedIndex < tabs.getTabCount()) {
            tabs.setSelectedIndex(previousSelectedIndex);
        }
        repaintView(view);
        return true;
    }

    private static boolean hasPageEditSupport(final VerifiedMemberResolver resolver) {
        for (final String alias : REQUIRED_PAGE_EDIT_ALIASES) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    private static Set<String> buildRequiredPageEditAliases() {
        final java.util.LinkedHashSet<String> aliases =
                new java.util.LinkedHashSet<>(VerifiedTextureAtlasSelectorContract.PAGE_EDIT_ALIASES);
        aliases.add(STATISTICS_VIEW_DATA_MODEL);
        aliases.add(DATA_MODEL_MODEL_SOURCE);
        aliases.add(ATLAS_CREATE);
        aliases.add(IMPL_CONTAINER);
        return Set.copyOf(aliases);
    }

    private static void attachTabRebuildOnUndoRedo(
            final VerifiedMemberResolver resolver,
            final GeneratedTextureAtlasCallSites handles,
            final Object view,
            final Object command) {
        final Object listener = resolver.createFunctionalArgumentProxy(PAGE_EDIT_COMMAND_ADD_LISTENER, 0, ignored -> {
            dev.turboism.ui.host.EdtDispatch.post("texture atlas rebuild tabs", () -> {
                try (GeneratedTextureAtlasCallSites rebuildHandles = GeneratedTextureAtlasCallSites.bind(resolver)) {
                    safeInvoke(rebuildHandles::pageEditViewRebuildTabs, view);
                } catch (RuntimeException ignoredFailure) {
                    // Best-effort tab rebuild when undo/redo fires after session handle rotation.
                }
                repaintView(view);
            });
            return null;
        });
        handles.pageEditCommandAddListener().invoke(command, listener);
    }

    private static <T> T runOnEdt(final String label, final Supplier<T> action) {
        return dev.turboism.ui.host.EdtDispatch.call(label, action::get);
    }

    @Override
    public boolean runAutoLayout(final TextureAtlasAutoLayoutOptions options) {
        Objects.requireNonNull(options, "options");
        final GenerationBinding current = binding.get();
        if (current == null) return false;
        final Object view = current.view();
        final Method layoutMethod = findAutoLayoutMethod(view);
        if (layoutMethod == null) return false;
        try {
            final Class<?> settingsType = layoutMethod.getParameterTypes()[0];
            final Object settings = buildAutoLayoutSettings(settingsType, options);
            HostHandleBinder.invokeMethod(layoutMethod, view, settings);
            repaintView(view);
            return true;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to invoke Texture Atlas automatic layout: " + failure, failure);
        }
    }

    @Override
    public int transformItems(final List<TextureAtlasItemTransform> transforms) {
        Objects.requireNonNull(transforms, "transforms");
        final GenerationBinding current = binding.get();
        if (current == null) throw new UnsupportedOperationException("Texture Atlas editor session is unavailable");
        if (transforms.isEmpty()) return 0;
        final VerifiedMemberResolver resolver = current.resolver();
        final GeneratedTextureAtlasCallSites handles = handlesFor(resolver);
        final List<LivePage> livePages = collectLivePages(current, handles);
        if (livePages.isEmpty()) {
            throw new UnsupportedOperationException("No live texture pages are available in the editor");
        }
        final Map<String, LiveItemRef> byTextureId = new LinkedHashMap<>();
        for (LivePage page : livePages) {
            for (LiveItemRef itemRef : collectPageLayerRefs(handles, page)) {
                byTextureId.put(itemRef.textureId(), itemRef);
            }
        }
        int updated = 0;
        for (TextureAtlasItemTransform request : transforms) {
            final LiveItemRef existing = byTextureId.get(request.textureId());
            if (existing == null) {
                throw new NoSuchElementException(
                        "Model image not found in Texture Atlas editor: " + request.textureId());
            }
            final int targetPageIndex = request.targetPageIndex() != null
                    ? request.targetPageIndex()
                    : existing.page().index();
            if (targetPageIndex < 0 || targetPageIndex >= livePages.size()) {
                throw new IllegalArgumentException("targetPageIndex out of range: " + targetPageIndex);
            }
            final LivePage targetPage = livePages.get(targetPageIndex);
            final AffineTransform currentAffine = existing.transform();
            final double x = request.x() != null ? request.x() : currentAffine.getTranslateX();
            final double y = request.y() != null ? request.y() : currentAffine.getTranslateY();
            final double currentAngle =
                    Math.toDegrees(Math.atan2(currentAffine.getShearY(), currentAffine.getScaleX()));
            final double rotationDegrees = request.rotationDegrees() != null ? request.rotationDegrees() : currentAngle;
            final double currentScale = extractScale(currentAffine);
            final double scale = request.scale() != null ? request.scale() : currentScale;

            final AffineTransform nextAffine = new AffineTransform();
            nextAffine.translate(x, y);
            if (rotationDegrees != 0.0) {
                nextAffine.rotate(Math.toRadians(rotationDegrees));
            }
            if (scale != 1.0) {
                nextAffine.scale(scale, scale);
            }

            if (targetPageIndex != existing.page().index()) {
                moveLayerRefBetweenPages(existing, targetPage);
            }
            final Object editorAffine = handles.nativeEditorAffineCreate().construct(nextAffine);
            handles.nativeLayerRefSetTransform().invoke(existing.layerRef(), editorAffine);
            invokeIfPresent(existing.editLayer(), "setDirty");
            if (targetPage.container() != null) {
                invokeIfPresent(targetPage.container(), "setDirty");
            }
            byTextureId.put(
                    request.textureId(),
                    new LiveItemRef(
                            request.textureId(), targetPage, existing.layerRef(), existing.editLayer(), nextAffine));
            updated++;
        }
        repaintView(current.view());
        return updated;
    }

    private boolean closeEditorDialog(final boolean confirm) {
        final GenerationBinding current = binding.get();
        if (current == null || !(current.view() instanceof Component component) || !component.isShowing()) {
            return false;
        }
        final AtomicBoolean triggered = new AtomicBoolean(false);
        if (SwingUtilities.isEventDispatchThread()) {
            triggerCloseOnEdt(component, confirm, triggered);
            return triggered.get();
        }
        final CompletableFuture<Boolean> closed = new CompletableFuture<>();
        final AtomicReference<Window> watchedWindow = new AtomicReference<>();
        final AtomicBoolean hierarchyAttached = new AtomicBoolean(false);
        final WindowListener windowListener = new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                if (!isWindowOpen()) {
                    closed.complete(Boolean.TRUE);
                }
            }

            @Override
            public void windowClosing(final WindowEvent event) {
                if (!isWindowOpen()) {
                    closed.complete(Boolean.TRUE);
                }
            }
        };
        final HierarchyListener hierarchyListener = event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && !isWindowOpen()) {
                closed.complete(Boolean.TRUE);
            }
        };
        try {
            try {
                dev.turboism.ui.host.EdtDispatch.call("close Texture Atlas editor", () -> {
                    final Window window = SwingUtilities.getWindowAncestor(component);
                    if (window == null || !window.isShowing()) {
                        return null;
                    }
                    window.addWindowListener(windowListener);
                    watchedWindow.set(window);
                    component.addHierarchyListener(hierarchyListener);
                    hierarchyAttached.set(true);
                    triggerCloseOnEdt(window, confirm, triggered);
                    return null;
                });
            } catch (RuntimeException failure) {
                return false;
            }
            if (!triggered.get()) return false;
            if (!isWindowOpen()) return true;
            return awaitFuture(closed, closeWaitTimeoutMs, false);
        } finally {
            if (hierarchyAttached.get()) {
                component.removeHierarchyListener(hierarchyListener);
            }
            final Window window = watchedWindow.get();
            if (window != null) {
                window.removeWindowListener(windowListener);
            }
            closed.cancel(false);
        }
    }

    private static void triggerCloseOnEdt(
            final Component component, final boolean confirm, final AtomicBoolean triggered) {
        final Window window = SwingUtilities.getWindowAncestor(component);
        if (window == null || !window.isShowing()) return;
        triggerCloseOnEdt(window, confirm, triggered);
    }

    private static void triggerCloseOnEdt(final Window window, final boolean confirm, final AtomicBoolean triggered) {
        if (!confirm) {
            // Hiding the modal dialog directly exits with confirmed=false and avoids blocking
            // on a native discard-changes confirmation popup.
            triggered.set(true);
            SwingUtilities.invokeLater(() -> window.setVisible(false));
            return;
        }
        final AbstractButton button = findDialogButton(window, true);
        if (button != null && button.isEnabled()) {
            triggered.set(true);
            SwingUtilities.invokeLater(button::doClick);
        }
    }

    private boolean awaitFuture(
            final CompletableFuture<Boolean> future, final long timeoutMs, final boolean expectedOpen) {
        try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS);
            return isWindowOpen() == expectedOpen;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return isWindowOpen() == expectedOpen;
        } catch (TimeoutException | ExecutionException finished) {
            return isWindowOpen() == expectedOpen;
        }
    }

    private List<LivePage> collectLivePages(
            final GenerationBinding current, final GeneratedTextureAtlasCallSites handles) {
        final VerifiedMemberResolver resolver = current.resolver();
        final Object view = current.view();
        final JTabbedPane tabs = findTabbedPane(view);
        if (tabs != null && tabs.getTabCount() > 0) {
            final int selectedIndex = tabs.getSelectedIndex();
            final List<LivePage> pages = new ArrayList<>(tabs.getTabCount());
            for (int index = 0; index < tabs.getTabCount(); index++) {
                final Component tabComponent = tabs.getComponentAt(index);
                final Object pageState = extractPageState(handles, tabComponent);
                if (pageState == null) continue;
                final Object atlas = handles.statisticsPageStateAtlas().invoke(pageState);
                final Object container = safeInvoke(handles::nativeImplContainer, pageState);
                final String name = atlasName(handles, atlas, tabs.getTitleAt(index), index);
                final int width = pageDimension(
                        resolver,
                        pageState,
                        PAGE_EDIT_PAGE_STATE_WIDTH,
                        handles::pageEditPageStateWidth,
                        atlas,
                        ATLAS_WIDTH,
                        handles::atlasWidth);
                final int height = pageDimension(
                        resolver,
                        pageState,
                        PAGE_EDIT_PAGE_STATE_HEIGHT,
                        handles::pageEditPageStateHeight,
                        atlas,
                        ATLAS_HEIGHT,
                        handles::atlasHeight);
                pages.add(
                        new LivePage(index, name, width, height, index == selectedIndex, pageState, atlas, container));
            }
            if (!pages.isEmpty()) return pages;
        }
        final Object dataModel = handles.statisticsViewDataModel().invoke(view);
        if (dataModel == null) return List.of();
        final Object currentPageState = handles.statisticsDataModelCurrentPage().invoke(dataModel);
        if (resolver.hasAlias(PAGE_EDIT_DATA_MODEL_PAGES)) {
            final Object rawPages = safeInvoke(handles::pageEditDataModelPages, dataModel);
            if (rawPages instanceof List<?> stagedPages && !stagedPages.isEmpty()) {
                final int selectedTab = tabs != null ? tabs.getSelectedIndex() : -1;
                final List<LivePage> pages = new ArrayList<>(stagedPages.size());
                for (int index = 0; index < stagedPages.size(); index++) {
                    final Object pageState = stagedPages.get(index);
                    if (pageState == null) continue;
                    final Object atlas = handles.statisticsPageStateAtlas().invoke(pageState);
                    final Object container = safeInvoke(handles::nativeImplContainer, pageState);
                    final String tabTitle = tabs != null && index < tabs.getTabCount() ? tabs.getTitleAt(index) : null;
                    final String name = atlasName(handles, atlas, tabTitle, index);
                    final int width = pageDimension(
                            resolver,
                            pageState,
                            PAGE_EDIT_PAGE_STATE_WIDTH,
                            handles::pageEditPageStateWidth,
                            atlas,
                            ATLAS_WIDTH,
                            handles::atlasWidth);
                    final int height = pageDimension(
                            resolver,
                            pageState,
                            PAGE_EDIT_PAGE_STATE_HEIGHT,
                            handles::pageEditPageStateHeight,
                            atlas,
                            ATLAS_HEIGHT,
                            handles::atlasHeight);
                    final boolean selected = selectedTab >= 0 ? index == selectedTab : pageState == currentPageState;
                    pages.add(new LivePage(index, name, width, height, selected, pageState, atlas, container));
                }
                if (!pages.isEmpty()) return pages;
            }
        }
        final Object currentAtlas = currentPageState == null
                ? null
                : handles.statisticsPageStateAtlas().invoke(currentPageState);
        final Optional<Object> manager = textureManager(handles, view);
        if (manager.isEmpty()) {
            if (currentAtlas == null) return List.of();
            final Object container = safeInvoke(handles::nativeImplContainer, currentPageState);
            final String name = atlasName(handles, currentAtlas, null, 0);
            final int width = pageDimension(
                    resolver,
                    currentPageState,
                    PAGE_EDIT_PAGE_STATE_WIDTH,
                    handles::pageEditPageStateWidth,
                    currentAtlas,
                    ATLAS_WIDTH,
                    handles::atlasWidth);
            final int height = pageDimension(
                    resolver,
                    currentPageState,
                    PAGE_EDIT_PAGE_STATE_HEIGHT,
                    handles::pageEditPageStateHeight,
                    currentAtlas,
                    ATLAS_HEIGHT,
                    handles::atlasHeight);
            return List.of(new LivePage(0, name, width, height, true, currentPageState, currentAtlas, container));
        }
        final List<?> atlases = listOrEmpty(handles.textureManagerAtlases().invoke(manager.get()));
        final List<LivePage> pages = new ArrayList<>(atlases.size());
        for (int index = 0; index < atlases.size(); index++) {
            final Object atlas = atlases.get(index);
            final boolean selected = atlas == currentAtlas;
            final Object pageState = selected ? currentPageState : null;
            final Object container = pageState == null ? null : safeInvoke(handles::nativeImplContainer, pageState);
            final String name = atlasName(handles, atlas, null, index);
            final int width = intValue(handles.atlasWidth().invoke(atlas));
            final int height = intValue(handles.atlasHeight().invoke(atlas));
            pages.add(new LivePage(index, name, width, height, selected, pageState, atlas, container));
        }
        return pages;
    }

    private static int pageDimension(
            final VerifiedMemberResolver resolver,
            final Object pageState,
            final String pageStateAlias,
            final Supplier<VerifiedMethodCallSite> pageStateCallSite,
            final Object atlas,
            final String atlasAlias,
            final Supplier<VerifiedMethodCallSite> atlasCallSite) {
        if (pageState != null && resolver.hasAlias(pageStateAlias)) {
            final Object value = safeInvoke(pageStateCallSite, pageState);
            if (value != null) {
                return intValue(value);
            }
        }
        return atlas != null && resolver.hasAlias(atlasAlias)
                ? intValue(atlasCallSite.get().invoke(atlas))
                : 0;
    }

    private List<TextureAtlasEditorItem> readPageItems(
            final GeneratedTextureAtlasCallSites handles, final LivePage page) {
        final List<LiveItemRef> layerRefs = collectPageLayerRefs(handles, page);
        if (!layerRefs.isEmpty()) {
            final List<TextureAtlasEditorItem> items = new ArrayList<>(layerRefs.size());
            for (LiveItemRef ref : layerRefs) {
                final Object image = handles.scaleLockEditLayerImage().invoke(ref.editLayer());
                if (image == null) continue;
                final int sourceWidth = intValue(handles.imageWidth().invoke(image));
                final int sourceHeight = intValue(handles.imageHeight().invoke(image));
                final String name = modelImageName(ref.editLayer(), image, ref.textureId());
                items.add(buildEditorItem(
                        ref.textureId(), name, page.index(), sourceWidth, sourceHeight, ref.transform()));
            }
            return List.copyOf(items);
        }
        if (page.atlas() == null) return List.of();
        final List<?> entries = listOrEmpty(handles.atlasEntries().invoke(page.atlas()));
        final List<TextureAtlasEditorItem> items = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            final Object image = handles.entryImage().invoke(entry);
            if (image == null) continue;
            final String textureId = imageGuid(handles, image);
            if (textureId == null) continue;
            final int sourceWidth = intValue(handles.imageWidth().invoke(image));
            final int sourceHeight = intValue(handles.imageHeight().invoke(image));
            final Object rawTransform = safeInvoke(handles::entryTransform, entry);
            final AffineTransform affine = rawTransform instanceof AffineTransform t ? t : new AffineTransform();
            final String name = modelImageName(null, image, textureId);
            items.add(buildEditorItem(textureId, name, page.index(), sourceWidth, sourceHeight, affine));
        }
        return List.copyOf(items);
    }

    private List<LiveItemRef> collectPageLayerRefs(final GeneratedTextureAtlasCallSites handles, final LivePage page) {
        if (page.container() == null) return List.of();
        final Object rawChildren = safeInvoke(handles::nativeContainerChildren, page.container());
        if (!(rawChildren instanceof Object[] children) || children.length == 0) return List.of();
        final List<LiveItemRef> refs = new ArrayList<>(children.length);
        for (Object child : children) {
            final Object editLayer = safeInvoke(handles::nativeLayerRefLayer, child);
            if (editLayer == null) continue;
            final Object image = safeInvoke(handles::scaleLockEditLayerImage, editLayer);
            if (image == null) continue;
            final String textureId = imageGuid(handles, image);
            if (textureId == null) continue;
            final Object rawTransform = safeInvoke(handles::nativeLayerRefTransform, child);
            final AffineTransform affine =
                    rawTransform instanceof AffineTransform t ? new AffineTransform(t) : new AffineTransform();
            refs.add(new LiveItemRef(textureId, page, child, editLayer, affine));
        }
        return refs;
    }

    private static void moveLayerRefBetweenPages(final LiveItemRef item, final LivePage targetPage) {
        if (item.page().container() == null || targetPage.container() == null) {
            throw new UnsupportedOperationException("Cannot move model images between pages without live containers");
        }
        invokeTyped(item.page().container(), "removeChild", item.layerRef());
        invokeTyped(targetPage.container(), "addChildRef", item.layerRef());
        if (targetPage.atlas() != null) {
            invokeTyped(item.editLayer(), "setAtlas", targetPage.atlas());
        }
        invokeIfPresent(item.page().container(), "setDirty");
    }

    private static TextureAtlasEditorItem buildEditorItem(
            final String textureId,
            final String name,
            final int pageIndex,
            final int sourceWidth,
            final int sourceHeight,
            final AffineTransform affine) {
        final double x = affine.getTranslateX();
        final double y = affine.getTranslateY();
        final double angleDegrees = Math.toDegrees(Math.atan2(affine.getShearY(), affine.getScaleX()));
        final double scale = extractScale(affine);
        final Rectangle2D bounds = affine.createTransformedShape(
                        new Rectangle2D.Double(0.0, 0.0, sourceWidth, sourceHeight))
                .getBounds2D();
        return new TextureAtlasEditorItem(
                textureId,
                name,
                pageIndex,
                sourceWidth,
                sourceHeight,
                x,
                y,
                angleDegrees,
                scale,
                bounds.getMinX(),
                bounds.getMinY(),
                bounds.getWidth(),
                bounds.getHeight());
    }

    private static double extractScale(final AffineTransform affine) {
        final double scale = Math.sqrt(Math.abs(affine.getDeterminant()));
        return Double.isFinite(scale) && scale > 0.0 ? scale : 1.0;
    }

    private static Object extractPageState(final GeneratedTextureAtlasCallSites handles, final Component tabComponent) {
        if (tabComponent == null) return null;
        for (String methodName : List.of(HOST_PAGE_STATE_PRIMARY_ACCESSOR, HOST_PAGE_STATE_SECONDARY_ACCESSOR)) {
            try {
                final Method method = HostHandleBinder.publicMethod(tabComponent.getClass(), methodName);
                if (method.getParameterCount() != 0) continue;
                final Object candidate = HostHandleBinder.invokeMethod(method, tabComponent);
                if (candidate == null) continue;
                final Object atlas = safeInvoke(handles::statisticsPageStateAtlas, candidate);
                if (atlas != null) return candidate;
            } catch (Exception ignored) {
                // Try next accessor candidate.
            }
        }
        return null;
    }

    private static Method findAutoLayoutMethod(final Object view) {
        for (Method method : view.getClass().getMethods()) {
            if (method.getParameterCount() != 1 || method.getReturnType() != void.class) continue;
            final Class<?> paramType = method.getParameterTypes()[0];
            if (paramType.isPrimitive() || paramType.getName().startsWith("java.")) continue;
            if (hasAutoLayoutSettingsShape(paramType)) {
                return method;
            }
        }
        return null;
    }

    private static boolean hasAutoLayoutSettingsShape(final Class<?> type) {
        boolean hasNoArgCtor = false;
        for (Constructor<?> ctor : type.getConstructors()) {
            if (ctor.getParameterCount() == 0) {
                hasNoArgCtor = true;
                break;
            }
        }
        if (!hasNoArgCtor) return false;
        boolean hasIntSetter = false;
        boolean hasDoubleSetter = false;
        int booleanSetters = 0;
        for (Method method : type.getMethods()) {
            if (method.getReturnType() != void.class || method.getParameterCount() != 1) continue;
            final Class<?> param = method.getParameterTypes()[0];
            if (param == int.class) hasIntSetter = true;
            else if (param == double.class) hasDoubleSetter = true;
            else if (param == boolean.class) booleanSetters++;
        }
        return hasIntSetter && hasDoubleSetter && booleanSetters >= 2;
    }

    private static Object buildAutoLayoutSettings(
            final Class<?> settingsType, final TextureAtlasAutoLayoutOptions options) throws Exception {
        final Object settings = HostHandleBinder.newInstance(HostHandleBinder.publicConstructor(settingsType));
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(settingsType, HOST_AUTO_LAYOUT_MARGIN_SETTER, int.class),
                settings,
                options.margin());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(settingsType, HOST_AUTO_LAYOUT_ALLOW_ROTATION_SETTER, boolean.class),
                settings,
                options.allowRotation());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(settingsType, HOST_AUTO_LAYOUT_BOUNDS_SETTER, boolean.class),
                settings,
                options.useModelImageBounds());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(settingsType, HOST_AUTO_LAYOUT_SCALE_SETTER, double.class),
                settings,
                options.scale());
        return settings;
    }

    private static void repaintView(final Object view) {
        if (view instanceof Component component) {
            component.revalidate();
            component.repaint();
            final JTabbedPane tabs = findTabbedPane(view);
            if (tabs != null) {
                for (int i = 0; i < tabs.getTabCount(); i++) {
                    final Component tab = tabs.getComponentAt(i);
                    if (tab != null) {
                        tab.revalidate();
                        tab.repaint();
                    }
                }
            }
        }
    }

    private static JTabbedPane findTabbedPane(final Object root) {
        if (!(root instanceof Component component)) return null;
        if (component instanceof JTabbedPane tabs) return tabs;
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                final JTabbedPane found = findTabbedPane(child);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JMenuItem findMenuItem(final String actionCommand) {
        for (Window window : Window.getWindows()) {
            if (!window.isShowing() || !(window instanceof JFrame frame)) continue;
            final JMenuBar bar = frame.getJMenuBar();
            if (bar == null) continue;
            for (int index = 0; index < bar.getMenuCount(); index++) {
                final JMenuItem found = findMenuItem(bar.getMenu(index), actionCommand);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JMenuItem findMenuItem(final JMenuItem item, final String actionCommand) {
        if (item == null) return null;
        if (actionCommand.equals(item.getActionCommand())) return item;
        if (item instanceof JMenu menu) {
            for (Component child : menu.getMenuComponents()) {
                if (child instanceof JMenuItem menuItem) {
                    final JMenuItem found = findMenuItem(menuItem, actionCommand);
                    if (found != null) return found;
                }
            }
        }
        return null;
    }

    private static AbstractButton findDialogButton(final Window window, final boolean confirm) {
        if (confirm && window instanceof JDialog dialog) {
            final JRootPane root = dialog.getRootPane();
            if (root != null
                    && root.getDefaultButton() != null
                    && root.getDefaultButton().isShowing()) {
                return root.getDefaultButton();
            }
        }
        final Set<String> targets = confirm ? OK_LABELS : CANCEL_LABELS;
        return findButtonByLabel(window, targets);
    }

    private static AbstractButton findButtonByLabel(final Container container, final Set<String> labels) {
        for (Component child : container.getComponents()) {
            if (child instanceof AbstractButton button && button.isShowing()) {
                final String text = button.getText();
                if (text != null && labels.contains(text.strip().toLowerCase(Locale.ROOT))) {
                    return button;
                }
            }
            if (child instanceof Container nested) {
                final AbstractButton found = findButtonByLabel(nested, labels);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String atlasName(
            final GeneratedTextureAtlasCallSites handles, final Object atlas, final String tabTitle, final int index) {
        if (atlas != null) {
            final Object raw = safeInvoke(handles::atlasName, atlas);
            if (raw instanceof String text && !text.isBlank()) return text.strip();
        }
        if (tabTitle != null && !tabTitle.isBlank()) return tabTitle.strip();
        return "Texture " + index;
    }

    private static String imageGuid(final GeneratedTextureAtlasCallSites handles, final Object image) {
        final Object guid = safeInvoke(handles::imageGuid, image);
        if (guid == null) return null;
        final Object value = safeInvoke(handles::editorModelGuidValue, guid);
        return value instanceof String text && !text.isBlank() ? text.strip() : null;
    }

    private static String modelImageName(final Object editLayer, final Object image, final String fallback) {
        if (editLayer != null) {
            final Object name = invokeIfPresent(editLayer, "getModelImageName$cubism");
            if (name instanceof String text && !text.isBlank()) return text.strip();
        }
        if (image != null) {
            final Object name = invokeIfPresent(image, "getName");
            if (name instanceof String text && !text.isBlank()) return text.strip();
        }
        return fallback;
    }

    private static Object safeInvoke(final Supplier<VerifiedMethodCallSite> callSite, final Object target) {
        try {
            return callSite.get().invoke(target);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Object invokeIfPresent(final Object target, final String methodName) {
        try {
            return HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(target.getClass(), methodName), target);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void invokeTyped(final Object target, final String methodName, final Object arg) {
        try {
            for (Method method : target.getClass().getMethods()) {
                if (!method.getName().equals(methodName) || method.getParameterCount() != 1) continue;
                if (method.getParameterTypes()[0].isInstance(arg)) {
                    HostHandleBinder.invokeMethod(method, target, arg);
                    return;
                }
            }
            throw new IllegalStateException("Method " + methodName + " not found on "
                    + target.getClass().getName());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Failed to invoke " + methodName, failure);
        }
    }

    private Optional<Object> textureManager(final GeneratedTextureAtlasCallSites handles, final Object viewValue) {
        final Object dataModel = safeInvoke(handles::statisticsViewDataModel, viewValue);
        if (dataModel == null) return Optional.empty();
        final Object modelSource = safeInvoke(handles::dataModelModelSource, dataModel);
        if (modelSource == null) return Optional.empty();
        final Object textureManager = safeInvoke(handles::modelSourceTextureManager, modelSource);
        return Optional.ofNullable(textureManager);
    }

    private Optional<TextureAtlasSummary> wholeAtlasSummary(
            final GeneratedTextureAtlasCallSites handles, final Object viewValue) {
        return textureManager(handles, viewValue).map(manager -> {
            final List<?> images = listOrEmpty(handles.textureManagerImages().invoke(manager));
            final List<?> atlases = listOrEmpty(handles.textureManagerAtlases().invoke(manager));
            return new TextureAtlasSummary(images.size(), atlases.size(), sizeDistribution(handles, images));
        });
    }

    private Optional<TextureAtlasSummary> selectedTextureSummary(
            final GeneratedTextureAtlasCallSites handles, final Object viewValue) {
        final Object dataModel = handles.statisticsViewDataModel().invoke(viewValue);
        if (dataModel == null) return Optional.empty();
        final Object pageState = handles.statisticsDataModelCurrentPage().invoke(dataModel);
        if (pageState == null) return Optional.empty();
        final Object atlas = handles.statisticsPageStateAtlas().invoke(pageState);
        if (atlas == null) return Optional.empty();
        final List<?> entries = listOrEmpty(handles.atlasEntries().invoke(atlas));
        return Optional.of(new TextureAtlasSummary(entries.size(), 1, entrySizeDistribution(handles, entries)));
    }

    private List<TextureAtlasSizeBucket> entrySizeDistribution(
            final GeneratedTextureAtlasCallSites handles, final List<?> entries) {
        final List<Object> images = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            final Object image = handles.entryImage().invoke(entry);
            if (image != null) images.add(image);
        }
        return sizeDistribution(handles, images);
    }

    private List<TextureAtlasSizeBucket> sizeDistribution(
            final GeneratedTextureAtlasCallSites handles, final List<?> images) {
        final Map<String, Integer> counts = new LinkedHashMap<>();
        for (Object image : images) {
            final int width = intValue(handles.imageWidth().invoke(image));
            final int height = intValue(handles.imageHeight().invoke(image));
            if (width < 1 || height < 1) continue;
            counts.merge(width + "x" + height, 1, Integer::sum);
        }
        final List<TextureAtlasSizeBucket> buckets = new ArrayList<>(counts.size());
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            final String[] parts = entry.getKey().split("x");
            buckets.add(new TextureAtlasSizeBucket(
                    Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), entry.getValue()));
        }
        return List.copyOf(buckets);
    }

    private static List<?> listOrEmpty(final Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static int intValue(final Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private record LivePage(
            int index,
            String name,
            int width,
            int height,
            boolean selected,
            Object pageState,
            Object atlas,
            Object container) {}

    private record LiveItemRef(
            String textureId, LivePage page, Object layerRef, Object editLayer, AffineTransform transform) {}

    /**
     * Immutable resolver/view pair for one verified host generation.
     *
     * @param generation the generation
     * @param resolver the resolver
     * @param view the view
     */
    public record GenerationBinding(long generation, VerifiedMemberResolver resolver, Object view) {
        /**
         * Creates a new {@code GenerationBinding} instance.
         *
         * @param generation the generation
         * @param resolver the resolver
         * @param view the view
         */
        public GenerationBinding {
            if (generation < 0) throw new IllegalArgumentException("generation must not be negative");
            resolver = Objects.requireNonNull(resolver, "resolver");
            view = Objects.requireNonNull(view, "view");
        }
    }
}
