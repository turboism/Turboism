package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathKeyformValues;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class SessionArtPaths implements ArtPaths {
    private final DynamicCubismModelAccess host;
    private final long generation;
    private final ArtPaths delegate;

    SessionArtPaths(final DynamicCubismModelAccess host, final long generation, final ArtPaths delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<ArtPath> all() {
        return host.guarded(
                generation,
                () -> delegate.all().stream()
                        .map(value -> (ArtPath) new SessionArtPath(host, generation, value))
                        .toList());
    }

    @Override
    public ArtPath find(final ArtPathId id) {
        return host.guarded(generation, () -> new SessionArtPath(host, generation, delegate.find(id)));
    }

    @Override
    public void remove(final ArtPath artPath) {
        host.guardedVoid(generation, () -> delegate.remove(host.unwrapArtPath(generation, artPath)));
    }

    @Override
    public void remove(final ArtPathId id) {
        host.guardedVoid(generation, () -> delegate.remove(id));
    }

    @Override
    public List<ArtPathBrushPreset> brushes() {
        return host.guarded(generation, delegate::brushes);
    }

    @Override
    public Optional<String> providerVersion() {
        return host.guarded(generation, delegate::providerVersion);
    }
}

final class SessionArtPath implements ArtPath {
    private final DynamicCubismModelAccess host;
    final long generation;
    final ArtPath delegate;

    SessionArtPath(final DynamicCubismModelAccess host, final long generation, final ArtPath delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public ArtPathId id() {
        return host.guarded(generation, delegate::id);
    }

    @Override
    public String name() {
        return host.guarded(generation, delegate::name);
    }

    @Override
    public int index() {
        return host.guarded(generation, delegate::index);
    }

    @Override
    public Optional<PartId> parentPartId() {
        return host.guarded(generation, delegate::parentPartId);
    }

    @Override
    public Optional<DeformerId> parentDeformerId() {
        return host.guarded(generation, delegate::parentDeformerId);
    }

    @Override
    public boolean visible() {
        return host.guarded(generation, delegate::visible);
    }

    @Override
    public boolean locked() {
        return host.guarded(generation, delegate::locked);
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
    public int drawOrder() {
        return host.guarded(generation, delegate::drawOrder);
    }

    @Override
    public Optional<String> brushGuid() {
        return host.guarded(generation, delegate::brushGuid);
    }

    @Override
    public Optional<String> curveType() {
        return host.guarded(generation, delegate::curveType);
    }

    @Override
    public int controlPointCount() {
        return host.guarded(generation, delegate::controlPointCount);
    }

    @Override
    public void setName(final String name) {
        host.guardedVoid(generation, () -> delegate.setName(name));
    }

    @Override
    public void setId(final ArtPathId id) {
        host.guardedVoid(generation, () -> delegate.setId(id));
    }

    @Override
    public void setVisible(final boolean visible) {
        host.guardedVoid(generation, () -> delegate.setVisible(visible));
    }

    @Override
    public void setLocked(final boolean locked) {
        host.guardedVoid(generation, () -> delegate.setLocked(locked));
    }

    @Override
    public void setOpacity(final float opacity) {
        host.guardedVoid(generation, () -> delegate.setOpacity(opacity));
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        host.guardedVoid(generation, () -> delegate.setDrawOrder(drawOrder));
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
    public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return host.guarded(generation, delegate::ordinaryKeyformWriteSupport);
    }

    @Override
    public ArtPathAuthoringSnapshot authoringSnapshot() {
        return host.guarded(generation, delegate::authoringSnapshot);
    }

    @Override
    public ArtPathKeyform ordinaryKeyform(final List<ArtPathAuthoringSnapshot.Coordinate> coordinates) {
        final ArtPathKeyform target = host.guarded(generation, () -> delegate.ordinaryKeyform(coordinates));
        return new ArtPathKeyform() {
            @Override
            public List<ArtPathAuthoringSnapshot.Coordinate> coordinates() {
                return host.guarded(generation, target::coordinates);
            }

            @Override
            public ArtPathAuthoringSnapshot.Form snapshot() {
                return host.guarded(generation, target::snapshot);
            }

            @Override
            public boolean defaultKeyform() {
                return host.guarded(generation, target::defaultKeyform);
            }

            @Override
            public void setControlPoints(final List<ArtPathPoint> controlPoints) {
                host.guardedVoid(generation, () -> target.setControlPoints(controlPoints));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                host.guardedVoid(generation, () -> target.setDrawOrder(drawOrder));
            }

            @Override
            public void setOpacity(final float opacity) {
                host.guardedVoid(generation, () -> target.setOpacity(opacity));
            }

            @Override
            public void setMultiplyColor(final dev.turboism.sdk.cubism.model.Color color) {
                host.guardedVoid(generation, () -> target.setMultiplyColor(color));
            }

            @Override
            public void setScreenColor(final dev.turboism.sdk.cubism.model.Color color) {
                host.guardedVoid(generation, () -> target.setScreenColor(color));
            }
        };
    }

    @Override
    public void setOrdinaryKeyformValues(
            final ArtPathAuthoringSnapshot expected, final List<ArtPathKeyformValues> edits) {
        final var input = List.copyOf(edits);
        host.guardedVoid(generation, () -> delegate.setOrdinaryKeyformValues(expected, input));
    }
}
