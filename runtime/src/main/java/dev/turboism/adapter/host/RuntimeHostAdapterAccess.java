package dev.turboism.adapter.host;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshEditUiService;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorAxisService;
import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.ui.action.RuntimeEditorUiActionRouter;
import dev.turboism.ui.appearance.AppearanceCoordinator;
import dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.host.EditorUiHostLifecycle;
import dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator;
import dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry;

/** Unforgeable runtime composition handle for a verified, fail-closed host session. */
public sealed interface RuntimeHostAdapterAccess permits HostSession, SessionRuntimeHostAdapterAccess {

    /**
     * Attaches the session {@link dev.turboism.core.event.RuntimeEventBroker} to all session-owned
     * coordinators and internal cleanup subscribers.
     *
     * @param broker session event broker
     */
    void attachEventBroker(dev.turboism.core.event.RuntimeEventBroker broker);

    /**
     * @return the composed adapter set of the verified session; never null
     */
    RuntimeHostAdapters adapters();

    /**
     * @return the Cubism Editor version the active connection reports — the
     *     host-declared version for compatibility-bound sessions, the reviewed
     *     version for exact ones; empty while no verified Editor-model slice
     *     is active
     */
    java.util.Optional<String> cubismEditorVersion();

    /**
     * @return the capability ids the active connection admitted — the union of
     *     every admitted slice contract; empty while no session is active or no
     *     slice carried capability evidence
     */
    java.util.Set<String> admittedCubismCapabilities();

    /**
     * @return the reviewed Cubism generation the active connection's Editor-model
     *     contract bound to — the declared version for exact sessions, the bound
     *     record's source generation for compatibility-bound ones; empty while
     *     no verified Editor-model slice is active. Annotation availability
     *     clauses evaluate against this evidence version: a compatibility host
     *     cannot satisfy an upper bound, lower bound, exclusion, or exact value
     *     by merely declaring a different version than the bytecode it was
     *     verified against.
     */
    java.util.Optional<String> admittedCubismGeneration();

    /**
     * @return the unified Cubism model object access; never null
     */
    CubismModelAccess modelAccess();

    /**
     * Live Editor object selection for the session snapshot seam. Implementations return
     * {@link HostSnapshotSource.HostSelection#empty()} while no verified selection read is
     * wired; a wired read may propagate live-read failures.
     *
     * @return the current host selection
     */
    HostSnapshotSource.HostSelection currentHostSelection();

    /**
     * @return the host undo-history facade; never null
     */
    CubismHistory history();

    /**
     * @return the snapshot source used only by model-appearance projections; never null
     */
    HostSnapshotSource modelAppearanceSource();

    /**
     * @return the Core runtime information surface; never null
     */
    dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo();

    /**
     * @return the versioned Editor command adapter; never null
     */
    dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands();

    /**
     * @return the external-application WebSocket link service; never null
     */
    default dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink() {
        return dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.unavailable();
    }

    /**
     * @return the headless shape copy/paste service; never null
     */
    default dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste() {
        if (this instanceof HostSession session) {
            return session.shapeCopyPasteService();
        }
        return dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.unavailable();
    }

    /**
     * @return the native deformation brush settings service; never null
     */
    default dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush() {
        if (this instanceof HostSession session) {
            return session.deformBrushService();
        }
        return dev.turboism.sdk.cubism.deformbrush.DeformBrushService.unavailable();
    }

    /**
     * @return the native modeling-view temporary snapshot service; never null
     */
    default dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots() {
        if (this instanceof HostSession session) {
            return session.tempSnapshotsService();
        }
        return dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService.unavailable();
    }

    /**
     * @return the parameter write/lifecycle coordinator; never null
     */
    ParameterLifecycleCoordinator parameterLifecycle();

    /**
     * @return the part opacity write/lifecycle coordinator; never null
     */
    PartLifecycleCoordinator partLifecycle();

    /**
     * @return the texture-atlas layout apply coordinator; never null
     */
    TextureAtlasLayoutCoordinator textureAtlasLayouts();

    /**
     * @return the coordinator wrapping verified texture-atlas native invocations; never null
     */
    dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator textureAtlasNativeInvocations();

    /**
     * @return the texture-atlas editor UI this access was composed with; never null
     */
    dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi();

