package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.permissions.CubismFacadeNarrowable;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionGateNarrowable;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.CubismActivitySnapshot;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.edit.EditSessionService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.mirror.WarpMirrorService;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.PartPackageService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * The runtime's implementation of the plugin-facing Cubism facade.
 *
 * <p>Every accessor is permission-checked and scope-checked: reads require the corresponding
 * {@code turboism.cubism.*} permission of the owning plugin, and any call made after that plugin has
 * been disabled fails with {@link IllegalStateException} rather than touching the host, so a leaked
 * facade reference cannot outlive its plugin.
 *
 * <p>The snapshots handed out are immutable projections of host state taken at call time; they do not
 * track later host changes. Calls are expected to originate on the Cubism host thread. Where the host
 * offers no capability, the facade degrades to empty snapshots and no-op services instead of throwing.
 */
public final class CubismFacadeImpl implements CubismFacade, CubismFacadeNarrowable {

    @Override
    public dev.turboism.sdk.cubism.skinning.SkinningService skinning() {
        return physicsAndSkinningDelegate.skinning();
    }

    @Override
    public dev.turboism.sdk.cubism.deformpath.DeformPathService deformPaths() {
        return physicsAndSkinningDelegate.deformPaths();
    }

    @Override
    public dev.turboism.sdk.cubism.template.ModelTemplateService templates() {
        return physicsAndSkinningDelegate.templates();
    }

    @Override
    public dev.turboism.sdk.cubism.physics.PhysicsSimulatorService physicsSimulator() {
        return physicsAndSkinningDelegate.physicsSimulator();
    }

    @Override
    public dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService expressionPose() {
        return expressionAndMotionDelegate.expressionPose();
    }

    dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService expressionPose(
            final dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService live) {
        return expressionAndMotionDelegate.expressionPose(live);
    }

    @Override
    public dev.turboism.sdk.cubism.motionsync.MotionSyncService motionSync() {
        return expressionAndMotionDelegate.motionSync();
    }

    dev.turboism.sdk.cubism.motionsync.MotionSyncService motionSync(
            final dev.turboism.sdk.cubism.motionsync.MotionSyncService live) {
        return expressionAndMotionDelegate.motionSync(live);
    }

    @Override
    public dev.turboism.sdk.cubism.owhitarea.OwHitAreaService owHitAreas() {
        return expressionAndMotionDelegate.owHitAreas();
    }

