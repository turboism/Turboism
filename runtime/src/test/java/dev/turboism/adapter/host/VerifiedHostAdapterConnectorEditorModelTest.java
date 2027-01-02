package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.mapping.verification.EditorModelVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.ui.host.EditorUiFamily;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class VerifiedHostAdapterConnectorEditorModelTest {

    @Test
    void createsOneConnectionOwnedEditorModelAccessFromTheOptionalVerifiedSlice() throws Exception {
        RuntimeHostAdapters adapters = RuntimeHostAdapters.safeMode();
        VerifiedMemberResolver resolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                EditorModelVerificationManifest.RECORD_5_3_02.cubismVersion(),
                EditorModelVerificationManifest.ADAPTER_SLICE_ID,
                EditorModelVerificationManifest.CAPABILITY_IDS,
                java.util.List.of(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                        "fixture.class", getClass().getName().replace('.', '/'))),
                getClass().getClassLoader());
        AtomicReference<HostVerificationEvidence.Slice> observed = new AtomicReference<>();
        VerifiedHostAdapterConnector connector = VerifiedHostAdapterConnector.builder()
                .factory(ignored -> adapters)
                .editorResolverFactory(slice -> {
                    observed.set(slice);
                    return resolver;
                })
                .editorAccessFactory((verified, sessionId, core) -> () -> {
                    throw new IllegalStateException(sessionId);
                })
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(null)
                .boundingBoxOverlayResolverFactory(null)
                .editorUiPluginResources(new dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry())
                .editorUiActionRouter(new dev.turboism.ui.action.RuntimeEditorUiActionRouter())
                .topMenuResolverFactory(null)
                .appearanceProviderFactory(
                        ignored -> new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider())
                .coreBackendFactory(ignored -> null)
                .build();
        HostVerificationEvidence.Slice project = slice("project");
        HostVerificationEvidence.Slice editor = slice("editor");
        HostInstanceDescriptor descriptor = new HostInstanceDescriptor(
                "session-a",
                new HostVerificationEvidence(project, Optional.empty(), Optional.of(editor), Optional.empty()));

        HostAdapterConnection connection = connector.connect(descriptor);

        assertSame(adapters, connection.adapters());
        assertSame(editor, observed.get());
        assertEquals(
                "session-a",
                org.junit.jupiter.api.Assertions.assertThrows(
                                IllegalStateException.class,
                                () -> connection.modelAccess().active())
                        .getMessage());
        assertTrue(connection.editorUiProviders(17).stream()
                .anyMatch(provider -> provider.family() == EditorUiFamily.PALETTE_TOOLBAR
                        && provider.admission().isAdmittedTo(17)));
    }

    @Test
    void leavesTextureAtlasProviderUnavailableUntilExact52SelectorsAreAdmitted() throws Exception {
        final RuntimeHostAdapters adapters = RuntimeHostAdapters.safeMode();
        final VerifiedMemberResolver resolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.2.03",
                EditorModelVerificationManifest.ADAPTER_SLICE_ID,
                java.util.Set.of("cubism.editor-model.read"),
                java.util.List.of(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                        "fixture.class", getClass().getName().replace('.', '/'))),
                getClass().getClassLoader());
        final VerifiedHostAdapterConnector connector = VerifiedHostAdapterConnector.builder()
                .factory(ignored -> adapters)
                .editorResolverFactory(ignored -> resolver)
                .editorAccessFactory((verified, sessionId, core) -> () -> {
                    throw new IllegalStateException(sessionId);
                })
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(null)
                .boundingBoxOverlayResolverFactory(null)
                .topMenuResolverFactory(null)
                .appearanceProviderFactory(
                        ignored -> new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider())
                .coreBackendFactory(ignored -> null)
                .build();
        final HostVerificationEvidence.Slice project = slice("project");
        final HostVerificationEvidence.Slice editor = slice("editor");

        final HostAdapterConnection connection = connector.connect(new HostInstanceDescriptor(
                "session-52",
                new HostVerificationEvidence(project, Optional.empty(), Optional.of(editor), Optional.empty())));

        assertEquals(Optional.empty(), connection.textureAtlasLayoutProvider());
    }

    @Test
    void optionalOverlayVerificationFailureDoesNotRejectVerifiedCoreHost() throws Exception {
        RuntimeHostAdapters adapters = RuntimeHostAdapters.safeMode();
        VerifiedMemberResolver resolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                EditorModelVerificationManifest.RECORD_5_3_02.cubismVersion(),
                EditorModelVerificationManifest.ADAPTER_SLICE_ID,
                EditorModelVerificationManifest.CAPABILITY_IDS,
                java.util.List.of(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                        "fixture.class", getClass().getName().replace('.', '/'))),
                getClass().getClassLoader());
        VerifiedHostAdapterConnector connector = VerifiedHostAdapterConnector.builder()
                .factory(ignored -> adapters)
                .editorResolverFactory(ignored -> resolver)
                .editorAccessFactory((verified, sessionId, core) -> () -> {
                    throw new IllegalStateException(sessionId);
                })
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(null)
                .boundingBoxOverlayResolverFactory(ignored -> {
                    throw new IllegalArgumentException("optional overlay selector missing");
                })
                .editorUiPluginResources(new dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry())
                .editorUiActionRouter(new dev.turboism.ui.action.RuntimeEditorUiActionRouter())
                .embeddedPanelActivation(new dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator())
                .topMenuResolverFactory(null)
                .dockMaintenance(new dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator())
                .appearanceProviderFactory(
                        ignored -> new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider())
                .coreBackendFactory(ignored -> null)
                .build();
        HostVerificationEvidence.Slice project = slice("project");
        HostVerificationEvidence.Slice editor = slice("editor");
        HostVerificationEvidence evidence = HostVerificationEvidence.withEditorModel(project, editor)
                .addingBoundingBoxOverlayButton(slice("overlay"));

        HostAdapterConnection connection = connector.connect(new HostInstanceDescriptor("session-a", evidence));

        assertSame(adapters, connection.adapters());
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class, connection::boundingBoxOverlayResolver);
    }

    private HostVerificationEvidence.Slice slice(final String name) {
        return new HostVerificationEvidence.Slice(
                Path.of(name + ".json"), Path.of("host.jar"), getClass().getClassLoader());
    }
}
