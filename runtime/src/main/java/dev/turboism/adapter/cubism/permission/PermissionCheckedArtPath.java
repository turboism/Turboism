package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathKeyformValues;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link ArtPath} view for one model generation. */
final class PermissionCheckedArtPath implements ArtPath {
    private final PermissionCheckedFacadeSupport facade;
    private final Object wrapperOwner;
    final ArtPath delegate;

    PermissionCheckedArtPath(
            final PermissionCheckedFacadeSupport facade, final Object wrapperOwner, final ArtPath delegate) {
        this.facade = facade;
        this.wrapperOwner = wrapperOwner;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public ArtPathId id() {
        facade.requireModelRead("artPath.id");
        return delegate.id();
    }

    @Override
    public String guid() {
        facade.requireModelRead("artPath.guid");
        return delegate.guid();
    }

    @Override
    public String name() {
        facade.requireModelRead("artPath.name");
        return delegate.name();
    }

    @Override
    public int index() {
        facade.requireModelRead("artPath.index");
        return delegate.index();
    }

    @Override
    public Optional<PartId> parentPartId() {
        facade.requireModelRead("artPath.parentPartId");
        return delegate.parentPartId();
    }

    @Override
    public Optional<DeformerId> parentDeformerId() {
        facade.requireModelRead("artPath.parentDeformerId");
        return delegate.parentDeformerId();
    }

    @Override
    public boolean visible() {
        facade.requireModelRead("artPath.visible");
        return delegate.visible();
    }

    @Override
    public boolean locked() {
        facade.requireModelRead("artPath.locked");
        return delegate.locked();
    }

    @Override
    public boolean visibleInHierarchy() {
        facade.requireModelRead("artPath.visibleInHierarchy");
        return delegate.visibleInHierarchy();
    }

    @Override
    public boolean lockedInHierarchy() {
        facade.requireModelRead("artPath.lockedInHierarchy");
        return delegate.lockedInHierarchy();
    }

    @Override
    public float getOpacity() {
        facade.requireModelRead("artPath.getOpacity");
        return delegate.getOpacity();
    }

    @Override
    public int drawOrder() {
        facade.requireModelRead("artPath.drawOrder");
        return delegate.drawOrder();
    }

    @Override
    public Optional<String> brushGuid() {
        facade.requireModelRead("artPath.brushGuid");
        return delegate.brushGuid();
    }

    @Override
    public Optional<String> curveType() {
        facade.requireModelRead("artPath.curveType");
        return delegate.curveType();
    }

    @Override
    public int controlPointCount() {
        facade.requireModelRead("artPath.controlPointCount");
        return delegate.controlPointCount();
    }

    @Override
    public List<ArtPathPoint> controlPoints() {
        facade.requireModelRead("artPath.controlPoints");
        return delegate.controlPoints();
    }

    @Override
    public boolean closed() {
        facade.requireModelRead("artPath.closed");
        return delegate.closed();
    }

    @Override
    public Optional<ArtPathLineAlignment> lineAlignment() {
        facade.requireModelRead("artPath.lineAlignment");
        return delegate.lineAlignment();
    }

    @Override
    public int divNum() {
        facade.requireModelRead("artPath.divNum");
        return delegate.divNum();
    }

    @Override
    public List<ArtMeshId> clippingMaskIds() {
        facade.requireModelRead("artPath.clippingMaskIds");
        return delegate.clippingMaskIds();
    }

    @Override
    public boolean invertClippingMask() {
        facade.requireModelRead("artPath.invertClippingMask");
        return delegate.invertClippingMask();
    }

    @Override
    public BlendMode blendMode() {
        facade.requireModelRead("artPath.blendMode");
        return delegate.blendMode();
    }

    @Override
    public ColorComposition colorComposition() {
        facade.requireModelRead("artPath.colorComposition");
        return delegate.colorComposition();
    }

    @Override
    public Color multiplyColor() {
        facade.requireModelRead("artPath.multiplyColor");
        return delegate.multiplyColor();
    }

    @Override
    public Color screenColor() {
        facade.requireModelRead("artPath.screenColor");
        return delegate.screenColor();
    }

    @Override
    public String userData() {
        facade.requireModelRead("artPath.userData");
        return delegate.userData();
    }

    @Override
    public List<ParameterBinding> getParameterBindings() {
        facade.requireModelRead("artPath.getParameterBindings");
        return delegate.getParameterBindings();
    }

    @Override
    public List<ParameterBinding> getMorphParameterBindings() {
        facade.requireModelRead("artPath.getMorphParameterBindings");
        return delegate.getMorphParameterBindings();
    }

    @Override
    public List<ParameterBinding> getNormalParameterBindings() {
        facade.requireModelRead("artPath.getNormalParameterBindings");
        return delegate.getNormalParameterBindings();
    }

    @Override
    public List<ParameterBinding> getCombinedParameterBindings() {
        facade.requireModelRead("artPath.getCombinedParameterBindings");
        return delegate.getCombinedParameterBindings();
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("artPath.setName");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.SET_ART_PATH_NAME, delegate.id().value(), () -> delegate.setName(name));
    }

