package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.List;
import java.util.Optional;

/** Package-private delegate for read-permission gates, external-app link, and texture-atlas facade services. */
final class CubismFacadeWorkspaceAndAtlasDelegate {

    private static final SelectionSnapshot EMPTY_RUNTIME_SELECTION =
            new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    private final CubismFacadeImpl facade;

    CubismFacadeWorkspaceAndAtlasDelegate(final CubismFacadeImpl facade) {
        this.facade = facade;
    }

    /** Returns the original audit-capable gate for capability-aware read services. */
    CubismReadPermissionGate readPermissionGate() {
        return facade.permissionGate::require;
    }

    /**
     * One normalized runtime read at SDK level.
     *
     * <p>The source owns the pairing, so the project, the document, the facade.model and the selection come
     * from one traversal and the active facade.model is never read through a second document read. Sources
     * that already hold SDK snapshots skip the intermediate {@code Host*} projection entirely;
     * host-shaped observations are projected here exactly as before. The permission gate still runs
     * before any invalidation version is computed.</p>
     */
    CubismRuntimeSnapshot runtime() {
        facade.requireActiveScope();
        return runtimeSnapshot();
    }

    SnapshotWithVersion runtimeWithVersion() {
        facade.requireActiveScope();
        final RuntimeRead read = observeRuntimeRead();
        return new SnapshotWithVersion(runtimeSnapshot(read), facade.source.versionOfSdkRuntime(read.observed()));
    }

