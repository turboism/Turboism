package dev.turboism.ui.appearance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.persistence.config.StoredDocument;
import dev.turboism.persistence.config.TypedConfigDocumentCodec;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.test.concurrent.Await;
import java.awt.Color;
import java.beans.PropertyChangeListener;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Focused tests for {@link StartupAppearanceCoordinator}: single {@code FlatLaf.updateUI()} pass
 * with or without a persisted theme, off-EDT {@link ThemeRuntimeProperties} persistence, safe
 * degradation to {@code PanelUI} repair when native off-canvas capture times out, and pure
 * event-driven readiness waiting.
 */
class StartupAppearanceCoordinatorTest {

    private static final String THEME_PLUGIN_ID = "dev.turboism.plugin.uitheme";
    private static final String THEME_ID = "user.midnight";
    private static final String OFF_CANVAS_KEY = "CubismCommon.gl.viewArea.background";
    private static final String NATIVE_OFF_CANVAS_KEY = "Turboism.native.CubismCommon.gl.viewArea.background";
    private static final String PANEL_BG_KEY = "Panel.background";

    private final ExecutorService workers = Executors.newCachedThreadPool(r -> {
        final Thread thread = new Thread(r, "startup-coordinator-test-worker");
        thread.setDaemon(true);
        return thread;
    });

    @AfterEach
    void tearDown() throws Exception {
        ThemeRuntimeProperties.setIoThreadObserverForTest(null);
        ThemeRuntimeProperties.delete();
        RuntimeDiagnostics.clear();
        FlatLafRecorder.reset();
        SwingUtilities.invokeAndWait(() -> {
            UIManager.getDefaults().remove("PanelUI");
            UIManager.getDefaults().remove(OFF_CANVAS_KEY);
            UIManager.getDefaults().remove(NATIVE_OFF_CANVAS_KEY);
            UIManager.getDefaults().remove(PANEL_BG_KEY);
            installLookAndFeel(new javax.swing.plaf.metal.MetalLookAndFeel());
        });
        workers.shutdownNow();
    }

    @Test
    void persistedThemeStartupRunsUpdateUiExactlyOnceAndPersistsOffEdt(@TempDir final Path home) throws Exception {
        writePersistedTheme(
                home,
                THEME_ID,
                Map.of(
                        PANEL_BG_KEY, "#1E222A",
                        OFF_CANVAS_KEY, "#141820"));
        final Color nativeCanvas = new Color(210, 211, 212);
        final List<String> logs = new CopyOnWriteArrayList<>();
        final AtomicInteger injectedCallbacks = new AtomicInteger();
        final List<String> ioThreadNames = Collections.synchronizedList(new ArrayList<>());
        final AtomicReference<Thread> edtThread = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> edtThread.set(Thread.currentThread()));
        ThemeRuntimeProperties.setIoThreadObserverForTest(thread -> ioThreadNames.add(thread.getName()));

        final StartupAppearanceCoordinator coordinator = new StartupAppearanceCoordinator(
                home,
                recordingFlatLafLoader(),
                injectedCallbacks::incrementAndGet,
                logs::add,
                5_000L,
                5_000L,
                ConfinedPaths.SYSTEM_PROBE);

        final Future<?> run = workers.submit(coordinator::run);

        SwingUtilities.invokeAndWait(() -> {
            installLookAndFeel(new TestCubismLightTheme());
            UIManager.put("PanelUI", "javax.swing.plaf.metal.MetalPanelUI");
            UIManager.put(OFF_CANVAS_KEY, nativeCanvas);
        });
        SwingFlatLafHostOperations.notifyHostDefaultsReady();

        run.get(5, TimeUnit.SECONDS);

