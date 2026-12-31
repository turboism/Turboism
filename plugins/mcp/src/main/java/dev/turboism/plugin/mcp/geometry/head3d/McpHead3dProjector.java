package dev.turboism.plugin.mcp.geometry.head3d;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Projects 2D Live2D deformer control cages through an aligned 3D anime head-and-neck reference
 * mesh using studio-calibrated occluding cheek S-contours, fold-free frontal feature perspective,
 * and layered depth parallax.
 */
public final class McpHead3dProjector {

    /** Cross-package constant or field for layer face. */
    public static final String LAYER_FACE = "face";
    /** Cross-package constant or field for layer features. */
    public static final String LAYER_FEATURES = "features";
    /** Cross-package constant or field for layer nose. */
    public static final String LAYER_NOSE = "nose";
    /** Cross-package constant or field for layer ears. */
    public static final String LAYER_EARS = "ears";
    /** Cross-package constant or field for layer hair front. */
    public static final String LAYER_HAIR_FRONT = "hair_front";
    /** Cross-package constant or field for layer hair side. */
    public static final String LAYER_HAIR_SIDE = "hair_side";
    /** Cross-package constant or field for layer hair back. */
    public static final String LAYER_HAIR_BACK = "hair_back";
    /** Cross-package constant or field for layer neck. */
    public static final String LAYER_NECK = "neck";
    /** Cross-package constant or field for layer head macro. */
    public static final String LAYER_HEAD_MACRO = "head_macro";
    /** Cross-package constant or field for layer head rotation. */
    public static final String LAYER_HEAD_ROTATION = "head_rotation";

    static final Set<String> LAYERS = Set.of(
            LAYER_FACE,
            LAYER_FEATURES,
            LAYER_NOSE,
            LAYER_EARS,
            LAYER_HAIR_FRONT,
            LAYER_HAIR_SIDE,
            LAYER_HAIR_BACK,
            LAYER_NECK,
            LAYER_HEAD_MACRO,
            LAYER_HEAD_ROTATION);

    static final double DEFAULT_CAMERA_DISTANCE = 6.0;
    /** Cross-package constant or field for default yaw deg. */
    public static final double DEFAULT_YAW_DEG = 34.0;
    /** Cross-package constant or field for default pitch deg. */
    public static final double DEFAULT_PITCH_DEG = 26.0;
    /** Cross-package constant or field for default roll deg. */
    public static final double DEFAULT_ROLL_DEG = 14.0;

    static final int CONTOUR_SLICES = 96;
    static final int GUIDE_SAMPLES = 40;
    static final int FEATURE_GUIDE_SAMPLES = 24;
    static final double FACE_MASK_MIN_Z = -0.05;
    static final double MIN_HALF_SPAN = 0.08;
    static final double DEFAULT_NECK_BELOW_CHIN_RATIO = 0.55;
    static final double MAX_ANGLE_DEG = 60.0;
    static final double MOUTH_CANONICAL_Y = 0.56;

    // Studio anime 9-axis kinematic constants calibrated against commercial Live2D rigs.
    static final double MIDLINE_YAW_GAIN = 0.44;
    static final double MIDLINE_CHIN_TAPER = 0.10;
    static final double MIDLINE_CROWN_TAPER = 0.18;
    static final double CORNER_UP_X_PULL = 0.12;
    static final double CORNER_DOWN_X_PUSH = 0.12;
    static final double FAR_EDGE_UPPER_SHIFT = 0.06;
    static final double FAR_EDGE_LOWER_EXTRA = 0.14;
    static final double NEAR_EDGE_SHIFT = 0.03;
    static final double NEAR_JAW_TAPER = 0.05;
    static final double CHIN_UP_WIDTH_GAIN = 0.07;
    static final double CHIN_DOWN_V_TAPER = 0.09;
    static final double JAW_CENTER_FOLLOW = 0.72;

    static final double FEATURE_CENTER_COMPRESS = 0.25;
    static final double FEATURE_MOUTH_COMPRESS_RELIEF = 0.04;
    static final double FEATURE_PERSP_SLOPE = 0.20;
    static final double FEATURE_MIN_SLOPE = 0.42;
    static final double FEATURE_EXTERIOR_MIN_SLOPE = 0.58;
    static final double FEATURE_ARCH_GAIN = 0.045;
    static final double NOSE_EXTRA_YAW_GAIN = 0.17;
    static final double NOSE_PITCH_UP_GAIN = 0.39;
    static final double NOSE_PITCH_DOWN_GAIN = 0.37;

    static final double EAR_FAR_CENTER_SHIFT = 0.22;
    static final double EAR_FAR_RIM_TUCK = 0.14;
    static final double EAR_NEAR_FOLLOW = 0.10;
    static final double EAR_MIDLINE_BLEND_HALF = 0.55;
    static final double EAR_PITCH_UP_GAIN = 0.18;
    static final double EAR_PITCH_DOWN_GAIN = 0.24;

