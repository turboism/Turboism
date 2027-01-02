package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Package-private delegate for permission-checked parameter, group, and blend-shape views. */
final class PermissionCheckedModelParametersDelegate {
    private static final String BLEND_ACCESS_OPERATION = "model.parameterBindings.blendShapes";
    private static final String BIND_PARAMETER = "model.parameterBindings.bind";
    private static final String BLEND_SNAPSHOT_OPERATION = "model.blendShapes.snapshot";
    private static final String BLEND_BIND_OPERATION = "model.blendShapes.bind";
    private static final String BLEND_DELETE_KEY_OPERATION = "model.blendShapes.deleteKey";
    private static final String BLEND_UNBIND_OPERATION = "model.blendShapes.unbind";
    private static final String BLEND_MOVE_KEY_OPERATION = "model.blendShapes.moveKey";
    private static final String BLEND_WRITE_OPERATION = "model.blendShapes.write";
    private static final String BLEND_LIMIT_OPERATION = "model.blendShapes.setWeightLimits";

    private final PermissionCheckedFacadeSupport facade;
    private final PermissionCheckedModel ownerModel;
    private final CubismModel delegate;

    PermissionCheckedModelParametersDelegate(
            final PermissionCheckedFacadeSupport facade,
            final PermissionCheckedModel ownerModel,
            final CubismModel delegate) {
        this.facade = facade;
        this.ownerModel = ownerModel;
        this.delegate = delegate;
    }

    dev.turboism.sdk.cubism.model.ParameterDefinitions parameterDefinitions() {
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

    Parameters parameters() {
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
                final Parameter created = facade.runVetoGuardedSemantic(
                        delegate, CubismOperation.MANAGE_PARAMETERS, subject, () -> parameters.create(definition));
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
                final Parameter created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_PARAMETERS,
                        subject,
                        () -> parameters.create(definition, folderId));
                return new PermissionCheckedParameter(facade, created);
            }

