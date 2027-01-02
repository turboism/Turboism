package dev.turboism.kernel.context;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.command.EditorCommandAdapter;
import dev.turboism.adapter.cubism.command.EditorFileCommandResolver;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.adapter.host.PluginScopedCubismModelAccess;
import dev.turboism.kernel.context.capability.DefaultCubismServicesFactory;
import dev.turboism.sdk.cubism.core.CoreCapabilities;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.core.CoreVersion;
import dev.turboism.sdk.cubism.core.MocInspector;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator;

final class DefaultCubismServicesFactoryTestSupport {
    private DefaultCubismServicesFactoryTestSupport() {}

    static DefaultCubismServicesFactory buildWithEditorCommands(
            final RuntimeHostAdapters hostAdapters,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final PhysicsEditorCoordinator physicsEditorCoordinator,
            final EditorCommandAdapter editorCommands,
            final EditorFileCommandResolver editorFiles) {
        final HostSnapshotSource appearanceSource =
                PluginScopedCubismModelAccess.appearanceSource(hostAdapters.projectWorkspace(), modelAccess);
        return DefaultCubismServicesFactory.builder(hostAdapters)
                .cubismEditorVersion(() -> java.util.Optional.of("5.3.02"))
                .admittedCubismCapabilities(DefaultCubismServicesFactoryTestSupport::allCapabilities)
                .admittedCubismGeneration(() -> java.util.Optional.of("5.3.02"))
                .modelAccess(modelAccess)
                .coreRuntimeInfo(unavailableCoreRuntime())
                .parameterLifecycle(parameterLifecycle)
                .partLifecycle(partLifecycle)
                .editorObjectLifecycle(editorObjectLifecycle)
                .physicsEditorCoordinator(physicsEditorCoordinator)
                .appearanceSource(appearanceSource)
                .paletteAppearanceCoordinator(new PaletteAppearanceCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .textureAtlasNativeInvocations(
                        new dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator())
                .textureAtlasEditorUi(new RuntimeTextureAtlasEditorUi())
                .textureAtlasEditorSession(RuntimeTextureAtlasEditorSession.unavailable())
                .textureAtlasAlgorithms(new RuntimeTextureAtlasLayoutAlgorithmRegistry())
                .editorCommands(editorCommands)
                .editorFiles(editorFiles)
                .autoBackup(hostAdapters.autoBackup())
                .history(dev.turboism.sdk.cubism.history.CubismHistory.unavailable())
                .build();
    }

    static CubismServicesFactory withEditorCommands(
            final RuntimeHostAdapters hostAdapters,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final PhysicsEditorCoordinator physicsEditorCoordinator,
            final EditorCommandAdapter editorCommands,
            final EditorFileCommandResolver editorFiles) {
        return CorePluginContextComposition.adaptFactory(buildWithEditorCommands(
                hostAdapters,
                modelAccess,
                parameterLifecycle,
                partLifecycle,
                editorObjectLifecycle,
                physicsEditorCoordinator,
                editorCommands,
                editorFiles));
    }

    static CubismServicesFactory withModelAccess(
            final RuntimeHostAdapters hostAdapters, final CubismModelAccess modelAccess) {
        return withEditorCommands(
                hostAdapters,
                modelAccess,
                new ParameterLifecycleCoordinator(),
                new PartLifecycleCoordinator(),
                new EditorObjectLifecycleCoordinator(),
                new PhysicsEditorCoordinator(),
                EditorCommandAdapter.unavailable(),
                EditorFileCommandResolver.unavailable());
    }

    /**
     * The capability-id set an exact reviewed session admits: every id the
     * availability interceptor maps onto an SDK surface.
     */
    static java.util.Set<String> allCapabilities() {
        return java.util.Set.of(
                "cubism.editor-model.read",
                "cubism.editor-model.write",
                "cubism.editor-model.texture.read",
                "cubism.editor-model.texture.write",
                "cubism.editor-model.physics.read",
                "cubism.editor-model.physics.write",
                "cubism.editor-model.art-mesh.parameter-interpolation.read",
                "cubism.editor-model.art-mesh.parameter-interpolation.write",
                "cubism.editor-model.edit.session.edit-begin",
                "cubism.editor-model.warp-mirror",
                "cubism.editor-history.read",
                "cubism.clipmask.read",
                "cubism.editor-ui.top-menu",
                "cubism.editor-ui.file-commands",
                "cubism.autobackup.settings",
                "cubism.autobackup.backup");
    }

    private static CoreRuntimeInfo unavailableCoreRuntime() {
        return new CoreRuntimeInfo() {
            private UnsupportedOperationException unavailable() {
                return new UnsupportedOperationException("Core runtime metadata is unavailable.");
            }

            @Override
            public CoreVersion version() {
                throw unavailable();
            }

            @Override
            public CoreCapabilities capabilities() {
                throw unavailable();
            }

            @Override
            public MocInspector mocInspector() {
                throw unavailable();
            }
        };
    }
}