    /**
     * @return the host view panel registry every UI anchor renders through; never null
     */
    dev.turboism.ui.panel.RuntimeHostViewPanelRegistry hostViewPanels();

    /**
     * @return the preview surface registry every preview frame capability reads through; never null
     */
    dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry previewSurfaces();

    /**
     * @return the texture-atlas editor session this access was composed with; never null
     */
    dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession textureAtlasEditorSession();

    /**
     * @return the registry of texture-atlas layout algorithms available to plugins; never null
     */
    dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms();

    /**
     * @return the coordinator for editor object (document/model) lifecycle observation; never null
     */
    EditorObjectLifecycleCoordinator editorObjectLifecycle();

    /**
     * @return the publisher for model object lifecycle events; never null
     */
    dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents();

    /**
     * @return the publisher for mesh edit lifecycle events; never null
     */
    dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents();

    /**
     * @return the session-scoped publisher for animation parameter bookmark lifecycle events; never null
     */
    default dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents() {
        return new dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents();
    }

    /**
     * @return the session-scoped publisher for mirror relation lifecycle events; never null
     */
    default dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents() {
        return new dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents();
    }

    /**
     * @return the session-scoped publisher for deform brush lifecycle events; never null
     */
    default dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents() {
        return new dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents();
    }

    /**
     * @return the session-scoped publisher for modeling guide lifecycle events; never null
     */
    default dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents() {
        return new dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents();
    }

    /**
     * @return the session-scoped publisher for ArtMesh mirror lifecycle events; never null
     */
    default dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents() {
        return new dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents();
    }

    /**
     * @return the session-scoped publisher for modeling temporary snapshot lifecycle events; never null
     */
    default dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents
            modelingTempSnapshotLifecycleEvents() {
        return new dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents();
    }

    /**
     * @return the session-scoped publisher for modeling solo lifecycle events; never null
     */
    default dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents() {
        return new dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents();
    }

    /**
     * @return the session-owned native edit ingress coordinator; never null
     */
    dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession nativeEditIngress();

    /**
     * @return the coordinator for project file open/save/close lifecycle events; never null
     */
    ProjectFileLifecycleCoordinator projectFileLifecycle();

    /**
     * @return the coordinator for editor-level lifecycle events such as exit; never null
     */
    EditorLifecycleCoordinator editorLifecycleEvents();

    /**
     * @return the physics editor bridge coordinator; never null
     */
    PhysicsEditorCoordinator physicsEditorCoordinator();

    /**
     * @return the mesh mirror-axis service; never null
     */
    RuntimeMeshMirrorAxisService meshMirrorAxisService();

    /**
     * @return the mesh edit UI service; never null
     */
    RuntimeMeshEditUiService meshEditUiService();

    /**
     * Owns plugin tools, native mesh sessions and exact custom-tool activation leases.
     *
     * @return the mesh tool coordinator
     */
    dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator();

    /**
     * Returns the independently owned ordinary modeling tool coordinator.
     *
     * @return the modeling tool coordinator
     */
    default dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator() {
        throw new UnsupportedOperationException("modeling tools are unavailable");
    }

    /**
     * Returns the independently owned modeling-view solo mode coordinator.
     *
     * @return the modeling solo coordinator
     */
    default dev.turboism.adapter.cubism.modeling.ModelingSoloCoordinator modelingSoloCoordinator() {
        throw new UnsupportedOperationException("modeling solo mode is unavailable");
    }

    /**
     * Returns the coordinator owning custom temporary deform tools and native sessions.
     *
     * @return the temporary deform coordinator
     */
    default dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator temporaryDeformCoordinator() {
        throw new UnsupportedOperationException("temporary deform tools are unavailable");
    }

    /**
     * @return the editor UI host lifecycle surface; never null
     */
    EditorUiHostLifecycle editorUiLifecycle();

    /**
     * @return the authority admitting editor UI contributions; never null
     */
    EditorUiContributionAuthority editorUiContributions();

    /**
     * @return the coordinator activating the embedded panel; never null
     */
    RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation();

    /**
     * @return the router dispatching editor UI actions; never null
     */
    RuntimeEditorUiActionRouter editorUiActionRouter();

    /**
     * @return the registry of plugin-contributed UI resources; never null
     */
    EditorUiPluginResourceRegistry editorUiPluginResources();

