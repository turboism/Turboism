package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.AliasKeyform;
import dev.turboism.sdk.cubism.model.AliasKeyformValues;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class SessionAliases implements Aliases {
    private final DynamicCubismModelAccess host;
    private final long generation;
    private final Aliases delegate;

    SessionAliases(final DynamicCubismModelAccess host, final long generation, final Aliases delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<Alias> all() {
        return host.guarded(
                generation,
                () -> delegate.all().stream()
                        .map(value -> (Alias) new SessionAlias(host, generation, value))
                        .toList());
    }

    @Override
    public Alias find(final AliasId id) {
        return host.guarded(generation, () -> new SessionAlias(host, generation, delegate.find(id)));
    }

    @Override
    public Alias create(
            final String name, final Optional<PartId> parentPartId, final ModelObjectReference referenceObject) {
        return host.guarded(
                generation,
                () -> new SessionAlias(host, generation, delegate.create(name, parentPartId, referenceObject)));
    }

    @Override
    public void remove(final Alias alias) {
        host.guardedVoid(generation, () -> delegate.remove(host.unwrapAlias(generation, alias)));
    }

    @Override
    public void remove(final AliasId id) {
        host.guardedVoid(generation, () -> delegate.remove(id));
    }

    @Override
    public Optional<String> providerVersion() {
        return host.guarded(generation, delegate::providerVersion);
    }
}

final class SessionAlias
        implements Alias, dev.turboism.core.event.DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final DynamicCubismModelAccess host;
    final long generation;
    final Alias delegate;

    SessionAlias(final DynamicCubismModelAccess host, final long generation, final Alias delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public AliasId id() {
        return host.guarded(generation, delegate::id);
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
    public String name() {
        return host.guarded(generation, delegate::name);
    }

    @Override
    public void setName(final String name) {
        host.guardedVoid(generation, () -> delegate.setName(name));
    }

    @Override
    public void setId(final AliasId id) {
        host.guardedVoid(generation, () -> delegate.setId(id));
    }

    @Override
    public Optional<PartId> parentPartId() {
        return host.guarded(generation, delegate::parentPartId);
    }

    @Override
    public void setParent(final Part parent, final int index) {
        host.guardedVoid(generation, () -> delegate.setParent(host.unwrapPart(generation, parent), index));
    }

    @Override
    public Optional<String> referenceObjectGuid() {
        return host.guarded(generation, delegate::referenceObjectGuid);
    }

    @Override
    public Optional<ModelObjectReference> referenceObject() {
        return host.guarded(generation, delegate::referenceObject);
    }

    @Override
    public void setReferenceObject(final ModelObjectReference target) {
        host.guardedVoid(generation, () -> delegate.setReferenceObject(target));
    }

    @Override
    public boolean circulated() {
        return host.guarded(generation, delegate::circulated);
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
    public int drawOrder() {
        return host.guarded(generation, delegate::drawOrder);
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        host.guardedVoid(generation, () -> delegate.setDrawOrder(drawOrder));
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
    public List<ArtMeshId> maskIds() {
        return host.guarded(generation, delegate::maskIds);
    }

    @Override
    public void setMaskIds(final List<ArtMeshId> ids) {
        host.guardedVoid(generation, () -> delegate.setMaskIds(ids));
    }

    @Override
    public BlendMode blendMode() {
        return host.guarded(generation, delegate::blendMode);
    }

    @Override
    public ColorComposition colorComposition() {
        return host.guarded(generation, delegate::colorComposition);
    }

    @Override
    public void setColorComposition(final ColorComposition composition) {
        host.guardedVoid(generation, () -> delegate.setColorComposition(composition));
    }

    @Override
    public AlphaComposition alphaComposition() {
        return host.guarded(generation, delegate::alphaComposition);
    }

    @Override
    public void setAlphaComposition(final AlphaComposition composition) {
        host.guardedVoid(generation, () -> delegate.setAlphaComposition(composition));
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
    public List<ParameterBinding> getParameterBindings() {
        return host.guarded(generation, delegate::getParameterBindings);
    }

    @Override
    public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return host.guarded(generation, delegate::ordinaryKeyformWriteSupport);
    }

    @Override
    public AliasAuthoringSnapshot authoringSnapshot() {
        return host.guarded(generation, delegate::authoringSnapshot);
    }

    @Override
    public AliasKeyform ordinaryKeyform(final List<AliasAuthoringSnapshot.Coordinate> coordinates) {
        final AliasKeyform target = host.guarded(generation, () -> delegate.ordinaryKeyform(coordinates));
        return new AliasKeyform() {
            @Override
            public List<AliasAuthoringSnapshot.Coordinate> coordinates() {
                return host.guarded(generation, target::coordinates);
            }

            @Override
            public AliasAuthoringSnapshot.Form snapshot() {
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
    public void setOrdinaryKeyformValues(final AliasAuthoringSnapshot expected, final List<AliasKeyformValues> edits) {
        final var input = List.copyOf(edits);
        host.guardedVoid(generation, () -> delegate.setOrdinaryKeyformValues(expected, input));
    }
}