    static final double HAIR_DOME_CORNER_UP_PULL = 0.30;
    static final double HAIR_DOME_CORNER_DOWN_PUSH = 0.34;
    static final double HAIR_DOME_CROWN_NEAR_YAW = 0.26;
    static final double HAIR_DOME_CROWN_FAR_YAW = 0.18;
    static final double HAIR_DOME_TIP_NEAR_YAW = 0.48;
    static final double HAIR_DOME_TIP_FAR_YAW = 0.24;
    static final double HAIR_DOME_SIDE_SCALE = 0.94;
    static final double HAIR_DOME_UP_CROWN_DROP = 0.09;
    static final double HAIR_DOME_UP_TIP_LIFT = 0.32;
    static final double HAIR_DOME_DOWN_CROWN_DROP = 0.22;
    static final double HAIR_DOME_DOWN_TIP_DROP = 0.40;
    static final double HAIR_DOME_ARCH_GAIN = 0.04;
    static final double HAIR_FRONT_GRAVITY_DAMP = 0.60;
    static final double HAIR_SIDE_GRAVITY_DAMP = 0.45;

    static final double HAIR_BACK_CROWN_NEAR_YAW = -0.18;
    static final double HAIR_BACK_CROWN_FAR_YAW = -0.22;
    static final double HAIR_BACK_LOWER_NEAR_YAW = -0.56;
    static final double HAIR_BACK_LOWER_FAR_YAW = -0.92;
    static final double HAIR_BACK_UP_CROWN_DROP = 0.26;
    static final double HAIR_BACK_UP_LOWER_DROP = 0.44;
    static final double HAIR_BACK_DOWN_CROWN_DROP = 0.18;
    static final double HAIR_BACK_DOWN_CORNER_CROWN_EXTRA = 0.10;
    static final double HAIR_BACK_DOWN_LOWER_LIFT = -0.52;
    static final double HAIR_BACK_DOWN_NARROW = 0.06;

    static final double NECK_PURE_YAW_LEAN = 0.06;
    static final double NECK_UP_STRETCH = 0.16;
    static final double NECK_UP_DIAGONAL_LEAN = 0.14;
    static final double NECK_UP_WIDTH_SUPPORT = 0.08;

    static final double CORNER_ROTATION_UP_DEG = 3.6;
    static final double CORNER_ROTATION_DOWN_DEG = 4.2;

