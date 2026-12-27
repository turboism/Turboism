package dev.turboism.adapter.cubism;

import dev.turboism.psd.PsdExportHost;
import dev.turboism.psd.PsdReplaceHost;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link CubismModel} view for one facade scope. */
final class PermissionCheckedModel implements CubismModel {
    private static final String BLEND_ACCESS_OPERATION = "model.parameterBindings.blendShapes";
    private static final String GROUP_IMAGES = "model.textures.withImageGroup";
    private static final String BIND_PARAMETER = "model.parameterBindings.bind";
    private static final String BLEND_SNAPSHOT_OPERATION = "model.blendShapes.snapshot";
    private static final String BLEND_BIND_OPERATION = "model.blendShapes.bind";
    private static final String BLEND_DELETE_KEY_OPERATION = "model.blendShapes.deleteKey";
    private static final String BLEND_UNBIND_OPERATION = "model.blendShapes.unbind";
    private static final String BLEND_MOVE_KEY_OPERATION = "model.blendShapes.moveKey";
    private static final String BLEND_WRITE_OPERATION = "model.blendShapes.write";
    private static final String BLEND_LIMIT_OPERATION = "model.blendShapes.setWeightLimits";

    private final CubismFacadeImpl facade;
    private final Object wrapperOwner = new Object();
    private final CubismModel delegate;

