package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/** Permission-checked {@link Parameter} view for one model generation. */
final class PermissionCheckedParameter implements Parameter {
    private final PermissionCheckedFacadeSupport facade;
    private final Parameter delegate;

    PermissionCheckedParameter(final PermissionCheckedFacadeSupport facade, final Parameter delegate) {
        this.facade = facade;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public dev.turboism.sdk.ui.appearance.model.ParameterAppearance ui() {
        facade.requireModelRead("parameter.ui");
        return delegate.ui();
    }

    @Override
    public dev.turboism.sdk.cubism.id.ParameterId id() {
        facade.requireModelRead("parameter.id");
        return delegate.id();
    }

    @Override
    public String guid() {
        facade.requireModelRead("parameter.guid");
        return delegate.guid();
    }

    @Override
    public int index() {
        facade.requireModelRead("parameter.index");
        return delegate.index();
    }

    @Override
    public dev.turboism.sdk.cubism.model.FloatSequence keyValues() {
        facade.requireModelRead("parameter.keyValues");
        return delegate.keyValues();
    }

    @Override
    public java.util.Optional<String> name() {
        facade.requireModelRead("parameter.name");
        return delegate.name();
    }

    @Override
    public OptionalInt decimalPlaces() {
        facade.requireModelRead("parameter.decimalPlaces");
        return delegate.decimalPlaces();
    }

    @Override
    public Optional<Float> snapEpsilon() {
        facade.requireModelRead("parameter.snapEpsilon");
        return delegate.snapEpsilon();
    }

    @Override
    public Optional<Float> interpolationEpsilon() {
        facade.requireModelRead("parameter.interpolationEpsilon");
        return delegate.interpolationEpsilon();
    }

    @Override
    public Optional<String> description() {
        facade.requireModelRead("parameter.description");
        return delegate.description();
    }

    @Override
    public void setDecimalPlaces(final int decimalPlaces) {
        facade.requireModelWrite("parameter.setDecimalPlaces");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_PARAMETER_DECIMAL_PLACES,
                id().value(),
                () -> delegate.setDecimalPlaces(decimalPlaces));
    }

    @Override
    public void setDescription(final String description) {
        facade.requireModelWrite("parameter.setDescription");
        Objects.requireNonNull(description, "description");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_PARAMETER_DESCRIPTION,
                id().value(),
                () -> delegate.setDescription(description));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterType type() {
        facade.requireModelRead("parameter.type");
        return delegate.type();
    }

    @Override
    public java.util.Optional<Boolean> repeat() {
        facade.requireModelRead("parameter.repeat");
        return delegate.repeat();
    }

    @Override
    public boolean isBlendShape() {
        facade.requireModelRead("parameter.isBlendShape");
        return delegate.isBlendShape();
    }

    @Override
    public java.util.Optional<Boolean> combined() {
        facade.requireModelRead("parameter.combined");
        return delegate.combined();
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.id.ParameterId> combinedWith() {
        facade.requireModelRead("parameter.combinedWith");
        return delegate.combinedWith();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        facade.requireModelRead("parameter.getParameterBindings");
        return delegate.getParameterBindings();
    }

    @Override
    public void combineWith(final dev.turboism.sdk.cubism.id.ParameterId partnerId) {
        facade.requireModelWrite("parameter.combineWith");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.COMBINE_PARAMETER, id().value(), () -> delegate.combineWith(partnerId));
    }

    @Override
    public void uncombine() {
        facade.requireModelWrite("parameter.uncombine");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UNCOMBINE_PARAMETER, id().value(), delegate::uncombine);
    }

    @Override
    public float getValue() {
        facade.requireModelRead("parameter.getValue");
        return delegate.getValue();
    }

    @Override
    public float getMinimumValue() {
        facade.requireModelRead("parameter.getMinimumValue");
        return delegate.getMinimumValue();
    }

    @Override
    public float getMaximumValue() {
        facade.requireModelRead("parameter.getMaximumValue");
        return delegate.getMaximumValue();
    }

    @Override
    public float getDefaultValue() {
        facade.requireModelRead("parameter.getDefaultValue");
        return delegate.getDefaultValue();
    }

    @Override
    public void resetToDefault() {
        facade.requireModelWrite("parameter.resetToDefault");
        facade.runSemantic(
                CubismOperation.RESET_PARAMETER_TO_DEFAULT,
                id().value(),
                delegate::getValue,
                () -> facade.parameterLifecycle().setValue(this, delegate.getDefaultValue(), delegate::setValue));
    }

    @Override
    public void setValue(final float value) {
        facade.requireModelWrite("parameter.setValue");
        facade.runSemantic(
                CubismOperation.SET_PARAMETER_VALUE,
                id().value(),
                delegate::getValue,
                () -> facade.parameterLifecycle().setValue(this, value, delegate::setValue));
    }

    @Override
    public void updateDefinition(final dev.turboism.sdk.cubism.model.ParameterDefinition definition) {
        facade.requireModelWrite("parameter.updateDefinition");
        final dev.turboism.sdk.cubism.model.ParameterDefinition requested =
                Objects.requireNonNull(definition, "definition");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                id().value(),
                () -> delegate.updateDefinition(requested));
    }

    @Override
    public void updateDefinition(
            final dev.turboism.sdk.cubism.model.ParameterDefinition definition, final ParameterMetadata metadata) {
        facade.requireModelWrite("parameter.updateDefinition");
        final dev.turboism.sdk.cubism.model.ParameterDefinition requested =
                Objects.requireNonNull(definition, "definition");
        final ParameterMetadata requestedMetadata = Objects.requireNonNull(metadata, "metadata");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                id().value(),
                () -> delegate.updateDefinition(requested, requestedMetadata));
    }
}