    /**
     * @return the handler augmenting native object context menus; never null
     */
    dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler objectContextMenuHandler();

    /**
     * @return the handler for parameter-point context menu notifications; never null
     */
    dev.turboism.ui.context.NativeParameterPointContextMenuBridge.Handler parameterPointMenuHandler();

    /**
     * @return the coordinator cleaning up empty docks; never null
     */
    dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance();

    /**
     * @return the verified member resolver backing bounding-box overlays, or empty when the
     *     active connection cannot supply one
     */
    java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver> boundingBoxOverlayResolver();

    /**
     * @return the verified member resolver backing host canvas overlays, or empty when the
     *     active connection cannot supply one
     */
    default java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver> canvasOverlayResolver() {
        return java.util.Optional.empty();
    }

    /**
     * @return the verified member resolver backing editor-model operations, or empty when no
     *     connection is active
     */
    default java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver> editorModelResolverOptional() {
        return java.util.Optional.empty();
    }

    /**
     * @return the appearance (theme/LaF) coordinator; never null
     */
    AppearanceCoordinator appearanceCoordinator();

    /**
     * @return the scene table service; never null
     */
    dev.turboism.sdk.ui.table.SceneTableService sceneTable();

    /**
     * @return the Cubism log service; never null
     */
    dev.turboism.sdk.runtime.CubismLogService cubismLog();

    /**
     * @return the sink reporting palette filter visibility changes; never null
     */
    dev.turboism.ui.filter.PaletteFilterVisibilitySink paletteFilterSink();

    /**
     * @return the palette appearance coordinator; never null
     */
    PaletteAppearanceCoordinator paletteAppearanceCoordinator();

    /**
     * @return the session coordinator for synthetic Parts tree custom objects; never null
     */
    dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator partsTreeCustomObjects();

    /**
     * @return the session coordinator for synthetic Deformer tree custom objects; never null
     */
    dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator deformerTreeCustomObjects();

    /**
     * @return the session coordinator for bidirectional object Mirror Relations; never null
     */
    dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinator mirrorRelations();

    /**
     * @return the workspace coordinator; never null
     */
    dev.turboism.ui.workspace.WorkspaceCoordinator workspaceCoordinator();

    /**
     * @return the workspace layout coordinator; may be null before the first connection, in
     *     which case callers fall back to an unavailable layout service
     */
    dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator workspaceLayoutCoordinator();

    /**
     * @return the runtime-owned native texture-atlas automatic-layout dispatch callback;
     *     the verified host hook wraps it in the native-invocation scope, and a
     *     {@code false} result defers to the host's own packing
     */
    java.util.function.BooleanSupplier textureAtlasAutoLayoutDispatch();
}

/** Non-closeable adapter view used when lifecycle ownership remains with bootstrap ingress. */
final class SessionRuntimeHostAdapterAccess implements RuntimeHostAdapterAccess {

