package dev.turboism.adapter.cubism.optimization.atlas;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.TextureAtlasLoadingState;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.WrongMethodTypeException;
import java.lang.reflect.Method;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.WindowConstants;

/** Gives feedback and coordinates off-EDT workers within one atlas initialization on EDT. */
public final class TextureAtlasLoading {

    private static final String BUNDLE = "dev.turboism.textureatlas.loading";
    private static final String TITLE = "loading.title";
    private static final String COUNT = "loading.count";
    private static final String LOG_COMPONENT = "texture-atlas-loading";
    private static final String DISPLAY_FAILURE = "Could not display texture atlas loading progress";
    private static final String SET_PREVIEW_METHOD = hostSymbol("atlasEditLayer.setPreviewImgCubism");
    private static final String WRITABLE_IMAGE_CLASS = "com.live2d.graphics.CWritableImage";
    private static final int VERTICAL_PADDING = 18;
    private static final int HORIZONTAL_PADDING = 24;
    private static final int COUNT_WIDTH_SAMPLE = 99_999;
    static final long SHOW_DELAY_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    static final long REPAINT_INTERVAL = TimeUnit.MILLISECONDS.toNanos(100);
    static final int PROGRESS_UPDATE_STEP = 16;
    private static final MethodType SET_PREVIEW_TYPE = MethodType.methodType(void.class, Object.class, Object.class);
    private static final ThreadLocal<Session> ACTIVE = new ThreadLocal<>();

    private static volatile LongSupplier nanoClock = System::nanoTime;
    private static volatile MessageTemplates cachedMessages;

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> SET_PREVIEW_CACHE =
            ReflectCaches.perClass(layerClass -> {
                try {
                    final Class<?> writableClass = layerClass.getClassLoader().loadClass(WRITABLE_IMAGE_CLASS);
                    final Method setter = HostHandleBinder.publicMethod(layerClass, SET_PREVIEW_METHOD, writableClass);
                    return Optional.of(MethodHandles.lookup().unreflect(setter).asType(SET_PREVIEW_TYPE));
                } catch (ReflectiveOperationException
                        | LinkageError
                        | SecurityException
                        | WrongMethodTypeException failure) {
                    return Optional.empty();
                }
            });

    static {
        TextureAtlasLoadingState.registerInitializingSupplier(TextureAtlasLoading::isInitializing);
    }

    private TextureAtlasLoading() {}

    static void setNanoClockForTest(final LongSupplier clock) {
        nanoClock = Objects.requireNonNull(clock, "clock");
    }

    static void resetNanoClockForTest() {
        nanoClock = System::nanoTime;
    }

    private static long nowNanos() {
        return nanoClock.getAsLong();
    }

    /**
     * Keeps loading feedback, drawable group cache, preview workers, and mesh workers within one open.
     *
     * @param model the model
     * @param initialize the initialize
     * @throws java.lang.Throwable if an error occurs
     */
    public static void run(final Object model, final MethodHandle initialize) throws Throwable {
        if (!EventQueue.isDispatchThread() || ACTIVE.get() != null) {
            initialize.invoke(model);
            return;
        }
        TextureAtlasPreviewImages.cancelActiveAsyncSessionFor(model);
        final Session session = new Session(model, nowNanos());
        ACTIVE.set(session);
        boolean initialized = false;
        try {
            initialize.invoke(model);
            initialized = true;
        } finally {
            ACTIVE.remove();
            try {
                try {
                    if (initialized && session.previews.hasPending()) {
                        session.previews.handoffAsync();
                    } else {
                        session.previews.close();
                    }
                } finally {
                    session.meshes.close();
                }
            } finally {
                session.closeProgress();
            }
        }
    }

    /**
     * Limits scoped mesh optimizations to atlas initialization and its detached solvers.
     *
     * @return {@code true} if is initializing
     */
    public static boolean isInitializing() {
        return ACTIVE.get() != null || TextureAtlasParallelMeshes.onWorker();
    }

    /**
     * Caches {@code Editor_Texture$a.a(CModelSource)} across all atlas pages in the active open
     * and launches off-EDT mesh triangulation once when enabled.
     *
     * @param helper the helper
     * @param modelSource the model source
     * @param meshOps the mesh ops
     * @param computeGroups the compute groups
     * @return the resolved drawable groups
     * @throws java.lang.Throwable if an error occurs
     */
    public static Object resolveDrawableGroups(
            final Object helper, final Object modelSource, final Class<?> meshOps, final MethodHandle computeGroups)
            throws Throwable {
        final Session session = ACTIVE.get();
        if (session == null) {
            return computeGroups.invoke(helper, modelSource);
        }
        Object groups = session.cachedDrawableGroups;
        if (groups == null) {
            groups = computeGroups.invoke(helper, modelSource);
            session.cachedDrawableGroups = groups;
            session.previews.preloadFilteredImages(modelSource);
            if (meshOps != null && groups instanceof Map<?, ?> map) {
                TextureAtlasParallelMeshes.preload(map, meshOps);
            }
        }
        return groups;
    }

    static TextureAtlasParallelMeshes meshBatch() {
        final Session session = ACTIVE.get();
        return session == null ? null : session.meshes;
    }

    static TextureAtlasPreviewImages previewBatch() {
        final Session session = ACTIVE.get();
        return session == null ? null : session.previews;
    }

    static boolean hasLayerSetPreview(final Object layer) {
        return SET_PREVIEW_CACHE.get(layer.getClass()).isPresent();
    }