            @Override
            public Parameter create(
                    final dev.turboism.sdk.cubism.model.ParameterDefinition definition,
                    final dev.turboism.sdk.cubism.model.ParameterMetadata metadata) {
                facade.requireModelWrite("model.parameters.create");
                final String subject = definition != null && definition.id() != null
                        ? definition.id().value()
                        : delegate.id().value();
                final Parameter created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_PARAMETERS,
                        subject,
                        () -> parameters.create(definition, metadata));
                return new PermissionCheckedParameter(facade, created);
            }

            @Override
            public Parameter create(
                    final dev.turboism.sdk.cubism.model.ParameterDefinition definition,
                    final Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId,
                    final dev.turboism.sdk.cubism.model.ParameterMetadata metadata) {
                facade.requireModelWrite("model.parameters.create");
                final String subject = definition != null && definition.id() != null
                        ? definition.id().value()
                        : delegate.id().value();
                final Parameter created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_PARAMETERS,
                        subject,
                        () -> parameters.create(definition, folderId, metadata));
                return new PermissionCheckedParameter(facade, created);
            }

            @Override
            public Parameter copy(final dev.turboism.sdk.cubism.id.ParameterId id) {
                facade.requireModelWrite("model.parameters.copy");
                final String subject = id != null ? id.value() : delegate.id().value();
                final Parameter copied = facade.runVetoGuardedSemantic(
                        delegate, CubismOperation.MANAGE_PARAMETERS, subject, () -> parameters.copy(id));
                return new PermissionCheckedParameter(facade, copied);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.id.ParameterId id) {
                facade.requireModelWrite("model.parameters.remove");
                final String subject = id != null ? id.value() : delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.MANAGE_PARAMETERS, subject, () -> parameters.remove(id));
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
                final List<Parameter> created = facade.runVetoGuardedSemantic(
                        delegate,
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
                facade.runVetoGuardedSemanticConfirmed(
                        delegate,
                        CubismOperation.MANAGE_PARAMETERS,
                        delegate.id().value(),
                        () -> parameters.removeMany(ids));
            }

            @Override
            public void applyTransientValues(
                    final java.util.Map<dev.turboism.sdk.cubism.id.ParameterId, Float> values) {
                facade.requireModelWrite("model.parameters.applyTransientValues");
                facade.runSemanticConfirmed(
                        CubismOperation.SET_PARAMETER_VALUE,
                        delegate.id().value(),
                        () -> parameters.applyTransientValues(values));
            }
        };
    }

    ParameterGroups parameterGroups() {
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
                final ParameterGroup added = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_PARAMETER_GROUPS,
                        delegate.id().value(),
                        () -> groups.addGroup(name));
                return new PermissionCheckedParameterGroup(facade, added);
            }

            @Override
            public void removeGroup(final dev.turboism.sdk.cubism.id.ParameterGroupId id) {
                facade.requireModelWrite("model.parameterGroups.removeGroup");
                final String subject = id != null ? id.value() : delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.MANAGE_PARAMETER_GROUPS, subject, () -> groups.removeGroup(id));
            }

            @Override
            public void moveParameter(
                    final dev.turboism.sdk.cubism.id.ParameterId parameterId,
                    final dev.turboism.sdk.cubism.id.ParameterGroupId targetGroupId) {
                facade.requireModelWrite("model.parameterGroups.moveParameter");
                final String subject = parameterId != null
                        ? parameterId.value()
                        : delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        delegate,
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
                facade.runVetoGuardedSemanticConfirmed(
                        delegate,
                        CubismOperation.MANAGE_PARAMETER_GROUPS,
                        subject,
                        () -> groups.moveParameter(parameterId, targetGroupId, insertIndex));
            }
        };
    }

    dev.turboism.sdk.cubism.model.ParameterBindingOperations parameterBindings(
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
                    public Metadata metadata() {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.metadata();
                    }

                    @Override
                    public List<WeightLimit> weightLimits() {
                        facade.requireModelRead(BLEND_SNAPSHOT_OPERATION);
                        return blend.weightLimits();
                    }

                    @Override
                    public void bind(List<Float> keys) {
                        facade.requireModelWrite(BLEND_BIND_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                                blendSubject,
                                () -> blend.bind(keys));
                    }

                    @Override
                    public void deleteKey(float key) {
                        facade.requireModelWrite(BLEND_DELETE_KEY_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                                blendSubject,
                                () -> blend.deleteKey(key));
                    }

                    @Override
                    public void unbind() {
                        facade.requireModelWrite(BLEND_UNBIND_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend, CubismOperation.UPDATE_BLEND_SHAPE_BINDING, blendSubject, blend::unbind);
                    }

                    @Override
                    public void moveKey(float fromKey, float toKey) {
                        facade.requireModelWrite(BLEND_MOVE_KEY_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                                blendSubject,
                                () -> blend.moveKey(fromKey, toKey));
                    }

                    @Override
                    public void write(float key, Geometry geometry) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.write(key, geometry));
                    }

                    @Override
                    public void writeOpacity(float key, float opacity) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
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
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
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
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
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
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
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
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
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
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.captureEditBaseParameters(key));
                    }

                    @Override
                    public void writeEditBaseParameters(
                            float key, java.util.Map<dev.turboism.sdk.cubism.id.ParameterId, Float> values) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.writeEditBaseParameters(key, values));
                    }

                    @Override
                    public void clearEditBaseParameters(float key) {
                        facade.requireModelWrite(BLEND_WRITE_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                                blendSubject,
                                () -> blend.clearEditBaseParameters(key));
                    }

                    @Override
                    public void setWeightLimits(List<WeightLimit> limits) {
                        facade.requireModelWrite(BLEND_LIMIT_OPERATION);
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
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
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.SET_PARAMETER_INTERPOLATION,
                                blendSubject,
                                () -> blend.setInterpolation(settings));
                    }

                    @Override
                    public void removeInterpolation() {
                        facade.requireModelWrite("model.parameterBindings.blendShapes.removeInterpolation");
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
                                CubismOperation.SET_PARAMETER_INTERPOLATION,
                                blendSubject,
                                blend::removeInterpolation);
                    }

                    @Override
                    public void bakeExtendedInterpolation() {
                        facade.requireModelWrite("model.parameterBindings.blendShapes.bakeExtendedInterpolation");
                        facade.runVetoGuardedSemanticConfirmed(
                                blend,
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

    dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations parameterBindingBatch() {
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
                        ownerModel.id().value(),
                        () -> targetsBindingSnapshot(targets),
                        () -> operations.invert(targets));
            }

            @Override
            public void transfer(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                facade.requireModelWrite("model.parameterBindingBatch.transfer");
                facade.runSemantic(
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                        ownerModel.id().value(),
                        () -> targetsBindingSnapshot(plan == null ? List.of() : plan.targets()),
                        () -> operations.transfer(plan));
            }

            @Override
            public void transferClamped(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                facade.requireModelWrite("model.parameterBindingBatch.transferClamped");
                facade.runSemantic(
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                        ownerModel.id().value(),
                        () -> targetsBindingSnapshot(plan == null ? List.of() : plan.targets()),
                        () -> operations.transferClamped(plan));
            }

            @Override
            public void transferMorphClamped(final dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan plan) {
                facade.requireModelWrite("model.parameterBindingBatch.transferMorphClamped");
                facade.runSemantic(
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                        ownerModel.id().value(),
                        () -> targetsBindingSnapshot(plan == null ? List.of() : plan.targets()),
                        () -> operations.transferMorphClamped(plan));
            }
        };
    }

    private List<dev.turboism.sdk.cubism.model.ParameterBinding> bindingSnapshot(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
        if (facade.inSourceBatch() && target != null) {
            return targetBindings(target).stream()
                    .filter(binding -> parameterId.equals(binding.parameterId()))
                    .toList();
        }
        return bindingSnapshot(parameterId);
    }

    private List<dev.turboism.sdk.cubism.model.ParameterBinding> bindingSnapshot(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
        return List.copyOf(delegate.parameters().find(parameterId).getParameterBindings());
    }

    private List<dev.turboism.sdk.cubism.model.ParameterBinding> targetsBindingSnapshot(
            final List<dev.turboism.sdk.cubism.model.ParameterBindingTarget> targets) {
        if (targets == null || targets.isEmpty()) {
            return List.of();
        }
        final java.util.Set<dev.turboism.sdk.cubism.model.ParameterBindingTarget> uniqueTargets =
                new java.util.LinkedHashSet<>();
        for (final dev.turboism.sdk.cubism.model.ParameterBindingTarget target : targets) {
            if (target != null) {
                uniqueTargets.add(target);
            }
        }
        if (uniqueTargets.isEmpty()) {
            return List.of();
        }
        final java.util.List<dev.turboism.sdk.cubism.model.ParameterBinding> snapshot = new java.util.ArrayList<>();
        for (final dev.turboism.sdk.cubism.model.ParameterBindingTarget target : uniqueTargets) {
            snapshot.addAll(targetBindings(target));
        }
        return List.copyOf(snapshot);
    }

    private List<dev.turboism.sdk.cubism.model.ParameterBinding> targetBindings(
            final dev.turboism.sdk.cubism.model.ParameterBindingTarget target) {
        final List<dev.turboism.sdk.cubism.model.ParameterBinding> bindings =
                switch (target.type()) {
                    case ART_MESH ->
                        delegate.drawables()
                                .find(new dev.turboism.sdk.cubism.id.ArtMeshId(target.id()))
                                .getParameterBindings();
                    case ART_PATH ->
                        delegate.artPaths()
                                .find(new dev.turboism.sdk.cubism.id.ArtPathId(target.id()))
                                .getParameterBindings();
                    case WARP_DEFORMER, ROTATION_DEFORMER ->
                        delegate.deformers()
                                .find(new dev.turboism.sdk.cubism.id.DeformerId(target.id()))
                                .getParameterBindings();
                    case GLUE ->
                        delegate.glues()
                                .find(new dev.turboism.sdk.cubism.model.GlueId(target.id()))
                                .getParameterBindings();
                    case PART ->
                        delegate.parts()
                                .find(new dev.turboism.sdk.cubism.model.PartId(target.id()))
                                .getParameterBindings();
                    case ALIAS ->
                        delegate.aliases()
                                .find(new dev.turboism.sdk.cubism.model.AliasId(target.id()))
                                .getParameterBindings();
                };
        return bindings.stream()
                .filter(binding -> target.equals(binding.target()))
                .toList();
    }
}
