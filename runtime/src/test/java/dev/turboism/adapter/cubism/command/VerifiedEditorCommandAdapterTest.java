package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.ui.host.EdtDispatch;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedEditorCommandAdapterTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void clearHost() {
        Host.frame = null;
    }

    @Test
    void reportsAndExecutesOnlyEnabledCommandsPresentInTheCurrentMenu() {
        AtomicInteger calls = new AtomicInteger();
        AtomicBoolean invokedOnEdt = new AtomicBoolean();
        JMenuItem next = item("CMD_NEXT_FRAME", true, calls, invokedOnEdt);
        JMenuItem disabled = item("CMD_DELETE", false, calls, invokedOnEdt);
        Host.install(menu(next, disabled));
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(resolver("5.3.02"));

        assertEquals(Set.of(EditorCommand.NEXT_FRAME), adapter.available());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(EditorCommand.NEXT_FRAME).status());
        assertEquals(1, calls.get());
        assertTrue(invokedOnEdt.get());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter.execute(EditorCommand.DELETE).status());
    }

    @Test
    void failsClosedForMissingHostStateAndUnsupportedVersions() {
        VerifiedEditorCommandAdapter noHost = new VerifiedEditorCommandAdapter(resolver("5.3.02"));
        assertEquals(Set.of(), noHost.available());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noHost.execute(EditorCommand.NEXT_FRAME).status());

        Host.install(menu(item("CMD_EXPAND_WARPDEFORMER", true, new AtomicInteger(), new AtomicBoolean())));
        VerifiedEditorCommandAdapter oldVersion = new VerifiedEditorCommandAdapter(resolver("5.2.03"));
        assertFalse(oldVersion.available().contains(EditorCommand.EXPAND_WARPDEFORMER));
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                oldVersion.execute(EditorCommand.EXPAND_WARPDEFORMER).status());
    }

    @Test
    void sanitizesHostCallbackFailures() {
        JMenuItem failing = new JMenuItem("failing");
        failing.setActionCommand("CMD_NEXT_FRAME");
        failing.addActionListener(ignored -> {
            throw new IllegalStateException("private host detail");
        });
        Host.install(menu(failing));

        EditorCommandResult result =
                new VerifiedEditorCommandAdapter(resolver("5.3.02")).execute(EditorCommand.NEXT_FRAME);

        assertEquals(EditorCommandResult.Status.FAILED, result.status());
        assertEquals(EditorCommand.NEXT_FRAME.id(), result.commandId());
    }

    @Test
    void importMotionKeepsFileCommandWorkOffTheEdtAndTheNativeImportOnIt() throws Exception {
        VerifiedEditorFileCommandOperationsTest.FakeHost fileHost =
                new VerifiedEditorFileCommandOperationsTest.FakeHost();
        fileHost.app.viewContext = fileHost.sceneDoc;
        VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(null, null, fileHost.fileResolver("5.3.05"));

        Path mtnFile = tempDir.resolve("adapter.mtn");
        Files.writeString(mtnFile, "$fps=30\nPARAM_ANGLE_X=0,10,20\n", StandardCharsets.UTF_8);
        VerifiedEditorFileCommandOperationsTest.FakeHost.FakeV5304MotionImporter.INSTANCE.lastImportOnEdt = null;
        Map<String, long[]> baseline = EdtDispatch.labelSnapshot();

        EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MOTION, mtnFile, EditorOverwritePolicy.REPLACE_EXISTING));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals(
                Boolean.TRUE,
                VerifiedEditorFileCommandOperationsTest.FakeHost.FakeV5304MotionImporter.INSTANCE.lastImportOnEdt,
                "the native import must still run on the EDT");
        assertFalse(
                VerifiedEditorFileCommandOperationsTest.FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile.exists(),
                "the prepared temporary motion file must be removed after the native import");
        // Both motion-import phases were dispatched from the caller: had the adapter wrapped the whole
        // file command in one EDT hop, EdtDispatch would have run them inline and counted neither.
        assertEquals(
                1L,
                dispatchedSince(baseline, VerifiedEditorFileCommandOperations.MOTION_IMPORT_SCENE_CHECK_LABEL),
                "the scene pre-check must be a round trip from the calling thread, not an EDT wrapper");
        assertEquals(
                1L,
                dispatchedSince(baseline, VerifiedEditorFileCommandOperations.MOTION_IMPORT_HOST_LABEL),
                "the native import phase must be a round trip from the calling thread");
    }

    @Test
    void exportCollectedAnimationKeepsIoOffEdtAndBracketsHostSnapshotAndSaveOnEdt() throws Exception {
        final Path workDir = tempDir.resolve("collected-adapter");
        Files.createDirectories(workDir);
        final Path cmo3 = workDir.resolve("hero.cmo3");
        Files.writeString(cmo3, "CMO3-BYTES", StandardCharsets.UTF_8);

        final AtomicBoolean edtResponsiveDuringCopy = new AtomicBoolean(false);
        try {
            CollectedAnimationExporterTest.FakeResourceFile.onGetSrcFile = () -> {
                final CountDownLatch probe = new CountDownLatch(1);
                SwingUtilities.invokeLater(probe::countDown);
                try {
                    edtResponsiveDuringCopy.set(probe.await(2, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            };
            final CollectedAnimationExporterTest.FakeAnimation liveAnimation =
                    new CollectedAnimationExporterTest.FakeAnimation(
                            "AdapterCollected",
                            workDir.resolve("AdapterCollected.can3").toFile(),
                            List.of(new CollectedAnimationExporterTest.FakeResourceData(
                                    new CollectedAnimationExporterTest.FakeResourceFile(cmo3.toFile()))));
            CollectedAnimationExporterTest.FakeApp.current =
                    new CollectedAnimationExporterTest.FakeApp(new CollectedAnimationExporterTest.FakeSceneDocument(
                            new CollectedAnimationExporterTest.FakeSceneContent(liveAnimation)));

            final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                    null,
                    null,
                    CollectedAnimationExporterTest.buildResolver(
                            VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE));

            final Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
            final Path zipOut = tempDir.resolve("adapter-collected.zip");
            final EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                    zipOut,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    false,
                    Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));

            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertTrue(Files.isRegularFile(zipOut));
            assertEquals(
                    Boolean.TRUE,
                    CollectedAnimationExporterTest.FakeAnimation.lastSaveAnimationOnEdt.get(),
                    "saveAnimation must run on the EDT");
            assertEquals(
                    Boolean.FALSE,
                    CollectedAnimationExporterTest.FakeResourceFile.lastSetSrcFileOnEdt.get(),
                    "resource collection and path rewriting must run off the EDT");
            assertTrue(edtResponsiveDuringCopy.get(), "Swing EDT must remain responsive during off-EDT copy");
            assertEquals(
                    1L,
                    dispatchedSince(baseline, CollectedAnimationExporter.SNAPSHOT_EDT_LABEL),
                    "snapshot phase must be a round trip from the calling thread, not an outer EDT wrapper");
            assertEquals(
                    1L,
                    dispatchedSince(baseline, CollectedAnimationExporter.SAVE_EDT_LABEL),
                    "save phase must be a round trip from the calling thread");
        } finally {
            CollectedAnimationExporterTest.FakeApp.reset();
            CollectedAnimationExporterTest.FakeSerializer.reset();
            CollectedAnimationExporterTest.FakeAnimation.reset();
            CollectedAnimationExporterTest.FakeResourceManager.reset();
            CollectedAnimationExporterTest.FakeResourceFile.reset();
        }
    }

    private static long dispatchedSince(final Map<String, long[]> baseline, final String label) {
        long[] before = baseline.get(label);
        long[] after = EdtDispatch.labelSnapshot().get(label);
        return (after == null ? 0L : after[0]) - (before == null ? 0L : before[0]);
    }

    private static JMenuItem item(
            final String command, final boolean enabled, final AtomicInteger calls, final AtomicBoolean invokedOnEdt) {
        JMenuItem item = new JMenuItem(command);
        item.setActionCommand(command);
        item.setEnabled(enabled);
        item.addActionListener(ignored -> {
            calls.incrementAndGet();
            invokedOnEdt.set(SwingUtilities.isEventDispatchThread());
        });
        return item;
    }

    private static JMenuBar menu(final JMenuItem... items) {
        JMenuBar bar = new JMenuBar();
        JMenu menu = new JMenu("test");
        for (JMenuItem item : items) menu.add(item);
        bar.add(menu);
        return bar;
    }

    private static VerifiedMemberResolver resolver(final String version) {
        String host = internal(Host.class);
        String frame = internal(Frame.class);
        String window = internal(Window.class);
        String wrapper = internal(MenuBarWrapper.class);
        return TestVerifiedResolvers.create(
                version,
                "adapter.ui.top-menu",
                Set.of("cubism.ui.top-menu"),
                List.of(
                        StaticSelector.staticMethod(
                                "cubism.ui-top-menu.app-controller.instance",
                                host,
                                "instance",
                                "()L" + host + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.app-controller.main-frame",
                                host,
                                "mainFrame",
                                "()L" + frame + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.main-frame.window",
                                frame,
                                "window",
                                "()L" + window + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.window.menu-bar",
                                window,
                                "menuBar",
                                "()L" + wrapper + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.menu-bar.swing",
                                wrapper,
                                "swing",
                                "()Ljavax/swing/JMenuBar;",
                                StaticSelector.ACCESS_PUBLIC)),
                Host.class.getClassLoader());
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public static final class Host {
        private static final Host INSTANCE = new Host();
        static Frame frame;

        public static Host instance() {
            return INSTANCE;
        }

        public Frame mainFrame() {
            return frame;
        }

        static void install(final JMenuBar bar) {
            frame = new Frame(new Window(new MenuBarWrapper(bar)));
        }
    }

    public record Frame(Window window) {}

    public record Window(MenuBarWrapper menuBar) {}

    public record MenuBarWrapper(JMenuBar swing) {}
}
