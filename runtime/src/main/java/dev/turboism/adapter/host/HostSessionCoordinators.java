package dev.turboism.adapter.host;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorLifecycleEvents;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents;
import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.model.AliasLifecycleEvents;
import dev.turboism.adapter.cubism.model.ArtPathLifecycleEvents;
import dev.turboism.adapter.cubism.model.GlueLifecycleEvents;
import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.adapter.host.connect.DynamicDeformBrushService;
import dev.turboism.adapter.host.connect.DynamicModelingTempSnapshotService;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.action.RuntimeEditorUiActionRouter;
import dev.turboism.ui.appearance.AppearanceCoordinator;
import dev.turboism.ui.appearance.DynamicAppearanceHostProvider;
import dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.host.EditorUiHostSnapshot;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator;
import dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Composition root and owner of every coordinator one host session keeps across connections.
 *
 * <p>These coordinators outlive any single host connection: a plugin-contributed texture-atlas
 * algorithm, a registered UI action, or a palette surface must survive safe mode and host
 * replacement. They are therefore owned here, not by the connection binding, and they close in one
 * fixed order so a throwing coordinator cannot truncate the chain.</p>
 */
final class HostSessionCoordinators {

    /** Detach passes slower than this are named at INFO; a routine pass stays at DEBUG. */
    private static final long SLOW_DETACH_MILLIS = 50L;

    private static final String RUNTIME_GRANT_OWNER = "dev.turboism.runtime";
    private static final String RUNTIME_GRANT_SCOPE = "runtime";
    private static final String RUNTIME_GRANT_REASON = "Runtime-owned texture-atlas automatic-layout dispatch.";

    private final DynamicRuntimeHostAdapters dynamic;
    private final DynamicCubismModelAccess dynamicModelAccess = new DynamicCubismModelAccess();
    private final HostSnapshotSource modelAppearanceSource;
    private final DynamicCoreRuntimeInfo dynamicCoreRuntime = new DynamicCoreRuntimeInfo();
    private final EditorObjectLifecycleCoordinator editorObjectLifecycle = new EditorObjectLifecycleCoordinator();
    private final DynamicEditorCommandAdapter dynamicEditorCommands =
            new DynamicEditorCommandAdapter(editorObjectLifecycle.clipboardEvents());
    private final DynamicExternalAppLinkService dynamicExternalAppLink = new DynamicExternalAppLinkService();
    private final DynamicShapeCopyPasteService dynamicShapeCopyPaste = new DynamicShapeCopyPasteService();
    private final DynamicDeformBrushService dynamicDeformBrush = new DynamicDeformBrushService();
    private final DynamicModelingTempSnapshotService dynamicTempSnapshots = new DynamicModelingTempSnapshotService();
    private final ParameterLifecycleCoordinator parameterLifecycle = new ParameterLifecycleCoordinator();
    private final PartLifecycleCoordinator partLifecycle = new PartLifecycleCoordinator();
    private final TextureAtlasLayoutCoordinator textureAtlasLayouts = new TextureAtlasLayoutCoordinator();
    private final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
            textureAtlasNativeInvocations =
                    new dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator();
    private final dev.turboism.ui.panel.RuntimeHostViewPanelRegistry hostViewPanels =
            new dev.turboism.ui.panel.RuntimeHostViewPanelRegistry();
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi =
            new dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi(hostViewPanels);
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession textureAtlasEditorSession =
            new dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession(
                    textureAtlasEditorUi::binding, textureAtlasEditorUi::registerBindListener);
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry
            textureAtlasAlgorithms =
                    new dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry();
    private final dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection textureAtlasSelection;
    private final dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutDispatcher
            textureAtlasAutoLayoutDispatch;
    private final ArtPathLifecycleEvents artPathLifecycleEvents = new ArtPathLifecycleEvents();
    private final AliasLifecycleEvents aliasLifecycleEvents = new AliasLifecycleEvents();
    private final GlueLifecycleEvents glueLifecycleEvents = new GlueLifecycleEvents();
    /** Observes native Cubism UI edits on the EDT after host undo admission, preserving beginEdit-before-confirmed. */
    private final dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession nativeEditIngress =
            new dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession(
                    dev.turboism.adapter.cubism.editor.history.NativeEditIngress.Publisher.of(
                            editorObjectLifecycle.semantic()::publishObserved,
                            SemanticOperationLifecycleCoordinator::isActiveOnCurrentThread),
                    editorObjectLifecycle.semantic()::publishObservedStart,
                    javax.swing.SwingUtilities::invokeLater,
                    editorObjectLifecycle.historyEvents(),
                    new dev.turboism.adapter.cubism.lifecycle.NativeHistoryObjectStatePublisher(
                            editorObjectLifecycle.drawable(),
                            editorObjectLifecycle.deformer(),
                            partLifecycle,
                            artPathLifecycleEvents::publishPostHoc,
                            aliasLifecycleEvents::publishPostHoc,
                            glueLifecycleEvents::publishPostHoc)::publish,
                    this::hasLegacyHistoryOrLifecycleHooks);

