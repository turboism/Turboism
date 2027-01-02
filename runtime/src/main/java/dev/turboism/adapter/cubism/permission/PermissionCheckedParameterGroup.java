package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import java.util.List;
import java.util.Objects;

/** Permission-checked {@link ParameterGroup} view for one model generation. */
final class PermissionCheckedParameterGroup implements ParameterGroup {
    private final PermissionCheckedFacadeSupport facade;
    private final ParameterGroup delegate;

    PermissionCheckedParameterGroup(final PermissionCheckedFacadeSupport facade, final ParameterGroup delegate) {
        this.facade = facade;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance ui() {
        facade.requireModelRead("parameterGroup.ui");
        return delegate.ui();
    }

    @Override
    public dev.turboism.sdk.cubism.id.ParameterGroupId id() {
        facade.requireModelRead("parameterGroup.id");
        return delegate.id();
    }

    @Override
    public java.util.Optional<String> name() {
        facade.requireModelRead("parameterGroup.name");
        return delegate.name();
    }

    @Override
    public java.util.Optional<String> description() {
        facade.requireModelRead("parameterGroup.description");
        return delegate.description();
    }

    @Override
    public void setDescription(final String description) {
        facade.requireModelWrite("parameterGroup.setDescription");
        Objects.requireNonNull(description, "description");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_PARAMETER_GROUP_DESCRIPTION,
                delegate.id().value(),
                () -> delegate.setDescription(description));
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> parentId() {
        facade.requireModelRead("parameterGroup.parentId");
        return delegate.parentId();
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterGroupId> childGroupIds() {
        facade.requireModelRead("parameterGroup.childGroupIds");
        return delegate.childGroupIds();
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterId> parameterIds() {
        facade.requireModelRead("parameterGroup.parameterIds");
        return delegate.parameterIds();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterGroupChild> orderedChildren() {
        facade.requireModelRead("parameterGroup.orderedChildren");
        return delegate.orderedChildren();
    }

    @Override
    public void rename(final String name) {
        facade.requireModelWrite("parameterGroup.rename");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.RENAME_PARAMETER_GROUP, delegate.id().value(), () -> delegate.rename(name));
    }
}
