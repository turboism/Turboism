package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridgeTest;
import dev.turboism.adapter.cubism.guide.RuntimeModelingGuideState;
import dev.turboism.adapter.cubism.integration.EditToggleState;
import dev.turboism.adapter.cubism.mesh.MeshToolCoordinator;
import dev.turboism.adapter.cubism.mesh.NativeMeshToolSessionBridge;
import dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.ui.panel.ChartDataRegistry;
import dev.turboism.ui.panel.PanelCollapsibleContentCoordinator;
import dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator;
import java.lang.reflect.Field;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies unified {@link RuntimeEventBroker} routing, subscriber exception isolation,
 * {@link Registration#close()} unsubscription, and seamless broker attachment across
 * migrated runtime event channels.
 */
class EventBrokerUnificationTest {

    @Test
    void editToggleStateRoutesThroughBrokerIsolatesExceptionsAndSupportsSubscribeClose() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final EditToggleState state = new EditToggleState();
        final List<Boolean> received = new ArrayList<>();
        final AtomicInteger legacyCalls = new AtomicInteger();

        state.addListener(enabled -> legacyCalls.incrementAndGet());
        final Registration throwingReg = state.subscribe(enabled -> {
            throw new IllegalStateException("boom");
        });
        final Registration goodReg = state.subscribe(received::add);

        // Attach a new broker after registration to verify seamless rebinding.
        state.attachEventBroker(broker);

        state.setEnabled(true);
        assertEquals(List.of(true), received);
        assertEquals(1, legacyCalls.get());

        // No-op write must not dispatch.
        state.setEnabled(true);
        assertEquals(List.of(true), received);

        // Unsubscribing stops further delivery.
        goodReg.close();
        throwingReg.close();
        state.setEnabled(false);
        assertEquals(List.of(true), received);
        assertEquals(2, legacyCalls.get());
        assertFalse(state.isEnabled());

        // Closing EditToggleState cleans up legacy addListener() registrations so none leak on the live broker.
        state.close();
        state.setEnabled(true);
        assertEquals(2, legacyCalls.get());
    }

    @Test
    void chartDataRegistryRoutesThroughBrokerAndIsolatesExceptions() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final String chartId = "test.broker.chart";
        final AtomicInteger goodCalls = new AtomicInteger();

        final Registration brokerReg = ChartDataRegistry.attachEventBroker(broker);
        final Registration throwingReg = ChartDataRegistry.subscribe(chartId, () -> {
            throw new RuntimeException("chart subscriber failure");
        });
        final Registration goodReg = ChartDataRegistry.subscribe(chartId, goodCalls::incrementAndGet);
        try {
            ChartDataRegistry.publish(chartId, new ChartDataRegistry.ChartData(List.of()));
            assertEquals(1, goodCalls.get());

            goodReg.close();
            ChartDataRegistry.unpublish(chartId);
            assertEquals(1, goodCalls.get());
        } finally {
            throwingReg.close();
            goodReg.close();
            brokerReg.close();
        }
    }

    @Test
    void modelingAndMeshToolCoordinatorsRouteStateChangesThroughBrokerAndIsolateExceptions() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();

        final ModelingToolCoordinator modeling = new ModelingToolCoordinator();
        final AtomicInteger modelingCalls = new AtomicInteger();
        final Registration modelingThrow = modeling.onStateChanged(() -> {
            throw new RuntimeException("modeling listener boom");
        });
        final Registration modelingGood = modeling.onStateChanged(modelingCalls::incrementAndGet);
        modeling.attachEventBroker(broker);
        modeling.modeChanged(new Object(), new Object());
        SwingUtilities.invokeAndWait(() -> {});
        assertTrue(modelingCalls.get() >= 1);
        final int beforeClose = modelingCalls.get();
        modelingGood.close();
        modelingThrow.close();
        modeling.modeChanged(new Object(), new Object());
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(beforeClose, modelingCalls.get());
        modeling.close();

        final MeshToolCoordinator mesh = new MeshToolCoordinator();
        final AtomicInteger meshCalls = new AtomicInteger();
        final Registration meshThrow = mesh.onStateChanged(() -> {
            throw new RuntimeException("mesh listener boom");
        });
        final Registration meshGood = mesh.onStateChanged(meshCalls::incrementAndGet);
        mesh.attachEventBroker(broker);
        mesh.endSession();
        SwingUtilities.invokeAndWait(() -> {});
        assertTrue(meshCalls.get() >= 1);
        final int meshBeforeClose = meshCalls.get();
        meshGood.close();
        meshThrow.close();
        mesh.endSession();
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(meshBeforeClose, meshCalls.get());
        mesh.close();
    }

    @Test
    void partsTreeCoordinatorIsolatesExceptionsAndRemovesListenersCleanly() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final PartsTreeCustomObjectCoordinator parts = new PartsTreeCustomObjectCoordinator();
        final AtomicInteger partsCalls = new AtomicInteger();
        final Runnable throwingListener = () -> {
            throw new RuntimeException("parts boom");
        };
        final Runnable goodListener = partsCalls::incrementAndGet;
        parts.addRefreshListener(throwingListener);
        parts.addRefreshListener(goodListener);
        parts.attachEventBroker(broker);
        parts.removePlugin("nonexistent-plugin");
        // removePlugin is a no-op when plugin has nothing; registering and removing a type triggers refresh.
        parts.registerType(
                "test.plugin",
                new dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType(
                        "test.type",
                        "Test Type",
                        Optional.empty(),
                        List.of(),
                        new dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler() {}));
        parts.removePlugin("test.plugin");
        assertTrue(partsCalls.get() >= 1);

        final int afterRemove = partsCalls.get();
        parts.removeRefreshListener(goodListener);
        parts.removeRefreshListener(throwingListener);
        parts.registerType(
                "test.plugin",
                new dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType(
                        "test.type",
                        "Test Type",
                        Optional.empty(),
                        List.of(),
                        new dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler() {}));
        parts.removePlugin("test.plugin");
        assertEquals(afterRemove, partsCalls.get());
        parts.close();
    }

    @Test
    void modelingGuideStateAndCollapsiblePanelCoordinatorRouteThroughBrokerAndIsolateExceptions() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();

        final RuntimeModelingGuideState guideState = RuntimeModelingGuideState.shared();
        final Registration guideBroker = guideState.attachEventBroker(broker);
        final List<List<ModelingGuide>> snapshots = new ArrayList<>();
        final Registration guideThrow = guideState.observe(list -> {
            throw new RuntimeException("guide boom");
        });
        final Registration guideGood = guideState.observe(snapshots::add);
        try {
            SwingUtilities.invokeAndWait(() -> guideState.updateGuides(
                    "model-1",
                    List.of(new RuntimeModelingGuideState.GuideMetadata("g1", GuideOrientation.HORIZONTAL, 10.0f))));
            assertEquals(1, snapshots.size());
            assertEquals(1, snapshots.get(0).size());

            guideGood.close();
            SwingUtilities.invokeAndWait(() -> guideState.updateGuides("model-1", List.of()));
            assertEquals(1, snapshots.size());
        } finally {
            guideThrow.close();
            guideGood.close();
            guideBroker.close();
            SwingUtilities.invokeAndWait(guideState::clearActiveContext);
        }

        final PanelCollapsibleContentCoordinator collapsible = PanelCollapsibleContentCoordinator.shared();
        final Registration panelBroker = collapsible.attachEventBroker(broker);
        final EmbeddedPanelId panelId = EmbeddedPanelId.of("test.broker.panel");
        final AtomicInteger panelCalls = new AtomicInteger();
        final Registration panelThrow = collapsible.onContentChanged(panelId, () -> {
            throw new RuntimeException("panel boom");
        });
        final Registration panelGood = collapsible.onContentChanged(panelId, panelCalls::incrementAndGet);
        try {
            final Registration sectionReg = collapsible.register(
                    "test.plugin",
                    new dev.turboism.sdk.ui.CollapsibleSectionContribution(
                            panelId, "sec-1", "Section", 0, true, new dev.turboism.sdk.ui.PanelView.Separator()));
            assertEquals(1, panelCalls.get());
            panelGood.close();
            sectionReg.close();
            assertEquals(1, panelCalls.get());
        } finally {
            panelThrow.close();
            panelGood.close();
            panelBroker.close();
        }
    }

    @Test
    void nativeMeshToolSessionBridgeEditModeListenersRouteThroughBrokerAndIsolateExceptions() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Registration brokerReg = NativeMeshToolSessionBridge.attachEventBroker(broker);
        final Object owner1 = new Object();
        final Object owner2 = new Object();
        final AtomicInteger calls = new AtomicInteger();
        try {
            NativeMeshToolSessionBridge.registerEditModeChangeListener(owner1, (doc, mode) -> {
                throw new RuntimeException("edit mode listener boom");
            });
            NativeMeshToolSessionBridge.registerEditModeChangeListener(owner2, (doc, mode) -> calls.incrementAndGet());

            NativeMeshToolSessionBridge.afterEditModeChanged(new Object(), new Object());
            assertEquals(1, calls.get());

            NativeMeshToolSessionBridge.unregisterEditModeChangeListener(owner2);
            NativeMeshToolSessionBridge.afterEditModeChanged(new Object(), new Object());
            assertEquals(1, calls.get());
        } finally {
            NativeMeshToolSessionBridge.unregisterEditModeChangeListener(owner1);
            NativeMeshToolSessionBridge.unregisterEditModeChangeListener(owner2);
            brokerReg.close();
        }
    }

    @Test
    void midSessionHostSessionCoordinatorsBrokerReplacementRebindsEditorModelTemplatePreviewInvalidation(
            @TempDir final Path tempDir) throws Exception {
        final Path localRoot = Files.createDirectories(tempDir.resolve("local_templates"));
        final Path officialRoot = Files.createDirectories(tempDir.resolve("official_templates"));
        final Path tplDir = Files.createDirectories(localRoot.resolve("tpl_1"));
        Files.writeString(tplDir.resolve("tpl_1.cmo3"), "stub-cmo3-1", StandardCharsets.UTF_8);
        Files.writeString(
                tplDir.resolve("tpl_1.json"),
                "{\"name\":\"tpl_1\",\"model\":\"tpl_1.cmo3\",\"thumbnail\":\"\",\"description\":\"desc\",\"author\":\"author\"}",
                StandardCharsets.UTF_8);

        final HostSessionCoordinators coordinators =
                new HostSessionCoordinators(null, () -> Locale.ROOT, ignored -> {});
        final RuntimeEventBroker brokerA = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker brokerB = RuntimeEventBroker.synchronousOnly();
        try (URLClassLoader loader = NativeModelTemplateBridgeTest.compileFakeCubism53Host(
                tempDir.resolve("fake-53-host"), localRoot, officialRoot)) {
            final StaticSelector dummySelector = new StaticSelector(
                    "cubism.editor-model.template.app-controller",
                    "cubism.editor-model.template.app-controller",
                    StaticSelector.Kind.METHOD,
                    "com/live2d/cubism/CEAppCtrl",
                    "getCurrentViewContext",
                    "()Ljava/lang/Object;",
                    StaticSelector.ACCESS_PUBLIC,
                    StaticSelector.ACCESS_STATIC);
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05", "editor-model", Set.of("model.templates"), List.of(dummySelector), loader);
            final EditorBackedCubismModelAccess editorAccess =
                    new EditorBackedCubismModelAccess(resolver, "session-broker-swap");
            try {
                coordinators.attachEventBroker(brokerA);
                coordinators.dynamicModelAccess().connect(editorAccess);
                editorAccess.bindEventBrokerSupplier(coordinators::currentEventBroker);

                final Class<?> templateModelClass =
                        Class.forName("com.live2d.cubism.doc.modeling.ui.template.FakeTemplateModel", true, loader);
                final Field loadCountField = templateModelClass.getField("LOAD_COUNT");
                final ModelTemplateService templates = editorAccess.modelTemplateService();

                // Populate preview cache under brokerA.
                assertTrue(templates
                        .preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()))
                        .available());
                assertEquals(1, loadCountField.getInt(null));
                // Cache hit under brokerA does not reload .cmo3.
                assertTrue(templates
                        .preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()))
                        .available());
                assertEquals(1, loadCountField.getInt(null));

                // Swap session broker mid-session via HostSessionCoordinators.attachEventBroker(brokerB).
                coordinators.attachEventBroker(brokerB);

                // Previous cache entry was invalidated by broker swap, so preview() reloads once and caches under
                // brokerB.
                assertTrue(templates
                        .preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()))
                        .available());
                assertEquals(2, loadCountField.getInt(null));

                // Events on old brokerA must NOT invalidate the cache.
                brokerA.publishRuntime(new ModelObjectLifecycleEvent.After(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        ModelObjectKind.ART_MESH,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        true,
                        Optional.empty()));
                assertTrue(templates
                        .preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()))
                        .available());
                assertEquals(
                        2,
                        loadCountField.getInt(null),
                        "Old broker events must not invalidate preview cache after mid-session broker swap");

                // Events on new brokerB MUST invalidate the cache so the next preview reloads .cmo3.
                brokerB.publishRuntime(new ModelObjectLifecycleEvent.After(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        ModelObjectKind.ART_MESH,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        true,
                        Optional.empty()));
                assertTrue(templates
                        .preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()))
                        .available());
                assertEquals(
                        3,
                        loadCountField.getInt(null),
                        "New broker events must invalidate preview cache after mid-session broker swap");
            } finally {
                editorAccess.close();
                coordinators.closeAll(List.of());
            }
        }
    }
}
