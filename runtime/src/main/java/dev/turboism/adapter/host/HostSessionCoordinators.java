package dev.turboism.adapter.host;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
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
    /**
     * Observes edits the Cubism user interface performed, which never enter the Turboism facade.
     * The listener itself only signals this session; every host read and publication is posted to
     * the editor event thread, so nothing runs inside the host's undo admission. A native edit
     * start observed at the {@code beginEdit} hook is published on the same drain, so one native
     * action reports its start before its confirmed operation.
     */
    private final dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession nativeEditIngress =
            new dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession(
                    dev.turboism.adapter.cubism.editor.history.NativeEditIngress.Publisher.of(
                            editorObjectLifecycle.semantic()::publishObserved,
                            SemanticOperationLifecycleCoordinator::isActiveOnCurrentThread),
                    editorObjectLifecycle.semantic()::publishObservedStart,
                    javax.swing.SwingUtilities::invokeLater,
                    editorObjectLifecycle.historyEvents(),
                    new dev.turboism.adapter.cubism.lifecycle.NativeHistoryObjectStatePublisher(
                            editorObjectLifecycle.drawable(), editorObjectLifecycle.deformer(), partLifecycle)::publish,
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
    private final dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents
            authoringTransactionLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents
            physicsSettingsLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents();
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
    private final dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents
            modelingTempSnapshotLifecycleEvents =
                    new dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents
            psdTextureReplaceLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents
            animationResourceLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.transaction.AnimationTimelineLifecycleEvents
            animationTimelineLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.transaction.AnimationTimelineLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.transaction.AnimationBakeLifecycleEvents
            animationBakeLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.transaction.AnimationBakeLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents
            animationParameterGroupLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents();
    private final dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents
            shapeCopyPasteLifecycleEvents =
                    new dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents
            parameterStructureLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents
            parameterControllerLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents();
    private final List<LifecyclePublisherBinding> lifecycleEventPublishers = List.of(
            new LifecyclePublisherBinding(
                    editSessionLifecycleEvents::attachEventBroker, editSessionLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    modelObjectLifecycleEvents::attachEventBroker, modelObjectLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    authoringTransactionLifecycleEvents::attachEventBroker,
                    authoringTransactionLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    physicsSettingsLifecycleEvents::attachEventBroker,
                    physicsSettingsLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    physicsBakeLifecycleEvents::attachEventBroker, physicsBakeLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    modelTemplateLifecycleEvents::attachEventBroker, modelTemplateLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    meshEditLifecycleEvents::attachEventBroker, meshEditLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    mirrorRelationLifecycleEvents::attachEventBroker, mirrorRelationLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    deformBrushLifecycleEvents::attachEventBroker, deformBrushLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    modelingGuideLifecycleEvents::attachEventBroker, modelingGuideLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    artMeshMirrorLifecycleEvents::attachEventBroker, artMeshMirrorLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    modelingTempSnapshotLifecycleEvents::attachEventBroker,
                    modelingTempSnapshotLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    modelingSoloLifecycleEvents::attachEventBroker, modelingSoloLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    modelingCommandLifecycleEvents::attachEventBroker,
                    modelingCommandLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    psdTextureReplaceLifecycleEvents::attachEventBroker,
                    psdTextureReplaceLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    animationResourceLifecycleEvents::attachEventBroker,
                    animationResourceLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    animationTimelineLifecycleEvents::attachEventBroker,
                    animationTimelineLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    animationBakeLifecycleEvents::attachEventBroker, animationBakeLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    animationParameterBookmarkLifecycleEvents::attachEventBroker,
                    animationParameterBookmarkLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    animationParameterGroupLifecycleEvents::attachEventBroker,
                    animationParameterGroupLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    shapeCopyPasteLifecycleEvents::attachEventBroker, shapeCopyPasteLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    parameterStructureLifecycleEvents::attachEventBroker,
                    parameterStructureLifecycleEvents::detachEventBroker),
            new LifecyclePublisherBinding(
                    parameterControllerLifecycleEvents::attachEventBroker,
                    parameterControllerLifecycleEvents::detachEventBroker));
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

    /**
     * Attaches the session {@link RuntimeEventBroker} to all session-owned lifecycle coordinators,
     * self-subscribing document-cleanup components, static bridge cache releasers, and the
     * parameter-row selection signal channel.
     */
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

            collectAndClear(previousRegistrations, editorStartupIngressRetry);
            collectAndClear(previousRegistrations, editorUiReadyIngressRetry);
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
            subscribeModelCloseCleanup(
                    target,
                    cacheOwner,
                    dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasCacheReuseDelegate
                            ::releaseRetainedOutputs);
            subscribeModelCloseCleanup(
                    target,
                    cacheOwner,
                    dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderBridge
                            ::releaseRetainedState);
            subscribeModelCloseCleanup(
                    target,
                    cacheOwner,
                    dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintBridge::releaseRetainedState);
            subscribeModelCloseCleanup(
                    target,
                    cacheOwner,
                    dev.turboism.adapter.cubism.optimization.modelopen.ModelOpenFlowBridge::onDocumentClosed);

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

    dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents
            authoringTransactionLifecycleEvents() {
        return authoringTransactionLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents physicsSettingsLifecycleEvents() {
        return physicsSettingsLifecycleEvents;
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

    dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents modelingTempSnapshotLifecycleEvents() {
        return modelingTempSnapshotLifecycleEvents;
    }

    dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents() {
        return modelingSoloLifecycleEvents;
    }

    dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents modelingCommandLifecycleEvents() {
        return modelingCommandLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents psdTextureReplaceLifecycleEvents() {
        return psdTextureReplaceLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents animationResourceLifecycleEvents() {
        return animationResourceLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.transaction.AnimationTimelineLifecycleEvents animationTimelineLifecycleEvents() {
        return animationTimelineLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.transaction.AnimationBakeLifecycleEvents animationBakeLifecycleEvents() {
        return animationBakeLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents() {
        return animationParameterBookmarkLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents
            animationParameterGroupLifecycleEvents() {
        return animationParameterGroupLifecycleEvents;
    }

    dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents shapeCopyPasteLifecycleEvents() {
        return shapeCopyPasteLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents parameterStructureLifecycleEvents() {
        return parameterStructureLifecycleEvents;
    }

    dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents parameterControllerLifecycleEvents() {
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
        runDetachStep(timeline, mark, "sceneTable", sceneTableHost::disconnect);
        dev.turboism.adapter.cubism.mesh.NativeMeshMirrorBridge.clearHostContext();
        recordDetachStep(timeline, mark, "meshMirror");
        mirrorRelations.disconnectNative();
        mirrorRelations.disconnectAuthoringWriter();
        recordDetachStep(timeline, mark, "mirrorRelations");
        runDetachStep(timeline, mark, "textureAtlasUi", textureAtlasEditorUi::deactivate);
        runDetachStep(timeline, mark, "nativeEditIngress", nativeEditIngress::deactivate);
        runDetachStep(timeline, mark, "meshEditUi", meshEditUiService::resetSession);
        runDetachStep(timeline, mark, "meshMirrorAxis", meshMirrorAxisService::resetSession);
        runDetachStep(timeline, mark, "modelingTool", modelingToolCoordinator::disconnect);
        runDetachStep(timeline, mark, "modelingSolo", modelingSoloCoordinator::disconnect);
        runDetachStep(timeline, mark, "temporaryDeform", temporaryDeformCoordinator::disconnect);
        runDetachStep(timeline, mark, "meshTool", meshToolCoordinator::endSession);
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

    private static void runDetachStep(
            final StringBuilder timeline, final long[] mark, final String step, final Runnable action) {
        action.run();
        recordDetachStep(timeline, mark, step);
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
                new RuntimeAtlasPermission(
                        dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService.READ_PERMISSION),
                new RuntimeAtlasPermission(
                        dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService.WRITE_PERMISSION));
        return new dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService(
                textureAtlasLayouts,
                new dev.turboism.permissions.CubismPermissionGate(
                        RUNTIME_GRANT_OWNER, grants, ignored -> {}, java.time.Clock.systemUTC()),
                textureAtlasNativeInvocations);
    }

    private record RuntimeAtlasPermission(String id) implements dev.turboism.sdk.permission.PluginPermission {
        @Override
        public String scope() {
            return RUNTIME_GRANT_SCOPE;
        }

        @Override
        public String reason() {
            return RUNTIME_GRANT_REASON;
        }
    }

    private void closeEventBrokerBindings() {
        final List<Registration> toClose = new java.util.ArrayList<>();
        synchronized (eventBrokerLock) {
            toClose.addAll(staticCacheSubscriptions);
            staticCacheSubscriptions.clear();
            editorStartupIngressRetry = collectAndClear(toClose, editorStartupIngressRetry);
            editorUiReadyIngressRetry = collectAndClear(toClose, editorUiReadyIngressRetry);
            parameterRowSelectionBrokerBinding = collectAndClear(toClose, parameterRowSelectionBrokerBinding);
            attachedEventBroker = null;
            for (LifecyclePublisherBinding binding : lifecycleEventPublishers) {
                binding.detach().run();
            }
        }
        for (Registration registration : toClose) {
            registration.close();
        }
    }

    private void subscribeModelCloseCleanup(
            final RuntimeEventBroker target, final PluginEventOwnerKey cacheOwner, final Runnable cleanup) {
        staticCacheSubscriptions.add(target.subscribeInternal(
                cacheOwner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, event -> {
                    if (isSuccessfulModelClose(event)) {
                        cleanup.run();
                    }
                }));
    }

    private static Registration collectAndClear(final List<Registration> target, final Registration registration) {
        if (registration != null) {
            target.add(registration);
        }
        return null;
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
            if (succeeded()) {
                return other;
            }
            if (other.succeeded()) {
                return this;
            }
            if (failure != other.failure) {
                failure.addSuppressed(other.failure);
            }
            return this;
        }
    }
}