        assertEquals(1, FlatLafRecorder.updateUiCalls.get(), "persisted-theme startup must call FlatLaf.updateUI once");
        assertEquals(1, FlatLafRecorder.registerCalls.get(), "custom defaults source must be registered once");
        assertEquals(ThemeRuntimeProperties.path().toFile(), FlatLafRecorder.lastRegisteredFile.get());
        assertEquals(1, injectedCallbacks.get(), "onThemeInjected callback must run once");
        assertEquals(new Color(0x1E, 0x22, 0x2A), UIManager.getColor(PANEL_BG_KEY));
        assertEquals(new Color(0x14, 0x18, 0x20), UIManager.getColor(OFF_CANVAS_KEY));
        assertEquals(nativeCanvas, UIManager.getColor(NATIVE_OFF_CANVAS_KEY));
        assertTrue(ThemeRuntimeProperties.isPublished());
        assertTrue(Files.exists(ThemeRuntimeProperties.path()));
        final String propertiesContent = Files.readString(ThemeRuntimeProperties.path(), StandardCharsets.UTF_8);
        assertTrue(propertiesContent.contains("Panel.background=#1E222A"), propertiesContent);
        assertTrue(propertiesContent.contains("CubismCommon.gl.viewArea.background=#141820"), propertiesContent);

