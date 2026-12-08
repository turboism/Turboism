package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Projects 2D Live2D deformer control cages through an aligned 3D anime head-and-neck reference
 * mesh using occluding silhouette contours and anatomical depth layers.
 */
final class McpHead3dProjector {

    static final String LAYER_FACE = "face";
    static final String LAYER_FEATURES = "features";
    static final String LAYER_NOSE = "nose";
    static final String LAYER_EARS = "ears";
    static final String LAYER_HAIR_FRONT = "hair_front";
    static final String LAYER_HAIR_SIDE = "hair_side";
    static final String LAYER_HAIR_BACK = "hair_back";
    static final String LAYER_NECK = "neck";
    static final String LAYER_HEAD_MACRO = "head_macro";
    static final String LAYER_HEAD_ROTATION = "head_rotation";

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
    static final double DEFAULT_YAW_DEG = 20.0;
    static final double DEFAULT_PITCH_DEG = 16.0;
    static final double DEFAULT_ROLL_DEG = 14.0;
    private static final double FACE_MASK_MIN_Z = -0.05;

    private static final int CONTOUR_SLICES = 96;
    private static final double MIN_HALF_SPAN = 0.08;
    private static final double DEFAULT_NECK_BELOW_CHIN_RATIO = 0.60;
    private static final double FEATURES_PARALLAX_BOOST = 0.08;
    private static final double NOSE_Z_OFFSET = 0.24;
    private static final double EAR_Z_DEPTH = -0.10;
    private static final double EAR_FAR_TUCK_SCALE = 0.65;
    private static final double HAIR_FRONT_Z_OFFSET = 0.16;
    private static final double HAIR_SIDE_Z_DEPTH = 0.38;
    private static final double HAIR_BACK_CROWN_Z = -0.05;
    private static final double HAIR_BACK_LOWER_Z = -0.58;
    private static final double HAIR_BACK_PITCH_DAMP = 0.30;
    private static final double NECK_Z_DEPTH = -0.12;
    private static final double ROTATION_YAW_ROCK_RATIO = 0.14;
    private static final double MAX_ANGLE_DEG = 60.0;

