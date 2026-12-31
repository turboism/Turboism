package dev.turboism.validation.modelupdate;

import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.JComponent;
import dev.turboism.validation.shared.reflect.ProbeReflect;

/**
 * Test-only control of the production narrow hook. Never installs a GL proxy.
 * Explicit paint capture is outside timed windows and must execute the real
 * hooked render scope; a reused image or unsupported context cannot certify it.
 */
final class NarrowUniformTrial implements AutoCloseable {
    static final String ENABLE = "turboism.optimization.uniformLocationCache";
    static final String STATS = "turboism.uniform-location.stats";
    static final String MATRIX_ENABLE = "turboism.optimization.matrixScratch";
    static final String MATRIX_ADMISSION = "turboism.matrix-scratch.admission";
    private final String previous = System.getProperty(ENABLE);
    private final String previousMatrix = System.getProperty(MATRIX_ENABLE);
    private final boolean matrixComparison;
    private final java.util.concurrent.atomic.AtomicBoolean matrixAdmission;
    private JComponent drawable;
    private Object listener;
    private java.lang.reflect.Method removeListener;
    private volatile long completedDisplays;
    private volatile boolean ownerLost;

    NarrowUniformTrial() {
        this(false);
    }

    NarrowUniformTrial(boolean matrixComparison) {
        this.matrixComparison = matrixComparison;
        Object gate = ProbeReflect.systemProperties().get(MATRIX_ADMISSION);
        matrixAdmission = gate instanceof java.util.concurrent.atomic.AtomicBoolean active ? active : null;
        if (matrixComparison) requireMatrixAdmission();
    }

    static NarrowUniformTrial attach(JComponent canvas) throws Exception {
        return attach(canvas, false);
    }