    private final ProjectFileLifecycleCoordinator projectFileLifecycle = new ProjectFileLifecycleCoordinator();
    private final EditorLifecycleCoordinator editorLifecycleEvents = new EditorLifecycleCoordinator();
    private final dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry previewSurfaces =
            new dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry();
    private final PhysicsEditorCoordinator physicsEditorCoordinator;
    private final dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorAxisService meshMirrorAxisService =
            new dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorAxisService();
    private final dev.turboism.adapter.cubism.mesh.RuntimeMeshEditUiService meshEditUiService =
            new dev.turboism.adapter.cubism.mesh.RuntimeMeshEditUiService();
    private final dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator =
            new dev.turboism.adapter.cubism.mesh.MeshToolCoordinator();
    private final dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator =
            new dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator();
    private final dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents =
            new dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents();
    private final dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents modelingCommandLifecycleEvents =
            new dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents();
    private final dev.turboism.adapter.cubism.modeling.ModelingSoloCoordinator modelingSoloCoordinator =
            new dev.turboism.adapter.cubism.modeling.ModelingSoloCoordinator(modelingSoloLifecycleEvents);
    private final dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator temporaryDeformCoordinator =
            new dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator();
    private final dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents editSessionLifecycleEvents =
            new dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents();
    private final dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents =
            new dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents();
    private final AuthoringTransactionLifecycleEvents authoringTransactionLifecycleEvents =
            new AuthoringTransactionLifecycleEvents();
    private final PhysicsSettingsLifecycleEvents physicsSettingsLifecycleEvents = new PhysicsSettingsLifecycleEvents();
    private final PhysicsSimulatorLifecycleEvents physicsSimulatorLifecycleEvents =
            new PhysicsSimulatorLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents physicsBakeLifecycleEvents =
            new dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents modelTemplateLifecycleEvents =
            new dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents();
    private final dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents =
            new dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents();
    private final dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents =
            new dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents();
    private final dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents =
            new dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents();
    private final dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents =
            new dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents();
    private final dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents =
            new dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents();
    private final ModelingTempSnapshotLifecycleEvents modelingTempSnapshotLifecycleEvents =
            new ModelingTempSnapshotLifecycleEvents();
    private final PsdTextureReplaceLifecycleEvents psdTextureReplaceLifecycleEvents =
            new PsdTextureReplaceLifecycleEvents();
    private final ModelImageLifecycleEvents modelImageLifecycleEvents = new ModelImageLifecycleEvents();
    private final AnimationResourceLifecycleEvents animationResourceLifecycleEvents =
            new AnimationResourceLifecycleEvents();
    private final AnimationParameterBookmarkLifecycleEvents animationParameterBookmarkLifecycleEvents =
            new AnimationParameterBookmarkLifecycleEvents();
    private final AnimationParameterGroupLifecycleEvents animationParameterGroupLifecycleEvents =
            new AnimationParameterGroupLifecycleEvents();
    private final ShapeCopyPasteLifecycleEvents shapeCopyPasteLifecycleEvents = new ShapeCopyPasteLifecycleEvents();
    private final ParameterStructureLifecycleEvents parameterStructureLifecycleEvents =
            new ParameterStructureLifecycleEvents();
    private final ParameterControllerLifecycleEvents parameterControllerLifecycleEvents =
            new ParameterControllerLifecycleEvents();
    private final List<LifecyclePublisherBinding> lifecycleEventPublishers = List.of(
            bind(editSessionLifecycleEvents::attachEventBroker, editSessionLifecycleEvents::detachEventBroker),
            bind(modelObjectLifecycleEvents::attachEventBroker, modelObjectLifecycleEvents::detachEventBroker),
            bind(artPathLifecycleEvents::attachEventBroker, artPathLifecycleEvents::detachEventBroker),
            bind(aliasLifecycleEvents::attachEventBroker, aliasLifecycleEvents::detachEventBroker),
            bind(glueLifecycleEvents::attachEventBroker, glueLifecycleEvents::detachEventBroker),
            bind(
                    authoringTransactionLifecycleEvents::attachEventBroker,
                    authoringTransactionLifecycleEvents::detachEventBroker),
            bind(physicsSettingsLifecycleEvents::attachEventBroker, physicsSettingsLifecycleEvents::detachEventBroker),
            bind(
                    physicsSimulatorLifecycleEvents::attachEventBroker,
                    physicsSimulatorLifecycleEvents::detachEventBroker),
            bind(physicsBakeLifecycleEvents::attachEventBroker, physicsBakeLifecycleEvents::detachEventBroker),
            bind(modelTemplateLifecycleEvents::attachEventBroker, modelTemplateLifecycleEvents::detachEventBroker),
            bind(meshEditLifecycleEvents::attachEventBroker, meshEditLifecycleEvents::detachEventBroker),
            bind(mirrorRelationLifecycleEvents::attachEventBroker, mirrorRelationLifecycleEvents::detachEventBroker),
            bind(deformBrushLifecycleEvents::attachEventBroker, deformBrushLifecycleEvents::detachEventBroker),
            bind(modelingGuideLifecycleEvents::attachEventBroker, modelingGuideLifecycleEvents::detachEventBroker),
            bind(artMeshMirrorLifecycleEvents::attachEventBroker, artMeshMirrorLifecycleEvents::detachEventBroker),
            bind(
                    modelingTempSnapshotLifecycleEvents::attachEventBroker,
                    modelingTempSnapshotLifecycleEvents::detachEventBroker),
            bind(modelingSoloLifecycleEvents::attachEventBroker, modelingSoloLifecycleEvents::detachEventBroker),
            bind(modelingCommandLifecycleEvents::attachEventBroker, modelingCommandLifecycleEvents::detachEventBroker),
            bind(
                    psdTextureReplaceLifecycleEvents::attachEventBroker,
                    psdTextureReplaceLifecycleEvents::detachEventBroker),
            bind(modelImageLifecycleEvents::attachEventBroker, modelImageLifecycleEvents::detachEventBroker),
            bind(
                    animationResourceLifecycleEvents::attachEventBroker,
                    animationResourceLifecycleEvents::detachEventBroker),
            bind(
                    animationParameterBookmarkLifecycleEvents::attachEventBroker,
                    animationParameterBookmarkLifecycleEvents::detachEventBroker),
            bind(
                    animationParameterGroupLifecycleEvents::attachEventBroker,
                    animationParameterGroupLifecycleEvents::detachEventBroker),
            bind(shapeCopyPasteLifecycleEvents::attachEventBroker, shapeCopyPasteLifecycleEvents::detachEventBroker),
            bind(
                    parameterStructureLifecycleEvents::attachEventBroker,
                    parameterStructureLifecycleEvents::detachEventBroker),
            bind(
                    parameterControllerLifecycleEvents::attachEventBroker,
                    parameterControllerLifecycleEvents::detachEventBroker));
    private final dev.turboism.ui.host.RuntimeHostInputActivityPublisher hostInputActivityPublisher =
            new dev.turboism.ui.host.RuntimeHostInputActivityPublisher();
    private final RuntimeEditorUiHostLifecycle editorUiLifecycle = new RuntimeEditorUiHostLifecycle();
    private final EditorUiContributionAuthority editorUiContributions =
            new EditorUiContributionAuthority(editorUiLifecycle);
    private final RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation =
            new RuntimeEmbeddedPanelActivationCoordinator();
    private final dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance =
            new dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator();
    private final RuntimeEditorUiActionRouter editorUiActionRouter = new RuntimeEditorUiActionRouter();
    private final EditorUiPluginResourceRegistry editorUiPluginResources = new EditorUiPluginResourceRegistry();
    private final DynamicAppearanceHostProvider dynamicAppearance = new DynamicAppearanceHostProvider();
    private final AppearanceCoordinator appearanceCoordinator = new AppearanceCoordinator(dynamicAppearance);
    private final dev.turboism.ui.table.SceneTableHostOperations sceneTableHost =
            new dev.turboism.ui.table.SceneTableHostOperations();
    private final dev.turboism.ui.table.RuntimeSceneTableService sceneTable = sceneTableHost.service();
    private final PaletteAppearanceCoordinator paletteAppearanceCoordinator = new PaletteAppearanceCoordinator();
    private final dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator partsTreeCustomObjects =
            new dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator();
    private final dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator deformerTreeCustomObjects =
            new dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator();
    private final dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinator mirrorRelations =
            new dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinator();
    private final dev.turboism.ui.palette.PaletteSurfaceCoordinator paletteSurfaceCoordinator =
            new dev.turboism.ui.palette.PaletteSurfaceCoordinator(editorUiPluginResources);
    private final dev.turboism.sdk.runtime.CubismLogService cubismLog =
            new dev.turboism.adapter.cubism.service.log.CubismLogServiceHost();
    private final dev.turboism.ui.workspace.WorkspaceCoordinator workspaceCoordinator =
            new dev.turboism.ui.workspace.WorkspaceCoordinator();
    private final Object eventBrokerLock = new Object();
    private final List<Registration> staticCacheSubscriptions = new java.util.ArrayList<>();
    private Registration editorStartupIngressRetry;
    private Registration editorUiReadyIngressRetry;
    private Registration parameterRowSelectionBrokerBinding;
    private RuntimeEventBroker attachedEventBroker;

