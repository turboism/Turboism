package dev.turboism.adapter.cubism.textureatlas;

import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.CONTAINER_CHILDREN;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.EDITOR_AFFINE_CREATE;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.IMPL_CONTAINER;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_LAYER;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_SET_TRANSFORM;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_TRANSFORM;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.STATISTICS_DATA_MODEL_CURRENT_PAGE;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.STATISTICS_PAGE_STATE_ATLAS;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasNativeInvocationAdapter.STATISTICS_VIEW_DATA_MODEL;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
public final class RuntimeTextureAtlasEditorSession implements TextureAtlasEditorSession {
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
    private static final String ENTRY_IMAGE = "cubism.texture-atlas.entry.image";
    private static final String ENTRY_TRANSFORM = "cubism.texture-atlas.entry.transform";
    private static final long OPEN_WAIT_TIMEOUT_MS = 8_000L;
    private static final long CLOSE_WAIT_TIMEOUT_MS = 30_000L;
    private static final Set<String> OK_LABELS = Set.of("ok", "确定", "確定", "확인");
    private static final Set<String> CANCEL_LABELS = Set.of("cancel", "取消", "キャンセル", "취소");
    private static final Set<String> DISCARD_CONFIRM_LABELS =
            Set.of("yes", "ok", "discard", "是", "确定", "確定", "はい", "예");

    private final Supplier<GenerationBinding> binding;
    private final Function<Consumer<Object>, Registration> viewBindRegistrar;
    private final long openWaitTimeoutMs;
    private final long closeWaitTimeoutMs;

    /**
     * Creates a session over an atomically captured host generation. The supplier must return
     * {@code null} while no matching resolver and editor view are live.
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
     */
    public static RuntimeTextureAtlasEditorSession unavailable() {
        return new RuntimeTextureAtlasEditorSession(() -> null);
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
        return wholeAtlasSummary(current.resolver(), current.view());
    }

    @Override
    public Optional<TextureAtlasSummary> selectedTexture() {
        final GenerationBinding current = binding.get();
        if (current == null) return Optional.empty();
        return selectedTextureSummary(current.resolver(), current.view());
    }

