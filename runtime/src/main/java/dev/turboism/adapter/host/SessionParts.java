package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.ui.appearance.model.PartAppearance;
import java.util.List;
import java.util.Objects;

final class SessionParts implements Parts {
    private final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final Parts delegate;

    SessionParts(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final Parts delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.modelGeneration = modelGeneration;
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<Part> all() {
        return host.guarded(
                generation,
                () -> delegate.all().stream()
                        .map(value -> (Part) new SessionPart(host, generation, modelGeneration, modelId, value))
                        .toList());
    }

    @Override
    public Part find(final PartId id) {
        return host.guarded(
                generation, () -> new SessionPart(host, generation, modelGeneration, modelId, delegate.find(id)));
    }

    @Override
    public Part add(final PartId id) {
        return host.guarded(
                generation, () -> new SessionPart(host, generation, modelGeneration, modelId, delegate.add(id)));
    }

    @Override
    public Part add(final PartId id, final PartId parentId) {
        return host.guarded(
                generation,
                () -> new SessionPart(host, generation, modelGeneration, modelId, delegate.add(id, parentId)));
    }

    @Override
    public Part copy(final PartId id) {
        return host.guarded(
                generation, () -> new SessionPart(host, generation, modelGeneration, modelId, delegate.copy(id)));
    }

    @Override
    public void remove(final PartId id) {
        host.guardedVoid(generation, () -> delegate.remove(id));
    }

    @Override
    public Part create(final String name, final Part parent, final int index) {
        return host.guarded(
                generation,
                () -> new SessionPart(
                        host,
                        generation,
                        modelGeneration,
                        modelId,
                        delegate.create(name, host.unwrapPart(generation, parent), index)));
    }

    @Override
    public List<Part> createMany(final List<String> names, final Part parent) {
        return host.guarded(
                generation,
                () -> delegate.createMany(names, host.unwrapPart(generation, parent)).stream()
                        .map(value -> (Part) new SessionPart(host, generation, modelGeneration, modelId, value))
                        .toList());
    }

    @Override
    public void remove(final Part part) {
        host.guardedVoid(generation, () -> delegate.remove(host.unwrapPart(generation, part)));
    }

    @Override
    public Part create(final String name) {
        return create(name, null, -1);
    }

    @Override
    public Part add(final String id) {
        return add(new PartId(id));
    }

    @Override
    public Part add(final String id, final PartId parentId) {
        return add(new PartId(id), parentId);
    }
}

final class SessionPart implements Part, dev.turboism.core.event.DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    final DynamicCubismModelAccess host;
    final long generation;
    final long modelGeneration;
    final ModelId modelId;
    final Part delegate;