    /**
     * @param textureAtlasSelectionPersistence persistent store for the runtime-owned texture-atlas
     *     automatic-layout selection; null keeps the selection in memory only
     */
    HostSessionCoordinators(
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection.Persistence
                    textureAtlasSelectionPersistence,
            final Supplier<Locale> effectiveLocale,
            final Consumer<String> recentPreviewDiagnosticSink) {
        this.dynamic = new DynamicRuntimeHostAdapters(recentPreviewDiagnosticSink);
        this.modelAppearanceSource =
                PluginScopedCubismModelAccess.appearanceSource(dynamic.view().projectWorkspace(), dynamicModelAccess);
        this.physicsEditorCoordinator = new PhysicsEditorCoordinator(
                previewSurfaces, Objects.requireNonNull(effectiveLocale, "effectiveLocale"), this::activeModelId);
        this.textureAtlasSelection = new dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection(
                textureAtlasSelectionPersistence);
        this.textureAtlasAlgorithms.bindSelection(textureAtlasSelection);
        this.textureAtlasAutoLayoutDispatch =
                new dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutDispatcher(
                        textureAtlasAlgorithms,
                        textureAtlasSelection,
                        runtimeTextureAtlasLayouts(),
                        textureAtlasLayouts.lifecycleEvents());
        editorObjectLifecycle.semantic().addLegacyHookChangeListener(nativeEditIngress::refreshDemand);
        editorObjectLifecycle.drawable().addLegacyHookChangeListener(nativeEditIngress::refreshDemand);
        editorObjectLifecycle.deformer().addLegacyHookChangeListener(nativeEditIngress::refreshDemand);
        partLifecycle.addLegacyHookChangeListener(nativeEditIngress::refreshDemand);
        modelingToolCoordinator.setViewActivatedObserver(modelingSoloCoordinator::onViewActivated);
        attachEventBroker(RuntimeEventBroker.synchronousOnly());
    }

