package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.awt.BorderLayout;
import java.awt.Frame;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class RuntimeTextureAtlasEditorUiTest {

    @Test
    void bindingWithoutPluginPanelsDoesNotDisturbNativeLayout() {
        final RuntimeTextureAtlasEditorUi ui = boundUi();
        final RecordingPanel view = new RecordingPanel();
        view.add(new JLabel("native"), BorderLayout.CENTER);
        view.reset();

        ui.ingress().accept(view);

        assertSame(view, ui.view());
        assertEquals(1, view.getComponentCount());
        assertEquals(0, view.revalidations);
        assertEquals(0, view.repaints);
        ui.close();
        assertEquals(0, view.revalidations);
        assertEquals(0, view.repaints);
    }

    @Test
    void bindingCapturesTheGenerationResolverAndView() {
        final RuntimeTextureAtlasEditorUi ui = boundUi();
        final JPanel view = new JPanel(new BorderLayout());

        ui.ingress().accept(view);

        final var binding = ui.binding();
        assertNotNull(binding);
        assertSame(view, binding.view());
        ui.close();
    }

    @Test
    void closeBeforeBindingRejectsLateIngress() {
        final RuntimeTextureAtlasEditorUi ui = boundUi();
        final JPanel view = new JPanel(new BorderLayout());

        ui.close();
        ui.ingress().accept(view);

        assertNull(ui.view());
        assertNull(ui.binding());
    }

    @Test
    void deactivateDetachesTheViewAndAcceptsTheNextHostGeneration() {
        final RuntimeTextureAtlasEditorUi ui = boundUi();
        final JPanel first = new JPanel(new BorderLayout());
        final JPanel second = new JPanel(new BorderLayout());
        ui.ingress().accept(first);
        assertSame(first, ui.view());

        ui.deactivate();

        assertNull(ui.view());
        assertNull(ui.binding());
        ui.bind(2, resolver());
        ui.ingress().accept(second);
        assertSame(second, ui.view());
        ui.close();
    }

    @Test
    void registerBindListenerNotifiesOnBindUnregistersAndClearsOnClose() {
        final RuntimeTextureAtlasEditorUi ui = boundUi();
        final java.util.List<Object> observed = new java.util.ArrayList<>();
        final dev.turboism.sdk.plugin.Registration registration = ui.registerBindListener(observed::add);
        assertEquals(1, ui.bindListenerCountForTest());

        final JPanel first = new JPanel(new BorderLayout());
        ui.ingress().accept(first);
        assertEquals(List.of(first), observed);

        registration.close();
        assertEquals(0, ui.bindListenerCountForTest());

        final JPanel second = new JPanel(new BorderLayout());
        ui.ingress().accept(second);
        assertEquals(List.of(first), observed, "unregistered listener must not be notified");

        ui.registerBindListener(observed::add);
        assertEquals(1, ui.bindListenerCountForTest());
        ui.close();
        assertEquals(0, ui.bindListenerCountForTest(), "close must clear remaining bind listeners");
    }

    @Test
    void eventBrokerReceivesLifecycleEventsOnViewBindAndTabSwitch() throws Exception {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final RuntimeTextureAtlasEditorUi ui = boundUi();
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("atlas-ui-observer");
            final java.util.List<dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent> events =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch firstEvent = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch secondEvent = new java.util.concurrent.CountDownLatch(2);
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.class, event -> {
                events.add(event);
                firstEvent.countDown();
                secondEvent.countDown();
            });
            owner.activate();
            ui.attachEventBroker(broker);

            final javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
            tabs.addTab("Page 1", new JPanel());
            tabs.addTab("Page 2", new JPanel());
            final JPanel view = new JPanel(new BorderLayout());
            view.add(tabs, BorderLayout.CENTER);

            ui.ingress().accept(view);
            org.junit.jupiter.api.Assertions.assertTrue(
                    firstEvent.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "view bind should publish TextureAtlasLifecycleEvent.After(OPEN_EDITOR)");
            assertEquals(
                    new dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.After(
                            dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR,
                            true,
                            java.util.Optional.empty()),
                    events.get(0));

            javax.swing.SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(1));
            org.junit.jupiter.api.Assertions.assertTrue(
                    secondEvent.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "tab switch should publish TextureAtlasLifecycleEvent.On(DATA_MODEL_CHANGED)");
            assertEquals(
                    new dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.On(
                            dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED),
                    events.get(1));

            ui.close();
            javax.swing.SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(0));
            assertEquals(2, events.size(), "close must detach JTabbedPane ChangeListener");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void disposingDialogDetachesListenersAndStopsTabSwitchEvents() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeTextureAtlasEditorUi ui = boundUi();
            final EventRecorder recorder = attachEventRecorder(ui, scheduler);
            final DialogFixture fixture = createDisplayableDialog();
            try {
                final int baselineChangeListeners = fixture.tabs.getChangeListeners().length;
                final int baselineHierarchyListeners = fixture.tabs.getHierarchyListeners().length;
                final var baselineWindowListeners = java.util.Set.of(fixture.dialog.getWindowListeners());

                ui.ingress().accept(fixture.view);
                assertTrue(recorder.awaitCount(1), "view bind should publish OPEN_EDITOR");
                assertEquals(baselineChangeListeners + 1, fixture.tabs.getChangeListeners().length);
                assertEquals(baselineHierarchyListeners + 1, fixture.tabs.getHierarchyListeners().length);
                final var addedWindowListeners = java.util.Arrays.stream(fixture.dialog.getWindowListeners())
                        .filter(listener -> !baselineWindowListeners.contains(listener))
                        .toList();
                assertEquals(1, addedWindowListeners.size(), "bind must attach one WindowListener to the dialog");

                SwingUtilities.invokeAndWait(() -> fixture.tabs.setSelectedIndex(1));
                assertTrue(recorder.awaitCount(2), "tab switch should publish DATA_MODEL_CHANGED");
                assertEquals(
                        new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED),
                        recorder.events.get(1));

                SwingUtilities.invokeAndWait(fixture.dialog::dispose);
                flushEdt();

                assertFalse(fixture.tabs.isDisplayable());
                assertEquals(baselineChangeListeners, fixture.tabs.getChangeListeners().length);
                assertEquals(baselineHierarchyListeners, fixture.tabs.getHierarchyListeners().length);
                assertFalse(
                        java.util.Arrays.asList(fixture.dialog.getWindowListeners())
                                .contains(addedWindowListeners.get(0)),
                        "dispose must remove the attached WindowListener");

                SwingUtilities.invokeAndWait(() -> fixture.tabs.setSelectedIndex(0));
                flushEdt();
                assertEquals(2, recorder.events.size(), "disposed dialog must not publish further tab switch events");
            } finally {
                SwingUtilities.invokeAndWait(fixture.dialog::dispose);
                ui.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void removingDisplayableTabbedPaneFromHierarchyDetachesListeners() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeTextureAtlasEditorUi ui = boundUi();
            final EventRecorder recorder = attachEventRecorder(ui, scheduler);
            final DialogFixture fixture = createDisplayableDialog();
            try {
                final int baselineChangeListeners = fixture.tabs.getChangeListeners().length;
                final int baselineHierarchyListeners = fixture.tabs.getHierarchyListeners().length;
                final int baselineWindowListeners = fixture.dialog.getWindowListeners().length;

                ui.ingress().accept(fixture.view);
                assertTrue(recorder.awaitCount(1), "view bind should publish OPEN_EDITOR");

                SwingUtilities.invokeAndWait(() -> {
                    fixture.dialog.getContentPane().remove(fixture.view);
                    fixture.dialog.getContentPane().revalidate();
                });
                flushEdt();

                assertFalse(fixture.tabs.isDisplayable());
                assertEquals(baselineChangeListeners, fixture.tabs.getChangeListeners().length);
                assertEquals(baselineHierarchyListeners, fixture.tabs.getHierarchyListeners().length);
                assertEquals(baselineWindowListeners, fixture.dialog.getWindowListeners().length);

                SwingUtilities.invokeAndWait(() -> fixture.tabs.setSelectedIndex(1));
                flushEdt();
                assertEquals(1, recorder.events.size(), "detached tabbed pane must not emit DATA_MODEL_CHANGED");
            } finally {
                SwingUtilities.invokeAndWait(fixture.dialog::dispose);
                ui.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void disposedDialogAndTabbedPaneAreGarbageCollectedWhileUiRemainsReachable() throws Exception {
        final RuntimeTextureAtlasEditorUi ui = boundUi();
        try {
            final WeakDialogRefs refs = bindAndDisposeDialog(ui);
            assertTrue(
                    awaitGarbageCollection(refs.tabsRef, refs.dialogRef),
                    "JTabbedPane and JDialog must be garbage-collected after dialog disposal");
            assertNull(refs.tabsRef.get());
            assertNull(refs.dialogRef.get());
            assertNotNull(ui);
        } finally {
            ui.close();
        }
    }

    @Test
    void nonDisplayableViewDuringConstructionRemainsBoundUntilDisplayedAndDisposed() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeTextureAtlasEditorUi ui = boundUi();
            final EventRecorder recorder = attachEventRecorder(ui, scheduler);
            final JTabbedPane tabs = createTabs();
            final JPanel view = new JPanel(new BorderLayout());
            view.add(tabs, BorderLayout.CENTER);
            final int baselineChangeListeners = tabs.getChangeListeners().length;
            final int baselineHierarchyListeners = tabs.getHierarchyListeners().length;

            assertFalse(tabs.isDisplayable());
            ui.ingress().accept(view);
            assertTrue(recorder.awaitCount(1), "non-displayable view bind should publish OPEN_EDITOR");

            SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(1));
            assertTrue(
                    recorder.awaitCount(2),
                    "non-displayable view during construction must still emit DATA_MODEL_CHANGED");

            final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
            final AtomicReference<Set<java.awt.event.WindowListener>> baselineDialogWindowListeners =
                    new AtomicReference<>(Set.of());
            try {
                SwingUtilities.invokeAndWait(() -> {
                    final JDialog dialog = new JDialog((Frame) null, "Atlas", false);
                    dialog.pack();
                    baselineDialogWindowListeners.set(Set.of(dialog.getWindowListeners()));
                    dialog.getContentPane().add(view, BorderLayout.CENTER);
                    dialog.pack();
                    dialogRef.set(dialog);
                });
                flushEdt();
                assertTrue(tabs.isDisplayable());
                final var addedWindowListeners = java.util.Arrays.stream(
                                dialogRef.get().getWindowListeners())
                        .filter(listener -> !baselineDialogWindowListeners.get().contains(listener))
                        .toList();
                assertEquals(1, addedWindowListeners.size());

                SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(0));
                assertTrue(recorder.awaitCount(3), "tab switch after becoming displayable should still publish");

                SwingUtilities.invokeAndWait(() -> dialogRef.get().dispose());
                flushEdt();

                assertFalse(tabs.isDisplayable());
                assertEquals(baselineChangeListeners, tabs.getChangeListeners().length);
                assertEquals(baselineHierarchyListeners, tabs.getHierarchyListeners().length);
                assertFalse(
                        java.util.Arrays.asList(dialogRef.get().getWindowListeners())
                                .contains(addedWindowListeners.get(0)),
                        "dispose must remove the attached WindowListener");

                SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(1));
                flushEdt();
                assertEquals(3, recorder.events.size(), "disposal after display must detach listeners");
            } finally {
                final JDialog dialog = dialogRef.get();
                if (dialog != null) {
                    SwingUtilities.invokeAndWait(dialog::dispose);
                }
                ui.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void rebindingAfterHideShowOrDisposeRestoresLifecycleEvents() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeTextureAtlasEditorUi ui = boundUi();
            final EventRecorder recorder = attachEventRecorder(ui, scheduler);
            final DialogFixture first = createDisplayableDialog();
            final DialogFixture second = createDisplayableDialog();
            try {
                final int baselineChangeListeners = first.tabs.getChangeListeners().length;

                ui.ingress().accept(first.view);
                assertTrue(recorder.awaitCount(1));

                // Re-binding the same still-displayable dialog (e.g. hide + show) must not duplicate listeners.
                ui.ingress().accept(first.view);
                assertTrue(recorder.awaitCount(2));
                assertEquals(baselineChangeListeners + 1, first.tabs.getChangeListeners().length);

                SwingUtilities.invokeAndWait(() -> first.tabs.setSelectedIndex(1));
                assertTrue(recorder.awaitCount(3));
                assertEquals(3, recorder.events.size());

                // Dispose first dialog, then re-pack and re-bind the same view: listeners must re-attach.
                SwingUtilities.invokeAndWait(first.dialog::dispose);
                flushEdt();
                assertEquals(baselineChangeListeners, first.tabs.getChangeListeners().length);

                SwingUtilities.invokeAndWait(first.dialog::pack);
                flushEdt();
                ui.ingress().accept(first.view);
                assertTrue(recorder.awaitCount(4));
                assertEquals(baselineChangeListeners + 1, first.tabs.getChangeListeners().length);

                SwingUtilities.invokeAndWait(() -> first.tabs.setSelectedIndex(0));
                assertTrue(recorder.awaitCount(5));

                // Opening a new dialog detaches the previous dialog and binds the new one.
                ui.ingress().accept(second.view);
                assertTrue(recorder.awaitCount(6));
                assertEquals(baselineChangeListeners, first.tabs.getChangeListeners().length);

                SwingUtilities.invokeAndWait(() -> second.tabs.setSelectedIndex(1));
                assertTrue(recorder.awaitCount(7));
                assertEquals(
                        new TextureAtlasLifecycleEvent.After(
                                TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty()),
                        recorder.events.get(5));
                assertEquals(
                        new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED),
                        recorder.events.get(6));
            } finally {
                SwingUtilities.invokeAndWait(() -> {
                    first.dialog.dispose();
                    second.dialog.dispose();
                });
                ui.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void deactivateAndCloseAreIdempotentAfterTabbedPaneIsGarbageCollected() throws Exception {
        final RuntimeTextureAtlasEditorUi ui = boundUi();
        final WeakReference<JTabbedPane> tabsRef = bindTransientView(ui);
        assertTrue(awaitGarbageCollection(tabsRef), "unbound transient JTabbedPane must be collectible");
        assertNull(tabsRef.get());

        ui.deactivate();
        ui.deactivate();
        ui.close();
        ui.close();
        assertNull(ui.view());
    }

    private static WeakDialogRefs bindAndDisposeDialog(final RuntimeTextureAtlasEditorUi ui) throws Exception {
        final DialogFixture fixture = createDisplayableDialog();
        ui.ingress().accept(fixture.view);
        assertTrue(fixture.tabs.isDisplayable());
        final WeakReference<JDialog> dialogRef = new WeakReference<>(fixture.dialog);
        final WeakReference<JTabbedPane> tabsRef = new WeakReference<>(fixture.tabs);
        SwingUtilities.invokeAndWait(fixture.dialog::dispose);
        flushEdt();
        return new WeakDialogRefs(dialogRef, tabsRef);
    }

    private static WeakReference<JTabbedPane> bindTransientView(final RuntimeTextureAtlasEditorUi ui) {
        final JTabbedPane tabs = createTabs();
        final JPanel view = new JPanel(new BorderLayout());
        view.add(tabs, BorderLayout.CENTER);
        ui.ingress().accept(view);
        return new WeakReference<>(tabs);
    }

    private static DialogFixture createDisplayableDialog() throws Exception {
        final AtomicReference<DialogFixture> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final JTabbedPane tabs = createTabs();
            final JPanel view = new JPanel(new BorderLayout());
            view.add(tabs, BorderLayout.CENTER);
            final JDialog dialog = new JDialog((Frame) null, "Texture Atlas", false);
            dialog.getContentPane().add(view, BorderLayout.CENTER);
            dialog.pack();
            ref.set(new DialogFixture(dialog, view, tabs));
        });
        flushEdt();
        return ref.get();
    }

    private static JTabbedPane createTabs() {
        final JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Page 1", new JPanel());
        tabs.addTab("Page 2", new JPanel());
        return tabs;
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static boolean awaitGarbageCollection(final WeakReference<?>... refs) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            boolean allCleared = true;
            for (final WeakReference<?> ref : refs) {
                if (ref.get() != null) {
                    allCleared = false;
                    break;
                }
            }
            if (allCleared) {
                return true;
            }
            flushEdt();
            System.gc();
            System.runFinalization();
            Thread.sleep(25);
        }
        for (final WeakReference<?> ref : refs) {
            if (ref.get() != null) {
                return false;
            }
        }
        return true;
    }

    private static EventRecorder attachEventRecorder(
            final RuntimeTextureAtlasEditorUi ui, final RuntimeScheduler scheduler) {
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner owner = broker.admit("atlas-ui-observer");
        final EventRecorder recorder = new EventRecorder();
        broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.class, recorder::record);
        owner.activate();
        ui.attachEventBroker(broker);
        return recorder;
    }

    private static final class EventRecorder {
        private final List<TextureAtlasLifecycleEvent> events = new CopyOnWriteArrayList<>();
        private final Object monitor = new Object();

        private void record(final TextureAtlasLifecycleEvent event) {
            events.add(event);
            synchronized (monitor) {
                monitor.notifyAll();
            }
        }

        private boolean awaitCount(final int expectedCount) throws InterruptedException {
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            synchronized (monitor) {
                while (events.size() < expectedCount) {
                    final long remainingNanos = deadline - System.nanoTime();
                    if (remainingNanos <= 0) {
                        return false;
                    }
                    monitor.wait(TimeUnit.NANOSECONDS.toMillis(remainingNanos), (int) (remainingNanos % 1_000_000));
                }
                return true;
            }
        }
    }

    private record DialogFixture(JDialog dialog, JPanel view, JTabbedPane tabs) {}

    private record WeakDialogRefs(WeakReference<JDialog> dialogRef, WeakReference<JTabbedPane> tabsRef) {}

    private static RuntimeTextureAtlasEditorUi boundUi() {
        final RuntimeTextureAtlasEditorUi ui = new RuntimeTextureAtlasEditorUi();
        ui.bind(1, resolver());
        return ui;
    }

    private static VerifiedMemberResolver resolver() {
        return TestVerifiedResolvers.create(
                "5.3.02",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasSelectorContract.CAPABILITY_ID),
                List.of(StaticSelector.classSelector(
                        "test.ui", Object.class.getName().replace('.', '/'))),
                RuntimeTextureAtlasEditorUiTest.class.getClassLoader());
    }

    private static final class RecordingPanel extends JPanel {
        private int revalidations;
        private int repaints;

        private RecordingPanel() {
            super(new BorderLayout());
        }

        @Override
        public void revalidate() {
            revalidations++;
        }

        @Override
        public void repaint() {
            repaints++;
        }

        private void reset() {
            revalidations = 0;
            repaints = 0;
        }
    }
}
