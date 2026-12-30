package dev.turboism.plugin.modelimport3d.viewer;

import dev.turboism.plugin.modelimport3d.scene.GlbViewerLoader;
import dev.turboism.plugin.modelimport3d.scene.ViewerScene;
import dev.turboism.sdk.ui.*;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.SwingUtilities;

/** Owns one viewer session. Decode and coalesced renders never run on the EDT. */
public final class ModelViewerController implements AutoCloseable {
    /** Maximum authorized GLB input size in bytes. */
    public static final int MAX_FILE_BYTES = 128 * 1024 * 1024;

    /** Receives session updates on the Swing EDT. */
    public interface View {
        /**
         * Displays a localized loading or failure message.
         *
         * @param message the message
         */
        void status(String message);

        /**
         * Reports the newly decoded scene.
         *
         * @param stats the stats
         */
        void loaded(ViewerScene.Stats stats);

        /**
         * Replaces the displayed frame with a session-owned image.
         *
         * @param image the image
         */
        void frame(BufferedImage image);
    }

    private record Camera(double yaw, double pitch, double zoom) {}

    private static final int MAX_POOLED_FRAMES = 3;

    private final UserFileAccessService files;
    private final View view;
    private final Function<String, String> text;
    private final Consumer<Throwable> log;
    private final ThreadPoolExecutor worker;
    private final Object framePoolLock = new Object();
    private final ArrayDeque<BufferedImage> freeFrames = new ArrayDeque<>(MAX_POOLED_FRAMES);
    private BufferedImage displayedFrame;
    private Future<?> decodeTask;

    interface FrameRenderer {
        BufferedImage render(ViewerScene scene, double yaw, double pitch, double zoom, boolean geometry);

        default BufferedImage render(
                ViewerScene scene,
                double yaw,
                double pitch,
                double zoom,
                boolean geometry,
                BufferedImage reusableTarget) {
            return render(scene, yaw, pitch, zoom, geometry);
        }

        default boolean supportsBufferReuse() {
            return false;
        }
    }

    private final FrameRenderer renderer;
    private final BiFunction<byte[], BooleanSupplier, ViewerScene> decoder;
    private volatile boolean closed;
    private volatile long generation;
    private ViewerScene scene;
    private Camera camera = new Camera(0, 0, 1);
    private boolean rendering;
    private boolean geometry;
    private long cameraVersion;
    private UserFileHandle handle;
    private boolean selecting;
    private boolean loading;

    /**
     * Creates a session with authorized file access, EDT updates and localized messages.
     *
     * @param files the files
     * @param view the view
     * @param text the text
     * @param log the log
     */
    public ModelViewerController(
            UserFileAccessService files, View view, Function<String, String> text, Consumer<Throwable> log) {
        this(files, view, text, log, GlbViewerLoader::load, defaultRenderer());
    }

    private static FrameRenderer defaultRenderer() {
        return softwareRenderer(new SoftwareModelRenderer(), 640, 640, 1.0);
    }