    /** Canvas-space anatomical alignment anchoring a canonical 3D head mesh onto a 2D character. */
    record Landmarks(
            double centerX, double faceHalfWidth, double eyeY, double chinY, double neckBaseY, double cameraDistance) {
        Landmarks {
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

        static Landmarks parse(final Object raw) {
            if (!(raw instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException("headReference requires landmarks object");
            }
            final double cx = requiredFinite(m, "centerX");
            final double halfW = requiredFinite(m, "faceHalfWidth");
            final double eyeY = requiredFinite(m, "eyeY");
            final double chinY = requiredFinite(m, "chinY");
            final double faceH = chinY - eyeY;
            final double neckBaseY = optionalFinite(m, "neckBaseY", chinY + faceH * DEFAULT_NECK_BELOW_CHIN_RATIO);
            final double cam = optionalFinite(m, "cameraDistance", DEFAULT_CAMERA_DISTANCE);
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

    private final McpHead3dMesh mesh;
    private final Landmarks landmarks;
    private final double scaleX;
    private final double scaleY;
    private final double neckCanonicalBottomY;
    private final ContourProfile restContour;

    McpHead3dProjector(final McpHead3dMesh mesh, final Landmarks landmarks) {
        this.mesh = mesh;
        this.landmarks = landmarks;
        this.scaleX = landmarks.faceHalfWidth() / Math.max(0.2, mesh.faceHalfWidth());
        this.scaleY = (landmarks.chinY() - landmarks.eyeY()) / Math.max(0.2, mesh.chinY() - mesh.eyeY());
        this.neckCanonicalBottomY = toCanonicalY(landmarks.neckBaseY());
        this.restContour = extractContour(mesh, 0.0, 0.0, 0.0, landmarks.cameraDistance());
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

    /** Projects canvas-space control points for one anatomical layer at the requested 3D pose. */
    List<Point2> projectCanvasPoints(
            final List<Point2> restCanvasPoints,
            final String rawLayer,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double strength) {
        final String layer = validateLayer(rawLayer);
        if (!Double.isFinite(yawDeg)
                || !Double.isFinite(pitchDeg)
                || !Double.isFinite(rollDeg)
                || Math.abs(yawDeg) > MAX_ANGLE_DEG
                || Math.abs(pitchDeg) > MAX_ANGLE_DEG
                || Math.abs(rollDeg) > MAX_ANGLE_DEG) {
            throw new IllegalArgumentException(
                    "3D head pose angles must be within [-" + MAX_ANGLE_DEG + ", " + MAX_ANGLE_DEG + "]");
        }
        if (!Double.isFinite(strength) || strength < 0.0 || strength > 2.0) {
            throw new IllegalArgumentException("strength must be in [0, 2]");
        }
        if (Math.abs(yawDeg) < 1e-6 && Math.abs(pitchDeg) < 1e-6 && Math.abs(rollDeg) < 1e-6 || strength == 0.0) {
            return restCanvasPoints;
        }
        final double cam = landmarks.cameraDistance();
        final ContourProfile rotContour = extractContour(mesh, yawDeg, pitchDeg, rollDeg, cam);
        final float[] tmp = new float[3];
        final List<Point2> out = new ArrayList<>(restCanvasPoints.size());

        for (Point2 p : restCanvasPoints) {
            final double mx0 = toCanonicalX(p.x());
            final double my0 = toCanonicalY(p.y());
            final double[] projected =
                    switch (layer) {
                        case LAYER_FACE, LAYER_HEAD_MACRO ->
                            projectFaceContourPoint(mx0, my0, rotContour, yawDeg, pitchDeg, rollDeg, cam, 0.0, tmp);
                        case LAYER_FEATURES ->
                            projectFaceContourPoint(
                                    mx0, my0, rotContour, yawDeg, pitchDeg, rollDeg, cam, FEATURES_PARALLAX_BOOST, tmp);
                        case LAYER_NOSE ->
                            projectSurfacePoint(
                                    mx0,
                                    my0,
                                    mesh.sampleFrontDepth(mx0, my0) + NOSE_Z_OFFSET,
                                    rotContour,
                                    yawDeg,
                                    pitchDeg,
                                    rollDeg,
                                    cam,
                                    true,
                                    tmp);
                        case LAYER_EARS -> projectEarPoint(mx0, my0, yawDeg, pitchDeg, rollDeg, cam, tmp);
                        case LAYER_HAIR_FRONT ->
                            projectHairFrontPoint(mx0, my0, rotContour, yawDeg, pitchDeg, rollDeg, cam, tmp);
                        case LAYER_HAIR_SIDE -> projectHairSidePoint(mx0, my0, yawDeg, pitchDeg, rollDeg, cam, tmp);
                        case LAYER_HAIR_BACK -> projectHairBackPoint(mx0, my0, yawDeg, pitchDeg, rollDeg, cam, tmp);
                        case LAYER_NECK -> projectNeckPoint(mx0, my0, yawDeg, pitchDeg, rollDeg, cam, tmp);
                        default -> new double[] {mx0, my0};
                    };
            final double targetCanvasX = toCanvasX(projected[0]);
            final double targetCanvasY = toCanvasY(projected[1]);
            final double finalX = p.x() + (targetCanvasX - p.x()) * strength;
            final double finalY = p.y() + (targetCanvasY - p.y()) * strength;
            if (!Double.isFinite(finalX) || !Double.isFinite(finalY)) {
                throw new IllegalArgumentException("3D head projection produced non-finite coordinates");
            }
            out.add(new Point2((float) finalX, (float) finalY));
        }
        return List.copyOf(out);
    }

    /** Computes a subtle natural head rock angle for a RotationDeformer bound to Head XY. */
    static float rotationAngleForPose(final double yawDeg, final double strength) {
        return (float) (yawDeg * ROTATION_YAW_ROCK_RATIO * strength);
    }

    /** Computes key projected 3D landmark diagnostics in canvas coordinates for visual/numeric QA. */
    Map<String, Object> poseMetrics(final double yawDeg, final double pitchDeg, final double rollDeg) {
        final double cam = landmarks.cameraDistance();
        final ContourProfile rot = extractContour(mesh, yawDeg, pitchDeg, rollDeg, cam);
        final float[] tmp = new float[3];
        McpHead3dMesh.projectPoint(
                0.0,
                mesh.chinY(),
                mesh.sampleFrontDepth(0.0, mesh.chinY()),
                mesh.pivotY(),
                mesh.pivotZ(),
                yawDeg,
                pitchDeg,
                rollDeg,
                cam,
                tmp,
                0);
        final double chinX = toCanvasX(tmp[0]);
        final double chinY = toCanvasY(tmp[1]);

        McpHead3dMesh.projectPoint(
                0.0,
                0.26,
                mesh.sampleFrontDepth(0.0, 0.26) + NOSE_Z_OFFSET * 0.5,
                mesh.pivotY(),
                mesh.pivotZ(),
                yawDeg,
                pitchDeg,
                rollDeg,
                cam,
                tmp,
                0);
        final double noseX = toCanvasX(tmp[0]);
        final double noseY = toCanvasY(tmp[1]);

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
        out.put("chinCanvas", Map.of("x", round2(chinX), "y", round2(chinY)));
        out.put("noseCanvas", Map.of("x", round2(noseX), "y", round2(noseY)));
        out.put("eyeLevelLeftEdgeX", round2(leftEdgeX));
        out.put("eyeLevelMidlineX", round2(midEyeX));
        out.put("eyeLevelRightEdgeX", round2(rightEdgeX));
        out.put("farToNearHalfRatio", round3(foreshorteningRatio));
        return Map.copyOf(out);
    }

    /**
     * Maps front-view face/feature coordinates onto the rotated 3D occluding silhouette and curved
     * facial midline so the cheek contour follows the true 3D horizon without ever folding.
     */
    private double[] projectFaceContourPoint(
            final double mx0,
            final double my0,
            final ContourProfile rotContour,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam,
            final double forwardBoost,
            final float[] tmp) {
        final double z0 = mesh.sampleFrontDepth(mx0, my0) + forwardBoost;
        McpHead3dMesh.projectPoint(mx0, my0, z0, mesh.pivotY(), mesh.pivotZ(), yawDeg, pitchDeg, rollDeg, cam, tmp, 0);
        final double pySurf = tmp[1];

        final double bL = restContour.sampleLeft(my0);
        final double bM = restContour.sampleMid(my0);
        final double bR = restContour.sampleRight(my0);
        final double rL = rotContour.sampleLeft(pySurf);
        final double rM = rotContour.sampleMid(pySurf);
        final double rR = rotContour.sampleRight(pySurf);

        final double bRightSpan = Math.max(MIN_HALF_SPAN, bR - bM);
        final double bLeftSpan = Math.max(MIN_HALF_SPAN, bM - bL);
        final double rRightSpan = Math.max(MIN_HALF_SPAN, rR - rM);
        final double rLeftSpan = Math.max(MIN_HALF_SPAN, rM - rL);

        final double px;
        if (mx0 >= bM) {
            final double s = (mx0 - bM) / bRightSpan;
            if (s <= 1.0) {
                // Blend 3D surface parallax on interior features while anchoring s=1 cleanly on the 3D occluding
                // contour.
                final double contourX = rM + rRightSpan * s;
                final double boostShift = forwardBoost > 0.0 ? (tmp[0] - contourX) * 0.35 * (1.0 - s * s) : 0.0;
                px = Math.min(rR, Math.max(rM, contourX + boostShift));
            } else {
                // Preserve exterior warp-cage offset rigidly beyond the silhouette to avoid corner blowup near the chin
                // tip.
                px = rR + (mx0 - bR);
            }
        } else {
            final double s = (bM - mx0) / bLeftSpan;
            if (s <= 1.0) {
                final double contourX = rM - rLeftSpan * s;
                final double boostShift = forwardBoost > 0.0 ? (tmp[0] - contourX) * 0.35 * (1.0 - s * s) : 0.0;
                px = Math.max(rL, Math.min(rM, contourX + boostShift));
            } else {
                px = rL + (mx0 - bL);
            }
        }
        return new double[] {px, pySurf};
    }

    private double[] projectSurfacePoint(
            final double mx0,
            final double my0,
            final double z0,
            final ContourProfile rotContour,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam,
            final boolean clampInsideContour,
            final float[] tmp) {
        McpHead3dMesh.projectPoint(mx0, my0, z0, mesh.pivotY(), mesh.pivotZ(), yawDeg, pitchDeg, rollDeg, cam, tmp, 0);
        double px = tmp[0];
        final double py = tmp[1];
        if (clampInsideContour) {
            final double margin = 0.08;
            final double minX = rotContour.sampleLeft(py) + margin;
            final double maxX = rotContour.sampleRight(py) - margin;
            if (minX < maxX) {
                px = Math.max(minX, Math.min(maxX, px));
            }
        }
        return new double[] {px, py};
    }

    private double[] projectEarPoint(
            final double mx0,
            final double my0,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam,
            final float[] tmp) {
        McpHead3dMesh.projectPoint(
                mx0, my0, EAR_Z_DEPTH, mesh.pivotY(), mesh.pivotZ(), yawDeg, pitchDeg, rollDeg, cam, tmp, 0);
        double px = tmp[0];
        final double py = tmp[1];
        // Tuck the far-side ear smoothly behind the rotated cheek silhouette.
        if (mx0 * yawDeg > 0.0) {
            final double yawRatio = Math.min(1.0, Math.abs(yawDeg) / 30.0);
            final double factor = 1.0 - (1.0 - EAR_FAR_TUCK_SCALE) * yawRatio;
            px *= factor;
        }
        return new double[] {px, py};
    }

    private double[] projectHairFrontPoint(
            final double mx0,
            final double my0,
            final ContourProfile rotContour,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam,
            final float[] tmp) {
        final double[] base =
                projectFaceContourPoint(mx0, my0, rotContour, yawDeg, pitchDeg, rollDeg, cam, HAIR_FRONT_Z_OFFSET, tmp);
        // Damp vertical motion smoothly for long side bangs hanging below chin level.
        if (my0 > mesh.chinY()) {
            final double below = my0 - mesh.chinY();
            final double damp = 1.0 / (1.0 + 0.65 * below);
            return new double[] {mx0 + (base[0] - mx0) * damp, my0 + (base[1] - my0) * damp};
        }
        return base;
    }

    private double[] projectHairSidePoint(
            final double mx0,
            final double my0,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam,
            final float[] tmp) {
        McpHead3dMesh.projectPoint(
                mx0, my0, HAIR_SIDE_Z_DEPTH, mesh.pivotY(), mesh.pivotZ(), yawDeg, pitchDeg, rollDeg, cam, tmp, 0);
        final double below = Math.max(0.0, my0 - mesh.chinY());
        final double damp = 1.0 / (1.0 + 0.75 * below);
        return new double[] {mx0 + (tmp[0] - mx0) * damp, my0 + (tmp[1] - my0) * damp};
    }

    private double[] projectHairBackPoint(
            final double mx0,
            final double my0,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam,
            final float[] tmp) {
        // Crown stays close to skull center so looking down never balloons back hair upward.
        final double lowerWeight = McpHead3dMesh.smoothstep(-0.35, 0.55, my0);
        final double z = HAIR_BACK_CROWN_Z * (1.0 - lowerWeight) + HAIR_BACK_LOWER_Z * lowerWeight;
        McpHead3dMesh.projectPoint(mx0, my0, z, mesh.pivotY(), mesh.pivotZ(), yawDeg, pitchDeg, rollDeg, cam, tmp, 0);

        final double belowShoulder = Math.max(0.0, my0 - neckCanonicalBottomY);
        final double gravityDamp = 1.0 / (1.0 + 0.35 * belowShoulder);
        final double dx = (tmp[0] - mx0) * gravityDamp;
        double dy = (tmp[1] - my0) * (1.0 - lowerWeight * (1.0 - HAIR_BACK_PITCH_DAMP)) * gravityDamp;
        // Never lift the crown above the rotated cranium when pitching downward.
        if (pitchDeg < 0.0 && my0 < 0.0 && dy < 0.0) {
            dy *= 0.20;
        }
        return new double[] {mx0 + dx, my0 + dy};
    }

    private double[] projectNeckPoint(
            final double mx0,
            final double my0,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam,
            final float[] tmp) {
        // Upper neck rotates with the exact head-neck joint; collarbone base stays 100% pinned.
        final double upperNeckY = mesh.pivotY();
        final double w = 1.0 - McpHead3dMesh.smoothstep(upperNeckY, neckCanonicalBottomY, my0);
        if (w <= 0.0) {
            return new double[] {mx0, my0};
        }
        McpHead3dMesh.projectPoint(
                mx0,
                my0,
                NECK_Z_DEPTH,
                mesh.pivotY(),
                mesh.pivotZ(),
                yawDeg * w,
                pitchDeg * w,
                rollDeg * w,
                cam,
                tmp,
                0);
        return new double[] {tmp[0], tmp[1]};
    }

    /** Extracts smooth left/right occluding silhouette edges and facial midline from a rotated 3D mesh. */
    static ContourProfile extractContour(
            final McpHead3dMesh mesh,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam) {
        final float[] proj = mesh.projectVertices(yawDeg, pitchDeg, rollDeg, cam);
        final int n = mesh.vertexCount();
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            if (mesh.region(i) != McpHead3dMesh.REGION_HEAD) continue;
            final double y = proj[i * 3 + 1];
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        if (!Double.isFinite(minY) || maxY <= minY) {
            minY = mesh.crownY();
            maxY = mesh.chinY();
        }
        final double[] leftX = new double[CONTOUR_SLICES];
        final double[] rightX = new double[CONTOUR_SLICES];
        final double[] midX = new double[CONTOUR_SLICES];
        final double[] midBestZ = new double[CONTOUR_SLICES];
        Arrays.fill(leftX, Double.POSITIVE_INFINITY);
        Arrays.fill(rightX, Double.NEGATIVE_INFINITY);
        Arrays.fill(midX, Double.NaN);
        Arrays.fill(midBestZ, Double.NEGATIVE_INFINITY);

        final double spanY = Math.max(1e-5, maxY - minY);
        final int[] tris = mesh.triangles();
        for (int t = 0; t + 2 < tris.length; t += 3) {
            final int ia = tris[t];
            final int ib = tris[t + 1];
            final int ic = tris[t + 2];
            if (mesh.region(ia) != McpHead3dMesh.REGION_HEAD
                    || mesh.region(ib) != McpHead3dMesh.REGION_HEAD
                    || mesh.region(ic) != McpHead3dMesh.REGION_HEAD) {
                continue;
            }
            // Exclude back-of-cranium occiput triangles so the face-mask silhouette ends cleanly at the jaw/ear plane.
            if (mesh.vz(ia) < FACE_MASK_MIN_Z || mesh.vz(ib) < FACE_MASK_MIN_Z || mesh.vz(ic) < FACE_MASK_MIN_Z) {
                continue;
            }
            sampleEdge(proj, ia, ib, minY, spanY, leftX, rightX);
            sampleEdge(proj, ib, ic, minY, spanY, leftX, rightX);
            sampleEdge(proj, ic, ia, minY, spanY, leftX, rightX);
        }

        // Fill midline from explicit midline polyline when present, or frontmost near-center vertices for custom
        // meshes.
        final int[] midline = mesh.midlineIndices();
        if (midline.length >= 2) {
            for (int k = 0; k + 1 < midline.length; k++) {
                final int a = midline[k];
                final int b = midline[k + 1];
                sampleMidlineSegment(proj, a, b, minY, spanY, midX, midBestZ);
            }
        } else {
            for (int i = 0; i < n; i++) {
                if (mesh.region(i) != McpHead3dMesh.REGION_HEAD) continue;
                if (Math.abs(mesh.vx(i)) <= 0.12 && mesh.vz(i) > 0.0) {
                    final double y = proj[i * 3 + 1];
                    final int s = clampSlice((int) Math.round(((y - minY) / spanY) * (CONTOUR_SLICES - 1)));
                    final double z = proj[i * 3 + 2];
                    if (z > midBestZ[s]) {
                        midBestZ[s] = z;
                        midX[s] = proj[i * 3];
                    }
                }
            }
        }

        fillMissingSlices(leftX, -0.1);
        fillMissingSlices(rightX, 0.1);
        for (int s = 0; s < CONTOUR_SLICES; s++) {
            if (!Double.isFinite(midX[s])) {
                midX[s] = 0.5 * (leftX[s] + rightX[s]);
            }
            // Keep midline strictly inside the silhouette bounds with safe span.
            final double margin = Math.min(0.05, (rightX[s] - leftX[s]) * 0.15);
            midX[s] = Math.max(leftX[s] + margin, Math.min(rightX[s] - margin, midX[s]));
        }
        smooth3(leftX);
        smooth3(rightX);
        smooth3(midX);
        return new ContourProfile(minY, maxY, leftX, rightX, midX);
    }

    private static void sampleEdge(
            final float[] proj,
            final int ia,
            final int ib,
            final double minY,
            final double spanY,
            final double[] leftX,
            final double[] rightX) {
        final double ax = proj[ia * 3];
        final double ay = proj[ia * 3 + 1];
        final double bx = proj[ib * 3];
        final double by = proj[ib * 3 + 1];
        final int s0 = clampSlice((int) Math.floor(((Math.min(ay, by) - minY) / spanY) * (CONTOUR_SLICES - 1)));
        final int s1 = clampSlice((int) Math.ceil(((Math.max(ay, by) - minY) / spanY) * (CONTOUR_SLICES - 1)));
        final double dy = by - ay;
        for (int s = s0; s <= s1; s++) {
            final double sy = minY + ((double) s / (CONTOUR_SLICES - 1)) * spanY;
            final double t = Math.abs(dy) < 1e-6 ? 0.5 : Math.max(0.0, Math.min(1.0, (sy - ay) / dy));
            final double x = ax + (bx - ax) * t;
            if (x < leftX[s]) leftX[s] = x;
            if (x > rightX[s]) rightX[s] = x;
        }
    }

    private static void sampleMidlineSegment(
            final float[] proj,
            final int ia,
            final int ib,
            final double minY,
            final double spanY,
            final double[] midX,
            final double[] midBestZ) {
        final double ax = proj[ia * 3];
        final double ay = proj[ia * 3 + 1];
        final double az = proj[ia * 3 + 2];
        final double bx = proj[ib * 3];
        final double by = proj[ib * 3 + 1];
        final double bz = proj[ib * 3 + 2];
        final int s0 = clampSlice((int) Math.floor(((Math.min(ay, by) - minY) / spanY) * (CONTOUR_SLICES - 1)));
        final int s1 = clampSlice((int) Math.ceil(((Math.max(ay, by) - minY) / spanY) * (CONTOUR_SLICES - 1)));
        final double dy = by - ay;
        for (int s = s0; s <= s1; s++) {
            final double sy = minY + ((double) s / (CONTOUR_SLICES - 1)) * spanY;
            final double t = Math.abs(dy) < 1e-6 ? 0.5 : Math.max(0.0, Math.min(1.0, (sy - ay) / dy));
            final double z = az + (bz - az) * t;
            if (z > midBestZ[s]) {
                midBestZ[s] = z;
                midX[s] = ax + (bx - ax) * t;
            }
        }
    }

    private static void fillMissingSlices(final double[] arr, final double fallback) {
        int first = -1;
        for (int i = 0; i < arr.length; i++) {
            if (Double.isFinite(arr[i])) {
                first = i;
                break;
            }
        }
        if (first < 0) {
            Arrays.fill(arr, fallback);
            return;
        }
        for (int i = 0; i < first; i++) arr[i] = arr[first];
        int last = first;
        for (int i = first + 1; i < arr.length; i++) {
            if (Double.isFinite(arr[i])) {
                if (i > last + 1) {
                    for (int k = last + 1; k < i; k++) {
                        final double t = (double) (k - last) / (i - last);
                        arr[k] = arr[last] * (1.0 - t) + arr[i] * t;
                    }
                }
                last = i;
            }
        }
        for (int i = last + 1; i < arr.length; i++) arr[i] = arr[last];
    }

    private static void smooth3(final double[] arr) {
        final double[] copy = Arrays.copyOf(arr, arr.length);
        for (int i = 1; i + 1 < arr.length; i++) {
            arr[i] = 0.25 * copy[i - 1] + 0.5 * copy[i] + 0.25 * copy[i + 1];
        }
    }

    private static int clampSlice(final int s) {
        return Math.max(0, Math.min(CONTOUR_SLICES - 1, s));
    }

    static String validateLayer(final String rawLayer) {
        if (rawLayer == null || rawLayer.isBlank()) {
            throw new IllegalArgumentException("project_head_3d requires anatomical layer (" + LAYERS + ")");
        }
        final String key = rawLayer.trim().toLowerCase(Locale.ROOT);
        if (!LAYERS.contains(key)) {
            throw new IllegalArgumentException("Unknown 3D head layer: " + rawLayer + " (allowed: " + LAYERS + ")");
        }
        return key;
    }

    private static double requiredFinite(final Map<?, ?> map, final String key) {
        if (!(map.get(key) instanceof Number n) || !Double.isFinite(n.doubleValue())) {
            throw new IllegalArgumentException("landmarks." + key + " must be a finite number");
        }
        return n.doubleValue();
    }

    private static double optionalFinite(final Map<?, ?> map, final String key, final double fallback) {
        if (!map.containsKey(key) || map.get(key) == null) return fallback;
        if (!(map.get(key) instanceof Number n) || !Double.isFinite(n.doubleValue())) {
            throw new IllegalArgumentException("landmarks." + key + " must be a finite number");
        }
        return n.doubleValue();
    }

    private static double round2(final double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round3(final double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
