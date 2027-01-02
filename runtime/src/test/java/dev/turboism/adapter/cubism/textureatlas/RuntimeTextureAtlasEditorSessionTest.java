package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSizeBucket;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import dev.turboism.test.ui.SwingUiTest;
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

@SwingUiTest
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
    void supportsNativeAddResizeAndDeletePageCommandsWithUndoRedoAndLiveIsolation() throws Exception {
        final Fixture fixture = new Fixture();
        final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(
                () -> new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), fixture.view));

        final int initialLiveCount = fixture.modelSource.liveAtlases.size();
        assertEquals(2, session.pages().size());
        assertEquals(2, fixture.view.tabs.getTabCount());

        // 1. Add page via native AddPageCommand
        final int addedIndex = session.addPage("Extra Page", 512, 1024);
        assertEquals(2, addedIndex);
        assertEquals(3, fixture.dataModel.pages.size());
        assertEquals(3, fixture.view.tabs.getTabCount());
        assertEquals(2, fixture.view.tabs.getSelectedIndex());
        assertEquals(1, fixture.undoManager.edits.size());
        assertEquals(initialLiveCount, fixture.modelSource.liveAtlases.size(), "live atlas list must remain untouched");
        assertEquals(3, session.pages().size());
        assertEquals("Extra Page", session.pages().get(2).name());
        assertEquals(512, session.pages().get(2).width());
        assertEquals(1024, session.pages().get(2).height());
        assertTrue(session.selectPage(2));
        assertEquals(2, session.selectedPageIndex());

        // 2. Resize page via native ResizePageCommand (does not mutate live CTextureAtlas dimensions)
        final Atlas originalAtlas = fixture.dataModel.pages.get(2).atlas();
        assertTrue(session.resizePage(2, 1024, 2048));
        assertEquals(2, fixture.undoManager.edits.size());
        assertEquals(1024, session.pages().get(2).width());
        assertEquals(2048, session.pages().get(2).height());
        assertEquals(512, originalAtlas.width(), "live atlas width must remain unchanged before OK");
        assertEquals(1024, originalAtlas.height(), "live atlas height must remain unchanged before OK");
        assertTrue(fixture.dataModel.pages.get(2).container().dirtyCount > 0, "container must be marked dirty");

        // 3. Delete empty page via native DeletePageCommand
        assertTrue(session.deletePage(2));
        assertEquals(3, fixture.undoManager.edits.size());
        assertEquals(2, fixture.dataModel.pages.size());
        assertEquals(2, fixture.view.tabs.getTabCount());
        assertEquals(2, session.pages().size());
        assertEquals(initialLiveCount, fixture.modelSource.liveAtlases.size(), "live atlas list must remain untouched");

        // 4. Undo/Redo inside editor fires tab-rebuild listener on the EDT
        final int rebuildsBeforeUndo = fixture.view.rebuildCount;
        SwingUtilities.invokeAndWait(fixture.undoManager::undo); // undoes delete -> back to 3 pages
        assertEquals(3, fixture.dataModel.pages.size());
        assertEquals(3, fixture.view.tabs.getTabCount());
        assertTrue(fixture.view.rebuildCount > rebuildsBeforeUndo, "undo must trigger view tab rebuild");

        SwingUtilities.invokeAndWait(fixture.undoManager::undo); // undoes resize -> back to 512x1024
        assertEquals(512, session.pages().get(2).width());
        assertEquals(1024, session.pages().get(2).height());

        SwingUtilities.invokeAndWait(fixture.undoManager::redo); // redoes resize -> 1024x2048
        assertEquals(1024, session.pages().get(2).width());
        assertEquals(2048, session.pages().get(2).height());

        SwingUtilities.invokeAndWait(fixture.undoManager::redo); // redoes delete -> back to 2 pages
        assertEquals(2, fixture.dataModel.pages.size());
        assertEquals(2, fixture.view.tabs.getTabCount());
    }

    @Test
    void pageEditBoundariesRejectNonEmptyLastPageInvalidDimensionsAndOverflow() {
        final Fixture fixture = new Fixture();
        final RuntimeTextureAtlasEditorSession session = new RuntimeTextureAtlasEditorSession(
                () -> new RuntimeTextureAtlasEditorSession.GenerationBinding(1, resolver(), fixture.view));

        // Page 0 has childCount = 2 -> cannot delete non-empty page
        assertFalse(session.deletePage(0));
        assertEquals(2, fixture.dataModel.pages.size());

        // Out-of-range indices
        assertFalse(session.deletePage(-1));
        assertFalse(session.deletePage(99));
        assertFalse(session.resizePage(-1, 512, 512));
        assertFalse(session.resizePage(99, 512, 512));

        // Invalid dimensions
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> session.addPage("Bad", 0, 512));
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> session.resizePage(0, 16385, 512));

        // Page 1 is empty -> delete succeeds, leaving 1 page
        assertTrue(session.deletePage(1));
        assertEquals(1, fixture.dataModel.pages.size());

        // Even if remaining page is empty, deleting the last remaining page must return false
        fixture.dataModel.pages.get(0).container().childCount = 0;
        assertFalse(session.deletePage(0));
        assertEquals(1, fixture.dataModel.pages.size());

        // Maximum 32 pages guard
        while (fixture.dataModel.pages.size() < 32) {
            final int idx = session.addPage(null, 256, 256);
            assertTrue(idx >= 0);
        }
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> session.addPage("Overflow", 256, 256));
    }

    @Test
    void pageEditsFailClosedWhenAnyRequiredPageEditAliasIsMissing() {
        final Fixture fixture = new Fixture();
        for (final String omittedAlias : VerifiedTextureAtlasSelectorContract.PAGE_EDIT_ALIASES) {
            final RuntimeTextureAtlasEditorSession session =
                    new RuntimeTextureAtlasEditorSession(() -> new RuntimeTextureAtlasEditorSession.GenerationBinding(
                            1, resolverWithout(omittedAlias), fixture.view));
            assertEquals(-1, session.addPage("Fail", 512, 512), "addPage must fail closed without " + omittedAlias);
            assertFalse(session.deletePage(1), "deletePage must fail closed without " + omittedAlias);
            assertFalse(session.resizePage(0, 512, 512), "resizePage must fail closed without " + omittedAlias);
        }
        assertEquals(0, fixture.undoManager.edits.size(), "no edits should be recorded when failing closed");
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
        return resolverWithout(null);
    }

    private static VerifiedMemberResolver resolverWithout(final String omittedAlias) {
        final List<StaticSelector> all = List.of(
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
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.IMPL_CONTAINER,
                        PageState.class,
                        "container",
                        descriptor(Container.class)),
                method(
                        "cubism.texture-atlas.data-model.model-source",
                        DataModel.class,
                        "modelSource",
                        descriptor(ModelSource.class)),
                constructor(
                        "cubism.texture-atlas.atlas.create",
                        Atlas.class,
                        "(" + typeDesc(ModelSource.class) + "Ljava/lang/String;II)V"),
                method("cubism.texture-atlas.atlas.name", Atlas.class, "name", "()Ljava/lang/String;"),
                method("cubism.texture-atlas.atlas.width", Atlas.class, "width", "()I"),
                method("cubism.texture-atlas.atlas.height", Atlas.class, "height", "()I"),
                method("cubism.texture-atlas.atlas.entries", Atlas.class, "entries", "()Ljava/util/List;"),
                method("cubism.texture-atlas.entry.image", Entry.class, "image", descriptor(Image.class)),
                method("cubism.texture-atlas.image.width", Image.class, "width", "()I"),
                method("cubism.texture-atlas.image.height", Image.class, "height", "()I"),
                method(
                        "cubism.texture-atlas.page-edit.data-model.pages",
                        DataModel.class,
                        "pages",
                        "()Ljava/util/ArrayList;"),
                method(
                        "cubism.texture-atlas.page-edit.data-model.undo-manager",
                        DataModel.class,
                        "undoManager",
                        descriptor(UndoManager.class)),
                constructor(
                        "cubism.texture-atlas.page-edit.page-state.create",
                        PageState.class,
                        "(" + typeDesc(Atlas.class) + "ILjava/lang/String;II" + typeDesc(UndoManager.class) + ")V"),
                method("cubism.texture-atlas.page-edit.page-state.width", PageState.class, "width", "()I"),
                method("cubism.texture-atlas.page-edit.page-state.height", PageState.class, "height", "()I"),
                method("cubism.texture-atlas.page-edit.page-state.resize", PageState.class, "resize", "(II)V"),
                method("cubism.texture-atlas.page-edit.container.child-count", Container.class, "getChildCount", "()I"),
                method("cubism.texture-atlas.page-edit.container.set-dirty", Container.class, "setDirty", "()V"),
                constructor(
                        "cubism.texture-atlas.page-edit.command.add.create",
                        AddPageCommand.class,
                        "(" + typeDesc(DataModel.class) + typeDesc(PageState.class) + "I)V"),
                method("cubism.texture-atlas.page-edit.command.add.redo", AddPageCommand.class, "redo", "()V"),
                constructor(
                        "cubism.texture-atlas.page-edit.command.delete.create",
                        DeletePageCommand.class,
                        "(" + typeDesc(DataModel.class) + typeDesc(PageState.class) + ")V"),
                method("cubism.texture-atlas.page-edit.command.delete.redo", DeletePageCommand.class, "redo", "()V"),
                constructor(
                        "cubism.texture-atlas.page-edit.command.resize.create",
                        ResizePageCommand.class,
                        "(" + typeDesc(PageState.class) + "IIII)V"),
                method("cubism.texture-atlas.page-edit.command.resize.redo", ResizePageCommand.class, "redo", "()V"),
                method("cubism.texture-atlas.page-edit.command.set-can-redo", BaseCommand.class, "setCanRedo", "(Z)V"),
                method(
                        "cubism.texture-atlas.page-edit.command.add-listener",
                        BaseCommand.class,
                        "addListener",
                        "(" + typeDesc(UndoRedoListener.class) + ")V"),
                method(
                        "cubism.texture-atlas.page-edit.undo-manager.add-edit",
                        UndoManager.class,
                        "addEdit",
                        "(Ljavax/swing/undo/UndoableEdit;)Z"),
                StaticSelector.method(
                        "cubism.texture-atlas.page-edit.view.rebuild-tabs",
                        View.class.getName().replace('.', '/'),
                        "rebuildTabs",
                        "()V",
                        StaticSelector.ACCESS_PRIVATE));
        final List<StaticSelector> filtered = omittedAlias == null
                ? all
                : all.stream().filter(s -> !s.alias().equals(omittedAlias)).toList();
        return TestVerifiedResolvers.create(
                "5.3.02",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasSelectorContract.CAPABILITY_ID),
                filtered,
                RuntimeTextureAtlasEditorSessionTest.class.getClassLoader());
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.method(
                alias, owner.getName().replace('.', '/'), name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static StaticSelector constructor(final String alias, final Class<?> owner, final String descriptor) {
        return StaticSelector.constructor(
                alias, owner.getName().replace('.', '/'), descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static String descriptor(final Class<?> type) {
        return "()" + typeDesc(type);
    }

    private static String typeDesc(final Class<?> type) {
        return "L" + type.getName().replace('.', '/') + ";";
    }

    @FunctionalInterface
    public interface UndoRedoListener {
        void onEvent(Object event);
    }

    public abstract static class BaseCommand extends javax.swing.undo.AbstractUndoableEdit {
        private boolean canRedo;
        private final java.util.List<UndoRedoListener> listeners = new java.util.ArrayList<>();

        public void setCanRedo(final boolean value) {
            this.canRedo = value;
        }

        public void addListener(final UndoRedoListener listener) {
            this.listeners.add(listener);
        }

        @Override
        public boolean canRedo() {
            return canRedo;
        }

        @Override
        public void redo() {
            if (!canRedo) {
                throw new javax.swing.undo.CannotRedoException();
            }
            doRedo();
            canRedo = false;
            fireListeners();
        }

        @Override
        public void undo() {
            doUndo();
            canRedo = true;
            fireListeners();
        }

        private void fireListeners() {
            for (final UndoRedoListener listener : listeners) {
                listener.onEvent(this);
            }
        }

        protected abstract void doRedo();

        protected abstract void doUndo();
    }

    public static final class AddPageCommand extends BaseCommand {
        private final DataModel dataModel;
        private final PageState pageState;
        private final int insertIndex;

        public AddPageCommand(final DataModel dataModel, final PageState pageState, final int insertIndex) {
            this.dataModel = dataModel;
            this.pageState = pageState;
            this.insertIndex = insertIndex;
        }

        @Override
        public void redo() {
            super.redo();
        }

        @Override
        protected void doRedo() {
            final int index = insertIndex < 0 ? dataModel.pages.size() : insertIndex;
            dataModel.pages.add(index, pageState);
        }

        @Override
        protected void doUndo() {
            dataModel.pages.remove(pageState);
        }
    }

    public static final class DeletePageCommand extends BaseCommand {
        private final DataModel dataModel;
        private final PageState pageState;
        private int removedIndex = -1;

        public DeletePageCommand(final DataModel dataModel, final PageState pageState) {
            this.dataModel = dataModel;
            this.pageState = pageState;
        }

        @Override
        public void redo() {
            super.redo();
        }

        @Override
        protected void doRedo() {
            removedIndex = dataModel.pages.indexOf(pageState);
            if (removedIndex >= 0) {
                dataModel.pages.remove(removedIndex);
            }
        }

        @Override
        protected void doUndo() {
            if (removedIndex >= 0) {
                dataModel.pages.add(Math.min(removedIndex, dataModel.pages.size()), pageState);
            }
        }
    }

    public static final class ResizePageCommand extends BaseCommand {
        private final PageState pageState;
        private final int oldWidth;
        private final int oldHeight;
        private final int newWidth;
        private final int newHeight;

        public ResizePageCommand(
                final PageState pageState,
                final int oldWidth,
                final int oldHeight,
                final int newWidth,
                final int newHeight) {
            this.pageState = pageState;
            this.oldWidth = oldWidth;
            this.oldHeight = oldHeight;
            this.newWidth = newWidth;
            this.newHeight = newHeight;
        }

        @Override
        public void redo() {
            super.redo();
        }

        @Override
        protected void doRedo() {
            pageState.resize(newWidth, newHeight);
        }

        @Override
        protected void doUndo() {
            pageState.resize(oldWidth, oldHeight);
        }
    }

    public static final class UndoManager {
        final java.util.List<BaseCommand> edits = new java.util.ArrayList<>();
        int cursor;

        public boolean addEdit(final javax.swing.undo.UndoableEdit edit) {
            while (edits.size() > cursor) {
                edits.remove(edits.size() - 1);
            }
            edits.add((BaseCommand) edit);
            cursor = edits.size();
            return true;
        }

        void undo() {
            if (cursor > 0) {
                cursor--;
                edits.get(cursor).undo();
            }
        }

        void redo() {
            if (cursor < edits.size()) {
                edits.get(cursor).redo();
                cursor++;
            }
        }
    }

    public static final class ModelSource {
        final java.util.List<Atlas> liveAtlases = new java.util.ArrayList<>();
    }

    public static final class Container {
        int childCount;
        int dirtyCount;

        Container(final int childCount) {
            this.childCount = childCount;
        }

        public int getChildCount() {
            return childCount;
        }

        public void setDirty() {
            dirtyCount++;
        }
    }

    public static final class View extends JPanel {
        private final DataModel dataModel;
        final javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
        int rebuildCount;

        View(final DataModel dataModel) {
            super(new BorderLayout());
            this.dataModel = dataModel;
            add(tabs, BorderLayout.CENTER);
            tabs.addChangeListener(event -> {
                final int idx = tabs.getSelectedIndex();
                if (idx >= 0 && idx < dataModel.pages.size()) {
                    dataModel.currentPage = dataModel.pages.get(idx);
                }
            });
            rebuildTabs();
        }

        public DataModel dataModel() {
            return dataModel;
        }

        private final void rebuildTabs() {
            rebuildCount++;
            tabs.removeAll();
            for (final PageState page : dataModel.pages) {
                tabs.addTab(page.name, new JPanel());
            }
            if (!dataModel.pages.isEmpty()) {
                final int idx = dataModel.pages.indexOf(dataModel.currentPage);
                tabs.setSelectedIndex(idx >= 0 ? idx : 0);
            }
        }
    }

    public static final class DataModel {
        private PageState currentPage;
        final java.util.ArrayList<PageState> pages = new java.util.ArrayList<>();
        final UndoManager undoManager;
        final ModelSource modelSource;

        DataModel(
                final PageState initialPage,
                final PageState secondPage,
                final UndoManager undoManager,
                final ModelSource modelSource) {
            this.currentPage = initialPage;
            this.pages.add(initialPage);
            this.pages.add(secondPage);
            this.undoManager = undoManager;
            this.modelSource = modelSource;
        }

        public PageState currentPage() {
            return currentPage;
        }

        public java.util.ArrayList<PageState> pages() {
            return pages;
        }

        public UndoManager undoManager() {
            return undoManager;
        }

        public ModelSource modelSource() {
            return modelSource;
        }
    }

    public static final class PageState {
        private final Atlas atlas;
        private final Container container;
        private final String name;
        private int width;
        private int height;

        PageState(final Atlas atlas, final int childCount) {
            this.atlas = atlas;
            this.container = new Container(childCount);
            this.name = atlas.name();
            this.width = atlas.width();
            this.height = atlas.height();
        }

        public PageState(
                final Atlas atlas,
                final int index,
                final String name,
                final int width,
                final int height,
                final UndoManager undoManager) {
            this.atlas = atlas;
            this.container = new Container(0);
            this.name = name;
            this.width = width;
            this.height = height;
        }

        public Atlas atlas() {
            return atlas;
        }

        public Container container() {
            return container;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public void resize(final int width, final int height) {
            this.width = width;
            this.height = height;
        }
    }

    public static final class Atlas {
        private final String name;
        private final int width;
        private final int height;
        private final List<Entry> entries;

        Atlas(final String name, final int width, final int height, final List<Entry> entries) {
            this.name = name;
            this.width = width;
            this.height = height;
            this.entries = entries;
        }

        public Atlas(final ModelSource modelSource, final String name, final int width, final int height) {
            this.name = name;
            this.width = width;
            this.height = height;
            this.entries = List.of();
        }

        public String name() {
            return name;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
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
        final ModelSource modelSource = new ModelSource();
        final UndoManager undoManager = new UndoManager();
        final Atlas firstAtlas =
                new Atlas("Texture 0", 512, 512, List.of(new Entry(new Image(4, 3)), new Entry(new Image(2, 2))));
        final Atlas secondAtlas = new Atlas("Texture 1", 256, 256, List.of(new Entry(new Image(8, 8))));
        final PageState firstPage = new PageState(firstAtlas, 2);
        final PageState secondPage = new PageState(secondAtlas, 0);
        final DataModel dataModel;
        final View view;

        Fixture() {
            modelSource.liveAtlases.add(firstAtlas);
            modelSource.liveAtlases.add(secondAtlas);
            dataModel = new DataModel(firstPage, secondPage, undoManager, modelSource);
            view = new View(dataModel);
        }
    }
}
