package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link CubismModel} view for one facade scope. */
final class PermissionCheckedModel implements CubismModel {
    private static final String EXPORT_MOC_OPERATION = "model.exportMoc";

    private final PermissionCheckedFacadeSupport facade;
    private final Object wrapperOwner = new Object();
    private final CubismModel delegate;
    private final PermissionCheckedModelParametersDelegate parametersDelegate;
    private final PermissionCheckedModelTexturesAndPartsDelegate texturesAndPartsDelegate;
    private final PermissionCheckedModelGeometryDelegate geometryDelegate;
    private final PermissionCheckedModelExtensionsDelegate extensionsDelegate;

    PermissionCheckedModel(final PermissionCheckedFacadeSupport facade, final CubismModel delegate) {
        this.facade = facade;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.parametersDelegate = new PermissionCheckedModelParametersDelegate(facade, this, this.delegate);
        this.texturesAndPartsDelegate =
                new PermissionCheckedModelTexturesAndPartsDelegate(facade, this, this.wrapperOwner, this.delegate);
        this.geometryDelegate =
                new PermissionCheckedModelGeometryDelegate(facade, this, this.wrapperOwner, this.delegate);
        this.extensionsDelegate = new PermissionCheckedModelExtensionsDelegate(facade, this.delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.id.ModelId id() {
        facade.requireModelRead("model.id");
        return delegate.id();
    }

    @Override
    public ReadScope openReadScope() {
        facade.requireModelRead("model.openReadScope");
        return delegate.openReadScope();
    }

    @Override
    public String name() {
        facade.requireModelRead("model.name");
        return delegate.name();
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("model.setName");
        final String value = Objects.requireNonNull(name, "name");
        if (value.strip().isEmpty()) throw new IllegalArgumentException("name must not be blank");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_MODEL_SETTINGS, delegate.id().value(), () -> delegate.setName(value));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ModelInstance> modelInstances() {
        facade.requireModelRead("model.modelInstances");
        return delegate.modelInstances();
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.model.ModelInstance> currentModelInstance() {
        facade.requireModelRead("model.currentModelInstance");
        return delegate.currentModelInstance();
    }

    @Override
    public boolean modelEditing() {
        facade.requireModelRead("model.modelEditing");
        return delegate.modelEditing();
    }

    @Override
    public dev.turboism.sdk.cubism.core.MocInfo mocInfo() {
        facade.requireModelRead("model.mocInfo");
        return delegate.mocInfo();
    }

    @Override
    public dev.turboism.sdk.cubism.model.CubismMocExport exportMoc(
            final dev.turboism.sdk.cubism.model.CubismMocExportSettings settings) {
        facade.requireModelRead(EXPORT_MOC_OPERATION);
        final dev.turboism.sdk.cubism.id.ModelId id = delegate.id();
        return facade.runProgrammaticExport(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                id == null ? null : id.value(),
                Optional.empty(),
                EXPORT_MOC_OPERATION,
                () -> delegate.exportMoc(settings),
                Objects::nonNull);
    }

    @Override
    public dev.turboism.sdk.cubism.model.CubismRenderedPixels renderPixels(final int width, final int height) {
        facade.requireModelRead("model.renderPixels");
        return delegate.renderPixels(width, height);
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelProfile profile() {
        facade.requireModelRead("model.profile");
        return delegate.profile();
    }

    @Override
    public dev.turboism.sdk.cubism.model.PhysicsSettings physicsSettings() {
        facade.requireModelRead("model.physicsSettings");
        return delegate.physicsSettings();
    }

    @Override
    public void replacePhysicsSettings(final dev.turboism.sdk.cubism.model.PhysicsSettings.DocumentSpec document) {
        facade.requireModelWrite("model.replacePhysicsSettings");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PHYSICS_SETTINGS,
                delegate.id().value(),
                () -> delegate.replacePhysicsSettings(document));
    }

    @Override
    public dev.turboism.sdk.cubism.model.EffectParameterGroups effectParameterGroups() {
        facade.requireModelRead("model.effectParameterGroups");
        return delegate.effectParameterGroups();
    }

    @Override
    public dev.turboism.sdk.cubism.model.EffectParameterGroups replaceEffectParameterGroups(
            final dev.turboism.sdk.cubism.model.EffectParameterGroups.DocumentSpec spec) {
        facade.requireModelWrite("model.replaceEffectParameterGroups");
        final dev.turboism.sdk.cubism.model.EffectParameterGroups.DocumentSpec checked =
                Objects.requireNonNull(spec, "spec");
        return facade.runSemanticWithOutcome(
                CubismOperation.REPLACE_EFFECT_PARAMETER_GROUPS,
                delegate.id().value(),
                () -> delegate.replaceEffectParameterGroups(checked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.MotionSyncSettings motionSyncSettings() {
        facade.requireModelRead("model.motionSyncSettings");
        return delegate.motionSyncSettings();
    }

    @Override
    public dev.turboism.sdk.cubism.model.MotionSyncSettings replaceMotionSyncSettings(
            final dev.turboism.sdk.cubism.model.MotionSyncSettings.DocumentSpec spec) {
        facade.requireModelWrite("model.replaceMotionSyncSettings");
        final dev.turboism.sdk.cubism.model.MotionSyncSettings.DocumentSpec checked =
                Objects.requireNonNull(spec, "spec");
        return facade.runSemanticWithOutcome(
                CubismOperation.REPLACE_MOTION_SYNC_SETTINGS,
                delegate.id().value(),
                () -> delegate.replaceMotionSyncSettings(checked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult bakeMotionSync(
            final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest request) {
        facade.requireModelWrite("model.bakeMotionSync");
        final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest checked =
                Objects.requireNonNull(request, "request");
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_MOTION_SYNC, delegate.id().value(), () -> delegate.bakeMotionSync(checked));
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult>
            bakeMotionSyncAsync(final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest request) {
        facade.requireModelWrite("model.bakeMotionSyncAsync");
        final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest checked =
                Objects.requireNonNull(request, "request");
        return facade.runSemanticAsyncWithOutcome(
                CubismOperation.BAKE_MOTION_SYNC, delegate.id().value(), () -> delegate.bakeMotionSyncAsync(checked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult bakeMotionSync(
            final dev.turboism.sdk.cubism.model.MotionSyncSettings.UserFileBakeRequest request) {
        facade.requireModelWrite("model.bakeMotionSync");
        facade.requireFileRead("model.bakeMotionSync");
        final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest bakeRequest =
                resolveUserFileBakeRequest(request);
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_MOTION_SYNC, delegate.id().value(), () -> delegate.bakeMotionSync(bakeRequest));
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult>
            bakeMotionSyncAsync(final dev.turboism.sdk.cubism.model.MotionSyncSettings.UserFileBakeRequest request) {
        facade.requireModelWrite("model.bakeMotionSyncAsync");
        facade.requireFileRead("model.bakeMotionSyncAsync");
        final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest bakeRequest =
                resolveUserFileBakeRequest(request);
        return facade.runSemanticAsyncWithOutcome(
                CubismOperation.BAKE_MOTION_SYNC,
                delegate.id().value(),
                () -> delegate.bakeMotionSyncAsync(bakeRequest));
    }

    private dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest resolveUserFileBakeRequest(
            final dev.turboism.sdk.cubism.model.MotionSyncSettings.UserFileBakeRequest request) {
        final dev.turboism.sdk.cubism.model.MotionSyncSettings.UserFileBakeRequest checked =
                Objects.requireNonNull(request, "request");
        final java.nio.file.Path resolvedAudio = EditorTrackAssetGrantBridge.withCallerPlugin(
                facade.pluginId(), () -> EditorTrackAssetGrantBridge.resolveReadFile(checked.audioFile()));
        if (resolvedAudio == null) {
            throw new IllegalArgumentException(
                    "Audio file grant is invalid, revoked, wrong mode, or not a readable regular file.");
        }
        return new dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest(
                checked.settingId(),
                resolvedAudio,
                checked.framesPerSecond(),
                checked.startFrame(),
                checked.options(),
                checked.target());
    }

    @Override
    public dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult bakePhysics(
            final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
        facade.requireModelWrite("model.bakePhysics");
        final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest checked =
                Objects.requireNonNull(request, "request");
        return facade.runVetoGuardedSemantic(
                delegate, CubismOperation.BAKE_PHYSICS, delegate.id().value(), () -> delegate.bakePhysics(checked));
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult>
            bakePhysicsAsync(final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
        facade.requireModelWrite("model.bakePhysicsAsync");
        final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest checked =
                Objects.requireNonNull(request, "request");
        return facade.runVetoGuardedSemanticAsync(
                delegate,
                CubismOperation.BAKE_PHYSICS,
                delegate.id().value(),
                () -> delegate.bakePhysicsAsync(checked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoYure autoYure() {
        return extensionsDelegate.autoYure();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Rotate3D rotate3d() {
        return extensionsDelegate.rotate3d();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterControllers parameterControllers() {
        facade.requireModelRead("model.parameterControllers");
        return new PermissionCheckedParameterControllers(facade, delegate.name(), delegate.parameterControllers());
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoFace autoFace() {
        return extensionsDelegate.autoFace();
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog autoMeshPresets() {
        return extensionsDelegate.autoMeshPresets();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.AnimationDocument> animationDocuments() {
        facade.requireModelRead("model.animationDocuments");
        return delegate.animationDocuments().stream()
                .map(document -> (dev.turboism.sdk.cubism.model.AnimationDocument)
                        new PermissionCheckedAnimationDocument(facade, document))
                .toList();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelTextures textures() {
        return texturesAndPartsDelegate.textures();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterDefinitions parameterDefinitions() {
        return parametersDelegate.parameterDefinitions();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelStatistics statistics() {
        facade.requireModelRead("model.statistics");
        return delegate.statistics();
    }

    @Override
    public dev.turboism.sdk.cubism.model.HostConflictPolygonReport hostConflictPolygons() {
        facade.requireModelRead("model.hostConflictPolygons");
        return delegate.hostConflictPolygons();
    }

    @Override
    public dev.turboism.sdk.cubism.model.HostConflictPolygonDiagnosticReport hostConflictPolygons(
            final dev.turboism.sdk.cubism.model.HostConflictPolygonQuery query) {
        facade.requireModelRead("model.hostConflictPolygons");
        return delegate.hostConflictPolygons(query);
    }

    @Override
    public dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState hostConflictPolygonHighlight() {
        facade.requireModelRead("model.hostConflictPolygonHighlight");
        return delegate.hostConflictPolygonHighlight();
    }

    @Override
    public int updateHostConflictPolygons(final java.util.List<dev.turboism.sdk.cubism.id.ArtMeshId> drawableIds) {
        facade.requireModelWrite("model.updateHostConflictPolygons");
        return facade.runSemanticWithOutcome(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.updateHostConflictPolygons(drawableIds),
                count -> count != null && count > 0);
    }

    @Override
    public int clearHostConflictPolygons(final java.util.List<dev.turboism.sdk.cubism.id.ArtMeshId> drawableIds) {
        facade.requireModelWrite("model.clearHostConflictPolygons");
        return facade.runSemanticWithOutcome(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.clearHostConflictPolygons(drawableIds),
                count -> count != null && count > 0);
    }

    @Override
    public dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState setHostConflictPolygonHighlight(
            final boolean enabled, final dev.turboism.sdk.cubism.model.Color color) {
        facade.requireModelWrite("model.setHostConflictPolygonHighlight");
        return facade.runSemanticWithOutcome(
                CubismOperation.UPDATE_EDITOR_UI_STATE,
                delegate.id().value(),
                () -> delegate.setHostConflictPolygonHighlight(enabled, color),
                Objects::nonNull);
    }

    @Override
    public java.util.List<dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot> psdDocuments() {
        facade.requireModelRead("model.psdDocuments");
        return delegate.psdDocuments();
    }

    @Override
    public boolean defaultKeyformLocked() {
        facade.requireModelRead("model.defaultKeyformLocked");
        return delegate.defaultKeyformLocked();
    }

    @Override
    public void setDefaultKeyformLocked(final boolean locked) {
        facade.requireModelWrite("model.setDefaultKeyformLocked");
        facade.runSemantic(
                CubismOperation.SET_MODEL_DEFAULT_KEYFORM_LOCKED,
                id().value(),
                delegate::defaultKeyformLocked,
                () -> delegate.setDefaultKeyformLocked(locked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelEditLevel editLevel() {
        facade.requireModelRead("model.editLevel");
        return delegate.editLevel();
    }

    @Override
    public void setEditLevel(final dev.turboism.sdk.cubism.model.ModelEditLevel level) {
        facade.requireModelWrite("model.setEditLevel");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_MODEL_SETTINGS, delegate.id().value(), () -> delegate.setEditLevel(level));
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.model.ModelTargetVersion> targetVersion() {
        facade.requireModelRead("model.targetVersion");
        return delegate.targetVersion();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ModelTargetVersion> supportedTargetVersions() {
        facade.requireModelRead("model.supportedTargetVersions");
        return delegate.supportedTargetVersions();
    }

    @Override
    public void setTargetVersion(final dev.turboism.sdk.cubism.model.ModelTargetVersion version) {
        facade.requireModelWrite("model.setTargetVersion");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_MODEL_SETTINGS, delegate.id().value(), () -> delegate.setTargetVersion(version));
    }

    @Override
    public dev.turboism.sdk.cubism.model.Canvas canvas() {
        return extensionsDelegate.canvas();
    }

    @Override
    public Parameters parameters() {
        return parametersDelegate.parameters();
    }

    @Override
    public ParameterGroups parameterGroups() {
        return parametersDelegate.parameterGroups();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterBindingOperations parameterBindings(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
        return parametersDelegate.parameterBindings(parameterId);
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations parameterBindingBatch() {
        return parametersDelegate.parameterBindingBatch();
    }

    @Override
    public void renameDeformers(final List<dev.turboism.sdk.cubism.model.DeformerRename> renames) {
        facade.requireModelWrite("model.renameDeformers");
        final List<dev.turboism.sdk.cubism.model.DeformerRename> checked =
                List.copyOf(Objects.requireNonNull(renames, "renames"));
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_DEFORMERS, delegate.id().value(), () -> delegate.renameDeformers(checked));
    }

    @Override
    public void renameObjects(final List<dev.turboism.sdk.cubism.model.rename.ObjectRename> renames) {
        facade.requireModelWrite("model.renameObjects");
        final List<dev.turboism.sdk.cubism.model.rename.ObjectRename> checked =
                List.copyOf(Objects.requireNonNull(renames, "renames"));
        final CubismOperation operation = selectRenameOperation(checked);
        facade.runSemanticConfirmed(operation, delegate.id().value(), () -> delegate.renameObjects(checked));
    }

    private static CubismOperation selectRenameOperation(
            final List<dev.turboism.sdk.cubism.model.rename.ObjectRename> renames) {
        boolean hasPart = false;
        boolean hasDeformer = false;
        boolean hasArtMesh = false;
        boolean hasParameter = false;
        for (dev.turboism.sdk.cubism.model.rename.ObjectRename rename : renames) {
            switch (rename.kind()) {
                case PART -> hasPart = true;
                case DEFORMER -> hasDeformer = true;
                case ART_MESH -> hasArtMesh = true;
                case PARAMETER -> hasParameter = true;
            }
        }
        final int kinds = (hasPart ? 1 : 0) + (hasDeformer ? 1 : 0) + (hasArtMesh ? 1 : 0) + (hasParameter ? 1 : 0);
        if (kinds == 1) {
            if (hasPart) return CubismOperation.MANAGE_PARTS;
            if (hasArtMesh) return CubismOperation.MANAGE_DRAWABLES;
            if (hasParameter) return CubismOperation.MANAGE_PARAMETERS;
        }
        return CubismOperation.MANAGE_DEFORMERS;
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelNamingIndex namingIndex() {
        facade.requireModelRead("model.namingIndex");
        return delegate.namingIndex();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Parts parts() {
        return texturesAndPartsDelegate.parts();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Drawables drawables() {
        return geometryDelegate.drawables();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Deformers deformers() {
        return geometryDelegate.deformers();
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpDeformers warpDeformers() {
        return geometryDelegate.warpDeformers();
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationDeformers rotationDeformers() {
        return geometryDelegate.rotationDeformers();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Glues glues() {
        return geometryDelegate.glues();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtPaths artPaths() {
        return geometryDelegate.artPaths();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Aliases aliases() {
        return texturesAndPartsDelegate.aliases();
    }

    @Override
    public void update() {
        facade.requireModelWrite("model.update");
        facade.runSemanticConfirmed(CubismOperation.UPDATE_MODEL, id().value(), delegate::update);
    }

    @Override
    public void replaceArtMeshClipMasks(final List<dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement> replacements) {
        facade.requireModelWrite("model.replaceArtMeshClipMasks");
        final List<dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement> checked =
                List.copyOf(Objects.requireNonNull(replacements, "replacements"));
        facade.runSemanticConfirmed(
                CubismOperation.REPLACE_CLIP_MASKS,
                delegate.id().value(),
                () -> delegate.replaceArtMeshClipMasks(checked));
    }

    @Override
    public dev.turboism.sdk.cubism.modeling.ModelingSoloService modelingSolo() {
        facade.requireModelRead("model.modelingSolo");
        final dev.turboism.sdk.cubism.modeling.ModelingSoloService service = delegate.modelingSolo();
        return new dev.turboism.sdk.cubism.modeling.ModelingSoloService() {
            @Override
            public boolean isAvailable() {
                facade.requireModelRead("model.modelingSolo.isAvailable");
                return service.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingSoloState state() {
                facade.requireModelRead("model.modelingSolo.state");
                return service.state();
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingSoloState update(
                    final dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest request) {
                facade.requireModelWrite("model.modelingSolo.update");
                final dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest checked =
                        Objects.requireNonNull(request, "request");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        delegate.id().value(),
                        () -> service.update(checked),
                        Objects::nonNull);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService modelingTempSnapshots() {
        facade.requireModelRead("model.modelingTempSnapshots");
        final dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService service = delegate.modelingTempSnapshots();
        return new dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService() {
            @Override
            public boolean isAvailable() {
                facade.requireModelRead("model.modelingTempSnapshots.isAvailable");
                return service.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState state() {
                facade.requireModelRead("model.modelingTempSnapshots.state");
                return service.state();
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult save(final int slotIndex) {
                facade.requireModelWrite("model.modelingTempSnapshots.save");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        delegate.id().value(),
                        () -> service.save(slotIndex),
                        Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult show(final int slotIndex) {
                facade.requireModelWrite("model.modelingTempSnapshots.show");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        delegate.id().value(),
                        () -> service.show(slotIndex),
                        Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult hide(final int slotIndex) {
                facade.requireModelWrite("model.modelingTempSnapshots.hide");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        delegate.id().value(),
                        () -> service.hide(slotIndex),
                        Objects::nonNull);
            }
        };
    }

    @Override
    public void shiftDrawOrders(final List<dev.turboism.sdk.cubism.model.DrawOrderShift> shifts) {
        facade.requireModelWrite("model.shiftDrawOrders");
        final List<dev.turboism.sdk.cubism.model.DrawOrderShift> checked =
                dev.turboism.sdk.cubism.model.DrawOrderShift.requireUnique(shifts);
        facade.runSemanticConfirmed(
                CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDERS_BATCH,
                delegate.id().value(),
                () -> delegate.shiftDrawOrders(checked));
    }
}