    private final RuntimeHostAdapters adapters;
    private final java.util.function.Supplier<java.util.Optional<String>> cubismEditorVersion;
    private final java.util.function.Supplier<java.util.Set<String>> admittedCubismCapabilities;
    private final java.util.function.Supplier<java.util.Optional<String>> admittedCubismGeneration;
    private final CubismModelAccess modelAccess;
    private final CubismHistory history;
    private final HostSnapshotSource modelAppearanceSource;
    private final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo;
    private final dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands;
    private final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink;
    private final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste;
    private final dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush;
    private final dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots;
    private final ParameterLifecycleCoordinator parameterLifecycle;
    private final PartLifecycleCoordinator partLifecycle;
    private final TextureAtlasLayoutCoordinator textureAtlasLayouts;
    private final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
            textureAtlasNativeInvocations;
    private final EditorObjectLifecycleCoordinator editorObjectLifecycle;
    private final dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession nativeEditIngress;
    private final ProjectFileLifecycleCoordinator projectFileLifecycle;
    private final EditorLifecycleCoordinator editorLifecycleEvents;
    private final PhysicsEditorCoordinator physicsEditorCoordinator;
    private final RuntimeMeshMirrorAxisService meshMirrorAxisService;
    private final RuntimeMeshEditUiService meshEditUiService;
    private final dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator;
    private final dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator;
    private final dev.turboism.adapter.cubism.modeling.ModelingSoloCoordinator modelingSoloCoordinator;
    private final dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator temporaryDeformCoordinator;
    private final EditorUiHostLifecycle editorUiLifecycle;
    private final EditorUiContributionAuthority editorUiContributions;
    private final RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation;
    private final RuntimeEditorUiActionRouter editorUiActionRouter;
    private final EditorUiPluginResourceRegistry editorUiPluginResources;
    private final dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler objectContextMenuHandler;
    private final dev.turboism.ui.context.NativeParameterPointContextMenuBridge.Handler parameterPointMenuHandler;
    private final dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance;
    private final java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver>
            boundingBoxOverlayResolver;
    private final java.util.function.Supplier<
                    java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver>>
            canvasOverlayResolver;
    private final java.util.function.Supplier<
                    java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver>>
            editorModelResolver;
    private final AppearanceCoordinator appearanceCoordinator;
    private final dev.turboism.sdk.ui.table.SceneTableService sceneTable;
    private final dev.turboism.sdk.runtime.CubismLogService cubismLog;
    private final dev.turboism.ui.filter.PaletteFilterVisibilitySink paletteFilterSink;
    private final PaletteAppearanceCoordinator paletteAppearanceCoordinator;
    private final dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator partsTreeCustomObjects;
    private final dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator deformerTreeCustomObjects;
    private final dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinator mirrorRelations;
    private final dev.turboism.ui.workspace.WorkspaceCoordinator workspaceCoordinator;
    private final dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator workspaceLayoutCoordinator;
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi;
    private final dev.turboism.ui.panel.RuntimeHostViewPanelRegistry hostViewPanels;
    private final dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry previewSurfaces;
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession textureAtlasEditorSession;
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry
            textureAtlasAlgorithms;
    private final java.util.function.BooleanSupplier textureAtlasAutoLayoutDispatch;
    private final dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents;
    private final dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents;
    private final dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents;
    private final dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents;
    private final dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents;
    private final dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents;
    private final dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents;
    private final dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents
            modelingTempSnapshotLifecycleEvents;
    private final dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents;
    private final java.util.function.Consumer<dev.turboism.core.event.RuntimeEventBroker> attachEventBroker;