    static void assignLayerPreview(final Object layer, final Object preview) throws Throwable {
        final Optional<MethodHandle> setter = SET_PREVIEW_CACHE.get(layer.getClass());
        if (setter.isPresent()) {
            setter.get().invokeExact(layer, preview);
        }
    }

    static int activeProgressPaintCountForTest() {
        final Session session = ACTIVE.get();
        return session == null || session.progress == null ? 0 : session.progress.paintCount;
    }

    /** Reports completed edit layers to the loading window, lazily showing it past the delay threshold. */
    public static void layerReady() {
        final Session session = ACTIVE.get();
        if (session == null) return;
        session.completedLayers++;
        if (session.progressUnavailable) return;
        try {
            if (session.progress == null) {
                if (nowNanos() - session.startNanos < SHOW_DELAY_NANOS) {
                    return;
                }
                final Progress opened = open(session.completedLayers);
                if (opened == null) {
                    session.progressUnavailable = true;
                    return;
                }
                session.progress = opened;
                return;
            }
            session.progress.advance(session.completedLayers);
        } catch (RuntimeException failure) {
            session.progressUnavailable = true;
            session.closeProgress();
            RuntimeDiagnostics.error(LOG_COMPONENT, DISPLAY_FAILURE, failure);
        }
    }

    private static Progress open(final int completedLayers) {
        Progress progress = null;
        try {
            final Window active =
                    KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
            final Window owner = active != null && active.isShowing()
                    ? active
                    : Arrays.stream(Frame.getFrames())
                            .filter(Frame::isShowing)
                            .findFirst()
                            .orElse(null);
            if (owner == null) return null;
            progress = new Progress(owner, messageTemplates(), completedLayers);
            progress.show();
            return progress;
        } catch (RuntimeException failure) {
            if (progress != null) progress.close();
            RuntimeDiagnostics.error(LOG_COMPONENT, DISPLAY_FAILURE, failure);
            return null;
        }
    }

    private static MessageTemplates messageTemplates() {
        final Locale defaultLocale = Locale.getDefault();
        MessageTemplates templates = cachedMessages;
        if (templates == null || !templates.defaultLocale().equals(defaultLocale)) {
            final ResourceBundle strings = ResourceBundle.getBundle(BUNDLE, defaultLocale);
            templates = new MessageTemplates(
                    defaultLocale, strings.getLocale(), strings.getString(TITLE), strings.getString(COUNT));
            cachedMessages = templates;
        }
        return templates;
    }

    private record MessageTemplates(Locale defaultLocale, Locale bundleLocale, String title, String countPattern) {}

    private static final class Session {
        private final TextureAtlasParallelMeshes meshes = new TextureAtlasParallelMeshes();
        private final TextureAtlasPreviewImages previews;
        private final long startNanos;
        private Object cachedDrawableGroups;
        private int completedLayers;
        private Progress progress;
        private boolean progressUnavailable;

        Session(final Object model, final long startNanos) {
            this.previews = new TextureAtlasPreviewImages(model);
            this.startNanos = startNanos;
        }

        void closeProgress() {
            if (progress != null) {
                progress.close();
                progress = null;
            }
        }
    }

    private static final class Progress {
        private final JDialog dialog;
        private final JLabel label;
        private final MessageFormat countFormat;
        private int lastUpdatedCount;
        private long lastUpdateNanos;
        private int paintCount;

        Progress(final Window owner, final MessageTemplates templates, final int initialCompleted) {
            countFormat = new MessageFormat(templates.countPattern(), templates.bundleLocale());
            dialog = new JDialog(owner, templates.title(), Dialog.ModalityType.MODELESS);
            dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            dialog.setAutoRequestFocus(false);
            dialog.setFocusableWindowState(false);
            dialog.setResizable(false);
            label = new JLabel(countFormat.format(new Object[] {COUNT_WIDTH_SAMPLE})) {
                @Override
                protected void paintComponent(final Graphics g) {
                    super.paintComponent(g);
                    paintCount++;
                }
            };
            label.setPreferredSize(label.getPreferredSize());
            final JPanel content = new JPanel();
            content.setBorder(BorderFactory.createEmptyBorder(
                    VERTICAL_PADDING, HORIZONTAL_PADDING, VERTICAL_PADDING, HORIZONTAL_PADDING));
            content.add(label);
            dialog.setContentPane(content);
            updateText(initialCompleted);
            lastUpdatedCount = initialCompleted;
            dialog.pack();
            dialog.setLocationRelativeTo(owner);
        }

        void show() {
            dialog.setVisible(true);
            label.repaint();
            flushProgressPaint();
            lastUpdateNanos = nowNanos();
        }

        void advance(final int completed) {
            final long now = nowNanos();
            if (completed - lastUpdatedCount >= PROGRESS_UPDATE_STEP || now - lastUpdateNanos >= REPAINT_INTERVAL) {
                updateText(completed);
                label.repaint();
                flushProgressPaint();
                lastUpdatedCount = completed;
                lastUpdateNanos = now;
            }
        }

        private void flushProgressPaint() {
            if (!dialog.isShowing()) {
                return;
            }
            if (dialog.getContentPane() instanceof JComponent content) {
                content.validate();
                final Graphics graphics = content.getGraphics();
                if (graphics != null) {
                    try {
                        content.paint(graphics);
                    } finally {
                        graphics.dispose();
                    }
                }
            }
        }

        void close() {
            try {
                dialog.dispose();
            } catch (RuntimeException failure) {
                RuntimeDiagnostics.error(LOG_COMPONENT, DISPLAY_FAILURE, failure);
            }
        }

        private void updateText(final int completed) {
            label.setText(countFormat.format(new Object[] {completed}));
        }
    }
}
