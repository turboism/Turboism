package dev.turboism.adapter.cubism.optimization.clipmaskpicker;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.LayoutManager;
import java.awt.LayoutManager2;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentListener;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreeCellRenderer;

/**
 * Runtime bridge for the Clipping Mask object-picker tree popup.
 *
 * <p>Enables fixed-height large-model layout on the popup {@code JTree}, skips redundant
 * {@code setExpanded} calls on leaf nodes, and loads uncached 16px ArtMesh thumbnails
 * asynchronously off the EDT while displaying a fixed-size placeholder.</p>
 */
public final class ClipMaskPickerBridge implements AutoCloseable {

    /** System-properties slot key for the tree-created callback. */
    public static final String TREE_INIT_SLOT_KEY = "turboism.clipMaskPicker.treeInit.v1";

    /** System-properties slot key for the non-blocking icon16 resolver callback. */
    public static final String ICON_SLOT_KEY = "turboism.clipMaskPicker.icon.v1";

    private static final int THUMBNAIL_SIZE_PX = 16;
    private static final int PLACEHOLDER_BORDER_ALPHA = 72;
    private static final int PLACEHOLDER_FILL_ALPHA = 28;
    private static final int PLACEHOLDER_GRAY = 140;
    private static final int MAX_WORKERS = 2;
    private static final int WORKER_QUEUE_CAPACITY = 4;
    private static final int MAX_PENDING_TASKS = 512;
    private static final int MIN_LAYOUT_DIMENSION_PX = 1;
    private static final float DEFAULT_LAYOUT_ALIGNMENT = 0.5f;
    private static final long TOGGLE_TRIGGER_WINDOW_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    private static final String WORKER_THREAD_PREFIX = "turboism-mask-thumb";

    private static final Icon PLACEHOLDER_SWING_ICON = new PlaceholderIcon();

    private final MethodHandle cTreeGetJTree;
    private final Class<?> artMeshSourceType;
    private final Field artMeshIcon16Field;
    private final MethodHandle artMeshSetIcon16;
    private final MethodHandle artMeshGetTexture;
    private final Class<?> gTexture2DType;
    private final MethodHandle gTexture2DGetSrcImageResource;
    private final MethodHandle imageResourceGetImage;
    private final MethodHandle writableImageGetJImage;
    private final Object thumbnailHelperInstance;
    private final MethodHandle thumbnailHelperGenerate;
    private final MethodHandle cImageIconCtor;
    private final MethodHandle cImageIconGetJFilledBgIcon;
    private final MethodHandle controllableGetIcon16;
    private final Object placeholderCIcon;

    private final MethodHandle treeInitHandle;
    private final MethodHandle iconHandle;

    private final Set<Object> inFlightSources =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private final ConcurrentLinkedDeque<ThumbnailRequest> pendingQueue = new ConcurrentLinkedDeque<>();
    private final AtomicInteger pendingCount = new AtomicInteger();
    private final ConcurrentLinkedQueue<ReadyThumbnail> readyQueue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean flushScheduled = new AtomicBoolean();
    private final AtomicInteger activeWorkers = new AtomicInteger();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean awtListenerInstalled = new AtomicBoolean();
    private final int workerCount;
    private final ExecutorService executor;
    private final PopupToggleController toggleController = new PopupToggleController();

    /**
     * Resolves all reviewed host handles against {@code hostLoader}.
     *
     * @param hostLoader admitted host class loader
     * @param target reviewed target descriptors for the active Cubism version
     * @throws ReflectiveOperationException when any reviewed host member cannot be resolved
     */
    public ClipMaskPickerBridge(final ClassLoader hostLoader, final ClipMaskPickerTarget target)
            throws ReflectiveOperationException {
        this(
                hostLoader,
                target,
                Math.min(MAX_WORKERS, Math.max(1, Runtime.getRuntime().availableProcessors() / 2)));
    }