    SessionRuntimeHostAdapterAccess(
            final RuntimeHostAdapters adapters,
            final java.util.function.Supplier<java.util.Optional<String>> cubismEditorVersion,
            final java.util.function.Supplier<java.util.Set<String>> admittedCubismCapabilities,
            final java.util.function.Supplier<java.util.Optional<String>> admittedCubismGeneration,
            final CubismModelAccess modelAccess,
            final CubismHistory history,
            final HostSnapshotSource modelAppearanceSource,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo,
            final dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands,
            final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink,
            final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste,
            final dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush,
            final dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
                    textureAtlasNativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession nativeEditIngress,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final EditorLifecycleCoordinator editorLifecycleEvents,
            final PhysicsEditorCoordinator physicsEditorCoordinator,
            final RuntimeMeshMirrorAxisService meshMirrorAxisService,
            final RuntimeMeshEditUiService meshEditUiService,
            final dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator,
            final dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator,
            final dev.turboism.adapter.cubism.modeling.ModelingSoloCoordinator modelingSoloCoordinator,
            final dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator temporaryDeformCoordinator,
            final EditorUiHostLifecycle editorUiLifecycle,
            final EditorUiContributionAuthority editorUiContributions,
            final RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation,
            final RuntimeEditorUiActionRouter editorUiActionRouter,
            final EditorUiPluginResourceRegistry editorUiPluginResources,
            final dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler objectContextMenuHandler,
            final dev.turboism.ui.context.NativeParameterPointContextMenuBridge.Handler parameterPointMenuHandler,
            final dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance,
            final java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver>
                    boundingBoxOverlayResolver,
            final java.util.function.Supplier<
                            java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver>>
                    canvasOverlayResolver,
            final java.util.function.Supplier<
                            java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver>>
                    editorModelResolver,
            final AppearanceCoordinator appearanceCoordinator,
            final dev.turboism.sdk.ui.table.SceneTableService sceneTable,
            final dev.turboism.sdk.runtime.CubismLogService cubismLog,
            final dev.turboism.ui.filter.PaletteFilterVisibilitySink paletteFilterSink,
            final PaletteAppearanceCoordinator paletteAppearanceCoordinator,
            final dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator partsTreeCustomObjects,
            final dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator deformerTreeCustomObjects,
            final dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinator mirrorRelations,
            final dev.turboism.ui.workspace.WorkspaceCoordinator workspaceCoordinator,
            final dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator workspaceLayoutCoordinator,
            final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final dev.turboism.ui.panel.RuntimeHostViewPanelRegistry hostViewPanels,
            final dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry previewSurfaces,
            final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry
                    textureAtlasAlgorithms,
            final java.util.function.BooleanSupplier textureAtlasAutoLayoutDispatch,
            final dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents,
            final dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents,
            final dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
                    animationParameterBookmarkLifecycleEvents,
            final dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents,
            final dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents,
            final dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents,
            final dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents,
            final dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents
                    modelingTempSnapshotLifecycleEvents,
            final dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents,
            final java.util.function.Consumer<dev.turboism.core.event.RuntimeEventBroker> attachEventBroker) {
        this.adapters = java.util.Objects.requireNonNull(adapters, "adapters");
        this.cubismEditorVersion = java.util.Objects.requireNonNull(cubismEditorVersion, "cubismEditorVersion");
        this.admittedCubismCapabilities =
                java.util.Objects.requireNonNull(admittedCubismCapabilities, "admittedCubismCapabilities");
        this.admittedCubismGeneration =
                java.util.Objects.requireNonNull(admittedCubismGeneration, "admittedCubismGeneration");
        this.modelAccess = java.util.Objects.requireNonNull(modelAccess, "modelAccess");
        this.history = java.util.Objects.requireNonNull(history, "history");
        this.modelAppearanceSource = java.util.Objects.requireNonNull(modelAppearanceSource, "modelAppearanceSource");
        this.coreRuntimeInfo = java.util.Objects.requireNonNull(coreRuntimeInfo, "coreRuntimeInfo");
        this.editorCommands = java.util.Objects.requireNonNull(editorCommands, "editorCommands");
        this.externalAppLink = java.util.Objects.requireNonNull(externalAppLink, "externalAppLink");
        this.shapeCopyPaste = java.util.Objects.requireNonNull(shapeCopyPaste, "shapeCopyPaste");
        this.deformBrush = java.util.Objects.requireNonNull(deformBrush, "deformBrush");
        this.tempSnapshots = java.util.Objects.requireNonNull(tempSnapshots, "tempSnapshots");
        this.parameterLifecycle = java.util.Objects.requireNonNull(parameterLifecycle, "parameterLifecycle");
        this.partLifecycle = java.util.Objects.requireNonNull(partLifecycle, "partLifecycle");
        this.textureAtlasLayouts = java.util.Objects.requireNonNull(textureAtlasLayouts, "textureAtlasLayouts");
        this.textureAtlasNativeInvocations =
                java.util.Objects.requireNonNull(textureAtlasNativeInvocations, "textureAtlasNativeInvocations");
        this.editorObjectLifecycle = java.util.Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle");
        this.nativeEditIngress = java.util.Objects.requireNonNull(nativeEditIngress, "nativeEditIngress");
        this.projectFileLifecycle = java.util.Objects.requireNonNull(projectFileLifecycle, "projectFileLifecycle");
        this.editorLifecycleEvents = java.util.Objects.requireNonNull(editorLifecycleEvents, "editorLifecycleEvents");
        this.physicsEditorCoordinator =
                java.util.Objects.requireNonNull(physicsEditorCoordinator, "physicsEditorCoordinator");
        this.meshMirrorAxisService = java.util.Objects.requireNonNull(meshMirrorAxisService, "meshMirrorAxisService");
        this.meshEditUiService = java.util.Objects.requireNonNull(meshEditUiService, "meshEditUiService");
        this.meshToolCoordinator = java.util.Objects.requireNonNull(meshToolCoordinator, "meshToolCoordinator");
        this.modelingToolCoordinator =
                java.util.Objects.requireNonNull(modelingToolCoordinator, "modelingToolCoordinator");
        this.modelingSoloCoordinator =
                java.util.Objects.requireNonNull(modelingSoloCoordinator, "modelingSoloCoordinator");
        this.temporaryDeformCoordinator =
                java.util.Objects.requireNonNull(temporaryDeformCoordinator, "temporaryDeformCoordinator");
        this.editorUiLifecycle = java.util.Objects.requireNonNull(editorUiLifecycle, "editorUiLifecycle");
        this.editorUiContributions = java.util.Objects.requireNonNull(editorUiContributions, "editorUiContributions");
        this.embeddedPanelActivation =
                java.util.Objects.requireNonNull(embeddedPanelActivation, "embeddedPanelActivation");
        this.editorUiActionRouter = java.util.Objects.requireNonNull(editorUiActionRouter, "editorUiActionRouter");
        this.editorUiPluginResources =
                java.util.Objects.requireNonNull(editorUiPluginResources, "editorUiPluginResources");
        this.objectContextMenuHandler = objectContextMenuHandler;
        this.parameterPointMenuHandler = parameterPointMenuHandler;
        this.dockMaintenance = java.util.Objects.requireNonNull(dockMaintenance, "dockMaintenance");
        this.boundingBoxOverlayResolver =
                java.util.Objects.requireNonNull(boundingBoxOverlayResolver, "boundingBoxOverlayResolver");
        this.canvasOverlayResolver = java.util.Objects.requireNonNull(canvasOverlayResolver, "canvasOverlayResolver");
        this.editorModelResolver = java.util.Objects.requireNonNull(editorModelResolver, "editorModelResolver");
        this.appearanceCoordinator = java.util.Objects.requireNonNull(appearanceCoordinator, "appearanceCoordinator");
        this.sceneTable = java.util.Objects.requireNonNull(sceneTable, "sceneTable");
        this.cubismLog = java.util.Objects.requireNonNull(cubismLog, "cubismLog");
        this.paletteFilterSink = java.util.Objects.requireNonNull(paletteFilterSink, "paletteFilterSink");
        this.paletteAppearanceCoordinator =
                java.util.Objects.requireNonNull(paletteAppearanceCoordinator, "paletteAppearanceCoordinator");
        this.partsTreeCustomObjects =
                java.util.Objects.requireNonNull(partsTreeCustomObjects, "partsTreeCustomObjects");
        this.deformerTreeCustomObjects =
                java.util.Objects.requireNonNull(deformerTreeCustomObjects, "deformerTreeCustomObjects");
        this.mirrorRelations = java.util.Objects.requireNonNull(mirrorRelations, "mirrorRelations");
        this.workspaceCoordinator = java.util.Objects.requireNonNull(workspaceCoordinator, "workspaceCoordinator");
        // The layout coordinator is per-connection and legitimately absent before the first
        // connection; CorePluginContext falls back to WorkspaceLayoutService.unavailable().
        this.workspaceLayoutCoordinator = workspaceLayoutCoordinator;
        this.textureAtlasEditorUi = java.util.Objects.requireNonNull(textureAtlasEditorUi, "textureAtlasEditorUi");
        this.hostViewPanels = java.util.Objects.requireNonNull(hostViewPanels, "hostViewPanels");
        this.previewSurfaces = java.util.Objects.requireNonNull(previewSurfaces, "previewSurfaces");
        this.textureAtlasEditorSession =
                java.util.Objects.requireNonNull(textureAtlasEditorSession, "textureAtlasEditorSession");
        this.textureAtlasAlgorithms =
                java.util.Objects.requireNonNull(textureAtlasAlgorithms, "textureAtlasAlgorithms");
        this.textureAtlasAutoLayoutDispatch =
                java.util.Objects.requireNonNull(textureAtlasAutoLayoutDispatch, "textureAtlasAutoLayoutDispatch");
        this.modelObjectLifecycleEvents =
                java.util.Objects.requireNonNull(modelObjectLifecycleEvents, "modelObjectLifecycleEvents");
        this.meshEditLifecycleEvents =
                java.util.Objects.requireNonNull(meshEditLifecycleEvents, "meshEditLifecycleEvents");
        this.animationParameterBookmarkLifecycleEvents = java.util.Objects.requireNonNull(
                animationParameterBookmarkLifecycleEvents, "animationParameterBookmarkLifecycleEvents");
        this.mirrorRelationLifecycleEvents =
                java.util.Objects.requireNonNull(mirrorRelationLifecycleEvents, "mirrorRelationLifecycleEvents");
        this.deformBrushLifecycleEvents =
                java.util.Objects.requireNonNull(deformBrushLifecycleEvents, "deformBrushLifecycleEvents");
        this.modelingGuideLifecycleEvents =
                java.util.Objects.requireNonNull(modelingGuideLifecycleEvents, "modelingGuideLifecycleEvents");
        this.artMeshMirrorLifecycleEvents =
                java.util.Objects.requireNonNull(artMeshMirrorLifecycleEvents, "artMeshMirrorLifecycleEvents");
        this.modelingTempSnapshotLifecycleEvents = java.util.Objects.requireNonNull(
                modelingTempSnapshotLifecycleEvents, "modelingTempSnapshotLifecycleEvents");
        this.modelingSoloLifecycleEvents =
                java.util.Objects.requireNonNull(modelingSoloLifecycleEvents, "modelingSoloLifecycleEvents");
        this.attachEventBroker = java.util.Objects.requireNonNull(attachEventBroker, "attachEventBroker");
    }

