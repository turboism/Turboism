package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import java.util.List;
import java.util.Objects;

/** Permission-checked {@link dev.turboism.sdk.cubism.model.Glue} view for one model generation. */
final class PermissionCheckedGlue implements dev.turboism.sdk.cubism.model.Glue {
    private final PermissionCheckedFacadeSupport facade;
    final dev.turboism.sdk.cubism.model.Glue delegate;

    PermissionCheckedGlue(
            final PermissionCheckedFacadeSupport facade, final dev.turboism.sdk.cubism.model.Glue delegate) {
        this.facade = facade;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public dev.turboism.sdk.cubism.model.GlueId id() {
        facade.requireModelRead("glue.id");
        return delegate.id();
    }

    @Override
    public int index() {
        facade.requireModelRead("glue.index");
        return delegate.index();
    }

    @Override
    public int drawableA() {
        facade.requireModelRead("glue.drawableA");
        return delegate.drawableA();
    }

    @Override
    public int drawableB() {
        facade.requireModelRead("glue.drawableB");
        return delegate.drawableB();
    }

    @Override
    public dev.turboism.sdk.cubism.model.IntSequence parameters() {
        facade.requireModelRead("glue.parameters");
        return delegate.parameters();
    }

    @Override
    public dev.turboism.sdk.cubism.id.ArtMeshId drawableAId() {
        facade.requireModelRead("glue.drawableAId");
        return delegate.drawableAId();
    }

    @Override
    public dev.turboism.sdk.cubism.id.ArtMeshId drawableBId() {
        facade.requireModelRead("glue.drawableBId");
        return delegate.drawableBId();
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterId> parameterIds() {
        facade.requireModelRead("glue.parameterIds");
        return delegate.parameterIds();
    }

    @Override
    public String name() {
        facade.requireModelRead("glue.name");
        return delegate.name();
    }

    @Override
    public float intensity() {
        facade.requireModelRead("glue.intensity");
        return delegate.intensity();
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("glue.setName");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_GLUE_PROPERTIES, delegate.id().value(), () -> delegate.setName(name));
    }

    @Override
    public void setId(final dev.turboism.sdk.cubism.model.GlueId id) {
        facade.requireModelWrite("glue.setId");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_GLUE_PROPERTIES, delegate.id().value(), () -> delegate.setId(id));
    }

    @Override
    public void setIntensity(final float intensity) {
        facade.requireModelWrite("glue.setIntensity");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_GLUE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setIntensity(intensity));
    }

    @Override
    public void setDrawableA(final dev.turboism.sdk.cubism.id.ArtMeshId id) {
        facade.requireModelWrite("glue.setDrawableA");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_GLUE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setDrawableA(id));
    }

    @Override
    public void setDrawableB(final dev.turboism.sdk.cubism.id.ArtMeshId id) {
        facade.requireModelWrite("glue.setDrawableB");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_GLUE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setDrawableB(id));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.GlueVertexBinding> vertexBindings() {
        facade.requireModelRead("glue.vertexBindings");
        return delegate.vertexBindings();
    }

    @Override
    public void setVertexBindings(final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> bindings) {
        facade.requireModelWrite("glue.setVertexBindings");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_GLUE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setVertexBindings(bindings));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        facade.requireModelRead("glue.getParameterBindings");
        return delegate.getParameterBindings();
    }

    @Override
    public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        facade.requireModelRead("glue.ordinaryKeyformWriteSupport");
        return delegate.ordinaryKeyformWriteSupport();
    }

    @Override
    public dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot authoringSnapshot() {
        facade.requireModelRead("glue.authoringSnapshot");
        return delegate.authoringSnapshot();
    }

    @Override
    public dev.turboism.sdk.cubism.model.GlueKeyform ordinaryKeyform(
            final List<dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("glue.ordinaryKeyform");
        final var target = delegate.ordinaryKeyform(coordinates);
        return new dev.turboism.sdk.cubism.model.GlueKeyform() {
            @Override
            public List<dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("glue.ordinaryKeyform.coordinates");
                return target.coordinates();
            }

            @Override
            public dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("glue.ordinaryKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                facade.requireModelRead("glue.ordinaryKeyform.defaultKeyform");
                return target.defaultKeyform();
            }

            @Override
            public void setIntensity(final float intensity) {
                facade.requireModelWrite("glue.ordinaryKeyform.setIntensity");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.UPDATE_GLUE_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setIntensity(intensity));
            }
        };
    }

    @Override
    public void setOrdinaryKeyformValues(
            final dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.GlueKeyformValues> edits) {
        facade.requireModelWrite("glue.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_GLUE_PROPERTIES,
                delegate.id().value(),
                delegate::authoringSnapshot,
                () -> delegate.setOrdinaryKeyformValues(expected, input));
    }
}