    /** Canvas-space anatomical alignment anchoring a canonical 3D head mesh onto a 2D character. */
    public record Landmarks(
            double centerX, double faceHalfWidth, double eyeY, double chinY, double neckBaseY, double cameraDistance) {
        /**
         * Creates a new {@code Landmarks} instance.
         *
         * @param centerX the center x
         * @param faceHalfWidth the face half width
         * @param eyeY the eye y
         * @param chinY the chin y
         * @param neckBaseY the neck base y
         * @param cameraDistance the camera distance
         */
        public Landmarks {
            if (!Double.isFinite(centerX)
                    || !Double.isFinite(faceHalfWidth)
                    || faceHalfWidth <= 0.0
                    || !Double.isFinite(eyeY)
                    || !Double.isFinite(chinY)
                    || chinY <= eyeY
                    || !Double.isFinite(neckBaseY)
                    || neckBaseY <= chinY
                    || !Double.isFinite(cameraDistance)
                    || cameraDistance < 2.0) {
                throw new IllegalArgumentException(
                        "Invalid 3D head landmarks (require faceHalfWidth > 0, eyeY < chinY < neckBaseY in Y-down canvas)");
            }
        }

        /**
         * Handles parse.
         *
         * @param raw the raw
         * @return the result
         */
        public static Landmarks parse(final Object raw) {
            if (!(raw instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException("headReference requires landmarks object");
            }
            final double cx = McpHead3dContourSupport.requiredFinite(m, "centerX");
            final double halfW = McpHead3dContourSupport.requiredFinite(m, "faceHalfWidth");
            final double eyeY = McpHead3dContourSupport.requiredFinite(m, "eyeY");
            final double chinY = McpHead3dContourSupport.requiredFinite(m, "chinY");
            final double faceH = chinY - eyeY;
            final double neckBaseY = McpHead3dContourSupport.optionalFinite(
                    m, "neckBaseY", chinY + faceH * DEFAULT_NECK_BELOW_CHIN_RATIO);
            final double cam = McpHead3dContourSupport.optionalFinite(m, "cameraDistance", DEFAULT_CAMERA_DISTANCE);
            return new Landmarks(cx, halfW, eyeY, chinY, neckBaseY, cam);
        }
    }

    /** Extracted 2D occluding silhouette edges and facial midline across vertical scanlines. */
    static final class ContourProfile {
        final double minY;
        final double maxY;
        final double[] leftX;
        final double[] rightX;
        final double[] midX;

        ContourProfile(
                final double minY,
                final double maxY,
                final double[] leftX,
                final double[] rightX,
                final double[] midX) {
            this.minY = minY;
            this.maxY = maxY;
            this.leftX = leftX;
            this.rightX = rightX;
            this.midX = midX;
        }

        double sampleLeft(final double y) {
            return sampleArray(leftX, y);
        }

        double sampleRight(final double y) {
            return sampleArray(rightX, y);
        }

        double sampleMid(final double y) {
            return sampleArray(midX, y);
        }

        private double sampleArray(final double[] arr, final double y) {
            final int n = arr.length;
            final double t = Math.max(0.0, Math.min(1.0, (y - minY) / Math.max(1e-5, maxY - minY)));
            final double f = t * (n - 1);
            final int i0 = Math.min(n - 2, Math.max(0, (int) Math.floor(f)));
            final double frac = f - i0;
            return arr[i0] * (1.0 - frac) + arr[i0 + 1] * frac;
        }
    }

    /** Projected canvas-space guide polylines matching the exact solver silhouette and feature lines. */
    record GuideCurves(
            List<Point2> leftSilhouette,
            List<Point2> rightSilhouette,
            List<Point2> midline,
            List<Point2> eyeLine,
            List<Point2> mouthLine) {}

    private final McpHead3dMesh mesh;
    private final Landmarks landmarks;
    private final double faceR;
    private final double faceH;
    private final double scaleX;
    private final double scaleY;
    private final double neckCanonicalBottomY;
    private final ContourProfile restContour;

    /**
     * Creates a new {@code McpHead3dProjector} instance.
     *
     * @param mesh the mesh
     * @param landmarks the landmarks
     */
    public McpHead3dProjector(final McpHead3dMesh mesh, final Landmarks landmarks) {
        this.mesh = mesh;
        this.landmarks = landmarks;
        this.faceR = Math.max(0.2, mesh.faceHalfWidth());
        this.faceH = Math.max(0.2, mesh.chinY() - mesh.eyeY());
        this.scaleX = landmarks.faceHalfWidth() / faceR;
        this.scaleY = (landmarks.chinY() - landmarks.eyeY()) / faceH;
        this.neckCanonicalBottomY = toCanonicalY(landmarks.neckBaseY());
        this.restContour = McpHead3dContourSupport.extractContour(mesh, 0.0, 0.0, 0.0, landmarks.cameraDistance());
    }

    McpHead3dMesh mesh() {
        return mesh;
    }

    Landmarks landmarks() {
        return landmarks;
    }

    double toCanonicalX(final double canvasX) {
        return (canvasX - landmarks.centerX()) / scaleX;
    }

    double toCanonicalY(final double canvasY) {
        return mesh.eyeY() + (canvasY - landmarks.eyeY()) / scaleY;
    }

    double toCanvasX(final double canonicalX) {
        return landmarks.centerX() + canonicalX * scaleX;
    }

    double toCanvasY(final double canonicalY) {
        return landmarks.eyeY() + (canonicalY - mesh.eyeY()) * scaleY;
    }

    /**
     * Projects canvas-space control points for one anatomical layer at the requested 3D pose.
     *
     * @param restCanvasPoints the rest canvas points
     * @param rawLayer the raw layer
     * @param yawDeg the yaw deg
     * @param pitchDeg the pitch deg
     * @param rollDeg the roll deg
     * @param strength the strength
     * @return the result
     */
    public List<Point2> projectCanvasPoints(
            final List<Point2> restCanvasPoints,
            final String rawLayer,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double strength) {
        final String layer = validateLayer(rawLayer);
        McpHead3dContourSupport.validatePose(yawDeg, pitchDeg, rollDeg, strength);
        if ((Math.abs(yawDeg) < 1e-6 && Math.abs(pitchDeg) < 1e-6 && Math.abs(rollDeg) < 1e-6) || strength == 0.0) {
            return restCanvasPoints;
        }
        final double cam = landmarks.cameraDistance();
        final ContourProfile rotContour = mesh.isBuiltInPreset()
                ? buildStudioContour(yawDeg, pitchDeg)
                : McpHead3dContourSupport.extractContour(mesh, yawDeg, pitchDeg, 0.0, cam);
        final float[] tmp = new float[3];
        final List<Point2> out = new ArrayList<>(restCanvasPoints.size());

        for (Point2 p : restCanvasPoints) {
            final double mx0 = toCanonicalX(p.x());
            final double my0 = toCanonicalY(p.y());
            final double[] projected =
                    switch (layer) {
                        case LAYER_FACE, LAYER_HEAD_MACRO ->
                            projectFacePoint(mx0, my0, rotContour, yawDeg, pitchDeg, cam, tmp);
                        case LAYER_FEATURES -> projectFeaturesPoint(mx0, my0, yawDeg, pitchDeg);
                        case LAYER_NOSE -> projectNosePoint(mx0, my0, yawDeg, pitchDeg);
                        case LAYER_EARS -> projectEarPoint(mx0, my0, yawDeg, pitchDeg);
                        case LAYER_HAIR_FRONT -> projectHairFrontPoint(mx0, my0, yawDeg, pitchDeg);
                        case LAYER_HAIR_SIDE -> projectHairSidePoint(mx0, my0, yawDeg, pitchDeg);
                        case LAYER_HAIR_BACK -> projectHairBackPoint(mx0, my0, yawDeg, pitchDeg);
                        case LAYER_NECK -> projectNeckPoint(mx0, my0, yawDeg, pitchDeg);
                        default -> new double[] {mx0, my0};
                    };
            double px = projected[0];
            double py = projected[1];
            if (Math.abs(rollDeg) > 1e-6 && !LAYER_NECK.equals(layer)) {
                final double[] rolled = applyRoll(px, py, rollDeg);
                px = rolled[0];
                py = rolled[1];
            }
            final double targetCanvasX = toCanvasX(px);
            final double targetCanvasY = toCanvasY(py);
            final double finalX = p.x() + (targetCanvasX - p.x()) * strength;
            final double finalY = p.y() + (targetCanvasY - p.y()) * strength;
            if (!Double.isFinite(finalX) || !Double.isFinite(finalY)) {
                throw new IllegalArgumentException("3D head projection produced non-finite coordinates");
            }
            out.add(new Point2((float) finalX, (float) finalY));
        }
        return List.copyOf(out);
    }

    /**
     * Computes the spherical cross-axis corner tilt angle for a head RotationDeformer bound to
     * Head XY (plus optional direct Z roll). Cardinal axes stay level while diagonal corners tilt
     * naturally ({@code -3.6 deg} on right+up, {@code +4.2 deg} on right+down).
     * @param yawDeg the yaw deg
     * @param pitchDeg the pitch deg
     * @param rollDeg the roll deg
     * @param strength the strength
     * @return the result
     */
    public static float rotationAngleForPose(
            final double yawDeg, final double pitchDeg, final double rollDeg, final double strength) {
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double cornerGain = pn >= 0.0 ? CORNER_ROTATION_UP_DEG : CORNER_ROTATION_DOWN_DEG;
        final double crossTilt = -yn * pn * cornerGain;
        return (float) ((crossTilt + rollDeg) * strength);
    }

    /** Computes canvas-space anatomical guide polylines synchronized with {@link #projectCanvasPoints}. */
    GuideCurves guideCurves(final double yawDeg, final double pitchDeg, final double rollDeg) {
        final double cam = landmarks.cameraDistance();
        final ContourProfile rot = mesh.isBuiltInPreset()
                ? buildStudioContour(yawDeg, pitchDeg)
                : McpHead3dContourSupport.extractContour(mesh, yawDeg, pitchDeg, 0.0, cam);
        final float[] tmp = new float[3];
        final List<Point2> left = new ArrayList<>(GUIDE_SAMPLES + 1);
        final List<Point2> right = new ArrayList<>(GUIDE_SAMPLES + 1);
        final List<Point2> mid = new ArrayList<>(GUIDE_SAMPLES + 1);
        final double spanY = mesh.chinY() - mesh.crownY();

        for (int k = 0; k <= GUIDE_SAMPLES; k++) {
            final double my = mesh.crownY() + ((double) k / GUIDE_SAMPLES) * spanY;
            final double l = rot.sampleLeft(my);
            final double m = rot.sampleMid(my);
            final double r = rot.sampleRight(my);
            final double pyFace = mesh.isBuiltInPreset()
                    ? studioFacePitchY(my, r, yawDeg, pitchDeg)
                    : meshSurfacePitchY(r, my, yawDeg, pitchDeg, cam, tmp);
            final double pyMid = studioFeaturesPitchY(my, 0.0, yawDeg, pitchDeg);
            left.add(toRolledCanvasPoint(l, pyFace, rollDeg));
            right.add(toRolledCanvasPoint(r, pyFace, rollDeg));
            mid.add(toRolledCanvasPoint(m, pyMid, rollDeg));
        }

        final List<Point2> eyeLine = buildFeatureGuide(mesh.eyeY(), yawDeg, pitchDeg, rollDeg);
        final List<Point2> mouthLine = buildFeatureGuide(MOUTH_CANONICAL_Y, yawDeg, pitchDeg, rollDeg);
        return new GuideCurves(
                List.copyOf(left), List.copyOf(right), List.copyOf(mid), List.copyOf(eyeLine), List.copyOf(mouthLine));
    }

    /**
     * Computes key projected 3D landmark diagnostics in canvas coordinates for visual/numeric QA.
     *
     * @param yawDeg the yaw deg
     * @param pitchDeg the pitch deg
     * @param rollDeg the roll deg
     * @return the result
     */
    public Map<String, Object> poseMetrics(final double yawDeg, final double pitchDeg, final double rollDeg) {
        final double cam = landmarks.cameraDistance();
        final ContourProfile rot = mesh.isBuiltInPreset()
                ? buildStudioContour(yawDeg, pitchDeg)
                : McpHead3dContourSupport.extractContour(mesh, yawDeg, pitchDeg, 0.0, cam);

        final double chinCanX = rot.sampleMid(mesh.chinY());
        final double chinCanY = studioFacePitchY(mesh.chinY(), 0.0, yawDeg, pitchDeg);
        final Point2 chinPt = toRolledCanvasPoint(chinCanX, chinCanY, rollDeg);

        final double[] noseCan = projectNosePoint(0.0, 0.26, yawDeg, pitchDeg);
        final Point2 nosePt = toRolledCanvasPoint(noseCan[0], noseCan[1], rollDeg);

        final double eyeRefY = mesh.eyeY();
        final double leftEdgeX = toCanvasX(rot.sampleLeft(eyeRefY));
        final double midEyeX = toCanvasX(rot.sampleMid(eyeRefY));
        final double rightEdgeX = toCanvasX(rot.sampleRight(eyeRefY));
        final double leftHalf = Math.max(1.0, midEyeX - leftEdgeX);
        final double rightHalf = Math.max(1.0, rightEdgeX - midEyeX);
        final double foreshorteningRatio = Math.min(leftHalf, rightHalf) / Math.max(leftHalf, rightHalf);

        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("yawDeg", yawDeg);
        out.put("pitchDeg", pitchDeg);
        out.put("rollDeg", rollDeg);
        out.put(
                "chinCanvas",
                Map.of(
                        "x",
                        McpHead3dContourSupport.round2(chinPt.x()),
                        "y",
                        McpHead3dContourSupport.round2(chinPt.y())));
        out.put(
                "noseCanvas",
                Map.of(
                        "x",
                        McpHead3dContourSupport.round2(nosePt.x()),
                        "y",
                        McpHead3dContourSupport.round2(nosePt.y())));
        out.put("eyeLevelLeftEdgeX", McpHead3dContourSupport.round2(leftEdgeX));
        out.put("eyeLevelMidlineX", McpHead3dContourSupport.round2(midEyeX));
        out.put("eyeLevelRightEdgeX", McpHead3dContourSupport.round2(rightEdgeX));
        out.put("farToNearHalfRatio", McpHead3dContourSupport.round3(foreshorteningRatio));
        return Map.copyOf(out);
    }

    private List<Point2> buildFeatureGuide(
            final double featY, final double yawDeg, final double pitchDeg, final double rollDeg) {
        final double hw = Math.max(0.25, 0.46 * (restContour.sampleRight(featY) - restContour.sampleLeft(featY)));
        final List<Point2> pts = new ArrayList<>(FEATURE_GUIDE_SAMPLES + 1);
        for (int k = 0; k <= FEATURE_GUIDE_SAMPLES; k++) {
            final double mx = -hw + 2.0 * hw * ((double) k / FEATURE_GUIDE_SAMPLES);
            final double[] p = projectFeaturesPoint(mx, featY, yawDeg, pitchDeg);
            pts.add(toRolledCanvasPoint(p[0], p[1], rollDeg));
        }
        return pts;
    }

    private Point2 toRolledCanvasPoint(final double mx, final double my, final double rollDeg) {
        if (Math.abs(rollDeg) <= 1e-6) {
            return new Point2((float) toCanvasX(mx), (float) toCanvasY(my));
        }
        final double[] r = applyRoll(mx, my, rollDeg);
        return new Point2((float) toCanvasX(r[0]), (float) toCanvasY(r[1]));
    }

    private double[] applyRoll(final double mx, final double my, final double rollDeg) {
        final double rad = Math.toRadians(rollDeg);
        final double c = Math.cos(rad);
        final double s = Math.sin(rad);
        final double dy = my - mesh.pivotY();
        return new double[] {c * mx - s * dy, mesh.pivotY() + s * mx + c * dy};
    }

    /**
     * Synthesizes a smooth anime occluding silhouette with the temple-indent -> cheekbone-apple ->
     * jaw-taper S-curve and shifted chin meridian, modulated by the active anime preset archetype.
     */
    private ContourProfile buildStudioContour(final double yawDeg, final double pitchDeg) {
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double ay = Math.abs(yn);
        final double cornerX = 1.0 - CORNER_UP_X_PULL * Math.max(0.0, pn) + CORNER_DOWN_X_PUSH * Math.max(0.0, -pn);

        final double templeScale;
        final double cheekScale;
        final double jawScale;
        if (McpHead3dMesh.PRESET_CHIBI.equals(mesh.sourceLabel())) {
            templeScale = -0.07;
            cheekScale = 0.115;
            jawScale = -0.06;
        } else if (McpHead3dMesh.PRESET_SHARP.equals(mesh.sourceLabel())) {
            templeScale = -0.13;
            cheekScale = 0.06;
            jawScale = -0.13;
        } else {
            templeScale = -0.11;
            cheekScale = 0.085;
            jawScale = -0.10;
        }

        final double minY = mesh.crownY();
        final double maxY = mesh.chinY();
        final double spanY = Math.max(1e-5, maxY - minY);
        final double[] leftX = new double[CONTOUR_SLICES];
        final double[] rightX = new double[CONTOUR_SLICES];
        final double[] midX = new double[CONTOUR_SLICES];

        for (int s = 0; s < CONTOUR_SLICES; s++) {
            final double my = minY + ((double) s / (CONTOUR_SLICES - 1)) * spanY;
            final double bw = Math.max(MIN_HALF_SPAN, 0.5 * (restContour.sampleRight(my) - restContour.sampleLeft(my)));

            final double chinFrac = McpHead3dMesh.smoothstep(mesh.eyeY(), mesh.chinY(), my);
            final double crownFrac = McpHead3dMesh.smoothstep(mesh.eyeY(), mesh.crownY(), my);
            final double midGain = MIDLINE_YAW_GAIN - MIDLINE_CHIN_TAPER * chinFrac - MIDLINE_CROWN_TAPER * crownFrac;
            double m = yn * midGain * cornerX * faceR;

            final double lowerFaceW = McpHead3dMesh.smoothstep(-0.35, 0.25, my);
            final double farBaseShift = (FAR_EDGE_UPPER_SHIFT + FAR_EDGE_LOWER_EXTRA * lowerFaceW) * ay;
            final double templeIndent = templeScale * ay * McpHead3dContourSupport.gauss(my, mesh.eyeY() + 0.02, 0.22);
            final double cheekApple = cheekScale * ay * McpHead3dContourSupport.gauss(my, mesh.eyeY() + 0.44, 0.22);
            final double jawTaper = jawScale * ay * McpHead3dMesh.smoothstep(0.50, mesh.chinY(), my);
            final double widthFactor = 0.45 + 0.55 * (bw / faceR);
            double farEdge = bw + (farBaseShift + templeIndent + cheekApple + jawTaper) * widthFactor;
            double nearEdge = bw
                    + (NEAR_EDGE_SHIFT * ay - NEAR_JAW_TAPER * ay * McpHead3dMesh.smoothstep(0.55, mesh.chinY(), my));

            final double uvChin = (CHIN_UP_WIDTH_GAIN * Math.max(0.0, pn) - CHIN_DOWN_V_TAPER * Math.max(0.0, -pn))
                    * McpHead3dMesh.smoothstep(0.45, mesh.chinY(), my);
            farEdge = Math.max(MIN_HALF_SPAN, farEdge + uvChin);
            nearEdge = Math.max(MIN_HALF_SPAN, nearEdge + uvChin);

            // Converge the lower jawline envelope smoothly around the shifted chin meridian so the
            // chin point never snaps backward or flattens into a horizontal ledge on diagonal tilts.
            final double jawCenter = m * JAW_CENTER_FOLLOW * McpHead3dMesh.smoothstep(0.55, mesh.chinY(), my);
            final double l = jawCenter + (yn >= 0.0 ? -nearEdge : -farEdge);
            final double r = jawCenter + (yn >= 0.0 ? farEdge : nearEdge);
            m = Math.max(l + MIN_HALF_SPAN, Math.min(r - MIN_HALF_SPAN, m));
            leftX[s] = l;
            rightX[s] = r;
            midX[s] = m;
        }
        McpHead3dContourSupport.smooth3(leftX);
        McpHead3dContourSupport.smooth3(rightX);
        McpHead3dContourSupport.smooth3(midX);
        return new ContourProfile(minY, maxY, leftX, rightX, midX);
    }

    /**
     * Maps face skin control points onto the 3D occluding silhouette and shifted chin meridian
     * while preserving exterior warp-cage offsets rigidly beyond the silhouette boundary.
     */
    private double[] projectFacePoint(
            final double mx0,
            final double my0,
            final ContourProfile rotContour,
            final double yawDeg,
            final double pitchDeg,
            final double cam,
            final float[] tmp) {
        final double py = mesh.isBuiltInPreset()
                ? studioFacePitchY(my0, mx0, yawDeg, pitchDeg)
                : meshSurfacePitchY(mx0, my0, yawDeg, pitchDeg, cam, tmp);

        final double bL = restContour.sampleLeft(my0);
        final double bM = restContour.sampleMid(my0);
        final double bR = restContour.sampleRight(my0);
        final double rL = rotContour.sampleLeft(my0);
        final double rM = rotContour.sampleMid(my0);
        final double rR = rotContour.sampleRight(my0);

        final double px;
        if (mx0 >= bM) {
            final double bSpan = Math.max(MIN_HALF_SPAN, bR - bM);
            final double s = (mx0 - bM) / bSpan;
            px = s <= 1.0 ? rM + (rR - rM) * s : rR + (mx0 - bR);
        } else {
            final double bSpan = Math.max(MIN_HALF_SPAN, bM - bL);
            final double s = (bM - mx0) / bSpan;
            px = s <= 1.0 ? rM - (rM - rL) * s : rL + (mx0 - bL);
        }
        return new double[] {px, py};
    }

    /**
     * Applies C1-smooth, analytically fold-free frontal perspective to eyes, brows, and mouth so
     * the near eye stays compact (~0.85x) while sweeping across the face to expose near cheek skin,
     * and the far eye foreshortens cleanly (~0.58x) without ever folding.
     */
    private double[] projectFeaturesPoint(
            final double mx0, final double my0, final double yawDeg, final double pitchDeg) {
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double cornerX = 1.0 - 0.11 * Math.max(0.0, pn) + 0.14 * Math.max(0.0, -pn);
        final double ye = Math.max(-1.35, Math.min(1.35, yn * cornerX));
        final double aye = Math.abs(ye);

        final double mouthW = McpHead3dMesh.smoothstep(mesh.eyeY(), MOUTH_CANONICAL_Y, my0);
        final double c0 = 1.0 - (FEATURE_CENTER_COMPRESS - FEATURE_MOUTH_COMPRESS_RELIEF * mouthW) * Math.min(1.2, aye);
        final double c1 = FEATURE_PERSP_SLOPE * ye;
        final double shift0 = (MIDLINE_YAW_GAIN - 0.02 * mouthW) * ye;

        final double u = mx0 / faceR;
        final double ux;
        if (Math.abs(u) <= 1.0) {
            ux = shift0 + c0 * u - 0.5 * c1 * u * u;
        } else if (u > 1.0) {
            final double slope = Math.max(FEATURE_EXTERIOR_MIN_SLOPE, Math.max(FEATURE_MIN_SLOPE, c0 - c1));
            ux = (shift0 + c0 - 0.5 * c1) + slope * (u - 1.0);
        } else {
            final double slope = Math.max(FEATURE_EXTERIOR_MIN_SLOPE, Math.max(FEATURE_MIN_SLOPE, c0 + c1));
            ux = (shift0 - c0 - 0.5 * c1) + slope * (u + 1.0);
        }
        final double py = studioFeaturesPitchY(my0, mx0, yawDeg, pitchDeg);
        return new double[] {ux * faceR, py};
    }

    private double[] projectNosePoint(final double mx0, final double my0, final double yawDeg, final double pitchDeg) {
        final double[] base = projectFeaturesPoint(mx0, my0, yawDeg, pitchDeg);
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double cornerX = 1.0 - 0.10 * Math.max(0.0, pn) + 0.08 * Math.max(0.0, -pn);
        final double px = base[0] + yn * cornerX * NOSE_EXTRA_YAW_GAIN * faceR;
        final double dy = (pn >= 0.0 ? -NOSE_PITCH_UP_GAIN * pn : NOSE_PITCH_DOWN_GAIN * (-pn)) * faceH;
        final double u = Math.max(-1.0, Math.min(1.0, mx0 / faceR));
        final double arch = -0.02 * pn * (1.0 - u * u) * faceH;
        return new double[] {px, my0 + dy + arch};
    }

    private double[] projectEarPoint(final double mx0, final double my0, final double yawDeg, final double pitchDeg) {
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double ay = Math.abs(yn);
        final double sy = Math.signum(yn);
        // Smoothly interpolate across the midline so high-res shared ear warps stay fold-free.
        final double signedX = mx0 * (sy == 0.0 ? 1.0 : sy);
        final double farW =
                McpHead3dMesh.smoothstep(-EAR_MIDLINE_BLEND_HALF * faceR, EAR_MIDLINE_BLEND_HALF * faceR, signedX);
        final double rimW = McpHead3dMesh.smoothstep(0.65 * faceR, 1.15 * faceR, Math.abs(mx0));
        final double nearDx = EAR_NEAR_FOLLOW * ay * faceR;
        final double farDx = -(EAR_FAR_CENTER_SHIFT + EAR_FAR_RIM_TUCK * rimW) * ay * faceR;
        final double dx = sy * (nearDx * (1.0 - farW) + farDx * farW);
        final double dy = (pn >= 0.0 ? -EAR_PITCH_UP_GAIN * pn : EAR_PITCH_DOWN_GAIN * (-pn)) * faceH;
        return new double[] {mx0 + dx, my0 + dy};
    }

    private double[] projectHairFrontPoint(
            final double mx0, final double my0, final double yawDeg, final double pitchDeg) {
        return projectHairDomePoint(mx0, my0, yawDeg, pitchDeg, false);
    }

    private double[] projectHairSidePoint(
            final double mx0, final double my0, final double yawDeg, final double pitchDeg) {
        return projectHairDomePoint(mx0, my0, yawDeg, pitchDeg, true);
    }

    /**
     * Projects front bangs and cheek-framing side hair as one cohesive 3D spherical hair dome so
     * bangs and side locks wrap tightly around the face without splitting into detached curtains.
     */
    private double[] projectHairDomePoint(
            final double mx0, final double my0, final double yawDeg, final double pitchDeg, final boolean sideStrand) {
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double cornerX =
                1.0 - HAIR_DOME_CORNER_UP_PULL * Math.max(0.0, pn) + HAIR_DOME_CORNER_DOWN_PUSH * Math.max(0.0, -pn);
        final double ye = yn * cornerX;
        final double sy = Math.signum(ye);
        final double ay = Math.abs(ye);
        final double signedU = (mx0 * (sy == 0.0 ? 1.0 : sy)) / faceR;

        final double tipW = McpHead3dMesh.smoothstep(mesh.crownY() + 0.05, mesh.eyeY() + 0.25, my0);
        final double sideT = McpHead3dMesh.smoothstep(-1.05, 1.05, signedU);
        // Anchor outer temple silhouette beyond -0.75 R so side hair seals the temple while cheek locks sweep.
        final double outerBackDamp = McpHead3dMesh.smoothstep(-1.35, -0.75, signedU);
        final double crownYaw = (HAIR_DOME_CROWN_NEAR_YAW * (1.0 - sideT) + HAIR_DOME_CROWN_FAR_YAW * sideT)
                * (0.25 + 0.75 * outerBackDamp);
        double tipYaw = (HAIR_DOME_TIP_NEAR_YAW * (1.0 - sideT) + HAIR_DOME_TIP_FAR_YAW * sideT)
                * (0.20 + 0.80 * outerBackDamp);
        if (sideStrand) {
            tipYaw *= HAIR_DOME_SIDE_SCALE;
        }
        final double yawGain = crownYaw * (1.0 - tipW) + tipYaw * tipW;
        final double rawDx = sy * yawGain * ay * faceR;

        final double rawDy;
        if (pn >= 0.0) {
            rawDy = (HAIR_DOME_UP_CROWN_DROP * (1.0 - tipW) - HAIR_DOME_UP_TIP_LIFT * tipW) * pn * faceH;
        } else {
            rawDy = (HAIR_DOME_DOWN_CROWN_DROP * (1.0 - tipW) + HAIR_DOME_DOWN_TIP_DROP * tipW) * (-pn) * faceH;
        }
        final double u = Math.max(-1.2, Math.min(1.2, mx0 / faceR));
        final double arch = -HAIR_DOME_ARCH_GAIN * pn * (1.0 - Math.min(1.0, u * u)) * faceH;

        final double belowChin = Math.max(0.0, my0 - mesh.chinY());
        final double damp = 1.0 / (1.0 + (sideStrand ? HAIR_SIDE_GRAVITY_DAMP : HAIR_FRONT_GRAVITY_DAMP) * belowChin);
        return new double[] {mx0 + rawDx * damp, my0 + (rawDy + arch) * damp};
    }

    private double[] projectHairBackPoint(
            final double mx0, final double my0, final double yawDeg, final double pitchDeg) {
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double sy = Math.signum(yn);
        final double signedU = (mx0 * (sy == 0.0 ? 1.0 : sy)) / faceR;

        // Sweep back hair and ribbons cohesively from crown to hem without shearing ribbons off the hair mass.
        final double lowerW = McpHead3dMesh.smoothstep(mesh.crownY() + 0.25, mesh.chinY() + 1.80, my0);
        final double farSideW = McpHead3dMesh.smoothstep(-1.0, 1.0, signedU);
        final double crownYaw = HAIR_BACK_CROWN_NEAR_YAW * (1.0 - farSideW) + HAIR_BACK_CROWN_FAR_YAW * farSideW;
        final double lowerYaw = HAIR_BACK_LOWER_NEAR_YAW * (1.0 - farSideW) + HAIR_BACK_LOWER_FAR_YAW * farSideW;
        double dx = yn * (crownYaw * (1.0 - lowerW) + lowerYaw * lowerW) * faceR;

        final double dy;
        if (pn >= 0.0) {
            dy = (HAIR_BACK_UP_CROWN_DROP * (1.0 - lowerW) + HAIR_BACK_UP_LOWER_DROP * lowerW) * pn * faceH;
        } else {
            final double crownDrop = HAIR_BACK_DOWN_CROWN_DROP + HAIR_BACK_DOWN_CORNER_CROWN_EXTRA * Math.abs(yn);
            dy = (crownDrop * (1.0 - lowerW) + HAIR_BACK_DOWN_LOWER_LIFT * lowerW) * (-pn) * faceH;
            dx -= mx0 * HAIR_BACK_DOWN_NARROW * lowerW * (-pn);
        }
        final double belowShoulder = Math.max(0.0, my0 - neckCanonicalBottomY - 2.0);
        final double gravityDamp = 1.0 / (1.0 + 0.10 * belowShoulder);
        return new double[] {mx0 + dx * gravityDamp, my0 + dy * gravityDamp};
    }

    private double[] projectNeckPoint(final double mx0, final double my0, final double yawDeg, final double pitchDeg) {
        // Collar base at neckCanonicalBottomY stays 100% pinned; upper neck stretches cleanly under raised chin.
        final double upperW = 1.0 - McpHead3dMesh.smoothstep(mesh.chinY() - 0.15, neckCanonicalBottomY, my0);
        if (upperW <= 0.0) {
            return new double[] {mx0, my0};
        }
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double up = Math.max(0.0, pn);
        final double dx = (yn * NECK_PURE_YAW_LEAN + yn * up * NECK_UP_DIAGONAL_LEAN) * upperW * faceR
                + mx0 * NECK_UP_WIDTH_SUPPORT * up * upperW;
        final double dy = -NECK_UP_STRETCH * up * upperW * faceH;
        return new double[] {mx0 + dx, my0 + dy};
    }

    private double studioFacePitchY(final double my0, final double mx0, final double yawDeg, final double pitchDeg) {
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double u = Math.max(-1.2, Math.min(1.2, mx0 / faceR));
        final double arch = -0.40 * FEATURE_ARCH_GAIN * pn * (1.0 - Math.min(1.0, u * u)) * faceH;
        final double dy;
        if (pn >= 0.0) {
            // Looking UP compresses face height to ~0.83x: forehead drops down while jaw/chin lift up.
            final double tTop = McpHead3dMesh.smoothstep(mesh.eyeY(), mesh.crownY(), my0);
            dy = (0.14 * tTop - 0.16 * (1.0 - tTop)) * pn * faceH;
        } else {
            final double tBot = McpHead3dMesh.smoothstep(mesh.crownY(), mesh.chinY(), my0);
            dy = (0.22 - 0.04 * tBot) * (-pn) * faceH;
        }
        return my0 + dy + arch;
    }

    private double studioFeaturesPitchY(
            final double my0, final double mx0, final double yawDeg, final double pitchDeg) {
        final double yn = yawDeg / DEFAULT_YAW_DEG;
        final double pn = pitchDeg / DEFAULT_PITCH_DEG;
        final double u = Math.max(-1.2, Math.min(1.2, mx0 / faceR));
        final double arch = -FEATURE_ARCH_GAIN * pn * (1.0 - Math.min(1.0, u * u)) * faceH;
        final double mouthW = McpHead3dMesh.smoothstep(mesh.eyeY(), MOUTH_CANONICAL_Y, my0);
        final double dy = pn >= 0.0 ? -(0.22 + 0.10 * mouthW) * pn * faceH : (0.30 - 0.03 * mouthW) * (-pn) * faceH;
        final double cornerY = pn < 0.0 ? 0.07 * Math.abs(yn) * (-pn) * faceH : -0.02 * Math.abs(yn) * pn * faceH;
        return my0 + dy + cornerY + arch;
    }

    private double meshSurfacePitchY(
            final double mx0,
            final double my0,
            final double yawDeg,
            final double pitchDeg,
            final double cam,
            final float[] tmp) {
        final double z0 = mesh.sampleFrontDepth(mx0, my0);
        McpHead3dMesh.projectPoint(mx0, my0, z0, mesh.pivotY(), mesh.pivotZ(), yawDeg, pitchDeg, 0.0, cam, tmp, 0);
        return tmp[1];
    }

    /**
     * Normalizes and validates a head-3D contour layer name.
     *
     * @param rawLayer raw layer identifier
     * @return canonical layer name
     */
    public static String validateLayer(final String rawLayer) {
        return McpHead3dContourSupport.validateLayer(rawLayer);
    }
}
