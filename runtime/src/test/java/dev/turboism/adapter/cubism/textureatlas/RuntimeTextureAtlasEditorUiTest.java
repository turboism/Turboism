package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.awt.BorderLayout;
import java.util.List;
import java.util.Set;
import javax.swing.JLabel;
import javax.swing.JPanel;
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
