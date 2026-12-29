package dev.turboism.plugin.virtualbonedeformer.overlay;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformRenderScene;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable canvas-space overlay scene describing Spine 2D-style virtual bones, joint pivots,
 * IK target crosshairs, Transform constraint links, and interactive manipulation handles.
 *
 * @param bones rendered tapered bone polygons and endpoints
 * @param ikTargets rendered IK target markers
 * @param constraintLinks dashed/solid links between constraints and target bones
 * @param handles interactive manipulation handles for hit-testing and dragging
 */
public record BoneOverlayScene(
        List<BoneShape> bones,
        List<IkTargetMarker> ikTargets,
        List<ConstraintLink> constraintLinks,
        List<ManipulationHandle> handles) {

    /** Empty overlay scene. */
    public static final BoneOverlayScene EMPTY = new BoneOverlayScene(List.of(), List.of(), List.of(), List.of());

    /** Interactive handle role for canvas pointer manipulation. */
    public enum HandleKind {
        /** Translates a bone's local origin. */
        TRANSLATE_JOINT,
        /** Rotates a bone around its origin pivot. */
        ROTATE_TIP,
        /** Drags a 1-Bone or 2-Bone IK target in world space. */
        IK_TARGET
    }

    /**
     * One rendered Spine-style tapered bone diamond/polygon in canvas space.
     *
     * @param rigId owning rig ID
     * @param boneId bone ID
     * @param origin world joint origin
     * @param tip world bone tip
     * @param outline closed 5-point tapered bone polygon
     * @param selected whether this bone is currently selected
     * @param locked whether this bone is locked
     * @param backingDeformerId optional native Cubism backing deformer ID ({@code turboism_bone_deformer_*})
     */
    public record BoneShape(
            String rigId,
            String boneId,
            Point2 origin,
            Point2 tip,
            List<Point2> outline,
            boolean selected,
            boolean locked,
            Optional<String> backingDeformerId) {

        /**
         * Backward-compatible 7-argument constructor defaulting {@code backingDeformerId} to empty.
         *
         * @param rigId rig ID
         * @param boneId bone ID
         * @param origin joint origin
         * @param tip bone tip
         * @param outline polygon vertices
         * @param selected selection state
         * @param locked lock state
         */
        public BoneShape(
                final String rigId,
                final String boneId,
                final Point2 origin,
                final Point2 tip,
                final List<Point2> outline,
                final boolean selected,
                final boolean locked) {
            this(rigId, boneId, origin, tip, outline, selected, locked, Optional.empty());
        }

        /**
         * Validates fields and copies outline vertices.
         *
         * @param rigId rig ID
         * @param boneId bone ID
         * @param origin joint origin
         * @param tip bone tip
         * @param outline polygon vertices
         * @param selected selection state
         * @param locked lock state
         * @param backingDeformerId optional backing deformer ID
         */
        public BoneShape {
            Objects.requireNonNull(rigId, "rigId");
            Objects.requireNonNull(boneId, "boneId");
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(tip, "tip");
            outline = List.copyOf(Objects.requireNonNull(outline, "outline"));
            backingDeformerId = Objects.requireNonNull(backingDeformerId, "backingDeformerId");
        }
    }

    /**
     * Rendered IK target marker on the canvas.
     *
     * @param rigId owning rig ID
     * @param constraintId IK constraint ID
     * @param position world target position
     * @param active whether the constraint is enabled
     */
    public record IkTargetMarker(String rigId, String constraintId, Point2 position, boolean active) {}

    /**
     * Visual link line connecting a constrained bone to its target bone or IK target.
     *
     * @param from start point
     * @param to end point
     * @param kind constraint category label (e.g. {@code "IK"} or {@code "TRANSFORM"})
     */
    public record ConstraintLink(Point2 from, Point2 to, String kind) {}

    /**
     * Hit-testable interactive manipulation handle in canvas space.
     *
     * @param rigId owning rig ID
     * @param targetId bone ID or IK constraint ID
     * @param kind handle interaction kind
     * @param position canvas position
     * @param hitRadius hit-test radius in canvas units
     */
    public record ManipulationHandle(
            String rigId, String targetId, HandleKind kind, Point2 position, double hitRadius) {}

    /**
     * Validates and copies scene collections.
     *
     * @param bones bone shapes
     * @param ikTargets IK target markers
     * @param constraintLinks constraint links
     * @param handles interactive handles
     */
    public BoneOverlayScene {
        bones = List.copyOf(Objects.requireNonNull(bones, "bones"));
        ikTargets = List.copyOf(Objects.requireNonNull(ikTargets, "ikTargets"));
        constraintLinks = List.copyOf(Objects.requireNonNull(constraintLinks, "constraintLinks"));
        handles = List.copyOf(Objects.requireNonNull(handles, "handles"));
    }

    /**
     * Converts this overlay scene into a SDK {@link TemporaryDeformRenderScene} for direct canvas
     * polyline and handle rendering.
     *
     * @return SDK render scene
     */
    public TemporaryDeformRenderScene toRenderScene() {
        final List<List<Point2>> normalBoneLines = new ArrayList<>();
        final List<List<Point2>> selectedBoneLines = new ArrayList<>();
        final List<List<Point2>> linkLines = new ArrayList<>();
        final List<Point2> jointPoints = new ArrayList<>();
        final List<Point2> ikPoints = new ArrayList<>();

        for (final BoneShape shape : bones) {
            if (shape.selected()) {
                selectedBoneLines.add(shape.outline());
            } else {
                normalBoneLines.add(shape.outline());
            }
            jointPoints.add(shape.origin());
        }
        for (final ConstraintLink link : constraintLinks) {
            linkLines.add(List.of(link.from(), link.to()));
        }
        for (final IkTargetMarker marker : ikTargets) {
            ikPoints.add(marker.position());
        }

        final List<TemporaryDeformRenderScene.LineLayer> lineLayers = new ArrayList<>();
        if (!normalBoneLines.isEmpty()) {
            lineLayers.add(new TemporaryDeformRenderScene.LineLayer(
                    normalBoneLines, new UiColor(79f / 255f, 195f / 255f, 247f / 255f, 230f / 255f), 2.0f));
        }
        if (!selectedBoneLines.isEmpty()) {
            lineLayers.add(new TemporaryDeformRenderScene.LineLayer(
                    selectedBoneLines, new UiColor(1.0f, 193f / 255f, 7f / 255f, 1.0f), 2.5f));
        }
        if (!linkLines.isEmpty()) {
            lineLayers.add(new TemporaryDeformRenderScene.LineLayer(
                    linkLines, new UiColor(1.0f, 112f / 255f, 67f / 255f, 190f / 255f), 1.5f));
        }

        final List<TemporaryDeformRenderScene.PointLayer> pointLayers = new ArrayList<>();
        if (!jointPoints.isEmpty()) {
            pointLayers.add(new TemporaryDeformRenderScene.PointLayer(
                    jointPoints,
                    7,
                    new UiColor(1.0f, 1.0f, 1.0f, 1.0f),
                    new UiColor(2f / 255f, 136f / 255f, 209f / 255f, 1.0f)));
        }
        if (!ikPoints.isEmpty()) {
            pointLayers.add(new TemporaryDeformRenderScene.PointLayer(
                    ikPoints, 9, new UiColor(1.0f, 87f / 255f, 34f / 255f, 1.0f), new UiColor(1.0f, 1.0f, 1.0f, 1.0f)));
        }

        return new TemporaryDeformRenderScene(lineLayers, pointLayers);
    }

    /**
     * Converts this overlay scene into a toolkit-neutral SDK {@link CanvasOverlayScene} for
     * event-driven rendering through {@link dev.turboism.sdk.ui.CanvasOverlaySurface}.
     *
     * @return immutable canvas overlay scene
     */
    public CanvasOverlayScene toCanvasOverlayScene() {
        if (bones.isEmpty() && ikTargets.isEmpty() && constraintLinks.isEmpty()) {
            return CanvasOverlayScene.EMPTY;
        }
        final List<List<Point2>> normalBoneLines = new ArrayList<>();
        final List<List<Point2>> selectedBoneLines = new ArrayList<>();
        final List<List<Point2>> linkLines = new ArrayList<>();
        final List<Point2> jointPoints = new ArrayList<>();
        final List<Point2> ikPoints = new ArrayList<>();

        for (final BoneShape shape : bones) {
            if (shape.selected()) {
                selectedBoneLines.add(shape.outline());
            } else {
                normalBoneLines.add(shape.outline());
            }
            jointPoints.add(shape.origin());
        }
        for (final ConstraintLink link : constraintLinks) {
            linkLines.add(List.of(link.from(), link.to()));
        }
        for (final IkTargetMarker marker : ikTargets) {
            ikPoints.add(marker.position());
        }

        final List<CanvasOverlayScene.LineLayer> lineLayers = new ArrayList<>();
        if (!normalBoneLines.isEmpty()) {
            lineLayers.add(new CanvasOverlayScene.LineLayer(
                    normalBoneLines, new UiColor(79f / 255f, 195f / 255f, 247f / 255f, 230f / 255f), 2.0f));
        }
        if (!selectedBoneLines.isEmpty()) {
            lineLayers.add(new CanvasOverlayScene.LineLayer(
                    selectedBoneLines, new UiColor(1.0f, 193f / 255f, 7f / 255f, 1.0f), 2.5f));
        }
        if (!linkLines.isEmpty()) {
            lineLayers.add(new CanvasOverlayScene.LineLayer(
                    linkLines, new UiColor(1.0f, 112f / 255f, 67f / 255f, 190f / 255f), 1.5f));
        }

        final List<CanvasOverlayScene.PointLayer> pointLayers = new ArrayList<>();
        if (!jointPoints.isEmpty()) {
            pointLayers.add(new CanvasOverlayScene.PointLayer(
                    jointPoints,
                    7,
                    new UiColor(1.0f, 1.0f, 1.0f, 1.0f),
                    new UiColor(2f / 255f, 136f / 255f, 209f / 255f, 1.0f)));
        }
        if (!ikPoints.isEmpty()) {
            pointLayers.add(new CanvasOverlayScene.PointLayer(
                    ikPoints, 9, new UiColor(1.0f, 87f / 255f, 34f / 255f, 1.0f), new UiColor(1.0f, 1.0f, 1.0f, 1.0f)));
        }

        return new CanvasOverlayScene(lineLayers, pointLayers, List.of());
    }
}