        assertFalse(ioThreadNames.isEmpty(), "expected off-EDT properties write");
        for (final String name : ioThreadNames) {
            assertEquals("turboism-theme-properties-io", name, "disk write must never happen on EDT");
        }
        assertTrue(
                logs.stream()
                        .anyMatch(line -> line.contains("persistedTheme=true")
                                && line.contains("waitMs=")
                                && line.contains("updateUiMs=")),
                logs.toString());
    }

    @Test
    void nativeStartupWithoutPersistedThemeRunsUpdateUiExactlyOnce(@TempDir final Path home) throws Exception {
        final List<String> logs = new CopyOnWriteArrayList<>();
        final AtomicInteger injectedCallbacks = new AtomicInteger();

        SwingUtilities.invokeAndWait(() -> {
            installLookAndFeel(new TestCubismLightTheme());
            UIManager.put("PanelUI", "javax.swing.plaf.metal.MetalPanelUI");
        });

        final StartupAppearanceCoordinator coordinator = new StartupAppearanceCoordinator(
                home,
                recordingFlatLafLoader(),
                injectedCallbacks::incrementAndGet,
                logs::add,
                5_000L,
                5_000L,
                ConfinedPaths.SYSTEM_PROBE);
        coordinator.run();

        assertEquals(1, FlatLafRecorder.updateUiCalls.get(), "native startup must call FlatLaf.updateUI once");
        assertEquals(0, FlatLafRecorder.registerCalls.get(), "native startup must not register theme properties");
        assertEquals(0, injectedCallbacks.get());
        assertFalse(ThemeRuntimeProperties.isPublished());
        assertFalse(Files.exists(ThemeRuntimeProperties.path()));
        assertTrue(
                logs.stream()
                        .anyMatch(line -> line.contains("persistedTheme=false")
                                && line.contains("waitMs=")
                                && line.contains("updateUiMs=")),
                logs.toString());
    }

    @Test
    void unreadablePersistedThemeFallsBackToSinglePanelUiRepair(@TempDir final Path home) throws Exception {
        writeSelection(home, THEME_ID);
        final Path archive =
                home.resolve("data").resolve(THEME_PLUGIN_ID).resolve("themes").resolve(THEME_ID + ".zip");
        Files.createDirectories(archive.getParent());
        Files.write(archive, new byte[] {0x50, 0x4B, 0x03, 0x00, (byte) 0xFF});

        SwingUtilities.invokeAndWait(() -> {
            installLookAndFeel(new TestCubismLightTheme());
            UIManager.put("PanelUI", "javax.swing.plaf.metal.MetalPanelUI");
        });

        final List<String> logs = new CopyOnWriteArrayList<>();
        final StartupAppearanceCoordinator coordinator = new StartupAppearanceCoordinator(
                home, recordingFlatLafLoader(), () -> {}, logs::add, 5_000L, 5_000L, ConfinedPaths.SYSTEM_PROBE);
        coordinator.run();

        assertEquals(1, FlatLafRecorder.updateUiCalls.get());
        assertEquals(0, FlatLafRecorder.registerCalls.get());
        assertFalse(ThemeRuntimeProperties.isPublished());
    }

    @Test
    void persistedThemeDegradesSafelyToPanelUiRepairWhenNativeBackgroundCaptureTimesOut(@TempDir final Path home)
            throws Exception {
        writePersistedTheme(home, THEME_ID, Map.of(PANEL_BG_KEY, "#1E222A"));
        SwingUtilities.invokeAndWait(() -> {
            installLookAndFeel(new TestCubismLightTheme());
            UIManager.put("PanelUI", "javax.swing.plaf.metal.MetalPanelUI");
        });

        final List<String> logs = new CopyOnWriteArrayList<>();
        final AtomicInteger injectedCallbacks = new AtomicInteger();
        final StartupAppearanceCoordinator coordinator = new StartupAppearanceCoordinator(
                home,
                recordingFlatLafLoader(),
                injectedCallbacks::incrementAndGet,
                logs::add,
                5_000L,
                120L,
                ConfinedPaths.SYSTEM_PROBE);
        coordinator.run();

        assertEquals(1, FlatLafRecorder.updateUiCalls.get(), "degraded path must still run PanelUI repair once");
        assertEquals(0, FlatLafRecorder.registerCalls.get(), "degraded path must not inject theme overrides");
        assertEquals(0, injectedCallbacks.get());
        assertFalse(ThemeRuntimeProperties.isPublished());
        assertTrue(
                logs.stream()
                        .anyMatch(line -> line.contains("degraded to PanelUI repair")
                                && line.contains("nativeBackgroundCaptured=false")),
                logs.toString());
    }

    @Test
    void timeoutWithoutFlatLafExitsSafelyAndIsOneShot(@TempDir final Path home) throws Exception {
        final List<String> logs = new CopyOnWriteArrayList<>();
        final StartupAppearanceCoordinator coordinator = new StartupAppearanceCoordinator(
                home, recordingFlatLafLoader(), () -> {}, logs::add, 120L, 120L, ConfinedPaths.SYSTEM_PROBE);

        coordinator.run();
        assertEquals(0, FlatLafRecorder.updateUiCalls.get());
        assertTrue(logs.stream().anyMatch(line -> line.contains("not ready within")), logs.toString());
        assertFalse(hasCoordinatorListener(), "listeners must be removed on timeout");

        // Second invocation must be a no-op (one-shot).
        SwingUtilities.invokeAndWait(() -> {
            installLookAndFeel(new TestCubismLightTheme());
            UIManager.put("PanelUI", "javax.swing.plaf.metal.MetalPanelUI");
        });
        coordinator.run();
        assertEquals(0, FlatLafRecorder.updateUiCalls.get(), "coordinator must be one-shot");
    }

    @Test
    void eventDrivenWaitCleansUpListenersOnInterruption(@TempDir final Path home) throws Exception {
        final StartupAppearanceCoordinator coordinator = new StartupAppearanceCoordinator(
                home, recordingFlatLafLoader(), () -> {}, msg -> {}, 5_000L, 5_000L, ConfinedPaths.SYSTEM_PROBE);
        final AtomicReference<Thread> waitThread = new AtomicReference<>();
        final Future<Boolean> waiting = workers.submit(() -> {
            waitThread.set(Thread.currentThread());
            return coordinator.waitForFlatLafAndPanelUi(5_000L);
        });
        Await.condition(
                "coordinator listener registered",
                StartupAppearanceCoordinatorTest::hasCoordinatorListener,
                Duration.ofSeconds(2));
        waitThread.get().interrupt();
        assertFalse(waiting.get(2, TimeUnit.SECONDS));
        assertFalse(hasCoordinatorListener(), "listeners must be removed on interruption");
    }

    private static boolean hasCoordinatorListener() {
        for (final PropertyChangeListener listener : UIManager.getPropertyChangeListeners()) {
            if (listener.getClass().getName().contains(StartupAppearanceCoordinator.class.getName())) {
                return true;
            }
        }
        return false;
    }

    private static void writePersistedTheme(final Path home, final String themeId, final Map<String, String> colors)
            throws Exception {
        writeSelection(home, themeId);
        final Path archive =
                home.resolve("data").resolve(THEME_PLUGIN_ID).resolve("themes").resolve(themeId + ".zip");
        Files.createDirectories(archive.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("colors.properties"));
            final StringBuilder body = new StringBuilder();
            for (Map.Entry<String, String> entry : colors.entrySet()) {
                body.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
            }
            zip.write(body.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    private static void writeSelection(final Path home, final String themeId) throws Exception {
        final Path selection =
                home.resolve("config").resolve(THEME_PLUGIN_ID).resolve(EarlyThemeAppearanceBootstrap.SELECTION_PATH);
        Files.createDirectories(selection.getParent());
        final String encoded = TypedConfigDocumentCodec.encode(new StoredDocument(
                EarlyThemeAppearanceBootstrap.SUPPORTED_SCHEMA_VERSION,
                1L,
                Map.of(EarlyThemeAppearanceBootstrap.SELECTED_THEME_KEY, "[\"" + themeId + "\"]")));
        Files.writeString(selection, encoded, StandardCharsets.UTF_8);
    }

    private static void installLookAndFeel(final javax.swing.LookAndFeel lookAndFeel) {
        try {
            UIManager.setLookAndFeel(lookAndFeel);
        } catch (UnsupportedLookAndFeelException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Public bridge invoked by the dynamically generated {@code com.formdev.flatlaf.FlatLaf} stub. */
    public static final class FlatLafRecorder {
        static final AtomicInteger updateUiCalls = new AtomicInteger();
        static final AtomicInteger registerCalls = new AtomicInteger();
        static final AtomicReference<java.io.File> lastRegisteredFile = new AtomicReference<>();

        public static void recordUpdateUi() {
            updateUiCalls.incrementAndGet();
        }

        public static void recordRegister(final java.io.File file) {
            registerCalls.incrementAndGet();
            lastRegisteredFile.set(file);
        }

        static void reset() {
            updateUiCalls.set(0);
            registerCalls.set(0);
            lastRegisteredFile.set(null);
        }
    }

    private ClassLoader recordingFlatLafLoader() {
        return new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                if (!"com.formdev.flatlaf.FlatLaf".equals(name)) {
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
                if (!"com.formdev.flatlaf.FlatLaf".equals(name)) {
                    return super.findClass(name);
                }
                final String recorderInternal = FlatLafRecorder.class.getName().replace('.', '/');
                final ClassWriter writer = new ClassWriter(0);
                writer.visit(
                        Opcodes.V17, Opcodes.ACC_PUBLIC, "com/formdev/flatlaf/FlatLaf", null, "java/lang/Object", null);

                final MethodVisitor updateUi =
                        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "updateUI", "()V", null, null);
                updateUi.visitCode();
                updateUi.visitMethodInsn(Opcodes.INVOKESTATIC, recorderInternal, "recordUpdateUi", "()V", false);
                updateUi.visitInsn(Opcodes.RETURN);
                updateUi.visitMaxs(0, 0);
                updateUi.visitEnd();

                final MethodVisitor register = writer.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        "registerCustomDefaultsSource",
                        "(Ljava/io/File;)V",
                        null,
                        null);
                register.visitCode();
                register.visitVarInsn(Opcodes.ALOAD, 0);
                register.visitMethodInsn(
                        Opcodes.INVOKESTATIC, recorderInternal, "recordRegister", "(Ljava/io/File;)V", false);
                register.visitInsn(Opcodes.RETURN);
                register.visitMaxs(1, 1);
                register.visitEnd();

                writer.visitEnd();
                final byte[] bytes = writer.toByteArray();
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    private static final class TestCubismLightTheme extends javax.swing.LookAndFeel {
        @Override
        public String getName() {
            return "TestCubismLightTheme";
        }

        @Override
        public String getID() {
            return "TestCubismLightTheme";
        }

        @Override
        public String getDescription() {
            return "Stub FlatLaf look and feel for StartupAppearanceCoordinator tests";
        }

        @Override
        public boolean isNativeLookAndFeel() {
            return false;
        }

        @Override
        public boolean isSupportedLookAndFeel() {
            return true;
        }

        @Override
        public UIDefaults getDefaults() {
            return new UIDefaults();
        }
    }
}
