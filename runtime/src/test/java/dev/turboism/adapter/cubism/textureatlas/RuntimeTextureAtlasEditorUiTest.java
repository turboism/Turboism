package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.test.ui.SwingUiTest;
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

@SwingUiTest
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
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeTextureAtlasEditorUi ui = boundUi();
            final EventRecorder recorder = attachEventRecorder(ui, scheduler);

            final JTabbedPane tabs = new JTabbedPane();
            tabs.addTab("Page 1", new JPanel());
            tabs.addTab("Page 2", new JPanel());
            final JPanel view = new JPanel(new BorderLayout());
            view.add(tabs, BorderLayout.CENTER);

            ui.ingress().accept(view);
            assertTrue(recorder.awaitCount(3), "view bind should publish the complete OPEN_EDITOR trio");
            assertEquals(openEditorTrio(), List.copyOf(recorder.events));

            SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(1));
            assertTrue(recorder.awaitCount(6), "tab switch should publish the complete DATA_MODEL_CHANGED trio");
            assertEquals(dataModelChangedTrio(), List.copyOf(recorder.events.subList(3, 6)));

            ui.close();
            SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(0));
            recorder.awaitIdle();
            assertEquals(6, recorder.events.size(), "close must detach JTabbedPane ChangeListener");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void aBoundViewPublishesOnlyOneCompleteOpenEditorTrioEvenWhenTheDataModelCaptureSharesTheSession()
            throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeTextureAtlasEditorUi ui = boundUi();
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("atlas-ui-capture-observer");
            final EventRecorder recorder = new EventRecorder(broker);
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.class, recorder::record);
            owner.activate();
            ui.attachEventBroker(broker);
            final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
            capture.attachEventBroker(broker);
            try {
                final JPanel view = new JPanel(new BorderLayout());
                view.add(createTabs(), BorderLayout.CENTER);

                ui.ingress().accept(view);
                assertTrue(recorder.awaitCount(3), "view bind should announce the editor opening");
                // The data-model capture witnesses the same opening: it must report a contents
                // change instead of repeating an OPEN_EDITOR phase the bind already announced.
                capture.capture(new Object());
                assertTrue(recorder.awaitCount(6), "the first capture should settle as a contents change");

                assertEquals(openEditorTrio(), List.copyOf(recorder.events.subList(0, 3)));
                assertEquals(
                        dataModelChangedTrio(),
                        List.copyOf(recorder.events.subList(3, 6)),
                        () -> "saw " + recorder.events);
            } finally {
                capture.close();
                ui.close();
            }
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
                assertTrue(recorder.awaitCount(3), "view bind should publish the OPEN_EDITOR trio");
                assertEquals(baselineChangeListeners + 1, fixture.tabs.getChangeListeners().length);
                assertEquals(baselineHierarchyListeners + 1, fixture.tabs.getHierarchyListeners().length);
                final var addedWindowListeners = java.util.Arrays.stream(fixture.dialog.getWindowListeners())
                        .filter(listener -> !baselineWindowListeners.contains(listener))
                        .toList();
                assertEquals(1, addedWindowListeners.size(), "bind must attach one WindowListener to the dialog");

                SwingUtilities.invokeAndWait(() -> fixture.tabs.setSelectedIndex(1));
                assertTrue(recorder.awaitCount(6), "tab switch should publish the DATA_MODEL_CHANGED trio");
                assertEquals(dataModelChangedTrio(), List.copyOf(recorder.events.subList(3, 6)));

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
                recorder.awaitIdle();
                assertEquals(6, recorder.events.size(), "disposed dialog must not publish further tab switch events");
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
                assertTrue(recorder.awaitCount(3), "view bind should publish the OPEN_EDITOR trio");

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
                recorder.awaitIdle();
                assertEquals(3, recorder.events.size(), "detached tabbed pane must not emit DATA_MODEL_CHANGED");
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
            assertTrue(recorder.awaitCount(3), "non-displayable view bind should publish the OPEN_EDITOR trio");

            SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(1));
            assertTrue(
                    recorder.awaitCount(6),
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
                assertTrue(recorder.awaitCount(9), "tab switch after becoming displayable should still publish");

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
                recorder.awaitIdle();
                assertEquals(9, recorder.events.size(), "disposal after display must detach listeners");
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
                assertTrue(recorder.awaitCount(3));
                assertEquals(openEditorTrio(), List.copyOf(recorder.events));

                // Re-binding the same still-displayable dialog (e.g. hide + show) must not duplicate
                // listeners, and it must not repeat the already-settled editor opening.
                ui.ingress().accept(first.view);
                recorder.awaitIdle();
                assertEquals(3, recorder.events.size(), () -> "a repeated bind published " + recorder.events);
                assertEquals(baselineChangeListeners + 1, first.tabs.getChangeListeners().length);

                SwingUtilities.invokeAndWait(() -> first.tabs.setSelectedIndex(1));
                assertTrue(recorder.awaitCount(6));
                assertEquals(dataModelChangedTrio(), List.copyOf(recorder.events.subList(3, 6)));

                // Dispose first dialog, then re-pack and re-bind the same view: listeners must re-attach.
                SwingUtilities.invokeAndWait(first.dialog::dispose);
                flushEdt();
                assertEquals(baselineChangeListeners, first.tabs.getChangeListeners().length);

                SwingUtilities.invokeAndWait(first.dialog::pack);
                flushEdt();
                ui.ingress().accept(first.view);
                recorder.awaitIdle();
                assertEquals(6, recorder.events.size(), "re-binding after dispose must not repeat the opening");
                assertEquals(baselineChangeListeners + 1, first.tabs.getChangeListeners().length);

                SwingUtilities.invokeAndWait(() -> first.tabs.setSelectedIndex(0));
                assertTrue(recorder.awaitCount(9));

                // Opening a new dialog detaches the previous dialog and binds the new one.
                ui.ingress().accept(second.view);
                recorder.awaitIdle();
                assertEquals(9, recorder.events.size(), "one editor opening announces OPEN_EDITOR once");
                assertEquals(baselineChangeListeners, first.tabs.getChangeListeners().length);

                SwingUtilities.invokeAndWait(() -> second.tabs.setSelectedIndex(1));
                assertTrue(recorder.awaitCount(12));
                assertEquals(dataModelChangedTrio(), List.copyOf(recorder.events.subList(9, 12)));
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
        final EventRecorder recorder = new EventRecorder(broker);
        broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.class, recorder::record);
        owner.activate();
        ui.attachEventBroker(broker);
        return recorder;
    }

    /** The complete trio one editor opening publishes, in publication order. */
    private static List<TextureAtlasLifecycleEvent> openEditorTrio() {
        return List.of(
                new TextureAtlasLifecycleEvent.Before(
                        TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, Optional.empty()),
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR),
                new TextureAtlasLifecycleEvent.After(
                        TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty()));
    }

    /** The complete trio one page switch publishes, in publication order. */
    private static List<TextureAtlasLifecycleEvent> dataModelChangedTrio() {
        return List.of(
                new TextureAtlasLifecycleEvent.Before(
                        TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, Optional.empty()),
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED),
                new TextureAtlasLifecycleEvent.After(
                        TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
    }

    private static final class EventRecorder {
        private final List<TextureAtlasLifecycleEvent> events = new CopyOnWriteArrayList<>();
        private final Object monitor = new Object();
        private final RuntimeEventBroker broker;

        private EventRecorder(final RuntimeEventBroker broker) {
            this.broker = broker;
        }

        /** Drains every queued delivery so a negative assertion sees all published phases. */
        private void awaitIdle() {
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
        }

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