    SessionPart(
            final DynamicCubismModelAccess host,
            final long generation,
            final long modelGeneration,
            final ModelId modelId,
            final Part delegate) {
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
    public PartId id() {
        return host.guarded(generation, delegate::id);
    }

    @Override
    public String guid() {
        return host.guarded(generation, delegate::guid);
    }

    @Override
    public dev.turboism.sdk.cubism.model.MorphTargets morphTargets() {
        return host.guarded(generation, delegate::morphTargets);
    }

    @Override
    public PartAppearance ui() {
        final PartId id = id();
        return host.appearancePart(modelId, id, modelGeneration);
    }

    @Override
    public int index() {
        return host.guarded(generation, delegate::index);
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
    public dev.turboism.sdk.cubism.model.AlphaComposition alphaComposition() {
        return host.guarded(generation, delegate::alphaComposition);
    }

    @Override
    public List<ArtMeshId> maskIds() {
        return host.guarded(generation, delegate::maskIds);
    }

    @Override
    public void setId(final dev.turboism.sdk.cubism.model.PartId id) {
        host.guardedVoid(generation, () -> delegate.setId(id));
    }

    @Override
    public void setMaskIds(final List<ArtMeshId> maskIds) {
        host.guardedVoid(generation, () -> delegate.setMaskIds(maskIds));
    }

    @Override
    public void setAlphaComposition(final dev.turboism.sdk.cubism.model.AlphaComposition composition) {
        host.guardedVoid(generation, () -> delegate.setAlphaComposition(composition));
    }

    @Override
    public void setParent(final Part parent, final int index) {
        host.guardedVoid(generation, () -> delegate.setParent(host.unwrapPart(generation, parent), index));
    }

    @Override
    public java.util.Optional<String> shortName() {
        return host.guarded(generation, delegate::shortName);
    }

    @Override
    public void setShortName(final java.util.Optional<String> value) {
        host.guardedVoid(generation, () -> delegate.setShortName(value));
    }

    @Override
    public java.util.Optional<PartId> parentId() {
        return host.guarded(generation, delegate::parentId);
    }

    @Override
    public List<PartId> childIds() {
        return host.guarded(generation, delegate::childIds);
    }

    @Override
    public List<String> paletteChildIds() {
        return host.guarded(generation, delegate::paletteChildIds);
    }

    @Override
    public boolean visible() {
        return host.guarded(generation, delegate::visible);
    }

    @Override
    public void setVisible(final boolean value) {
        host.guardedVoid(generation, () -> delegate.setVisible(value));
    }

    @Override
    public boolean visibleInHierarchy() {
        return host.guarded(generation, delegate::visibleInHierarchy);
    }

    @Override
    public boolean locked() {
        return host.guarded(generation, delegate::locked);
    }

    @Override
    public void setLocked(final boolean value) {
        host.guardedVoid(generation, () -> delegate.setLocked(value));
    }

    @Override
    public boolean lockedInHierarchy() {
        return host.guarded(generation, delegate::lockedInHierarchy);
    }

    @Override
    public java.util.Optional<Color> editColor() {
        return host.guarded(generation, delegate::editColor);
    }

    @Override
    public void setEditColor(final java.util.Optional<Color> value) {
        host.guardedVoid(generation, () -> delegate.setEditColor(value));
    }

    @Override
    public boolean sketch() {
        return host.guarded(generation, delegate::sketch);
    }

    @Override
    public void setSketch(final boolean value) {
        host.guardedVoid(generation, () -> delegate.setSketch(value));
    }

    @Override
    public int defaultOrder() {
        return host.guarded(generation, delegate::defaultOrder);
    }

    @Override
    public void setDefaultOrder(final int value) {
        host.guardedVoid(generation, () -> delegate.setDefaultOrder(value));
    }

    @Override
    public float getOpacity() {
        return host.guarded(generation, delegate::getOpacity);
    }

    @Override
    public int parentIndex() {
        return host.guarded(generation, delegate::parentIndex);
    }

    @Override
    public void setOpacity(final float opacity) {
        host.guardedVoid(generation, () -> delegate.setOpacity(opacity));
    }

    @Override
    public boolean useOffscreen() {
        return host.guarded(generation, delegate::useOffscreen);
    }

    @Override
    public void setUseOffscreen(final boolean value) {
        host.guardedVoid(generation, () -> delegate.setUseOffscreen(value));
    }

    @Override
    public boolean invertClippingMask() {
        return host.guarded(generation, delegate::invertClippingMask);
    }

    @Override
    public void setInvertClippingMask(final boolean value) {
        host.guardedVoid(generation, () -> delegate.setInvertClippingMask(value));
    }

    @Override
    public boolean enableDrawOrderGroup() {
        return host.guarded(generation, delegate::enableDrawOrderGroup);
    }

    @Override
    public void setEnableDrawOrderGroup(final boolean value) {
        host.guardedVoid(generation, () -> delegate.setEnableDrawOrderGroup(value));
    }

    @Override
    public Color multiplyColor() {
        return host.guarded(generation, delegate::multiplyColor);
    }

    @Override
    public void setMultiplyColor(final Color color) {
        host.guardedVoid(generation, () -> delegate.setMultiplyColor(color));
    }

    @Override
    public Color screenColor() {
        return host.guarded(generation, delegate::screenColor);
    }

    @Override
    public void setScreenColor(final Color color) {
        host.guardedVoid(generation, () -> delegate.setScreenColor(color));
    }

    @Override
    public dev.turboism.sdk.cubism.model.BlendMode blendMode() {
        return host.guarded(generation, delegate::blendMode);
    }

    @Override
    public dev.turboism.sdk.cubism.model.ColorComposition colorComposition() {
        return host.guarded(generation, delegate::colorComposition);
    }

    @Override
    public void setColorComposition(final dev.turboism.sdk.cubism.model.ColorComposition composition) {
        host.guardedVoid(generation, () -> delegate.setColorComposition(composition));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        return host.guarded(generation, delegate::getParameterBindings);
    }

    @Override
    public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return host.guarded(generation, delegate::ordinaryKeyformWriteSupport);
    }

    @Override
    public dev.turboism.sdk.cubism.model.PartAuthoringSnapshot authoringSnapshot() {
        return host.guarded(generation, delegate::authoringSnapshot);
    }

    @Override
    public dev.turboism.sdk.cubism.model.PartKeyform ordinaryKeyform(
            final List<dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Coordinate> coordinates) {
        final dev.turboism.sdk.cubism.model.PartKeyform target =
                host.guarded(generation, () -> delegate.ordinaryKeyform(coordinates));
        return new dev.turboism.sdk.cubism.model.PartKeyform() {
            @Override
            public List<dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Coordinate> coordinates() {
                return host.guarded(generation, target::coordinates);
            }

            @Override
            public dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Form snapshot() {
                return host.guarded(generation, target::snapshot);
            }

            @Override
            public boolean defaultKeyform() {
                return host.guarded(generation, target::defaultKeyform);
            }

            @Override
            public void setOpacity(final float opacity) {
                host.guardedVoid(generation, () -> target.setOpacity(opacity));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                host.guardedVoid(generation, () -> target.setDrawOrder(drawOrder));
            }

            @Override
            public void setMultiplyColor(final Color color) {
                host.guardedVoid(generation, () -> target.setMultiplyColor(color));
            }

            @Override
            public void setScreenColor(final Color color) {
                host.guardedVoid(generation, () -> target.setScreenColor(color));
            }
        };
    }

    @Override
    public void setOrdinaryKeyformValues(
            final dev.turboism.sdk.cubism.model.PartAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.PartKeyformValues> edits) {
        final var input = List.copyOf(edits);
        host.guardedVoid(generation, () -> delegate.setOrdinaryKeyformValues(expected, input));
    }
}
