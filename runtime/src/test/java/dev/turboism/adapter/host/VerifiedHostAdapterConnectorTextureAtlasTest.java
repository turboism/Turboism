package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasLayoutProvider;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract;
import dev.turboism.mapping.verification.EditorModelVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VerifiedHostAdapterConnectorTextureAtlasTest {

    @Test
    void keepsTheProviderUninstalledUntilExactTextureAtlasSelectorsAreAdmitted() throws Exception {
        final RuntimeHostAdapters adapters = RuntimeHostAdapters.safeMode();
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                EditorModelVerificationManifest.RECORD_5_3_02.cubismVersion(),
                EditorModelVerificationManifest.ADAPTER_SLICE_ID,
                Set.of("cubism.editor-model.read"),
                List.of(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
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
        final HostVerificationEvidence.Slice slice = new HostVerificationEvidence.Slice(
                Path.of("editor.json"), Path.of("host.jar"), getClass().getClassLoader());
        final HostAdapterConnection connection = connector.connect(new HostInstanceDescriptor(
                "session-a",
                new HostVerificationEvidence(slice, Optional.empty(), Optional.of(slice), Optional.empty())));

        assertTrue(connection.textureAtlasLayoutProvider().isEmpty());
    }

    @Test
    void retainsTheAtlasCaptureWhenNoIndependentUiSliceIsPresent() throws Exception {
        final RuntimeHostAdapters adapters = RuntimeHostAdapters.safeMode();
        final String owner = getClass().getName().replace('.', '/');
        final List<StaticSelector> selectors = VerifiedTextureAtlasSelectorContract.REQUIRED_ALIASES.stream()
                .map(alias -> StaticSelector.classSelector(alias, owner))
                .toList();
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.03",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasSelectorContract.CAPABILITY_ID),
                selectors,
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
        final HostVerificationEvidence.Slice slice = new HostVerificationEvidence.Slice(
                Path.of("editor.json"), Path.of("host.jar"), getClass().getClassLoader());

        final HostAdapterConnection connection = connector.connect(new HostInstanceDescriptor(
                "session-atlas-only",
                new HostVerificationEvidence(slice, Optional.empty(), Optional.of(slice), Optional.empty())));

        assertSame(adapters, connection.adapters());
        assertInstanceOf(
                VerifiedTextureAtlasLayoutProvider.class,
                connection.textureAtlasLayoutProvider().orElseThrow());
        assertTrue(connection.textureAtlasDataModelCapture().current().isEmpty());
    }

    @Test
    void selectsOnlyTheExactVersionProviderAndFailsClosedOtherwise() {
        final List<StaticSelector> selectors = VerifiedTextureAtlasSelectorContract.REQUIRED_ALIASES.stream()
                .map(alias ->
                        StaticSelector.classSelector(alias, getClass().getName().replace('.', '/')))
                .toList();
        final List<StaticSelector> selectors5303 = VerifiedTextureAtlasSelectorContract.REQUIRED_ALIASES.stream()
                .map(alias ->
                        StaticSelector.classSelector(alias, getClass().getName().replace('.', '/')))
                .toList();
        final List<StaticSelector> selectors520 = VerifiedTextureAtlasSelectorContract.REQUIRED_ALIASES.stream()
                .map(alias ->
                        StaticSelector.classSelector(alias, getClass().getName().replace('.', '/')))
                .toList();
        final Set<String> capability = Set.of(VerifiedTextureAtlasSelectorContract.CAPABILITY_ID);

        assertInstanceOf(
                VerifiedTextureAtlasLayoutProvider.class,
                VerifiedHostAdapterConnector.textureAtlasProvider(
                        TestVerifiedResolvers.create(
                                "5.3.03",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                capability,
                                selectors5303,
                                getClass().getClassLoader()),
                        "session-5303",
                        new TextureAtlasDataModelCapture(),
                        () -> false));
        assertInstanceOf(
                VerifiedTextureAtlasLayoutProvider.class,
                VerifiedHostAdapterConnector.textureAtlasProvider(
                        TestVerifiedResolvers.create(
                                "5.3.02",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                capability,
                                selectors,
                                getClass().getClassLoader()),
                        "session-5302",
                        new TextureAtlasDataModelCapture(),
                        () -> false));
        assertInstanceOf(
                VerifiedTextureAtlasLayoutProvider.class,
                VerifiedHostAdapterConnector.textureAtlasProvider(
                        TestVerifiedResolvers.create(
                                "5.2.03",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                capability,
                                selectors520,
                                getClass().getClassLoader()),
                        "session-520",
                        new TextureAtlasDataModelCapture(),
                        () -> false));
        assertNull(VerifiedHostAdapterConnector.textureAtlasProvider(
                TestVerifiedResolvers.create(
                        "5.4.0",
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        capability,
                        selectors,
                        getClass().getClassLoader()),
                "session-unsupported",
                new TextureAtlasDataModelCapture(),
                () -> false));
        assertNull(VerifiedHostAdapterConnector.textureAtlasProvider(
                TestVerifiedResolvers.create(
                        "5.3.03",
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        capability,
                        selectors5303.subList(1, selectors5303.size()),
                        getClass().getClassLoader()),
                "session-5303-incomplete",
                new TextureAtlasDataModelCapture(),
                () -> false));
        assertNull(VerifiedHostAdapterConnector.textureAtlasProvider(
                TestVerifiedResolvers.create(
                        "5.3.02",
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        capability,
                        selectors.subList(1, selectors.size()),
                        getClass().getClassLoader()),
                "session-incomplete",
                new TextureAtlasDataModelCapture(),
                () -> false));
        assertNull(VerifiedHostAdapterConnector.textureAtlasProvider(
                TestVerifiedResolvers.create(
                        "5.2.03",
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        capability,
                        selectors520.subList(1, selectors520.size()),
                        getClass().getClassLoader()),
                "session-520-incomplete",
                new TextureAtlasDataModelCapture(),
                () -> false));
    }
}
