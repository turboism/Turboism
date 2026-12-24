package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSizeBucket;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import java.awt.BorderLayout;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class RuntimeTextureAtlasEditorSessionTest {

    @Test
    void absentViewReturnsEmptyForBothProjections() {
        final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(() -> null);

        assertTrue(session.summary().isEmpty());
        assertTrue(session.selectedTexture().isEmpty());
    }

    @Test
    void stableSessionRequiresOneGenerationBoundResolverAndView() {
        final Fixture fixture = new Fixture();
        final AtomicReference<RuntimeTextureAtlasEditorSession.GenerationBinding> binding = new AtomicReference<>();
        final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(binding::get);

        assertTrue(session.summary().isEmpty());
        assertTrue(session.selectedTexture().isEmpty());

        binding.set(new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), fixture.view));
        assertTrue(session.selectedTexture().isPresent());

        binding.set(null);
        assertTrue(session.summary().isEmpty());
        assertTrue(session.selectedTexture().isEmpty());
    }

    @Test
    void failsClosedWhenNoSameGenerationPairIsAvailable() {
        final Fixture fixture = new Fixture();
        final AtomicReference<RuntimeTextureAtlasEditorSession.GenerationBinding> binding = new AtomicReference<>(
                new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), fixture.view));
        final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(binding::get);

        binding.set(null);

        assertTrue(session.selectedTexture().isEmpty());
    }

    @Test
    void readsCurrentPageWithoutRequiringModelImageSelection() {
        final Fixture fixture = new Fixture();
        final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(
                () -> new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), fixture.view));

        assertEquals(
                new TextureAtlasSummary(
                        2, 1, List.of(new TextureAtlasSizeBucket(4, 3, 1), new TextureAtlasSizeBucket(2, 2, 1))),
                session.selectedTexture().orElseThrow());

        fixture.dataModel.currentPage = fixture.secondPage;

        assertEquals(
                new TextureAtlasSummary(1, 1, List.of(new TextureAtlasSizeBucket(8, 8, 1))),
                session.selectedTexture().orElseThrow());
    }

    @Test
    void isAvailableReflectsTheLiveBinding() {
        final Fixture fixture = new Fixture();
        final AtomicReference<RuntimeTextureAtlasEditorSession.GenerationBinding> binding = new AtomicReference<>();
        final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(binding::get);

        assertFalse(session.isAvailable(), "an unbound session reports unavailable");

        binding.set(new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), fixture.view));
        assertTrue(session.isAvailable(), "a live binding reports available");

        binding.set(null);
        assertFalse(session.isAvailable(), "a detached session reports unavailable again");
        assertFalse(
                RuntimeTextureAtlasEditorSession.unavailable().isAvailable(),
                "the permanently detached session reports unavailable");
    }

    @Test
    void supportsAddDeleteAndResizePageControls() {
        final Fixture fixture = new Fixture();
        final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(
                () -> new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), fixture.view));

        final int addedIndex = session.addPage("Extra Page", 512, 1024);
        assertEquals(1, addedIndex);
        assertEquals(1, fixture.dataModel.addedPages.size());
        assertEquals("Extra Page:512x1024", fixture.dataModel.addedPages.get(0));

        assertTrue(session.resizePage(0, 1024, 2048));
        assertEquals("0:1024x2048", fixture.dataModel.lastResized);

        assertTrue(session.deletePage(0));
        assertEquals(0, fixture.dataModel.lastDeletedIndex);

        assertFalse(session.deletePage(99));
        assertFalse(session.resizePage(99, 512, 512));
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> session.addPage("Bad", 0, 512));
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> session.resizePage(0, 16385, 512));
    }

    @Test
    void openEditorReturnsImmediatelyWhenViewIsAlreadyShowing() throws Exception {
        final AtomicInteger registrarCalls = new AtomicInteger();
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        final JPanel view = new JPanel(new BorderLayout());
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = new JDialog();
                dialog.getContentPane().add(view);
                dialog.pack();
                dialog.setVisible(true);
                dialogRef.set(dialog);
            });
            final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(
                    () -> new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), view),
                    listener -> {
                        registrarCalls.incrementAndGet();
                        return () -> {};
                    },
                    500L,
                    500L);

            assertTrue(session.openEditor());
            assertEquals(0, registrarCalls.get(), "already-showing view must return without registering listeners");
            assertEquals(0, view.getHierarchyListeners().length);
        } finally {
            disposeOnEdt(dialogRef.get());
        }
    }

    @Test
    void openEditorCompletesOnDeferredBindAndShowAndCleansUpListeners() throws Exception {
        final RuntimeTextureAtlasEditorUi ui = new RuntimeTextureAtlasEditorUi();
        ui.bind(1, resolver());
        final AtomicReference<JFrame> frameRef = new AtomicReference<>();
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        final JPanel view = new JPanel(new BorderLayout());
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = new JFrame();
                final JMenuBar bar = new JMenuBar();
                final JMenu menu = new JMenu("Modeling");
                final JMenuItem item = new JMenuItem("Texture Atlas");
                item.setActionCommand("CMD_TEXTURE_ATLAS");
                item.addActionListener(event -> {
                    ui.ingress().accept(view);
                    SwingUtilities.invokeLater(() -> {
                        final JDialog dialog = new JDialog(frame, false);
                        dialog.getContentPane().add(view);
                        dialog.pack();
                        dialog.setVisible(true);
                        dialogRef.set(dialog);
                    });
                });
                menu.add(item);
                bar.add(menu);
                frame.setJMenuBar(bar);
                frame.pack();
                frame.setVisible(true);
                frameRef.set(frame);
            });
            final RuntimeTextureAtlasEditorSession session =
                    new RuntimeTextureAtlasEditorSession(ui::binding, ui::registerBindListener, 3_000L, 3_000L);

            assertTrue(session.openEditor(), "deferred bind + show must complete openEditor");
            assertEquals(0, ui.bindListenerCountForTest(), "bind listener must be unregistered in finally");
            assertEquals(0, view.getHierarchyListeners().length, "hierarchy listener must be removed in finally");
        } finally {
            ui.close();
            disposeOnEdt(dialogRef.get());
            disposeOnEdt(frameRef.get());
        }
    }

    @Test
    void openEditorTimesOutAndCleansUpListenersWhenWindowNeverShows() throws Exception {
        final RuntimeTextureAtlasEditorUi ui = new RuntimeTextureAtlasEditorUi();
        ui.bind(1, resolver());
        final AtomicReference<JFrame> frameRef = new AtomicReference<>();
        final JPanel view = new JPanel(new BorderLayout());
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = new JFrame();
                final JMenuBar bar = new JMenuBar();
                final JMenu menu = new JMenu("Modeling");
                final JMenuItem item = new JMenuItem("Texture Atlas");
                item.setActionCommand("CMD_TEXTURE_ATLAS");
                item.addActionListener(event -> ui.ingress().accept(view));
                menu.add(item);
                bar.add(menu);
                frame.setJMenuBar(bar);
                frame.pack();
                frame.setVisible(true);
                frameRef.set(frame);
            });
            final RuntimeTextureAtlasEditorSession session =
                    new RuntimeTextureAtlasEditorSession(ui::binding, ui::registerBindListener, 150L, 150L);

            assertFalse(session.openEditor(), "timeout must fail closed with false");
            assertEquals(0, ui.bindListenerCountForTest(), "bind listener must be unregistered after timeout");
            assertEquals(0, view.getHierarchyListeners().length, "hierarchy listener must be removed after timeout");
        } finally {
            ui.close();
            disposeOnEdt(frameRef.get());
        }
    }

    @Test
    void openEditorPreservesInterruptFlagAndCleansUpListeners() throws Exception {
        final RuntimeTextureAtlasEditorUi ui = new RuntimeTextureAtlasEditorUi();
        ui.bind(1, resolver());
        final AtomicReference<JFrame> frameRef = new AtomicReference<>();
        final CountDownLatch clicked = new CountDownLatch(1);
        final JPanel view = new JPanel(new BorderLayout());
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = new JFrame();
                final JMenuBar bar = new JMenuBar();
                final JMenu menu = new JMenu("Modeling");
                final JMenuItem item = new JMenuItem("Texture Atlas");
                item.setActionCommand("CMD_TEXTURE_ATLAS");
                item.addActionListener(event -> {
                    ui.ingress().accept(view);
                    clicked.countDown();
                });
                menu.add(item);
                bar.add(menu);
                frame.setJMenuBar(bar);
                frame.pack();
                frame.setVisible(true);
                frameRef.set(frame);
            });
            final RuntimeTextureAtlasEditorSession session =
                    new RuntimeTextureAtlasEditorSession(ui::binding, ui::registerBindListener, 5_000L, 5_000L);
            final AtomicBoolean opened = new AtomicBoolean(true);
            final AtomicBoolean interruptedAfterReturn = new AtomicBoolean(false);
            final Thread caller = new Thread(
                    () -> {
                        opened.set(session.openEditor());
                        interruptedAfterReturn.set(Thread.currentThread().isInterrupted());
                    },
                    "test-texture-atlas-open-interrupt");
            caller.start();
            assertTrue(clicked.await(3, TimeUnit.SECONDS));
            caller.interrupt();
            caller.join(3_000L);

            assertFalse(caller.isAlive(), "interrupted openEditor call must return promptly");
            assertFalse(opened.get(), "interrupted openEditor must fail closed");
            assertTrue(interruptedAfterReturn.get(), "interrupt flag must be restored");
            assertEquals(0, ui.bindListenerCountForTest(), "bind listener must be unregistered on interrupt");
            assertEquals(0, view.getHierarchyListeners().length, "hierarchy listener must be removed on interrupt");
        } finally {
            ui.close();
            disposeOnEdt(frameRef.get());
        }
    }

    @Test
    void confirmEditorCompletesOnDeferredDialogCloseAndCleansUpListeners() throws Exception {
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        final JPanel view = new JPanel(new BorderLayout());
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = new JDialog();
                final JButton ok = new JButton("OK");
                ok.addActionListener(event -> SwingUtilities.invokeLater(dialog::dispose));
                view.add(ok, BorderLayout.SOUTH);
                dialog.getContentPane().add(view);
                dialog.getRootPane().setDefaultButton(ok);
                dialog.pack();
                dialog.setVisible(true);
                dialogRef.set(dialog);
            });
            final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(
                    () -> new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), view),
                    ignored -> () -> {},
                    3_000L,
                    3_000L);

            assertTrue(session.confirmEditor(), "deferred dialog disposal must complete confirmEditor");
            assertEquals(0, sessionWindowListenerCount(dialogRef.get()), "window listener must be removed");
            assertEquals(0, view.getHierarchyListeners().length, "hierarchy listener must be removed");
        } finally {
            disposeOnEdt(dialogRef.get());
        }
    }

    @Test
    void confirmEditorTimesOutAndCleansUpListenersWhenDialogStaysOpen() throws Exception {
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        final JPanel view = new JPanel(new BorderLayout());
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = new JDialog();
                final JButton ok = new JButton("OK");
                view.add(ok, BorderLayout.SOUTH);
                dialog.getContentPane().add(view);
                dialog.getRootPane().setDefaultButton(ok);
                dialog.pack();
                dialog.setVisible(true);
                dialogRef.set(dialog);
            });
            final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(
                    () -> new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), view),
                    ignored -> () -> {},
                    150L,
                    150L);

            assertFalse(session.confirmEditor(), "timeout must fail closed with false");
            assertEquals(0, sessionWindowListenerCount(dialogRef.get()), "window listener must be removed");
            assertEquals(0, view.getHierarchyListeners().length, "hierarchy listener must be removed");
        } finally {
            disposeOnEdt(dialogRef.get());
        }
    }

    @Test
    void confirmEditorPreservesInterruptFlagAndCleansUpListeners() throws Exception {
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        final CountDownLatch clicked = new CountDownLatch(1);
        final JPanel view = new JPanel(new BorderLayout());
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = new JDialog();
                final JButton ok = new JButton("OK");
                ok.addActionListener(event -> clicked.countDown());
                view.add(ok, BorderLayout.SOUTH);
                dialog.getContentPane().add(view);
                dialog.getRootPane().setDefaultButton(ok);
                dialog.pack();
                dialog.setVisible(true);
                dialogRef.set(dialog);
            });
            final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(
                    () -> new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), view),
                    ignored -> () -> {},
                    5_000L,
                    5_000L);
            final AtomicBoolean closed = new AtomicBoolean(true);
            final AtomicBoolean interruptedAfterReturn = new AtomicBoolean(false);
            final Thread caller = new Thread(
                    () -> {
                        closed.set(session.confirmEditor());
                        interruptedAfterReturn.set(Thread.currentThread().isInterrupted());
                    },
                    "test-texture-atlas-close-interrupt");
            caller.start();
            assertTrue(clicked.await(3, TimeUnit.SECONDS));
            caller.interrupt();
            caller.join(3_000L);

            assertFalse(caller.isAlive(), "interrupted confirmEditor must return promptly");
            assertFalse(closed.get(), "interrupted confirmEditor must fail closed");
            assertTrue(interruptedAfterReturn.get(), "interrupt flag must be restored");
            assertEquals(0, sessionWindowListenerCount(dialogRef.get()), "window listener must be removed");
            assertEquals(0, view.getHierarchyListeners().length, "hierarchy listener must be removed");
        } finally {
            disposeOnEdt(dialogRef.get());
        }
    }

    private static long sessionWindowListenerCount(final java.awt.Window window) {
        return java.util.Arrays.stream(window.getWindowListeners())
                .filter(listener ->
                        listener.getClass().getName().startsWith(RuntimeTextureAtlasEditorSession.class.getName()))
                .count();
    }

    private static void disposeOnEdt(final java.awt.Window window) throws Exception {
        if (window == null) return;
        SwingUtilities.invokeAndWait(window::dispose);
    }

    private static VerifiedMemberResolver resolver() {
        return TestVerifiedResolvers.create(
                "5.3.02",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasSelectorContract.CAPABILITY_ID),
                List.of(
                        method(
                                VerifiedTextureAtlasNativeInvocationAdapter.STATISTICS_VIEW_DATA_MODEL,
                                View.class,
                                "dataModel",
                                descriptor(DataModel.class)),
                        method(
                                VerifiedTextureAtlasNativeInvocationAdapter.STATISTICS_DATA_MODEL_CURRENT_PAGE,
                                DataModel.class,
                                "currentPage",
                                descriptor(PageState.class)),
                        method(
                                VerifiedTextureAtlasNativeInvocationAdapter.STATISTICS_PAGE_STATE_ATLAS,
                                PageState.class,
                                "atlas",
                                descriptor(Atlas.class)),
                        method("cubism.texture-atlas.atlas.entries", Atlas.class, "entries", "()Ljava/util/List;"),
                        method("cubism.texture-atlas.entry.image", Entry.class, "image", descriptor(Image.class)),
                        method("cubism.texture-atlas.image.width", Image.class, "width", "()I"),
                        method("cubism.texture-atlas.image.height", Image.class, "height", "()I")),
                RuntimeTextureAtlasEditorSessionTest.class.getClassLoader());
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.method(
                alias, owner.getName().replace('.', '/'), name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static String descriptor(final Class<?> type) {
        return "()L" + type.getName().replace('.', '/') + ";";
    }

    public static final class View {
        private final DataModel dataModel;

        View(final DataModel dataModel) {
            this.dataModel = dataModel;
        }

        public DataModel dataModel() {
            return dataModel;
        }
    }

    public static final class DataModel {
        private PageState currentPage;
        final java.util.List<String> addedPages = new java.util.ArrayList<>();
        String lastResized;
        int lastDeletedIndex = -1;

        DataModel(final PageState currentPage) {
            this.currentPage = currentPage;
        }

        public PageState currentPage() {
            return currentPage;
        }

        public int addPage(final String name, final int width, final int height) {
            addedPages.add(name + ":" + width + "x" + height);
            return addedPages.size();
        }

        public boolean deletePage(final int pageIndex) {
            lastDeletedIndex = pageIndex;
            return true;
        }

        public boolean resizePage(final int pageIndex, final int width, final int height) {
            lastResized = pageIndex + ":" + width + "x" + height;
            return true;
        }
    }

    public static final class PageState {
        private final Atlas atlas;

        PageState(final Atlas atlas) {
            this.atlas = atlas;
        }

        public Atlas atlas() {
            return atlas;
        }
    }

    public static final class Atlas {
        private final List<Entry> entries;

        Atlas(final List<Entry> entries) {
            this.entries = entries;
        }

        public List<Entry> entries() {
            return entries;
        }
    }

    public static final class Entry {
        private final Image image;

        Entry(final Image image) {
            this.image = image;
        }

        public Image image() {
            return image;
        }
    }

    public static final class Image {
        private final int width;
        private final int height;

        Image(final int width, final int height) {
            this.width = width;
            this.height = height;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }
    }

    private static final class Fixture {
        final PageState secondPage = new PageState(new Atlas(List.of(new Entry(new Image(8, 8)))));
        final DataModel dataModel = new DataModel(
                new PageState(new Atlas(List.of(new Entry(new Image(4, 3)), new Entry(new Image(2, 2))))));
        final View view = new View(dataModel);
    }
}
