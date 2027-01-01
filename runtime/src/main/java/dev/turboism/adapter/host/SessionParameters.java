package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.ui.appearance.model.ParameterAppearance;
import dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance;
import java.util.List;
import java.util.Objects;

final class SessionParameterDefinitions implements dev.turboism.sdk.cubism.model.ParameterDefinitions {
    private final DynamicCubismModelAccess host;
    final long generation;
    final dev.turboism.sdk.cubism.model.ParameterDefinitions delegate;

    SessionParameterDefinitions(
            final DynamicCubismModelAccess host,
            final long generation,
            final dev.turboism.sdk.cubism.model.ParameterDefinitions delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterDefinition> all() {
        return host.guarded(generation, delegate::all);
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterDefinition find(final dev.turboism.sdk.cubism.id.ParameterId id) {
        return host.guarded(generation, () -> delegate.find(id));
    }
}

final class SessionParameters implements Parameters {
    private final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final Parameters delegate;

    SessionParameters(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final Parameters delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.modelGeneration = modelGeneration;
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<Parameter> all() {
        return host.guarded(
                generation,
                () -> delegate.all().stream()
                        .map(value ->
                                (Parameter) new SessionParameter(host, generation, modelGeneration, modelId, value))
                        .toList());
    }

    @Override
    public Parameter find(final dev.turboism.sdk.cubism.id.ParameterId id) {
        return host.guarded(
                generation, () -> new SessionParameter(host, generation, modelGeneration, modelId, delegate.find(id)));
    }

    @Override
    public Parameter create(final dev.turboism.sdk.cubism.model.ParameterDefinition definition) {
        return host.guarded(
                generation,
                () -> new SessionParameter(host, generation, modelGeneration, modelId, delegate.create(definition)));
    }

    @Override
    public Parameter create(
            final dev.turboism.sdk.cubism.model.ParameterDefinition definition,
            final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
        return host.guarded(
                generation,
                () -> new SessionParameter(
                        host, generation, modelGeneration, modelId, delegate.create(definition, folderId)));
    }

    @Override
    public Parameter create(
            final dev.turboism.sdk.cubism.model.ParameterDefinition definition,
            final dev.turboism.sdk.cubism.model.ParameterMetadata metadata) {
        return host.guarded(
                generation,
                () -> new SessionParameter(
                        host, generation, modelGeneration, modelId, delegate.create(definition, metadata)));
    }

    @Override
    public Parameter create(
            final dev.turboism.sdk.cubism.model.ParameterDefinition definition,
            final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId,
            final dev.turboism.sdk.cubism.model.ParameterMetadata metadata) {
        return host.guarded(
                generation,
                () -> new SessionParameter(
                        host, generation, modelGeneration, modelId, delegate.create(definition, folderId, metadata)));
    }

    @Override
    public Parameter copy(final dev.turboism.sdk.cubism.id.ParameterId id) {
        return host.guarded(
                generation, () -> new SessionParameter(host, generation, modelGeneration, modelId, delegate.copy(id)));
    }

    @Override
    public void remove(final dev.turboism.sdk.cubism.id.ParameterId id) {
        host.guardedVoid(generation, () -> delegate.remove(id));
    }

    @Override
    public java.util.Optional<Parameter> findById(final dev.turboism.sdk.cubism.id.ParameterId id) {
        return host.guarded(
                generation,
                () -> delegate.findById(Objects.requireNonNull(id, "id")).map(value ->
                        (Parameter) new SessionParameter(host, generation, modelGeneration, modelId, value)));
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
        return filter(parameter ->
                parameter.id().value().toLowerCase(java.util.Locale.ROOT).contains(query)
                        || parameter
                                .name()
                                .map(value ->
                                        value.toLowerCase(java.util.Locale.ROOT).contains(query))
                                .orElse(false));
    }

    @Override
    public List<Parameter> filter(final java.util.function.Predicate<Parameter> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return host.guarded(generation, () -> all().stream().filter(predicate).toList());
    }

    @Override
    public List<Parameter> createMany(final List<dev.turboism.sdk.cubism.model.ParameterDefinition> definitions) {
        return createMany(definitions, java.util.Optional.empty());
    }

    @Override
    public List<Parameter> createMany(
            final List<dev.turboism.sdk.cubism.model.ParameterDefinition> definitions,
            final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
        return host.guarded(
                generation,
                () -> delegate.createMany(definitions, folderId).stream()
                        .map(value ->
                                (Parameter) new SessionParameter(host, generation, modelGeneration, modelId, value))
                        .toList());
    }

    @Override
    public void removeMany(final List<dev.turboism.sdk.cubism.id.ParameterId> ids) {
        host.guardedVoid(generation, () -> delegate.removeMany(ids));
    }

    @Override
    public void applyTransientValues(final java.util.Map<dev.turboism.sdk.cubism.id.ParameterId, Float> values) {
        host.guardedVoid(generation, () -> delegate.applyTransientValues(values));
    }
}

final class SessionParameterGroups implements ParameterGroups {
    private final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final ParameterGroups delegate;

    SessionParameterGroups(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final ParameterGroups delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.modelGeneration = modelGeneration;
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<ParameterGroup> all() {
        return host.guarded(
                generation,
                () -> delegate.all().stream()
                        .map(value -> (ParameterGroup)
                                new SessionParameterGroup(host, generation, modelGeneration, modelId, value))
                        .toList());
    }

    @Override
    public ParameterGroup root() {
        return host.guarded(
                generation,
                () -> new SessionParameterGroup(host, generation, modelGeneration, modelId, delegate.root()));
    }

    @Override
    public ParameterGroup find(final dev.turboism.sdk.cubism.id.ParameterGroupId id) {
        return host.guarded(
                generation,
                () -> new SessionParameterGroup(host, generation, modelGeneration, modelId, delegate.find(id)));
    }

    @Override
    public ParameterGroup addGroup(final String name) {
        return host.guarded(
                generation,
                () -> new SessionParameterGroup(host, generation, modelGeneration, modelId, delegate.addGroup(name)));
    }

    @Override
    public void removeGroup(final dev.turboism.sdk.cubism.id.ParameterGroupId id) {
        host.guardedVoid(generation, () -> delegate.removeGroup(id));
    }

    @Override
    public void moveParameter(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final dev.turboism.sdk.cubism.id.ParameterGroupId targetGroupId) {
        host.guardedVoid(generation, () -> delegate.moveParameter(parameterId, targetGroupId));
    }

    @Override
    public void moveParameter(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final dev.turboism.sdk.cubism.id.ParameterGroupId targetGroupId,
            final int insertIndex) {
        host.guardedVoid(generation, () -> delegate.moveParameter(parameterId, targetGroupId, insertIndex));
    }
}

final class SessionParameterGroup
        implements ParameterGroup, dev.turboism.core.event.DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final ParameterGroup delegate;

    SessionParameterGroup(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final ParameterGroup delegate) {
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

    @Override
    public dev.turboism.sdk.cubism.id.ParameterGroupId id() {
        return host.guarded(generation, delegate::id);
    }

    @Override
    public ParameterGroupAppearance ui() {
        final dev.turboism.sdk.cubism.id.ParameterGroupId id = id();
        return host.appearanceParameterGroup(modelId, id, modelGeneration);
    }

    @Override
    public java.util.Optional<String> name() {
        return host.guarded(generation, delegate::name);
    }

    @Override
    public java.util.Optional<String> description() {
        return host.guarded(generation, delegate::description);
    }

    @Override
    public void setDescription(final String description) {
        host.guardedVoid(generation, () -> delegate.setDescription(description));
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> parentId() {
        return host.guarded(generation, delegate::parentId);
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterGroupId> childGroupIds() {
        return host.guarded(generation, delegate::childGroupIds);
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterId> parameterIds() {
        return host.guarded(generation, delegate::parameterIds);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterGroupChild> orderedChildren() {
        return host.guarded(generation, delegate::orderedChildren);
    }

    @Override
    public void rename(final String name) {
        host.guardedVoid(generation, () -> delegate.rename(name));
    }
}

final class SessionParameter implements Parameter {
    private final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final Parameter delegate;

    SessionParameter(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final Parameter delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.modelGeneration = modelGeneration;
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public dev.turboism.sdk.cubism.id.ParameterId id() {
        return host.guarded(generation, delegate::id);
    }

    @Override
    public ParameterAppearance ui() {
        final dev.turboism.sdk.cubism.id.ParameterId id = id();
        return host.appearanceParameter(modelId, id, modelGeneration);
    }

    @Override
    public String guid() {
        return host.guarded(generation, delegate::guid);
    }

    @Override
    public int index() {
        return host.guarded(generation, delegate::index);
    }

    @Override
    public dev.turboism.sdk.cubism.model.FloatSequence keyValues() {
        return new SessionFloatSequence(host, generation, host.guarded(generation, delegate::keyValues));
    }

    @Override
    public java.util.Optional<String> name() {
        return host.guarded(generation, delegate::name);
    }

    @Override
    public java.util.OptionalInt decimalPlaces() {
        return host.guarded(generation, delegate::decimalPlaces);
    }

    @Override
    public java.util.Optional<Float> snapEpsilon() {
        return host.guarded(generation, delegate::snapEpsilon);
    }

    @Override
    public java.util.Optional<Float> interpolationEpsilon() {
        return host.guarded(generation, delegate::interpolationEpsilon);
    }

    @Override
    public java.util.Optional<String> description() {
        return host.guarded(generation, delegate::description);
    }

    @Override
    public void setDecimalPlaces(final int decimalPlaces) {
        host.guardedVoid(generation, () -> delegate.setDecimalPlaces(decimalPlaces));
    }

    @Override
    public void setDescription(final String description) {
        host.guardedVoid(generation, () -> delegate.setDescription(description));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterType type() {
        return host.guarded(generation, delegate::type);
    }

    @Override
    public boolean isBlendShape() {
        return host.guarded(generation, delegate::isBlendShape);
    }

    @Override
    public java.util.Optional<Boolean> repeat() {
        return host.guarded(generation, delegate::repeat);
    }

    @Override
    public java.util.Optional<Boolean> combined() {
        return host.guarded(generation, delegate::combined);
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.id.ParameterId> combinedWith() {
        return host.guarded(generation, delegate::combinedWith);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        return host.guarded(generation, delegate::getParameterBindings);
    }

    @Override
    public void combineWith(final dev.turboism.sdk.cubism.id.ParameterId partnerId) {
        host.guardedVoid(generation, () -> delegate.combineWith(partnerId));
    }

    @Override
    public void uncombine() {
        host.guardedVoid(generation, delegate::uncombine);
    }

    @Override
    public float getValue() {
        return host.guarded(generation, delegate::getValue);
    }

    @Override
    public float getMinimumValue() {
        return host.guarded(generation, delegate::getMinimumValue);
    }

    @Override
    public float getMaximumValue() {
        return host.guarded(generation, delegate::getMaximumValue);
    }

    @Override
    public float getDefaultValue() {
        return host.guarded(generation, delegate::getDefaultValue);
    }

    @Override
    public void setValue(final float value) {
        host.guardedVoid(generation, () -> delegate.setValue(value));
    }

    @Override
    public void resetToDefault() {
        host.guardedVoid(generation, () -> delegate.resetToDefault());
    }

    @Override
    public void updateDefinition(final dev.turboism.sdk.cubism.model.ParameterDefinition definition) {
        host.guardedVoid(generation, () -> delegate.updateDefinition(definition));
    }

    @Override
    public void updateDefinition(
            final dev.turboism.sdk.cubism.model.ParameterDefinition definition,
            final dev.turboism.sdk.cubism.model.ParameterMetadata metadata) {
        host.guardedVoid(generation, () -> delegate.updateDefinition(definition, metadata));
    }
}
