package dev.turboism.validation.modelupdate;

import dev.turboism.validation.shared.reflect.ProbeReflect;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.JComponent;

/** Executes the real wheel parity path, without a Cubism/GL host. */
public final class CanvasWheelParityTest {
    public static void main(String[] args) throws Exception {
        exercise(false, false);
        exercise(true, false);
        exercise(false, true);
        System.out.println("CanvasWheelParityTest PASS (real wheel path, queued action, exact mismatch rejection)");
    }

    private static void exercise(boolean incorrectCachedImage, boolean changingMetadata) throws Exception {
        Object previousStats = ProbeReflect.systemProperties().get(NarrowUniformTrial.STATS);
        NarrowUniformTrial trial = new NarrowUniformTrial();
        Canvas canvas = new Canvas(incorrectCachedImage);
        Path state = java.nio.file.Files.createTempDirectory("wheel-parity-");
        CanvasWheelWorkload workload = new CanvasWheelWorkload("fixture", state);
        set(workload, "canvas", canvas);
        set(workload, "narrowTrial", trial);
        set(workload, "viewMetadata", (java.util.concurrent.Callable<String>) () -> {
            if (!EventQueue.isDispatchThread()) throw new AssertionError("metadata left EDT");
            return "camera=" + (changingMetadata ? canvas.frames : 0) + "\n";
        });
        var verify = ProbeReflect.declaredMethod(
                CanvasWheelWorkload.class, "verifyUniformPixelsAtState", String.class, StringBuilder.class);
        verify.setAccessible(true);
        StringBuilder report = new StringBuilder();
        try {
            ProbeReflect.systemProperties().put(NarrowUniformTrial.STATS, (Supplier<Map<String, Long>>) () -> Map.of(
                    "active", 1L, "completedFrames", canvas.frames, "queries", canvas.frames, "hits", canvas.hits));
            try {
                Object digest = verify.invoke(workload, "fixed", report);
                if (incorrectCachedImage || changingMetadata)
                    throw new AssertionError("changed cached pixel was accepted");
                if (!(digest instanceof String value) || value.length() != 64)
                    throw new AssertionError("digest missing");
            } catch (InvocationTargetException failure) {
                if (!incorrectCachedImage && !changingMetadata)
                    throw new AssertionError("queued action split wheel parity controls", failure.getCause());
                Throwable cause = failure.getCause();
                if (cause instanceof java.util.concurrent.ExecutionException) cause = cause.getCause();
                if (!(cause instanceof IllegalStateException)
                        || !cause.getMessage()
                                .contains(changingMetadata ? "camera/viewport changed" : "pixel mismatch"))
                    throw failure;
            }
            if (changingMetadata) return;
            if (!java.nio.file.Files.readString(state.resolve("wheel-pixels-fixed.properties"))
                    .equals("camera=0\n")) throw new AssertionError("metadata absent");
            var saved = javax.imageio.ImageIO.read(
                    state.resolve("wheel-pixels-fixed.png").toFile());
            if (saved.getRGB(0, 0) != Color.BLUE.getRGB() || saved.getRGB(7, 7) != Color.RED.getRGB()) {
                throw new AssertionError("diagnostic must preserve the original atomic native capture");
            }
            EventQueue.invokeAndWait(() -> {});
            if (!canvas.transitioned) throw new AssertionError("queued action was dropped");
            if (!canvas.variants.equals(List.of(false, false, true, false)))
                throw new AssertionError("capture order changed");
            if (!report.toString().contains("distinctPixelsAtLeast="))
                throw new AssertionError("nonblank evidence missing");
        } finally {
            java.nio.file.Files.deleteIfExists(state.resolve("wheel-pixels-fixed.properties"));
            java.nio.file.Files.deleteIfExists(state.resolve("wheel-pixels-fixed.png"));
            java.nio.file.Files.deleteIfExists(state);
            EventQueue.invokeAndWait(trial::close);
            if (previousStats == null) ProbeReflect.systemProperties().remove(NarrowUniformTrial.STATS);
            else ProbeReflect.systemProperties().put(NarrowUniformTrial.STATS, previousStats);
        }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        var field = ProbeReflect.declaredField(target.getClass(), name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class Canvas extends JComponent {
        private final boolean incorrectCachedImage;
        private final List<Boolean> variants = new ArrayList<>();
        private long frames, hits;
        private boolean transitioned;

        Canvas(boolean incorrectCachedImage) {
            this.incorrectCachedImage = incorrectCachedImage;
            setSize(8, 8);
        }

        @Override
        public void paint(Graphics graphics) {
            if (!EventQueue.isDispatchThread()) throw new AssertionError("paint left EDT");
            boolean enabled = Boolean.getBoolean(NarrowUniformTrial.ENABLE);
            variants.add(enabled);
            frames++;
            if (enabled) hits++;
            graphics.setColor(transitioned ? Color.GREEN : Color.RED);
            graphics.fillRect(0, 0, 8, 8);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(0, 0, 2, 2);
            if (enabled && incorrectCachedImage) {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(7, 7, 1, 1);
            }
            if (frames == 1) EventQueue.invokeLater(() -> transitioned = true);
        }
    }
}
