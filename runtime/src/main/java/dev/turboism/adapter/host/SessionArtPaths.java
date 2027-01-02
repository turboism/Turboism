package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathKeyformValues;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class SessionArtPaths
        implements ArtPaths, dev.turboism.core.event.DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final DynamicCubismModelAccess host;
    private final long generation;
    private final ArtPaths delegate;

    SessionArtPaths(final DynamicCubismModelAccess host, final long generation, final ArtPaths delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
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
    public ArtPath create(
            final String name, final Optional<ModelObjectReference> parent, final ArtPathGeometry geometry) {
        return host.guarded(
                generation, () -> new SessionArtPath(host, generation, delegate.create(name, parent, geometry)));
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
    public ArtPathBrushPreset createBrush(final ArtPathBrushSpec spec) {
        return host.guarded(generation, () -> delegate.createBrush(spec));
    }

    @Override
    public ArtPathBrushPreset updateBrush(final String brushGuid, final ArtPathBrushSpec spec) {
        return host.guarded(generation, () -> delegate.updateBrush(brushGuid, spec));
    }

    @Override
    public void removeBrush(final String brushGuid) {
        host.guardedVoid(generation, () -> delegate.removeBrush(brushGuid));
    }

    @Override
    public ArtPathDefaultBrushSetting defaultBrushSetting() {
        return host.guarded(generation, delegate::defaultBrushSetting);
    }

    @Override
    public ArtPathDefaultBrushSetting setDefaultBrushSetting(final ArtPathDefaultBrushSetting setting) {
        return host.guarded(generation, () -> delegate.setDefaultBrushSetting(setting));
    }

    @Override
    public ArtPathLineInfoPickResult pickLineInfo(
            final ArtMeshId artMeshId,
            final Point2 startPoint,
            final Point2 endPoint,
            final ArtPathLineInfoPickParam param) {
        return host.guarded(generation, () -> delegate.pickLineInfo(artMeshId, startPoint, endPoint, param));
    }

    @Override
    public Optional<String> providerVersion() {
        return host.guarded(generation, delegate::providerVersion);
    }
}

final class SessionArtPath
        implements ArtPath, dev.turboism.core.event.DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final DynamicCubismModelAccess host;
    final long generation;
    final ArtPath delegate;

    SessionArtPath(final DynamicCubismModelAccess host, final long generation, final ArtPath delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public ArtPathId id() {
        return host.guarded(generation, delegate::id);
    }

    @Override
    public String guid() {
        return host.guarded(generation, delegate::guid);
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
    public List<ArtPathPoint> controlPoints() {
        return host.guarded(generation, delegate::controlPoints);
    }

    @Override
    public boolean closed() {
        return host.guarded(generation, delegate::closed);
    }

    @Override
    public Optional<ArtPathLineAlignment> lineAlignment() {
        return host.guarded(generation, delegate::lineAlignment);
    }

    @Override
    public int divNum() {
        return host.guarded(generation, delegate::divNum);
    }

    @Override
    public List<ArtMeshId> clippingMaskIds() {
        return host.guarded(generation, delegate::clippingMaskIds);
    }

    @Override
    public boolean invertClippingMask() {
        return host.guarded(generation, delegate::invertClippingMask);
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
    public Color multiplyColor() {
        return host.guarded(generation, delegate::multiplyColor);
    }

    @Override
    public Color screenColor() {
        return host.guarded(generation, delegate::screenColor);
    }

    @Override
    public String userData() {
        return host.guarded(generation, delegate::userData);
    }

    @Override
    public List<ParameterBinding> getParameterBindings() {
        return host.guarded(generation, delegate::getParameterBindings);
    }

    @Override
    public List<ParameterBinding> getMorphParameterBindings() {
        return host.guarded(generation, delegate::getMorphParameterBindings);
    }

    @Override
    public List<ParameterBinding> getNormalParameterBindings() {
        return host.guarded(generation, delegate::getNormalParameterBindings);
    }

    @Override
    public List<ParameterBinding> getCombinedParameterBindings() {
        return host.guarded(generation, delegate::getCombinedParameterBindings);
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
    public void setControlPoints(final List<ArtPathPoint> controlPoints) {
        host.guardedVoid(generation, () -> delegate.setControlPoints(controlPoints));
    }

    @Override
    public void setBrushGuid(final Optional<String> brushGuid) {
        host.guardedVoid(generation, () -> delegate.setBrushGuid(brushGuid));
    }

    @Override
    public void setCurveType(final String curveType) {
        host.guardedVoid(generation, () -> delegate.setCurveType(curveType));
    }

    @Override
    public void setClosed(final boolean closed) {
        host.guardedVoid(generation, () -> delegate.setClosed(closed));
    }

    @Override
    public void setLineAlignment(final ArtPathLineAlignment alignment) {
        host.guardedVoid(generation, () -> delegate.setLineAlignment(alignment));
    }

    @Override
    public void setDivNum(final int divNum) {
        if (divNum < 1 || divNum > 200) {
            throw new IllegalArgumentException("divNum must be in [1, 200], got: " + divNum);
        }
        host.guardedVoid(generation, () -> delegate.setDivNum(divNum));
    }

    @Override
    public void setClippingMaskIds(final List<ArtMeshId> maskIds) {
        host.guardedVoid(generation, () -> delegate.setClippingMaskIds(maskIds));
    }

    @Override
    public void setInvertClippingMask(final boolean inverted) {
        host.guardedVoid(generation, () -> delegate.setInvertClippingMask(inverted));
    }

    @Override
    public void setColorComposition(final ColorComposition composition) {
        host.guardedVoid(generation, () -> delegate.setColorComposition(composition));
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
    public void setUserData(final String userData) {
        host.guardedVoid(generation, () -> delegate.setUserData(userData));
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
            final ArtPathAuthoringSnapshot expected, final List<ArtPathKeyformValues> edits) {
        final var input = List.copyOf(edits);
        host.guardedVoid(generation, () -> delegate.setOrdinaryKeyformValues(expected, input));
    }

    @Override
    public List<ArtPathPointBinding> pointBindings() {
        return host.guarded(generation, delegate::pointBindings);
    }

    @Override
    public Optional<ArtPathPointBinding> pointBinding(final int pointIndex) {
        return host.guarded(generation, () -> delegate.pointBinding(pointIndex));
    }

    @Override
    public void bindPointToArtMesh(
            final int pointIndex, final ArtMeshId targetArtMeshId, final TriangleSurfacePoint surfacePoint) {
        host.guardedVoid(generation, () -> delegate.bindPointToArtMesh(pointIndex, targetArtMeshId, surfacePoint));
    }

    @Override
    public void unbindPoint(final int pointIndex) {
        host.guardedVoid(generation, () -> delegate.unbindPoint(pointIndex));
    }

    @Override
    public void unbindAllPoints() {
        host.guardedVoid(generation, delegate::unbindAllPoints);
    }
}
