package dev.turboism.adapter.host;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutProvider;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.ui.appearance.AppearanceHostProvider;
import dev.turboism.ui.appearance.UnavailableAppearanceHostProvider;
import dev.turboism.ui.contribution.EditorUiContributionProvider;
import java.util.List;
import java.util.Objects;

/** Owns the adapter bundle and all resources allocated for one exact host connection. */
interface HostAdapterConnection extends AutoCloseable {

    RuntimeHostAdapters adapters();

    /** Resolves only preloaded native icon handles for this connection. */
    default java.util.Optional<javax.swing.Icon> resolveUiIcon(
            final dev.turboism.sdk.ui.resource.UiIconRef reference, final boolean disabled) {
        return java.util.Optional.empty();
    }

    /**
     * Refreshes presentation-only state for already-installed host UI roots.
     *
     * <p>The default is intentionally a no-op so existing connection implementations retain
     * their behaviour.</p>
     */
    default void refreshPresentation() {}

    default CubismModelAccess modelAccess() {
        return UnavailableCubismModelAccess.INSTANCE;
    }

    default dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo() {
        return DynamicCoreRuntimeInfo.unavailableRuntime();
    }

    default dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands() {
        return dev.turboism.adapter.cubism.command.EditorCommandAdapter.unavailable();
    }

    default VerifiedMemberResolver editorModelResolver() {
        throw new IllegalStateException("Verified Editor model resolver is unavailable.");
    }

    /**
     * Resolves the native control-appearance members this connection pinned.
     *
     * <p>Palette filtering reads version-specific member names through this resolver, so the
     * UI layer never restates which release exposes which accessor.</p>
     */
    default VerifiedMemberResolver controlAppearanceResolver() {
        throw new IllegalStateException("Verified control-appearance resolver is unavailable.");
    }

    /**
     * Resolves the external-application WebSocket members this connection pinned.
     *
     * <p>The typed external-application commands replay these members, so the slice binds on
     * its own and a host without it keeps every other command surface.</p>
     */
    default VerifiedMemberResolver externalAppIntegrationResolver() {
        throw new IllegalStateException("Verified external-application integration resolver is unavailable.");
    }

    /**
     * Optional verified top-menu resolver used for host config persistence when available.
     */
    default java.util.Optional<VerifiedMemberResolver> topMenuResolver() {
        return java.util.Optional.empty();
    }

    /**
     * Optional verified shape-copy-paste resolver used for headless shape copy/paste services.
     */
    default java.util.Optional<VerifiedMemberResolver> shapeCopyPasteResolver() {
        return java.util.Optional.empty();
    }

    /**
     * Optional verified deform-brush resolver used for native deformation brush settings services.
     */
    default java.util.Optional<VerifiedMemberResolver> deformBrushResolver() {
        return java.util.Optional.empty();
    }

    /**
     * Optional verified temp-snapshot resolver used for modeling-view temporary snapshot services.
     */
    default java.util.Optional<VerifiedMemberResolver> tempSnapshotResolver() {
        return java.util.Optional.empty();
    }

    /**
     * Optional verified editor-command-extended resolver used for paste-blend settings access.
     */
    default java.util.Optional<VerifiedMemberResolver> editorCommandExtendedResolver() {
        return java.util.Optional.empty();
    }

    default dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture textureAtlasDataModelCapture() {
        throw new IllegalStateException("Verified texture-atlas capture is unavailable.");
    }

    default VerifiedMemberResolver boundingBoxOverlayResolver() {
        throw new IllegalStateException("Verified bounding-box overlay resolver is unavailable.");
    }

    default VerifiedMemberResolver canvasOverlayResolver() {
        throw new IllegalStateException("Verified canvas overlay resolver is unavailable.");
    }

    /**
     * Returns all verified resolvers held by this connection whose capabilities may depend on
     * {@code hook:editor-ui} so lifecycle loss withdraws them immediately.
     */
    default List<VerifiedMemberResolver> editorUiResolvers() {
        return List.of();
    }