    ClipMaskPickerBridge(final ClassLoader hostLoader, final ClipMaskPickerTarget target, final int workerCount)
            throws ReflectiveOperationException {
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(target, "target");

        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final Class<?> cTreeType = load(hostLoader, ClipMaskPickerTarget.CTREE_OWNER);
        final Class<?> controllableType = load(hostLoader, ClipMaskPickerTarget.CONTROLLABLE_SOURCE_OWNER);
        this.artMeshSourceType = load(hostLoader, ClipMaskPickerTarget.ART_MESH_SOURCE_OWNER);
        this.gTexture2DType = load(hostLoader, ClipMaskPickerTarget.GTEXTURE2D_OWNER);
        final Class<?> imageResourceType = load(hostLoader, ClipMaskPickerTarget.IMAGE_RESOURCE_OWNER);
        final Class<?> writableImageType = load(hostLoader, ClipMaskPickerTarget.WRITABLE_IMAGE_OWNER);
        final Class<?> thumbHelperType = load(hostLoader, ClipMaskPickerTarget.THUMBNAIL_HELPER_OWNER);
        final Class<?> cIconType = load(hostLoader, ClipMaskPickerTarget.CICON_OWNER);
        final Class<?> cImageIconType = load(hostLoader, ClipMaskPickerTarget.CIMAGE_ICON_OWNER);

        this.cTreeGetJTree = unreflectMethod(lookup, cTreeType, ClipMaskPickerTarget.CTREE_GET_JTREE_METHOD);
        this.controllableGetIcon16 = unreflectMethod(lookup, controllableType, ClipMaskPickerTarget.GET_ICON16_METHOD);

        this.artMeshIcon16Field =
                HostHandleBinder.declaredField(this.artMeshSourceType, ClipMaskPickerTarget.ART_MESH_ICON16_FIELD);
        this.artMeshIcon16Field.setAccessible(true);
        this.artMeshSetIcon16 =
                unreflectMethod(lookup, this.artMeshSourceType, ClipMaskPickerTarget.SET_ICON16_METHOD, cImageIconType);
        this.artMeshGetTexture =
                unreflectMethod(lookup, this.artMeshSourceType, ClipMaskPickerTarget.GET_TEXTURE_METHOD);
        this.gTexture2DGetSrcImageResource =
                unreflectMethod(lookup, this.gTexture2DType, ClipMaskPickerTarget.GET_SRC_IMAGE_RESOURCE_METHOD);
        this.imageResourceGetImage = unreflectMethod(lookup, imageResourceType, ClipMaskPickerTarget.GET_IMAGE_METHOD);
        this.writableImageGetJImage =
                unreflectMethod(lookup, writableImageType, ClipMaskPickerTarget.GET_JIMAGE_METHOD);

        final Field helperField =
                HostHandleBinder.declaredField(thumbHelperType, ClipMaskPickerTarget.THUMBNAIL_HELPER_INSTANCE_FIELD);
        helperField.setAccessible(true);
        this.thumbnailHelperInstance = Objects.requireNonNull(helperField.get(null), "thumbnailHelperInstance");
        this.thumbnailHelperGenerate = unreflectMethod(
                lookup,
                thumbHelperType,
                ClipMaskPickerTarget.THUMBNAIL_HELPER_METHOD,
                this.artMeshSourceType,
                int.class);

        final Constructor<?> cImageIconConstructor =
                HostHandleBinder.declaredConstructorMember(cImageIconType, writableImageType);
        cImageIconConstructor.setAccessible(true);
        this.cImageIconCtor = lookup.unreflectConstructor(cImageIconConstructor);
        this.cImageIconGetJFilledBgIcon =
                unreflectMethod(lookup, cImageIconType, ClipMaskPickerTarget.GET_JFILLED_BG_ICON_METHOD);

        final Constructor<?> cIconConstructor = HostHandleBinder.declaredConstructorMember(cIconType, Icon.class);
        cIconConstructor.setAccessible(true);
        this.placeholderCIcon = HostHandleBinder.newInstance(cIconConstructor, PLACEHOLDER_SWING_ICON);

        this.workerCount = Math.min(MAX_WORKERS, Math.max(1, workerCount));
        this.executor = RuntimeThreads.fixedLane(
                this.workerCount, WORKER_QUEUE_CAPACITY, RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX));

