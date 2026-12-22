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

final class SessionModel implements CubismModel {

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
    public dev.turboism.sdk.cubism.model.AutoYure autoYure() {
        return host.current(generation, CubismModel::autoYure, delegate);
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
                    public void setWeightLimits(List<WeightLimit> limits) {
                        host.guardedVoid(generation, () -> blend.setWeightLimits(limits));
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
        final dev.turboism.sdk.cubism.model.ArtPaths target = host.current(generation, CubismModel::artPaths, delegate);
        return new dev.turboism.sdk.cubism.model.ArtPaths() {
            @Override
            public boolean supported() {
                return host.guarded(generation, target::supported);
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ArtPath> all() {
                return host.guarded(
                        generation,
                        () -> target.all().stream()
                                .map(path -> wrapArtPath(path))
                                .toList());
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPath find(final dev.turboism.sdk.cubism.id.ModelObjectId id) {
                return host.guarded(generation, () -> wrapArtPath(target.find(id)));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPath create(
                    final String name, final List<dev.turboism.sdk.cubism.model.Point2> controlPoints) {
                return host.guarded(generation, () -> wrapArtPath(target.create(name, controlPoints)));
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.id.ModelObjectId id) {
                host.guardedVoid(generation, () -> target.remove(id));
            }

            private dev.turboism.sdk.cubism.model.ArtPath wrapArtPath(
                    final dev.turboism.sdk.cubism.model.ArtPath path) {
                return new dev.turboism.sdk.cubism.model.ArtPath() {
                    @Override
                    public dev.turboism.sdk.cubism.id.ModelObjectId id() {
                        return host.guarded(generation, path::id);
                    }

                    @Override
                    public String name() {
                        return host.guarded(generation, path::name);
                    }

                    @Override
                    public void setName(final String name) {
                        host.guardedVoid(generation, () -> path.setName(name));
                    }

                    @Override
                    public boolean visible() {
                        return host.guarded(generation, path::visible);
                    }

                    @Override
                    public void setVisible(final boolean visible) {
                        host.guardedVoid(generation, () -> path.setVisible(visible));
                    }

                    @Override
                    public float opacity() {
                        return host.guarded(generation, path::opacity);
                    }

                    @Override
                    public void setOpacity(final float opacity) {
                        host.guardedVoid(generation, () -> path.setOpacity(opacity));
                    }

                    @Override
                    public List<dev.turboism.sdk.cubism.model.Point2> controlPoints() {
                        return host.guarded(generation, path::controlPoints);
                    }

                    @Override
                    public void setControlPoints(final List<dev.turboism.sdk.cubism.model.Point2> points) {
                        host.guardedVoid(generation, () -> path.setControlPoints(points));
                    }
                };
            }
        };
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
    public dev.turboism.sdk.cubism.model.CubismMocExport exportMoc(
            final dev.turboism.sdk.cubism.model.CubismMocExportSettings settings) {
        return host.current(generation, model -> model.exportMoc(settings), delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.model.CubismRenderedPixels renderPixels(final int width, final int height) {
        return host.current(generation, model -> model.renderPixels(width, height), delegate);
    }
}
