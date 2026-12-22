package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.ui.appearance.model.DeformerAppearance;
import java.util.List;
import java.util.Objects;

final class SessionDeformers implements Deformers {
    private final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final Deformers delegate;

    SessionDeformers(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final Deformers delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.modelGeneration = modelGeneration;
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<Deformer> all() {
        return host.guarded(
                generation, () -> delegate.all().stream().map(this::wrap).toList());
    }

    @Override
    public Deformer find(final DeformerId id) {
        return host.guarded(generation, () -> wrap(delegate.find(id)));
    }

    private Deformer wrap(final Deformer value) {
        if (value instanceof WarpDeformer warp)
            return new SessionWarpDeformer(host, generation, modelGeneration, modelId, warp);
        if (value instanceof RotationDeformer rotation)
            return new SessionRotationDeformer(host, generation, modelGeneration, modelId, rotation);
        return new SessionDeformer(host, generation, modelGeneration, modelId, value);
    }

    @Override
    public WarpDeformer createWarp(
            final String name, final Part parent, final int index, final int rows, final int columns) {
        return host.guarded(
                generation,
                () -> new SessionWarpDeformer(
                        host,
                        generation,
                        delegate.createWarp(name, host.unwrapPart(generation, parent), index, rows, columns)));
    }

    @Override
    public WarpDeformer createWarp(
            final String name,
            final Part parent,
            final int index,
            final java.util.Optional<DeformerId> target,
            final WarpGrid grid) {
        return host.guarded(
                generation,
                () -> new SessionWarpDeformer(
                        host,
                        generation,
                        delegate.createWarp(name, host.unwrapPart(generation, parent), index, target, grid)));
    }

    @Override
    public RotationDeformer createRotation(final String name, final Part parent, final int index) {
        return host.guarded(
                generation,
                () -> new SessionRotationDeformer(
                        host, generation, delegate.createRotation(name, host.unwrapPart(generation, parent), index)));
    }

    @Override
    public void remove(final Deformer deformer) {
        host.guardedVoid(generation, () -> delegate.remove(host.unwrapDeformer(generation, deformer)));
    }

    @Override
    public void applyToChildren(final Deformer deformer) {
        host.guardedVoid(generation, () -> delegate.applyToChildren(host.unwrapDeformer(generation, deformer)));
    }
}

final class SessionDeformer implements Deformer {
    final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final Deformer delegate;

    SessionDeformer(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final Deformer delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.modelGeneration = modelGeneration;
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return host.guarded(generation, delegate::ordinaryKeyformWriteSupport);
    }

    @Override
    public DeformerId id() {
        return host.guarded(generation, delegate::id);
    }

    @Override
    public DeformerAppearance ui() {
        final DeformerId id = id();
        return host.appearanceDeformer(modelId, id, modelGeneration);
    }

    @Override
    public int index() {
        return host.guarded(generation, delegate::index);
    }

    @Override
    public java.util.Optional<PartId> parentPartId() {
        return host.guarded(generation, delegate::parentPartId);
    }