    /** Attaches the session {@link RuntimeEventBroker} to all coordinators, cleanup hooks, and selection signals. */
    void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new java.util.ArrayList<>();
        synchronized (eventBrokerLock) {
            if (attachedEventBroker == target) {
                return;
            }
            attachedEventBroker = target;
            projectFileLifecycle.attachEventBroker(target);
            textureAtlasLayouts.attachEventBroker(target);
            editorLifecycleEvents.attachEventBroker(target);
            editorUiLifecycle.attachEventBroker(target);
            hostInputActivityPublisher.attachEventBroker(target);
            editorUiActionRouter.attachEventBroker(target);
            hostViewPanels.attachEventBroker(target);
            textureAtlasEditorUi.attachEventBroker(target);
            nativeEditIngress.attachEventBroker(target);
            paletteAppearanceCoordinator.attachEventBroker(target);
            workspaceCoordinator.attachEventBroker(target);
            partsTreeCustomObjects.attachEventBroker(target);
            deformerTreeCustomObjects.attachEventBroker(target);
            mirrorRelations.attachEventBroker(target);
            physicsEditorCoordinator.attachEventBroker(target);
            temporaryDeformCoordinator.attachEventBroker(target);
            modelingToolCoordinator.attachEventBroker(target);
            modelingSoloCoordinator.attachEventBroker(target);
            meshToolCoordinator.attachEventBroker(target);
            for (LifecyclePublisherBinding binding : lifecycleEventPublishers) {
                binding.attach().accept(target);
            }
            dynamicModelAccess.attachEventBroker(target);

            if (editorStartupIngressRetry != null) {
                previousRegistrations.add(editorStartupIngressRetry);
            }
            if (editorUiReadyIngressRetry != null) {
                previousRegistrations.add(editorUiReadyIngressRetry);
            }
            final PluginEventOwnerKey ingressOwner = target.pluginOwner("turboism.runtime.native-edit-ingress-retry");
            editorStartupIngressRetry = target.subscribeInternal(
                    ingressOwner,
                    EditorStartupEvent.Before.class,
                    EventPriority.NORMAL,
                    ignored -> nativeEditIngress.retryBinding());
            editorUiReadyIngressRetry = target.subscribeInternal(
                    ingressOwner, RuntimeEditorUiHostLifecycle.SnapshotEvent.class, EventPriority.NORMAL, event -> {
                        if (event.source() == editorUiLifecycle
                                && event.snapshot().state() == EditorUiHostSnapshot.State.READY) {
                            nativeEditIngress.retryBinding();
                        }
                    });

            previousRegistrations.addAll(staticCacheSubscriptions);
            staticCacheSubscriptions.clear();
            final PluginEventOwnerKey cacheOwner = target.pluginOwner("turboism.runtime.static-bridge-cache-cleanup");
            staticCacheSubscriptions.add(target.subscribeInternal(
                    cacheOwner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, event -> {
                        if (isSuccessfulModelClose(event)) {
                            dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasCacheReuseDelegate
                                    .releaseRetainedOutputs();
                        }
                    }));
            staticCacheSubscriptions.add(target.subscribeInternal(
                    cacheOwner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, event -> {
                        if (isSuccessfulModelClose(event)) {
                            dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderBridge
                                    .releaseRetainedState();
                        }
                    }));
            staticCacheSubscriptions.add(target.subscribeInternal(
                    cacheOwner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, event -> {
                        if (isSuccessfulModelClose(event)) {
                            dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintBridge
                                    .releaseRetainedState();
                        }
                    }));
            staticCacheSubscriptions.add(target.subscribeInternal(
                    cacheOwner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, event -> {
                        if (isSuccessfulModelClose(event)) {
                            dev.turboism.adapter.cubism.optimization.modelopen.ModelOpenFlowBridge.onDocumentClosed();
                        }
                    }));

            final Registration previousSelectionBinding = parameterRowSelectionBrokerBinding;
            parameterRowSelectionBrokerBinding =
                    dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowSelectionSignals.attachEventBroker(
                            target);
            if (previousSelectionBinding != null) {
                previousRegistrations.add(previousSelectionBinding);
            }
            staticCacheSubscriptions.add(
                    dev.turboism.adapter.cubism.editor.ow.NativeOwPreviewBridge.attachEventBroker(target)::close);
            staticCacheSubscriptions.add(
                    dev.turboism.adapter.cubism.mesh.NativeMeshToolSessionBridge.attachEventBroker(target)::close);
            staticCacheSubscriptions.add(dev.turboism.adapter.cubism.guide.RuntimeModelingGuideState.shared()
                    .attachEventBroker(target));
            staticCacheSubscriptions.add(dev.turboism.ui.panel.PanelCollapsibleContentCoordinator.shared()
                    .attachEventBroker(target));
            staticCacheSubscriptions.add(dev.turboism.ui.panel.ChartDataRegistry.attachEventBroker(target));
            staticCacheSubscriptions.add(sceneTableHost.attachEventBroker(target));
            staticCacheSubscriptions.add(paletteSurfaceCoordinator.attachEventBroker(target));
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents editSessionLifecycleEvents() {
        return editSessionLifecycleEvents;
    }

    dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents() {
        return modelObjectLifecycleEvents;
    }

    void bindArtPathAliasGlueLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess editorAccess) {
        editorAccess.bindArtPathAliasGlueLifecycleEvents(
                artPathLifecycleEvents, aliasLifecycleEvents, glueLifecycleEvents);
    }