        this.treeInitHandle = lookup.findVirtual(
                        ClipMaskPickerBridge.class, "onTreeCreated", MethodType.methodType(void.class, Object.class))
                .bindTo(this);
        this.iconHandle = lookup.findVirtual(
                        ClipMaskPickerBridge.class,
                        "resolveIcon16",
                        MethodType.methodType(Object.class, Object.class, Object.class))
                .bindTo(this);
    }

    /** Publishes all bridge handles into {@link System#getProperties()}. */
    public void install() {
        HostSlotRegistry.put(TREE_INIT_SLOT_KEY, treeInitHandle);
        HostSlotRegistry.put(ICON_SLOT_KEY, iconHandle);
        if (awtListenerInstalled.compareAndSet(false, true)) {
            Toolkit.getDefaultToolkit().addAWTEventListener(toggleController, AWTEvent.MOUSE_EVENT_MASK);
        }
    }

    @Override
    public void close() {
        closed.set(true);
        if (awtListenerInstalled.compareAndSet(true, false)) {
            Toolkit.getDefaultToolkit().removeAWTEventListener(toggleController);
        }
        toggleController.reset();
        HostSlotRegistry.remove(TREE_INIT_SLOT_KEY, treeInitHandle);
        HostSlotRegistry.remove(ICON_SLOT_KEY, iconHandle);
        pendingQueue.clear();
        pendingCount.set(0);
        readyQueue.clear();
        inFlightSources.clear();
        executor.shutdownNow();
    }

    /** Configures fixed-height large-model mode on the popup {@code JTree}. */
    void onTreeCreated(final Object cTree) {
        if (cTree == null || closed.get()) {
            return;
        }
        try {
            final Object jTreeObj = cTreeGetJTree.invoke(cTree);
            if (jTreeObj instanceof JTree jTree) {
                jTree.setLargeModel(true);
                guardRendererLayout(jTree);
                toggleController.registerPopupForTree(jTree);
            }
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
        }
    }

    /** Routes a synthetic or AWT mouse event to the popup toggle controller. */
    void handleToggleMouseEvent(final MouseEvent event) {
        toggleController.eventDispatched(event);
    }

    /** Registers a popup handle directly for headless toggle verification. */
    void registerPopupForToggleTest(final Object popupToken, final BooleanSupplier showing, final Runnable dismount) {
        toggleController.registerPopup(popupToken, popup -> showing.getAsBoolean(), popup -> dismount.run());
    }

    /** Signals popup deactivation directly for headless toggle verification. */
    void notifyPopupDeactivatedForToggleTest(final Object popupToken) {
        toggleController.onPopupDeactivated(popupToken);
    }

    /** Signals popup closure directly for headless toggle verification. */
    void notifyPopupClosedForToggleTest(final Object popupToken) {
        toggleController.onPopupClosed(popupToken);
    }

    /**
     * Prevents {@code FixedHeightLayoutCache.getBounds} from collapsing renderer child bounds to
     * zero during click hit-testing.
     */
    private static void guardRendererLayout(final JTree jTree) {
        final TreeCellRenderer renderer = jTree.getCellRenderer();
        if (!(renderer instanceof Container container)) {
            return;
        }
        final LayoutManager current = container.getLayout();
        if (current == null || current instanceof NonZeroSizeLayout) {
            return;
        }
        container.setLayout(new NonZeroSizeLayout(current));
    }

    /**
     * Returns the cached 16px ArtMesh icon immediately when present, or returns a fixed-size
     * placeholder and schedules asynchronous thumbnail generation.
     */
    Object resolveIcon16(final Object source, final Object treeObj) {
        if (source == null) {
            return null;
        }
        if (closed.get() || !artMeshSourceType.isInstance(source)) {
            return invokeNativeGetIcon16(source);
        }
        try {
            final Object cached = artMeshIcon16Field.get(source);
            if (cached != null) {
                return cached;
            }
            if (treeObj instanceof JTree jTree) {
                enqueueThumbnail(source, jTree);
                return placeholderCIcon;
            }
            return invokeNativeGetIcon16(source);
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return invokeNativeGetIcon16(source);
        }
    }

    private Object invokeNativeGetIcon16(final Object source) {
        try {
            return controllableGetIcon16.invoke(source);
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return null;
        }
    }

    private void enqueueThumbnail(final Object artMeshSource, final JTree tree) {
        if (closed.get()) {
            return;
        }
        if (!inFlightSources.add(artMeshSource)) {
            return;
        }
        // Push to head (LIFO) so rows currently inside the viewport render before scrolled-past rows.
        pendingQueue.addFirst(new ThumbnailRequest(artMeshSource, new WeakReference<>(tree)));
        pendingCount.incrementAndGet();
        while (pendingCount.get() > MAX_PENDING_TASKS) {
            final ThumbnailRequest dropped = pendingQueue.pollLast();
            if (dropped == null) {
                break;
            }
            pendingCount.decrementAndGet();
            inFlightSources.remove(dropped.source());
        }
        scheduleWorkerIfNeeded();
    }

    private void scheduleWorkerIfNeeded() {
        while (!closed.get()) {
            final int current = activeWorkers.get();
            if (current >= workerCount) {
                return;
            }
            if (activeWorkers.compareAndSet(current, current + 1)) {
                try {
                    executor.execute(this::drainPendingRequests);
                } catch (final RuntimeException rejected) {
                    activeWorkers.decrementAndGet();
                }
                return;
            }
        }
    }

    private void drainPendingRequests() {
        try {
            while (!closed.get()) {
                final ThumbnailRequest request = pendingQueue.pollFirst();
                if (request == null) {
                    return;
                }
                pendingCount.decrementAndGet();
                processRequest(request);
            }
        } finally {
            activeWorkers.decrementAndGet();
            if (!closed.get() && !pendingQueue.isEmpty()) {
                scheduleWorkerIfNeeded();
            }
        }
    }

    private void processRequest(final ThumbnailRequest request) {
        final Object source = request.source();
        try {
            if (artMeshIcon16Field.get(source) != null) {
                return;
            }
            ensureTextureImageDecoded(source);
            final Object writableThumb =
                    thumbnailHelperGenerate.invoke(thumbnailHelperInstance, source, THUMBNAIL_SIZE_PX);
            if (writableThumb == null) {
                return;
            }
            final Object imageIcon = cImageIconCtor.invoke(writableThumb);
            cImageIconGetJFilledBgIcon.invoke(imageIcon);
            readyQueue.add(new ReadyThumbnail(source, imageIcon, request.treeRef()));
            scheduleEdtFlush();
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
        } finally {
            inFlightSources.remove(source);
        }
    }

    private void ensureTextureImageDecoded(final Object artMeshSource) throws Throwable {
        final Object texture = artMeshGetTexture.invoke(artMeshSource);
        if (!gTexture2DType.isInstance(texture)) {
            return;
        }
        final Object imageResource = gTexture2DGetSrcImageResource.invoke(texture);
        if (imageResource == null) {
            return;
        }
        final Object writableImage = imageResourceGetImage.invoke(imageResource);
        if (writableImage == null) {
            return;
        }
        // Serialize lazy preloadedBytes decoding on shared source textures.
        synchronized (writableImage) {
            writableImageGetJImage.invoke(writableImage);
        }
    }

    private void scheduleEdtFlush() {
        if (closed.get() || !flushScheduled.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(this::flushReadyOnEdt);
    }

    private void flushReadyOnEdt() {
        flushScheduled.set(false);
        if (closed.get()) {
            readyQueue.clear();
            return;
        }
        final Set<JTree> treesToRepaint = Collections.newSetFromMap(new IdentityHashMap<>());
        ReadyThumbnail item;
        while ((item = readyQueue.poll()) != null) {
            try {
                if (artMeshIcon16Field.get(item.source()) == null) {
                    artMeshSetIcon16.invoke(item.source(), item.icon());
                }
            } catch (final Throwable t) {
                FatalErrors.rethrowIfFatal(t);
            }
            final JTree tree = item.treeRef().get();
            if (tree != null && tree.isShowing()) {
                treesToRepaint.add(tree);
            }
        }
        for (final JTree tree : treesToRepaint) {
            tree.repaint();
        }
        if (!readyQueue.isEmpty()) {
            scheduleEdtFlush();
        }
    }

    private static Class<?> load(final ClassLoader loader, final String internalName) throws ClassNotFoundException {
        return HostClassCache.load(loader, internalName.replace('/', '.'), false);
    }

    private static MethodHandle unreflectMethod(
            final MethodHandles.Lookup lookup,
            final Class<?> owner,
            final String name,
            final Class<?>... parameterTypes)
            throws ReflectiveOperationException {
        Method method;
        try {
            method = HostHandleBinder.declaredMethodMember(owner, name, parameterTypes);
        } catch (final NoSuchMethodException ignored) {
            method = HostHandleBinder.publicMethod(owner, name, parameterTypes);
        }
        method.setAccessible(true);
        return lookup.unreflect(method);
    }

    private record ThumbnailRequest(Object source, WeakReference<JTree> treeRef) {}

    private record ReadyThumbnail(Object source, Object icon, WeakReference<JTree> treeRef) {}

    private static final class PlaceholderIcon implements Icon {

        private static final Color FILL =
                new Color(PLACEHOLDER_GRAY, PLACEHOLDER_GRAY, PLACEHOLDER_GRAY, PLACEHOLDER_FILL_ALPHA);
        private static final Color BORDER =
                new Color(PLACEHOLDER_GRAY, PLACEHOLDER_GRAY, PLACEHOLDER_GRAY, PLACEHOLDER_BORDER_ALPHA);

        @Override
        public void paintIcon(final Component component, final Graphics graphics, final int x, final int y) {
            graphics.setColor(FILL);
            graphics.fillRect(x + 1, y + 1, THUMBNAIL_SIZE_PX - 2, THUMBNAIL_SIZE_PX - 2);
            graphics.setColor(BORDER);
            graphics.drawRect(x, y, THUMBNAIL_SIZE_PX - 1, THUMBNAIL_SIZE_PX - 1);
        }

        @Override
        public int getIconWidth() {
            return THUMBNAIL_SIZE_PX;
        }

        @Override
        public int getIconHeight() {
            return THUMBNAIL_SIZE_PX;
        }
    }

    /**
     * Preserves child bounds when Swing validates a zero-sized cell renderer during
     * {@code FixedHeightLayoutCache} measurement.
     */
    private static final class NonZeroSizeLayout implements LayoutManager2 {

        private final LayoutManager delegate;

        NonZeroSizeLayout(final LayoutManager delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public void addLayoutComponent(final String name, final Component comp) {
            delegate.addLayoutComponent(name, comp);
        }

        @Override
        public void addLayoutComponent(final Component comp, final Object constraints) {
            if (delegate instanceof LayoutManager2 layout2) {
                layout2.addLayoutComponent(comp, constraints);
            } else {
                delegate.addLayoutComponent(constraints instanceof String key ? key : null, comp);
            }
        }

        @Override
        public void removeLayoutComponent(final Component comp) {
            delegate.removeLayoutComponent(comp);
        }

        @Override
        public Dimension preferredLayoutSize(final Container parent) {
            return delegate.preferredLayoutSize(parent);
        }

        @Override
        public Dimension minimumLayoutSize(final Container parent) {
            return delegate.minimumLayoutSize(parent);
        }

        @Override
        public Dimension maximumLayoutSize(final Container target) {
            if (delegate instanceof LayoutManager2 layout2) {
                return layout2.maximumLayoutSize(target);
            }
            return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE);
        }

        @Override
        public float getLayoutAlignmentX(final Container target) {
            if (delegate instanceof LayoutManager2 layout2) {
                return layout2.getLayoutAlignmentX(target);
            }
            return DEFAULT_LAYOUT_ALIGNMENT;
        }

        @Override
        public float getLayoutAlignmentY(final Container target) {
            if (delegate instanceof LayoutManager2 layout2) {
                return layout2.getLayoutAlignmentY(target);
            }
            return DEFAULT_LAYOUT_ALIGNMENT;
        }

        @Override
        public void invalidateLayout(final Container target) {
            if (delegate instanceof LayoutManager2 layout2) {
                layout2.invalidateLayout(target);
            }
        }

        @Override
        public void layoutContainer(final Container parent) {
            if (parent.getWidth() < MIN_LAYOUT_DIMENSION_PX || parent.getHeight() < MIN_LAYOUT_DIMENSION_PX) {
                return;
            }
            delegate.layoutContainer(parent);
        }
    }

    /**
     * Converts clicking the opener button while the picker popup is visible into a clean close
     * instead of a deactivate-and-reopen flicker.
     */
    private static final class PopupToggleController implements AWTEventListener {

        private static final WeakReference<Object> EMPTY_POPUP_REF = new WeakReference<>(null);
        private static final WeakReference<AbstractButton> EMPTY_BUTTON_REF = new WeakReference<>(null);
        private static final Predicate<Object> NEVER_SHOWING = popup -> false;
        private static final Consumer<Object> NOOP_DISPOSE = popup -> {};
        private static final Predicate<Object> WINDOW_SHOWING =
                popup -> popup instanceof Window window && window.isShowing();
        private static final Consumer<Object> WINDOW_DISPOSE = popup -> {
            if (popup instanceof Window window) {
                window.dispose();
            }
        };

        private final PopupLifecycleListener popupLifecycleListener = new PopupLifecycleListener(this);

        private WeakReference<AbstractButton> lastReleasedButton = EMPTY_BUTTON_REF;
        private long lastReleasedAtNanos;

        private WeakReference<Object> activePopup = EMPTY_POPUP_REF;
        private Predicate<Object> activePopupShowing = NEVER_SHOWING;
        private Consumer<Object> activePopupDispose = NOOP_DISPOSE;
        private WeakReference<AbstractButton> activeToggleButton = EMPTY_BUTTON_REF;

        private WeakReference<AbstractButton> dismissedToggleButton = EMPTY_BUTTON_REF;
        private long dismissedAtNanos;

        private WeakReference<AbstractButton> swallowingToggleButton = EMPTY_BUTTON_REF;

        void reset() {
            lastReleasedButton = EMPTY_BUTTON_REF;
            lastReleasedAtNanos = 0L;
            clearActivePopup();
            dismissedToggleButton = EMPTY_BUTTON_REF;
            dismissedAtNanos = 0L;
            swallowingToggleButton = EMPTY_BUTTON_REF;
        }

        void registerPopupForTree(final JTree tree) {
            final Window popupWindow = SwingUtilities.getWindowAncestor(tree);
            if (popupWindow == null) {
                return;
            }
            registerPopup(popupWindow, WINDOW_SHOWING, WINDOW_DISPOSE);
            ensureLifecycleListenersAttached(popupWindow);
        }

        void registerPopup(
                final Object popupToken, final Predicate<Object> showing, final Consumer<Object> disposeAction) {
            final AbstractButton opener = resolveRecentOpenerButton();
            activePopup = new WeakReference<>(popupToken);
            activePopupShowing = showing;
            activePopupDispose = disposeAction;
            activeToggleButton = opener != null ? new WeakReference<>(opener) : EMPTY_BUTTON_REF;
            dismissedToggleButton = EMPTY_BUTTON_REF;
            dismissedAtNanos = 0L;
        }

        private void ensureLifecycleListenersAttached(final Window popupWindow) {
            boolean hasWindowListener = false;
            for (final WindowListener listener : popupWindow.getWindowListeners()) {
                if (listener == popupLifecycleListener) {
                    hasWindowListener = true;
                    break;
                }
            }
            if (!hasWindowListener) {
                popupWindow.addWindowListener(popupLifecycleListener);
            }
            boolean hasComponentListener = false;
            for (final ComponentListener listener : popupWindow.getComponentListeners()) {
                if (listener == popupLifecycleListener) {
                    hasComponentListener = true;
                    break;
                }
            }
            if (!hasComponentListener) {
                popupWindow.addComponentListener(popupLifecycleListener);
            }
        }

        private void clearActivePopup() {
            activePopup = EMPTY_POPUP_REF;
            activePopupShowing = NEVER_SHOWING;
            activePopupDispose = NOOP_DISPOSE;
            activeToggleButton = EMPTY_BUTTON_REF;
        }

        @Override
        public void eventDispatched(final AWTEvent event) {
            if (!(event instanceof MouseEvent mouseEvent) || !SwingUtilities.isLeftMouseButton(mouseEvent)) {
                return;
            }
            final AbstractButton button = resolveButton(mouseEvent.getSource());
            final int id = mouseEvent.getID();
            if (id == MouseEvent.MOUSE_PRESSED) {
                handleMousePressed(mouseEvent, button);
            } else if (id == MouseEvent.MOUSE_RELEASED) {
                handleMouseReleased(mouseEvent, button);
            }
        }

        private void handleMousePressed(final MouseEvent mouseEvent, final AbstractButton button) {
            swallowingToggleButton = EMPTY_BUTTON_REF;
            final Object popup = activePopup.get();
            if (popup == null && activePopup != EMPTY_POPUP_REF) {
                clearActivePopup();
            }
            if (button == null) {
                dismissedToggleButton = EMPTY_BUTTON_REF;
                return;
            }
            if (popup != null && activePopupShowing.test(popup) && activeToggleButton.get() == button) {
                final Consumer<Object> dispose = activePopupDispose;
                clearActivePopup();
                dismissedToggleButton = EMPTY_BUTTON_REF;
                swallowingToggleButton = new WeakReference<>(button);
                mouseEvent.consume();
                dispose.accept(popup);
                return;
            }
            final long elapsed = System.nanoTime() - dismissedAtNanos;
            if (dismissedToggleButton.get() == button && elapsed >= 0L && elapsed <= TOGGLE_TRIGGER_WINDOW_NANOS) {
                dismissedToggleButton = EMPTY_BUTTON_REF;
                swallowingToggleButton = new WeakReference<>(button);
                mouseEvent.consume();
                return;
            }
            dismissedToggleButton = EMPTY_BUTTON_REF;
        }

        private void handleMouseReleased(final MouseEvent mouseEvent, final AbstractButton button) {
            if (button != null && swallowingToggleButton.get() == button) {
                swallowingToggleButton = EMPTY_BUTTON_REF;
                mouseEvent.consume();
                return;
            }
            swallowingToggleButton = EMPTY_BUTTON_REF;
            if (button != null) {
                lastReleasedButton = new WeakReference<>(button);
                lastReleasedAtNanos = System.nanoTime();
            }
        }

        void onPopupDeactivated(final Object popupToken) {
            if (popupToken == null || activePopup.get() != popupToken) {
                return;
            }
            final AbstractButton button = activeToggleButton.get();
            if (button != null && isPointerInsideButtonOrHeadless(button)) {
                dismissedToggleButton = new WeakReference<>(button);
                dismissedAtNanos = System.nanoTime();
            }
        }

        void onPopupClosed(final Object popupToken) {
            if (popupToken == null || activePopup.get() != popupToken) {
                return;
            }
            clearActivePopup();
        }

        private AbstractButton resolveRecentOpenerButton() {
            final AbstractButton candidate = lastReleasedButton.get();
            if (candidate == null) {
                return null;
            }
            final long elapsed = System.nanoTime() - lastReleasedAtNanos;
            if (elapsed < 0L || elapsed > TOGGLE_TRIGGER_WINDOW_NANOS) {
                return null;
            }
            return candidate;
        }

        private static AbstractButton resolveButton(final Object source) {
            if (source instanceof AbstractButton button) {
                return button;
            }
            if (source instanceof Component component) {
                final Component ancestor = SwingUtilities.getAncestorOfClass(AbstractButton.class, component);
                if (ancestor instanceof AbstractButton button) {
                    return button;
                }
            }
            return null;
        }

        private static boolean isPointerInsideButtonOrHeadless(final AbstractButton button) {
            if (GraphicsEnvironment.isHeadless() || !button.isShowing()) {
                return true;
            }
            try {
                final PointerInfo pointerInfo = MouseInfo.getPointerInfo();
                if (pointerInfo == null) {
                    return true;
                }
                final Point screenPoint = pointerInfo.getLocation();
                final Point buttonOrigin = button.getLocationOnScreen();
                return screenPoint.x >= buttonOrigin.x
                        && screenPoint.x < buttonOrigin.x + button.getWidth()
                        && screenPoint.y >= buttonOrigin.y
                        && screenPoint.y < buttonOrigin.y + button.getHeight();
            } catch (final RuntimeException ignored) {
                return true;
            }
        }

        private static final class PopupLifecycleListener extends WindowAdapter implements ComponentListener {

            private final PopupToggleController controller;

            PopupLifecycleListener(final PopupToggleController controller) {
                this.controller = controller;
            }

            @Override
            public void windowDeactivated(final WindowEvent event) {
                controller.onPopupDeactivated(event.getWindow());
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                controller.onPopupClosed(event.getWindow());
            }

            @Override
            public void componentResized(final ComponentEvent event) {}

            @Override
            public void componentMoved(final ComponentEvent event) {}

            @Override
            public void componentShown(final ComponentEvent event) {}

            @Override
            public void componentHidden(final ComponentEvent event) {
                controller.onPopupClosed(event.getComponent());
            }
        }
    }
}