    @Override
    public void setId(final ArtPathId id) {
        facade.requireModelWrite("artPath.setId");
        final ArtPathId targetId = Objects.requireNonNull(id, "id");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.SET_ART_PATH_ID, delegate.id().value(), () -> delegate.setId(targetId));
    }

    @Override
    public void setVisible(final boolean visible) {
        facade.requireModelWrite("artPath.setVisible");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_VISIBLE,
                delegate.id().value(),
                delegate::visible,
                () -> delegate.setVisible(visible));
    }

    @Override
    public void setLocked(final boolean locked) {
        facade.requireModelWrite("artPath.setLocked");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_LOCKED,
                delegate.id().value(),
                delegate::locked,
                () -> delegate.setLocked(locked));
    }

    @Override
    public void setOpacity(final float opacity) {
        facade.requireModelWrite("artPath.setOpacity");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_OPACITY,
                delegate.id().value(),
                delegate::getOpacity,
                () -> delegate.setOpacity(opacity));
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        facade.requireModelWrite("artPath.setDrawOrder");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_DRAW_ORDER,
                delegate.id().value(),
                delegate::drawOrder,
                () -> delegate.setDrawOrder(drawOrder));
    }

    @Override
    public void setControlPoints(final List<ArtPathPoint> controlPoints) {
        facade.requireModelWrite("artPath.setControlPoints");
        final List<ArtPathPoint> copy = List.copyOf(Objects.requireNonNull(controlPoints, "controlPoints"));
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS,
                delegate.id().value(),
                delegate::controlPoints,
                () -> delegate.setControlPoints(copy));
    }

    @Override
    public void setBrushGuid(final Optional<String> brushGuid) {
        facade.requireModelWrite("artPath.setBrushGuid");
        final Optional<String> target = Objects.requireNonNull(brushGuid, "brushGuid");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_BRUSH_GUID,
                delegate.id().value(),
                delegate::brushGuid,
                () -> delegate.setBrushGuid(target));
    }

    @Override
    public void setCurveType(final String curveType) {
        facade.requireModelWrite("artPath.setCurveType");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_CURVE_TYPE,
                delegate.id().value(),
                delegate::curveType,
                () -> delegate.setCurveType(curveType));
    }

    @Override
    public void setClosed(final boolean closed) {
        facade.requireModelWrite("artPath.setClosed");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_CLOSED,
                delegate.id().value(),
                delegate::closed,
                () -> delegate.setClosed(closed));
    }

    @Override
    public void setLineAlignment(final ArtPathLineAlignment alignment) {
        facade.requireModelWrite("artPath.setLineAlignment");
        final ArtPathLineAlignment target = Objects.requireNonNull(alignment, "alignment");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_LINE_ALIGNMENT,
                delegate.id().value(),
                delegate::lineAlignment,
                () -> delegate.setLineAlignment(target));
    }

    @Override
    public void setDivNum(final int divNum) {
        facade.requireModelWrite("artPath.setDivNum");
        if (divNum < 1 || divNum > 200) {
            throw new IllegalArgumentException("divNum must be in [1, 200], got: " + divNum);
        }
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_DIV_NUM,
                delegate.id().value(),
                delegate::divNum,
                () -> delegate.setDivNum(divNum));
    }

    @Override
    public void setClippingMaskIds(final List<ArtMeshId> maskIds) {
        facade.requireModelWrite("artPath.setClippingMaskIds");
        final List<ArtMeshId> copy = List.copyOf(Objects.requireNonNull(maskIds, "maskIds"));
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_CLIPPING_MASKS,
                delegate.id().value(),
                delegate::clippingMaskIds,
                () -> delegate.setClippingMaskIds(copy));
    }

    @Override
    public void setInvertClippingMask(final boolean inverted) {
        facade.requireModelWrite("artPath.setInvertClippingMask");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_INVERT_CLIPPING_MASK,
                delegate.id().value(),
                delegate::invertClippingMask,
                () -> delegate.setInvertClippingMask(inverted));
    }

    @Override
    public void setColorComposition(final ColorComposition composition) {
        facade.requireModelWrite("artPath.setColorComposition");
        final ColorComposition target = Objects.requireNonNull(composition, "composition");
        if (target == ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_COLOR_COMPOSITION,
                delegate.id().value(),
                delegate::blendMode,
                () -> delegate.setColorComposition(target));
    }

    @Override
    public void setMultiplyColor(final Color color) {
        facade.requireModelWrite("artPath.setMultiplyColor");
        final Color target = Objects.requireNonNull(color, "color");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_MULTIPLY_COLOR,
                delegate.id().value(),
                delegate::multiplyColor,
                () -> delegate.setMultiplyColor(target));
    }

    @Override
    public void setScreenColor(final Color color) {
        facade.requireModelWrite("artPath.setScreenColor");
        final Color target = Objects.requireNonNull(color, "color");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_SCREEN_COLOR,
                delegate.id().value(),
                delegate::screenColor,
                () -> delegate.setScreenColor(target));
    }

    @Override
    public void setUserData(final String userData) {
        facade.requireModelWrite("artPath.setUserData");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_USER_DATA,
                delegate.id().value(),
                delegate::userData,
                () -> delegate.setUserData(userData));
    }

    @Override
    public void setParent(final Part parent, final int index) {
        facade.requireModelWrite("artPath.setParentPart");
        final Part unwrapped = PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    @Override
    public void setParent(final Deformer parent, final int index) {
        facade.requireModelWrite("artPath.setParentDeformer");
        final Deformer unwrapped = PermissionCheckedUnwrappers.unwrapDeformer(wrapperOwner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    @Override
    public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        facade.requireModelRead("artPath.ordinaryKeyformWriteSupport");
        return delegate.ordinaryKeyformWriteSupport();
    }

    @Override
    public ArtPathAuthoringSnapshot authoringSnapshot() {
        facade.requireModelRead("artPath.authoringSnapshot");
        return delegate.authoringSnapshot();
    }

    @Override
    public ArtPathKeyform ordinaryKeyform(final List<ArtPathAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("artPath.ordinaryKeyform");
        final ArtPathKeyform target = delegate.ordinaryKeyform(coordinates);
        return new ArtPathKeyform() {
            @Override
            public List<ArtPathAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("artPath.ordinaryKeyform.coordinates");
                return target.coordinates();
            }

            @Override
            public ArtPathAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("artPath.ordinaryKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                facade.requireModelRead("artPath.ordinaryKeyform.defaultKeyform");
                return target.defaultKeyform();
            }

            @Override
            public void setControlPoints(final List<ArtPathPoint> controlPoints) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setControlPoints");
                final List<ArtPathPoint> input = List.copyOf(controlPoints);
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.SET_ART_PATH_CONTROL_POINTS,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setControlPoints(input));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setDrawOrder");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.SET_ART_PATH_DRAW_ORDER,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setDrawOrder(drawOrder));
            }

            @Override
            public void setOpacity(final float opacity) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setOpacity");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.SET_ART_PATH_OPACITY,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setOpacity(opacity));
            }

            @Override
            public void setMultiplyColor(final Color color) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setMultiplyColor");
                final Color input = Objects.requireNonNull(color, "color");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.SET_ART_PATH_MULTIPLY_COLOR,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setMultiplyColor(input));
            }

            @Override
            public void setScreenColor(final Color color) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setScreenColor");
                final Color input = Objects.requireNonNull(color, "color");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.SET_ART_PATH_SCREEN_COLOR,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setScreenColor(input));
            }
        };
    }

    @Override
    public void setOrdinaryKeyformValues(
            final ArtPathAuthoringSnapshot expected, final List<ArtPathKeyformValues> edits) {
        facade.requireModelWrite("artPath.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS,
                delegate.id().value(),
                delegate::authoringSnapshot,
                () -> delegate.setOrdinaryKeyformValues(expected, input));
    }

    @Override
    public List<ArtPathPointBinding> pointBindings() {
        facade.requireModelRead("artPath.pointBindings");
        return delegate.pointBindings();
    }

    @Override
    public Optional<ArtPathPointBinding> pointBinding(final int pointIndex) {
        facade.requireModelRead("artPath.pointBinding");
        return delegate.pointBinding(pointIndex);
    }

    @Override
    public void bindPointToArtMesh(
            final int pointIndex, final ArtMeshId targetArtMeshId, final TriangleSurfacePoint surfacePoint) {
        facade.requireModelWrite("artPath.bindPointToArtMesh");
        final ArtMeshId target = Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
        final TriangleSurfacePoint point = Objects.requireNonNull(surfacePoint, "surfacePoint");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ART_PATH_POINT_BINDINGS,
                delegate.id().value(),
                delegate::pointBindings,
                () -> delegate.bindPointToArtMesh(pointIndex, target, point));
    }

    @Override
    public void unbindPoint(final int pointIndex) {
        facade.requireModelWrite("artPath.unbindPoint");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ART_PATH_POINT_BINDINGS,
                delegate.id().value(),
                delegate::pointBindings,
                () -> delegate.unbindPoint(pointIndex));
    }

    @Override
    public void unbindAllPoints() {
        facade.requireModelWrite("artPath.unbindAllPoints");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ART_PATH_POINT_BINDINGS,
                delegate.id().value(),
                delegate::pointBindings,
                delegate::unbindAllPoints);
    }
}
