package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class VerifiedHostAdapterConnectorTest {

    @Test
    void forwardsProjectOnlyEvidenceToVerifiedFactorySeam() throws Exception {
        HostVerificationEvidence evidence = HostVerificationEvidence.projectOnly(slice("project"));
        AtomicReference<HostVerificationEvidence> seenEvidence = new AtomicReference<>();
        RuntimeHostAdapters expected = RuntimeHostAdapters.safeMode();
        VerifiedHostAdapterConnector connector = VerifiedHostAdapterConnector.builder()
                .factory(seen -> {
                    seenEvidence.set(seen);
                    return expected;
                })
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(null)
                .boundingBoxOverlayResolverFactory(null)
                .topMenuResolverFactory(null)
                .appearanceProviderFactory(
                        ignored -> new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider())
                .coreBackendFactory(ignored -> null)
                .build();

        HostAdapterConnection connection = connector.connect(new HostInstanceDescriptor("session-a", evidence));

        assertSame(evidence, seenEvidence.get());
        assertTrue(seenEvidence.get().clipMask().isEmpty());
        assertTrue(seenEvidence.get().topMenu().isEmpty());
        assertSame(expected, connection.adapters());
    }

    @Test
    void forwardsPresentClipMaskEvidenceAsOneTypedValue() throws Exception {
        ClassLoader hostClassLoader = new ClassLoader() {};
        HostVerificationEvidence evidence = HostVerificationEvidence.withClipMask(
                slice("project", "host/Live2D_Cubism.jar", hostClassLoader),
                slice("clip", "host/./Live2D_Cubism.jar", hostClassLoader));
        AtomicReference<HostVerificationEvidence> seenEvidence = new AtomicReference<>();
        RuntimeHostAdapters expected = RuntimeHostAdapters.safeMode();
        VerifiedHostAdapterConnector connector = VerifiedHostAdapterConnector.builder()
                .factory(seen -> {
                    seenEvidence.set(seen);
                    return expected;
                })
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(null)
                .boundingBoxOverlayResolverFactory(null)
                .topMenuResolverFactory(null)
                .appearanceProviderFactory(
                        ignored -> new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider())
                .coreBackendFactory(ignored -> null)
                .build();

        HostAdapterConnection connection = connector.connect(new HostInstanceDescriptor("session-a", evidence));

        assertSame(evidence, seenEvidence.get());
        assertTrue(seenEvidence.get().clipMask().isPresent());
        assertSame(expected, connection.adapters());
    }

    @Test
    void rejectsClipMaskEvidenceFromAnotherClassLoader() {
        assertThrows(
                IllegalArgumentException.class,
                () -> HostVerificationEvidence.withClipMask(
                        slice("project", "host/Live2D_Cubism.jar", new ClassLoader() {}),
                        slice("clip", "host/Live2D_Cubism.jar", new ClassLoader() {})));
    }

    @Test
    void rejectsClipMaskEvidenceFromAnotherArtifact() {
        ClassLoader hostClassLoader = new ClassLoader() {};
        assertThrows(
                IllegalArgumentException.class,
                () -> HostVerificationEvidence.withClipMask(
                        slice("project", "host/Live2D_Cubism.jar", hostClassLoader),
                        slice("clip", "host/another.jar", hostClassLoader)));
    }

    @Test
    void rejectsTopMenuEvidenceFromAnotherHostIdentity() {
        ClassLoader hostClassLoader = new ClassLoader() {};
        HostVerificationEvidence evidence =
                HostVerificationEvidence.projectOnly(slice("project", "host/Live2D_Cubism.jar", hostClassLoader));

        assertThrows(
                IllegalArgumentException.class,
                () -> evidence.addingTopMenu(slice("top-menu", "host/Live2D_Cubism.jar", new ClassLoader() {})));
        assertThrows(
                IllegalArgumentException.class,
                () -> evidence.addingTopMenu(slice("top-menu", "host/another.jar", hostClassLoader)));
    }

    @Test
    void connectDeduplicatesEmbeddedPanelResolverAcrossAdaptersFactoryAndPanelMaterial() throws Exception {
        final ClassLoader hostClassLoader = new ClassLoader() {};
        final HostVerificationEvidence evidence = HostVerificationEvidence.projectOnly(
                        slice("project", "host/Live2D_Cubism.jar", hostClassLoader))
                .addingEditorModel(slice("editor", "host/Live2D_Cubism.jar", hostClassLoader))
                .addingEmbeddedPanel(slice("panel", "host/Live2D_Cubism.jar", hostClassLoader));
        final java.util.concurrent.atomic.AtomicInteger panelResolverBuilds =
                new java.util.concurrent.atomic.AtomicInteger();
        final AtomicReference<dev.turboism.mapping.verification.resolver.VerifiedMemberResolver> adapterReceivedPanel =
                new AtomicReference<>();
        final dev.turboism.mapping.verification.resolver.VerifiedMemberResolver fakePanelResolver =
                dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                        "ui.embedded_panel",
                        java.util.Set.of("ui.embedded_panel"),
                        java.util.List.of(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                                "dummy", "java/lang/Object")),
                        hostClassLoader);
        final dev.turboism.mapping.verification.resolver.VerifiedMemberResolver fakeEditorResolver =
                dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                        "editor.model",
                        java.util.Set.of("editor.model"),
                        java.util.List.of(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                                "dummy", "java/lang/Object")),
                        hostClassLoader);
        final VerifiedHostAdapterConnector.VerifiedAdapterFactory adapterFactory =
                new VerifiedHostAdapterConnector.VerifiedAdapterFactory() {
                    @Override
                    public RuntimeHostAdapters create(final HostVerificationEvidence ev) {
                        throw new AssertionError("expected connect() to pass the shared embedded-panel resolver");
                    }

                    @Override
                    public RuntimeHostAdapters create(
                            final HostVerificationEvidence ev,
                            final dev.turboism.mapping.verification.resolver.VerifiedMemberResolver prebuiltPanel) {
                        adapterReceivedPanel.set(prebuiltPanel);
                        return RuntimeHostAdapters.safeMode();
                    }
                };
        final VerifiedHostAdapterConnector connector = VerifiedHostAdapterConnector.builder()
                .factory(adapterFactory)
                .editorResolverFactory(ignored -> fakeEditorResolver)
                .editorAccessFactory((resolver, sessionId, core) -> UnavailableCubismModelAccess.INSTANCE)
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(ignored -> {
                    panelResolverBuilds.incrementAndGet();
                    return fakePanelResolver;
                })
                .boundingBoxOverlayResolverFactory(null)
                .editorUiPluginResources(new dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry())
                .editorUiActionRouter(new dev.turboism.ui.action.RuntimeEditorUiActionRouter())
                .embeddedPanelActivation(new dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator())
                .topMenuResolverFactory(null)
                .dockMaintenance(new dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator())
                .appearanceProviderFactory(
                        ignored -> new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider())
                .workspaceResolverFactory(ignored -> fakeEditorResolver)
                .coreBackendFactory(ignored -> null)
                .build();

        // Panel material will try to read slice.verifiedArtifact() for admission evidence (non-existent path),
        // which fails cleanly AFTER the single panel resolver build was shared with adapterFactory.
        assertThrows(Exception.class, () -> connector.connect(new HostInstanceDescriptor("session-dedup", evidence)));
        assertSame(fakePanelResolver, adapterReceivedPanel.get());
        org.junit.jupiter.api.Assertions.assertEquals(
                1,
                panelResolverBuilds.get(),
                "embeddedPanel resolver factory must be invoked at most once per connect()");
    }

    @Test
    void connectPrioritizesFatalErrorWhenParallelWiringStepsFail() {
        final ClassLoader hostClassLoader = new ClassLoader() {};
        final HostVerificationEvidence evidence = HostVerificationEvidence.projectOnly(
                        slice("project", "host/Live2D_Cubism.jar", hostClassLoader))
                .addingEditorModel(slice("editor", "host/Live2D_Cubism.jar", hostClassLoader));
        final java.util.concurrent.CountDownLatch editorFailed = new java.util.concurrent.CountDownLatch(1);
        final VerifiedHostAdapterConnector connector = VerifiedHostAdapterConnector.builder()
                .factory(ignored -> {
                    editorFailed.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    throw new IllegalStateException("adapters failed");
                })
                .editorResolverFactory(ignored -> {
                    editorFailed.countDown();
                    throw new OutOfMemoryError("fatal test error");
                })
                .editorAccessFactory((resolver, sessionId, core) -> UnavailableCubismModelAccess.INSTANCE)
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(null)
                .boundingBoxOverlayResolverFactory(null)
                .topMenuResolverFactory(null)
                .appearanceProviderFactory(
                        ignored -> new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider())
                .coreBackendFactory(ignored -> null)
                .build();

        assertThrows(
                OutOfMemoryError.class, () -> connector.connect(new HostInstanceDescriptor("session-fatal", evidence)));
    }

    private static HostVerificationEvidence.Slice slice(final String name) {
        return slice(name, "host/" + name + ".jar", new ClassLoader() {});
    }

    private static HostVerificationEvidence.Slice slice(
            final String name, final String artifact, final ClassLoader classLoader) {
        return new HostVerificationEvidence.Slice(Path.of("records/" + name + ".json"), Path.of(artifact), classLoader);
    }
}
