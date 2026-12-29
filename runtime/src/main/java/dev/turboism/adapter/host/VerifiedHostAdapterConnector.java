package dev.turboism.adapter.host;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.VerifiedRuntimeHostAdaptersFactory;
import dev.turboism.adapter.cubism.core.CoreVersionExpectation;
import dev.turboism.adapter.cubism.core.RuntimeCoreModelBackend;
import dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutProvider;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasLayoutProvider;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract;
import dev.turboism.core.runtime.UncheckedThrowableException;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.mapping.verification.BoundingBoxOverlayButtonVerificationManifest;
import dev.turboism.mapping.verification.CanvasOverlayVerificationManifest;
import dev.turboism.mapping.verification.EmbeddedPanelVerificationManifest;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.MainToolbarVerificationManifest;
import dev.turboism.mapping.verification.SliceContract;
import dev.turboism.mapping.verification.SliceRegistry;
import dev.turboism.mapping.verification.SliceResolverFactory;
import dev.turboism.mapping.verification.TopMenuVerificationManifest;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.ui.appearance.AppearanceHostProvider;
import dev.turboism.ui.appearance.FlatLafAppearanceHostProvider;
import dev.turboism.ui.appearance.SwingFlatLafHostOperations;
import dev.turboism.ui.contribution.EditorUiContributionProvider;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.menu.TopMenuContributionProvider;
import dev.turboism.ui.menu.VerifiedTopMenuHostOperations;
import dev.turboism.ui.overlay.BoundingBoxOverlayButtonContributionProvider;
import dev.turboism.ui.overlay.CanvasOverlayContributionProvider;
import dev.turboism.ui.overlay.VerifiedBoundingBoxOverlayButtonHostOperations;
import dev.turboism.ui.overlay.VerifiedCanvasOverlayHostOperations;
import dev.turboism.ui.panel.EmbeddedPanelContributionProvider;
import dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator;
import dev.turboism.ui.resource.CubismNativeIconResolver;
import dev.turboism.ui.resource.DisplayScaleSampler;
import dev.turboism.ui.resource.RuntimeUiResourceService;
import dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry;
import dev.turboism.ui.toolbar.HorizontalToolbarContributionProvider;
import dev.turboism.ui.toolbar.MainToolbarContributionProvider;
import dev.turboism.ui.toolbar.VerifiedHorizontalToolbarHostOperations;
import dev.turboism.ui.toolbar.VerifiedMainToolbarHostOperations;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations;
import dev.turboism.ui.toolbar.VerticalToolbarContributionProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import javax.swing.SwingUtilities;

/** Production connector pinned to the reviewed project/workspace verification trust root. */
final class VerifiedHostAdapterConnector implements HostAdapterConnector {

    static final String PANEL_ICON_ANCHOR_ALIAS = UiEmbeddedPanelAliases.APP_CONTROLLER_CLASS;

    private final VerifiedAdapterFactory factory;
    private final EditorResolverFactory editorResolverFactory;
    private final EditorAccessFactory editorAccessFactory;
    private final MainToolbarResolverFactory mainToolbarResolverFactory;
    private final EmbeddedPanelResolverFactory embeddedPanelResolverFactory;
    private final TopMenuResolverFactory topMenuResolverFactory;
    private final EditorFileCommandsResolverFactory editorFileCommandsResolverFactory;
    private final ControlAppearanceResolverFactory controlAppearanceResolverFactory;
    private final ExternalAppIntegrationResolverFactory externalAppIntegrationResolverFactory;
    private final EditorCommandResolverFactory editorCommandModelingResolverFactory;
    private final EditorCommandResolverFactory editorCommandAnimationResolverFactory;
    private final EditorCommandResolverFactory editorCommandExportResolverFactory;
    private final EditorCommandResolverFactory editorCommandExtendedResolverFactory;
    private final ShapeCopyPasteResolverFactory shapeCopyPasteResolverFactory;
    private final BoundingBoxOverlayResolverFactory boundingBoxOverlayResolverFactory;
    private final CanvasOverlayResolverFactory canvasOverlayResolverFactory;
    private final EditorUiPluginResourceRegistry editorUiPluginResources;
    private final dev.turboism.ui.action.RuntimeEditorUiActionRouter editorUiActionRouter;
    private final RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation;
    private final dev.turboism.ui.panel.PanelTabMenuCoordinator panelTabMenus;
    private final dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance;
    private final AppearanceProviderFactory appearanceProviderFactory;
    private final WorkspaceResolverFactory workspaceResolverFactory;
    private final CoreBackendFactory coreBackendFactory;
    private final java.util.function.Supplier<Locale> effectiveLocale;
    private final dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator;
    private final dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator;
    private final dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator projectFileLifecycle;
    private final MeshToolbarProviderFactory meshToolbarProviderFactory;
    private final dev.turboism.ui.filter.PaletteFilterHostOperations paletteFilterHost;

    static CubismModelAccess productionEditorAccess(
            final VerifiedMemberResolver resolver, final String sessionId, final RuntimeCoreModelBackend coreBackend) {
        return new EditorBackedCubismModelAccess(
                resolver,
                sessionId,
                coreBackend == null || !coreBackend.completeGeometryAvailable() ? null : coreBackend.evaluatedJoin());
    }

