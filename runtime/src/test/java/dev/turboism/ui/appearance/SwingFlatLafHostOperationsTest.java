package dev.turboism.ui.appearance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SwingFlatLafHostOperationsTest {

    @Test
    void refreshesCanvasOnTheEdtForThemeSwitchesAndBothRestorePaths() {
        final Color nativeBackground = new Color(222, 223, 224);
        UIManager.put("CubismCommon.gl.viewArea.background", nativeBackground);
        final List<Color> rendered = new ArrayList<>();
        final SwingFlatLafHostOperations host = new SwingFlatLafHostOperations(flatLafLoader(), color -> {
            assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
            assertEquals(UIManager.getColor("CubismCommon.gl.viewArea.background"), color);
            rendered.add(color);
        });
        final Map<String, String> baseline = host.capture();

        host.replace(Map.of("CubismCommon.gl.viewArea.background", "#242933"));
        host.refresh();
        host.replace(Map.of("CubismCommon.gl.viewArea.background", "#E0EFF5"));
        host.refresh();
        host.restore(baseline);
        host.replace(Map.of("CubismCommon.gl.viewArea.background", "#242933"));
        host.refresh();
        host.restoreNative();

        assertEquals(
                List.of(
                        new Color(36, 41, 51),
                        new Color(224, 239, 245),
                        nativeBackground,
                        new Color(36, 41, 51),
                        nativeBackground),
                rendered);
    }

    private ClassLoader flatLafLoader() {
        // Keep the stub confined to this loader: other tests verify missing-host failures.
        return new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                if (!name.equals("com.formdev.flatlaf.FlatLaf")) {
                    return super.loadClass(name, resolve);
                }
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    type = findClass(name);
                }
                if (resolve) {
                    resolveClass(type);
                }
                return type;
            }

            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                if (!name.equals("com.formdev.flatlaf.FlatLaf")) {
                    return super.findClass(name);
                }
                final var writer = new org.objectweb.asm.ClassWriter(0);
                writer.visit(61, 1, "com/formdev/flatlaf/FlatLaf", null, "java/lang/Object", null);
                for (String method : List.of("registerCustomDefaultsSource", "updateUI")) {
                    final var visitor = writer.visitMethod(
                            9, method, method.equals("updateUI") ? "()V" : "(Ljava/io/File;)V", null, null);
                    visitor.visitCode();
                    visitor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
                    visitor.visitMaxs(0, method.equals("updateUI") ? 0 : 1);
                    visitor.visitEnd();
                }
                writer.visitEnd();
                final byte[] bytes = writer.toByteArray();
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    @AfterEach
    void clear() {
        UIManager.getDefaults().remove("CubismCommon.blue");
        UIManager.getDefaults().remove("CubismCommon.gl.viewArea.background");
        UIManager.getDefaults().remove("Turboism.native.CubismCommon.gl.viewArea.background");
        ThemeRuntimeProperties.delete();
        UIManager.getDefaults().remove("Panel.background");
    }

    @Test
    void constructorDoesNotFillTheNativeKeyUntilCapture() {
        final Color nativeBackground = new Color(222, 223, 224);
        UIManager.put("CubismCommon.gl.viewArea.background", nativeBackground);
        assertFalse(UIManager.getDefaults().containsKey("Turboism.native.CubismCommon.gl.viewArea.background"));

        final SwingFlatLafHostOperations host =
                new SwingFlatLafHostOperations(getClass().getClassLoader());
        assertFalse(
                UIManager.getDefaults().containsKey("Turboism.native.CubismCommon.gl.viewArea.background"),
                "the constructor must not capture the native off-canvas value");

        host.capture();
        final Object captured = UIManager.get("Turboism.native.CubismCommon.gl.viewArea.background");
        assertEquals(nativeBackground, captured);
        assertInstanceOf(ColorUIResource.class, captured, "capture must wrap the source value in a ColorUIResource");
    }

    @Test
    void captureDoesNotOverwriteAnAlreadyCapturedNativeValue() {
        final Color nativeBackground = new Color(222, 223, 224);
        UIManager.put("CubismCommon.gl.viewArea.background", nativeBackground);
        SwingFlatLafHostOperations.captureNativeOffCanvasBackground();

        // The source moves after the early-theme bootstrap captured it; a later
        // restore-point capture must keep the captured value, not re-read it.
        UIManager.put("CubismCommon.gl.viewArea.background", new Color(1, 2, 3));
        final SwingFlatLafHostOperations host =
                new SwingFlatLafHostOperations(getClass().getClassLoader());
        host.capture();

        assertEquals(
                new ColorUIResource(nativeBackground),
                UIManager.get("Turboism.native.CubismCommon.gl.viewArea.background"));
    }

    @Test
    void captureNativeOffCanvasBackgroundWakesOnUIManagerPropertyChange() throws Exception {
        final Color delayedBackground = new Color(44, 55, 66);
        final java.util.concurrent.CompletableFuture<Void> capture = java.util.concurrent.CompletableFuture.runAsync(
                () -> SwingFlatLafHostOperations.captureNativeOffCanvasBackground(3_000L));
        Thread.sleep(60L);
        javax.swing.SwingUtilities.invokeAndWait(
                () -> UIManager.put("CubismCommon.gl.viewArea.background", delayedBackground));
        capture.get(3, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(
                new ColorUIResource(delayedBackground),
                UIManager.get("Turboism.native.CubismCommon.gl.viewArea.background"));
    }

    @Test
    void captureNativeOffCanvasBackgroundWakesOnNotifyHostDefaultsReadyWithoutPropertyChange() throws Exception {
        final Color delayedBackground = new Color(77, 88, 99);
        final java.util.concurrent.atomic.AtomicReference<Color> dynamicColor =
                new java.util.concurrent.atomic.AtomicReference<>();
        javax.swing.SwingUtilities.invokeAndWait(
                () -> UIManager.put("CubismCommon.gl.viewArea.background", (javax.swing.UIDefaults.ActiveValue)
                        table -> dynamicColor.get()));
        final java.util.concurrent.CompletableFuture<Void> capture = java.util.concurrent.CompletableFuture.runAsync(
                () -> SwingFlatLafHostOperations.captureNativeOffCanvasBackground(3_000L));
        Thread.sleep(60L);
        assertFalse(capture.isDone(), "capture must stay parked while the off-canvas background is still unset");
        // Populate the dynamic value without firing any UIManager or UIDefaults PropertyChangeEvent.
        dynamicColor.set(delayedBackground);
        SwingFlatLafHostOperations.notifyHostDefaultsReady();
        capture.get(2, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(
                new ColorUIResource(delayedBackground),
                UIManager.get("Turboism.native.CubismCommon.gl.viewArea.background"));
    }

    @Test
    void captureNativeOffCanvasBackgroundRespectsBoundedTimeoutWhenUnpopulated() {
        final long startNanos = System.nanoTime();
        SwingFlatLafHostOperations.captureNativeOffCanvasBackground(120L);
        final long elapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        assertTrue(elapsedMs >= 100L && elapsedMs < 2_000L, "expected bounded timeout, elapsed=" + elapsedMs + "ms");
        assertFalse(UIManager.getDefaults().containsKey("Turboism.native.CubismCommon.gl.viewArea.background"));
    }

    @Test
    void capturesReplacesAndRemovesOnlyOwnedDefaults() {
        UIManager.put("CubismCommon.blue", new Color(1, 2, 3));
        UIManager.put("Panel.background", "native-panel");
        SwingFlatLafHostOperations host =
                new SwingFlatLafHostOperations(getClass().getClassLoader());

        Map<String, String> captured = host.capture();
        host.replace(Map.of("CubismCommon.blue", "#112233"));

        assertEquals("#010203", captured.get("CubismCommon.blue"));
        assertEquals("native-panel", captured.get("Panel.background"));
        assertInstanceOf(Color.class, UIManager.getDefaults().get("CubismCommon.blue"));
        assertFalse(UIManager.getDefaults().containsKey("Panel.background"));
    }

    @Test
    void restoreNativeReinstatesTheOffCanvasDefaultCapturedBeforeThemeInjection() {
        UIManager.put("CubismCommon.gl.viewArea.background", new Color(222, 223, 224));
        SwingFlatLafHostOperations.captureNativeOffCanvasBackground();
        SwingFlatLafHostOperations host =
                new SwingFlatLafHostOperations(getClass().getClassLoader());

        host.replace(Map.of("CubismCommon.gl.viewArea.background", "#F0E0E5"));
        SwingFlatLafHostOperations.captureNativeOffCanvasBackground();
        try {
            host.restoreNative();
            org.junit.jupiter.api.Assertions.fail("expected FlatLaf failure outside the host");
        } catch (IllegalStateException expected) {
            // The unit environment has no com.formdev.flatlaf.FlatLaf class.
        }

        assertEquals(new Color(222, 223, 224), UIManager.get("CubismCommon.gl.viewArea.background"));
    }

    @Test
    void restoresCapturedBaselineAndDeletesTheRuntimeSource() {
        UIManager.put("CubismCommon.blue", new Color(1, 2, 3));
        UIManager.put("Panel.background", "native-panel");
        SwingFlatLafHostOperations host =
                new SwingFlatLafHostOperations(getClass().getClassLoader());
        Map<String, String> baseline = host.capture();

        host.replace(Map.of("CubismCommon.blue", "#112233"));
        assertTrue(ThemeRuntimeProperties.isPublished());
        assertTrue(ThemeRuntimeProperties.flush());
        assertTrue(java.nio.file.Files.exists(ThemeRuntimeProperties.path()));
        try {
            host.restore(baseline);
            org.junit.jupiter.api.Assertions.fail("expected FlatLaf failure outside the host");
        } catch (IllegalStateException expected) {
            // The unit environment has no com.formdev.flatlaf.FlatLaf class.
        }

        assertEquals(new Color(1, 2, 3), UIManager.get("CubismCommon.blue"));
        assertEquals("native-panel", UIManager.get("Panel.background"));
        assertFalse(ThemeRuntimeProperties.isPublished());
        assertTrue(ThemeRuntimeProperties.flush());
        assertFalse(java.nio.file.Files.exists(ThemeRuntimeProperties.path()));
    }

    @Test
    void restoreNativeDropsOwnedKeysAndDeletesTheRuntimeSource() {
        UIManager.put("CubismCommon.blue", new Color(1, 2, 3));
        SwingFlatLafHostOperations host =
                new SwingFlatLafHostOperations(getClass().getClassLoader());

        host.replace(Map.of("CubismCommon.blue", "#112233"));
        assertTrue(ThemeRuntimeProperties.isPublished());
        assertTrue(ThemeRuntimeProperties.flush());
        assertTrue(java.nio.file.Files.exists(ThemeRuntimeProperties.path()));

        // refresh() requires the host FlatLaf class, absent from the unit-test
        // classpath; the owned-key removal and source deletion happen first.
        try {
            host.restoreNative();
            org.junit.jupiter.api.Assertions.fail("expected FlatLaf failure outside the host");
        } catch (IllegalStateException expected) {
            // The unit environment has no com.formdev.flatlaf.FlatLaf class.
        }

        assertFalse(UIManager.getDefaults().containsKey("CubismCommon.blue"));
        assertFalse(ThemeRuntimeProperties.isPublished());
        assertTrue(ThemeRuntimeProperties.flush());
        assertFalse(java.nio.file.Files.exists(ThemeRuntimeProperties.path()));
    }

    @Test
    void replaceRestoreAndRestoreNativePerformZeroDiskIoOnTheEdtAndPreserveFinalState() throws Exception {
        final List<Thread> ioThreads = java.util.Collections.synchronizedList(new ArrayList<>());
        ThemeRuntimeProperties.setIoThreadObserverForTest(ioThreads::add);
        try {
            final SwingFlatLafHostOperations host = new SwingFlatLafHostOperations(flatLafLoader());
            final Map<String, String> baseline = host.capture();

            for (int i = 0; i < 20; i++) {
                host.replace(Map.of("CubismCommon.blue", String.format("#%02X%02X%02X", i, i + 1, i + 2)));
                assertTrue(ThemeRuntimeProperties.isPublished());
                host.restoreNative();
                assertFalse(ThemeRuntimeProperties.isPublished());
            }
            assertTrue(ThemeRuntimeProperties.flush());
            assertFalse(java.nio.file.Files.exists(ThemeRuntimeProperties.path()));
            assertFalse(ThemeRuntimeProperties.isPublished());

            host.replace(Map.of("CubismCommon.blue", "#ABCDEF"));
            host.restore(baseline);
            host.replace(Map.of("CubismCommon.blue", "#123456"));
            assertTrue(ThemeRuntimeProperties.isPublished());
            assertTrue(ThemeRuntimeProperties.flush());
            assertTrue(java.nio.file.Files.exists(ThemeRuntimeProperties.path()));
            assertTrue(java.nio.file.Files.readString(ThemeRuntimeProperties.path())
                    .contains("CubismCommon.blue=#123456"));

            assertFalse(ioThreads.isEmpty(), "expected off-EDT disk I/O operations to be recorded");
            for (final Thread thread : ioThreads) {
                assertFalse(
                        javax.swing.SwingUtilities.isEventDispatchThread() && thread == Thread.currentThread(),
                        "disk I/O must never run on the EDT");
                assertEquals("turboism-theme-properties-io", thread.getName());
            }
        } finally {
            ThemeRuntimeProperties.setIoThreadObserverForTest(null);
        }
    }
}