    @Override
    public java.util.Optional<DeformerId> parentDeformerId() {
        return host.guarded(generation, delegate::parentDeformerId);
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterId> parameterIds() {
        return host.guarded(generation, delegate::parameterIds);
    }

    @Override
    public String name() {
        return host.guarded(generation, delegate::name);
    }

    @Override
    public void setName(final String name) {
        host.guardedVoid(generation, () -> delegate.setName(name));
    }

    @Override
    public void setParent(final Part parent, final int index) {
        host.guardedVoid(generation, () -> delegate.setParent(host.unwrapPart(generation, parent), index));
    }

    @Override
    public void setParent(final Deformer parent, final int index) {
        host.guardedVoid(generation, () -> delegate.setParent(host.unwrapDeformer(generation, parent), index));
    }

    @Override
    public boolean visible() {
        return host.guarded(generation, delegate::visible);
    }

    @Override
    public void setVisible(final boolean visible) {
        host.guardedVoid(generation, () -> delegate.setVisible(visible));
    }

    @Override
    public boolean locked() {
        return host.guarded(generation, delegate::locked);
    }

    @Override
    public void setLocked(final boolean locked) {
        host.guardedVoid(generation, () -> delegate.setLocked(locked));
    }

    @Override
    public boolean visibleInHierarchy() {
        return host.guarded(generation, delegate::visibleInHierarchy);
    }

    @Override
    public boolean lockedInHierarchy() {
        return host.guarded(generation, delegate::lockedInHierarchy);
    }

    @Override
    public float getOpacity() {
        return host.guarded(generation, delegate::getOpacity);
    }

    @Override
    public void setOpacity(final float opacity) {
        host.guardedVoid(generation, () -> delegate.setOpacity(opacity));
    }

    @Override
    public Color multiplyColor() {
        return host.guarded(generation, delegate::multiplyColor);
    }

    @Override
    public Color screenColor() {
        return host.guarded(generation, delegate::screenColor);
    }

    @Override
    public int parentPartIndex() {
        return host.guarded(generation, delegate::parentPartIndex);
    }

    @Override
    public void setId(final DeformerId id) {
        host.guardedVoid(generation, () -> delegate.setId(id));
    }

    @Override
    public void setMultiplyColor(final Color color) {
        host.guardedVoid(generation, () -> delegate.setMultiplyColor(color));
    }

    @Override
    public void setScreenColor(final Color color) {
        host.guardedVoid(generation, () -> delegate.setScreenColor(color));
    }

    @Override
    public void setTargetDeformer(final java.util.Optional<DeformerId> targetDeformer) {
        host.guardedVoid(generation, () -> delegate.setTargetDeformer(targetDeformer));
    }

    @Override
    public int parentDeformerIndex() {
        return host.guarded(generation, delegate::parentDeformerIndex);
    }

    @Override
    public dev.turboism.sdk.cubism.model.IntSequence parameters() {
        return new SessionIntSequence(host, generation, host.guarded(generation, delegate::parameters));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        return host.guarded(generation, delegate::getParameterBindings);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getNormalParameterBindings() {
        return host.guarded(generation, delegate::getNormalParameterBindings);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getCombinedParameterBindings() {
        return host.guarded(generation, delegate::getCombinedParameterBindings);
    }
}

final class SessionWarpDeformers implements WarpDeformers {
    private final DynamicCubismModelAccess host;
    private final long generation;
    private final WarpDeformers delegate;

    SessionWarpDeformers(final DynamicCubismModelAccess host, final long generation, final WarpDeformers delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<WarpDeformer> all() {
        return host.guarded(
                generation,
                () -> delegate.all().stream()
                        .map(value -> (WarpDeformer) new SessionWarpDeformer(host, generation, value))
                        .toList());
    }

    @Override
    public WarpDeformer find(final DeformerId id) {
        return host.guarded(generation, () -> new SessionWarpDeformer(host, generation, delegate.find(id)));
    }
}

final class SessionWarpDeformer implements WarpDeformer {
    final DynamicCubismModelAccess host;
    final long generation;
    final WarpDeformer delegate;
    private final long modelGeneration;
    private final ModelId modelId;

    SessionWarpDeformer(final DynamicCubismModelAccess host, final long generation, final WarpDeformer delegate) {
        this(host, generation, 0, null, delegate);
    }

    SessionWarpDeformer(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final WarpDeformer delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.modelGeneration = modelGeneration;
        this.modelId = modelId;
    }

    @Override
    public DeformerAppearance ui() {
        if (modelId == null) return DeformerAppearance.unavailable();
        return host.appearanceDeformer(modelId, id(), modelGeneration);
    }

    @Override
    public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return host.guarded(generation, delegate::ordinaryKeyformWriteSupport);
    }

    @Override
    public DeformerId id() {
        return host.guarded(generation, delegate::id);
    }

    @Override
    public int index() {
        return host.guarded(generation, delegate::index);
    }

    @Override
    public java.util.Optional<PartId> parentPartId() {
        return host.guarded(generation, delegate::parentPartId);
    }

    @Override
    public java.util.Optional<DeformerId> parentDeformerId() {
        return host.guarded(generation, delegate::parentDeformerId);
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterId> parameterIds() {
        return host.guarded(generation, delegate::parameterIds);
    }

    @Override
    public String name() {
        return host.guarded(generation, delegate::name);
    }

    @Override
    public void setName(final String name) {
        host.guardedVoid(generation, () -> delegate.setName(name));
    }

    @Override
    public void setParent(final Part parent, final int index) {
        host.guardedVoid(generation, () -> delegate.setParent(host.unwrapPart(generation, parent), index));
    }

    @Override
    public void setParent(final Deformer parent, final int index) {
        host.guardedVoid(generation, () -> delegate.setParent(host.unwrapDeformer(generation, parent), index));
    }

    @Override
    public boolean visible() {
        return host.guarded(generation, delegate::visible);
    }

    @Override
    public void setVisible(final boolean visible) {
        host.guardedVoid(generation, () -> delegate.setVisible(visible));
    }

    @Override
    public boolean locked() {
        return host.guarded(generation, delegate::locked);
    }

    @Override
    public void setLocked(final boolean locked) {
        host.guardedVoid(generation, () -> delegate.setLocked(locked));
    }

    @Override
    public boolean visibleInHierarchy() {
        return host.guarded(generation, delegate::visibleInHierarchy);
    }

    @Override
    public boolean lockedInHierarchy() {
        return host.guarded(generation, delegate::lockedInHierarchy);
    }

    @Override
    public float getOpacity() {
        return host.guarded(generation, delegate::getOpacity);
    }

    @Override
    public void setOpacity(final float opacity) {
        host.guardedVoid(generation, () -> delegate.setOpacity(opacity));
    }

    @Override
    public Color multiplyColor() {
        return host.guarded(generation, delegate::multiplyColor);
    }

    @Override
    public Color screenColor() {
        return host.guarded(generation, delegate::screenColor);
    }

    @Override
    public int parentPartIndex() {
        return host.guarded(generation, delegate::parentPartIndex);
    }

    @Override
    public void setId(final DeformerId id) {
        host.guardedVoid(generation, () -> delegate.setId(id));
    }

    @Override
    public void setMultiplyColor(final Color color) {
        host.guardedVoid(generation, () -> delegate.setMultiplyColor(color));
    }

    @Override
    public void setScreenColor(final Color color) {
        host.guardedVoid(generation, () -> delegate.setScreenColor(color));
    }

    @Override
    public void setTargetDeformer(final java.util.Optional<DeformerId> targetDeformer) {
        host.guardedVoid(generation, () -> delegate.setTargetDeformer(targetDeformer));
    }

    @Override
    public int parentDeformerIndex() {
        return host.guarded(generation, delegate::parentDeformerIndex);
    }

    @Override
    public dev.turboism.sdk.cubism.model.IntSequence parameters() {
        return new SessionIntSequence(host, generation, host.guarded(generation, delegate::parameters));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        return host.guarded(generation, delegate::getParameterBindings);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getNormalParameterBindings() {
        return host.guarded(generation, delegate::getNormalParameterBindings);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getCombinedParameterBindings() {
        return host.guarded(generation, delegate::getCombinedParameterBindings);
    }

    @Override
    public java.util.Optional<BezierGrid> bezierGrid(int level) {
        return host.guarded(generation, () -> delegate.bezierGrid(level));
    }

    @Override
    public BezierEditType globalBezierEditType() {
        return host.guarded(generation, delegate::globalBezierEditType);
    }

    @Override
    public void setGlobalBezierEditType(BezierEditType type) {
        host.guardedVoid(generation, () -> delegate.setGlobalBezierEditType(type));
    }

    @Override
    public void replaceBezierGrid(BezierGrid grid) {
        host.guardedVoid(generation, () -> delegate.replaceBezierGrid(grid));
    }

    @Override
    public WarpGrid grid() {
        return host.guarded(generation, delegate::grid);
    }

    @Override
    public void replaceGrid(final WarpGrid grid) {
        host.guardedVoid(generation, () -> delegate.replaceGrid(grid));
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpMorphSnapshot morphSnapshot() {
        return host.guarded(generation, delegate::morphSnapshot);
    }

    @Override
    public void createOpacityMorphKeyform(dev.turboism.sdk.cubism.id.ParameterId parameter, float key, float opacity) {
        host.guardedVoid(generation, () -> delegate.createOpacityMorphKeyform(parameter, key, opacity));
    }

    @Override
    public void createMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameter,
            float key,
            List<dev.turboism.sdk.cubism.model.Point2> controls) {
        final var input = List.copyOf(controls);
        host.guardedVoid(generation, () -> delegate.createMorphKeyform(parameter, key, input));
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot authoringSnapshot() {
        return host.guarded(generation, delegate::authoringSnapshot);
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot evaluationSnapshot() {
        return host.guarded(generation, delegate::evaluationSnapshot);
    }

    @Override
    public void setCurrentKeyformCanvasPositions(
            final dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.Point2> canvasControlPoints) {
        final var input = List.copyOf(canvasControlPoints);
        host.guardedVoid(generation, () -> delegate.setCurrentKeyformCanvasPositions(expected, input));
    }

    @Override
    public void setOrdinaryKeyformPositions(
            dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot expected,
            List<dev.turboism.sdk.cubism.model.WarpKeyformPositions> edits) {
        host.guardedVoid(generation, () -> delegate.setOrdinaryKeyformPositions(expected, edits));
    }

    @Override
    public void setOrdinaryKeyformValues(
            dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot expected,
            List<dev.turboism.sdk.cubism.model.WarpKeyformValues> edits) {
        final var input = List.copyOf(edits);
        host.guardedVoid(generation, () -> delegate.setOrdinaryKeyformValues(expected, input));
    }
}

final class SessionRotationDeformers implements RotationDeformers {
    private final DynamicCubismModelAccess host;
    private final long generation;
    private final RotationDeformers delegate;

    SessionRotationDeformers(
            final DynamicCubismModelAccess host, final long generation, final RotationDeformers delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<RotationDeformer> all() {
        return host.guarded(
                generation,
                () -> delegate.all().stream()
                        .map(value -> (RotationDeformer) new SessionRotationDeformer(host, generation, value))
                        .toList());
    }

    @Override
    public RotationDeformer find(final DeformerId id) {
        return host.guarded(generation, () -> new SessionRotationDeformer(host, generation, delegate.find(id)));
    }
}

final class SessionRotationDeformer implements RotationDeformer {
    final DynamicCubismModelAccess host;
    final long generation;
    final RotationDeformer delegate;
    private final long modelGeneration;
    private final ModelId modelId;

    SessionRotationDeformer(
            final DynamicCubismModelAccess host, final long generation, final RotationDeformer delegate) {
        this(host, generation, 0, null, delegate);
    }

    SessionRotationDeformer(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final RotationDeformer delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.modelGeneration = modelGeneration;
        this.modelId = modelId;
    }

    @Override
    public DeformerAppearance ui() {
        if (modelId == null) return DeformerAppearance.unavailable();
        return host.appearanceDeformer(modelId, id(), modelGeneration);
    }

    @Override
    public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return host.guarded(generation, delegate::ordinaryKeyformWriteSupport);
    }

    @Override
    public DeformerId id() {
        return host.guarded(generation, delegate::id);
    }

    @Override
    public int index() {
        return host.guarded(generation, delegate::index);
    }

    @Override
    public java.util.Optional<PartId> parentPartId() {
        return host.guarded(generation, delegate::parentPartId);
    }

    @Override
    public java.util.Optional<DeformerId> parentDeformerId() {
        return host.guarded(generation, delegate::parentDeformerId);
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterId> parameterIds() {
        return host.guarded(generation, delegate::parameterIds);
    }

    @Override
    public String name() {
        return host.guarded(generation, delegate::name);
    }

    @Override
    public void setName(final String name) {
        host.guardedVoid(generation, () -> delegate.setName(name));
    }

    @Override
    public void setParent(final Part parent, final int index) {
        host.guardedVoid(generation, () -> delegate.setParent(host.unwrapPart(generation, parent), index));
    }

    @Override
    public void setParent(final Deformer parent, final int index) {
        host.guardedVoid(generation, () -> delegate.setParent(host.unwrapDeformer(generation, parent), index));
    }

    @Override
    public boolean visible() {
        return host.guarded(generation, delegate::visible);
    }

    @Override
    public void setVisible(final boolean visible) {
        host.guardedVoid(generation, () -> delegate.setVisible(visible));
    }

    @Override
    public boolean locked() {
        return host.guarded(generation, delegate::locked);
    }

    @Override
    public void setLocked(final boolean locked) {
        host.guardedVoid(generation, () -> delegate.setLocked(locked));
    }

    @Override
    public boolean visibleInHierarchy() {
        return host.guarded(generation, delegate::visibleInHierarchy);
    }

    @Override
    public boolean lockedInHierarchy() {
        return host.guarded(generation, delegate::lockedInHierarchy);
    }

    @Override
    public float getOpacity() {
        return host.guarded(generation, delegate::getOpacity);
    }

    @Override
    public void setOpacity(final float opacity) {
        host.guardedVoid(generation, () -> delegate.setOpacity(opacity));
    }

    @Override
    public Color multiplyColor() {
        return host.guarded(generation, delegate::multiplyColor);
    }

    @Override
    public Color screenColor() {
        return host.guarded(generation, delegate::screenColor);
    }

    @Override
    public int parentPartIndex() {
        return host.guarded(generation, delegate::parentPartIndex);
    }

    @Override
    public void setId(final DeformerId id) {
        host.guardedVoid(generation, () -> delegate.setId(id));
    }

    @Override
    public void setMultiplyColor(final Color color) {
        host.guardedVoid(generation, () -> delegate.setMultiplyColor(color));
    }

    @Override
    public void setScreenColor(final Color color) {
        host.guardedVoid(generation, () -> delegate.setScreenColor(color));
    }

    @Override
    public void setTargetDeformer(final java.util.Optional<DeformerId> targetDeformer) {
        host.guardedVoid(generation, () -> delegate.setTargetDeformer(targetDeformer));
    }

    @Override
    public int parentDeformerIndex() {
        return host.guarded(generation, delegate::parentDeformerIndex);
    }

    @Override
    public dev.turboism.sdk.cubism.model.IntSequence parameters() {
        return new SessionIntSequence(host, generation, host.guarded(generation, delegate::parameters));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        return host.guarded(generation, delegate::getParameterBindings);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getNormalParameterBindings() {
        return host.guarded(generation, delegate::getNormalParameterBindings);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getCombinedParameterBindings() {
        return host.guarded(generation, delegate::getCombinedParameterBindings);
    }

    @Override
    public float baseAngle() {
        return host.guarded(generation, delegate::baseAngle);
    }

    @Override
    public void setBaseAngle(final float angle) {
        host.guardedVoid(generation, () -> delegate.setBaseAngle(angle));
    }

    @Override
    public RotationDeformerForm form() {
        return host.guarded(generation, delegate::form);
    }

    @Override
    public void replaceForm(final RotationDeformerForm form) {
        host.guardedVoid(generation, () -> delegate.replaceForm(form));
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot authoringSnapshot() {
        return host.guarded(generation, delegate::authoringSnapshot);
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationEvaluationSnapshot evaluationSnapshot() {
        return host.guarded(generation, delegate::evaluationSnapshot);
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationMorphSnapshot morphSnapshot() {
        return host.guarded(generation, delegate::morphSnapshot);
    }

    @Override
    public void createOpacityMorphKeyform(
            final dev.turboism.sdk.cubism.id.ParameterId parameter, final float key, final float opacity) {
        host.guardedVoid(generation, () -> delegate.createOpacityMorphKeyform(parameter, key, opacity));
    }

    @Override
    public void createMorphKeyform(
            final dev.turboism.sdk.cubism.id.ParameterId parameter,
            final float key,
            final RotationDeformerForm absoluteForm) {
        host.guardedVoid(generation, () -> delegate.createMorphKeyform(parameter, key, absoluteForm));
    }

    @Override
    public void setOrdinaryKeyformForms(
            dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot expected,
            List<dev.turboism.sdk.cubism.model.RotationKeyformForm> edits) {
        host.guardedVoid(generation, () -> delegate.setOrdinaryKeyformForms(expected, List.copyOf(edits)));
    }

    @Override
    public void setOrdinaryKeyformValues(
            dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot expected,
            List<dev.turboism.sdk.cubism.model.RotationKeyformValues> edits) {
        final var input = List.copyOf(edits);
        host.guardedVoid(generation, () -> delegate.setOrdinaryKeyformValues(expected, input));
    }
}
