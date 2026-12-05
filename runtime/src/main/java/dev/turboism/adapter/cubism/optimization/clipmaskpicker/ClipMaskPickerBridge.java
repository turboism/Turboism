package dev.turboism.adapter.cubism.optimization.clipmaskpicker;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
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
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.Icon;
import javax.swing.JTree;
import javax.swing.SwingUtilities;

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
    private final ConcurrentLinkedQueue<ReadyThumbnail> readyQueue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean flushScheduled = new AtomicBoolean();
    private final AtomicBoolean workerScheduled = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ExecutorService executor;

    /**
     * Resolves all reviewed host handles against {@code hostLoader}.
     *
     * @param hostLoader admitted host class loader
     * @param target reviewed target descriptors for the active Cubism version
     * @throws ReflectiveOperationException when any reviewed host member cannot be resolved
     */
    public ClipMaskPickerBridge(final ClassLoader hostLoader, final ClipMaskPickerTarget target)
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
        this.controllableGetIcon16 =
                unreflectMethod(lookup, controllableType, ClipMaskPickerTarget.GET_ICON16_METHOD);

        this.artMeshIcon16Field = this.artMeshSourceType.getDeclaredField(ClipMaskPickerTarget.ART_MESH_ICON16_FIELD);
        this.artMeshIcon16Field.setAccessible(true);
        this.artMeshSetIcon16 =
                unreflectMethod(lookup, this.artMeshSourceType, ClipMaskPickerTarget.SET_ICON16_METHOD, cImageIconType);
        this.artMeshGetTexture =
                unreflectMethod(lookup, this.artMeshSourceType, ClipMaskPickerTarget.GET_TEXTURE_METHOD);
        this.gTexture2DGetSrcImageResource =
                unreflectMethod(lookup, this.gTexture2DType, ClipMaskPickerTarget.GET_SRC_IMAGE_RESOURCE_METHOD);
        this.imageResourceGetImage =
                unreflectMethod(lookup, imageResourceType, ClipMaskPickerTarget.GET_IMAGE_METHOD);
        this.writableImageGetJImage =
                unreflectMethod(lookup, writableImageType, ClipMaskPickerTarget.GET_JIMAGE_METHOD);

        final Field helperField = thumbHelperType.getDeclaredField(ClipMaskPickerTarget.THUMBNAIL_HELPER_INSTANCE_FIELD);
        helperField.setAccessible(true);
        this.thumbnailHelperInstance = Objects.requireNonNull(helperField.get(null), "thumbnailHelperInstance");
        this.thumbnailHelperGenerate = unreflectMethod(
                lookup,
                thumbHelperType,
                ClipMaskPickerTarget.THUMBNAIL_HELPER_METHOD,
                this.artMeshSourceType,
                int.class);

        final Constructor<?> cImageIconConstructor = cImageIconType.getDeclaredConstructor(writableImageType);
        cImageIconConstructor.setAccessible(true);
        this.cImageIconCtor = lookup.unreflectConstructor(cImageIconConstructor);
        this.cImageIconGetJFilledBgIcon =
                unreflectMethod(lookup, cImageIconType, ClipMaskPickerTarget.GET_JFILLED_BG_ICON_METHOD);

        final Constructor<?> cIconConstructor = cIconType.getDeclaredConstructor(Icon.class);
        cIconConstructor.setAccessible(true);
        this.placeholderCIcon = cIconConstructor.newInstance(PLACEHOLDER_SWING_ICON);

        final int workerCount = Math.min(MAX_WORKERS, Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
        this.executor = RuntimeThreads.fixedLane(
                workerCount, WORKER_QUEUE_CAPACITY, RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX));

        this.treeInitHandle = lookup.findVirtual(
                        ClipMaskPickerBridge.class,
                        "onTreeCreated",
                        MethodType.methodType(void.class, Object.class))
                .bindTo(this);
        this.iconHandle = lookup.findVirtual(
                        ClipMaskPickerBridge.class,
                        "resolveIcon16",
                        MethodType.methodType(Object.class, Object.class, Object.class))
                .bindTo(this);
    }

    /** Publishes all bridge handles into {@link System#getProperties()}. */
    public void install() {
        System.getProperties().put(TREE_INIT_SLOT_KEY, treeInitHandle);
        System.getProperties().put(ICON_SLOT_KEY, iconHandle);
    }

    @Override
    public void close() {
        closed.set(true);
        System.getProperties().remove(TREE_INIT_SLOT_KEY, treeInitHandle);
        System.getProperties().remove(ICON_SLOT_KEY, iconHandle);
        pendingQueue.clear();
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
            }
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
        }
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
        while (pendingQueue.size() > MAX_PENDING_TASKS) {
            final ThumbnailRequest dropped = pendingQueue.pollLast();
            if (dropped != null) {
                inFlightSources.remove(dropped.source());
            }
        }
        if (workerScheduled.compareAndSet(false, true)) {
            try {
                executor.execute(this::drainPendingRequests);
            } catch (final RuntimeException rejected) {
                workerScheduled.set(false);
                inFlightSources.remove(artMeshSource);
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
                processRequest(request);
            }
        } finally {
            workerScheduled.set(false);
            if (!closed.get() && !pendingQueue.isEmpty() && workerScheduled.compareAndSet(false, true)) {
                try {
                    executor.execute(this::drainPendingRequests);
                } catch (final RuntimeException ignored) {
                    workerScheduled.set(false);
                }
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

    private static Class<?> load(final ClassLoader loader, final String internalName)
            throws ClassNotFoundException {
        return Class.forName(internalName.replace('/', '.'), false, loader);
    }

    private static MethodHandle unreflectMethod(
            final MethodHandles.Lookup lookup,
            final Class<?> owner,
            final String name,
            final Class<?>... parameterTypes)
            throws ReflectiveOperationException {
        Method method;
        try {
            method = owner.getDeclaredMethod(name, parameterTypes);
        } catch (final NoSuchMethodException ignored) {
            method = owner.getMethod(name, parameterTypes);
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
}
