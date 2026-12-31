package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import java.util.List;
import java.util.Objects;

final class SessionModel
        implements CubismModel, dev.turboism.core.event.DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final CubismModel delegate;

    SessionModel(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final CubismModel delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.modelGeneration = modelGeneration;
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    long generation() {
        return generation;
    }

    CubismModel delegate() {
        return delegate;
    }

    @Override
    public dev.turboism.sdk.cubism.id.ModelId id() {
        return host.current(generation, CubismModel::id, delegate);
    }

    @Override
    public ReadScope openReadScope() {
        return host.current(generation, CubismModel::openReadScope, delegate);
    }

    @Override
    public String name() {
        return host.current(generation, CubismModel::name, delegate);
    }

    @Override
    public void setName(final String name) {
        host.guardedVoid(generation, () -> delegate.setName(name));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ModelInstance> modelInstances() {
        return host.current(generation, CubismModel::modelInstances, delegate);
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.model.ModelInstance> currentModelInstance() {
        return host.current(generation, CubismModel::currentModelInstance, delegate);
    }

    @Override
    public boolean modelEditing() {
        return host.current(generation, CubismModel::modelEditing, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.core.MocInfo mocInfo() {
        return host.current(generation, CubismModel::mocInfo, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterDefinitions parameterDefinitions() {
        return new SessionParameterDefinitions(
                host, generation, host.current(generation, CubismModel::parameterDefinitions, delegate));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelStatistics statistics() {
        return host.current(generation, CubismModel::statistics, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.HostConflictPolygonReport hostConflictPolygons() {
        return host.current(generation, CubismModel::hostConflictPolygons, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.HostConflictPolygonDiagnosticReport hostConflictPolygons(
            final dev.turboism.sdk.cubism.model.HostConflictPolygonQuery query) {
        return host.current(generation, model -> model.hostConflictPolygons(query), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState hostConflictPolygonHighlight() {
        return host.current(generation, CubismModel::hostConflictPolygonHighlight, delegate);
    }

    @Override
    public int updateHostConflictPolygons(final java.util.List<dev.turboism.sdk.cubism.id.ArtMeshId> drawableIds) {
        return host.current(generation, model -> model.updateHostConflictPolygons(drawableIds), delegate);
    }

    @Override
    public int clearHostConflictPolygons(final java.util.List<dev.turboism.sdk.cubism.id.ArtMeshId> drawableIds) {
        return host.current(generation, model -> model.clearHostConflictPolygons(drawableIds), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState setHostConflictPolygonHighlight(
            final boolean enabled, final dev.turboism.sdk.cubism.model.Color color) {
        return host.current(generation, model -> model.setHostConflictPolygonHighlight(enabled, color), delegate);
    }

    @Override
    public java.util.List<dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot> psdDocuments() {
        return host.current(generation, CubismModel::psdDocuments, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelProfile profile() {
        return host.current(generation, CubismModel::profile, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.PhysicsSettings physicsSettings() {
        return host.current(generation, CubismModel::physicsSettings, delegate);
    }

    @Override
    public void replacePhysicsSettings(final dev.turboism.sdk.cubism.model.PhysicsSettings.DocumentSpec document) {
        host.guardedVoid(generation, () -> delegate.replacePhysicsSettings(document));
    }

    @Override
    public dev.turboism.sdk.cubism.model.EffectParameterGroups effectParameterGroups() {
        return host.current(generation, CubismModel::effectParameterGroups, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.EffectParameterGroups replaceEffectParameterGroups(
            final dev.turboism.sdk.cubism.model.EffectParameterGroups.DocumentSpec spec) {
        return host.current(generation, model -> model.replaceEffectParameterGroups(spec), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.MotionSyncSettings motionSyncSettings() {
        return host.current(generation, CubismModel::motionSyncSettings, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.MotionSyncSettings replaceMotionSyncSettings(
            final dev.turboism.sdk.cubism.model.MotionSyncSettings.DocumentSpec spec) {
        return host.current(generation, model -> model.replaceMotionSyncSettings(spec), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult bakeMotionSync(
            final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest request) {
        return host.current(generation, model -> model.bakeMotionSync(request), delegate);
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult>
            bakeMotionSyncAsync(final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest request) {
        return host.current(generation, model -> model.bakeMotionSyncAsync(request), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult bakeMotionSync(
            final dev.turboism.sdk.cubism.model.MotionSyncSettings.UserFileBakeRequest request) {
        return host.current(generation, model -> model.bakeMotionSync(request), delegate);
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult>
            bakeMotionSyncAsync(final dev.turboism.sdk.cubism.model.MotionSyncSettings.UserFileBakeRequest request) {
        return host.current(generation, model -> model.bakeMotionSyncAsync(request), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult bakePhysics(
            final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
        return host.current(generation, model -> model.bakePhysics(request), delegate);
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult>
            bakePhysicsAsync(final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
        return host.current(generation, model -> model.bakePhysicsAsync(request), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoYure autoYure() {
        return new SessionAutoYure(host, generation, host.current(generation, CubismModel::autoYure, delegate));
    }

    @Override
    public dev.turboism.sdk.cubism.model.Rotate3D rotate3d() {
        return new SessionRotate3D(host, generation, host.current(generation, CubismModel::rotate3d, delegate));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterControllers parameterControllers() {
        return new SessionParameterControllers(
                host, generation, host.current(generation, CubismModel::parameterControllers, delegate));
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoFace autoFace() {
        return new SessionAutoFace(host, generation, host.current(generation, CubismModel::autoFace, delegate));
    }

    @Override
    public dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog autoMeshPresets() {
        final dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog catalog =
                host.current(generation, CubismModel::autoMeshPresets, delegate);
        return new dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog() {
            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> presets() {
                return host.guarded(generation, catalog::presets);
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> defaultPresets() {
                return host.guarded(generation, catalog::defaultPresets);
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> userPresets() {
                return host.guarded(generation, catalog::userPresets);
            }

            @Override
            public java.util.Optional<dev.turboism.sdk.cubism.model.AutoMeshPreset> find(final String name) {
                return host.guarded(generation, () -> catalog.find(name));
            }

            @Override
            public void applyTo(final dev.turboism.sdk.cubism.model.Drawable drawable, final String presetName) {
                host.guardedVoid(generation, () -> catalog.applyTo(drawable, presetName));
            }
        };
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.AnimationDocument> animationDocuments() {
        return host.current(generation, CubismModel::animationDocuments, delegate).stream()
                .map(document -> (dev.turboism.sdk.cubism.model.AnimationDocument)
                        new SessionAnimationDocument(host, generation, document))
                .toList();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelTextures textures() {
        return new SessionModelTextures(host, generation, host.current(generation, CubismModel::textures, delegate));
    }

    @Override
    public boolean defaultKeyformLocked() {
        return host.current(generation, CubismModel::defaultKeyformLocked, delegate);
    }

    @Override
    public void setDefaultKeyformLocked(final boolean locked) {
        host.guardedVoid(generation, () -> delegate.setDefaultKeyformLocked(locked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelEditLevel editLevel() {
        return host.current(generation, CubismModel::editLevel, delegate);
    }

    @Override
    public void setEditLevel(final dev.turboism.sdk.cubism.model.ModelEditLevel level) {
        host.guardedVoid(generation, () -> delegate.setEditLevel(level));
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.model.ModelTargetVersion> targetVersion() {
        return host.current(generation, CubismModel::targetVersion, delegate);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ModelTargetVersion> supportedTargetVersions() {
        return host.current(generation, CubismModel::supportedTargetVersions, delegate);
    }

    @Override
    public void setTargetVersion(final dev.turboism.sdk.cubism.model.ModelTargetVersion version) {
        host.guardedVoid(generation, () -> delegate.setTargetVersion(version));
    }

    @Override
    public Parameters parameters() {
        return new SessionParameters(
                host,
                generation,
                modelGeneration,
                modelId,
                host.current(generation, CubismModel::parameters, delegate));
    }

    @Override
    public ParameterGroups parameterGroups() {
        return new SessionParameterGroups(
                host,
                generation,
                modelGeneration,
                modelId,
                host.current(generation, CubismModel::parameterGroups, delegate));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterBindingOperations parameterBindings(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
        final dev.turboism.sdk.cubism.model.ParameterBindingOperations operations =
                host.current(generation, model -> model.parameterBindings(parameterId), delegate);
        return new dev.turboism.sdk.cubism.model.ParameterBindingOperations() {
            @Override
            public dev.turboism.sdk.cubism.model.BlendShapeOperations blendShapes(
                    dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
                var blend = host.current(generation, ignored -> operations.blendShapes(target), delegate);
                return new dev.turboism.sdk.cubism.model.BlendShapeOperations() {
                    @Override
                    public Snapshot snapshot() {
                        return host.current(generation, ignored -> blend.snapshot(), delegate);
                    }

                    @Override
                    public void bind(List<Float> keys) {
                        host.guardedVoid(generation, () -> blend.bind(keys));
                    }

                    @Override
                    public void deleteKey(float key) {
                        host.guardedVoid(generation, () -> blend.deleteKey(key));
                    }

                    @Override
                    public void unbind() {
                        host.guardedVoid(generation, blend::unbind);
                    }

                    @Override
                    public void moveKey(float fromKey, float toKey) {
                        host.guardedVoid(generation, () -> blend.moveKey(fromKey, toKey));
                    }

                    @Override
                    public void write(float key, Geometry geometry) {
                        host.guardedVoid(generation, () -> blend.write(key, geometry));
                    }

                    @Override
                    public void writeOpacity(float key, float opacity) {
                        host.guardedVoid(generation, () -> blend.writeOpacity(key, opacity));
                    }

                    @Override
                    public java.util.Map<String, Float> formOpacities() {
                        return host.current(generation, ignored -> blend.formOpacities(), delegate);
                    }

                    @Override
                    public void writeDrawOrder(float key, int drawOrder) {
                        host.guardedVoid(generation, () -> blend.writeDrawOrder(key, drawOrder));
                    }

                    @Override
                    public java.util.Map<String, Integer> formDrawOrders() {
                        return host.current(generation, ignored -> blend.formDrawOrders(), delegate);
                    }

                    @Override
                    public void writeMultiplyColor(float key, dev.turboism.sdk.cubism.model.Color color) {
                        host.guardedVoid(generation, () -> blend.writeMultiplyColor(key, color));
                    }

                    @Override
                    public java.util.Map<String, dev.turboism.sdk.cubism.model.Color> formMultiplyColors() {
                        return host.current(generation, ignored -> blend.formMultiplyColors(), delegate);
                    }

                    @Override
                    public void writeScreenColor(float key, dev.turboism.sdk.cubism.model.Color color) {
                        host.guardedVoid(generation, () -> blend.writeScreenColor(key, color));
                    }

                    @Override
                    public java.util.Map<String, dev.turboism.sdk.cubism.model.Color> formScreenColors() {
                        return host.current(generation, ignored -> blend.formScreenColors(), delegate);
                    }

                    @Override
                    public void writeGlueIntensity(float key, float intensity) {
                        host.guardedVoid(generation, () -> blend.writeGlueIntensity(key, intensity));
                    }

                    @Override
                    public java.util.Map<String, Float> formGlueIntensities() {
                        return host.current(generation, ignored -> blend.formGlueIntensities(), delegate);
                    }

                    @Override
                    public java.util.Map<dev.turboism.sdk.cubism.id.ParameterId, Float> editBaseParameters(float key) {
                        return host.current(generation, ignored -> blend.editBaseParameters(key), delegate);
                    }

                    @Override
                    public void captureEditBaseParameters(float key) {
                        host.guardedVoid(generation, () -> blend.captureEditBaseParameters(key));
                    }

                    @Override
                    public void writeEditBaseParameters(
                            float key, java.util.Map<dev.turboism.sdk.cubism.id.ParameterId, Float> values) {
                        host.guardedVoid(generation, () -> blend.writeEditBaseParameters(key, values));
                    }

                    @Override
                    public void clearEditBaseParameters(float key) {
                        host.guardedVoid(generation, () -> blend.clearEditBaseParameters(key));
                    }

                    @Override
                    public void setWeightLimits(List<WeightLimit> limits) {
                        host.guardedVoid(generation, () -> blend.setWeightLimits(limits));
                    }

                    @Override
                    public dev.turboism.sdk.cubism.model.ParameterInterpolation interpolation() {
                        return host.current(generation, ignored -> blend.interpolation(), delegate);
                    }

                    @Override
                    public dev.turboism.sdk.cubism.model.ParameterInterpolationDiagnostics interpolationDiagnostics() {
                        return host.current(generation, ignored -> blend.interpolationDiagnostics(), delegate);
                    }

                    @Override
                    public void setInterpolation(final dev.turboism.sdk.cubism.model.ParameterInterpolation settings) {
                        host.guardedVoid(generation, () -> blend.setInterpolation(settings));
                    }

                    @Override
                    public void removeInterpolation() {
                        host.guardedVoid(generation, blend::removeInterpolation);
                    }

                    @Override
                    public void bakeExtendedInterpolation() {
                        host.guardedVoid(generation, blend::bakeExtendedInterpolation);
                    }
                };
            }

            @Override
            public void bind(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final List<dev.turboism.sdk.cubism.model.ParameterBindingPoint> points) {
                host.guardedVoid(generation, () -> operations.bind(target, points));
            }

            @Override
            public void bindValues(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target, final List<Float> values) {
                host.guardedVoid(generation, () -> operations.bindValues(target, values));
            }

            @Override
            public void createPoint(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final dev.turboism.sdk.cubism.model.ParameterBindingPoint point) {
                host.guardedVoid(generation, () -> operations.createPoint(target, point));
            }

            @Override
            public void movePoint(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final dev.turboism.sdk.cubism.id.ParameterBindingPointId pointId,
                    final float value) {
                host.guardedVoid(generation, () -> operations.movePoint(target, pointId, value));
            }

            @Override
            public void deletePoint(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final dev.turboism.sdk.cubism.id.ParameterBindingPointId pointId) {
                host.guardedVoid(generation, () -> operations.deletePoint(target, pointId));
            }

            @Override
            public void unbind(final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
                host.guardedVoid(generation, () -> operations.unbind(target));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ParameterInterpolation interpolation(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
                return host.current(generation, ignored -> operations.interpolation(target), delegate);
            }

            @Override
            public dev.turboism.sdk.cubism.model.ParameterInterpolationDiagnostics interpolationDiagnostics(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
                return host.current(generation, ignored -> operations.interpolationDiagnostics(target), delegate);
            }

            @Override
            public void setInterpolation(
                    final dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    final dev.turboism.sdk.cubism.model.ParameterInterpolation settings) {
                host.guardedVoid(generation, () -> operations.setInterpolation(target, settings));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations parameterBindingBatch() {
        final dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations operations =
                host.current(generation, CubismModel::parameterBindingBatch, delegate);
        return new dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations() {
            @Override
            public void setInterpolations(
                    dev.turboism.sdk.cubism.model.ParameterBindingTarget target,
                    java.util.Map<
                                    dev.turboism.sdk.cubism.id.ParameterId,
                                    dev.turboism.sdk.cubism.model.ParameterInterpolation>
                            settings) {
                host.guardedVoid(generation, () -> operations.setInterpolations(target, settings));
            }

            @Override
            public void invert(final List<dev.turboism.sdk.cubism.model.ParameterBindingTarget> targets) {
                host.guardedVoid(generation, () -> operations.invert(targets));
            }

            @Override
            public void transfer(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                host.guardedVoid(generation, () -> operations.transfer(plan));
            }

            @Override
            public void transferClamped(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                host.guardedVoid(generation, () -> operations.transferClamped(plan));
            }

            @Override
            public void transferMorphClamped(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                host.guardedVoid(generation, () -> operations.transferMorphClamped(plan));
            }
        };
    }

    @Override
    public Canvas canvas() {
        return new SessionCanvas(host, generation, host.current(generation, CubismModel::canvas, delegate));
    }

    @Override
    public void renameDeformers(final List<dev.turboism.sdk.cubism.model.DeformerRename> renames) {
        host.guardedVoid(generation, () -> delegate.renameDeformers(renames));
    }

    @Override
    public void renameObjects(final List<dev.turboism.sdk.cubism.model.rename.ObjectRename> renames) {
        host.guardedVoid(generation, () -> delegate.renameObjects(renames));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelNamingIndex namingIndex() {
        return host.current(generation, CubismModel::namingIndex, delegate);
    }

    @Override
    public Parts parts() {
        return new SessionParts(
                host, generation, modelGeneration, modelId, host.current(generation, CubismModel::parts, delegate));
    }

    @Override
    public Drawables drawables() {
        return new SessionDrawables(
                host, generation, modelGeneration, modelId, host.current(generation, CubismModel::drawables, delegate));
    }

    @Override
    public Deformers deformers() {
        return new SessionDeformers(
                host, generation, modelGeneration, modelId, host.current(generation, CubismModel::deformers, delegate));
    }

    @Override
    public WarpDeformers warpDeformers() {
        return new SessionWarpDeformers(
                host, generation, host.current(generation, CubismModel::warpDeformers, delegate));
    }

    @Override
    public RotationDeformers rotationDeformers() {
        return new SessionRotationDeformers(
                host, generation, host.current(generation, CubismModel::rotationDeformers, delegate));
    }

    @Override
    public Glues glues() {
        return new SessionGlues(host, generation, host.current(generation, CubismModel::glues, delegate));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtPaths artPaths() {
        return new SessionArtPaths(host, generation, host.current(generation, CubismModel::artPaths, delegate));
    }

    @Override
    public dev.turboism.sdk.cubism.model.Aliases aliases() {
        return new SessionAliases(host, generation, host.current(generation, CubismModel::aliases, delegate));
    }

    @Override
    public void update() {
        host.guardedVoid(generation, delegate::update);
    }

    @Override
    public void replaceArtMeshClipMasks(final List<ClipMaskReplacement> replacements) {
        host.guardedVoid(generation, () -> delegate.replaceArtMeshClipMasks(replacements));
    }

    @Override
    public void shiftDrawOrders(final List<dev.turboism.sdk.cubism.model.DrawOrderShift> shifts) {
        host.guardedVoid(generation, () -> delegate.shiftDrawOrders(shifts));
    }

    @Override
    public dev.turboism.sdk.cubism.model.CubismMocExport exportMoc(
            final dev.turboism.sdk.cubism.model.CubismMocExportSettings settings) {
        return host.current(generation, model -> model.exportMoc(settings), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.modeling.ModelingSoloService modelingSolo() {
        final dev.turboism.sdk.cubism.modeling.ModelingSoloService service =
                host.current(generation, CubismModel::modelingSolo, delegate);
        return new dev.turboism.sdk.cubism.modeling.ModelingSoloService() {
            @Override
            public boolean isAvailable() {
                return host.current(generation, ignored -> service.isAvailable(), delegate);
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingSoloState state() {
                return host.current(generation, ignored -> service.state(), delegate);
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingSoloState update(
                    final dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest request) {
                return host.current(generation, ignored -> service.update(request), delegate);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService modelingTempSnapshots() {
        final dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService service =
                host.current(generation, CubismModel::modelingTempSnapshots, delegate);
        return new dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService() {
            @Override
            public boolean isAvailable() {
                return host.current(generation, ignored -> service.isAvailable(), delegate);
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState state() {
                return host.current(generation, ignored -> service.state(), delegate);
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult save(final int slotIndex) {
                return host.current(generation, ignored -> service.save(slotIndex), delegate);
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult show(final int slotIndex) {
                return host.current(generation, ignored -> service.show(slotIndex), delegate);
            }

            @Override
            public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult hide(final int slotIndex) {
                return host.current(generation, ignored -> service.hide(slotIndex), delegate);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.model.CubismRenderedPixels renderPixels(final int width, final int height) {
        return host.current(generation, model -> model.renderPixels(width, height), delegate);
    }
}