    private VerifiedHostAdapterConnector(final Builder builder) {
        this.factory = builder.factory;
        this.editorResolverFactory = builder.editorResolverFactory;
        this.editorAccessFactory = builder.editorAccessFactory;
        this.mainToolbarResolverFactory = builder.mainToolbarResolverFactory;
        this.embeddedPanelResolverFactory = builder.embeddedPanelResolverFactory;
        this.boundingBoxOverlayResolverFactory = builder.boundingBoxOverlayResolverFactory;
        this.canvasOverlayResolverFactory = builder.canvasOverlayResolverFactory;
        this.editorUiPluginResources = builder.editorUiPluginResources;
        this.editorUiActionRouter = builder.editorUiActionRouter;
        this.embeddedPanelActivation = builder.embeddedPanelActivation;
        this.topMenuResolverFactory = builder.topMenuResolverFactory;
        // Typed file commands bind their own record so a host that lacks the unrelated
        // top-menu selectors still admits save and open.
        this.editorFileCommandsResolverFactory = builder.editorFileCommandsResolverFactory;
        // Palette filtering reads native member names from the control-appearance record, so the
        // slice binds its own resolver instead of keying on a version map.
        this.controlAppearanceResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.CONTROL_APPEARANCE.resolverFactory());
        // The typed external-application commands own their WebSocket selectors, so the slice
        // binds its own record instead of widening the top-menu requirement.
        this.externalAppIntegrationResolverFactory = builder.externalAppIntegrationResolverFactory;
        this.editorCommandModelingResolverFactory = builder.editorCommandModelingResolverFactory;
        this.editorCommandAnimationResolverFactory = builder.editorCommandAnimationResolverFactory;
        this.editorCommandExportResolverFactory = builder.editorCommandExportResolverFactory;
        this.editorCommandExtendedResolverFactory = builder.editorCommandExtendedResolverFactory;
        this.shapeCopyPasteResolverFactory = builder.shapeCopyPasteResolverFactory;
        this.panelTabMenus = new dev.turboism.ui.panel.PanelTabMenuCoordinator();
        this.dockMaintenance = builder.dockMaintenance;
        this.appearanceProviderFactory = builder.appearanceProviderFactory;
        this.workspaceResolverFactory = builder.workspaceResolverFactory;
        this.coreBackendFactory = builder.coreBackendFactory;
        this.effectiveLocale = builder.effectiveLocale;
        this.meshToolCoordinator = builder.meshToolCoordinator;
        this.modelingToolCoordinator = builder.modelingToolCoordinator;
        this.projectFileLifecycle = builder.projectFileLifecycle;
        this.meshToolbarProviderFactory = builder.meshToolbarProviderFactory;
        this.paletteFilterHost = builder.paletteFilterHost;
    }

    static Builder builder() {
        return new Builder();
    }

    static final class Builder {

        private VerifiedAdapterFactory factory = verifiedAdapterFactory(new VerifiedRuntimeHostAdaptersFactory());
        private EditorResolverFactory editorResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.EDITOR_MODEL.resolverFactory());
        private EditorAccessFactory editorAccessFactory = VerifiedHostAdapterConnector::productionEditorAccess;
        private MainToolbarResolverFactory mainToolbarResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.MAIN_TOOLBAR.resolverFactory());
        private EmbeddedPanelResolverFactory embeddedPanelResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.EMBEDDED_PANEL.resolverFactory());
        private BoundingBoxOverlayResolverFactory boundingBoxOverlayResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.BOUNDING_BOX_OVERLAY_BUTTON.resolverFactory());
        private CanvasOverlayResolverFactory canvasOverlayResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.CANVAS_OVERLAY.resolverFactory());
        private EditorUiPluginResourceRegistry editorUiPluginResources;
        private dev.turboism.ui.action.RuntimeEditorUiActionRouter editorUiActionRouter;
        private RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation;
        private TopMenuResolverFactory topMenuResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.TOP_MENU.resolverFactory());
        private EditorFileCommandsResolverFactory editorFileCommandsResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.EDITOR_FILE_COMMANDS.resolverFactory());
        private ExternalAppIntegrationResolverFactory externalAppIntegrationResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.EXTERNAL_APP_INTEGRATION.resolverFactory());
        private EditorCommandResolverFactory editorCommandModelingResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.EDITOR_COMMAND_MODELING.resolverFactory());
        private EditorCommandResolverFactory editorCommandAnimationResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.EDITOR_COMMAND_ANIMATION.resolverFactory());
        private EditorCommandResolverFactory editorCommandExportResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.EDITOR_COMMAND_EXPORT.resolverFactory());
        private EditorCommandResolverFactory editorCommandExtendedResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.EDITOR_COMMAND_EXTENDED.resolverFactory());
        private ShapeCopyPasteResolverFactory shapeCopyPasteResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.SHAPE_COPY_PASTE.resolverFactory());
        private dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance =
                new dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator();
        private AppearanceProviderFactory appearanceProviderFactory =
                VerifiedHostAdapterConnector::productionAppearanceProvider;
        private WorkspaceResolverFactory workspaceResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.WORKSPACE_CONTROL.resolverFactory());
        private CoreBackendFactory coreBackendFactory = VerifiedHostAdapterConnector::coreMaterial;
        private java.util.function.Supplier<Locale> effectiveLocale = dev.turboism.i18n.CubismHostLocale::resolve;
        private dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator =
                new dev.turboism.adapter.cubism.mesh.MeshToolCoordinator();
        private dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator =
                new dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator();
        private dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator projectFileLifecycle;
        private MeshToolbarProviderFactory meshToolbarProviderFactory = MeshToolbarProviderFactory.empty();
        private dev.turboism.ui.filter.PaletteFilterHostOperations paletteFilterHost;

        private Builder() {}

        Builder factory(final VerifiedAdapterFactory factory) {
            this.factory = Objects.requireNonNull(factory, "factory");
            return this;
        }

        Builder editorResolverFactory(final EditorResolverFactory editorResolverFactory) {
            this.editorResolverFactory = Objects.requireNonNull(editorResolverFactory, "editorResolverFactory");
            return this;
        }

        Builder editorAccessFactory(final EditorAccessFactory editorAccessFactory) {
            this.editorAccessFactory = Objects.requireNonNull(editorAccessFactory, "editorAccessFactory");
            return this;
        }

        Builder mainToolbarResolverFactory(final MainToolbarResolverFactory mainToolbarResolverFactory) {
            this.mainToolbarResolverFactory = mainToolbarResolverFactory;
            return this;
        }

        Builder embeddedPanelResolverFactory(final EmbeddedPanelResolverFactory embeddedPanelResolverFactory) {
            this.embeddedPanelResolverFactory = embeddedPanelResolverFactory;
            return this;
        }

        Builder boundingBoxOverlayResolverFactory(
                final BoundingBoxOverlayResolverFactory boundingBoxOverlayResolverFactory) {
            this.boundingBoxOverlayResolverFactory = boundingBoxOverlayResolverFactory;
            return this;
        }

        Builder canvasOverlayResolverFactory(final CanvasOverlayResolverFactory canvasOverlayResolverFactory) {
            this.canvasOverlayResolverFactory = canvasOverlayResolverFactory;
            return this;
        }

        Builder editorUiPluginResources(final EditorUiPluginResourceRegistry editorUiPluginResources) {
            this.editorUiPluginResources = editorUiPluginResources;
            return this;
        }

        Builder editorUiActionRouter(final dev.turboism.ui.action.RuntimeEditorUiActionRouter editorUiActionRouter) {
            this.editorUiActionRouter = editorUiActionRouter;
            return this;
        }

        Builder embeddedPanelActivation(final RuntimeEmbeddedPanelActivationCoordinator embeddedPanelActivation) {
            this.embeddedPanelActivation = embeddedPanelActivation;
            return this;
        }

        Builder topMenuResolverFactory(final TopMenuResolverFactory topMenuResolverFactory) {
            this.topMenuResolverFactory = topMenuResolverFactory;
            return this;
        }

        Builder editorFileCommandsResolverFactory(
                final EditorFileCommandsResolverFactory editorFileCommandsResolverFactory) {
            this.editorFileCommandsResolverFactory = editorFileCommandsResolverFactory;
            return this;
        }

        Builder externalAppIntegrationResolverFactory(
                final ExternalAppIntegrationResolverFactory externalAppIntegrationResolverFactory) {
            this.externalAppIntegrationResolverFactory = externalAppIntegrationResolverFactory;
            return this;
        }

        Builder editorCommandModelingResolverFactory(
                final EditorCommandResolverFactory editorCommandModelingResolverFactory) {
            this.editorCommandModelingResolverFactory = editorCommandModelingResolverFactory;
            return this;
        }

        Builder editorCommandAnimationResolverFactory(
                final EditorCommandResolverFactory editorCommandAnimationResolverFactory) {
            this.editorCommandAnimationResolverFactory = editorCommandAnimationResolverFactory;
            return this;
        }

        Builder editorCommandExportResolverFactory(
                final EditorCommandResolverFactory editorCommandExportResolverFactory) {
            this.editorCommandExportResolverFactory = editorCommandExportResolverFactory;
            return this;
        }

        Builder editorCommandExtendedResolverFactory(
                final EditorCommandResolverFactory editorCommandExtendedResolverFactory) {
            this.editorCommandExtendedResolverFactory = editorCommandExtendedResolverFactory;
            return this;
        }

        Builder shapeCopyPasteResolverFactory(final ShapeCopyPasteResolverFactory shapeCopyPasteResolverFactory) {
            this.shapeCopyPasteResolverFactory = shapeCopyPasteResolverFactory;
            return this;
        }

        Builder dockMaintenance(final dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance) {
            this.dockMaintenance = Objects.requireNonNull(dockMaintenance, "dockMaintenance");
            return this;
        }

        Builder appearanceProviderFactory(final AppearanceProviderFactory appearanceProviderFactory) {
            this.appearanceProviderFactory =
                    Objects.requireNonNull(appearanceProviderFactory, "appearanceProviderFactory");
            return this;
        }

        Builder workspaceResolverFactory(final WorkspaceResolverFactory workspaceResolverFactory) {
            this.workspaceResolverFactory =
                    Objects.requireNonNull(workspaceResolverFactory, "workspaceResolverFactory");
            return this;
        }

        Builder coreBackendFactory(final CoreBackendFactory coreBackendFactory) {
            this.coreBackendFactory = Objects.requireNonNull(coreBackendFactory, "coreBackendFactory");
            return this;
        }

        Builder effectiveLocale(final java.util.function.Supplier<Locale> effectiveLocale) {
            this.effectiveLocale = Objects.requireNonNull(effectiveLocale, "effectiveLocale");
            return this;
        }

        Builder meshToolCoordinator(final dev.turboism.adapter.cubism.mesh.MeshToolCoordinator meshToolCoordinator) {
            this.meshToolCoordinator = Objects.requireNonNull(meshToolCoordinator, "meshToolCoordinator");
            return this;
        }

        Builder modelingToolCoordinator(
                final dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator modelingToolCoordinator) {
            this.modelingToolCoordinator = Objects.requireNonNull(modelingToolCoordinator, "modelingToolCoordinator");
            return this;
        }

        Builder projectFileLifecycle(
                final dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator projectFileLifecycle) {
            this.projectFileLifecycle = projectFileLifecycle;
            return this;
        }

        Builder meshToolbarProviderFactory(final MeshToolbarProviderFactory meshToolbarProviderFactory) {
            this.meshToolbarProviderFactory =
                    Objects.requireNonNull(meshToolbarProviderFactory, "meshToolbarProviderFactory");
            return this;
        }

        Builder paletteFilterHost(final dev.turboism.ui.filter.PaletteFilterHostOperations paletteFilterHost) {
            this.paletteFilterHost = paletteFilterHost;
            return this;
        }

        VerifiedHostAdapterConnector build() {
            return new VerifiedHostAdapterConnector(this);
        }
    }

    @Override
    public HostAdapterConnection connect(final HostInstanceDescriptor descriptor) throws Exception {
        return connectWithWiring(
                descriptor, this::panelMaterial, VerifiedHostAdapterConnector::productionUiResourceOwner, true);
    }

    /**
     * Package-private trusted composition seam for focused Runtime tests. Production callers stay
     * pinned to {@link #productionUiResourceOwner(PanelMaterial, RuntimeHostAdapters)} above.
     */
    HostAdapterConnection connectForTesting(
            final HostInstanceDescriptor descriptor,
            final PanelMaterialFactory panelMaterialFactory,
            final UiResourceOwnerFactory resourceOwnerFactory)
            throws Exception {
        return connectWithWiring(
                descriptor,
                Objects.requireNonNull(panelMaterialFactory, "panelMaterialFactory"),
                Objects.requireNonNull(resourceOwnerFactory, "resourceOwnerFactory"),
                false);
    }

    private HostAdapterConnection connectWithWiring(
            final HostInstanceDescriptor descriptor,
            final PanelMaterialFactory panelMaterialFactory,
            final UiResourceOwnerFactory resourceOwnerFactory,
            final boolean shareEmbeddedPanelResolver)
            throws Exception {
        RuntimeCoreModelBackend ownedCore = null;
        // Host admission is the longest unexplained block of a launch, so each material step
        // reports its own cost; without this the phase is one opaque number.
        final StringBuilder wiringTimeline = new StringBuilder();
        final long wiringStartedAt = System.nanoTime();
        try (ArtifactJarSession ignoredArchiveSession = ArtifactJarSession.open()) {
            Objects.requireNonNull(descriptor, "descriptor");
            final HostVerificationEvidence evidence = descriptor.verificationEvidence();
            final ExecutorService lane =
                    ArtifactJarSession.isVerificationLaneWorker() ? null : ArtifactJarSession.verificationLane();
            final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
            final List<SubmittedTask> submitted = new ArrayList<>();
            Future<TimedValue<RuntimeCoreModelBackend>> coreFuture = null;
            try {
                if (evidence.editorModel().isEmpty()) {
                    final Future<TimedValue<AppearanceHostProvider>> appearanceFuture = submitWiringTask(
                            lane,
                            parentScope,
                            submitted,
                            () -> appearanceProviderFactory.create(evidence.projectWorkspace()));
                    final Future<TimedValue<dev.turboism.ui.workspace.WorkspaceHostProvider>> workspaceFuture =
                            submitWiringTask(
                                    lane,
                                    parentScope,
                                    submitted,
                                    () -> evidence.workspaceControl().isPresent()
                                            ? dev.turboism.ui.workspace.WorkspaceHostProviderFactory.create(
                                                    workspaceResolverFactory.create(evidence.workspaceControl()
                                                            .orElseThrow()))
                                            : null);
                    coreFuture =
                            submitWiringTask(lane, parentScope, submitted, () -> coreBackendFactory.create(evidence));
                    final long adaptersStartedAt = System.nanoTime();
                    final RuntimeHostAdapters adapters = factory.create(evidence);
                    wiringStep(wiringTimeline, "adapters", adaptersStartedAt);
                    final AppearanceHostProvider appearanceProvider =
                            awaitStep(appearanceFuture, wiringTimeline, "appearance");
                    final dev.turboism.ui.workspace.WorkspaceHostProvider workspace =
                            awaitStep(workspaceFuture, wiringTimeline, "workspace");
                    ownedCore = awaitStep(coreFuture, null, null);
                    final RuntimeCoreModelBackend core = ownedCore;
                    final HostAdapterConnection base = HostAdapterConnection.of(
                            adapters,
                            UnavailableCubismModelAccess.INSTANCE,
                            null,
                            appearanceProvider,
                            core == null ? DynamicCoreRuntimeInfo.unavailableRuntime() : core.coreRuntimeInfo(),
                            core);
                    if (workspace == null) {
                        return base;
                    }
                    // Workspace control is the one independent slice: it composes on its own even
                    // without a verified editor-model slice; UI slices still fail closed.
                    return new HostAdapterConnection() {
                        @Override
                        public RuntimeHostAdapters adapters() {
                            return base.adapters();
                        }

                        @Override
                        public dev.turboism.ui.workspace.WorkspaceHostProvider workspaceProvider() {
                            return workspace;
                        }

                        @Override
                        public AppearanceHostProvider appearanceProvider() {
                            return base.appearanceProvider();
                        }

                        @Override
                        public dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo() {
                            return base.coreRuntimeInfo();
                        }

                        @Override
                        public void close() throws Exception {
                            base.close();
                        }
                    };
                }

                final boolean canSharePanelResolver = shareEmbeddedPanelResolver
                        && evidence.embeddedPanel().isPresent()
                        && embeddedPanelResolverFactory != null
                        && embeddedPanelActivation != null
                        && editorUiActionRouter != null;
                final Future<TimedValue<VerifiedMemberResolver>> panelResolverFuture = canSharePanelResolver
                        ? submitWiringTask(
                                lane,
                                parentScope,
                                submitted,
                                () -> embeddedPanelResolverFactory.create(
                                        evidence.embeddedPanel().orElseThrow()))
                        : null;
                final Future<TimedValue<AppearanceHostProvider>> appearanceFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> appearanceProviderFactory.create(evidence.projectWorkspace()));
                final Future<TimedValue<dev.turboism.ui.workspace.WorkspaceHostProvider>> workspaceFuture =
                        submitWiringTask(
                                lane,
                                parentScope,
                                submitted,
                                () -> evidence.workspaceControl().isPresent()
                                        ? dev.turboism.ui.workspace.WorkspaceHostProviderFactory.create(
                                                workspaceResolverFactory.create(evidence.workspaceControl()
                                                        .orElseThrow()))
                                        : null);
                coreFuture = submitWiringTask(lane, parentScope, submitted, () -> coreBackendFactory.create(evidence));
                final Future<TimedValue<VerifiedMemberResolver>> editorResolverFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> editorResolverFactory.create(
                                evidence.editorModel().orElseThrow()));
                final Future<TimedValue<ToolbarMaterial>> toolbarFuture =
                        submitWiringTask(lane, parentScope, submitted, () -> toolbarMaterial(evidence));
                final Future<TimedValue<PanelMaterial>> panelFuture = canSharePanelResolver
                        ? null
                        : submitWiringTask(lane, parentScope, submitted, () -> panelMaterialFactory.create(evidence));
                final Future<TimedValue<TopMenuMaterial>> topMenuFuture =
                        submitWiringTask(lane, parentScope, submitted, () -> topMenuMaterial(evidence));
                final Future<TimedValue<VerifiedMemberResolver>> fileCommandsFuture =
                        submitWiringTask(lane, parentScope, submitted, () -> editorFileCommandsResolver(evidence));
                final Future<TimedValue<VerifiedMemberResolver>> controlAppearanceFuture =
                        submitWiringTask(lane, parentScope, submitted, () -> controlAppearanceResolver(evidence));
                final Future<TimedValue<VerifiedMemberResolver>> externalAppFuture =
                        submitWiringTask(lane, parentScope, submitted, () -> externalAppIntegrationResolver(evidence));
                final Future<TimedValue<EditorCommandSliceResolution>> editorCommandModelingFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> optionalEditorCommandResolver(
                                "editor-command-modeling",
                                evidence.editorCommandModeling(),
                                editorCommandModelingResolverFactory));
                final Future<TimedValue<EditorCommandSliceResolution>> editorCommandAnimationFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> optionalEditorCommandResolver(
                                "editor-command-animation",
                                evidence.editorCommandAnimation(),
                                editorCommandAnimationResolverFactory));
                final Future<TimedValue<EditorCommandSliceResolution>> editorCommandExportFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> optionalEditorCommandResolver(
                                "editor-command-export",
                                evidence.editorCommandExport(),
                                editorCommandExportResolverFactory));
                final Future<TimedValue<EditorCommandSliceResolution>> editorCommandExtendedFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> optionalEditorCommandResolver(
                                "editor-command-extended",
                                evidence.editorCommandExtended(),
                                editorCommandExtendedResolverFactory));
                final Future<TimedValue<EditorCommandSliceResolution>> shapeCopyPasteFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> optionalEditorCommandResolver(
                                "shape-copy-paste",
                                evidence.shapeCopyPaste(),
                                shapeCopyPasteResolverFactory == null ? null : shapeCopyPasteResolverFactory::create));
                final Future<TimedValue<OverlayMaterial>> overlayFuture =
                        submitWiringTask(lane, parentScope, submitted, () -> optionalOverlayMaterial(evidence));
                final Future<TimedValue<CanvasOverlayMaterial>> canvasOverlayFuture =
                        submitWiringTask(lane, parentScope, submitted, () -> optionalCanvasOverlayMaterial(evidence));

                final TimedValue<VerifiedMemberResolver> sharedPanelTimed =
                        panelResolverFuture == null ? null : awaitTimed(panelResolverFuture);
                final long adaptersStartedAt = System.nanoTime();
                final RuntimeHostAdapters adapters = sharedPanelTimed != null
                        ? factory.create(evidence, sharedPanelTimed.value())
                        : factory.create(evidence);
                wiringStep(wiringTimeline, "adapters", adaptersStartedAt);
                final AppearanceHostProvider appearanceProvider =
                        awaitStep(appearanceFuture, wiringTimeline, "appearance");
                final dev.turboism.ui.workspace.WorkspaceHostProvider workspace =
                        awaitStep(workspaceFuture, wiringTimeline, "workspace");
                ownedCore = awaitStep(coreFuture, null, null);
                final RuntimeCoreModelBackend core = ownedCore;
                final VerifiedMemberResolver resolver =
                        awaitStep(editorResolverFuture, wiringTimeline, "editorResolver");
                // Editor CModel is not Core CubismModel. Keep the Core source empty until a
                // separately verified acquisition path supplies an actual Core model.
                final long editorAccessStartedAt = System.nanoTime();
                final dev.turboism.mapping.verification.EditorModelAdmissionEvidence editorAdmission =
                        editorAdmission(evidence.editorModel().orElseThrow(), resolver);
                final CubismModelAccess modelAccess =
                        editorAccessFactory.create(resolver, descriptor.sessionId(), core);
                final long textureAtlasStartedAt = wiringStep(wiringTimeline, "editorAccess", editorAccessStartedAt);
                final TextureAtlasDataModelCapture textureAtlasCapture = new TextureAtlasDataModelCapture();
                final TextureAtlasLayoutProvider textureAtlasProvider = textureAtlasProvider(
                        resolver,
                        descriptor.sessionId(),
                        textureAtlasCapture,
                        ambientAuthoringScopeAccess(modelAccess),
                        authoringWriterAccess(modelAccess));
                wiringStep(wiringTimeline, "textureAtlas", textureAtlasStartedAt);
                final ToolbarMaterial toolbar = awaitStep(toolbarFuture, wiringTimeline, "toolbar");
                final PanelMaterial panel;
                if (sharedPanelTimed != null) {
                    final long panelBuildStartedAt = System.nanoTime();
                    panel = panelMaterialFromResolver(evidence.embeddedPanel().orElseThrow(), sharedPanelTimed.value());
                    final long panelTotalMs =
                            sharedPanelTimed.durationMillis() + (System.nanoTime() - panelBuildStartedAt) / 1_000_000L;
                    appendStepMillis(wiringTimeline, "panel", panelTotalMs);
                } else {
                    panel = awaitStep(panelFuture, wiringTimeline, "panel");
                }
                final TopMenuMaterial topMenu = awaitStep(topMenuFuture, wiringTimeline, "topMenu");
                final VerifiedMemberResolver fileCommands =
                        awaitStep(fileCommandsFuture, wiringTimeline, "fileCommands");
                final VerifiedMemberResolver controlAppearance =
                        awaitStep(controlAppearanceFuture, wiringTimeline, "controlAppearance");
                final VerifiedMemberResolver externalApp = awaitStep(externalAppFuture, wiringTimeline, "externalApp");
                final EditorCommandResolvers editorCommandResolvers = new EditorCommandResolvers(
                        awaitEditorCommandSlice(editorCommandModelingFuture, wiringTimeline, "editorCommandModeling"),
                        awaitEditorCommandSlice(editorCommandAnimationFuture, wiringTimeline, "editorCommandAnimation"),
                        awaitEditorCommandSlice(editorCommandExportFuture, wiringTimeline, "editorCommandExport"),
                        awaitEditorCommandSlice(editorCommandExtendedFuture, wiringTimeline, "editorCommandExtended"));
                final VerifiedMemberResolver shapeCopyPaste =
                        awaitEditorCommandSlice(shapeCopyPasteFuture, wiringTimeline, "shapeCopyPaste");
                final OverlayMaterial overlay = awaitStep(overlayFuture, wiringTimeline, "overlay");
                final CanvasOverlayMaterial canvasOverlay =
                        awaitStep(canvasOverlayFuture, wiringTimeline, "canvasOverlay");
                if (toolbar == null
                        && panel == null
                        && topMenu == null
                        && fileCommands == null
                        && !editorCommandResolvers.hasAny()
                        && shapeCopyPaste == null
                        && overlay == null
                        && canvasOverlay == null
                        && workspace == null
                        && textureAtlasProvider == null
                        && (editorUiPluginResources == null || editorUiActionRouter == null)) {
                    logWiringTimeline(wiringTimeline, System.nanoTime(), wiringStartedAt);
                    return HostAdapterConnection.of(
                            adapters,
                            modelAccess,
                            resolver,
                            appearanceProvider,
                            core == null ? DynamicCoreRuntimeInfo.unavailableRuntime() : core.coreRuntimeInfo(),
                            core);
                }
                final long connectionStartedAt = System.nanoTime();
                final HostAdapterConnection assembled = connection(
                        adapters,
                        modelAccess,
                        resolver,
                        editorAdmission,
                        toolbar,
                        panel,
                        topMenu,
                        fileCommands,
                        controlAppearance,
                        externalApp,
                        editorCommandResolvers,
                        shapeCopyPaste,
                        overlay,
                        canvasOverlay,
                        appearanceProvider,
                        core,
                        workspace,
                        textureAtlasCapture,
                        textureAtlasProvider,
                        resourceOwnerFactory);
                final long wiringMark = wiringStep(wiringTimeline, "connection", connectionStartedAt);
                logWiringTimeline(wiringTimeline, wiringMark, wiringStartedAt);
                return assembled;
            } catch (Throwable failure) {
                // @containment-exempt: drain in-flight wiring tasks and capture ownedCore before rethrowing with fatal
                // prioritized
                Throwable combined = failure;
                if (ownedCore == null && coreFuture != null) {
                    try {
                        ownedCore = awaitTimed(coreFuture).value();
                    } catch (Throwable coreFailure) {
                        // @containment-exempt: secondary core failure merged with fatal prioritized
                        combined = FatalErrors.mergeForCleanup(combined, coreFailure);
                    }
                }
                combined = drainSubmittedTasks(submitted, combined);
                FatalErrors.rethrowIfFatal(combined);
                throw combined;
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            closeAfterFailure(failure, ownedCore);
            rethrowConnectionFailure(failure);
            throw new AssertionError("unreachable");
        }
    }

    private record TimedValue<T>(T value, long durationMillis) {}

    private static final class SubmittedTask {
        final java.util.concurrent.atomic.AtomicBoolean started = new java.util.concurrent.atomic.AtomicBoolean();
        Future<?> future;
    }

    private static <T> Future<TimedValue<T>> submitWiringTask(
            final ExecutorService lane,
            final ArtifactJarSession.Scope parentScope,
            final List<SubmittedTask> submitted,
            final Callable<T> work) {
        final SubmittedTask task = new SubmittedTask();
        final Callable<TimedValue<T>> timed = () -> {
            if (!task.started.compareAndSet(false, true)) {
                return null;
            }
            final long startedAt = System.nanoTime();
            try (ArtifactJarSession ignored = ArtifactJarSession.join(parentScope)) {
                final T value = work.call();
                return new TimedValue<>(value, (System.nanoTime() - startedAt) / 1_000_000L);
            }
        };
        if (lane != null) {
            try {
                final Future<TimedValue<T>> future = lane.submit(timed);
                task.future = future;
                submitted.add(task);
                return future;
            } catch (RejectedExecutionException saturated) {
                // Fall back to inline execution if the bounded lane is saturated.
            }
        }
        final FutureTask<TimedValue<T>> inline = new FutureTask<>(timed);
        inline.run();
        return inline;
    }

    private static <T> TimedValue<T> awaitTimed(final Future<TimedValue<T>> future) throws Throwable {
        try {
            return future.get();
        } catch (ExecutionException execution) {
            throw execution.getCause() != null ? execution.getCause() : execution;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        }
    }

    private static <T> T awaitStep(final Future<TimedValue<T>> future, final StringBuilder timeline, final String step)
            throws Throwable {
        final TimedValue<T> timed = awaitTimed(future);
        if (timeline != null && step != null) {
            appendStepMillis(timeline, step, timed.durationMillis());
        }
        return timed.value();
    }

    private record EditorCommandSliceResolution(VerifiedMemberResolver resolver, String status) {}

    private static EditorCommandSliceResolution optionalEditorCommandResolver(
            final String sliceName,
            final Optional<HostVerificationEvidence.Slice> slice,
            final EditorCommandResolverFactory resolverFactory) {
        if (slice.isEmpty() || resolverFactory == null) {
            return new EditorCommandSliceResolution(null, "absent");
        }
        try {
            final VerifiedMemberResolver resolved = resolverFactory.create(slice.orElseThrow());
            return new EditorCommandSliceResolution(resolved, resolved == null ? "absent" : "ready");
        } catch (Exception | LinkageError failure) {
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    "host-bind",
                    "Editor command slice " + sliceName + " degraded: "
                            + failure.getClass().getSimpleName());
            return new EditorCommandSliceResolution(null, "degraded");
        }
    }

    private static VerifiedMemberResolver awaitEditorCommandSlice(
            final Future<TimedValue<EditorCommandSliceResolution>> future,
            final StringBuilder timeline,
            final String step)
            throws Throwable {
        final TimedValue<EditorCommandSliceResolution> timed = awaitTimed(future);
        final EditorCommandSliceResolution resolution = timed.value();
        if (timeline != null && step != null) {
            timeline.append(' ')
                    .append(step)
                    .append('=')
                    .append(timed.durationMillis())
                    .append('(')
                    .append(resolution.status())
                    .append(')');
        }
        return resolution.resolver();
    }

    private static Throwable drainSubmittedTasks(final List<SubmittedTask> submitted, final Throwable primaryFailure) {
        Throwable combined = primaryFailure;
        for (final SubmittedTask task : submitted) {
            // Only cancel tasks that have not started running. Calling Future.cancel(false) on an
            // already-running FutureTask transitions it to CANCELLED and suppresses any fatal Error
            // thrown by the worker thread.
            if (task.started.compareAndSet(false, true)) {
                task.future.cancel(false);
            }
        }
        for (final SubmittedTask task : submitted) {
            if (task.future.isCancelled()) {
                continue;
            }
            try {
                task.future.get();
            } catch (CancellationException ignored) {
                // Unstarted task cancelled cleanly.
            } catch (ExecutionException execution) {
                final Throwable cause = execution.getCause() != null ? execution.getCause() : execution;
                combined = FatalErrors.mergeForCleanup(combined, cause);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                combined = FatalErrors.mergeForCleanup(combined, interrupted);
            }
        }
        return combined;
    }

    static TextureAtlasLayoutProvider textureAtlasProvider(
            final VerifiedMemberResolver resolver,
            final String sessionId,
            final TextureAtlasDataModelCapture capture,
            final java.util.function.BooleanSupplier ambientScopeActive) {
        return textureAtlasProvider(resolver, sessionId, capture, ambientScopeActive, null);
    }

    static TextureAtlasLayoutProvider textureAtlasProvider(
            final VerifiedMemberResolver resolver,
            final String sessionId,
            final TextureAtlasDataModelCapture capture,
            final java.util.function.BooleanSupplier ambientScopeActive,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter) {
        final VerifiedTextureAtlasSelectorContract.Profile profile = VerifiedTextureAtlasSelectorContract.profileFor(
                        resolver.admittedCubismVersion())
                .orElse(null);
        if (profile == null) {
            return null;
        }
        return resolver.authorizesFeature(
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        VerifiedTextureAtlasSelectorContract.CAPABILITY_ID,
                        profile.requiredAliases())
                ? new VerifiedTextureAtlasLayoutProvider(
                        resolver, sessionId, capture, profile, ambientScopeActive, authoringWriter)
                : null;
    }

    /**
     * Ambient authoring-transaction observation for the texture-atlas layout apply. Only the
     * verified editor access owns the transaction coordinator; any other access implementation
     * can never carry one.
     */
    private static java.util.function.BooleanSupplier ambientAuthoringScopeAccess(final CubismModelAccess modelAccess) {
        return modelAccess instanceof EditorBackedCubismModelAccess editorAccess
                ? editorAccess::ambientAuthoringScopeActive
                : () -> false;
    }

    private static dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriterAccess(
            final CubismModelAccess modelAccess) {
        return modelAccess instanceof EditorBackedCubismModelAccess editorAccess
                ? editorAccess.authoringWriter()
                : null;
    }

    /**
     * Dispatch seam: slices carrying an admitted {@link SliceContract} create a
     * compatibility-bound resolver, everything else keeps the exact reviewed
     * path unchanged.
     */
    static VerifiedMemberResolver resolverForSlice(
            final HostVerificationEvidence.Slice slice, final SliceResolverFactory factory) throws java.io.IOException {
        // Only a contract marked compatible takes the structural path; exact
        // bindings (and exact-mode contracts) keep the reviewed-artifact check.
        final SliceContract contract =
                slice.contract().filter(SliceContract::compatible).orElse(null);
        return contract == null
                ? factory.create(slice.reviewedRecord(), slice.verifiedArtifact(), slice.hostClassLoader())
                : factory.createCompatible(
                        slice.reviewedRecord(), slice.verifiedArtifact(), slice.hostClassLoader(), contract);
    }

    /**
     * Admission evidence for a slice: exact slices keep the manifest's
     * reviewed-artifact lookup; compatibility-bound slices report the
     * host-declared version and the measured live artifact digest so
     * diagnostics never portray an unreviewed binary as reviewed.
     */
    private static <T> T sliceAdmissionEvidence(
            final HostVerificationEvidence.Slice slice,
            final java.util.function.Function<HostArtifactDigest, T> exactEvidence,
            final CompatEvidenceFactory<T> compatEvidence)
            throws java.io.IOException {
        final HostArtifactDigest artifact = HostArtifactDigest.cached(slice.verifiedArtifact());
        final SliceContract contract =
                slice.contract().filter(SliceContract::compatible).orElse(null);
        return contract == null ? exactEvidence.apply(artifact) : compatEvidence.create(contract, artifact);
    }

    @FunctionalInterface
    private interface CompatEvidenceFactory<T> {
        T create(SliceContract contract, HostArtifactDigest artifact);
    }

    private static dev.turboism.mapping.verification.EditorModelAdmissionEvidence editorAdmission(
            final HostVerificationEvidence.Slice slice, final VerifiedMemberResolver resolver) {
        try {
            final SliceContract contract =
                    slice.contract().filter(SliceContract::compatible).orElse(null);
            if (contract != null) {
                final HostArtifactDigest actual = HostArtifactDigest.cached(slice.verifiedArtifact());
                return new dev.turboism.mapping.verification.EditorModelAdmissionEvidence(
                        contract.declaredVersion(), actual.size(), actual.sha256(), contract.adapterSliceId());
            }
            return dev.turboism.mapping.verification.EditorModelAdmissionEvidence.forArtifact(
                    HostArtifactDigest.cached(slice.verifiedArtifact()));
        } catch (java.io.IOException missingTestArtifact) {
            return dev.turboism.mapping.verification.EditorModelAdmissionEvidence.forResolver(resolver);
        }
    }

    private static RuntimeCoreModelBackend coreMaterial(final HostVerificationEvidence evidence) throws Exception {
        if (evidence.coreRuntime().isEmpty()) return null;
        final HostVerificationEvidence.Slice slice = evidence.coreRuntime().orElseThrow();
        final VerifiedMemberResolver resolver =
                resolverForSlice(slice, SliceRegistry.CORE_PUBLIC_API.resolverFactory());
        final var admission = RuntimeCoreModelBackend.admit(
                resolver, CoreVersionExpectation.reviewedProfile(resolver.admittedCubismVersion()));
        if (!admission.isSuccess()) {
            final var failure = admission.failure().orElseThrow();
            throw new IllegalArgumentException("Verified Cubism Core runtime admission failed safely: " + failure.code()
                    + ": " + failure.message());
        }
        return admission.value().orElseThrow();
    }

    private OverlayMaterial optionalOverlayMaterial(final HostVerificationEvidence evidence) {
        try {
            return overlayMaterial(evidence);
        } catch (Exception unavailable) {
            return null;
        }
    }

    private CanvasOverlayMaterial optionalCanvasOverlayMaterial(final HostVerificationEvidence evidence) {
        try {
            return canvasOverlayMaterial(evidence);
        } catch (Exception unavailable) {
            return null;
        }
    }

    /** Reports where host-admission wiring spent its time; one line per connect. */
    private static void logWiringTimeline(final StringBuilder timeline, final long mark, final long startedAt) {
        dev.turboism.runtime.log.RuntimeDiagnostics.info(
                "host-bind", "Host wiring timeline:" + timeline + " totalMs=" + (mark - startedAt) / 1_000_000L);
    }

    private static long wiringStep(final StringBuilder timeline, final String step, final long previousMark) {
        final long now = System.nanoTime();
        appendStepMillis(timeline, step, (now - previousMark) / 1_000_000L);
        return now;
    }

    private static void appendStepMillis(final StringBuilder timeline, final String step, final long millis) {
        timeline.append(' ').append(step).append('=').append(millis);
    }

    private static void diag(final String message) {
        dev.turboism.runtime.log.RuntimeDiagnostics.debug("toolbar", message);
    }

    private ToolbarMaterial toolbarMaterial(final HostVerificationEvidence evidence) throws Exception {
        if (evidence.mainToolbar().isEmpty()
                || mainToolbarResolverFactory == null
                || editorUiPluginResources == null
                || editorUiActionRouter == null) {
            dev.turboism.runtime.log.RuntimeDiagnostics.debug("toolbar", "Main toolbar integration is unavailable");
            return null;
        }
        final HostVerificationEvidence.Slice slice = evidence.mainToolbar().orElseThrow();
        return new ToolbarMaterial(
                mainToolbarResolverFactory.create(slice),
                sliceAdmissionEvidence(
                        slice,
                        MainToolbarVerificationManifest::admissionForArtifact,
                        (contract, artifact) -> new MainToolbarVerificationManifest.AdmissionEvidence(
                                contract.declaredVersion(),
                                artifact.size(),
                                artifact.sha256(),
                                contract.adapterSliceId())));
    }

    private PanelMaterial panelMaterial(final HostVerificationEvidence evidence) throws Exception {
        if (evidence.embeddedPanel().isEmpty()
                || embeddedPanelResolverFactory == null
                || embeddedPanelActivation == null
                || editorUiActionRouter == null) {
            return null;
        }
        final HostVerificationEvidence.Slice slice = evidence.embeddedPanel().orElseThrow();
        final VerifiedMemberResolver resolver = embeddedPanelResolverFactory.create(slice);
        return panelMaterialFromResolver(slice, resolver);
    }

    private static PanelMaterial panelMaterialFromResolver(
            final HostVerificationEvidence.Slice slice, final VerifiedMemberResolver resolver) throws Exception {
        if (resolver.isCompatibilityBinding()
                && !dev.turboism.ui.workspace.layout.VerifiedWorkspaceLayoutHostProvider.supports(resolver)) {
            return null;
        }
        return new PanelMaterial(
                resolver,
                sliceAdmissionEvidence(
                        slice,
                        EmbeddedPanelVerificationManifest::admissionForArtifact,
                        (contract, artifact) -> new EmbeddedPanelVerificationManifest.AdmissionEvidence(
                                contract.declaredVersion(),
                                artifact.size(),
                                artifact.sha256(),
                                contract.adapterSliceId())));
    }

    private static RuntimeUiResourceService productionUiResourceOwner(
            final PanelMaterial panel, final RuntimeHostAdapters adapters) {
        CubismNativeIconResolver iconResolver = null;
        try {
            iconResolver =
                    CubismNativeIconResolver.preload(panel.resolver(), UiEmbeddedPanelAliases.APP_CONTROLLER_CLASS);
            return RuntimeUiResourceService.connected(
                    iconResolver,
                    () -> {
                        final var result = adapters.themeStatus().themeStatus();
                        return result != null && result.isAvailable()
                                ? result.value().orElse(Optional.empty())
                                : Optional.empty();
                    },
                    DisplayScaleSampler::samplePercent);
        } catch (RuntimeException | LinkageError optionalFailure) {
            // The resolver is not yet owned by RuntimeUiResourceService when construction fails.
            // Release it here so optional icon failure cannot leak a partially-created cache.
            closeAfterFailure(optionalFailure, iconResolver);
            throw optionalFailure;
        }
    }

    private TopMenuMaterial topMenuMaterial(final HostVerificationEvidence evidence) throws Exception {
        if (evidence.topMenu().isEmpty() || topMenuResolverFactory == null || editorUiActionRouter == null) {
            return null;
        }
        final HostVerificationEvidence.Slice slice = evidence.topMenu().orElseThrow();
        return new TopMenuMaterial(
                topMenuResolverFactory.create(slice),
                sliceAdmissionEvidence(
                        slice,
                        TopMenuVerificationManifest::admissionForArtifact,
                        (contract, artifact) -> new TopMenuVerificationManifest.AdmissionEvidence(
                                contract.declaredVersion(),
                                artifact.size(),
                                artifact.sha256(),
                                contract.adapterSliceId())));
    }

    private VerifiedMemberResolver editorFileCommandsResolver(final HostVerificationEvidence evidence)
            throws Exception {
        if (evidence.editorFileCommands().isEmpty() || editorFileCommandsResolverFactory == null) {
            return null;
        }
        return editorFileCommandsResolverFactory.create(
                evidence.editorFileCommands().orElseThrow());
    }

    private VerifiedMemberResolver controlAppearanceResolver(final HostVerificationEvidence evidence) throws Exception {
        if (evidence.controlAppearance().isEmpty() || controlAppearanceResolverFactory == null) {
            return null;
        }
        return controlAppearanceResolverFactory.create(
                evidence.controlAppearance().orElseThrow());
    }

    private VerifiedMemberResolver externalAppIntegrationResolver(final HostVerificationEvidence evidence)
            throws Exception {
        if (evidence.externalAppIntegration().isEmpty() || externalAppIntegrationResolverFactory == null) {
            return null;
        }
        return externalAppIntegrationResolverFactory.create(
                evidence.externalAppIntegration().orElseThrow());
    }

    private OverlayMaterial overlayMaterial(final HostVerificationEvidence evidence) throws Exception {
        if (evidence.boundingBoxOverlayButton().isEmpty()
                || boundingBoxOverlayResolverFactory == null
                || editorUiPluginResources == null) {
            return null;
        }
        final HostVerificationEvidence.Slice slice =
                evidence.boundingBoxOverlayButton().orElseThrow();
        return new OverlayMaterial(
                boundingBoxOverlayResolverFactory.create(slice),
                sliceAdmissionEvidence(
                        slice,
                        BoundingBoxOverlayButtonVerificationManifest::admissionForArtifact,
                        (contract, artifact) -> new BoundingBoxOverlayButtonVerificationManifest.AdmissionEvidence(
                                contract.declaredVersion(), artifact.size(), artifact.sha256())));
    }

    private CanvasOverlayMaterial canvasOverlayMaterial(final HostVerificationEvidence evidence) throws Exception {
        if (evidence.canvasOverlay().isEmpty() || canvasOverlayResolverFactory == null) {
            return null;
        }
        final HostVerificationEvidence.Slice slice = evidence.canvasOverlay().orElseThrow();
        return new CanvasOverlayMaterial(
                canvasOverlayResolverFactory.create(slice),
                sliceAdmissionEvidence(
                        slice,
                        CanvasOverlayVerificationManifest::admissionForArtifact,
                        (contract, artifact) -> new CanvasOverlayVerificationManifest.AdmissionEvidence(
                                contract.declaredVersion(), artifact.size(), artifact.sha256())));
    }

    private static RuntimeHostAdapters boardHost(
            final PanelMaterial panel,
            final dev.turboism.ui.action.EditorUiActionRouter actionRouter,
            final java.util.function.Supplier<java.util.Locale> locale,
            final dev.turboism.ui.toolbar.ProjectFileCompletionSource projectFileLifecycle,
            final RuntimeHostAdapters adapters) {
        if (panel == null || actionRouter == null) {
            return adapters;
        }
        return RuntimeHostAdapters.withRecentProjectBoard(
                adapters,
                new dev.turboism.ui.panel.RecentProjectBoardHostOperations(
                        panel.resolver(), actionRouter, locale, projectFileLifecycle));
    }

    private HostAdapterConnection connection(
            final RuntimeHostAdapters adapters,
            final CubismModelAccess modelAccess,
            final VerifiedMemberResolver resolver,
            final dev.turboism.mapping.verification.EditorModelAdmissionEvidence editorAdmission,
            final ToolbarMaterial toolbar,
            final PanelMaterial panel,
            final TopMenuMaterial topMenu,
            final VerifiedMemberResolver fileCommands,
            final VerifiedMemberResolver controlAppearance,
            final VerifiedMemberResolver externalApp,
            final EditorCommandResolvers editorCommandResolvers,
            final VerifiedMemberResolver shapeCopyPaste,
            final OverlayMaterial overlay,
            final CanvasOverlayMaterial canvasOverlay,
            final AppearanceHostProvider appearanceProvider,
            final RuntimeCoreModelBackend core,
            final dev.turboism.ui.workspace.WorkspaceHostProvider workspace,
            final TextureAtlasDataModelCapture textureAtlasCapture,
            final TextureAtlasLayoutProvider textureAtlasProvider,
            final UiResourceOwnerFactory resourceOwnerFactory)
            throws Exception {
        final StringBuilder connectTimeline = new StringBuilder();
        long connectMark = System.nanoTime();
        final dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator layoutCoordinator =
                new dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator();
        RuntimeUiResourceService resourceOwner = null;
        dev.turboism.ui.workspace.layout.WorkspaceLayoutHostProvider layoutProvider = null;
        dev.turboism.ui.panel.VerifiedEmbeddedPanelHostOperations panelOperations = null;
        dev.turboism.ui.panel.NativePanelTabFloatingBridge.Handler cleanupFloatingToggle = null;
        dev.turboism.ui.panel.NativeFloatingFrameDisposeBridge.Handler cleanupFloatingDispose = null;
        dev.turboism.ui.panel.NativeFloatingTabCloseBridge.Handler cleanupFloatingTabClose = null;
        try {
            if (panel != null) {
                if (SwingUtilities.isEventDispatchThread()) {
                    // Resource preload and host presentation sampling are optional and must never
                    // perform their guarded work on a direct EDT ingress. The panel remains healthy
                    // with the explicit text fallback for this direct-EDT connection.
                    dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                            "embedded-panels", "Native icon preload skipped on the EDT; using text fallback");
                } else {
                    try {
                        resourceOwner = resourceOwnerFactory.create(panel, adapters);
                    } catch (RuntimeException | LinkageError optionalFailure) {
                        closeAfterFailure(optionalFailure, resourceOwner);
                        resourceOwner = null;
                        dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                "embedded-panels",
                                "Native icon resources unavailable; retaining healthy text fallback",
                                optionalFailure);
                    }
                }
            }
            final RuntimeHostAdapters installedAdapters = resourceOwner == null
                    ? adapters
                    : RuntimeHostAdapters.withUiResources(adapters, resourceOwner.sdkView());
            connectMark = wiringStep(connectTimeline, "uiResources", connectMark);
            layoutProvider = panel == null
                    ? null
                    : new dev.turboism.ui.workspace.layout.VerifiedWorkspaceLayoutHostProvider(panel.resolver());
            if (layoutProvider != null) {
                layoutCoordinator.connect(layoutProvider);
            }
            final RuntimeUiResourceService owner = resourceOwner;
            panelOperations = panel == null
                    ? null
                    : new dev.turboism.ui.panel.VerifiedEmbeddedPanelHostOperations(
                            panel.resolver(),
                            editorUiActionRouter,
                            effectiveLocale,
                            owner == null ? (reference, disabled) -> Optional.empty() : owner::resolve);
            if (panelOperations != null && paletteFilterHost != null) {
                panelOperations.bindViewStateAdapterFactory(paletteFilterHost::createViewStateAdapter);
            }
            final RuntimeHostAdapters adaptersWithBoard =
                    boardHost(panel, editorUiActionRouter, effectiveLocale, projectFileLifecycle, installedAdapters);
            final RuntimeHostAdapters adaptersWithFlyout = panelOperations == null
                    ? adaptersWithBoard
                    : RuntimeHostAdapters.withPaletteFlyout(adaptersWithBoard, panelOperations);
            connectMark = wiringStep(connectTimeline, "board", connectMark);
            final RuntimeUiResourceService installedResourceOwner = resourceOwner;
            final dev.turboism.ui.workspace.layout.WorkspaceLayoutHostProvider installedLayoutProvider = layoutProvider;
            final dev.turboism.ui.panel.VerifiedEmbeddedPanelHostOperations installedPanelOperations = panelOperations;
            final dev.turboism.ui.panel.NativePanelTabFloatingBridge.Handler floatingToggle =
                    installedPanelOperations == null ? null : installedPanelOperations::togglePanelFloating;
            final dev.turboism.ui.panel.NativeFloatingFrameDisposeBridge.Handler floatingDispose =
                    installedPanelOperations == null ? null : installedPanelOperations::onFloatingFrameDisposed;
            final dev.turboism.ui.panel.NativeFloatingTabCloseBridge.Handler floatingTabClose =
                    installedPanelOperations == null ? null : installedPanelOperations::onFloatingTabCloseRequested;
            cleanupFloatingToggle = floatingToggle;
            cleanupFloatingDispose = floatingDispose;
            cleanupFloatingTabClose = floatingTabClose;
            if (installedPanelOperations != null) {
                dev.turboism.ui.panel.NativePanelTabFloatingBridge.install(floatingToggle);
                dev.turboism.ui.panel.NativeFloatingFrameDisposeBridge.install(floatingDispose);
                dev.turboism.ui.panel.NativeFloatingTabCloseBridge.install(floatingTabClose);
            }
            connectMark = wiringStep(connectTimeline, "panelBridges", connectMark);
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "host-bind", "Host connection build timeline:" + connectTimeline);
            final List<VerifiedMemberResolver> uiResolvers = new ArrayList<>();
            if (resolver != null) uiResolvers.add(resolver);
            if (toolbar != null && toolbar.resolver() != null) uiResolvers.add(toolbar.resolver());
            if (panel != null && panel.resolver() != null) uiResolvers.add(panel.resolver());
            if (topMenu != null && topMenu.resolver() != null) uiResolvers.add(topMenu.resolver());
            if (controlAppearance != null) uiResolvers.add(controlAppearance);
            if (overlay != null && overlay.resolver() != null) uiResolvers.add(overlay.resolver());
            if (canvasOverlay != null && canvasOverlay.resolver() != null) uiResolvers.add(canvasOverlay.resolver());
            final List<VerifiedMemberResolver> boundEditorUiResolvers = List.copyOf(uiResolvers);
            return new HostAdapterConnection() {
                @Override
                public List<VerifiedMemberResolver> editorUiResolvers() {
                    return boundEditorUiResolvers;
                }

                @Override
                public dev.turboism.ui.workspace.WorkspaceHostProvider workspaceProvider() {
                    return workspace;
                }

                @Override
                public Optional<VerifiedMemberResolver> topMenuResolver() {
                    return topMenu == null ? Optional.empty() : Optional.ofNullable(topMenu.resolver());
                }

                @Override
                public Optional<VerifiedMemberResolver> shapeCopyPasteResolver() {
                    return Optional.ofNullable(shapeCopyPaste);
                }

                @Override
                public Optional<VerifiedMemberResolver> editorCommandExtendedResolver() {
                    return Optional.ofNullable(editorCommandResolvers.extended());
                }

                private long menuGeneration = Long.MIN_VALUE;
                private dev.turboism.ui.context.VerifiedObjectContextMenuHostOperations menuHandler;

                private synchronized dev.turboism.ui.context.VerifiedObjectContextMenuHostOperations menuHandler(
                        final long hostGeneration) {
                    if (menuHandler != null) {
                        if (menuGeneration != hostGeneration) {
                            throw new IllegalStateException("object context-menu host generation changed");
                        }
                        return menuHandler;
                    }
                    final dev.turboism.ui.context.VerifiedObjectContextMenuNativeAccess nativeAccess =
                            new dev.turboism.ui.context.VerifiedObjectContextMenuNativeAccess(
                                    resolver, hostGeneration, () -> menuBindingIdentity(modelAccess), effectiveLocale);
                    menuGeneration = hostGeneration;
                    menuHandler = new dev.turboism.ui.context.VerifiedObjectContextMenuHostOperations(
                            nativeAccess, nativeAccess, nativeAccess::appendPersistent);
                    return menuHandler;
                }

                @Override
                public Optional<javax.swing.Icon> resolveUiIcon(
                        final dev.turboism.sdk.ui.resource.UiIconRef reference, final boolean disabled) {
                    return installedResourceOwner == null
                            ? Optional.empty()
                            : installedResourceOwner.resolve(reference, disabled);
                }

                @Override
                public RuntimeHostAdapters adapters() {
                    return adaptersWithFlyout;
                }

                @Override
                public CubismModelAccess modelAccess() {
                    return modelAccess;
                }

                @Override
                public dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo() {
                    return core == null ? DynamicCoreRuntimeInfo.unavailableRuntime() : core.coreRuntimeInfo();
                }

                @Override
                public dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands() {
                    // The canvas-size command needs the separately verified editor-model
                    // selector to rebuild model instances after the native scale helper
                    // deletes its temporary rotation source; the top-menu slice cannot
                    // resolve editor-model aliases on its own.
                    if (topMenu == null && fileCommands == null && !editorCommandResolvers.hasAny()) {
                        return dev.turboism.adapter.cubism.command.EditorCommandAdapter.unavailable();
                    }
                    final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter writer =
                            modelAccess instanceof EditorBackedCubismModelAccess backed
                                    ? backed.authoringWriter()
                                    : null;
                    final java.util.function.Consumer<java.io.File> templateApplier =
                            modelAccess instanceof EditorBackedCubismModelAccess backed
                                    ? backed.modelTemplateBridge()::applyFile
                                    : null;
                    final java.util.function.Consumer<
                                    dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.ExportTarget>
                            templateExporter = modelAccess instanceof EditorBackedCubismModelAccess backed
                                    ? backed.modelTemplateBridge()::exportTemplate
                                    : null;
                    final java.util.function.Supplier<dev.turboism.sdk.cubism.model.CubismModel> activeModelSupplier =
                            modelAccess == null ? null : () -> modelAccess.isAvailable() ? modelAccess.active() : null;
                    final java.util.function.Function<
                                    java.util.Map<
                                            dev.turboism.sdk.cubism.id.ArtMeshId,
                                            dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                                    dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                            autoDeformerCreator = modelAccess == null
                                    ? null
                                    : assignments -> {
                                        if (!modelAccess.isAvailable()) {
                                            throw new UnsupportedOperationException(
                                                    "No verified active Cubism Core model is available.");
                                        }
                                        return modelAccess.active().deformers().autoCreate(assignments);
                                    };
                    final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec>
                            autoYureApplier = modelAccess == null
                                    ? null
                                    : binding -> {
                                        if (!modelAccess.isAvailable()) {
                                            throw new UnsupportedOperationException(
                                                    "No verified active Cubism Core model is available.");
                                        }
                                        modelAccess.active().autoYure().applyBinding(binding);
                                    };
                    final java.util.function.Supplier<
                                    dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                            animationResourceLifecycleEventsSupplier =
                                    modelAccess instanceof EditorBackedCubismModelAccess backed
                                            ? backed::animationResourceLifecycleEvents
                                            : null;
                    return new dev.turboism.adapter.cubism.command.VerifiedEditorCommandAdapter(
                            topMenu == null ? null : topMenu.resolver(),
                            resolver,
                            fileCommands,
                            externalApp,
                            editorCommandResolvers.modeling(),
                            editorCommandResolvers.animation(),
                            editorCommandResolvers.export(),
                            editorCommandResolvers.extended(),
                            writer,
                            templateApplier,
                            templateExporter,
                            activeModelSupplier,
                            autoDeformerCreator,
                            autoYureApplier,
                            animationResourceLifecycleEventsSupplier);
                }

                @Override
                public VerifiedMemberResolver editorModelResolver() {
                    return resolver;
                }

                @Override
                public VerifiedMemberResolver controlAppearanceResolver() {
                    return controlAppearance == null
                            ? HostAdapterConnection.super.controlAppearanceResolver()
                            : controlAppearance;
                }

                @Override
                public VerifiedMemberResolver externalAppIntegrationResolver() {
                    return externalApp == null
                            ? HostAdapterConnection.super.externalAppIntegrationResolver()
                            : externalApp;
                }

                @Override
                public AppearanceHostProvider appearanceProvider() {
                    return appearanceProvider;
                }

                @Override
                public TextureAtlasDataModelCapture textureAtlasDataModelCapture() {
                    return textureAtlasCapture;
                }

                @Override
                public java.util.Optional<TextureAtlasLayoutProvider> textureAtlasLayoutProvider() {
                    return java.util.Optional.ofNullable(textureAtlasProvider);
                }

                @Override
                public dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler objectContextMenuHandler(
                        final long hostGeneration) {
                    return menuHandler(hostGeneration);
                }

                @Override
                public dev.turboism.ui.context.NativeParameterPointContextMenuBridge.Handler parameterPointMenuHandler(
                        final long hostGeneration) {
                    final var host = menuHandler(hostGeneration);
                    final var nativeAccess = new dev.turboism.ui.context.VerifiedObjectContextMenuNativeAccess(
                            resolver, hostGeneration, () -> menuBindingIdentity(modelAccess), effectiveLocale);
                    return dev.turboism.ui.context.NativeParameterPointContextMenuBridge.handler(host, nativeAccess);
                }

                @Override
                public VerifiedMemberResolver boundingBoxOverlayResolver() {
                    return overlay == null
                            ? HostAdapterConnection.super.boundingBoxOverlayResolver()
                            : overlay.resolver();
                }

                @Override
                public VerifiedMemberResolver canvasOverlayResolver() {
                    return canvasOverlay == null
                            ? HostAdapterConnection.super.canvasOverlayResolver()
                            : canvasOverlay.resolver();
                }

                @Override
                public List<EditorUiContributionProvider> editorUiProviders(final long hostGeneration) {
                    final List<EditorUiContributionProvider> providers = new ArrayList<>();
                    final dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler menuHandler =
                            menuHandler(hostGeneration);
                    providers.add(new dev.turboism.ui.context.ContextMenuContributionProvider(
                            EditorUiProviderAdmission.admitted(
                                    EditorUiFamily.CONTEXT_MENU,
                                    hostGeneration,
                                    new EditorUiProviderAdmission.VerificationEvidence(
                                            editorAdmission.cubismVersion(),
                                            editorAdmission.artifactSize(),
                                            editorAdmission.artifactSha256(),
                                            editorAdmission.adapterSliceId())),
                            (dev.turboism.ui.context.ContextMenuHostOperations) menuHandler,
                            editorUiActionRouter,
                            panelTabMenus));
                    providers.add(new dev.turboism.ui.toolbar.PaletteToolbarContributionProvider(
                            EditorUiProviderAdmission.admitted(
                                    EditorUiFamily.PALETTE_TOOLBAR,
                                    hostGeneration,
                                    new EditorUiProviderAdmission.VerificationEvidence(
                                            editorAdmission.cubismVersion(),
                                            editorAdmission.artifactSize(),
                                            editorAdmission.artifactSha256(),
                                            editorAdmission.adapterSliceId())),
                            new dev.turboism.ui.toolbar.VerifiedPaletteToolbarHostOperations(editorUiPluginResources),
                            editorUiActionRouter));
                    if (toolbar != null) {
                        diag("installing MAIN/VERTICAL/HORIZONTAL toolbar providers");
                        providers.add(new MainToolbarContributionProvider(
                                EditorUiProviderAdmission.admitted(
                                        EditorUiFamily.MAIN_TOOLBAR,
                                        hostGeneration,
                                        verificationEvidence(toolbar.admission())),
                                new VerifiedMainToolbarHostOperations(
                                        toolbar.resolver(), editorUiPluginResources, resolver, modelingToolCoordinator),
                                editorUiActionRouter));
                        providers.add(new VerticalToolbarContributionProvider(
                                EditorUiProviderAdmission.admitted(
                                        EditorUiFamily.VERTICAL_TOOLBAR,
                                        hostGeneration,
                                        verificationEvidence(toolbar.admission())),
                                new VerifiedVerticalToolbarHostOperations(
                                        toolbar.resolver(),
                                        editorUiPluginResources,
                                        installedResourceOwner == null
                                                ? (reference, disabled) -> Optional.empty()
                                                : installedResourceOwner::resolve,
                                        projectFileLifecycle),
                                editorUiActionRouter));
                        providers.add(new HorizontalToolbarContributionProvider(
                                EditorUiProviderAdmission.admitted(
                                        EditorUiFamily.HORIZONTAL_TOOLBAR,
                                        hostGeneration,
                                        verificationEvidence(toolbar.admission())),
                                new VerifiedHorizontalToolbarHostOperations(
                                        toolbar.resolver(), editorUiPluginResources),
                                editorUiActionRouter));
                    }
                    if (toolbar != null) {
                        meshToolbarProviderFactory
                                .create(
                                        toolbar.resolver(),
                                        hostGeneration,
                                        verificationEvidence(toolbar.admission()),
                                        editorUiPluginResources,
                                        meshToolCoordinator)
                                .ifPresent(providers::add);
                    }
                    if (panel != null) {
                        providers.add(new EmbeddedPanelContributionProvider(
                                EditorUiProviderAdmission.admitted(
                                        EditorUiFamily.PANEL, hostGeneration, verificationEvidence(panel.admission())),
                                installedPanelOperations,
                                embeddedPanelActivation,
                                editorUiActionRouter,
                                panelTabMenus,
                                dockMaintenance));
                    }
                    if (topMenu != null) {
                        providers.add(new TopMenuContributionProvider(
                                EditorUiProviderAdmission.admitted(
                                        EditorUiFamily.MENU, hostGeneration, verificationEvidence(topMenu.admission())),
                                new VerifiedTopMenuHostOperations(topMenu.resolver()),
                                editorUiActionRouter,
                                () -> dev.turboism.ui.menu.TopMenuText.sharedRootLabel(effectiveLocale.get()),
                                () -> dev.turboism.ui.menu.TopMenuText.pluginsGroupLabel(effectiveLocale.get())));
                    }
                    if (overlay != null) {
                        providers.add(new BoundingBoxOverlayButtonContributionProvider(
                                EditorUiProviderAdmission.admitted(
                                        EditorUiFamily.BOUNDING_BOX_OVERLAY_BUTTON,
                                        hostGeneration,
                                        verificationEvidence(overlay.admission())),
                                new VerifiedBoundingBoxOverlayButtonHostOperations(
                                        overlay.resolver(), editorUiPluginResources, resolver)));
                    }
                    if (canvasOverlay != null) {
                        providers.add(new CanvasOverlayContributionProvider(
                                EditorUiProviderAdmission.admitted(
                                        EditorUiFamily.OVERLAY_STATUS,
                                        hostGeneration,
                                        verificationEvidence(canvasOverlay.admission())),
                                new VerifiedCanvasOverlayHostOperations(canvasOverlay.resolver())));
                    }
                    return List.copyOf(providers);
                }

                @Override
                public dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator dockMaintenance() {
                    return dockMaintenance;
                }

                @Override
                public dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator workspaceLayoutCoordinator() {
                    return layoutCoordinator;
                }

                @Override
                public void refreshPresentation() {
                    if (installedResourceOwner != null && !SwingUtilities.isEventDispatchThread()) {
                        try {
                            installedResourceOwner.refreshPresentation();
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                    "embedded-panels", "Host presentation sampling failed safely", failure);
                        }
                    }
                    if (installedPanelOperations != null) {
                        try {
                            installedPanelOperations.refreshPresentation();
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                    "embedded-panels", "Host panel presentation refresh failed safely", failure);
                        }
                    }
                }

                @Override
                public void close() throws Exception {
                    Throwable first = null;
                    if (installedPanelOperations != null) {
                        first = runCleanup(first, installedPanelOperations::invalidateHost);
                        first = runCleanup(
                                first,
                                () -> dev.turboism.ui.panel.NativePanelTabFloatingBridge.uninstall(floatingToggle));
                        first = runCleanup(
                                first,
                                () -> dev.turboism.ui.panel.NativeFloatingFrameDisposeBridge.uninstall(
                                        floatingDispose));
                        first = runCleanup(
                                first,
                                () -> dev.turboism.ui.panel.NativeFloatingTabCloseBridge.uninstall(floatingTabClose));
                    }
                    if (installedLayoutProvider != null) {
                        final dev.turboism.ui.workspace.layout.WorkspaceLayoutHostProvider provider =
                                installedLayoutProvider;
                        first = runCleanup(first, () -> layoutCoordinator.disconnect(provider));
                    }
                    if (installedResourceOwner != null) {
                        first = closeCleanup(first, installedResourceOwner);
                    }
                    if (modelAccess instanceof AutoCloseable closeableModelAccess) {
                        first = closeCleanup(first, closeableModelAccess);
                    }
                    if (core != null) {
                        first = closeCleanup(first, core);
                    }
                    rethrowConnectionFailure(first);
                }
            };
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (panelOperations != null) {
                final dev.turboism.ui.panel.VerifiedEmbeddedPanelHostOperations cleanupPanelOperations =
                        panelOperations;
                final dev.turboism.ui.panel.NativePanelTabFloatingBridge.Handler cleanupToggle = cleanupFloatingToggle;
                final dev.turboism.ui.panel.NativeFloatingFrameDisposeBridge.Handler cleanupDispose =
                        cleanupFloatingDispose;
                final dev.turboism.ui.panel.NativeFloatingTabCloseBridge.Handler cleanupTabClose =
                        cleanupFloatingTabClose;
                runAfterFailure(failure, cleanupPanelOperations::invalidateHost);
                runAfterFailure(
                        failure, () -> dev.turboism.ui.panel.NativePanelTabFloatingBridge.uninstall(cleanupToggle));
                runAfterFailure(
                        failure,
                        () -> dev.turboism.ui.panel.NativeFloatingFrameDisposeBridge.uninstall(cleanupDispose));
                runAfterFailure(
                        failure, () -> dev.turboism.ui.panel.NativeFloatingTabCloseBridge.uninstall(cleanupTabClose));
            }
            if (layoutProvider != null) {
                final dev.turboism.ui.workspace.layout.WorkspaceLayoutHostProvider cleanupLayoutProvider =
                        layoutProvider;
                runAfterFailure(failure, () -> layoutCoordinator.disconnect(cleanupLayoutProvider));
            }
            if (resourceOwner != null) {
                closeAfterFailure(failure, resourceOwner);
            }
            rethrowConnectionFailure(failure);
            throw new AssertionError("unreachable");
        }
    }

    private static Throwable runCleanup(final Throwable first, final Runnable operation) {
        try {
            operation.run();
            return first;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return accumulateCleanup(first, failure);
        }
    }

    private static Throwable closeCleanup(final Throwable first, final AutoCloseable resource) {
        try {
            resource.close();
            return first;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return accumulateCleanup(first, failure);
        }
    }

    private static void runAfterFailure(final Throwable primary, final Runnable operation) {
        try {
            operation.run();
        } catch (Throwable cleanupFailure) {
            FatalErrors.rethrowIfFatal(cleanupFailure);
            if (cleanupFailure != primary) {
                primary.addSuppressed(cleanupFailure);
            }
        }
    }

    private static void closeAfterFailure(final Throwable primary, final AutoCloseable resource) {
        if (resource == null) {
            return;
        }
        try {
            resource.close();
        } catch (Throwable cleanupFailure) {
            FatalErrors.rethrowIfFatal(cleanupFailure);
            if (cleanupFailure != primary) {
                primary.addSuppressed(cleanupFailure);
            }
        }
    }

    private static Throwable accumulateCleanup(final Throwable first, final Throwable next) {
        if (first == null) {
            return next;
        }
        if (next != first) {
            first.addSuppressed(next);
        }
        return first;
    }

    private static void rethrowConnectionFailure(final Throwable failure) throws Exception {
        if (failure == null) {
            return;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof Exception exception) {
            throw exception;
        }
        throw new UncheckedThrowableException(failure);
    }

    private static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final MainToolbarVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                evidence.adapterSliceId());
    }

    private static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final EmbeddedPanelVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                evidence.adapterSliceId());
    }

    private static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final TopMenuVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                evidence.adapterSliceId());
    }

    private static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final BoundingBoxOverlayButtonVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                evidence.adapterSliceId());
    }

    private static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final CanvasOverlayVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                CanvasOverlayVerificationManifest.ADAPTER_SLICE_ID);
    }

    private record ToolbarMaterial(
            VerifiedMemberResolver resolver, MainToolbarVerificationManifest.AdmissionEvidence admission) {}

    record PanelMaterial(
            VerifiedMemberResolver resolver, EmbeddedPanelVerificationManifest.AdmissionEvidence admission) {}

    private record TopMenuMaterial(
            VerifiedMemberResolver resolver, TopMenuVerificationManifest.AdmissionEvidence admission) {}

    private record OverlayMaterial(
            VerifiedMemberResolver resolver,
            BoundingBoxOverlayButtonVerificationManifest.AdmissionEvidence admission) {}

    private record CanvasOverlayMaterial(
            VerifiedMemberResolver resolver, CanvasOverlayVerificationManifest.AdmissionEvidence admission) {}

    @FunctionalInterface
    interface PanelMaterialFactory {
        PanelMaterial create(HostVerificationEvidence evidence) throws Exception;
    }

    @FunctionalInterface
    interface UiResourceOwnerFactory {
        RuntimeUiResourceService create(PanelMaterial panel, RuntimeHostAdapters adapters);
    }

    @FunctionalInterface
    interface VerifiedAdapterFactory {
        RuntimeHostAdapters create(HostVerificationEvidence evidence) throws Exception;

        default RuntimeHostAdapters create(
                final HostVerificationEvidence evidence, final VerifiedMemberResolver embeddedPanelResolver)
                throws Exception {
            return create(evidence);
        }
    }

    static VerifiedAdapterFactory verifiedAdapterFactory(final VerifiedRuntimeHostAdaptersFactory delegate) {
        Objects.requireNonNull(delegate, "delegate");
        return new VerifiedAdapterFactory() {
            @Override
            public RuntimeHostAdapters create(final HostVerificationEvidence evidence) throws Exception {
                return delegate.create(evidence);
            }

            @Override
            public RuntimeHostAdapters create(
                    final HostVerificationEvidence evidence, final VerifiedMemberResolver embeddedPanelResolver)
                    throws Exception {
                return delegate.create(evidence, embeddedPanelResolver);
            }
        };
    }

    @FunctionalInterface
    interface EditorResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface EditorAccessFactory {
        /**
         * Creates the Editor model access with the optional Core evaluated join.
         *
         * <p>The Core backend may be null; the production wiring installs it so
         * Editor-backed objects can join Core evaluated fields.</p>
         */
        CubismModelAccess create(
                VerifiedMemberResolver resolver, String sessionId, RuntimeCoreModelBackend coreBackend);

        /** Creates the Editor model access without a Core evaluated join. */
        default CubismModelAccess create(final VerifiedMemberResolver resolver, final String sessionId) {
            return create(resolver, sessionId, null);
        }
    }

    /**
     * Creates the Core model backend for the host evidence.
     *
     * <p>The production default is the real reviewed admission path
     * ({@link #coreMaterial}); tests inject a fixture-backed backend through this seam.</p>
     */
    @FunctionalInterface
    interface CoreBackendFactory {
        RuntimeCoreModelBackend create(HostVerificationEvidence evidence) throws Exception;
    }

    @FunctionalInterface
    interface MainToolbarResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface AppearanceProviderFactory {
        AppearanceHostProvider create(HostVerificationEvidence.Slice projectSlice) throws Exception;
    }

    interface WorkspaceResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice workspaceControl) throws Exception;
    }

    static AppearanceProviderFactory productionAppearanceProviderFactory() {
        return VerifiedHostAdapterConnector::productionAppearanceProvider;
    }

    static CoreBackendFactory productionCoreBackendFactory() {
        return VerifiedHostAdapterConnector::coreMaterial;
    }

    private static AppearanceHostProvider unavailableAppearanceProvider() {
        return new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider();
    }

    private static AppearanceHostProvider productionAppearanceProvider(final HostVerificationEvidence.Slice slice)
            throws Exception {
        if (!java.nio.file.Files.isRegularFile(slice.verifiedArtifact())) {
            return unavailableAppearanceProvider();
        }
        // Compatibility-bound slices resolve the provider against the admitted
        // contract's source version; exact slices keep the artifact lookup.
        final String version = slice.contract().isPresent()
                ? slice.contract().orElseThrow().sourceVersion()
                : dev.turboism.mapping.verification.ProjectWorkspaceVerificationManifest.versionForArtifact(
                        HostArtifactDigest.cached(slice.verifiedArtifact()));
        // Preserve ordinary theme application for compatibility-bound, unreviewed artifacts;
        // their native background keeps the early-bootstrap restart fallback.
        final java.util.function.Consumer<java.awt.Color> refreshBackground =
                dev.turboism.mapping.verification.ReviewedHostArtifacts.isReviewed(
                                HostArtifactDigest.cached(slice.verifiedArtifact()))
                        ? new dev.turboism.adapter.ui.OffCanvasBackgroundHostAccess(
                                slice.verifiedArtifact(), slice.hostClassLoader())
                        : background -> {};
        return productionAppearanceProviderForVersion(
                version, new SwingFlatLafHostOperations(slice.hostClassLoader(), refreshBackground));
    }

    static AppearanceHostProvider productionAppearanceProviderForVersion(
            final String version, final FlatLafAppearanceHostProvider.HostOperations hostOperations) {
        if (!dev.turboism.mapping.verification.ReviewedHostArtifacts.admitsFullRuntime(version)) {
            return unavailableAppearanceProvider();
        }
        return new FlatLafAppearanceHostProvider(version, hostOperations);
    }

    /**
     * The identity stamped into a menu-captured {@code ContextMenuSelection}: the live
     * document/model binding identity when a verified editor binding exists, so a plugin action
     * can detect that the document or model changed between menu build and invoke. The host
     * generation is never reused as a document identity; an unbound menu reports {@code "unbound"}.
     */
    private static String menuBindingIdentity(final CubismModelAccess modelAccess) {
        if (modelAccess instanceof EditorBackedCubismModelAccess editorAccess) {
            try {
                return editorAccess.currentBindingIdentity();
            } catch (RuntimeException unavailable) {
                // No verified modeling document/model is bound right now; stay unbound.
            }
        }
        return "unbound";
    }

    @FunctionalInterface
    interface EmbeddedPanelResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface BoundingBoxOverlayResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface CanvasOverlayResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface TopMenuResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface EditorFileCommandsResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface ControlAppearanceResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface ExternalAppIntegrationResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface EditorCommandResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    @FunctionalInterface
    interface ShapeCopyPasteResolverFactory {
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }
}
