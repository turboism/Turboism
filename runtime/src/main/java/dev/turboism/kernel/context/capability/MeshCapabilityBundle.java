package dev.turboism.kernel.context.capability;

import dev.turboism.adapter.cubism.archive.NativeDocumentArchiveBridge;
import dev.turboism.adapter.cubism.archive.RuntimeDocumentArchiveService;
import dev.turboism.adapter.cubism.guide.RuntimeModelingGuideService;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.mesh.NativeMeshMirrorBridge;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshEditContributionSurface;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshEditService;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshEditUiService;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorAxisService;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorControl;
import dev.turboism.adapter.cubism.mirror.RuntimeObjectMirrorRelationService;
import dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge;
import dev.turboism.adapter.cubism.warpalt.NativeWarpAltMirrorBridge;
import dev.turboism.adapter.cubism.warpalt.RuntimeViewContextMenuRegistry;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.MeshMirrorControl;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Immutable capability bundle holding mesh and warp authoring services for a plugin context.
 *
 * @param meshEditService mesh edit service
 * @param meshMirrorControlService mesh mirror control service
 * @param meshEditContributionSurfaceService mesh edit contribution surface service
 * @param artMeshMirrorService ArtMesh mirror service
 * @param warpAltMirrorParticipationService warp alt-mirror participation service
 * @param viewContextMenuRegistry view context menu registry
 * @param objectMirrorRelationService object mirror relation service
 * @param modelingGuideService modeling guide service
 * @param documentArchiveExtensionService document archive extension service
 */