    @Override
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        attachEventBroker.accept(broker);
    }

    @Override
    public RuntimeHostAdapters adapters() {
        return adapters;
    }

    @Override
    public java.util.Optional<String> cubismEditorVersion() {
        return java.util.Objects.requireNonNull(cubismEditorVersion.get(), "cubismEditorVersion.get()");
    }

    @Override
    public java.util.Set<String> admittedCubismCapabilities() {
        return java.util.Objects.requireNonNull(admittedCubismCapabilities.get(), "admittedCubismCapabilities.get()");
    }

    @Override
    public java.util.Optional<String> admittedCubismGeneration() {
        return java.util.Objects.requireNonNull(admittedCubismGeneration.get(), "admittedCubismGeneration.get()");
    }

    @Override
    public CubismModelAccess modelAccess() {
        return modelAccess;
    }

    @Override
    public HostSnapshotSource.HostSelection currentHostSelection() {
        return modelAccess instanceof DynamicCubismModelAccess dynamic
                ? dynamic.currentHostSelection()
                : HostSnapshotSource.HostSelection.empty();
    }

    @Override
    public CubismHistory history() {
        return history;
    }

    /** @return the snapshot source used only by model-appearance projections. */
    @Override
    public HostSnapshotSource modelAppearanceSource() {
        return modelAppearanceSource;
    }

    @Override
    public dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo() {
        return coreRuntimeInfo;
    }

    @Override
    public dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands() {
        return editorCommands;
    }

    @Override
    public dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink() {
        return externalAppLink;
    }

    @Override
    public dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste() {
        return shapeCopyPaste;
    }

    @Override
    public dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush() {
        return deformBrush;
    }

    @Override
    public dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots() {
        return tempSnapshots;
    }

    @Override
    public ParameterLifecycleCoordinator parameterLifecycle() {
        return parameterLifecycle;
    }

    @Override
    public PartLifecycleCoordinator partLifecycle() {
        return partLifecycle;
    }

    @Override
    public TextureAtlasLayoutCoordinator textureAtlasLayouts() {
        return textureAtlasLayouts;
    }

    @Override
    public dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
            textureAtlasNativeInvocations() {
        return textureAtlasNativeInvocations;
    }

    @Override
    public EditorObjectLifecycleCoordinator editorObjectLifecycle() {
        return editorObjectLifecycle;
    }

    @Override
    public dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession nativeEditIngress() {
        return nativeEditIngress;
    }

    @Override
    public ProjectFileLifecycleCoordinator projectFileLifecycle() {
        return projectFileLifecycle;
    }

    @Override
    public EditorLifecycleCoordinator editorLifecycleEvents() {
        return editorLifecycleEvents;
    }

    @Override
    public PhysicsEditorCoordinator physicsEditorCoordinator() {
        return physicsEditorCoordinator;
    }

    @Override
    public RuntimeMeshMirrorAxisService meshMirrorAxisService() {
        return meshMirrorAxisService;
    }

    @Override
    public RuntimeMeshEditUiService meshEditUiService() {
        return meshEditUiService;
    }

    @Override
    public dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator() {
        return meshToolCoordinator;
    }

    @Override
    public dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator() {
        return modelingToolCoordinator;
    }

    @Override
    public dev.turboism.adapter.cubism.modeling.ModelingSoloCoordinator modelingSoloCoordinator() {
        return modelingSoloCoordinator;
    }

    @Override
    public dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator temporaryDeformCoordinator() {
        return temporaryDeformCoordinator;
    }

    @Override
    public EditorUiHostLifecycle editorUiLifecycle() {
        return editorUiLifecycle;
    }

    @Override
    public EditorUiContributionAuthority editorUiContributions() {
        return editorUiContributions;
    }

    @Override
    public RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation() {
        return embeddedPanelActivation;
    }

    @Override
    public RuntimeEditorUiActionRouter editorUiActionRouter() {
        return editorUiActionRouter;
    }

    @Override
    public EditorUiPluginResourceRegistry editorUiPluginResources() {
        return editorUiPluginResources;
    }

    @Override
    public dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler objectContextMenuHandler() {
        return objectContextMenuHandler;
    }

    @Override
    public dev.turboism.ui.context.NativeParameterPointContextMenuBridge.Handler parameterPointMenuHandler() {
        return parameterPointMenuHandler;
    }

    @Override
    public dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance() {
        return dockMaintenance;
    }

    @Override
    public java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver> boundingBoxOverlayResolver() {
        return boundingBoxOverlayResolver;
    }

    @Override
    public java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver> canvasOverlayResolver() {
        return canvasOverlayResolver.get();
    }

    @Override
    public java.util.Optional<dev.turboism.mapping.verification.VerifiedMemberResolver> editorModelResolverOptional() {
        return editorModelResolver.get();
    }

    @Override
    public AppearanceCoordinator appearanceCoordinator() {
        return appearanceCoordinator;
    }

    @Override
    public dev.turboism.sdk.ui.table.SceneTableService sceneTable() {
        return sceneTable;
    }

    @Override
    public dev.turboism.sdk.runtime.CubismLogService cubismLog() {
        return cubismLog;
    }

    @Override
    public dev.turboism.ui.filter.PaletteFilterVisibilitySink paletteFilterSink() {
        return paletteFilterSink;
    }

    @Override
    public PaletteAppearanceCoordinator paletteAppearanceCoordinator() {
        return paletteAppearanceCoordinator;
    }

    @Override
    public dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator partsTreeCustomObjects() {
        return partsTreeCustomObjects;
    }

    @Override
    public dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator deformerTreeCustomObjects() {
        return deformerTreeCustomObjects;
    }

    @Override
    public dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinator mirrorRelations() {
        return mirrorRelations;
    }

    @Override
    public dev.turboism.ui.workspace.WorkspaceCoordinator workspaceCoordinator() {
        return workspaceCoordinator;
    }

    @Override
    public dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator workspaceLayoutCoordinator() {
        return workspaceLayoutCoordinator;
    }

    /** @return the texture-atlas editor UI this access was composed with. */
    @Override
    public dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi() {
        return textureAtlasEditorUi;
    }

    @Override
    public dev.turboism.ui.panel.RuntimeHostViewPanelRegistry hostViewPanels() {
        return hostViewPanels;
    }

    @Override
    public dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry previewSurfaces() {
        return previewSurfaces;
    }

    /** @return the texture-atlas editor session this access was composed with. */
    @Override
    public dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession textureAtlasEditorSession() {
        return textureAtlasEditorSession;
    }

    /** @return the registry of texture-atlas layout algorithms available to plugins. */
    @Override
    public dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry
            textureAtlasAlgorithms() {
        return textureAtlasAlgorithms;
    }

    @Override
    public java.util.function.BooleanSupplier textureAtlasAutoLayoutDispatch() {
        return textureAtlasAutoLayoutDispatch;
    }

    @Override
    public dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents() {
        return modelObjectLifecycleEvents;
    }

    @Override
    public dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents() {
        return meshEditLifecycleEvents;
    }

    @Override
    public dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents() {
        return animationParameterBookmarkLifecycleEvents;
    }

    @Override
    public dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents() {
        return mirrorRelationLifecycleEvents;
    }

    @Override
    public dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents() {
        return deformBrushLifecycleEvents;
    }

    @Override
    public dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents() {
        return modelingGuideLifecycleEvents;
    }

    @Override
    public dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents() {
        return artMeshMirrorLifecycleEvents;
    }

    @Override
    public dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents
            modelingTempSnapshotLifecycleEvents() {
        return modelingTempSnapshotLifecycleEvents;
    }

    @Override
    public dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents() {
        return modelingSoloLifecycleEvents;
    }
}