    @Override
    public dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste() {
        return expressionAndMotionDelegate.shapeCopyPaste();
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationChainPoseService rotationChainPose() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.model.RotationChainPoseService unavailable =
                dev.turboism.sdk.cubism.model.RotationChainPoseService.unavailable();
        return new dev.turboism.sdk.cubism.model.RotationChainPoseService() {
            @Override
            public ChainValidationResult validateChain(
                    final List<dev.turboism.sdk.cubism.id.DeformerId> chainDeformerIds) {
                requireModelRead("cubism.rotationChainPose.validateChain");
                if (!source.isHostPresent() || !hasActiveModel()) return unavailable.validateChain(chainDeformerIds);
                return dev.turboism.sdk.cubism.model.RotationChainPoseService.forModel(
                                model().active(), authoringTransactions())
                        .validateChain(chainDeformerIds);
            }

            @Override
            public PoseSolveResult solveFk(final FkPoseRequest request) {
                Objects.requireNonNull(request, "request");
                if (request.executionMode() == ExecutionMode.DRY_RUN) {
                    requireModelRead("cubism.rotationChainPose.solveFk.dryRun");
                } else {
                    requireModelWrite("cubism.rotationChainPose.solveFk.commit");
                }
                if (!source.isHostPresent() || !hasActiveModel()) return unavailable.solveFk(request);
                return dev.turboism.sdk.cubism.model.RotationChainPoseService.forModel(
                                model().active(), authoringTransactions())
                        .solveFk(request);
            }

            @Override
            public PoseSolveResult solveIk(final IkPoseRequest request) {
                Objects.requireNonNull(request, "request");
                if (request.executionMode() == ExecutionMode.DRY_RUN) {
                    requireModelRead("cubism.rotationChainPose.solveIk.dryRun");
                } else {
                    requireModelWrite("cubism.rotationChainPose.solveIk.commit");
                }
                if (!source.isHostPresent() || !hasActiveModel()) return unavailable.solveIk(request);
                return dev.turboism.sdk.cubism.model.RotationChainPoseService.forModel(
                                model().active(), authoringTransactions())
                        .solveIk(request);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.owmotion.OwMotionService owMotions() {
        return owAndAnimationDelegate.owMotions();
    }

    @Override
    public dev.turboism.sdk.cubism.owuserdata.OwUserDataService owUserData() {
        return owAndAnimationDelegate.owUserData();
    }

    @Override
    public dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService owModelSettings() {
        return owAndAnimationDelegate.owModelSettings();
    }

    @Override
    public dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService animationParameterBookmarks() {
        return owAndAnimationDelegate.animationParameterBookmarks();
    }

    @Override
    public dev.turboism.sdk.cubism.owpreview.OwPreviewService owPreview() {
        return owAndAnimationDelegate.owPreview();
    }

    dev.turboism.sdk.cubism.owpreview.OwPreviewService owPreview(
            final dev.turboism.sdk.cubism.owpreview.OwPreviewService live) {
        return owAndAnimationDelegate.owPreview(live);
    }

    @Override
    public dev.turboism.sdk.cubism.owproject.OwProjectService owProject() {
        return owAndAnimationDelegate.owProject();
    }

    dev.turboism.sdk.cubism.owproject.OwProjectService owProject(
            final dev.turboism.sdk.cubism.owproject.OwProjectService live) {
        return owAndAnimationDelegate.owProject(live);
    }

    @Override
    public dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService owDiagnostics() {
        return owAndAnimationDelegate.owDiagnostics();
    }

    /** Project read permission. */
    public static final String PROJECT_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_PROJECT_READ;
    /** Model read permission. */
    public static final String MODEL_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_READ;
    /** Model write permission. */
    public static final String MODEL_WRITE_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_WRITE;
    /** Mesh read permission. */
    public static final String MESH_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_MESH_READ;
    /** Edit permission. */
    public static final String EDIT_PERMISSION = PermissionIds.TURBOISM_CUBISM_EDIT;

    static final HostSnapshotSource.HostSelection EMPTY_SELECTION =
            new HostSnapshotSource.HostSelection(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    final HostSnapshotSource source;
    final CubismPermissionGate permissionGate;
    final ImmutableSnapshotFactory snapshotFactory;
    private final CubismModelAccess rawModelAccess;
    private final CubismModelAccess modelAccess;
    private final CubismHistory history;
    private final AuthoringTransactionService authoringTransactions;
    private final dev.turboism.sdk.cubism.edit.EditSessionService editSessions;
    final dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror;
    final dev.turboism.sdk.cubism.skinning.SkinningService skinningService;
    final dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService;
    final dev.turboism.sdk.cubism.deformpath.DeformPathService deformPathService;
    private final dev.turboism.sdk.cubism.model.PartPackageService partPackageService;
    final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink;
    final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste;
    final dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush;
    final ModelingTempSnapshotService tempSnapshots;
    private final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime;
    final ParameterLifecycleCoordinator parameterLifecycle;
    final PartLifecycleCoordinator partLifecycle;
    final TextureAtlasLayoutService textureAtlasLayouts;
    final EditorObjectLifecycleCoordinator editorObjectLifecycle;
    final BooleanSupplier activeScope;
    final RuntimeTextureAtlasEditorUi textureAtlasEditorUi;
    final RuntimeTextureAtlasEditorSession textureAtlasEditorSession;
    final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms;
    private final RuntimePsdExportService psdExportService;
    private final RuntimePsdReplaceService psdReplaceService;
    /** Plugin scope auto-tied to atlas registrations; null outside the production composition. */
    final dev.turboism.sdk.plugin.DisposableScope pluginScope;

    final dev.turboism.core.event.PluginEventOwnerKey pluginEventOwner;
    final BooleanSupplier pluginSealed;
    final CubismEditorBridgePort editorBridgeServices;

    final Object animationGraphOwner = new Object();
    private final CubismFacadePhysicsAndSkinningDelegate physicsAndSkinningDelegate =
            new CubismFacadePhysicsAndSkinningDelegate(this);
    private final CubismFacadeExpressionAndMotionDelegate expressionAndMotionDelegate =
            new CubismFacadeExpressionAndMotionDelegate(this);
    private final CubismFacadeOwAndAnimationDelegate owAndAnimationDelegate =
            new CubismFacadeOwAndAnimationDelegate(this);
    private final CubismFacadeWorkspaceAndAtlasDelegate workspaceAndAtlasDelegate =
            new CubismFacadeWorkspaceAndAtlasDelegate(this);

    private CubismFacadeImpl(final Builder builder) {
        this.source = builder.source;
        this.permissionGate = builder.permissionGate;
        this.snapshotFactory = builder.snapshotFactory;
        this.parameterLifecycle = builder.parameterLifecycle;
        this.partLifecycle = builder.partLifecycle;
        this.textureAtlasLayouts = builder.resolveTextureAtlasLayouts();
        this.editorObjectLifecycle = builder.editorObjectLifecycle;
        this.activeScope = builder.activeScope;
        this.coreRuntime = builder.coreRuntime;
        this.textureAtlasEditorUi = builder.textureAtlasEditorUi;
        this.textureAtlasEditorSession = builder.textureAtlasEditorSession;
        this.textureAtlasAlgorithms = builder.textureAtlasAlgorithms;
        this.history = builder.history;
        this.authoringTransactions = builder.authoringTransactions;
        this.editSessions = builder.editSessions;
        this.warpMirror = builder.warpMirror;
        this.skinningService = builder.skinningService;
        this.modelTemplateService = builder.modelTemplateService;
        this.deformPathService = builder.deformPathService;
        this.partPackageService = builder.partPackageService;
        this.externalAppLink = builder.externalAppLink;
        this.shapeCopyPaste = builder.shapeCopyPaste;
        this.deformBrush = builder.deformBrush;
        this.tempSnapshots = builder.tempSnapshots;
        this.psdExportService = builder.psdExportService;
        this.psdReplaceService = builder.psdReplaceService;
        this.pluginScope = builder.pluginScope;
        this.pluginEventOwner = builder.pluginEventOwner;
        this.pluginSealed = builder.pluginSealed;
        this.editorBridgeServices = builder.editorBridgeServices;
        this.rawModelAccess = builder.modelAccess;
        this.modelAccess = CubismFacadeAdapters.permissionCheckedModelAccess(this, builder.modelAccess);
    }

    private CubismFacadeImpl(final CubismFacadeImpl parent, final CubismPermissionGate narrowedGate) {
        this.source = parent.source;
        this.permissionGate = Objects.requireNonNull(narrowedGate, "narrowedGate");
        this.snapshotFactory = parent.snapshotFactory;
        this.parameterLifecycle = parent.parameterLifecycle;
        this.partLifecycle = parent.partLifecycle;
        this.textureAtlasLayouts = parent.textureAtlasLayouts instanceof RuntimeTextureAtlasLayoutService runtimeLayouts
                ? runtimeLayouts.withPermissionGate(this.permissionGate)
                : parent.textureAtlasLayouts;
        this.editorObjectLifecycle = parent.editorObjectLifecycle;
        this.activeScope = parent.activeScope;
        this.coreRuntime = parent.coreRuntime;
        this.textureAtlasEditorUi = parent.textureAtlasEditorUi;
        this.textureAtlasEditorSession = parent.textureAtlasEditorSession;
        this.textureAtlasAlgorithms = parent.textureAtlasAlgorithms;
        this.history = parent.history;
        this.authoringTransactions = parent.authoringTransactions;
        this.editSessions = parent.editSessions;
        this.warpMirror = parent.warpMirror;
        this.skinningService = parent.skinningService;
        this.modelTemplateService = parent.modelTemplateService;
        this.deformPathService = parent.deformPathService;
        this.partPackageService = parent.partPackageService instanceof PermissionGateNarrowable<?> narrowable
                        && narrowable.withPermissionGate(this.permissionGate)
                                instanceof dev.turboism.sdk.cubism.model.PartPackageService narrowedPartPackages
                ? narrowedPartPackages
                : parent.partPackageService;
        this.externalAppLink = parent.externalAppLink;
        this.shapeCopyPaste = parent.shapeCopyPaste;
        this.deformBrush = parent.deformBrush;
        this.tempSnapshots = parent.tempSnapshots;
        this.psdExportService = parent.psdExportService;
        this.psdReplaceService = parent.psdReplaceService;
        this.pluginScope = parent.pluginScope;
        this.pluginEventOwner = parent.pluginEventOwner;
        this.pluginSealed = parent.pluginSealed;
        this.editorBridgeServices = parent.editorBridgeServices;
        this.rawModelAccess = parent.rawModelAccess;
        this.modelAccess = CubismFacadeAdapters.permissionCheckedModelAccess(this, parent.rawModelAccess);
    }

    /**
     * Derives a lightweight facade view sharing this facade's host snapshot source, lifecycle scope,
     * and audit channel while enforcing permissions narrowed to {@code allowedPermissions}.
     *
     * <p>The parent facade and its {@link CubismPermissionGate} remain unmodified. Every sub-service
     * method on the derived view evaluates against the narrowed permission gate and records denials
     * to the parent plugin's audit sink.</p>
     *
     * @param allowedPermissions narrowed permission grants for the derived view; must not be null
     * @return a new facade view bound to the narrowed permission gate
     */
    @Override
    public CubismFacadeImpl narrowPermissions(final List<PluginPermission> allowedPermissions) {
        return new CubismFacadeImpl(this, permissionGate.narrow(allowedPermissions));
    }

    /**
     * Creates a fluent builder for {@link CubismFacadeImpl}.
     *
     * @param source host snapshot source
     * @param permissionGate Cubism permission gate
     * @return a new facade builder
     */
    public static Builder builder(final HostSnapshotSource source, final CubismPermissionGate permissionGate) {
        return new Builder(source, permissionGate);
    }

    /**
     * Fluent builder for {@link CubismFacadeImpl}.
     */
    public static final class Builder {

        final HostSnapshotSource source;
        private final CubismPermissionGate permissionGate;
        private ImmutableSnapshotFactory snapshotFactory = new ImmutableSnapshotFactory();
        private CubismModelAccess modelAccess = CubismFacadeAdapters.unavailableModelAccess();
        private dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime =
                CubismFacadeAdapters.unavailableCoreRuntime();
        private ParameterLifecycleCoordinator parameterLifecycle = new ParameterLifecycleCoordinator();
        private PartLifecycleCoordinator partLifecycle = new PartLifecycleCoordinator();
        private TextureAtlasLayoutCoordinator textureAtlasLayoutCoordinator;
        private dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations;
        private TextureAtlasLayoutService textureAtlasLayoutService;
        private EditorObjectLifecycleCoordinator editorObjectLifecycle = new EditorObjectLifecycleCoordinator();
        private BooleanSupplier activeScope = () -> true;
        private RuntimeTextureAtlasEditorUi textureAtlasEditorUi = new RuntimeTextureAtlasEditorUi();
        private RuntimeTextureAtlasEditorSession textureAtlasEditorSession =
                RuntimeTextureAtlasEditorSession.unavailable();
        private RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms =
                new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        private CubismHistory history = CubismHistory.unavailable();
        private AuthoringTransactionService authoringTransactions = AuthoringTransactionService.unavailable();
        private EditSessionService editSessions = EditSessionService.unavailable();
        private WarpMirrorService warpMirror = WarpMirrorService.unavailable();
        private SkinningService skinningService = SkinningService.unavailable();
        private ModelTemplateService modelTemplateService = ModelTemplateService.unavailable();
        private DeformPathService deformPathService = DeformPathService.unavailable();
        private PartPackageService partPackageService = PartPackageService.unavailable();
        private ExternalAppLinkService externalAppLink = ExternalAppLinkService.unavailable();
        private ShapeCopyPasteService shapeCopyPaste = ShapeCopyPasteService.unavailable();
        private DeformBrushService deformBrush = DeformBrushService.unavailable();
        private ModelingTempSnapshotService tempSnapshots = ModelingTempSnapshotService.unavailable();
        private RuntimePsdExportService psdExportService;
        private RuntimePsdReplaceService psdReplaceService;
        private dev.turboism.sdk.plugin.DisposableScope pluginScope;
        private dev.turboism.core.event.PluginEventOwnerKey pluginEventOwner;
        private BooleanSupplier pluginSealed = () -> false;
        private CubismEditorBridgePort editorBridgeServices = CubismEditorBridgePort.unavailable();

        private Builder(final HostSnapshotSource source, final CubismPermissionGate permissionGate) {
            this.source = Objects.requireNonNull(source, "source");
            this.permissionGate = Objects.requireNonNull(permissionGate, "permissionGate");
        }

        Builder snapshotFactory(final ImmutableSnapshotFactory snapshotFactory) {
            this.snapshotFactory = Objects.requireNonNull(snapshotFactory, "snapshotFactory");
            return this;
        }

        /**
         * Sets the Cubism model access implementation.
         *
         * @param modelAccess Cubism model access
         * @return this builder
         */
        public Builder modelAccess(final CubismModelAccess modelAccess) {
            this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
            return this;
        }

        /**
         * Sets the Cubism Core runtime info.
         *
         * @param coreRuntime Cubism Core runtime info
         * @return this builder
         */
        public Builder coreRuntime(final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime) {
            this.coreRuntime = Objects.requireNonNull(coreRuntime, "coreRuntime");
            return this;
        }

        /**
         * Configures both model access and Core runtime info from a Core model backend.
         *
         * @param coreBackend runtime Core model backend
         * @return this builder
         */
        public Builder coreBackend(final dev.turboism.adapter.cubism.core.RuntimeCoreModelBackend coreBackend) {
            final dev.turboism.adapter.cubism.core.RuntimeCoreModelBackend checked =
                    Objects.requireNonNull(coreBackend, "coreBackend");
            this.modelAccess = Objects.requireNonNull(checked.modelAccess(), "modelAccess");
            this.coreRuntime = Objects.requireNonNull(checked.coreRuntimeInfo(), "coreRuntime");
            return this;
        }

        /**
         * Sets the parameter lifecycle coordinator.
         *
         * @param parameterLifecycle parameter lifecycle coordinator
         * @return this builder
         */
        public Builder parameterLifecycle(final ParameterLifecycleCoordinator parameterLifecycle) {
            this.parameterLifecycle = Objects.requireNonNull(parameterLifecycle, "parameterLifecycle");
            return this;
        }

        /**
         * Sets the part lifecycle coordinator.
         *
         * @param partLifecycle part lifecycle coordinator
         * @return this builder
         */
        public Builder partLifecycle(final PartLifecycleCoordinator partLifecycle) {
            this.partLifecycle = Objects.requireNonNull(partLifecycle, "partLifecycle");
            return this;
        }

        /**
         * Sets the texture atlas layout coordinator.
         *
         * @param textureAtlasLayouts texture atlas layout coordinator
         * @return this builder
         */
        public Builder textureAtlasLayouts(final TextureAtlasLayoutCoordinator textureAtlasLayouts) {
            this.textureAtlasLayoutCoordinator = Objects.requireNonNull(textureAtlasLayouts, "textureAtlasLayouts");
            this.textureAtlasLayoutService = null;
            return this;
        }

        /**
         * Sets the texture atlas native invocation coordinator.
         *
         * @param nativeInvocations texture atlas native invocation coordinator
         * @return this builder
         */
        public Builder nativeInvocations(
                final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
                        nativeInvocations) {
            this.nativeInvocations = Objects.requireNonNull(nativeInvocations, "nativeInvocations");
            return this;
        }

        Builder textureAtlasLayoutService(final TextureAtlasLayoutService textureAtlasLayoutService) {
            this.textureAtlasLayoutService = Objects.requireNonNull(textureAtlasLayoutService, "textureAtlasLayouts");
            return this;
        }

        /**
         * Sets the editor object lifecycle coordinator.
         *
         * @param editorObjectLifecycle editor object lifecycle coordinator
         * @return this builder
         */
        public Builder editorObjectLifecycle(final EditorObjectLifecycleCoordinator editorObjectLifecycle) {
            this.editorObjectLifecycle = Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle");
            return this;
        }

        /**
         * Sets the active plugin scope supplier.
         *
         * @param activeScope active scope supplier
         * @return this builder
         */
        public Builder activeScope(final BooleanSupplier activeScope) {
            this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
            return this;
        }

        /**
         * Sets the texture atlas editor UI service.
         *
         * @param textureAtlasEditorUi texture atlas editor UI service
         * @return this builder
         */
        public Builder textureAtlasEditorUi(final RuntimeTextureAtlasEditorUi textureAtlasEditorUi) {
            this.textureAtlasEditorUi = Objects.requireNonNull(textureAtlasEditorUi, "textureAtlasEditorUi");
            return this;
        }

        /**
         * Sets the texture atlas editor session.
         *
         * @param textureAtlasEditorSession texture atlas editor session
         * @return this builder
         */
        public Builder textureAtlasEditorSession(final RuntimeTextureAtlasEditorSession textureAtlasEditorSession) {
            this.textureAtlasEditorSession =
                    Objects.requireNonNull(textureAtlasEditorSession, "textureAtlasEditorSession");
            return this;
        }

        /**
         * Sets the texture atlas layout algorithm registry.
         *
         * @param textureAtlasAlgorithms texture atlas layout algorithm registry
         * @return this builder
         */
        public Builder textureAtlasAlgorithms(final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms) {
            this.textureAtlasAlgorithms = Objects.requireNonNull(textureAtlasAlgorithms, "textureAtlasAlgorithms");
            return this;
        }

        /**
         * Sets the Cubism history service.
         *
         * @param history Cubism history service
         * @return this builder
         */
        public Builder history(final CubismHistory history) {
            this.history = Objects.requireNonNull(history, "history");
            return this;
        }

        /**
         * Sets the authoring transaction service.
         *
         * @param authoringTransactions authoring transaction service
         * @return this builder
         */
        public Builder authoringTransactions(final AuthoringTransactionService authoringTransactions) {
            this.authoringTransactions = Objects.requireNonNull(authoringTransactions, "authoringTransactions");
            return this;
        }

        /**
         * Sets the optional runtime PSD export service.
         *
         * @param psdExportService PSD export service, or {@code null}
         * @return this builder
         */
        public Builder psdExportService(final RuntimePsdExportService psdExportService) {
            this.psdExportService = psdExportService;
            return this;
        }

        /**
         * Sets the optional runtime PSD replace service.
         *
         * @param psdReplaceService PSD replace service, or {@code null}
         * @return this builder
         */
        public Builder psdReplaceService(final RuntimePsdReplaceService psdReplaceService) {
            this.psdReplaceService = psdReplaceService;
            return this;
        }

        /**
         * Sets the plugin disposable scope bound to texture atlas registrations.
         *
         * @param pluginScope plugin disposable scope, or {@code null}
         * @return this builder
         */
        public Builder pluginScope(final dev.turboism.sdk.plugin.DisposableScope pluginScope) {
            this.pluginScope = pluginScope;
            return this;
        }

        /**
         * Sets the plugin event owner key used for broker-isolated listener subscriptions.
         *
         * @param pluginEventOwner plugin event owner key, or {@code null}
         * @return this builder
         */
        public Builder pluginEventOwner(final dev.turboism.core.event.PluginEventOwnerKey pluginEventOwner) {
            this.pluginEventOwner = pluginEventOwner;
            return this;
        }

        /**
         * Sets the plugin sealed state supplier.
         *
         * @param pluginSealed plugin sealed supplier
         * @return this builder
         */
        public Builder pluginSealed(final BooleanSupplier pluginSealed) {
            this.pluginSealed = Objects.requireNonNull(pluginSealed, "pluginSealed");
            return this;
        }

        /**
         * Sets the external-application editing session service.
         *
         * @param editSessions edit session service
         * @return this builder
         */
        public Builder editSessions(final dev.turboism.sdk.cubism.edit.EditSessionService editSessions) {
            this.editSessions = Objects.requireNonNull(editSessions, "editSessions");
            return this;
        }

        /**
         * Sets the warp mirror service.
         *
         * @param warpMirror warp mirror service
         * @return this builder
         */
        public Builder warpMirror(final WarpMirrorService warpMirror) {
            this.warpMirror = Objects.requireNonNull(warpMirror, "warpMirror");
            return this;
        }

        /**
         * Sets the Glue Skinning service.
         * @param skinningService Glue Skinning service
         * @return this builder */
        public Builder skinningService(final SkinningService skinningService) {
            this.skinningService = Objects.requireNonNull(skinningService, "skinningService");
            return this;
        }

        /**
         * Sets the Model Template service.
         * @param modelTemplateService Model Template service
         * @return this builder */
        public Builder modelTemplateService(final ModelTemplateService modelTemplateService) {
            this.modelTemplateService = Objects.requireNonNull(modelTemplateService, "modelTemplateService");
            return this;
        }

        /**
         * Sets the Deform Path service.
         * @param deformPathService Deform Path service
         * @return this builder */
        public Builder deformPathService(final DeformPathService deformPathService) {
            this.deformPathService = Objects.requireNonNull(deformPathService, "deformPathService");
            return this;
        }

        /**
         * Sets the Cubism {@code .cmp3} part package service.
         * @param partPackageService part package service
         * @return this builder */
        public Builder partPackageService(final PartPackageService partPackageService) {
            this.partPackageService = Objects.requireNonNull(partPackageService, "partPackageService");
            return this;
        }

        /**
         * Sets the External-Application WebSocket link service.
         * @param externalAppLink external-app link service
         * @return this builder */
        public Builder externalAppLink(final ExternalAppLinkService externalAppLink) {
            this.externalAppLink = Objects.requireNonNull(externalAppLink, "externalAppLink");
            return this;
        }

        /**
         * Sets the headless shape copy/paste service.
         * @param shapeCopyPaste shape copy/paste service
         * @return this builder */
        public Builder shapeCopyPaste(final ShapeCopyPasteService shapeCopyPaste) {
            this.shapeCopyPaste = Objects.requireNonNull(shapeCopyPaste, "shapeCopyPaste");
            return this;
        }

        /**
         * Sets the native deformation brush settings service.
         * @param deformBrush deform brush service
         * @return this builder */
        public Builder deformBrush(final DeformBrushService deformBrush) {
            this.deformBrush = Objects.requireNonNull(deformBrush, "deformBrush");
            return this;
        }

        /**
         * Sets the modeling-view temporary snapshot service.
         *
         * @param tempSnapshots modeling temporary snapshot service
         * @return this builder
         */
        public Builder tempSnapshots(final ModelingTempSnapshotService tempSnapshots) {
            this.tempSnapshots = Objects.requireNonNull(tempSnapshots, "tempSnapshots");
            return this;
        }

        /**
         * Sets the editor-backed native bridge services port.
         *
         * @param editorBridgeServices editor bridge port
         * @return this builder
         */
        public Builder editorBridgeServices(final CubismEditorBridgePort editorBridgeServices) {
            this.editorBridgeServices = Objects.requireNonNull(editorBridgeServices, "editorBridgeServices");
            return this;
        }

        /**
         * Builds the immutable {@link CubismFacadeImpl}.
         *
         * @return assembled facade
         */
        public CubismFacadeImpl build() {
            return new CubismFacadeImpl(this);
        }

        private TextureAtlasLayoutService resolveTextureAtlasLayouts() {
            if (textureAtlasLayoutService != null) {
                return textureAtlasLayoutService;
            }
            final TextureAtlasLayoutCoordinator coordinator = textureAtlasLayoutCoordinator != null
                    ? textureAtlasLayoutCoordinator
                    : new TextureAtlasLayoutCoordinator();
            if (nativeInvocations != null) {
                return new RuntimeTextureAtlasLayoutService(coordinator, permissionGate, nativeInvocations);
            }
            return new RuntimeTextureAtlasLayoutService(coordinator, permissionGate);
        }
    }

    @Override
    public CubismRuntimeSnapshot runtime() {
        return workspaceAndAtlasDelegate.runtime();
    }

    /**
     * Reads the runtime snapshot together with the host invalidation token it was taken at.
     *
     * <p>Callers that cache a snapshot can compare the version to decide whether a re-read is needed;
     * an unchanged version means the host reported no invalidation between the two reads.
     *
     * @return the snapshot and the host version it was observed at
     * @throws IllegalStateException     if the owning plugin has been disabled, making this facade
     *                                   reference stale
     * @throws CubismPermissionException if the owning plugin lacks the required read permission
     */
    public SnapshotWithVersion runtimeWithVersion() {
        return workspaceAndAtlasDelegate.runtimeWithVersion();
    }

    /**
     * Returns the original audit-capable gate for capability-aware read services.
     *
     * @return the audit-capable read permission gate
     */
    public CubismReadPermissionGate readPermissionGate() {
        return workspaceAndAtlasDelegate.readPermissionGate();
    }

    @Override
    public boolean isEditorForeground() {
        requireActiveScope();
        return source.isForeground();
    }

    @Override
    public CubismActivitySnapshot activity() {
        return workspaceAndAtlasDelegate.activity();
    }

    @Override
    public Optional<ProjectSnapshot> activeProject() {
        return workspaceAndAtlasDelegate.activeProject();
    }

    @Override
    public Optional<DocumentSnapshot> activeDocument() {
        return workspaceAndAtlasDelegate.activeDocument();
    }

    @Override
    public boolean controlModelTab(
            final String expectedId,
            final String targetId,
            final dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
        return workspaceAndAtlasDelegate.controlModelTab(expectedId, targetId, action);
    }

    @Override
    public List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        return workspaceAndAtlasDelegate.activeCanvasHints();
    }

    @Override
    public Optional<ModelSnapshot> activeModel() {
        return workspaceAndAtlasDelegate.activeModel();
    }

    @Override
    public dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime() {
        requireModelRead("coreRuntime");
        return CubismFacadeAdapters.permissionCheckedCoreRuntime(this, coreRuntime);
    }

    @Override
    public dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink() {
        return workspaceAndAtlasDelegate.externalAppLink();
    }

    @Override
    public dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush() {
        return workspaceAndAtlasDelegate.deformBrush();
    }

    @Override
    public ModelingTempSnapshotService tempSnapshots() {
        return workspaceAndAtlasDelegate.tempSnapshots();
    }

    @Override
    public boolean isHostPresent() {
        requireActiveScope();
        return source.isHostPresent();
    }

    @Override
    public dev.turboism.sdk.cubism.model.PartPackageService partPackages() {
        requireActiveScope();
        return CubismFacadeAdapters.partPackages(this, partPackageService);
    }

    @Override
    public CubismModelAccess model() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "model");
        return modelAccess;
    }

    /**
     * Runtime-internal availability probe for the bound model access: answers
     * {@code modelAccess.isAvailable()} without the permission or active-scope
     * checks {@link #model()} performs, so service-level probes stay free of
     * side effects and grants.
     *
     * @return {@code true} while the bound model access reports a live delegate
     */
    public boolean isModelAccessAvailable() {
        return modelAccess.isAvailable();
    }

    @Override
    public dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror() {
        return workspaceAndAtlasDelegate.warpMirror();
    }

    @Override
    public CubismHistory history() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "history");
        return CubismFacadeAdapters.historyView(this, history);
    }

    @Override
    public AuthoringTransactionService authoringTransactions() {
        requireActiveScope();
        return CubismFacadeAdapters.authoringTransactionsView(this, authoringTransactions);
    }

    @Override
    public dev.turboism.sdk.cubism.edit.EditSessionService edit() {
        requireActiveScope();
        return CubismFacadeAdapters.editSessionServiceView(this, editSessions);
    }

    @Override
    public TextureAtlasLayoutService textureAtlasLayouts() {
        requireActiveScope();
        return CubismFacadeAdapters.layoutServiceView(this, textureAtlasLayouts);
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService textureAtlasPolygonLayouts() {
        return workspaceAndAtlasDelegate.textureAtlasPolygonLayouts();
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession textureAtlasEditorSession() {
        requireActiveScope();
        return CubismFacadeAdapters.editorSessionView(this, textureAtlasEditorSession);
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms() {
        return workspaceAndAtlasDelegate.textureAtlasAlgorithms();
    }

    /**
     * The snapshot used when no host state is observable: no project, document or model, an empty
     * selection, and empty collections throughout.
     *
     * @return a fully empty runtime snapshot
     */
    public static CubismRuntimeSnapshot emptyRuntimeSnapshot() {
        return CubismFacadeWorkspaceAndAtlasDelegate.emptyRuntimeSnapshot();
    }

    boolean textureAtlasOwnerLive() {
        return activeScope.getAsBoolean() && !pluginSealed.getAsBoolean();
    }

    dev.turboism.sdk.plugin.DisposableScope pluginScope() {
        return pluginScope;
    }

    RuntimePsdExportService psdExportService() {
        return psdExportService;
    }

    RuntimePsdReplaceService psdReplaceService() {
        return psdReplaceService;
    }

    dev.turboism.adapter.cubism.permission.PermissionCheckedFacadeSupport permissionSupport() {
        return CubismFacadeAdapters.permissionSupport(this);
    }

    void requireModelRead(final String operation) {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, operation);
    }

    void requireModelWrite(final String operation) {
        requireActiveScope();
        permissionGate.require(MODEL_WRITE_PERMISSION, operation);
    }

    void requireFileRead(final String operation) {
        requireActiveScope();
        permissionGate.require(PermissionIds.TURBOISM_FILE_READ, operation);
    }

    void requireFileWrite(final String operation) {
        requireActiveScope();
        permissionGate.require(PermissionIds.TURBOISM_FILE_WRITE, operation);
    }

    void requireOwWrite(final String operation) {
        requireModelRead(operation);
        requireModelWrite(operation);
    }

    java.nio.file.Path resolveOwReadSource(final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
        return CubismFacadeAdapters.resolveOwReadSource(pluginId(), sourceFile);
    }

    java.nio.file.Path resolveOwWriteTarget(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
        return CubismFacadeAdapters.resolveOwWriteTarget(pluginId(), targetFile);
    }

    String pluginId() {
        return permissionGate.pluginId();
    }

    <T> T runProgrammaticExport(
            final dev.turboism.sdk.cubism.export.ExportLifecycleEvent.Kind kind,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId,
            final java.util.function.Supplier<T> action,
            final java.util.function.Predicate<T> successPredicate) {
        return CubismFacadeAdapters.runProgrammaticExport(
                this, kind, explicitModelId, targetName, commandId, action, successPredicate);
    }

    void requireActiveScope() {
        if (!activeScope.getAsBoolean()) {
            throw new IllegalStateException("Cubism service reference is stale because the owning plugin is disabled.");
        }
    }
}