    static FrameRenderer softwareRenderer(SoftwareModelRenderer software, int width, int height, double zoomScale) {
        int targetWidth = Math.max(1, width);
        int targetHeight = Math.max(1, height);
        return new FrameRenderer() {
            @Override
            public BufferedImage render(ViewerScene scene, double yaw, double pitch, double zoom, boolean geometry) {
                return render(scene, yaw, pitch, zoom, geometry, null);
            }

            @Override
            public BufferedImage render(
                    ViewerScene scene,
                    double yaw,
                    double pitch,
                    double zoom,
                    boolean geometry,
                    BufferedImage reusableTarget) {
                BufferedImage target = (reusableTarget != null
                                && reusableTarget.getType() == BufferedImage.TYPE_INT_ARGB
                                && reusableTarget.getWidth() == targetWidth
                                && reusableTarget.getHeight() == targetHeight)
                        ? reusableTarget
                        : new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_ARGB);
                SoftwareModelRenderer.Shading shading = geometry
                        ? SoftwareModelRenderer.Shading.GEOMETRY
                        : SoftwareModelRenderer.Shading.SOURCE_MATERIAL;
                software.renderInto(target, scene, yaw, pitch, zoom * zoomScale, shading);
                return target;
            }

            @Override
            public boolean supportsBufferReuse() {
                return true;
            }
        };
    }

    ModelViewerController(
            UserFileAccessService files,
            View view,
            Function<String, String> text,
            Consumer<Throwable> log,
            BiFunction<byte[], BooleanSupplier, ViewerScene> decoder,
            FrameRenderer renderer) {
        this.decoder = decoder;
        this.renderer = renderer;
        this.files = files;
        this.view = view;
        this.text = text;
        this.log = log;
        worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), task -> {
            Thread thread = new Thread(task, "turboism-model-viewer");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Requests an authorized GLB file through the runtime chooser. */
    public synchronized void choose() {
        if (closed || selecting) return;
        selecting = true;
        loading = true;
        long token = ++generation;
        update(token, () -> view.status(text.apply("viewer.loading")));
        try {
            files.request(new UserFileRequest(
                            "view-model-" + UUID.randomUUID(),
                            text.apply("viewer.choose"),
                            List.of("glb"),
                            UserFileMode.READ,
                            UserFileLifetime.ONE_OPERATION))
                    .whenComplete((selected, error) -> {
                        if (error != null) {
                            fail(token, error);
                            return;
                        }
                        if (selected.status() != UserFileRequestStatus.GRANTED) {
                            synchronized (this) {
                                if (active(token)) {
                                    selecting = false;
                                    loading = false;
                                }
                            }
                            if (selected.status() == UserFileRequestStatus.CANCELED)
                                update(token, () -> view.status(text.apply("viewer.hint")));
                            else fail(token, new IllegalStateException("File grant: " + selected.status()));
                            return;
                        }
                        UserFileHandle granted = selected.handle().orElseThrow();
                        synchronized (this) {
                            if (!active(token)) {
                                granted.close();
                                return;
                            }
                            handle = granted;
                        }
                        try {
                            files.readBytesBounded(granted, MAX_FILE_BYTES).whenComplete((read, failure) -> {
                                granted.close();
                                synchronized (this) {
                                    if (handle == granted) handle = null;
                                    if (active(token)) selecting = false;
                                }
                                if (!active(token)) return;
                                if (failure != null) {
                                    fail(token, failure);
                                    return;
                                }
                                if (read.truncated()) {
                                    synchronized (this) {
                                        loading = false;
                                    }
                                    update(token, () -> view.status(text.apply("viewer.too-large")));
                                    return;
                                }
                                if (read.value().isEmpty()) {
                                    fail(token, new IllegalStateException("File read: " + read.error()));
                                    return;
                                }
                                decode(read.value().orElseThrow(), token);
                            });
                        } catch (RuntimeException failure) {
                            granted.close();
                            fail(token, failure);
                        }
                    });
        } catch (RuntimeException failure) {
            fail(token, failure);
        }
    }

    /**
     * Accepts already authorized bytes; also used by offline and exact-host probes.
     *
     * @param bytes the bytes
     */
    public synchronized void load(byte[] bytes) {
        if (closed) return;
        if (bytes.length > MAX_FILE_BYTES) throw new IllegalArgumentException("Viewer file budget exceeded");
        long token = ++generation;
        if (handle != null) {
            handle.close();
            handle = null;
        }
        selecting = false;
        loading = true;
        update(token, () -> view.status(text.apply("viewer.loading")));
        decode(bytes.clone(), token);
    }

    private synchronized void decode(byte[] bytes, long token) {
        if (!active(token)) return;
        if (decodeTask != null) decodeTask.cancel(true);
        worker.purge();
        decodeTask = worker.submit(() -> {
            if (!active(token)) return;
            try {
                ViewerScene loaded = decoder.apply(
                        bytes, () -> !active(token) || Thread.currentThread().isInterrupted());
                synchronized (this) {
                    if (!active(token)) return;
                    scene = loaded;
                    loading = false;
                    camera = new Camera(0, 0, 1);
                    ++cameraVersion;
                }
                update(token, () -> view.loaded(loaded.stats()));
                requestRender();
            } catch (CancellationException ignored) {
                // Closing or replacing a model invalidates the task.
            } catch (Exception failure) {
                fail(token, failure);
            }
        });
    }

    /**
     * Shares an already decoded import scene without opening or reading another file.
     *
     * @param value the value
     */
    public synchronized void load(ViewerScene value) {
        if (closed) return;
        long token = ++generation;
        if (decodeTask != null) decodeTask.cancel(true);
        scene = java.util.Objects.requireNonNull(value, "scene");
        loading = false;
        camera = new Camera(0, 0, 1);
        ++cameraVersion;
        update(token, () -> view.loaded(value.stats()));
        requestRender();
    }

    /**
     * Adds camera rotation in radians and coalesces pending renders.
     *
     * @param yawDelta the yaw delta
     * @param pitchDelta the pitch delta
     */
    public synchronized void rotate(double yawDelta, double pitchDelta) {
        if (closed) return;
        camera = new Camera(
                camera.yaw + yawDelta,
                Math.max(-Math.PI / 2, Math.min(Math.PI / 2, camera.pitch + pitchDelta)),
                camera.zoom);
        ++cameraVersion;
        requestRender();
    }

    /**
     * Multiplies camera zoom within the session limits.
     *
     * @param factor the factor
     */
    public synchronized void zoom(double factor) {
        if (closed || !Double.isFinite(factor) || factor <= 0) return;
        camera = new Camera(camera.yaw, camera.pitch, Math.max(.2, Math.min(8, camera.zoom * factor)));
        ++cameraVersion;
        requestRender();
    }

    /**
     * Selects neutral geometry inspection or source materials.
     *
     * @param value whether value is enabled
     */
    public synchronized void geometry(boolean value) {
        if (closed) return;
        geometry = value;
        ++cameraVersion;
        requestRender();
    }

    /** Restores the initial rotation and zoom. */
    public synchronized void reset() {
        if (closed) return;
        camera = new Camera(0, 0, 1);
        ++cameraVersion;
        requestRender();
    }

    private synchronized void requestRender() {
        if (closed || loading || rendering || scene == null) return;
        rendering = true;
        execute(this::renderLatest);
    }

    private void renderLatest() {
        long renderToken = generation;
        long renderedVersion = -1;
        try {
            while (true) {
                ViewerScene current;
                Camera position;
                boolean geometryView;
                long token, version;
                synchronized (this) {
                    if (closed || loading || scene == null) return;
                    current = scene;
                    position = camera;
                    geometryView = geometry;
                    token = generation;
                    renderToken = token;
                    version = cameraVersion;
                    renderedVersion = version;
                }
                BufferedImage target = acquireFrame();
                BufferedImage image;
                try {
                    image = renderer.render(current, position.yaw, position.pitch, position.zoom, geometryView, target);
                } catch (Throwable failure) {
                    recycleFrame(target);
                    throw failure;
                }
                deliverFrame(token, image);
                synchronized (this) {
                    if (closed || token != generation || version == cameraVersion) {
                        return;
                    }
                }
            }
        } catch (CancellationException ignored) {
        } catch (Exception failure) {
            fail(renderToken, failure);
        } finally {
            synchronized (this) {
                rendering = false;
                if (!closed && cameraVersion != renderedVersion) requestRender();
            }
        }
    }

    private void execute(Runnable task) {
        try {
            worker.execute(task);
        } catch (RejectedExecutionException failure) {
            if (!closed) throw failure;
        }
    }

    private boolean active(long token) {
        return !closed && generation == token;
    }

    private BufferedImage acquireFrame() {
        if (!renderer.supportsBufferReuse()) return null;
        synchronized (framePoolLock) {
            return closed ? null : freeFrames.pollFirst();
        }
    }

    private void recycleFrame(BufferedImage image) {
        if (image == null || !renderer.supportsBufferReuse()) return;
        synchronized (framePoolLock) {
            if (closed || freeFrames.size() >= MAX_POOLED_FRAMES) return;
            freeFrames.addLast(image);
        }
    }

    private void deliverFrame(long token, BufferedImage image) {
        SwingUtilities.invokeLater(() -> {
            if (!active(token)) {
                recycleFrame(image);
                return;
            }
            BufferedImage previous = displayedFrame;
            displayedFrame = image;
            try {
                view.frame(image);
            } finally {
                if (previous != null && previous != image) {
                    recycleFrame(previous);
                }
            }
        });
    }

    private void update(long token, Runnable callback) {
        SwingUtilities.invokeLater(() -> {
            if (active(token)) callback.run();
        });
    }

    private void fail(long token, Throwable failure) {
        synchronized (this) {
            if (!active(token)) return;
            selecting = false;
            loading = false;
        }
        log.accept(failure);
        update(token, () -> view.status(text.apply("viewer.failed")));
    }

    /**
     * Reports whether the session has been closed.
     *
     * @return {@code true} if is closed
     */
    public boolean isClosed() {
        return closed;
    }

    /**
     * Reports whether the background worker has stopped.
     *
     * @return {@code true} if is terminated
     */
    public boolean isTerminated() {
        return worker.isTerminated();
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        ++generation;
        if (handle != null) {
            handle.close();
            handle = null;
        }
        scene = null;
        synchronized (framePoolLock) {
            freeFrames.clear();
        }
        if (SwingUtilities.isEventDispatchThread()) {
            displayedFrame = null;
        } else {
            SwingUtilities.invokeLater(() -> displayedFrame = null);
        }
        worker.shutdownNow();
    }
}