    SelectionSnapshot selectionSnapshot() {
        facade.requireActiveScope();
        facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "selection");
        final SelectionSnapshot selection = facade.source.observeSdkSelection();
        return selection != null ? selection : EMPTY_RUNTIME_SELECTION;
    }

    Optional<ModelSnapshot> activeModelSlice() {
        facade.requireActiveScope();
        facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "activeModel");
        return observeActiveModel();
    }

    private RuntimeRead observeRuntimeRead() {
        final HostSnapshotSource.SdkRuntimeObservation observed = facade.source.observeSdkRuntime();
        if (observed.host() == null) {
            final Optional<DocumentSnapshot> document = Optional.ofNullable(observed.document());
            if (document.isPresent()) {
                facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "runtime");
            }
            final Optional<ProjectSnapshot> project = observed.project() != null && projectReadAllowed()
                    ? Optional.of(observed.project())
                    : Optional.empty();
            return new RuntimeRead(
                    project,
                    document,
                    document.flatMap(DocumentSnapshot::model),
                    observed.selection() != null ? observed.selection() : EMPTY_RUNTIME_SELECTION,
                    observed);
        }
        final HostSnapshotSource.Observation host = observed.host();
        // Project-read denial redacts only the project portion; the model portion stays readable.
        final Optional<HostSnapshotSource.HostProject> project = runtimeProjectSnapshot(host.project());
        if (host.document().isPresent() || host.model().isPresent() || hasSelection(host.selection())) {
            facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "runtime");
        }
        return new RuntimeRead(
                project.map(facade.snapshotFactory::project),
                host.document().map(facade.snapshotFactory::document),
                host.model().map(facade.snapshotFactory::model),
                facade.snapshotFactory.selection(host.selection()),
                observed);
    }

    private CubismRuntimeSnapshot runtimeSnapshot() {
        return runtimeSnapshot(observeRuntimeRead());
    }

    private CubismRuntimeSnapshot runtimeSnapshot(final RuntimeRead read) {
        final Optional<ModelSnapshot> model = read.model();
        return new CubismRuntimeSnapshot(
                read.project(),
                read.document(),
                model,
                read.selection(),
                model.map(ModelSnapshot::objects).orElseGet(List::of),
                model.map(ModelSnapshot::parameters).orElseGet(List::of),
                model.map(ModelSnapshot::artMeshes).orElseGet(List::of),
                model.map(ModelSnapshot::deformers).orElseGet(List::of));
    }

    /**
     * The normalized result of one runtime read: SDK-level snapshots plus the observation whose
     * evidence {@link HostSnapshotSource#versionOfSdkRuntime} versions.
     */
    private record RuntimeRead(
            Optional<ProjectSnapshot> project,
            Optional<DocumentSnapshot> document,
            Optional<ModelSnapshot> model,
            SelectionSnapshot selection,
            HostSnapshotSource.SdkRuntimeObservation observed) {}

    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink() {
        facade.requireActiveScope();
        final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService delegate = facade.externalAppLink;
        return new dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService() {
            private void requireRead(final String op) {
                facade.requireActiveScope();
                facade.permissionGate.require(PermissionIds.TURBOISM_NETWORK, op);
            }

            private void requireWrite(final String op) {
                facade.requireActiveScope();
                facade.permissionGate.require(PermissionIds.TURBOISM_NETWORK, op);
                facade.permissionGate.require(PermissionIds.TURBOISM_PROCESS, op);
            }

            @Override
            public boolean isAvailable() {
                requireRead("externalAppLink.isAvailable");
                return delegate.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus status() {
                requireRead("externalAppLink.status");
                return delegate.status();
            }

            @Override
            public List<dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary> activeSessions() {
                requireRead("externalAppLink.activeSessions");
                return delegate.activeSessions();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult start(
                    final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig config) {
                requireWrite("externalAppLink.start");
                return delegate.start(config);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult stop() {
                requireWrite("externalAppLink.stop");
                return delegate.stop();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult restart(
                    final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig config) {
                requireWrite("externalAppLink.restart");
                return delegate.restart(config);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppAuthState getAuth(
                    final String clientToken, final String origin) {
                requireRead("externalAppLink.getAuth");
                return delegate.getAuth(clientToken, origin);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult setAuth(
                    final String clientToken, final String origin, final boolean authorized) {
                requireWrite("externalAppLink.setAuth");
                return delegate.setAuth(clientToken, origin, authorized);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult revokeAuth(
                    final String clientToken, final String origin) {
                requireWrite("externalAppLink.revokeAuth");
                return delegate.revokeAuth(clientToken, origin);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult saveAuth() {
                requireWrite("externalAppLink.saveAuth");
                return delegate.saveAuth();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult clearOldAuth() {
                requireWrite("externalAppLink.clearOldAuth");
                return delegate.clearOldAuth();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult resetAuth() {
                requireWrite("externalAppLink.resetAuth");
                return delegate.resetAuth();
            }

            @Override
            public List<dev.turboism.sdk.cubism.externalapp.ExternalAppAuthorizedClient> listAuthorizedClients() {
                requireRead("externalAppLink.listAuthorizedClients");
                return delegate.listAuthorizedClients();
            }
        };
    }

    dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush() {
        facade.requireActiveScope();
        final dev.turboism.sdk.cubism.deformbrush.DeformBrushService delegate = facade.deformBrush;
        return new dev.turboism.sdk.cubism.deformbrush.DeformBrushService() {
            private void requireRead(final String op) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, op);
            }

            private void requireWrite(final String op) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, op);
            }

            @Override
            public boolean isAvailable() {
                requireRead("deformBrush.isAvailable");
                return delegate.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities capabilities() {
                requireRead("deformBrush.capabilities");
                return delegate.capabilities();
            }

            @Override
            public dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot read(
                    final dev.turboism.sdk.cubism.deformbrush.DeformBrushKind kind) {
                requireRead("deformBrush.read");
                return delegate.read(kind);
            }

            @Override
            public java.util.Map<
                            dev.turboism.sdk.cubism.deformbrush.DeformBrushKind,
                            dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot>
                    readAll() {
                requireRead("deformBrush.readAll");
                return delegate.readAll();
            }

            @Override
            public dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot update(
                    final dev.turboism.sdk.cubism.deformbrush.DeformBrushKind kind,
                    final dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate update) {
                requireWrite("deformBrush.update");
                final String subject = kind == null ? null : kind.name();
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        delegate,
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_DEFORM_BRUSH_SETTINGS,
                        subject,
                        () -> delegate.update(kind, update),
                        java.util.Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot setShape(
                    final dev.turboism.sdk.cubism.deformbrush.DeformBrushKind kind,
                    final dev.turboism.sdk.cubism.deformbrush.DeformBrushShape shape) {
                requireWrite("deformBrush.setShape");
                final String subject = kind == null ? null : kind.name();
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        delegate,
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_DEFORM_BRUSH_SETTINGS,
                        subject,
                        () -> delegate.setShape(kind, shape),
                        java.util.Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot setRotationDegrees(
                    final dev.turboism.sdk.cubism.deformbrush.DeformBrushKind kind, final float rotationDegrees) {
                requireWrite("deformBrush.setRotationDegrees");
                final String subject = kind == null ? null : kind.name();
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        delegate,
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_DEFORM_BRUSH_SETTINGS,
                        subject,
                        () -> delegate.setRotationDegrees(kind, rotationDegrees),
                        java.util.Objects::nonNull);
            }
        };
    }

    dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots() {
        facade.requireActiveScope();
        final dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService delegate = facade.tempSnapshots;
        return new dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService() {
            private void requireRead(final String op) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, op);
            }

            private void requireWrite(final String op) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, op);
            }

            @Override
            public boolean isAvailable() {
                requireRead("tempSnapshots.isAvailable");
                return delegate.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState state() {
                requireRead("tempSnapshots.state");
                return delegate.state();
            }

            @Override
            public dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult save(final int slotIndex) {
                requireWrite("tempSnapshots.save");
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        delegate,
                        dev.turboism.sdk.cubism.event.CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                        "slot-" + slotIndex,
                        () -> delegate.save(slotIndex),
                        dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult::succeeded);
            }

            @Override
            public dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult show(final int slotIndex) {
                requireWrite("tempSnapshots.show");
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        delegate,
                        dev.turboism.sdk.cubism.event.CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                        "slot-" + slotIndex,
                        () -> delegate.show(slotIndex),
                        dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult::succeeded);
            }

            @Override
            public dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult toggle(final int slotIndex) {
                requireWrite("tempSnapshots.toggle");
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        delegate,
                        dev.turboism.sdk.cubism.event.CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                        "slot-" + slotIndex,
                        () -> delegate.toggle(slotIndex),
                        dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult::succeeded);
            }

            @Override
            public dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult hide() {
                requireWrite("tempSnapshots.hide");
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        delegate,
                        dev.turboism.sdk.cubism.event.CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                        null,
                        delegate::hide,
                        dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult::succeeded);
            }
        };
    }

    dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService textureAtlasPolygonLayouts() {
        facade.requireActiveScope();
        if (!(facade.textureAtlasLayouts
                instanceof dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService delegate)) {
            return dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService.unavailable();
        }
        return new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService() {
            @Override
            public boolean isAvailable() {
                return delegate.isAvailable();
            }

            @Override
            public Optional<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot> currentPolygon() {
                facade.requireActiveScope();
                return delegate.currentPolygon();
            }

            @Override
            public dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult apply(
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutTarget target,
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan plan) {
                facade.requireActiveScope();
                return delegate.apply(target, plan);
            }
        };
    }

    dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms() {
        facade.requireActiveScope();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry delegate = facade.textureAtlasAlgorithms;
        return CubismFacadeAdapters.algorithmRegistryView(facade, delegate);
    }

    /**
     * Owner liveness for texture-atlas algorithm registrations: the facade scope must be
     * active AND the plugin scope must not be sealed for teardown. The seal observation
     * is wired by the services factory; once the lifecycle exposes {@code
     * DisposableScope.isSealed()} it is passed as the {@code facade.pluginSealed} supplier so
     * dispatch cannot start or commit after the admission seal while disable/shutdown
     * is still running.
     */

    /**
     * The plugin-owned disposal scope registrations are mirrored into, or {@code null}
     * when this facade was composed without one. Read at registration time so a scope
     * bound after the facade is created still captures later registrations.
     */
    dev.turboism.sdk.plugin.DisposableScope pluginScope() {
        return facade.pluginScope;
    }

    private Optional<HostSnapshotSource.HostProject> runtimeProjectSnapshot(
            final Optional<HostSnapshotSource.HostProject> project) {
        if (project.isEmpty()) {
            return Optional.empty();
        }
        // runtime() redacts only the project portion on project-read denial so facade.model-read plugins can
        // still inspect
        // facade.model state.
        return projectReadAllowed() ? project : Optional.empty();
    }

    private boolean projectReadAllowed() {
        try {
            facade.permissionGate.require(CubismFacadeImpl.PROJECT_READ_PERMISSION, "runtime");
            return true;
        } catch (CubismPermissionException ignored) {
            return false;
        }
    }

    private boolean hasSelection(final HostSnapshotSource.HostSelection selection) {
        return !selection.selectedObjectIds().isEmpty()
                || selection.activeParameterId().isPresent()
                || selection.activeArtMeshId().isPresent()
                || selection.activeDeformerId().isPresent();
    }

    dev.turboism.sdk.cubism.CubismActivitySnapshot activity() {
        facade.requireActiveScope();
        facade.permissionGate.require(CubismFacadeImpl.PROJECT_READ_PERMISSION, "activity");
        final HostSnapshotSource.SdkRuntimeObservation observed = facade.source.observeSdkRuntime();
        final Optional<dev.turboism.sdk.cubism.ProjectSnapshot> project = observed.host() != null
                ? observed.host().project().map(facade.snapshotFactory::project)
                : Optional.ofNullable(observed.project());
        return new dev.turboism.sdk.cubism.CubismActivitySnapshot(
                facade.source.isForeground(), project, java.time.Instant.now());
    }

    Optional<dev.turboism.sdk.cubism.ProjectSnapshot> activeProject() {
        facade.requireActiveScope();
        facade.permissionGate.require(CubismFacadeImpl.PROJECT_READ_PERMISSION, "activeProject");
        final HostSnapshotSource.SdkRuntimeObservation observed = facade.source.observeSdkRuntime();
        return observed.host() != null
                ? observed.host().project().map(facade.snapshotFactory::project)
                : Optional.ofNullable(observed.project());
    }

    Optional<dev.turboism.sdk.cubism.DocumentSnapshot> activeDocument() {
        facade.requireActiveScope();
        facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "activeDocument");
        return observeActiveDocument();
    }

    private Optional<dev.turboism.sdk.cubism.DocumentSnapshot> observeActiveDocument() {
        final HostSnapshotSource.SdkDocumentObservation observed = facade.source.observeSdkDocument();
        return observed.host() != null
                ? observed.host().document().map(facade.snapshotFactory::document)
                : Optional.ofNullable(observed.document());
    }

    boolean controlModelTab(
            String expectedId, String targetId, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
        facade.requireActiveScope();
        final String operation = "controlModelTab";
        facade.permissionGate.require(CubismFacadeImpl.PROJECT_READ_PERMISSION, operation);
        facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, operation);
        facade.permissionGate.require(CubismFacadeImpl.MODEL_WRITE_PERMISSION, operation);
        final dev.turboism.sdk.cubism.event.CubismOperation semanticOperation =
                action == dev.turboism.sdk.cubism.CubismFacade.ModelTabAction.CLOSE_CLEAN
                        ? dev.turboism.sdk.cubism.event.CubismOperation.CLOSE_DOCUMENT
                        : dev.turboism.sdk.cubism.event.CubismOperation.SWITCH_DOCUMENT;
        final String subjectId = resolveModelTabSubjectId(targetId, expectedId);
        return CubismFacadeAdapters.runSemanticWithOutcome(
                facade,
                semanticOperation,
                subjectId,
                () -> facade.source.controlModelTab(expectedId, targetId, action),
                Boolean::booleanValue);
    }

    private static String resolveModelTabSubjectId(final String targetId, final String expectedId) {
        if (targetId != null && !targetId.isBlank()) {
            return targetId;
        }
        if (expectedId != null && !expectedId.isBlank()) {
            return expectedId;
        }
        return "controlModelTab";
    }

    List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        facade.requireActiveScope();
        facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "activeCanvasHints");
        return facade.source.activeCanvasHints();
    }

    Optional<dev.turboism.sdk.cubism.ModelSnapshot> activeModel() {
        facade.requireActiveScope();
        facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "activeModel");
        return observeActiveModel();
    }

    private Optional<dev.turboism.sdk.cubism.ModelSnapshot> observeActiveModel() {
        final HostSnapshotSource.SdkDocumentObservation observed = facade.source.observeSdkDocument();
        if (observed.host() != null) {
            return observed.host().model().map(facade.snapshotFactory::model);
        }
        final Optional<dev.turboism.sdk.cubism.DocumentSnapshot> document = Optional.ofNullable(observed.document());
        return document.filter(active -> active.kind() == dev.turboism.sdk.cubism.DocumentKind.MODEL)
                .flatMap(dev.turboism.sdk.cubism.DocumentSnapshot::model);
    }

    dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror() {
        facade.requireActiveScope();
        final dev.turboism.sdk.cubism.mirror.WarpMirrorService delegate = facade.warpMirror;
        return new dev.turboism.sdk.cubism.mirror.WarpMirrorService() {
            @Override
            public dev.turboism.sdk.cubism.mirror.WarpMirrorResult apply(
                    final dev.turboism.sdk.cubism.mirror.WarpMirrorRequest request) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "warpMirror.apply");
                facade.permissionGate.require(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "warpMirror.apply");
                final String subject = request == null || request.target() == null
                        ? null
                        : request.target().value();
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        delegate,
                        dev.turboism.sdk.cubism.event.CubismOperation.MIRROR_WARP_DEFORMER,
                        subject,
                        () -> delegate.apply(request),
                        result -> result != null
                                && result.outcome() == dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome.APPLIED);
            }
        };
    }

    static dev.turboism.sdk.cubism.CubismRuntimeSnapshot emptyRuntimeSnapshot() {
        return new dev.turboism.sdk.cubism.CubismRuntimeSnapshot(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new dev.turboism.sdk.cubism.SelectionSnapshot(
                        CubismFacadeImpl.EMPTY_SELECTION.selectedObjectIds(),
                        CubismFacadeImpl.EMPTY_SELECTION.activeParameterId(),
                        CubismFacadeImpl.EMPTY_SELECTION.activeArtMeshId(),
                        CubismFacadeImpl.EMPTY_SELECTION.activeDeformerId()),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }
}