    static NarrowUniformTrial attach(JComponent canvas, boolean matrixComparison) throws Exception {
        requireEdt();
        NarrowUniformTrial trial = new NarrowUniformTrial(matrixComparison);
        ClassLoader loader = canvas.getClass().getClassLoader();
        Class<?> auto = ProbeReflect.loadClass("com.jogamp.opengl.GLAutoDrawable", false, loader);
        Class<?> callback = ProbeReflect.loadClass("com.jogamp.opengl.GLEventListener", false, loader);
        trial.drawable = canvas;
        trial.removeListener = ProbeReflect.publicMethod(auto, "removeGLEventListener", callback);
        trial.listener =
                java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {callback}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class)
                        return switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            default -> "TurboismNarrowHookDisplayCounter";
                        };
                    if (method.getName().equals("display")) {
                        if (args == null || args[0] != canvas) trial.ownerLost = true;
                        else trial.completedDisplays++;
                    }
                    return null;
                });
        ProbeReflect.publicMethod(auto, "addGLEventListener", callback).invoke(canvas, trial.listener);
        return trial;
    }

    void setEnabled(boolean enabled) {
        requireEdt();
        if (matrixComparison) {
            requireMatrixAdmission();
            System.setProperty(ENABLE, "true");
            System.setProperty(MATRIX_ENABLE, Boolean.toString(enabled));
        } else {
            System.setProperty(ENABLE, Boolean.toString(enabled));
        }
    }

    private void requireMatrixAdmission() {
        if (matrixAdmission == null
                || !matrixAdmission.get()
                || ProbeReflect.systemProperties().get(MATRIX_ADMISSION) != matrixAdmission) {
            throw new IllegalStateException("matrix comparison requires the original armed installer gate");
        }
    }

    Map<String, Long> snapshot() {
        if (ownerLost) throw new IllegalStateException("display counter drawable identity changed");
        Object callback = ProbeReflect.systemProperties().get(STATS);
        if (!(callback instanceof Supplier<?> supplier) || !(supplier.get() instanceof Map<?, ?> values)) {
            throw new IllegalStateException("production uniform-hook statistics missing; installation not verified");
        }
        Map<String, Long> result = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (key instanceof String name && value instanceof Number number) result.put(name, number.longValue());
        });
        result.put("completedDisplayFrames", completedDisplays);
        return Map.copyOf(result);
    }

    FrameReadback capture(JComponent canvas) {
        requireEdt();
        boolean enabled = Boolean.getBoolean(matrixComparison ? MATRIX_ENABLE : ENABLE);
        boolean uniformEnabled = matrixComparison || enabled;
        Map<String, Long> before = snapshot();
        FrameReadback first = paint(canvas);
        Map<String, Long> after = snapshot();
        // OFF controls discard the table. After enabling deferred checks, the
        // first real paint can only confirm pending locations at its END. This
        // untimed parity capture needs a second paint to exercise cached pixels.
        // Do not relax requireLeg: timed legs and the final captured paint must
        // still demonstrate hits. Never retry until success.
        if (uniformEnabled
                && delta(before, after, "hits") == 0
                && delta(before, after, "deferredFrames") > 0
                && after.getOrDefault("retained", 0L) > 0) {
            requireExecution(before, after, 1);
            before = after;
            FrameReadback confirmed = paint(canvas);
            after = snapshot();
            requireLeg(before, after, enabled, 1);
            if (!first.samePixels(confirmed)) {
                throw new IllegalStateException("cold/confirmed canvas pixels differ: " + first.difference(confirmed));
            }
            return confirmed;
        }
        requireLeg(before, after, enabled, 1);
        return first;
    }

    private FrameReadback paint(JComponent canvas) {
        int width = canvas.getWidth(), height = canvas.getHeight();
        if (width <= 0 || height <= 0 || (long) width * height > 16_777_216L) {
            throw new IllegalArgumentException("invalid capture dimensions");
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, width, height);
            canvas.paint(graphics);
        } finally {
            graphics.dispose();
        }
        FrameReadback result = FrameReadback.fromArgb(width, height, image.getRGB(0, 0, width, height, null, 0, width));
        if (result.distinctPixels() < 2) throw new IllegalStateException("blank canvas cannot certify parity");
        return result;
    }

    private void requireExecution(Map<String, Long> before, Map<String, Long> after, int samples) {
        if (after.getOrDefault("active", 0L) != 1L
                || delta(before, after, "completedFrames") < samples
                || delta(before, after, "queries") <= 0
                || after.getOrDefault("failures", 0L) != 0L
                || after.getOrDefault("glErrors", 0L) != 0L
                || after.getOrDefault("shadowMismatches", 0L) != 0L
                || after.getOrDefault("deferredErrors", 0L) != 0L
                || after.getOrDefault("deferredThrows", 0L) != 0L) {
            throw new IllegalStateException("narrow hook capture did not complete cleanly: stats=" + after);
        }
    }

    void requireLeg(Map<String, Long> before, Map<String, Long> after, boolean enabled, int samples) {
        if (matrixComparison) {
            requireMatrixAdmission();
            if (!Boolean.getBoolean(ENABLE) || Boolean.getBoolean(MATRIX_ENABLE) != enabled) {
                throw new IllegalStateException("matrix comparison control changed; uniform must remain ON");
            }
        }
        requireExecution(before, after, samples);
        boolean uniformEnabled = matrixComparison || enabled;
        long frames = delta(before, after, "completedFrames");
        long queries = delta(before, after, "queries"), hits = delta(before, after, "hits");
        if (after.getOrDefault("active", 0L) != 1L
                || frames < samples
                || queries <= 0L
                || after.getOrDefault("failures", 0L) != 0L
                || after.getOrDefault("glErrors", 0L) != 0L
                || after.getOrDefault("shadowMismatches", 0L) != 0L
                || (uniformEnabled ? hits <= 0 : hits != 0)) {
            throw new IllegalStateException("narrow hook not exercised or failed: enabled=" + enabled
                    + " measuredFrames=" + frames + " measuredQueries=" + queries + " measuredHits=" + hits
                    + " stats=" + after);
        }
    }

    static long delta(Map<String, Long> before, Map<String, Long> after, String key) {
        return after.getOrDefault(key, 0L) - before.getOrDefault(key, 0L);
    }

    private static void requireEdt() {
        if (!EventQueue.isDispatchThread()) throw new IllegalStateException("canvas control requires EDT");
    }

    @Override
    public void close() {
        requireEdt();
        try {
            if (drawable != null) {
                ProbeReflect.invoke(removeListener, drawable, listener);
                drawable = null;
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("display counter removal failed", failure);
        } finally {
            if (previous == null) System.clearProperty(ENABLE);
            else System.setProperty(ENABLE, previous);
            if (matrixComparison) {
                if (previousMatrix == null) System.clearProperty(MATRIX_ENABLE);
                else System.setProperty(MATRIX_ENABLE, previousMatrix);
            }
        }
    }
}