    AuthoringTransactionLifecycleEvents authoringTransactionLifecycleEvents() {
        return authoringTransactionLifecycleEvents;
    }

    PhysicsSettingsLifecycleEvents physicsSettingsLifecycleEvents() {
        return physicsSettingsLifecycleEvents;
    }

    PhysicsSimulatorLifecycleEvents physicsSimulatorLifecycleEvents() {
        return physicsSimulatorLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents physicsBakeLifecycleEvents() {
        return physicsBakeLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents modelTemplateLifecycleEvents() {
        return modelTemplateLifecycleEvents;
    }

    dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents() {
        return meshEditLifecycleEvents;
    }

    dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents() {
        return mirrorRelationLifecycleEvents;
    }

    dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents() {
        return deformBrushLifecycleEvents;
    }

    dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents() {
        return modelingGuideLifecycleEvents;
    }

    dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents() {
        return artMeshMirrorLifecycleEvents;
    }

    ModelingTempSnapshotLifecycleEvents modelingTempSnapshotLifecycleEvents() {
        return modelingTempSnapshotLifecycleEvents;
    }

    dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents() {
        return modelingSoloLifecycleEvents;
    }

    dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents modelingCommandLifecycleEvents() {
        return modelingCommandLifecycleEvents;
    }

    PsdTextureReplaceLifecycleEvents psdTextureReplaceLifecycleEvents() {
        return psdTextureReplaceLifecycleEvents;
    }

    ModelImageLifecycleEvents modelImageLifecycleEvents() {
        return modelImageLifecycleEvents;
    }

    AnimationResourceLifecycleEvents animationResourceLifecycleEvents() {
        return animationResourceLifecycleEvents;
    }

    AnimationParameterBookmarkLifecycleEvents animationParameterBookmarkLifecycleEvents() {
        return animationParameterBookmarkLifecycleEvents;
    }

    AnimationParameterGroupLifecycleEvents animationParameterGroupLifecycleEvents() {
        return animationParameterGroupLifecycleEvents;
    }

    ShapeCopyPasteLifecycleEvents shapeCopyPasteLifecycleEvents() {
        return shapeCopyPasteLifecycleEvents;
    }

    ParameterStructureLifecycleEvents parameterStructureLifecycleEvents() {
        return parameterStructureLifecycleEvents;
    }

    ParameterControllerLifecycleEvents parameterControllerLifecycleEvents() {
        return parameterControllerLifecycleEvents;
    }

    private static boolean isSuccessfulModelClose(final ProjectFileLifecycleEvent.After event) {
        final ProjectFileOperationResult result = event.result();
        return result.succeeded()
                && result.request().operation() == ProjectFileOperationType.CLOSE
                && result.content()
                        .filter(content -> content.kind() == ProjectContentKind.MODEL)
                        .isPresent();
    }

    private boolean hasLegacyHistoryOrLifecycleHooks() {
        return editorObjectLifecycle.semantic().hasLegacyHooks()
                || editorObjectLifecycle.drawable().hasLegacyHooks()
                || editorObjectLifecycle.deformer().hasLegacyHooks()
                || partLifecycle.hasLegacyHooks();
    }

    private java.util.Optional<String> activeModelId() {
        if (!dynamicModelAccess.isAvailable()) {
            return java.util.Optional.empty();
        }
        try {
            return java.util.Optional.ofNullable(
                    dynamicModelAccess.active().id().value());
        } catch (RuntimeException ignored) {
            return java.util.Optional.empty();
        }
    }

    DynamicRuntimeHostAdapters dynamic() {
        return dynamic;
    }

    DynamicCubismModelAccess dynamicModelAccess() {
        return dynamicModelAccess;
    }

    HostSnapshotSource modelAppearanceSource() {
        return modelAppearanceSource;
    }

    DynamicCoreRuntimeInfo dynamicCoreRuntime() {
        return dynamicCoreRuntime;
    }

    DynamicEditorCommandAdapter dynamicEditorCommands() {
        return dynamicEditorCommands;
    }

    DynamicExternalAppLinkService dynamicExternalAppLink() {
        return dynamicExternalAppLink;
    }

    DynamicShapeCopyPasteService dynamicShapeCopyPaste() {
        return dynamicShapeCopyPaste;
    }

    DynamicDeformBrushService dynamicDeformBrush() {
        return dynamicDeformBrush;
    }

    DynamicModelingTempSnapshotService dynamicTempSnapshots() {
        return dynamicTempSnapshots;
    }

    RuntimeEventBroker currentEventBroker() {
        synchronized (eventBrokerLock) {
            return attachedEventBroker;
        }
    }

    void publishExternalAppLinkStateChanged(
            final dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent event) {
        final RuntimeEventBroker broker = currentEventBroker();
        if (broker != null && event != null) {
            broker.publishRuntime(event);
        }
    }

    ParameterLifecycleCoordinator parameterLifecycle() {
        return parameterLifecycle;
    }

    PartLifecycleCoordinator partLifecycle() {
        return partLifecycle;
    }

    TextureAtlasLayoutCoordinator textureAtlasLayouts() {
        return textureAtlasLayouts;
    }

    dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator textureAtlasNativeInvocations() {
        return textureAtlasNativeInvocations;
    }

    dev.turboism.ui.panel.RuntimeHostViewPanelRegistry hostViewPanels() {
        return hostViewPanels;
    }

    dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi() {
        return textureAtlasEditorUi;
    }

    dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession textureAtlasEditorSession() {
        return textureAtlasEditorSession;
    }

    dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms() {
        return textureAtlasAlgorithms;
    }

    dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection textureAtlasSelection() {
        return textureAtlasSelection;
    }

    java.util.function.BooleanSupplier textureAtlasAutoLayoutDispatch() {
        return textureAtlasAutoLayoutDispatch.callback();
    }

    EditorObjectLifecycleCoordinator editorObjectLifecycle() {
        return editorObjectLifecycle;
    }

    dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession nativeEditIngress() {
        return nativeEditIngress;
    }

    ProjectFileLifecycleCoordinator projectFileLifecycle() {
        return projectFileLifecycle;
    }

    EditorLifecycleCoordinator editorLifecycleEvents() {
        return editorLifecycleEvents;
    }

    dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry previewSurfaces() {
        return previewSurfaces;
    }

    PhysicsEditorCoordinator physicsEditorCoordinator() {
        return physicsEditorCoordinator;
    }

    dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorAxisService meshMirrorAxisService() {
        return meshMirrorAxisService;
    }

    dev.turboism.adapter.cubism.mesh.RuntimeMeshEditUiService meshEditUiService() {
        return meshEditUiService;
    }

    dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator() {
        return meshToolCoordinator;
    }

    dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator() {
        return modelingToolCoordinator;
    }

    dev.turboism.adapter.cubism.modeling.ModelingSoloCoordinator modelingSoloCoordinator() {
        return modelingSoloCoordinator;
    }

    dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator temporaryDeformCoordinator() {
        return temporaryDeformCoordinator;
    }

    RuntimeEditorUiHostLifecycle editorUiLifecycle() {
        return editorUiLifecycle;
    }

    EditorUiContributionAuthority editorUiContributions() {
        return editorUiContributions;
    }

    RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation() {
        return embeddedPanelActivation;
    }

    dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance() {
        return dockMaintenance;
    }

    RuntimeEditorUiActionRouter editorUiActionRouter() {
        return editorUiActionRouter;
    }

    EditorUiPluginResourceRegistry editorUiPluginResources() {
        return editorUiPluginResources;
    }

    DynamicAppearanceHostProvider dynamicAppearance() {
        return dynamicAppearance;
    }

    AppearanceCoordinator appearanceCoordinator() {
        return appearanceCoordinator;
    }

    dev.turboism.ui.table.SceneTableHostOperations sceneTableHost() {
        return sceneTableHost;
    }

    dev.turboism.ui.table.RuntimeSceneTableService sceneTable() {
        return sceneTable;
    }

    PaletteAppearanceCoordinator paletteAppearanceCoordinator() {
        return paletteAppearanceCoordinator;
    }

    dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator partsTreeCustomObjects() {
        return partsTreeCustomObjects;
    }

    dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator deformerTreeCustomObjects() {
        return deformerTreeCustomObjects;
    }

    dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinator mirrorRelations() {
        return mirrorRelations;
    }

    dev.turboism.ui.palette.PaletteSurfaceCoordinator paletteSurfaceCoordinator() {
        return paletteSurfaceCoordinator;
    }

    dev.turboism.sdk.runtime.CubismLogService cubismLog() {
        return cubismLog;
    }

    dev.turboism.ui.workspace.WorkspaceCoordinator workspaceCoordinator() {
        return workspaceCoordinator;
    }

    /**
     * Drops every surface binding the previous connection installed while keeping the coordinators
     * alive. Each step is idempotent, so a teardown that failed midway can run again.
     *
     * @return the first failure of the pass, or a successful outcome
     */
    Outcome detachHostSurfaces() {
        final StringBuilder timeline = new StringBuilder();
        final long[] mark = {System.nanoTime()};
        final long startedAt = mark[0];
        sceneTableHost.disconnect();
        recordDetachStep(timeline, mark, "sceneTable");
        dev.turboism.adapter.cubism.mesh.NativeMeshMirrorBridge.clearHostContext();
        recordDetachStep(timeline, mark, "meshMirror");
        mirrorRelations.disconnectNative();
        mirrorRelations.disconnectAuthoringWriter();
        recordDetachStep(timeline, mark, "mirrorRelations");
        textureAtlasEditorUi.deactivate();
        recordDetachStep(timeline, mark, "textureAtlasUi");
        nativeEditIngress.deactivate();
        recordDetachStep(timeline, mark, "nativeEditIngress");
        meshEditUiService.resetSession();
        recordDetachStep(timeline, mark, "meshEditUi");
        meshMirrorAxisService.resetSession();
        recordDetachStep(timeline, mark, "meshMirrorAxis");
        modelingToolCoordinator.disconnect();
        recordDetachStep(timeline, mark, "modelingTool");
        modelingSoloCoordinator.disconnect();
        recordDetachStep(timeline, mark, "modelingSolo");
        temporaryDeformCoordinator.disconnect();
        recordDetachStep(timeline, mark, "temporaryDeform");
        meshToolCoordinator.endSession();
        recordDetachStep(timeline, mark, "meshTool");
        final long surfacesMillis = (System.nanoTime() - startedAt) / 1_000_000L;
        logDetachTimeline("Host surface detach timeline:" + timeline + " totalMs=" + surfacesMillis, surfacesMillis);
        return Outcome.success();
    }

    /** Reports a detach pass; a pass shorter than the threshold stays at DEBUG. */
    private static void logDetachTimeline(final String message, final long totalMillis) {
        if (totalMillis >= SLOW_DETACH_MILLIS) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info("host-bind", message);
        } else {
            dev.turboism.runtime.log.RuntimeDiagnostics.debug("host-bind", message);
        }
    }

    private static void recordDetachStep(final StringBuilder timeline, final long[] mark, final String step) {
        final long now = System.nanoTime();
        timeline.append(' ').append(step).append('=').append((now - mark[0]) / 1_000_000L);
        mark[0] = now;
    }

    /**
     * Retires every coordinator binding the previous connection supplied, keeping the coordinators
     * themselves alive for the next connection.
     *
     * <p>The dynamic adapter publication is deactivated last, after every reader of it stopped
     * receiving new bindings.</p>
     *
     * @return the first failure of the pass, or a successful outcome
     */
    Outcome detachHostBindings() {
        final StringBuilder timeline = new StringBuilder();
        final long[] mark = {System.nanoTime()};
        paletteSurfaceCoordinator.clearParameterRowsResolver();
        paletteSurfaceCoordinator.clearControlAppearanceResolver();
        paletteSurfaceCoordinator.clearNativeIconResolver();
        paletteAppearanceCoordinator.clearNativeIconResolver();
        paletteAppearanceCoordinator.clearParameterRowSource();
        paletteAppearanceCoordinator.clearParameterEditorSource();
        dynamicAppearance.deactivate();
        paletteAppearanceCoordinator.invalidate();
        dynamicModelAccess.deactivate();
        dynamicCoreRuntime.deactivate();
        textureAtlasLayouts.deactivate();
        textureAtlasNativeInvocations.deactivate();
        editorObjectLifecycle.clipboardEvents().deactivate();
        dynamicEditorCommands.deactivate();
        dynamicExternalAppLink.deactivate();
        dynamicShapeCopyPaste.deactivate();
        dynamicDeformBrush.deactivate();
        dynamicTempSnapshots.deactivate();
        final Outcome outcome = Outcome.attempt(dynamic::deactivate);
        recordDetachStep(timeline, mark, "bindings");
        final long bindingsMillis = (System.nanoTime() - mark[0]) / 1_000_000L;
        logDetachTimeline("Host binding detach timeline:" + timeline + " totalMs=" + bindingsMillis, bindingsMillis);
        return outcome;
    }

    /**
     * Closes every coordinator this session owns, collecting failures so the first throwing
     * coordinator cannot truncate the chain or skip the terminal commit.
     *
     * @param extraSteps session-supplied steps appended after the owned chain
     * @return the first failure of the pass, or a successful outcome
     */
    Outcome closeAll(final List<AutoCloseable> extraSteps) {
        Outcome outcome = Outcome.success();
        outcome = outcome.combine(Outcome.attempt(this::closeEventBrokerBindings));
        outcome = outcome.combine(Outcome.attempt(dynamicModelAccess::close));
        outcome = outcome.combine(Outcome.attempt(appearanceCoordinator::close));
        outcome = outcome.combine(Outcome.attempt(paletteAppearanceCoordinator::close));
        outcome = outcome.combine(Outcome.attempt(partsTreeCustomObjects::close));
        outcome = outcome.combine(Outcome.attempt(deformerTreeCustomObjects::close));
        outcome = outcome.combine(Outcome.attempt(mirrorRelations::close));
        outcome = outcome.combine(Outcome.attempt(paletteSurfaceCoordinator::close));
        // Scene-table teardown runs exactly once, inside release().
        if (cubismLog instanceof dev.turboism.adapter.cubism.service.log.CubismLogServiceHost host) {
            outcome = outcome.combine(Outcome.attempt(host::close));
        }
        outcome = outcome.combine(Outcome.attempt(workspaceCoordinator::close));
        outcome = outcome.combine(Outcome.attempt(physicsEditorCoordinator::close));
        outcome = outcome.combine(Outcome.attempt(editorLifecycleEvents::close));
        outcome = outcome.combine(Outcome.attempt(projectFileLifecycle::close));
        outcome = outcome.combine(Outcome.attempt(editorObjectLifecycle::close));
        outcome = outcome.combine(Outcome.attempt(nativeEditIngress::close));
        outcome = outcome.combine(Outcome.attempt(partLifecycle::close));
        outcome = outcome.combine(Outcome.attempt(textureAtlasLayouts::close));
        outcome = outcome.combine(Outcome.attempt(textureAtlasNativeInvocations::close));
        outcome = outcome.combine(Outcome.attempt(textureAtlasEditorUi::close));
        outcome = outcome.combine(Outcome.attempt(hostViewPanels::close));
        outcome = outcome.combine(Outcome.attempt(previewSurfaces::close));
        outcome = outcome.combine(Outcome.attempt(parameterLifecycle::close));
        outcome = outcome.combine(Outcome.attempt(meshEditUiService::resetSession));
        outcome = outcome.combine(Outcome.attempt(meshMirrorAxisService::resetSession));
        outcome = outcome.combine(Outcome.attempt(modelingToolCoordinator::close));
        outcome = outcome.combine(Outcome.attempt(modelingSoloCoordinator::close));
        outcome = outcome.combine(Outcome.attempt(temporaryDeformCoordinator::close));
        outcome = outcome.combine(Outcome.attempt(meshToolCoordinator::close));
        outcome = outcome.combine(Outcome.attempt(editorUiPluginResources::close));
        outcome = outcome.combine(Outcome.attempt(editorUiActionRouter::close));
        outcome = outcome.combine(Outcome.attempt(embeddedPanelActivation::close));
        outcome = outcome.combine(Outcome.attempt(editorUiContributions::close));
        outcome = outcome.combine(Outcome.attempt(editorUiLifecycle::close));
        for (final AutoCloseable step : extraSteps) {
            outcome = outcome.combine(Outcome.attempt(step));
        }
        return outcome;
    }

    /**
     * Runtime-privileged texture-atlas layout service for the native-entry dispatcher.
     * It shares this session's coordinator and native-invocation scope so dispatch takes
     * exactly the plugin-facing snapshot/apply path (validation, handled flag, Undo),
     * gated by a fixed runtime grant rather than any plugin's permissions.
     */
    private dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService runtimeTextureAtlasLayouts() {
        final List<dev.turboism.sdk.permission.PluginPermission> grants = List.of(
                runtimeAtlasPermission(
                        dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService.READ_PERMISSION),
                runtimeAtlasPermission(
                        dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService.WRITE_PERMISSION));
        return new dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService(
                textureAtlasLayouts,
                new dev.turboism.permissions.CubismPermissionGate(
                        RUNTIME_GRANT_OWNER, grants, ignored -> {}, java.time.Clock.systemUTC()),
                textureAtlasNativeInvocations);
    }

    private static dev.turboism.sdk.permission.PluginPermission runtimeAtlasPermission(final String id) {
        return new RuntimeAtlasPermission(id, RUNTIME_GRANT_SCOPE, RUNTIME_GRANT_REASON);
    }

    private record RuntimeAtlasPermission(String id, String scope, String reason)
            implements dev.turboism.sdk.permission.PluginPermission {}

    private void closeEventBrokerBindings() {
        final List<Registration> toClose = new java.util.ArrayList<>();
        synchronized (eventBrokerLock) {
            toClose.addAll(staticCacheSubscriptions);
            staticCacheSubscriptions.clear();
            if (editorStartupIngressRetry != null) {
                toClose.add(editorStartupIngressRetry);
                editorStartupIngressRetry = null;
            }
            if (editorUiReadyIngressRetry != null) {
                toClose.add(editorUiReadyIngressRetry);
                editorUiReadyIngressRetry = null;
            }
            if (parameterRowSelectionBrokerBinding != null) {
                toClose.add(parameterRowSelectionBrokerBinding);
                parameterRowSelectionBrokerBinding = null;
            }
            attachedEventBroker = null;
            hostInputActivityPublisher.detachEventBroker();
            for (LifecyclePublisherBinding binding : lifecycleEventPublishers) {
                binding.detach().run();
            }
        }
        for (Registration registration : toClose) {
            registration.close();
        }
    }

    private static LifecyclePublisherBinding bind(final Consumer<RuntimeEventBroker> attach, final Runnable detach) {
        return new LifecyclePublisherBinding(attach, detach);
    }

    private record LifecyclePublisherBinding(Consumer<RuntimeEventBroker> attach, Runnable detach) {}

    /**
     * First failure of one fault-tolerant cleanup pass.
     *
     * <p>A pass must attempt every stage even after one stage failed, so it cannot stop at the
     * first throw. Each later failure is attached as a suppressed exception of the first one, which
     * keeps the full cause chain observable while one value still answers whether the pass
     * succeeded.</p>
     *
     * @param failure the first failure of the pass, or null when every stage succeeded
     */
    record Outcome(Throwable failure) {

        /** @return the outcome of a pass in which every stage succeeded */
        static Outcome success() {
            return new Outcome(null);
        }

        /**
         * @param failure the failure to record; never null
         * @return the outcome of a pass with one failed stage
         */
        static Outcome failed(final Throwable failure) {
            return new Outcome(java.util.Objects.requireNonNull(failure, "failure"));
        }

        /**
         * Runs one cleanup stage and classifies its failure.
         *
         * @param step the stage to run; a fatal JVM condition propagates instead of being collected
         * @return the outcome of this stage
         */
        static Outcome attempt(final AutoCloseable step) {
            try {
                step.close();
                return success();
            } catch (Throwable throwable) {
                dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(throwable);
                return failed(throwable);
            }
        }

        /** @return true when no stage of this pass failed */
        boolean succeeded() {
            return failure == null;
        }

        /**
         * Merges another stage outcome into this one, so the first failure stays primary.
         *
         * @param other the outcome of a stage that ran after this one
         * @return the merged outcome
         */
        Outcome combine(final Outcome other) {
            if (succeeded() || other.succeeded()) {
                return succeeded() ? other : this;
            }
            if (failure != other.failure) {
                failure.addSuppressed(other.failure);
            }
            return this;
        }
    }
}