    default dev.turboism.ui.workspace.WorkspaceHostProvider workspaceProvider() {
        return null;
    }

    default dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator workspaceLayoutCoordinator() {
        return null;
    }

    default List<EditorUiContributionProvider> editorUiProviders(final long hostGeneration) {
        if (hostGeneration <= 0) {
            throw new IllegalArgumentException("hostGeneration must be positive");
        }
        return List.of();
    }

    default AppearanceHostProvider appearanceProvider() {
        return new UnavailableAppearanceHostProvider();
    }

    default java.util.Optional<TextureAtlasLayoutProvider> textureAtlasLayoutProvider() {
        return java.util.Optional.empty();
    }

    default dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler objectContextMenuHandler(
            final long hostGeneration) {
        if (hostGeneration <= 0) {
            throw new IllegalArgumentException("hostGeneration must be positive");
        }
        return null;
    }

    default dev.turboism.ui.context.NativeParameterPointContextMenuBridge.Handler parameterPointMenuHandler(
            final long hostGeneration) {
        if (hostGeneration <= 0) throw new IllegalArgumentException("hostGeneration must be positive");
        return null;
    }

    default dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance() {
        return new dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator();
    }

    @Override
    void close() throws Exception;

    static HostAdapterConnection of(final RuntimeHostAdapters adapters) {
        return of(adapters, UnavailableCubismModelAccess.INSTANCE);
    }

    static HostAdapterConnection of(final RuntimeHostAdapters adapters, final CubismModelAccess modelAccess) {
        return of(adapters, modelAccess, null);
    }

    static HostAdapterConnection of(
            final RuntimeHostAdapters adapters,
            final CubismModelAccess modelAccess,
            final VerifiedMemberResolver editorModelResolver) {
        return of(adapters, modelAccess, editorModelResolver, new UnavailableAppearanceHostProvider());
    }

    static HostAdapterConnection of(
            final RuntimeHostAdapters adapters,
            final CubismModelAccess modelAccess,
            final VerifiedMemberResolver editorModelResolver,
            final AppearanceHostProvider appearanceProvider) {
        return of(
                adapters,
                modelAccess,
                editorModelResolver,
                appearanceProvider,
                DynamicCoreRuntimeInfo.unavailableRuntime(),
                null);
    }

    static HostAdapterConnection of(
            final RuntimeHostAdapters adapters,
            final CubismModelAccess modelAccess,
            final VerifiedMemberResolver editorModelResolver,
            final AppearanceHostProvider appearanceProvider,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo,
            final AutoCloseable coreOwner) {
        final RuntimeHostAdapters ownedAdapters = Objects.requireNonNull(adapters, "adapters");
        final CubismModelAccess ownedModelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
        final AppearanceHostProvider ownedAppearance = Objects.requireNonNull(appearanceProvider, "appearanceProvider");
        final dev.turboism.sdk.cubism.core.CoreRuntimeInfo ownedCoreRuntime =
                Objects.requireNonNull(coreRuntimeInfo, "coreRuntimeInfo");
        return new HostAdapterConnection() {
            @Override
            public RuntimeHostAdapters adapters() {
                return ownedAdapters;
            }

            @Override
            public CubismModelAccess modelAccess() {
                return ownedModelAccess;
            }

            @Override
            public dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo() {
                return ownedCoreRuntime;
            }

            @Override
            public VerifiedMemberResolver editorModelResolver() {
                if (editorModelResolver == null) {
                    return HostAdapterConnection.super.editorModelResolver();
                }
                return editorModelResolver;
            }

            @Override
            public AppearanceHostProvider appearanceProvider() {
                return ownedAppearance;
            }

            @Override
            public void close() throws Exception {
                if (coreOwner != null) coreOwner.close();
            }
        };
    }
}