    PermissionCheckedModel(final CubismFacadeImpl facade, final CubismModel delegate) {
        this.facade = facade;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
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
        facade.requireModelRead("model.exportMoc");
        return delegate.exportMoc(settings);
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
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_PHYSICS, delegate.id().value(), () -> delegate.bakePhysics(checked));
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult>
            bakePhysicsAsync(final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
        facade.requireModelWrite("model.bakePhysicsAsync");
        final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest checked =
                Objects.requireNonNull(request, "request");
        return facade.runSemanticAsyncWithOutcome(
                CubismOperation.BAKE_PHYSICS, delegate.id().value(), () -> delegate.bakePhysicsAsync(checked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoYure autoYure() {
        facade.requireModelRead("model.autoYure");
        final dev.turboism.sdk.cubism.model.AutoYure autoYure = delegate.autoYure();
        return new dev.turboism.sdk.cubism.model.AutoYure() {
            @Override
            public List<dev.turboism.sdk.cubism.model.AutoYureBinding> bindings() {
                facade.requireModelRead("model.autoYure.bindings");
                return autoYure.bindings();
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                facade.requireModelWrite("model.autoYure.applyBinding");
                final BindingSpec checked = java.util.Objects.requireNonNull(binding, "binding");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_AUTO_YURE_BINDING,
                        checked.deformerId().value() + ":"
                                + checked.parameterId().value(),
                        () -> autoYure.applyBinding(checked));
            }

            @Override
            public void removeBinding(
                    final dev.turboism.sdk.cubism.id.DeformerId deformerId,
                    final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
                facade.requireModelWrite("model.autoYure.removeBinding");
                final dev.turboism.sdk.cubism.id.DeformerId checkedDeformer =
                        java.util.Objects.requireNonNull(deformerId, "deformerId");
                final dev.turboism.sdk.cubism.id.ParameterId checkedParameter =
                        java.util.Objects.requireNonNull(parameterId, "parameterId");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_AUTO_YURE_BINDING,
                        checkedDeformer.value() + ":" + checkedParameter.value(),
                        () -> autoYure.removeBinding(checkedDeformer, checkedParameter));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.Rotate3D rotate3d() {
        facade.requireModelRead("model.rotate3d");
        final dev.turboism.sdk.cubism.model.Rotate3D rotate3d = delegate.rotate3d();
        return new dev.turboism.sdk.cubism.model.Rotate3D() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Rotate3DBinding> bindings() {
                facade.requireModelRead("model.rotate3d.bindings");
                return rotate3d.bindings();
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                facade.requireModelWrite("model.rotate3d.applyBinding");
                final BindingSpec checked = java.util.Objects.requireNonNull(binding, "binding");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_SETTINGS,
                        checked.targetId(),
                        () -> rotate3d.applyBinding(checked));
            }

            @Override
            public void removeBinding(final String targetId) {
                facade.requireModelWrite("model.rotate3d.removeBinding");
                final String checkedTarget = java.util.Objects.requireNonNull(targetId, "targetId");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_SETTINGS,
                        checkedTarget,
                        () -> rotate3d.removeBinding(checkedTarget));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterControllers parameterControllers() {
        facade.requireModelRead("model.parameterControllers");
        final dev.turboism.sdk.cubism.model.ParameterControllers controllers = delegate.parameterControllers();
        return new dev.turboism.sdk.cubism.model.ParameterControllers() {
            @Override
            public List<dev.turboism.sdk.cubism.model.ParameterControllerMarker> controllers() {
                facade.requireModelRead("model.parameterControllers.controllers");
                return controllers.controllers();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ParameterControllerPoint> points() {
                facade.requireModelRead("model.parameterControllers.points");
                return controllers.points();
            }

            @Override
            public String upsertPoint(final PointSpec spec) {
                facade.requireModelWrite("model.parameterControllers.upsertPoint");
                final PointSpec checked = java.util.Objects.requireNonNull(spec, "spec");
                final String subject = checked.pointGuid() != null
                        ? checked.pointGuid()
                        : checked.kind().name();
                return facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS, subject, () -> controllers.upsertPoint(checked));
            }

            @Override
            public void movePoint(final String pointGuid, final PointPosition position) {
                facade.requireModelWrite("model.parameterControllers.movePoint");
                final String checkedGuid = java.util.Objects.requireNonNull(pointGuid, "pointGuid");
                final PointPosition checkedPos = java.util.Objects.requireNonNull(position, "position");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        checkedGuid,
                        () -> controllers.movePoint(checkedGuid, checkedPos));
            }

            @Override
            public void removePoint(final String pointGuid) {
                facade.requireModelWrite("model.parameterControllers.removePoint");
                final String checkedGuid = java.util.Objects.requireNonNull(pointGuid, "pointGuid");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        checkedGuid,
                        () -> controllers.removePoint(checkedGuid));
            }

            @Override
            public void upsertController(final ControllerSpec spec) {
                facade.requireModelWrite("model.parameterControllers.upsertController");
                final ControllerSpec checked = java.util.Objects.requireNonNull(spec, "spec");
                final String subject = checked.controllerGuid() != null ? checked.controllerGuid() : checked.name();
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        subject,
                        () -> controllers.upsertController(checked));
            }

            @Override
            public void removeController(final String controllerGuid) {
                facade.requireModelWrite("model.parameterControllers.removeController");
                final String checkedGuid = java.util.Objects.requireNonNull(controllerGuid, "controllerGuid");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        checkedGuid,
                        () -> controllers.removeController(checkedGuid));
            }

            @Override
            public String exportJson() {
                facade.requireModelRead("model.parameterControllers.exportJson");
                return controllers.exportJson();
            }

            @Override
            public void importJson(final String json) {
                facade.requireModelWrite("model.parameterControllers.importJson");
                final String checkedJson = java.util.Objects.requireNonNull(json, "json");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        delegate.name(),
                        () -> controllers.importJson(checkedJson));
            }

            @Override
            public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
                facade.requireModelWrite("model.parameterControllers.convertToLineController");
                final String start = java.util.Objects.requireNonNull(startControllerGuid, "startControllerGuid");
                final String end = java.util.Objects.requireNonNull(endControllerGuid, "endControllerGuid");
                return facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        start + "->" + end,
                        () -> controllers.convertToLineController(start, end));
            }

            @Override
            public List<String> splitLineController(final String lineControllerGuid) {
                facade.requireModelWrite("model.parameterControllers.splitLineController");
                final String checked = java.util.Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
                return facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        checked,
                        () -> controllers.splitLineController(checked));
            }

            @Override
            public String reverseLineControllerDirection(final String lineControllerGuid) {
                facade.requireModelWrite("model.parameterControllers.reverseLineControllerDirection");
                final String checked = java.util.Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
                return facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        checked,
                        () -> controllers.reverseLineControllerDirection(checked));
            }

            @Override
            public List<CalculationOrderEntry> calculationOrder() {
                facade.requireModelRead("model.parameterControllers.calculationOrder");
                return controllers.calculationOrder();
            }

            @Override
            public void setCalculationOrder(final List<CalculationOrderUpdate> order) {
                facade.requireModelWrite("model.parameterControllers.setCalculationOrder");
                final List<CalculationOrderUpdate> checked = java.util.Objects.requireNonNull(order, "order");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                        delegate.name(),
                        () -> controllers.setCalculationOrder(checked));
            }

            @Override
            public PreviewBakeResult previewBake() {
                facade.requireModelWrite("model.parameterControllers.previewBake");
                return facade.runSemanticWithOutcome(
                        CubismOperation.BAKE_PARAMETER_CONTROLLERS, delegate.name(), controllers::previewBake);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoFace autoFace() {
        facade.requireModelRead("model.autoFace");
        final dev.turboism.sdk.cubism.model.AutoFace autoFace = delegate.autoFace();
        return new dev.turboism.sdk.cubism.model.AutoFace() {
            @Override
            public dev.turboism.sdk.cubism.model.AutoFaceModelStatus modelStatus() {
                facade.requireModelRead("model.autoFace.modelStatus");
                return autoFace.modelStatus();
            }

            @Override
            public void generateDeformers(final dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest request) {
                facade.requireModelWrite("model.autoFace.generateDeformers");
                final dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest checked =
                        java.util.Objects.requireNonNull(request, "request");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_DEFORMERS, delegate.name(), () -> autoFace.generateDeformers(checked));
            }

            @Override
            public void generateMotion(final dev.turboism.sdk.cubism.model.AutoFaceMotionRequest request) {
                facade.requireModelWrite("model.autoFace.generateMotion");
                final dev.turboism.sdk.cubism.model.AutoFaceMotionRequest checked =
                        java.util.Objects.requireNonNull(request, "request");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_ANIMATION_SCENE,
                        delegate.name(),
                        () -> autoFace.generateMotion(checked));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog autoMeshPresets() {
        facade.requireModelRead("model.autoMeshPresets");
        final dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog catalog = delegate.autoMeshPresets();
        return new dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog() {
            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> presets() {
                facade.requireModelRead("model.autoMeshPresets.presets");
                return catalog.presets();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> defaultPresets() {
                facade.requireModelRead("model.autoMeshPresets.defaultPresets");
                return catalog.defaultPresets();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> userPresets() {
                facade.requireModelRead("model.autoMeshPresets.userPresets");
                return catalog.userPresets();
            }

            @Override
            public java.util.Optional<dev.turboism.sdk.cubism.model.AutoMeshPreset> find(final String name) {
                facade.requireModelRead("model.autoMeshPresets.find");
                return catalog.find(name);
            }

            @Override
            public void applyTo(final dev.turboism.sdk.cubism.model.Drawable drawable, final String presetName) {
                facade.requireModelWrite("model.autoMeshPresets.applyTo");
                final dev.turboism.sdk.cubism.model.Drawable unwrapped =
                        facade.unwrapDrawable(java.util.Objects.requireNonNull(drawable, "drawable"));
                final String name = java.util.Objects.requireNonNull(presetName, "presetName");
                facade.runSemantic(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                        unwrapped.id().value(),
                        unwrapped::storedAutoMeshOptions,
                        () -> catalog.applyTo(unwrapped, name));
            }
        };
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
        facade.requireModelRead("model.textures");
        final dev.turboism.sdk.cubism.model.ModelTextures textures = delegate.textures();
        return new dev.turboism.sdk.cubism.model.ModelTextures() {
            @Override
            public List<dev.turboism.sdk.cubism.model.RawTexture> rawImages() {
                facade.requireModelRead("model.textures.rawImages");
                return textures.rawImages();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ModelImageGroup> modelImageGroups() {
                facade.requireModelRead("model.textures.modelImageGroups");
                return textures.modelImageGroups();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.AtlasTexture> textureAtlases() {
                facade.requireModelRead("model.textures.textureAtlases");
                return textures.textureAtlases();
            }

            @Override
            public java.util.Optional<dev.turboism.sdk.cubism.model.TexturePixels> atlasPixels(
                    final dev.turboism.sdk.cubism.id.TextureAtlasId id) {
                facade.requireModelRead("model.textures.atlasPixels");
                return textures.atlasPixels(java.util.Objects.requireNonNull(id, "id"));
            }

            @Override
            public dev.turboism.sdk.cubism.model.TextureRelationsSnapshot relations() {
                facade.requireModelRead("model.textures.relations");
                return textures.relations();
            }

            @Override
            public dev.turboism.sdk.cubism.model.TextureSourcesSnapshot sources(
                    final dev.turboism.sdk.cubism.model.TextureSourceQuery query) {
                facade.requireModelRead("model.textures.sources");
                return textures.sources(java.util.Objects.requireNonNull(query, "query"));
            }

            @Override
            public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.psd.PsdExportResult> exportRawImagePsd(
                    final dev.turboism.sdk.cubism.id.RawImageId source) {
                facade.requireModelRead("model.textures.exportRawImagePsd");
                facade.permissionGate.require(
                        dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_WRITE,
                        "model.textures.exportRawImagePsd");
                final dev.turboism.sdk.cubism.id.RawImageId rawImage =
                        java.util.Objects.requireNonNull(source, "source");
                final RuntimePsdExportService exportService = facade.psdExportService();
                if (exportService != null && textures instanceof PsdExportHost exportHost) {
                    return exportService.exportRawImagePsd(exportHost, rawImage);
                }
                return textures.exportRawImagePsd(rawImage);
            }

            @Override
            public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.psd.PsdReplaceResult>
                    replaceRawImagePsd(
                            final dev.turboism.sdk.cubism.id.RawImageId target,
                            final dev.turboism.sdk.cubism.psd.PsdEditFile file,
                            final dev.turboism.sdk.cubism.psd.PsdFileRevision revision) {
                facade.requireModelWrite("model.textures.replaceRawImagePsd");
                facade.permissionGate.require(
                        dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ,
                        "model.textures.replaceRawImagePsd");
                facade.permissionGate.require(
                        dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_WRITE,
                        "model.textures.replaceRawImagePsd");
                final dev.turboism.sdk.cubism.id.RawImageId rawImage =
                        java.util.Objects.requireNonNull(target, "target");
                final dev.turboism.sdk.cubism.psd.PsdEditFile editFile = java.util.Objects.requireNonNull(file, "file");
                final dev.turboism.sdk.cubism.psd.PsdFileRevision token =
                        java.util.Objects.requireNonNull(revision, "revision");
                final RuntimePsdReplaceService replaceService = facade.psdReplaceService();
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_MODEL_TEXTURES, delegate.id().value(), () -> {
                            if (replaceService != null && textures instanceof PsdReplaceHost replaceHost) {
                                return replaceService.replaceRawImagePsd(replaceHost, rawImage, editFile, token);
                            }
                            return textures.replaceRawImagePsd(rawImage, editFile, token);
                        });
            }

            @Override
            public void addModelImageGroup(final String name) {
                facade.requireModelWrite("model.textures.addModelImageGroup");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.addModelImageGroup(name));
            }

            @Override
            public void removeModelImage(final dev.turboism.sdk.cubism.id.ModelImageId id) {
                facade.requireModelWrite("model.textures.removeModelImage");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.removeModelImage(id));
            }

            @Override
            public dev.turboism.sdk.cubism.id.TextureAtlasId addTextureAtlas(
                    final String name, final int widthPixels, final int heightPixels) {
                facade.requireModelWrite("model.textures.addTextureAtlas");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.addTextureAtlas(name, widthPixels, heightPixels));
            }

            @Override
            public void removeTextureAtlas(final dev.turboism.sdk.cubism.id.TextureAtlasId id) {
                facade.requireModelWrite("model.textures.removeTextureAtlas");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.removeTextureAtlas(id));
            }

            @Override
            public void resizeTextureAtlas(
                    final dev.turboism.sdk.cubism.id.TextureAtlasId id, final int widthPixels, final int heightPixels) {
                facade.requireModelWrite("model.textures.resizeTextureAtlas");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.resizeTextureAtlas(id, widthPixels, heightPixels));
            }

            @Override
            public void removeRawImage(final dev.turboism.sdk.cubism.id.RawImageId id) {
                facade.requireModelWrite("model.textures.removeRawImage");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.removeRawImage(id));
            }

            @Override
            public boolean supportsAppendTextureAtlasPages() {
                facade.requireModelRead("model.textures.supportsAppendTextureAtlasPages");
                return textures.supportsAppendTextureAtlasPages();
            }

            @Override
            public List<dev.turboism.sdk.cubism.id.TextureAtlasId> appendTextureAtlasPages(
                    final dev.turboism.sdk.cubism.model.AtlasPageAppendPlan plan) {
                facade.requireModelWrite("model.textures.appendTextureAtlasPages");
                final dev.turboism.sdk.cubism.model.AtlasPageAppendPlan checked =
                        java.util.Objects.requireNonNull(plan, "plan");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.appendTextureAtlasPages(checked));
            }

            @Override
            public void withImageGroup(
                    final String groupName,
                    final List<dev.turboism.sdk.cubism.model.AuthorizedImageContent> images,
                    final Runnable work) {
                facade.requireModelWrite(GROUP_IMAGES);
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.withImageGroup(groupName, images, work));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelImageBinding registerImageAndBind(
                    final dev.turboism.sdk.cubism.model.AuthorizedImageContent image,
                    final dev.turboism.sdk.cubism.id.ArtMeshId target) {
                facade.requireModelWrite("model.textures.registerImageAndBind");
                final dev.turboism.sdk.cubism.model.ModelImageBinding[] bound =
                        new dev.turboism.sdk.cubism.model.ModelImageBinding[1];
                facade.runSemanticConfirmed(
                        CubismOperation.REGISTER_MODEL_IMAGE,
                        id().value(),
                        () -> bound[0] = textures.registerImageAndBind(image, target));
                return bound[0];
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelImageBinding bindModelImage(
                    final dev.turboism.sdk.cubism.id.ModelImageId image,
                    final dev.turboism.sdk.cubism.id.ArtMeshId target) {
                facade.requireModelWrite("model.textures.bindModelImage");
                final dev.turboism.sdk.cubism.model.ModelImageBinding[] bound =
                        new dev.turboism.sdk.cubism.model.ModelImageBinding[1];
                facade.runSemanticConfirmed(
                        CubismOperation.BIND_MODEL_IMAGE,
                        id().value(),
                        () -> bound[0] = textures.bindModelImage(image, target));
                return bound[0];
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshTextureInputs rebindModelImage(
                    final dev.turboism.sdk.cubism.id.ArtMeshId target,
                    final dev.turboism.sdk.cubism.id.ModelImageId image,
                    final boolean syncSourceUvs,
                    final boolean removePreviousInputs) {
                facade.requireModelWrite("model.textures.rebindModelImage");
                final dev.turboism.sdk.cubism.model.ArtMeshTextureInputs[] updated =
                        new dev.turboism.sdk.cubism.model.ArtMeshTextureInputs[1];
                facade.runSemanticConfirmed(
                        CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT,
                        id().value(),
                        () -> updated[0] =
                                textures.rebindModelImage(target, image, syncSourceUvs, removePreviousInputs));
                return updated[0];
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshTextureInputs rebindTextureAtlasRegion(
                    final dev.turboism.sdk.cubism.id.ArtMeshId target,
                    final dev.turboism.sdk.cubism.id.TextureAtlasId atlas,
                    final boolean syncSourceUvs,
                    final boolean removePreviousInputs) {
                facade.requireModelWrite("model.textures.rebindTextureAtlasRegion");
                final dev.turboism.sdk.cubism.model.ArtMeshTextureInputs[] updated =
                        new dev.turboism.sdk.cubism.model.ArtMeshTextureInputs[1];
                facade.runSemanticConfirmed(
                        CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT,
                        id().value(),
                        () -> updated[0] =
                                textures.rebindTextureAtlasRegion(target, atlas, syncSourceUvs, removePreviousInputs));
                return updated[0];
            }

            @Override
            public java.util.Optional<dev.turboism.sdk.cubism.model.ArtMeshTextureInput> textureInput(
                    final dev.turboism.sdk.cubism.id.ArtMeshId target) {
                facade.requireModelRead("model.textures.textureInput");
                return textures.textureInput(target);
            }

            @Override
            public boolean supportsTextureInputModeControl() {
                facade.requireModelRead("model.textures.supportsTextureInputModeControl");
                return textures.supportsTextureInputModeControl();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelTextures.TextureInputMode textureInputMode() {
                facade.requireModelRead("model.textures.textureInputMode");
                return textures.textureInputMode();
            }

            @Override
            public void setTextureInputMode(final dev.turboism.sdk.cubism.model.ModelTextures.TextureInputMode mode) {
                facade.requireModelWrite("model.textures.setTextureInputMode");
                final dev.turboism.sdk.cubism.model.ModelTextures.TextureInputMode checked =
                        java.util.Objects.requireNonNull(mode, "mode");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.setTextureInputMode(checked));
            }

            @Override
            public boolean supportsPreviewReductionRatioControl() {
                facade.requireModelRead("model.textures.supportsPreviewReductionRatioControl");
                return textures.supportsPreviewReductionRatioControl();
            }

            @Override
            public int previewReductionRatio() {
                facade.requireModelRead("model.textures.previewReductionRatio");
                return textures.previewReductionRatio();
            }

            @Override
            public void setPreviewReductionRatio(final int ratio) {
                facade.requireModelWrite("model.textures.setPreviewReductionRatio");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.setPreviewReductionRatio(ratio));
            }

            @Override
            public boolean supportsGenerateRawImagesFromTextureAtlas() {
                facade.requireModelRead("model.textures.supportsGenerateRawImagesFromTextureAtlas");
                return textures.supportsGenerateRawImagesFromTextureAtlas();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelTextures.RawImagesFromAtlasResult
                    generateRawImagesFromTextureAtlas(final List<dev.turboism.sdk.cubism.id.ArtMeshId> targets) {
                facade.requireModelWrite("model.textures.generateRawImagesFromTextureAtlas");
                final List<dev.turboism.sdk.cubism.id.ArtMeshId> checked =
                        java.util.Objects.requireNonNull(targets, "targets");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.generateRawImagesFromTextureAtlas(checked));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterDefinitions parameterDefinitions() {
        facade.requireModelRead("model.parameterDefinitions");
        final dev.turboism.sdk.cubism.model.ParameterDefinitions definitions = delegate.parameterDefinitions();
        return new dev.turboism.sdk.cubism.model.ParameterDefinitions() {
            @Override
            public List<dev.turboism.sdk.cubism.model.ParameterDefinition> all() {
                facade.requireModelRead("model.parameterDefinitions.all");
                return definitions.all();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ParameterDefinition find(
                    final dev.turboism.sdk.cubism.id.ParameterId id) {
                facade.requireModelRead("model.parameterDefinitions.find");
                return definitions.find(Objects.requireNonNull(id, "id"));
            }
        };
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
        facade.requireModelRead("model.canvas");
        final dev.turboism.sdk.cubism.model.Canvas canvas = delegate.canvas();
        return new dev.turboism.sdk.cubism.model.Canvas() {
            @Override
            public float widthPixels() {
                facade.requireModelRead("model.canvas.widthPixels");
                return canvas.widthPixels();
            }

            @Override
            public float heightPixels() {
                facade.requireModelRead("model.canvas.heightPixels");
                return canvas.heightPixels();
            }

            @Override
            public float originXPixels() {
                facade.requireModelRead("model.canvas.originXPixels");
                return canvas.originXPixels();
            }

            @Override
            public float originYPixels() {
                facade.requireModelRead("model.canvas.originYPixels");
                return canvas.originYPixels();
            }

            @Override
            public float pixelsPerUnit() {
                facade.requireModelRead("model.canvas.pixelsPerUnit");
                return canvas.pixelsPerUnit();
            }
        };
    }

    @Override
    public Parameters parameters() {
        facade.requireModelRead("model.parameters");
        final Parameters parameters = delegate.parameters();
        return new Parameters() {
            @Override
            public List<Parameter> all() {
                facade.requireModelRead("model.parameters.all");
                return parameters.all().stream()
                        .map(value -> (Parameter) new PermissionCheckedParameter(facade, value))
                        .toList();
            }

            @Override
            public Parameter find(final dev.turboism.sdk.cubism.id.ParameterId id) {
                facade.requireModelRead("model.parameters.find");
                return new PermissionCheckedParameter(facade, parameters.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public Parameter create(final dev.turboism.sdk.cubism.model.ParameterDefinition definition) {
                facade.requireModelWrite("model.parameters.create");
                final String subject = definition != null && definition.id() != null
                        ? definition.id().value()
                        : delegate.id().value();
                final Parameter created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETERS, subject, () -> parameters.create(definition));
                return new PermissionCheckedParameter(facade, created);
            }

            @Override
            public Parameter create(
                    final dev.turboism.sdk.cubism.model.ParameterDefinition definition,
                    final Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
                facade.requireModelWrite("model.parameters.create");
                final String subject = definition != null && definition.id() != null
                        ? definition.id().value()
                        : delegate.id().value();
                final Parameter created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETERS, subject, () -> parameters.create(definition, folderId));
                return new PermissionCheckedParameter(facade, created);
            }

            @Override
            public Parameter copy(final dev.turboism.sdk.cubism.id.ParameterId id) {
                facade.requireModelWrite("model.parameters.copy");
                final String subject = id != null ? id.value() : delegate.id().value();
                final Parameter copied = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETERS, subject, () -> parameters.copy(id));
                return new PermissionCheckedParameter(facade, copied);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.id.ParameterId id) {
                facade.requireModelWrite("model.parameters.remove");
                final String subject = id != null ? id.value() : delegate.id().value();
                facade.runSemanticConfirmed(CubismOperation.MANAGE_PARAMETERS, subject, () -> parameters.remove(id));
            }

            @Override
            public java.util.Optional<Parameter> findById(final dev.turboism.sdk.cubism.id.ParameterId id) {
                facade.requireModelRead("model.parameters.findById");
                return parameters.findById(Objects.requireNonNull(id, "id")).map(value ->
                        (Parameter) new PermissionCheckedParameter(facade, value));
            }

            @Override
            public java.util.Optional<Parameter> findById(final String id) {
                return findById(new dev.turboism.sdk.cubism.id.ParameterId(Objects.requireNonNull(id, "id")));
            }

            @Override
            public List<Parameter> findByName(final String name) {
                Objects.requireNonNull(name, "name");
                return filter(parameter -> parameter.name().filter(name::equals).isPresent());
            }

            @Override
            public List<Parameter> search(final String text) {
                Objects.requireNonNull(text, "text");
                final String query = text.toLowerCase(java.util.Locale.ROOT);
                return filter(parameter -> parameter
                                .id()
                                .value()
                                .toLowerCase(java.util.Locale.ROOT)
                                .contains(query)
                        || parameter
                                .name()
                                .map(value ->
                                        value.toLowerCase(java.util.Locale.ROOT).contains(query))
                                .orElse(false));
            }

            @Override
            public List<Parameter> filter(final java.util.function.Predicate<Parameter> predicate) {
                Objects.requireNonNull(predicate, "predicate");
                facade.requireModelRead("model.parameters.filter");
                return all().stream().filter(predicate).toList();
            }

            @Override
            public List<Parameter> createMany(
                    final List<dev.turboism.sdk.cubism.model.ParameterDefinition> definitions) {
                return createMany(definitions, java.util.Optional.empty());
            }

            @Override
            public List<Parameter> createMany(
                    final List<dev.turboism.sdk.cubism.model.ParameterDefinition> definitions,
                    final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
                facade.requireModelWrite("model.parameters.createMany");
                final List<Parameter> created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETERS,
                        delegate.id().value(),
                        () -> parameters.createMany(definitions, folderId));
                return created.stream()
                        .map(value -> (Parameter) new PermissionCheckedParameter(facade, value))
                        .toList();
            }

            @Override
            public void removeMany(final List<dev.turboism.sdk.cubism.id.ParameterId> ids) {
                facade.requireModelWrite("model.parameters.removeMany");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETERS, delegate.id().value(), () -> parameters.removeMany(ids));
            }
        };
    }

    @Override
    public ParameterGroups parameterGroups() {
        facade.requireModelRead("model.parameterGroups");
        final ParameterGroups groups = delegate.parameterGroups();
        return new ParameterGroups() {
            @Override
            public List<ParameterGroup> all() {
                facade.requireModelRead("model.parameterGroups.all");
                return groups.all().stream()
                        .map(value -> (ParameterGroup) new PermissionCheckedParameterGroup(facade, value))
                        .toList();
            }

            @Override
            public ParameterGroup root() {
                facade.requireModelRead("model.parameterGroups.root");
                return new PermissionCheckedParameterGroup(facade, groups.root());
            }

            @Override
            public ParameterGroup find(final dev.turboism.sdk.cubism.id.ParameterGroupId id) {
                facade.requireModelRead("model.parameterGroups.find");
                return new PermissionCheckedParameterGroup(facade, groups.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public ParameterGroup addGroup(final String name) {
                facade.requireModelWrite("model.parameterGroups.addGroup");
                final ParameterGroup added = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARAMETER_GROUPS, delegate.id().value(), () -> groups.addGroup(name));
                return new PermissionCheckedParameterGroup(facade, added);
            }

            @Override
            public void removeGroup(final dev.turboism.sdk.cubism.id.ParameterGroupId id) {
                facade.requireModelWrite("model.parameterGroups.removeGroup");
                final String subject = id != null ? id.value() : delegate.id().value();
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_GROUPS, subject, () -> groups.removeGroup(id));
            }

            @Override
            public void moveParameter(
                    final dev.turboism.sdk.cubism.id.ParameterId parameterId,
                    final dev.turboism.sdk.cubism.id.ParameterGroupId targetGroupId) {
                facade.requireModelWrite("model.parameterGroups.moveParameter");
                final String subject = parameterId != null
                        ? parameterId.value()
                        : delegate.id().value();
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_GROUPS,
                        subject,
                        () -> groups.moveParameter(parameterId, targetGroupId));
            }

            @Override
            public void moveParameter(
                    final dev.turboism.sdk.cubism.id.ParameterId parameterId,
                    final dev.turboism.sdk.cubism.id.ParameterGroupId targetGroupId,
                    final int insertIndex) {
                facade.requireModelWrite("model.parameterGroups.moveParameter");
                final String subject = parameterId != null
                        ? parameterId.value()
                        : delegate.id().value();
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARAMETER_GROUPS,
                        subject,
                        () -> groups.moveParameter(parameterId, targetGroupId, insertIndex));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterBindingOperations parameterBindings(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
        facade.requireModelRead("model.parameterBindings");
        final dev.turboism.sdk.cubism.model.ParameterBindingOperations operations =
                delegate.parameterBindings(Objects.requireNonNull(parameterId, "parameterId"));
        return new dev.turboism.sdk.cubism.model.ParameterBindingOperations() {
            @Override
            public dev.turboism.sdk.cubism.model.BlendShapeOperations blendShapes(
                    dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
                facade.requireModelRead(BLEND_ACCESS_OPERATION);
                var blend = operations.blendShapes(target);
                final String blendSubject =
                        target != null ? parameterId.value() + ":" + target.id() : parameterId.value();
                return new dev.turboism.sdk.cubism.model.BlendShapeOperations() {
                    @Override
                    public Snapshot snapshot() {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.snapshot();
                    }

                    @Override
                    public void bind(List<Float> keys) {
                        facade.requireModelWrite(BLEND_BIND_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_BINDING, blendSubject, () -> blend.bind(keys));
                    }

                    @Override
                    public void deleteKey(float key) {
                        facade.requireModelWrite(BLEND_DELETE_KEY_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_BINDING, blendSubject, () -> blend.deleteKey(key));
                    }

                    @Override
                    public void unbind() {
                        facade.requireModelWrite(BLEND_UNBIND_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_BINDING, blendSubject, blend::unbind);
                    }

                    @Override
                    public void moveKey(float fromKey, float toKey) {
                        facade.requireModelWrite(BLEND_MOVE_KEY_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                                blendSubject,
                                () -> blend.moveKey(fromKey, toKey));
                    }

                    @Override
                    public void write(float key, Geometry geometry) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.write(key, geometry));
                    }

                    @Override
                    public void writeOpacity(float key, float opacity) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.writeOpacity(key, opacity));
                    }

                    @Override
                    public java.util.Map<String, Float> formOpacities() {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.formOpacities();
                    }

                    @Override
                    public void writeDrawOrder(float key, int drawOrder) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.writeDrawOrder(key, drawOrder));
                    }

                    @Override
                    public java.util.Map<String, Integer> formDrawOrders() {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.formDrawOrders();
                    }

                    @Override
                    public void writeMultiplyColor(float key, dev.turboism.sdk.cubism.model.Color color) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.writeMultiplyColor(key, color));
                    }

                    @Override
                    public java.util.Map<String, dev.turboism.sdk.cubism.model.Color> formMultiplyColors() {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.formMultiplyColors();
                    }

                    @Override
                    public void writeScreenColor(float key, dev.turboism.sdk.cubism.model.Color color) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.writeScreenColor(key, color));
                    }

                    @Override
                    public java.util.Map<String, dev.turboism.sdk.cubism.model.Color> formScreenColors() {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.formScreenColors();
                    }

                    @Override
                    public void writeGlueIntensity(float key, float intensity) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.writeGlueIntensity(key, intensity));
                    }

                    @Override
                    public java.util.Map<String, Float> formGlueIntensities() {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.formGlueIntensities();
                    }

                    @Override
                    public java.util.Map<dev.turboism.sdk.cubism.id.ParameterId, Float> editBaseParameters(float key) {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.editBaseParameters(key);
                    }

                    @Override
                    public void captureEditBaseParameters(float key) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.captureEditBaseParameters(key));
                    }

                    @Override
                    public void writeEditBaseParameters(
                            float key, java.util.Map<dev.turboism.sdk.cubism.id.ParameterId, Float> values) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.writeEditBaseParameters(key, values));
                    }

                    @Override
                    public void clearEditBaseParameters(float key) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.clearEditBaseParameters(key));
                    }

                    @Override
                    public void setWeightLimits(List<WeightLimit> limits) {
                        facade.requireModelWrite(BLEND_LIMIT_OPERATION);
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                                blendSubject,
                                () -> blend.setWeightLimits(limits));
                    }

                    @Override
                    public dev.turboism.sdk.cubism.model.ParameterInterpolation interpolation() {
                        facade.requireModelRead("model.parameterBindings.blendShapes.interpolation");
                        return blend.interpolation();
                    }

                    @Override
                    public dev.turboism.sdk.cubism.model.ParameterInterpolationDiagnostics interpolationDiagnostics() {
                        facade.requireModelRead("model.parameterBindings.blendShapes.interpolationDiagnostics");
                        return blend.interpolationDiagnostics();
                    }

                    @Override
                    public void setInterpolation(final dev.turboism.sdk.cubism.model.ParameterInterpolation settings) {
                        facade.requireModelWrite("model.parameterBindings.blendShapes.setInterpolation");
                        facade.runSemanticConfirmed(
                                CubismOperation.SET_PARAMETER_INTERPOLATION,
                                blendSubject,
                                () -> blend.setInterpolation(settings));
                    }

                    @Override
                    public void removeInterpolation() {
                        facade.requireModelWrite("model.parameterBindings.blendShapes.removeInterpolation");
                        facade.runSemanticConfirmed(
                                CubismOperation.SET_PARAMETER_INTERPOLATION, blendSubject, blend::removeInterpolation);
                    }

                    @Override
                    public void bakeExtendedInterpolation() {
                        facade.requireModelWrite("model.parameterBindings.blendShapes.bakeExtendedInterpolation");
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                blend::bakeExtendedInterpolation);
                    }
                };
            }

            @Override
            public dev.turboism.sdk.cubism.model.ParameterInterpolation interpolation(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
                facade.requireModelRead("model.parameterBindings.interpolation");
                return operations.interpolation(target);
            }

            @Override
            public dev.turboism.sdk.cubism.model.ParameterInterpolationDiagnostics interpolationDiagnostics(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
                facade.requireModelRead("model.parameterBindings.interpolationDiagnostics");
                return operations.interpolationDiagnostics(target);
            }

            @Override
            public void setInterpolation(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final dev.turboism.sdk.cubism.model.ParameterInterpolation settings) {
                facade.requireModelWrite("model.parameterBindings.setInterpolation");
                facade.runSemanticConfirmed(
                        CubismOperation.SET_PARAMETER_INTERPOLATION,
                        parameterId.value(),
                        () -> operations.setInterpolation(target, settings));
            }

            private void write(
                    final CubismOperation semanticOperation, final String operation, final Runnable mutation) {
                facade.requireModelWrite(operation);
                facade.runSemantic(
                        semanticOperation, parameterId.value(), () -> bindingSnapshot(parameterId), mutation);
            }

            @Override
            public void bind(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final List<dev.turboism.sdk.cubism.model.ParameterBindingPoint> points) {
                facade.requireModelWrite(BIND_PARAMETER);
                facade.runSemantic(
                        CubismOperation.BIND_PARAMETER,
                        parameterId.value(),
                        () -> bindingSnapshot(parameterId, target),
                        () -> operations.bind(target, points));
            }

            @Override
            public void bindValues(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target, final List<Float> values) {
                write(
                        CubismOperation.BIND_PARAMETER,
                        "model.parameterBindings.bindValues",
                        () -> operations.bindValues(target, values));
            }

            @Override
            public void createPoint(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final dev.turboism.sdk.cubism.model.ParameterBindingPoint point) {
                write(
                        CubismOperation.CREATE_PARAMETER_BINDING_POINT,
                        "model.parameterBindings.createPoint",
                        () -> operations.createPoint(target, point));
            }

            @Override
            public void movePoint(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final dev.turboism.sdk.cubism.id.ParameterBindingPointId pointId,
                    final float value) {
                write(
                        CubismOperation.MOVE_PARAMETER_BINDING_POINT,
                        "model.parameterBindings.movePoint",
                        () -> operations.movePoint(target, pointId, value));
            }

            @Override
            public void deletePoint(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final dev.turboism.sdk.cubism.id.ParameterBindingPointId pointId) {
                write(
                        CubismOperation.DELETE_PARAMETER_BINDING_POINT,
                        "model.parameterBindings.deletePoint",
                        () -> operations.deletePoint(target, pointId));
            }

            @Override
            public void unbind(final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
                write(
                        CubismOperation.UNBIND_PARAMETER,
                        "model.parameterBindings.unbind",
                        () -> operations.unbind(target));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations parameterBindingBatch() {
        facade.requireModelRead("model.parameterBindingBatch");
        final dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations operations =
                delegate.parameterBindingBatch();
        return new dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations() {
            @Override
            public void setInterpolations(
                    dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    java.util.Map<
                                    dev.turboism.sdk.cubism.id.ParameterId,
                                    dev.turboism.sdk.cubism.model.ParameterInterpolation>
                            settings) {
                facade.requireModelWrite("model.parameterBindingBatch.setInterpolations");
                final String subject =
                        target != null ? target.id() : delegate.id().value();
                facade.runSemanticConfirmed(
                        CubismOperation.SET_PARAMETER_INTERPOLATION,
                        subject,
                        () -> operations.setInterpolations(target, settings));
            }

            @Override
            public void invert(final List<dev.turboism.sdk.cubism.model.ParameterBindingTarget> targets) {
                facade.requireModelWrite("model.parameterBindingBatch.invert");
                facade.runSemantic(
                        CubismOperation.INVERT_PARAMETER_BINDINGS,
                        id().value(),
                        PermissionCheckedModel.this::allBindingSnapshot,
                        () -> operations.invert(targets));
            }

            @Override
            public void transfer(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                facade.requireModelWrite("model.parameterBindingBatch.transfer");
                facade.runSemantic(
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                        id().value(),
                        PermissionCheckedModel.this::allBindingSnapshot,
                        () -> operations.transfer(plan));
            }

            @Override
            public void transferClamped(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                facade.requireModelWrite("model.parameterBindingBatch.transferClamped");
                facade.runSemantic(
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                        id().value(),
                        PermissionCheckedModel.this::allBindingSnapshot,
                        () -> operations.transferClamped(plan));
            }

            @Override
            public void transferMorphClamped(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                facade.requireModelWrite("model.parameterBindingBatch.transferMorphClamped");
                facade.runSemantic(
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                        id().value(),
                        PermissionCheckedModel.this::allBindingSnapshot,
                        () -> operations.transferMorphClamped(plan));
            }
        };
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
    public dev.turboism.sdk.cubism.model.ModelNamingIndex namingIndex() {
        facade.requireModelRead("model.namingIndex");
        return delegate.namingIndex();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Parts parts() {
        facade.requireModelRead("model.parts");
        final dev.turboism.sdk.cubism.model.Parts parts = delegate.parts();
        return new dev.turboism.sdk.cubism.model.Parts() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Part> all() {
                facade.requireModelRead("model.parts.all");
                return parts.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Part)
                                new PermissionCheckedPart(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part find(final dev.turboism.sdk.cubism.model.PartId id) {
                facade.requireModelRead("model.parts.find");
                return new PermissionCheckedPart(facade, wrapperOwner, parts.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part add(final dev.turboism.sdk.cubism.model.PartId id) {
                facade.requireModelWrite("model.parts.add");
                final String subject = id != null ? id.value() : delegate.id().value();
                final dev.turboism.sdk.cubism.model.Part added =
                        facade.runSemanticWithOutcome(CubismOperation.MANAGE_PARTS, subject, () -> parts.add(id));
                return new PermissionCheckedPart(facade, wrapperOwner, added);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part add(
                    final dev.turboism.sdk.cubism.model.PartId id,
                    final dev.turboism.sdk.cubism.model.PartId parentId) {
                facade.requireModelWrite("model.parts.add");
                final String subject = id != null ? id.value() : delegate.id().value();
                final dev.turboism.sdk.cubism.model.Part added = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARTS, subject, () -> parts.add(id, parentId));
                return new PermissionCheckedPart(facade, wrapperOwner, added);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part copy(final dev.turboism.sdk.cubism.model.PartId id) {
                facade.requireModelWrite("model.parts.copy");
                final String subject = id != null ? id.value() : delegate.id().value();
                final dev.turboism.sdk.cubism.model.Part copied =
                        facade.runSemanticWithOutcome(CubismOperation.MANAGE_PARTS, subject, () -> parts.copy(id));
                return new PermissionCheckedPart(facade, wrapperOwner, copied);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.PartId id) {
                facade.requireModelWrite("model.parts.remove");
                final String subject = id != null ? id.value() : delegate.id().value();
                facade.runSemanticConfirmed(CubismOperation.MANAGE_PARTS, subject, () -> parts.remove(id));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part create(
                    final String name, final dev.turboism.sdk.cubism.model.Part parent, final int index) {
                facade.requireModelWrite("model.parts.create");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent = facade.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.Part created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARTS,
                        delegate.id().value(),
                        () -> parts.create(name, unwrappedParent, index));
                return new PermissionCheckedPart(facade, wrapperOwner, created);
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.Part> createMany(
                    final List<String> names, final dev.turboism.sdk.cubism.model.Part parent) {
                facade.requireModelWrite("model.parts.createMany");
                final List<String> checkedNames = List.copyOf(names);
                final dev.turboism.sdk.cubism.model.Part unwrappedParent = facade.unwrapPart(wrapperOwner, parent);
                final List<dev.turboism.sdk.cubism.model.Part> created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_PARTS,
                        delegate.id().value(),
                        () -> parts.createMany(checkedNames, unwrappedParent));
                return created.stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Part)
                                new PermissionCheckedPart(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Part part) {
                facade.requireModelWrite("model.parts.remove");
                final dev.turboism.sdk.cubism.model.Part unwrapped = facade.unwrapPart(wrapperOwner, part);
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_PARTS, unwrapped.id().value(), () -> parts.remove(unwrapped));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part create(final String name) {
                return create(name, null, -1);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part add(final String id) {
                return add(new dev.turboism.sdk.cubism.model.PartId(id));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part add(
                    final String id, final dev.turboism.sdk.cubism.model.PartId parentId) {
                return add(new dev.turboism.sdk.cubism.model.PartId(id), parentId);
            }

            @Override
            public dev.turboism.sdk.cubism.model.PartPackageSummary inspectPackage(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                return facade.partPackages().inspect(sourceFile);
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorCommandResult exportPackage(
                    final dev.turboism.sdk.ui.UserFileHandle destination,
                    final dev.turboism.sdk.cubism.command.EditorOverwritePolicy overwritePolicy,
                    final dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions options) {
                return facade.partPackages().exportParts(destination, overwritePolicy, options);
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorCommandResult importPackage(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile,
                    final dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions options) {
                return facade.partPackages().importParts(sourceFile, options);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.Drawables drawables() {
        facade.requireModelRead("model.drawables");
        final dev.turboism.sdk.cubism.model.Drawables values = delegate.drawables();
        return new dev.turboism.sdk.cubism.model.Drawables() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Drawable> all() {
                facade.requireModelRead("model.drawables.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Drawable)
                                new PermissionCheckedDrawable(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawable find(final dev.turboism.sdk.cubism.id.ArtMeshId id) {
                facade.requireModelRead("model.drawables.find");
                return new PermissionCheckedDrawable(
                        facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshSourceTriangulation previewSourceTriangulation(
                    final dev.turboism.sdk.cubism.model.ArtMeshGeometry geometry) {
                facade.requireModelRead("model.drawables.previewSourceTriangulation");
                return values.previewSourceTriangulation(Objects.requireNonNull(geometry, "geometry"));
            }

            @Override
            public void select(final List<dev.turboism.sdk.cubism.id.ArtMeshId> ids) {
                facade.requireModelWrite("model.drawables.select");
                final List<dev.turboism.sdk.cubism.id.ArtMeshId> checked =
                        List.copyOf(Objects.requireNonNull(ids, "ids"));
                facade.runSemanticConfirmed(
                        CubismOperation.CHANGE_SELECTION, delegate.id().value(), () -> values.select(checked));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawable create(
                    final String name,
                    final dev.turboism.sdk.cubism.model.Part parent,
                    final int index,
                    final dev.turboism.sdk.cubism.model.ArtMeshGeometry geometry) {
                facade.requireModelWrite("model.drawables.create");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent = facade.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.Drawable created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_DRAWABLES,
                        delegate.id().value(),
                        () -> values.create(name, unwrappedParent, index, geometry));
                return new PermissionCheckedDrawable(facade, wrapperOwner, created);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawable createWithSourceGeometry(
                    final String name,
                    final dev.turboism.sdk.cubism.model.Part parent,
                    final int index,
                    final dev.turboism.sdk.cubism.model.ArtMeshGeometry sourceGeometry,
                    final List<dev.turboism.sdk.cubism.model.Point2> defaultPositions) {
                facade.requireModelWrite("model.drawables.createWithSourceGeometry");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent = facade.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.Drawable created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_DRAWABLES,
                        delegate.id().value(),
                        () -> values.createWithSourceGeometry(
                                name, unwrappedParent, index, sourceGeometry, defaultPositions));
                return new PermissionCheckedDrawable(facade, wrapperOwner, created);
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.Drawable> createManyWithSourceGeometry(
                    final List<dev.turboism.sdk.cubism.model.Drawables.SourceGeometryRequest> requests) {
                facade.requireModelWrite("model.drawables.createManyWithSourceGeometry");
                final List<dev.turboism.sdk.cubism.model.Drawables.SourceGeometryRequest> checked =
                        List.copyOf(requests);
                final List<dev.turboism.sdk.cubism.model.Drawable> created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_DRAWABLES,
                        delegate.id().value(),
                        () -> values.createManyWithSourceGeometry(checked));
                return created.stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Drawable)
                                new PermissionCheckedDrawable(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawable createHitTest(
                    final dev.turboism.sdk.cubism.model.Drawables.HitTestArtMeshRequest request) {
                facade.requireModelWrite("model.drawables.createHitTest");
                final dev.turboism.sdk.cubism.model.Drawables.HitTestArtMeshRequest checked =
                        java.util.Objects.requireNonNull(request, "request");
                final dev.turboism.sdk.cubism.model.Drawable created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_DRAWABLES, delegate.id().value(), () -> values.createHitTest(checked));
                return new PermissionCheckedDrawable(facade, wrapperOwner, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Drawable drawable) {
                facade.requireModelWrite("model.drawables.remove");
                final dev.turboism.sdk.cubism.model.Drawable unwrapped = facade.unwrapDrawable(drawable);
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_DRAWABLES, unwrapped.id().value(), () -> values.remove(unwrapped));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.Deformers deformers() {
        facade.requireModelRead("model.deformers");
        final dev.turboism.sdk.cubism.model.Deformers values = delegate.deformers();
        return new dev.turboism.sdk.cubism.model.Deformers() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Deformer> all() {
                facade.requireModelRead("model.deformers.all");
                return values.all().stream()
                        .map(PermissionCheckedModel.this::wrapDeformer)
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Deformer find(final dev.turboism.sdk.cubism.id.DeformerId id) {
                facade.requireModelRead("model.deformers.find");
                return wrapDeformer(values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public dev.turboism.sdk.cubism.model.WarpDeformer createWarp(
                    final String name,
                    final dev.turboism.sdk.cubism.model.Part parent,
                    final int index,
                    final int rows,
                    final int columns) {
                facade.requireModelWrite("model.deformers.createWarp");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent = facade.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.WarpDeformer created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_DEFORMERS,
                        delegate.id().value(),
                        () -> values.createWarp(name, unwrappedParent, index, rows, columns));
                return new PermissionCheckedWarpDeformer(facade, wrapperOwner, created);
            }

            @Override
            public dev.turboism.sdk.cubism.model.WarpDeformer createWarp(
                    final String name,
                    final dev.turboism.sdk.cubism.model.Part parent,
                    final int index,
                    final Optional<dev.turboism.sdk.cubism.id.DeformerId> target,
                    final dev.turboism.sdk.cubism.model.WarpGrid grid) {
                facade.requireModelWrite("model.deformers.createWarp");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent = facade.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.WarpDeformer created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_DEFORMERS,
                        delegate.id().value(),
                        () -> values.createWarp(name, unwrappedParent, index, target, grid));
                return new PermissionCheckedWarpDeformer(facade, wrapperOwner, created);
            }

            @Override
            public dev.turboism.sdk.cubism.model.RotationDeformer createRotation(
                    final String name, final dev.turboism.sdk.cubism.model.Part parent, final int index) {
                facade.requireModelWrite("model.deformers.createRotation");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent = facade.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.RotationDeformer created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_DEFORMERS,
                        delegate.id().value(),
                        () -> values.createRotation(name, unwrappedParent, index));
                return new PermissionCheckedRotationDeformer(facade, wrapperOwner, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Deformer deformer) {
                facade.requireModelWrite("model.deformers.remove");
                final dev.turboism.sdk.cubism.model.Deformer unwrapped = facade.unwrapDeformer(wrapperOwner, deformer);
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_DEFORMERS, unwrapped.id().value(), () -> values.remove(unwrapped));
            }

            @Override
            public void applyToChildren(final dev.turboism.sdk.cubism.model.Deformer deformer) {
                facade.requireModelWrite("model.deformers.applyToChildren");
                final dev.turboism.sdk.cubism.model.Deformer unwrapped = facade.unwrapDeformer(wrapperOwner, deformer);
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_DEFORMERS,
                        unwrapped.id().value(),
                        () -> values.applyToChildren(unwrapped));
            }

            @Override
            public dev.turboism.sdk.cubism.model.AutoCreateDeformersResult autoCreate(
                    final java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>
                            assignments) {
                facade.requireModelWrite("model.deformers.autoCreate");
                return facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_DEFORMERS, delegate.id().value(), () -> values.autoCreate(assignments));
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.DeformerContainmentReport> validateContainment() {
                facade.requireModelRead("model.deformers.validateContainment");
                return dev.turboism.sdk.cubism.model.DeformerContainmentValidator.validateAll(
                        PermissionCheckedModel.this);
            }
        };
    }

    private dev.turboism.sdk.cubism.model.Deformer wrapDeformer(final dev.turboism.sdk.cubism.model.Deformer value) {
        if (value instanceof dev.turboism.sdk.cubism.model.WarpDeformer warp) {
            return new PermissionCheckedWarpDeformer(facade, wrapperOwner, warp);
        }
        if (value instanceof dev.turboism.sdk.cubism.model.RotationDeformer rotation) {
            return new PermissionCheckedRotationDeformer(facade, wrapperOwner, rotation);
        }
        return new PermissionCheckedDeformer(facade, wrapperOwner, value);
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpDeformers warpDeformers() {
        facade.requireModelRead("model.warpDeformers");
        final dev.turboism.sdk.cubism.model.WarpDeformers values = delegate.warpDeformers();
        return new dev.turboism.sdk.cubism.model.WarpDeformers() {
            @Override
            public List<dev.turboism.sdk.cubism.model.WarpDeformer> all() {
                facade.requireModelRead("model.warpDeformers.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.WarpDeformer)
                                new PermissionCheckedWarpDeformer(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.WarpDeformer find(final dev.turboism.sdk.cubism.id.DeformerId id) {
                facade.requireModelRead("model.warpDeformers.find");
                return new PermissionCheckedWarpDeformer(
                        facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationDeformers rotationDeformers() {
        facade.requireModelRead("model.rotationDeformers");
        final dev.turboism.sdk.cubism.model.RotationDeformers values = delegate.rotationDeformers();
        return new dev.turboism.sdk.cubism.model.RotationDeformers() {
            @Override
            public List<dev.turboism.sdk.cubism.model.RotationDeformer> all() {
                facade.requireModelRead("model.rotationDeformers.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.RotationDeformer)
                                new PermissionCheckedRotationDeformer(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.RotationDeformer find(final dev.turboism.sdk.cubism.id.DeformerId id) {
                facade.requireModelRead("model.rotationDeformers.find");
                return new PermissionCheckedRotationDeformer(
                        facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.Glues glues() {
        facade.requireModelRead("model.glues");
        final dev.turboism.sdk.cubism.model.Glues values = delegate.glues();
        return new dev.turboism.sdk.cubism.model.Glues() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Glue> all() {
                facade.requireModelRead("model.glues.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Glue) new PermissionCheckedGlue(facade, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glue find(final dev.turboism.sdk.cubism.model.GlueId id) {
                facade.requireModelRead("model.glues.find");
                return new PermissionCheckedGlue(facade, values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public java.util.Optional<String> providerVersion() {
                facade.requireModelRead("model.glues.providerVersion");
                return values.providerVersion();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glue create(
                    final String name,
                    final dev.turboism.sdk.cubism.id.ArtMeshId drawableA,
                    final dev.turboism.sdk.cubism.id.ArtMeshId drawableB) {
                facade.requireModelWrite("model.glues.create");
                final String checkedName = Objects.requireNonNull(name, "name");
                final dev.turboism.sdk.cubism.id.ArtMeshId checkedA = Objects.requireNonNull(drawableA, "drawableA");
                final dev.turboism.sdk.cubism.id.ArtMeshId checkedB = Objects.requireNonNull(drawableB, "drawableB");
                final dev.turboism.sdk.cubism.model.Glue created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_GLUES,
                        delegate.id().value(),
                        () -> values.create(checkedName, checkedA, checkedB));
                return new PermissionCheckedGlue(facade, created);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glue create(
                    final String name,
                    final dev.turboism.sdk.cubism.id.ArtMeshId drawableA,
                    final dev.turboism.sdk.cubism.id.ArtMeshId drawableB,
                    final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> vertexBindings) {
                facade.requireModelWrite("model.glues.create");
                final String checkedName = Objects.requireNonNull(name, "name");
                final dev.turboism.sdk.cubism.id.ArtMeshId checkedA = Objects.requireNonNull(drawableA, "drawableA");
                final dev.turboism.sdk.cubism.id.ArtMeshId checkedB = Objects.requireNonNull(drawableB, "drawableB");
                final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> checkedBindings =
                        Objects.requireNonNull(vertexBindings, "vertexBindings");
                final dev.turboism.sdk.cubism.model.Glue created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_GLUES,
                        delegate.id().value(),
                        () -> values.create(checkedName, checkedA, checkedB, checkedBindings));
                return new PermissionCheckedGlue(facade, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Glue glue) {
                facade.requireModelWrite("model.glues.remove");
                final dev.turboism.sdk.cubism.model.Glue target =
                        Objects.requireNonNull(glue, "glue") instanceof PermissionCheckedGlue wrapped
                                ? wrapped.delegate
                                : glue;
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_GLUES, target.id().value(), () -> values.remove(target));
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.GlueId id) {
                facade.requireModelWrite("model.glues.remove");
                final dev.turboism.sdk.cubism.model.GlueId checked = Objects.requireNonNull(id, "id");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_GLUES, checked.value(), () -> values.remove(checked));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtPaths artPaths() {
        facade.requireModelRead("model.artPaths");
        final dev.turboism.sdk.cubism.model.ArtPaths values = delegate.artPaths();
        return new dev.turboism.sdk.cubism.model.ArtPaths() {
            @Override
            public List<dev.turboism.sdk.cubism.model.ArtPath> all() {
                facade.requireModelRead("model.artPaths.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.ArtPath)
                                new PermissionCheckedArtPath(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPath find(final dev.turboism.sdk.cubism.id.ArtPathId id) {
                facade.requireModelRead("model.artPaths.find");
                return new PermissionCheckedArtPath(
                        facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ArtPathBrushPreset> brushes() {
                facade.requireModelRead("model.artPaths.brushes");
                return values.brushes();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathBrushPreset createBrush(
                    final dev.turboism.sdk.cubism.model.ArtPathBrushSpec spec) {
                facade.requireModelWrite("model.artPaths.createBrush");
                final dev.turboism.sdk.cubism.model.ArtPathBrushSpec targetSpec = Objects.requireNonNull(spec, "spec");
                return facade.runSemanticWithOutcome(
                        CubismOperation.CREATE_ART_PATH_BRUSH,
                        targetSpec.name().orElse("brush"),
                        () -> values.createBrush(targetSpec),
                        Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathBrushPreset updateBrush(
                    final String brushGuid, final dev.turboism.sdk.cubism.model.ArtPathBrushSpec spec) {
                facade.requireModelWrite("model.artPaths.updateBrush");
                final String targetGuid = Objects.requireNonNull(brushGuid, "brushGuid");
                final dev.turboism.sdk.cubism.model.ArtPathBrushSpec targetSpec = Objects.requireNonNull(spec, "spec");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_ART_PATH_BRUSH,
                        targetGuid,
                        () -> values.updateBrush(targetGuid, targetSpec),
                        Objects::nonNull);
            }

            @Override
            public void removeBrush(final String brushGuid) {
                facade.requireModelWrite("model.artPaths.removeBrush");
                final String targetGuid = Objects.requireNonNull(brushGuid, "brushGuid");
                facade.runSemanticConfirmed(
                        CubismOperation.DELETE_ART_PATH_BRUSH, targetGuid, () -> values.removeBrush(targetGuid));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting defaultBrushSetting() {
                facade.requireModelRead("model.artPaths.defaultBrushSetting");
                return values.defaultBrushSetting();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting setDefaultBrushSetting(
                    final dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting setting) {
                facade.requireModelWrite("model.artPaths.setDefaultBrushSetting");
                final dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting target =
                        Objects.requireNonNull(setting, "setting");
                return facade.runSemanticWithOutcome(
                        CubismOperation.SET_ART_PATH_DEFAULT_BRUSH_SETTING,
                        "default-brush",
                        () -> values.setDefaultBrushSetting(target),
                        Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult pickLineInfo(
                    final dev.turboism.sdk.cubism.id.ArtMeshId artMeshId,
                    final dev.turboism.sdk.cubism.model.Point2 startPoint,
                    final dev.turboism.sdk.cubism.model.Point2 endPoint,
                    final dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam param) {
                facade.requireModelRead("model.artPaths.pickLineInfo");
                return values.pickLineInfo(
                        Objects.requireNonNull(artMeshId, "artMeshId"),
                        Objects.requireNonNull(startPoint, "startPoint"),
                        Objects.requireNonNull(endPoint, "endPoint"),
                        Objects.requireNonNull(param, "param"));
            }

            @Override
            public java.util.Optional<String> providerVersion() {
                facade.requireModelRead("model.artPaths.providerVersion");
                return values.providerVersion();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPath create(
                    final String name,
                    final java.util.Optional<dev.turboism.sdk.cubism.model.ModelObjectReference> parent,
                    final dev.turboism.sdk.cubism.model.ArtPathGeometry geometry) {
                facade.requireModelWrite("model.artPaths.create");
                final String targetName = Objects.requireNonNull(name, "name");
                final dev.turboism.sdk.cubism.model.ArtPath created = facade.runSemanticWithOutcome(
                        CubismOperation.CREATE_ART_PATH,
                        targetName,
                        () -> values.create(targetName, parent, geometry),
                        Objects::nonNull);
                return new PermissionCheckedArtPath(facade, wrapperOwner, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.ArtPath artPath) {
                facade.requireModelWrite("model.artPaths.remove");
                final dev.turboism.sdk.cubism.model.ArtPath target =
                        Objects.requireNonNull(artPath, "artPath") instanceof PermissionCheckedArtPath wrapped
                                ? wrapped.delegate
                                : artPath;
                facade.runSemanticConfirmed(
                        CubismOperation.DELETE_ART_PATH, target.id().value(), () -> values.remove(target));
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.id.ArtPathId id) {
                facade.requireModelWrite("model.artPaths.remove");
                final dev.turboism.sdk.cubism.id.ArtPathId targetId = Objects.requireNonNull(id, "id");
                facade.runSemanticConfirmed(
                        CubismOperation.DELETE_ART_PATH, targetId.value(), () -> values.remove(targetId));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.Aliases aliases() {
        facade.requireModelRead("model.aliases");
        final dev.turboism.sdk.cubism.model.Aliases values = delegate.aliases();
        return new dev.turboism.sdk.cubism.model.Aliases() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Alias> all() {
                facade.requireModelRead("model.aliases.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Alias)
                                new PermissionCheckedAlias(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Alias find(final dev.turboism.sdk.cubism.model.AliasId id) {
                facade.requireModelRead("model.aliases.find");
                return new PermissionCheckedAlias(facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Alias create(
                    final String name,
                    final java.util.Optional<dev.turboism.sdk.cubism.model.PartId> parentPartId,
                    final dev.turboism.sdk.cubism.model.ModelObjectReference referenceObject) {
                facade.requireModelWrite("model.aliases.create");
                final String targetName = Objects.requireNonNull(name, "name");
                final dev.turboism.sdk.cubism.model.Alias created = facade.runSemanticWithOutcome(
                        CubismOperation.MANAGE_ALIASES,
                        targetName,
                        () -> values.create(targetName, parentPartId, referenceObject),
                        Objects::nonNull);
                return new PermissionCheckedAlias(facade, wrapperOwner, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Alias alias) {
                facade.requireModelWrite("model.aliases.remove");
                final dev.turboism.sdk.cubism.model.Alias target =
                        Objects.requireNonNull(alias, "alias") instanceof PermissionCheckedAlias wrapped
                                ? wrapped.delegate
                                : alias;
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_ALIASES, target.id().value(), () -> values.remove(target));
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.AliasId id) {
                facade.requireModelWrite("model.aliases.remove");
                final dev.turboism.sdk.cubism.model.AliasId targetId = Objects.requireNonNull(id, "id");
                facade.runSemanticConfirmed(
                        CubismOperation.MANAGE_ALIASES, targetId.value(), () -> values.remove(targetId));
            }

            @Override
            public java.util.Optional<String> providerVersion() {
                facade.requireModelRead("model.aliases.providerVersion");
                return values.providerVersion();
            }
        };
    }

    @Override
    public void update() {
        facade.requireModelWrite("model.update");
        facade.runSemanticConfirmed(CubismOperation.UPDATE_MODEL, id().value(), delegate::update);
    }

    private List<dev.turboism.sdk.cubism.model.ParameterBinding> bindingSnapshot(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
        if (CubismFacadeAdapters.inSourceBatch(facade)
                && target.type() == dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ART_MESH) {
            return delegate
                    .drawables()
                    .find(new dev.turboism.sdk.cubism.id.ArtMeshId(target.id()))
                    .getParameterBindings()
                    .stream()
                    .filter(binding -> parameterId.equals(binding.parameterId()))
                    .toList();
        }
        if (CubismFacadeAdapters.inSourceBatch(facade)
                && target.type() == dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ART_PATH) {
            return delegate
                    .artPaths()
                    .find(new dev.turboism.sdk.cubism.id.ArtPathId(target.id()))
                    .getParameterBindings()
                    .stream()
                    .filter(binding -> parameterId.equals(binding.parameterId()))
                    .toList();
        }
        if (CubismFacadeAdapters.inSourceBatch(facade)
                && target.type() == dev.turboism.sdk.cubism.model.ParameterBindingTargetType.PART) {
            return delegate
                    .parts()
                    .find(new dev.turboism.sdk.cubism.model.PartId(target.id()))
                    .getParameterBindings()
                    .stream()
                    .filter(binding -> parameterId.equals(binding.parameterId()))
                    .toList();
        }
        if (CubismFacadeAdapters.inSourceBatch(facade)
                && target.type() == dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ALIAS) {
            return delegate
                    .aliases()
                    .find(new dev.turboism.sdk.cubism.model.AliasId(target.id()))
                    .getParameterBindings()
                    .stream()
                    .filter(binding -> parameterId.equals(binding.parameterId()))
                    .toList();
        }
        return bindingSnapshot(parameterId);
    }

    private List<dev.turboism.sdk.cubism.model.ParameterBinding> bindingSnapshot(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
        return List.copyOf(delegate.parameters().find(parameterId).getParameterBindings());
    }

    private List<dev.turboism.sdk.cubism.model.ParameterBinding> allBindingSnapshot() {
        return delegate.parameters().all().stream()
                .flatMap(parameter -> parameter.getParameterBindings().stream())
                .toList();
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
