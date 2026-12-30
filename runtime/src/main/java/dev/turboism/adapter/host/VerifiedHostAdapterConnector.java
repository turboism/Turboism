package dev.turboism.adapter.host;

import static dev.turboism.adapter.host.connect.VerifiedHostAdapterConnectorSupport.closeAfterFailure;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterConnectorSupport.closeCleanup;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterConnectorSupport.rethrowConnectionFailure;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterConnectorSupport.runAfterFailure;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterConnectorSupport.runCleanup;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterConnectorSupport.verificationEvidence;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.CanvasOverlayMaterial;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.EditorCommandSliceResolution;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.OverlayMaterial;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.SubmittedTask;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.TimedValue;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.ToolbarMaterial;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.TopMenuMaterial;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.ambientAuthoringScopeAccess;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.appendStepMillis;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.authoringWriterAccess;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.awaitEditorCommandSlice;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.awaitStep;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.awaitTimed;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.diag;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.drainSubmittedTasks;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.editorAdmission;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.logWiringTimeline;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.menuBindingIdentity;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.optionalEditorCommandResolver;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.optionalSliceResolver;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.sliceAdmissionEvidence;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.submitWiringTask;
import static dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport.wiringStep;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.VerifiedRuntimeHostAdaptersFactory;
import dev.turboism.adapter.cubism.core.RuntimeCoreModelBackend;
import dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutProvider;
import dev.turboism.adapter.host.connect.VerifiedHostAdapterWiringSupport;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.mapping.verification.EmbeddedPanelVerificationManifest;
import dev.turboism.mapping.verification.SliceRegistry;
import dev.turboism.mapping.verification.SliceResolverFactory;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.ui.appearance.AppearanceHostProvider;
import dev.turboism.ui.appearance.FlatLafAppearanceHostProvider;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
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
                VerifiedHostAdapterWiringSupport::productionAppearanceProvider;
        private WorkspaceResolverFactory workspaceResolverFactory =
                slice -> resolverForSlice(slice, SliceRegistry.WORKSPACE_CONTROL.resolverFactory());
        private CoreBackendFactory coreBackendFactory = VerifiedHostAdapterWiringSupport::coreMaterial;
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
                                sliceSupplier(editorCommandModelingResolverFactory)));
                final Future<TimedValue<EditorCommandSliceResolution>> editorCommandAnimationFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> optionalEditorCommandResolver(
                                "editor-command-animation",
                                evidence.editorCommandAnimation(),
                                sliceSupplier(editorCommandAnimationResolverFactory)));
                final Future<TimedValue<EditorCommandSliceResolution>> editorCommandExportFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> optionalEditorCommandResolver(
                                "editor-command-export",
                                evidence.editorCommandExport(),
                                sliceSupplier(editorCommandExportResolverFactory)));
                final Future<TimedValue<EditorCommandSliceResolution>> editorCommandExtendedFuture = submitWiringTask(
                        lane,
                        parentScope,
                        submitted,
                        () -> optionalEditorCommandResolver(
                                "editor-command-extended",
                                evidence.editorCommandExtended(),
                                sliceSupplier(editorCommandExtendedResolverFactory)));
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

    private static VerifiedHostAdapterWiringSupport.SliceResolverSupplier sliceSupplier(
            final EditorCommandResolverFactory factory) {
        return factory == null ? null : factory::create;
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
        return VerifiedHostAdapterWiringSupport.textureAtlasProvider(
                resolver, sessionId, capture, ambientScopeActive, authoringWriter);
    }

    static VerifiedMemberResolver resolverForSlice(
            final HostVerificationEvidence.Slice slice, final SliceResolverFactory factory) throws java.io.IOException {
        return VerifiedHostAdapterWiringSupport.resolverForSlice(slice, factory);
    }

    private OverlayMaterial optionalOverlayMaterial(final HostVerificationEvidence evidence) {
        return VerifiedHostAdapterWiringSupport.optionalOverlayMaterial(
                evidence,
                boundingBoxOverlayResolverFactory == null ? null : boundingBoxOverlayResolverFactory::create,
                editorUiPluginResources != null);
    }

    private CanvasOverlayMaterial optionalCanvasOverlayMaterial(final HostVerificationEvidence evidence) {
        return VerifiedHostAdapterWiringSupport.optionalCanvasOverlayMaterial(
                evidence, canvasOverlayResolverFactory == null ? null : canvasOverlayResolverFactory::create);
    }

    private ToolbarMaterial toolbarMaterial(final HostVerificationEvidence evidence) throws Exception {
        return VerifiedHostAdapterWiringSupport.toolbarMaterial(
                evidence,
                mainToolbarResolverFactory == null ? null : mainToolbarResolverFactory::create,
                editorUiPluginResources != null && editorUiActionRouter != null);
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
        return VerifiedHostAdapterWiringSupport.productionUiResourceOwner(panel.resolver(), adapters);
    }

    private TopMenuMaterial topMenuMaterial(final HostVerificationEvidence evidence) throws Exception {
        return VerifiedHostAdapterWiringSupport.topMenuMaterial(
                evidence,
                topMenuResolverFactory == null ? null : topMenuResolverFactory::create,
                editorUiActionRouter != null);
    }

    private VerifiedMemberResolver editorFileCommandsResolver(final HostVerificationEvidence evidence)
            throws Exception {
        return optionalSliceResolver(
                evidence.editorFileCommands(),
                editorFileCommandsResolverFactory == null ? null : editorFileCommandsResolverFactory::create);
    }

    private VerifiedMemberResolver controlAppearanceResolver(final HostVerificationEvidence evidence) throws Exception {
        return optionalSliceResolver(
                evidence.controlAppearance(),
                controlAppearanceResolverFactory == null ? null : controlAppearanceResolverFactory::create);
    }

    private VerifiedMemberResolver externalAppIntegrationResolver(final HostVerificationEvidence evidence)
            throws Exception {
        return optionalSliceResolver(
                evidence.externalAppIntegration(),
                externalAppIntegrationResolverFactory == null ? null : externalAppIntegrationResolverFactory::create);
    }

    private static RuntimeHostAdapters boardHost(
            final PanelMaterial panel,
            final dev.turboism.ui.action.EditorUiActionRouter actionRouter,
            final java.util.function.Supplier<java.util.Locale> locale,
            final dev.turboism.ui.toolbar.ProjectFileCompletionSource projectFileLifecycle,
            final RuntimeHostAdapters adapters) {
        return VerifiedHostAdapterWiringSupport.boardHost(
                panel == null ? null : panel.resolver(), actionRouter, locale, projectFileLifecycle, adapters);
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

    record PanelMaterial(
            VerifiedMemberResolver resolver, EmbeddedPanelVerificationManifest.AdmissionEvidence admission) {}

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
        return VerifiedHostAdapterWiringSupport::productionAppearanceProvider;
    }

    static CoreBackendFactory productionCoreBackendFactory() {
        return VerifiedHostAdapterWiringSupport::coreMaterial;
    }

    static AppearanceHostProvider productionAppearanceProviderForVersion(
            final String version, final FlatLafAppearanceHostProvider.HostOperations hostOperations) {
        return VerifiedHostAdapterWiringSupport.productionAppearanceProviderForVersion(version, hostOperations);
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