    @Override
    public List<TextureAtlasEditorPage> pages() {
        final GenerationBinding current = binding.get();
        if (current == null) return List.of();
        final List<LivePage> livePages = collectLivePages(current);
        final List<TextureAtlasEditorPage> result = new ArrayList<>(livePages.size());
        for (LivePage page : livePages) {
            final List<TextureAtlasEditorItem> items = readPageItems(current.resolver(), page);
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
        final List<LivePage> livePages = collectLivePages(current);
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
        final GenerationBinding current = binding.get();
        if (current == null) return -1;
        final List<LivePage> existing = collectLivePages(current);
        if (existing.size() >= 32) {
            throw new IllegalArgumentException("Atlas page count exceeds maximum of 32");
        }
        final String pageName = (name != null && !name.isBlank()) ? name.strip() : "Texture " + existing.size();
        final Object view = current.view();
        final Object dataModel = safeInvoke(current.resolver(), STATISTICS_VIEW_DATA_MODEL, view);
        final Integer direct = invokeAddPage(view, pageName, widthPixels, heightPixels, existing.size());
        if (direct != null) {
            repaintView(view);
            return direct;
        }
        final Integer modelDirect = invokeAddPage(dataModel, pageName, widthPixels, heightPixels, existing.size());
        if (modelDirect != null) {
            repaintView(view);
            return modelDirect;
        }
        final Optional<Object> managerOpt = textureManager(current.resolver(), view);
        if (managerOpt.isEmpty() || dataModel == null) return -1;
        final Object modelSource =
                safeInvoke(current.resolver(), "cubism.texture-atlas.data-model.model-source", dataModel);
        if (modelSource == null) return -1;
        final Object newAtlas = constructAtlas(current.resolver(), modelSource, pageName, widthPixels, heightPixels);
        if (newAtlas == null) return -1;
        final Object rawAtlases =
                safeInvoke(current.resolver(), "cubism.texture-atlas.texture-manager.atlases", managerOpt.get());
        if (!(rawAtlases instanceof List<?> list)) return -1;
        try {
            // Verified host texture-atlas list is narrowed to mutable List<Object>.
            @SuppressWarnings("unchecked")
            final List<Object> mutable = (List<Object>) list;
            mutable.add(newAtlas);
            repaintView(view);
            return mutable.size() - 1;
        } catch (UnsupportedOperationException immutable) {
            return -1;
        }
    }

    @Override
    public boolean deletePage(final int pageIndex) {
        final GenerationBinding current = binding.get();
        if (current == null || pageIndex < 0) return false;
        final List<LivePage> existing = collectLivePages(current);
        if (pageIndex >= existing.size()) return false;
        final Object view = current.view();
        final Object dataModel = safeInvoke(current.resolver(), STATISTICS_VIEW_DATA_MODEL, view);
        final Boolean direct = invokeDeletePage(view, pageIndex);
        if (direct != null) {
            repaintView(view);
            return direct;
        }
        final Boolean modelDirect = invokeDeletePage(dataModel, pageIndex);
        if (modelDirect != null) {
            repaintView(view);
            return modelDirect;
        }
        boolean mutated = false;
        final JTabbedPane tabs = findTabbedPane(view);
        if (tabs != null && pageIndex < tabs.getTabCount()) {
            tabs.removeTabAt(pageIndex);
            mutated = true;
        }
        final Object targetAtlas = existing.get(pageIndex).atlas();
        final Optional<Object> managerOpt = textureManager(current.resolver(), view);
        if (managerOpt.isPresent() && targetAtlas != null) {
            final Object rawAtlases =
                    safeInvoke(current.resolver(), "cubism.texture-atlas.texture-manager.atlases", managerOpt.get());
            if (rawAtlases instanceof List<?> list) {
                try {
                    if (list.remove(targetAtlas)) {
                        mutated = true;
                    }
                } catch (UnsupportedOperationException ignored) {
                    // Tab removal alone succeeded if tabs were present.
                }
            }
        }
        if (mutated) {
            repaintView(view);
        }
        return mutated;
    }

    @Override
    public boolean resizePage(final int pageIndex, final int widthPixels, final int heightPixels) {
        if (widthPixels < 1 || heightPixels < 1 || widthPixels > 16384 || heightPixels > 16384) {
            throw new IllegalArgumentException("Atlas page dimensions must be between 1 and 16384");
        }
        final GenerationBinding current = binding.get();
        if (current == null || pageIndex < 0) return false;
        final List<LivePage> existing = collectLivePages(current);
        if (pageIndex >= existing.size()) return false;
        final Object view = current.view();
        final Object dataModel = safeInvoke(current.resolver(), STATISTICS_VIEW_DATA_MODEL, view);
        final Boolean direct = invokeResizePage(view, pageIndex, widthPixels, heightPixels);
        if (direct != null) {
            repaintView(view);
            return direct;
        }
        final Boolean modelDirect = invokeResizePage(dataModel, pageIndex, widthPixels, heightPixels);
        if (modelDirect != null) {
            repaintView(view);
            return modelDirect;
        }
        final LivePage target = existing.get(pageIndex);
        if (resizeAtlasObject(target.atlas(), widthPixels, heightPixels)
                || resizeAtlasObject(target.pageState(), widthPixels, heightPixels)) {
            if (target.container() != null) {
                invokeIfPresent(target.container(), "setDirty");
            }
            repaintView(view);
            return true;
        }
        return false;
    }

    private static Integer invokeAddPage(
            final Object target, final String name, final int width, final int height, final int previousCount) {
        if (target == null) return null;
        for (String methodName : List.of("addPage", "addTextureAtlas")) {
            try {
                final Method method =
                        ReflectAccess.publicMethod(target.getClass(), methodName, String.class, int.class, int.class);
                final Object result = method.invoke(target, name, width, height);
                if (result instanceof Integer index) return index;
                if (result instanceof Boolean ok) return ok ? previousCount : -1;
                return previousCount;
            } catch (NoSuchMethodException ignored) {
                // Try next method name.
            } catch (Exception failure) {
                throw new IllegalStateException("Failed to invoke " + methodName + ": " + failure, failure);
            }
        }
        return null;
    }

    private static Boolean invokeDeletePage(final Object target, final int pageIndex) {
        if (target == null) return null;
        for (String methodName : List.of("deletePage", "removePage")) {
            try {
                final Method method = ReflectAccess.publicMethod(target.getClass(), methodName, int.class);
                final Object result = method.invoke(target, pageIndex);
                return result instanceof Boolean ok ? ok : Boolean.TRUE;
            } catch (NoSuchMethodException ignored) {
                // Try next method name.
            } catch (Exception failure) {
                throw new IllegalStateException("Failed to invoke " + methodName + ": " + failure, failure);
            }
        }
        return null;
    }

    private static Boolean invokeResizePage(
            final Object target, final int pageIndex, final int width, final int height) {
        if (target == null) return null;
        for (String methodName : List.of("resizePage", "setPageSize")) {
            try {
                final Method method =
                        ReflectAccess.publicMethod(target.getClass(), methodName, int.class, int.class, int.class);
                final Object result = method.invoke(target, pageIndex, width, height);
                return result instanceof Boolean ok ? ok : Boolean.TRUE;
            } catch (NoSuchMethodException ignored) {
                // Try next method name.
            } catch (Exception failure) {
                throw new IllegalStateException("Failed to invoke " + methodName + ": " + failure, failure);
            }
        }
        return null;
    }

    private static Object constructAtlas(
            final VerifiedMemberResolver resolver,
            final Object modelSource,
            final String name,
            final int width,
            final int height) {
        for (String alias : List.of("cubism.texture-atlas.atlas.create", "cubism.editor-model.texture-atlas.create")) {
            try {
                return resolver.construct(alias, modelSource, name, width, height);
            } catch (RuntimeException ignored) {
                // Try next alias.
            }
        }
        return null;
    }

    private static boolean resizeAtlasObject(final Object target, final int width, final int height) {
        if (target == null) return false;
        try {
            final Method setSize = ReflectAccess.publicMethod(target.getClass(), "setSize", int.class, int.class);
            setSize.invoke(target, width, height);
            return true;
        } catch (NoSuchMethodException ignored) {
            // Try separate width/height setters.
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to resize texture atlas page: " + failure, failure);
        }
        try {
            final Method setWidth = ReflectAccess.publicMethod(target.getClass(), "setWidth", int.class);
            final Method setHeight = ReflectAccess.publicMethod(target.getClass(), "setHeight", int.class);
            setWidth.invoke(target, width);
            setHeight.invoke(target, height);
            return true;
        } catch (NoSuchMethodException ignored) {
            return false;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to resize texture atlas page: " + failure, failure);
        }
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
            layoutMethod.invoke(view, settings);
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
        final List<LivePage> livePages = collectLivePages(current);
        if (livePages.isEmpty()) {
            throw new UnsupportedOperationException("No live texture pages are available in the editor");
        }
        final Map<String, LiveItemRef> byTextureId = new LinkedHashMap<>();
        for (LivePage page : livePages) {
            for (LiveItemRef itemRef : collectPageLayerRefs(resolver, page)) {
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
            final Object editorAffine = resolver.construct(EDITOR_AFFINE_CREATE, nextAffine);
            resolver.invoke(LAYER_REF_SET_TRANSFORM, existing.layerRef(), editorAffine);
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

    private List<LivePage> collectLivePages(final GenerationBinding current) {
        final VerifiedMemberResolver resolver = current.resolver();
        final Object view = current.view();
        final JTabbedPane tabs = findTabbedPane(view);
        if (tabs != null && tabs.getTabCount() > 0) {
            final int selectedIndex = tabs.getSelectedIndex();
            final List<LivePage> pages = new ArrayList<>(tabs.getTabCount());
            for (int index = 0; index < tabs.getTabCount(); index++) {
                final Component tabComponent = tabs.getComponentAt(index);
                final Object pageState = extractPageState(resolver, tabComponent);
                if (pageState == null) continue;
                final Object atlas = resolver.invoke(STATISTICS_PAGE_STATE_ATLAS, pageState);
                final Object container = safeInvoke(resolver, IMPL_CONTAINER, pageState);
                final String name = atlasName(resolver, atlas, tabs.getTitleAt(index), index);
                final int width = atlas != null ? intValue(resolver.invoke(ATLAS_WIDTH, atlas)) : 0;
                final int height = atlas != null ? intValue(resolver.invoke(ATLAS_HEIGHT, atlas)) : 0;
                pages.add(
                        new LivePage(index, name, width, height, index == selectedIndex, pageState, atlas, container));
            }
            if (!pages.isEmpty()) return pages;
        }
        final Object dataModel = resolver.invoke(STATISTICS_VIEW_DATA_MODEL, view);
        if (dataModel == null) return List.of();
        final Object currentPageState = resolver.invoke(STATISTICS_DATA_MODEL_CURRENT_PAGE, dataModel);
        final Object currentAtlas =
                currentPageState == null ? null : resolver.invoke(STATISTICS_PAGE_STATE_ATLAS, currentPageState);
        final Optional<Object> manager = textureManager(resolver, view);
        if (manager.isEmpty()) {
            if (currentAtlas == null) return List.of();
            final Object container = safeInvoke(resolver, IMPL_CONTAINER, currentPageState);
            final String name = atlasName(resolver, currentAtlas, null, 0);
            final Object rawW = safeInvoke(resolver, ATLAS_WIDTH, currentAtlas);
            final Object rawH = safeInvoke(resolver, ATLAS_HEIGHT, currentAtlas);
            return List.of(new LivePage(
                    0,
                    name,
                    rawW != null ? intValue(rawW) : 0,
                    rawH != null ? intValue(rawH) : 0,
                    true,
                    currentPageState,
                    currentAtlas,
                    container));
        }
        final List<?> atlases =
                listOrEmpty(resolver.invoke("cubism.texture-atlas.texture-manager.atlases", manager.get()));
        final List<LivePage> pages = new ArrayList<>(atlases.size());
        for (int index = 0; index < atlases.size(); index++) {
            final Object atlas = atlases.get(index);
            final boolean selected = atlas == currentAtlas;
            final Object pageState = selected ? currentPageState : null;
            final Object container = pageState == null ? null : safeInvoke(resolver, IMPL_CONTAINER, pageState);
            final String name = atlasName(resolver, atlas, null, index);
            final int width = intValue(resolver.invoke(ATLAS_WIDTH, atlas));
            final int height = intValue(resolver.invoke(ATLAS_HEIGHT, atlas));
            pages.add(new LivePage(index, name, width, height, selected, pageState, atlas, container));
        }
        return pages;
    }

    private List<TextureAtlasEditorItem> readPageItems(final VerifiedMemberResolver resolver, final LivePage page) {
        final List<LiveItemRef> layerRefs = collectPageLayerRefs(resolver, page);
        if (!layerRefs.isEmpty()) {
            final List<TextureAtlasEditorItem> items = new ArrayList<>(layerRefs.size());
            for (LiveItemRef ref : layerRefs) {
                final Object image = resolver.invoke(EDIT_LAYER_IMAGE, ref.editLayer());
                if (image == null) continue;
                final int sourceWidth = intValue(resolver.invoke(IMAGE_WIDTH, image));
                final int sourceHeight = intValue(resolver.invoke(IMAGE_HEIGHT, image));
                final String name = modelImageName(ref.editLayer(), image, ref.textureId());
                items.add(buildEditorItem(
                        ref.textureId(), name, page.index(), sourceWidth, sourceHeight, ref.transform()));
            }
            return List.copyOf(items);
        }
        if (page.atlas() == null) return List.of();
        final List<?> entries = listOrEmpty(resolver.invoke(ATLAS_ENTRIES, page.atlas()));
        final List<TextureAtlasEditorItem> items = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            final Object image = resolver.invoke(ENTRY_IMAGE, entry);
            if (image == null) continue;
            final String textureId = imageGuid(resolver, image);
            if (textureId == null) continue;
            final int sourceWidth = intValue(resolver.invoke(IMAGE_WIDTH, image));
            final int sourceHeight = intValue(resolver.invoke(IMAGE_HEIGHT, image));
            final Object rawTransform = safeInvoke(resolver, ENTRY_TRANSFORM, entry);
            final AffineTransform affine = rawTransform instanceof AffineTransform t ? t : new AffineTransform();
            final String name = modelImageName(null, image, textureId);
            items.add(buildEditorItem(textureId, name, page.index(), sourceWidth, sourceHeight, affine));
        }
        return List.copyOf(items);
    }

    private List<LiveItemRef> collectPageLayerRefs(final VerifiedMemberResolver resolver, final LivePage page) {
        if (page.container() == null) return List.of();
        final Object rawChildren = safeInvoke(resolver, CONTAINER_CHILDREN, page.container());
        if (!(rawChildren instanceof Object[] children) || children.length == 0) return List.of();
        final List<LiveItemRef> refs = new ArrayList<>(children.length);
        for (Object child : children) {
            final Object editLayer = safeInvoke(resolver, LAYER_REF_LAYER, child);
            if (editLayer == null) continue;
            final Object image = safeInvoke(resolver, EDIT_LAYER_IMAGE, editLayer);
            if (image == null) continue;
            final String textureId = imageGuid(resolver, image);
            if (textureId == null) continue;
            final Object rawTransform = safeInvoke(resolver, LAYER_REF_TRANSFORM, child);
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

    private static Object extractPageState(final VerifiedMemberResolver resolver, final Component tabComponent) {
        if (tabComponent == null) return null;
        for (String methodName : List.of(HOST_PAGE_STATE_PRIMARY_ACCESSOR, HOST_PAGE_STATE_SECONDARY_ACCESSOR)) {
            try {
                final Method method = ReflectAccess.publicMethod(tabComponent.getClass(), methodName);
                if (method.getParameterCount() != 0) continue;
                final Object candidate = method.invoke(tabComponent);
                if (candidate == null) continue;
                final Object atlas = safeInvoke(resolver, STATISTICS_PAGE_STATE_ATLAS, candidate);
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
        final Object settings = ReflectAccess.publicConstructor(settingsType).newInstance();
        ReflectAccess.publicMethod(settingsType, HOST_AUTO_LAYOUT_MARGIN_SETTER, int.class)
                .invoke(settings, options.margin());
        ReflectAccess.publicMethod(settingsType, HOST_AUTO_LAYOUT_ALLOW_ROTATION_SETTER, boolean.class)
                .invoke(settings, options.allowRotation());
        ReflectAccess.publicMethod(settingsType, HOST_AUTO_LAYOUT_BOUNDS_SETTER, boolean.class)
                .invoke(settings, options.useModelImageBounds());
        ReflectAccess.publicMethod(settingsType, HOST_AUTO_LAYOUT_SCALE_SETTER, double.class)
                .invoke(settings, options.scale());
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
            final VerifiedMemberResolver resolver, final Object atlas, final String tabTitle, final int index) {
        if (atlas != null) {
            final Object raw = safeInvoke(resolver, ATLAS_NAME, atlas);
            if (raw instanceof String text && !text.isBlank()) return text.strip();
        }
        if (tabTitle != null && !tabTitle.isBlank()) return tabTitle.strip();
        return "Texture " + index;
    }

    private static String imageGuid(final VerifiedMemberResolver resolver, final Object image) {
        final Object guid = safeInvoke(resolver, IMAGE_GUID, image);
        if (guid == null) return null;
        final Object value = safeInvoke(resolver, GUID_VALUE, guid);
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

    private static Object safeInvoke(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        try {
            return resolver.invoke(alias, target);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Object invokeIfPresent(final Object target, final String methodName) {
        try {
            return ReflectAccess.publicMethod(target.getClass(), methodName).invoke(target);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void invokeTyped(final Object target, final String methodName, final Object arg) {
        try {
            for (Method method : target.getClass().getMethods()) {
                if (!method.getName().equals(methodName) || method.getParameterCount() != 1) continue;
                if (method.getParameterTypes()[0].isInstance(arg)) {
                    method.invoke(target, arg);
                    return;
                }
            }
            throw new IllegalStateException("Method " + methodName + " not found on "
                    + target.getClass().getName());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Failed to invoke " + methodName, failure);
        }
    }

    private Optional<Object> textureManager(final VerifiedMemberResolver selected, final Object viewValue) {
        final Object dataModel = safeInvoke(selected, STATISTICS_VIEW_DATA_MODEL, viewValue);
        if (dataModel == null) return Optional.empty();
        final Object modelSource = safeInvoke(selected, "cubism.texture-atlas.data-model.model-source", dataModel);
        if (modelSource == null) return Optional.empty();
        final Object textureManager =
                safeInvoke(selected, "cubism.texture-atlas.model-source.texture-manager", modelSource);
        return Optional.ofNullable(textureManager);
    }

    private Optional<TextureAtlasSummary> wholeAtlasSummary(
            final VerifiedMemberResolver selected, final Object viewValue) {
        return textureManager(selected, viewValue).map(manager -> {
            final List<?> images = listOrEmpty(selected.invoke("cubism.texture-atlas.texture-manager.images", manager));
            final List<?> atlases =
                    listOrEmpty(selected.invoke("cubism.texture-atlas.texture-manager.atlases", manager));
            return new TextureAtlasSummary(images.size(), atlases.size(), sizeDistribution(selected, images));
        });
    }

    private Optional<TextureAtlasSummary> selectedTextureSummary(
            final VerifiedMemberResolver selected, final Object viewValue) {
        final Object dataModel = selected.invoke(STATISTICS_VIEW_DATA_MODEL, viewValue);
        if (dataModel == null) return Optional.empty();
        final Object pageState = selected.invoke(STATISTICS_DATA_MODEL_CURRENT_PAGE, dataModel);
        if (pageState == null) return Optional.empty();
        final Object atlas = selected.invoke(STATISTICS_PAGE_STATE_ATLAS, pageState);
        if (atlas == null) return Optional.empty();
        final List<?> entries = listOrEmpty(selected.invoke(ATLAS_ENTRIES, atlas));
        return Optional.of(new TextureAtlasSummary(entries.size(), 1, entrySizeDistribution(selected, entries)));
    }

    private List<TextureAtlasSizeBucket> entrySizeDistribution(
            final VerifiedMemberResolver selected, final List<?> entries) {
        final List<Object> images = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            final Object image = selected.invoke(ENTRY_IMAGE, entry);
            if (image != null) images.add(image);
        }
        return sizeDistribution(selected, images);
    }

    private List<TextureAtlasSizeBucket> sizeDistribution(final VerifiedMemberResolver selected, final List<?> images) {
        final Map<String, Integer> counts = new LinkedHashMap<>();
        for (Object image : images) {
            final int width = intValue(selected.invoke(IMAGE_WIDTH, image));
            final int height = intValue(selected.invoke(IMAGE_HEIGHT, image));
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

    /** Immutable resolver/view pair for one verified host generation. */
    public record GenerationBinding(long generation, VerifiedMemberResolver resolver, Object view) {
        public GenerationBinding {
            if (generation < 0) throw new IllegalArgumentException("generation must not be negative");
            resolver = Objects.requireNonNull(resolver, "resolver");
            view = Objects.requireNonNull(view, "view");
        }
    }
}