public record MeshCapabilityBundle(
        MeshEditService meshEditService,
        MeshMirrorControl meshMirrorControlService,
        MeshEditContributionSurface meshEditContributionSurfaceService,
        ArtMeshMirrorService artMeshMirrorService,
        WarpAltMirrorParticipation warpAltMirrorParticipationService,
        ViewContextMenuRegistry viewContextMenuRegistry,
        ObjectMirrorRelationService objectMirrorRelationService,
        ModelingGuideService modelingGuideService,
        DocumentArchiveExtensionService documentArchiveExtensionService) {

    /**
     * Validates that all required mesh capability services are non-null.
     *
     * @param meshEditService mesh edit service
     * @param meshMirrorControlService mesh mirror control service
     * @param meshEditContributionSurfaceService mesh edit contribution surface service
     * @param artMeshMirrorService ArtMesh mirror service
     * @param warpAltMirrorParticipationService warp alt-mirror participation service
     * @param viewContextMenuRegistry view context menu registry
     * @param objectMirrorRelationService object mirror relation service
     * @param modelingGuideService modeling guide service
     * @param documentArchiveExtensionService document archive extension service
     */
    public MeshCapabilityBundle {
        Objects.requireNonNull(meshEditService, "meshEditService");
        Objects.requireNonNull(meshMirrorControlService, "meshMirrorControlService");
        Objects.requireNonNull(meshEditContributionSurfaceService, "meshEditContributionSurfaceService");
        Objects.requireNonNull(artMeshMirrorService, "artMeshMirrorService");
        Objects.requireNonNull(warpAltMirrorParticipationService, "warpAltMirrorParticipationService");
        Objects.requireNonNull(viewContextMenuRegistry, "viewContextMenuRegistry");
        Objects.requireNonNull(objectMirrorRelationService, "objectMirrorRelationService");
        Objects.requireNonNull(modelingGuideService, "modelingGuideService");
    }

    /**
     * Assembles mesh and warp authoring services for a plugin context.
     *
     * @param hostAccess verified host adapter access, or {@code null} in safe mode
     * @param dependencies plugin capability inputs
     * @param boundaryProxy shared SDK boundary service gateway
     * @return assembled mesh capability bundle
     */
    public static MeshCapabilityBundle create(
            final RuntimeHostAdapterAccess hostAccess,
            final CapabilityBundleInputs dependencies,
            final BoundaryServiceGateway boundaryProxy) {
        Objects.requireNonNull(boundaryProxy, "boundaryProxy");
        final RuntimeMeshMirrorAxisService sharedMeshMirrorAxis =
                hostAccess == null ? new RuntimeMeshMirrorAxisService() : hostAccess.meshMirrorAxisService();
        final RuntimeMeshEditUiService sharedMeshEditUi =
                hostAccess == null ? new RuntimeMeshEditUiService() : hostAccess.meshEditUiService();
        final PermissionChecker meshPermissionChecker = PermissionChecker.from(new CubismPermissionGate(
                dependencies.descriptor().id(),
                dependencies.permissions(),
                dependencies.cubismAuditSink(),
                dependencies.clock()));
        final DisposableScope scope = dependencies.disposableScope();
        final SemanticOperationLifecycleCoordinator semanticLifecycle =
                hostAccess == null ? null : hostAccess.editorObjectLifecycle().semantic();
        final RuntimeMeshEditService runtimeMeshEditService = hostAccess == null
                ? new RuntimeMeshEditService()
                : new RuntimeMeshEditService(hostAccess.meshEditLifecycleEvents());
        final MeshEditService meshEditService =
                gate(MeshEditService.class, runtimeMeshEditService, meshPermissionChecker, scope, boundaryProxy);
        final dev.turboism.adapter.cubism.warpalt.RuntimeArtMeshMirrorService runtimeArtMeshMirrorService = hostAccess
                        == null
                ? NativeArtMeshSymmetryBridge.service()
                : dev.turboism.adapter.cubism.warpalt.RuntimeArtMeshMirrorService.forSession(
                        NativeArtMeshSymmetryBridge.service(),
                        hostAccess.artMeshMirrorLifecycleEvents(),
                        semanticLifecycle == null
                                ? null
                                : (operation, origin, subjectId, admittedOutcome) -> semanticLifecycle.runWithOutcome(
                                        operation,
                                        origin,
                                        subjectId,
                                        admittedOutcome::getAsBoolean,
                                        Boolean::booleanValue));
        final ArtMeshMirrorService artMeshMirrorService = gate(
                ArtMeshMirrorService.class, runtimeArtMeshMirrorService, meshPermissionChecker, scope, boundaryProxy);
        final WarpAltMirrorParticipation warpAltMirrorParticipationService = gate(
                WarpAltMirrorParticipation.class,
                NativeWarpAltMirrorBridge.moveParticipation(),
                meshPermissionChecker,
                scope,
                boundaryProxy);
        final ViewContextMenuRegistry viewContextMenuRegistry = gate(
                ViewContextMenuRegistry.class,
                RuntimeViewContextMenuRegistry.getInstance(),
                meshPermissionChecker,
                scope,
                boundaryProxy);
        final MeshMirrorControl meshMirrorControlService = gate(
                MeshMirrorControl.class,
                RuntimeMeshMirrorControl.forSession(sharedMeshMirrorAxis),
                meshPermissionChecker,
                scope,
                boundaryProxy);
        final MeshEditContributionSurface meshEditContributionSurfaceService = gate(
                MeshEditContributionSurface.class,
                new RuntimeMeshEditContributionSurface(NativeMeshMirrorBridge.participation(), sharedMeshEditUi),
                meshPermissionChecker,
                scope,
                boundaryProxy);
        final PluginEventOwnerKey pluginEventOwner = dependencies.eventBus() instanceof PluginEventBus pluginEventBus
                ? pluginEventBus.owner()
                : dependencies
                        .eventBroker()
                        .pluginOwner(dependencies.descriptor().id());
        final ObjectMirrorRelationService objectMirrorRelationService;
        if (hostAccess == null) {
            objectMirrorRelationService = ObjectMirrorRelationService.unavailable();
        } else {
            final RuntimeObjectMirrorRelationService.SemanticLifecycleRunner semanticRunner = semanticLifecycle == null
                    ? null
                    : (operation, origin, subjectId, admittedOutcome) -> semanticLifecycle.runWithOutcome(
                            operation, origin, subjectId, admittedOutcome::getAsBoolean, Boolean::booleanValue);
            objectMirrorRelationService = new RuntimeObjectMirrorRelationService(
                    dependencies.descriptor().id(),
                    meshPermissionChecker,
                    hostAccess.mirrorRelations(),
                    scope,
                    dependencies.eventBroker(),
                    pluginEventOwner,
                    semanticRunner,
                    hostAccess.mirrorRelationLifecycleEvents());
        }
        final RuntimeModelingGuideService runtimeModelingGuideService = hostAccess == null
                ? new RuntimeModelingGuideService(dependencies.eventBroker(), pluginEventOwner)
                : new RuntimeModelingGuideService(
                        dependencies.eventBroker(),
                        pluginEventOwner,
                        hostAccess.modelingGuideLifecycleEvents(),
                        semanticLifecycle == null
                                ? null
                                : (operation, origin, subjectId, admittedOutcome) -> semanticLifecycle.runWithOutcome(
                                        operation,
                                        origin,
                                        subjectId,
                                        admittedOutcome::getAsBoolean,
                                        Boolean::booleanValue));
        final ModelingGuideService modelingGuideService = gate(
                ModelingGuideService.class, runtimeModelingGuideService, meshPermissionChecker, scope, boundaryProxy);
        final DocumentArchiveExtensionService documentArchiveExtensionService = gate(
                DocumentArchiveExtensionService.class,
                new PluginScopedDocumentArchiveExtensionService(
                        NativeDocumentArchiveBridge.service(), dependencies.eventBroker(), pluginEventOwner),
                meshPermissionChecker,
                scope,
                boundaryProxy);
        return new MeshCapabilityBundle(
                meshEditService,
                meshMirrorControlService,
                meshEditContributionSurfaceService,
                artMeshMirrorService,
                warpAltMirrorParticipationService,
                viewContextMenuRegistry,
                objectMirrorRelationService,
                modelingGuideService,
                documentArchiveExtensionService);
    }

    /**
     * Registers one mesh or warp service's gate table on the shared boundary proxy and wraps its
     * delegate in a single boundary layer. The scope is only used to adopt returned registrations:
     * these services are admitted by the catalogue that hands them out, so no per-call liveness
     * fence is layered on top of the plugin generation guard.
     */
    private static <T> T gate(
            final Class<T> api,
            final T delegate,
            final PermissionChecker checker,
            final DisposableScope scope,
            final BoundaryServiceGateway boundaryProxy) {
        boundaryProxy.registerServiceGate(api, checker, scope, null, ServiceGateInstaller.rowsFor(api), false);
        return boundaryProxy.wrap(delegate, api);
    }

    /**
     * Registers all services provided by this bundle into the given service directory registrar.
     *
     * @param directory service directory registrar
     */
    public void registerServices(final ServiceDirectoryRegistrar directory) {
        directory.installWhenPresent(PluginService.MESH_EDIT, () -> meshEditService);
        directory.installWhenPresent(
                PluginService.WARP_ALT_MIRROR_PARTICIPATION, () -> warpAltMirrorParticipationService);
        directory.installWhenPresent(PluginService.VIEW_CONTEXT_MENU, () -> viewContextMenuRegistry);
        directory.installWhenPresent(PluginService.ART_MESH_MIRROR, () -> artMeshMirrorService);
        directory.installWhenPresent(PluginService.MESH_MIRROR_CONTROL, () -> meshMirrorControlService);
        directory.installWhenPresent(PluginService.MESH_EDIT_CONTRIBUTION, () -> meshEditContributionSurfaceService);
        directory.install(
                PluginService.OBJECT_MIRROR_RELATIONS,
                () -> objectMirrorRelationService,
                ObjectMirrorRelationService::unavailable);
        directory.install(PluginService.MODELING_GUIDES, () -> modelingGuideService, ModelingGuideService::unavailable);
        directory.install(
                PluginService.DOCUMENT_ARCHIVE_EXTENSIONS,
                () -> documentArchiveExtensionService,
                DocumentArchiveExtensionService::unavailable);
    }

    private static final class PluginScopedDocumentArchiveExtensionService implements DocumentArchiveExtensionService {

        private final RuntimeDocumentArchiveService delegate;
        private final RuntimeEventBroker eventBroker;
        private final PluginEventOwnerKey owner;

        private PluginScopedDocumentArchiveExtensionService(
                final RuntimeDocumentArchiveService delegate,
                final RuntimeEventBroker eventBroker,
                final PluginEventOwnerKey owner) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.eventBroker = eventBroker;
            this.owner = Objects.requireNonNull(owner, "owner");
        }

        @Override
        public Optional<String> readUtf8(final String documentId, final String namespace) {
            return delegate.readUtf8(documentId, namespace);
        }

        @Override
        public void writeUtf8(final String documentId, final String namespace, final String jsonUtf8) {
            delegate.writeUtf8(documentId, namespace, jsonUtf8);
        }

        @Override
        public void remove(final String documentId, final String namespace) {
            delegate.remove(documentId, namespace);
        }

        @Override
        public DocumentArchiveSettings settings() {
            return delegate.settings();
        }

        @Override
        public Registration onSettingsChanged(final Consumer<DocumentArchiveSettings> listener) {
            if (eventBroker == null || delegate.attachedEventBroker() == eventBroker) {
                return delegate.onSettingsChanged(owner, listener);
            }
            return delegate.onSettingsChanged(eventBroker, owner, listener);
        }

        @Override
        public boolean isAvailable() {
            return delegate.isAvailable();
        }
    }
}
