package dev.turboism.adapter.cubism.optimization.atlas;

import dev.turboism.adapter.cubism.optimization.TextureAtlasLoadingState;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import javax.swing.BorderFactory;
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
    private static final String SET_PREVIEW_METHOD = "setPreviewImg$cubism";
    private static final String WRITABLE_IMAGE_CLASS = "com.live2d.graphics.CWritableImage";
    private static final int VERTICAL_PADDING = 18;
    private static final int HORIZONTAL_PADDING = 24;
    private static final int COUNT_WIDTH_SAMPLE = 99_999;
    static final long SHOW_DELAY_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    static final long REPAINT_INTERVAL = TimeUnit.MILLISECONDS.toNanos(100);
    private static final ThreadLocal<Session> ACTIVE = new ThreadLocal<>();
    private static volatile MessageTemplates cachedTemplates;

    private static final ClassValue<Optional<MethodHandle>> SET_PREVIEW_CACHE = new ClassValue<>() {
        @Override
        protected Optional<MethodHandle> computeValue(final Class<?> layerClass) {
            try {
                final Class<?> writableClass = layerClass.getClassLoader().loadClass(WRITABLE_IMAGE_CLASS);
                final Method setter = layerClass.getMethod(SET_PREVIEW_METHOD, writableClass);
                return Optional.of(MethodHandles.lookup().unreflect(setter));
            } catch (ReflectiveOperationException | LinkageError | SecurityException failure) {
                return Optional.empty();
            }
        }
    };

    static {
        TextureAtlasLoadingState.registerInitializingSupplier(TextureAtlasLoading::isInitializing);
    }

    private TextureAtlasLoading() {}

    /** Keeps loading feedback, drawable group cache, preview workers, and mesh workers within one open. */
    public static void run(final Object model, final MethodHandle initialize) throws Throwable {
        run(model, initialize, SHOW_DELAY_NANOS, System::nanoTime);
    }

    static void run(
            final Object model, final MethodHandle initialize, final long showDelayNanos, final LongSupplier nanoClock)
            throws Throwable {
        if (!EventQueue.isDispatchThread() || ACTIVE.get() != null) {
            initialize.invoke(model);
            return;
        }
        final Session session = new Session(showDelayNanos, nanoClock);
        ACTIVE.set(session);
        try {
            initialize.invoke(model);
            session.previews.awaitAll();
        } finally {
            ACTIVE.remove();
            try {
                try {
                    session.previews.close();
                } finally {
                    session.meshes.close();
                }
            } finally {
                session.closeProgress();
            }
        }
    }

    /** Limits scoped mesh optimizations to atlas initialization and its detached solvers. */
    public static boolean isInitializing() {
        return ACTIVE.get() != null || TextureAtlasParallelMeshes.onWorker();
    }

    /**
     * Caches {@code Editor_Texture$a.a(CModelSource)} across all atlas pages in the active open
     * and launches off-EDT mesh triangulation once when enabled.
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
            setter.get().invoke(layer, preview);
        }
    }

    /** Reports completed edit layers to the loading window. */
    public static void layerReady() {
        final Session session = ACTIVE.get();
        if (session == null) return;
        session.onLayerReady();
    }

    private static MessageTemplates messageTemplates() {
        final Locale currentLocale = Locale.getDefault();
        MessageTemplates templates = cachedTemplates;
        if (templates == null || !templates.requestedLocale().equals(currentLocale)) {
            final ResourceBundle strings = ResourceBundle.getBundle(BUNDLE, currentLocale);
            templates = new MessageTemplates(
                    currentLocale, strings.getString(TITLE), strings.getString(COUNT), strings.getLocale());
            cachedTemplates = templates;
        }
        return templates;
    }

    private static Progress open(final int completedLayers, final LongSupplier nanoClock, final MessageTemplates text) {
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
            progress = new Progress(owner, completedLayers, nanoClock, text);
            progress.show();
            return progress;
        } catch (RuntimeException failure) {
            if (progress != null) progress.close();
            RuntimeDiagnostics.error(LOG_COMPONENT, DISPLAY_FAILURE, failure);
            return null;
        }
    }

    private record MessageTemplates(Locale requestedLocale, String title, String countPattern, Locale bundleLocale) {
        MessageFormat newCountFormat() {
            return new MessageFormat(countPattern, bundleLocale);
        }
    }

    private static final class Session {
        private final TextureAtlasParallelMeshes meshes = new TextureAtlasParallelMeshes();
        private final TextureAtlasPreviewImages previews = new TextureAtlasPreviewImages();
        private final long startNanos;
        private final long showDelayNanos;
        private final LongSupplier nanoClock;
        private Object cachedDrawableGroups;
        private MessageTemplates templates;
        private Progress progress;
        private int completedLayers;
        private boolean progressDisabled;

        Session(final long showDelayNanos, final LongSupplier nanoClock) {
            this.showDelayNanos = showDelayNanos;
            this.nanoClock = nanoClock;
            this.startNanos = nanoClock.getAsLong();
        }

        void onLayerReady() {
            completedLayers++;
            if (progressDisabled) {
                return;
            }
            if (progress == null) {
                if (nanoClock.getAsLong() - startNanos < showDelayNanos) {
                    return;
                }
                try {
                    if (templates == null) {
                        templates = messageTemplates();
                    }
                    progress = open(completedLayers, nanoClock, templates);
                } catch (RuntimeException failure) {
                    progressDisabled = true;
                    closeProgress();
                    RuntimeDiagnostics.error(LOG_COMPONENT, DISPLAY_FAILURE, failure);
                    return;
                }
                if (progress == null) {
                    progressDisabled = true;
                }
                return;
            }
            try {
                progress.advance(completedLayers);
            } catch (RuntimeException failure) {
                progressDisabled = true;
                closeProgress();
                RuntimeDiagnostics.error(LOG_COMPONENT, DISPLAY_FAILURE, failure);
            }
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
        private final LongSupplier nanoClock;
        private long lastPaint;

        Progress(
                final Window owner,
                final int initialCompleted,
                final LongSupplier nanoClock,
                final MessageTemplates templates) {
            this.nanoClock = nanoClock;
            this.countFormat = templates.newCountFormat();
            dialog = new JDialog(owner, templates.title(), Dialog.ModalityType.MODELESS);
            dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            dialog.setAutoRequestFocus(false);
            dialog.setFocusableWindowState(false);
            dialog.setResizable(false);
            label = new JLabel(countFormat.format(new Object[] {COUNT_WIDTH_SAMPLE}));
            label.setPreferredSize(label.getPreferredSize());
            final JPanel content = new JPanel();
            content.setBorder(BorderFactory.createEmptyBorder(
                    VERTICAL_PADDING, HORIZONTAL_PADDING, VERTICAL_PADDING, HORIZONTAL_PADDING));
            content.add(label);
            dialog.setContentPane(content);
            updateText(initialCompleted);
            dialog.pack();
            dialog.setLocationRelativeTo(owner);
        }

        void show() {
            dialog.setVisible(true);
            paint(nanoClock.getAsLong());
        }

        void advance(final int completed) {
            final long now = nanoClock.getAsLong();
            if (now - lastPaint >= REPAINT_INTERVAL) {
                updateText(completed);
                paint(now);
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

        private void paint(final long now) {
            // The host keeps the event queue busy until it finishes building the edit layers.
            final var rootPane = dialog.getRootPane();
            rootPane.paintImmediately(rootPane.getVisibleRect());
            lastPaint = now;
        }
    }
}
