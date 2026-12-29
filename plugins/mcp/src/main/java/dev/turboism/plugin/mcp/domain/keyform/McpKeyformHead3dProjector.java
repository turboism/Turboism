package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain.*;

import dev.turboism.plugin.mcp.domain.common.McpHead3dLibrary;
import dev.turboism.plugin.mcp.geometry.McpHead3dMesh;
import dev.turboism.plugin.mcp.geometry.McpHead3dProjector;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;

final class McpKeyformHead3dProjector {
    private final McpHead3dLibrary head3d;

    McpKeyformHead3dProjector(final McpHead3dLibrary head3d) {
        this.head3d = head3d;
    }

    void executeProjectHead3d(
            final CubismModel model, final String objectKind, final String objectId, final Map<String, Object> op) {
        final String layer = McpHead3dProjector.validateLayer(op.get("layer") instanceof String s ? s : null);
        final double strength = op.containsKey("strength") && op.get("strength") != null
                ? finiteDouble(op.get("strength"))
                : DEFAULT_STRENGTH;
        if (strength < MIN_STRENGTH || strength > MAX_STRENGTH) {
            throw new IllegalArgumentException("strength must be in [" + MIN_STRENGTH + ", " + MAX_STRENGTH + "]");
        }
        switch (objectKind) {
            case "warp_deformer" -> executeProjectHead3dWarp(model, objectId, op, layer, strength);
            case "rotation_deformer" -> executeProjectHead3dRotation(model, objectId, op, strength);
            default ->
                throw new IllegalArgumentException(
                        "project_head_3d requires objectKind=warp_deformer or rotation_deformer");
        }
    }

    void executeProjectHead3dWarp(
            final CubismModel model,
            final String objectId,
            final Map<String, Object> op,
            final String layer,
            final double strength) {
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException("Deformer is not a WarpDeformer: " + objectId);
        }
        final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
        final Map<?, ?> rawHeadRef = op.get("headReference") instanceof Map<?, ?> m ? m : null;
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid =
                resolveHead3dWarpAxes(snap, op.get("axes"), rawHeadRef);
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Warp form not found"))
                .controlPoints();

        if (strength == 0.0) {
            final Map<String, WarpKeyformPositions> resetEdits = new LinkedHashMap<>();
            for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                if (cell.formGuid().equals(defaultGuid)) continue;
                if (extractWarpPoseAngles(cell, axisByGuid, defaults) == null) continue;
                resetEdits.put(
                        cell.formGuid(), new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), defaultPoints));
            }
            if (!resetEdits.isEmpty()) {
                warp.setOrdinaryKeyformPositions(snap, List.copyOf(resetEdits.values()));
            }
            return;
        }

        if (rawHeadRef == null) {
            throw new IllegalArgumentException("project_head_3d requires headReference when strength > 0");
        }
        final McpHead3dMesh mesh = head3d.resolve(McpRequestRegistry.currentSessionId(), rawHeadRef);
        final McpHead3dProjector.Landmarks landmarks = McpHead3dProjector.Landmarks.parse(rawHeadRef.get("landmarks"));
        final McpHead3dProjector projector = new McpHead3dProjector(mesh, landmarks);

        final Set<ParameterId> axisParamIds = new LinkedHashSet<>();
        for (WarpAuthoringSnapshot.Axis axis : snap.axes()) {
            if (axisByGuid.containsKey(axis.parameterGuid())) {
                axisParamIds.add(axis.parameterId());
            }
        }
        final AncestorKinematics ancestors = discoverActiveAncestors(model, warp, axisParamIds);
        if (ancestors.hasActiveAncestorWarp()) {
            executeProjectHead3dWarpWithAncestors(
                    model,
                    warp,
                    snap,
                    axisByGuid,
                    defaults,
                    defaultGuid,
                    defaultPoints,
                    projector,
                    landmarks,
                    layer,
                    strength,
                    ancestors.activeAncestorRotations());
            return;
        }

        final CanvasToStoredMapping mapping = evaluateCanvasToStoredMapping(model, warp, defaultPoints);
        final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            final double[] angles = extractWarpPoseAngles(cell, axisByGuid, defaults);
            if (angles == null) continue;
            final List<Point2> projectedCanvas = projector.projectCanvasPoints(
                    mapping.canvasRest(), layer, angles[0], angles[1], angles[2], strength);
            final List<Point2> nextPoints = mapping.applyCanvasTargets(defaultPoints, projectedCanvas);
            editsByGuid.put(cell.formGuid(), new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), nextPoints));
        }
        if (!editsByGuid.isEmpty()) {
            warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
        }
    }

    record SavedParam(Parameter parameter, float originalValue) {}

    /**
     * Probes live ancestor WarpDeformer displacements at each pose cell and writes only the residual
     * delta so nested deformer trees never double- or triple-transform facial features.
     */
    static void executeProjectHead3dWarpWithAncestors(
            final CubismModel model,
            final WarpDeformer warp,
            final WarpAuthoringSnapshot initialSnap,
            final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid,
            final Map<String, Float> defaults,
            final String defaultGuid,
            final List<Point2> defaultPoints,
            final McpHead3dProjector projector,
            final McpHead3dProjector.Landmarks landmarks,
            final String layer,
            final double strength,
            final List<RotationDeformer> activeAncestorRotations) {
        final Map<ParameterId, SavedParam> originalParams = new LinkedHashMap<>();
        final Map<String, Parameter> paramByGuid = new LinkedHashMap<>();
        try {
            final Parameters params = model.parameters();
            final Map<ParameterId, Parameter> byId = new LinkedHashMap<>();
            if (params != null) {
                for (Parameter p : params.all()) {
                    byId.put(p.id(), p);
                    final float current = p.getValue();
                    final float def = p.getDefaultValue();
                    if (Math.abs(current - def) > COORD_EPSILON) {
                        originalParams.put(p.id(), new SavedParam(p, current));
                        p.setValue(def);
                    }
                }
            }
            for (WarpAuthoringSnapshot.Axis axis : initialSnap.axes()) {
                final Parameter p = byId.get(axis.parameterId());
                if (p != null) {
                    paramByGuid.put(axis.parameterGuid(), p);
                    originalParams.putIfAbsent(p.id(), new SavedParam(p, p.getValue()));
                }
            }
            if (!originalParams.isEmpty()) {
                model.update();
            }

            final WarpEvaluationSnapshot restEval = warp.evaluationSnapshot();
            final List<Point2> canvasRest = restEval.canvasControlPoints();
            if (canvasRest.size() != defaultPoints.size()) {
                applyDirectWarpProjection(
                        warp,
                        initialSnap,
                        axisByGuid,
                        defaults,
                        defaultGuid,
                        defaultPoints,
                        CanvasToStoredMapping.identity(defaultPoints),
                        projector,
                        layer,
                        strength);
                return;
            }

            final List<RotationRestState> rotationStates = new ArrayList<>(activeAncestorRotations.size());
            for (RotationDeformer rot : activeAncestorRotations) {
                rotationStates.add(captureRotationRestState(model, rot, landmarks));
            }

            // Clear this child's non-default cells temporarily so evaluationSnapshot measures pure ancestor motion.
            WarpAuthoringSnapshot snap = initialSnap;
            final Map<String, List<Point2>> currentForms = new HashMap<>();
            for (WarpAuthoringSnapshot.Form f : snap.forms()) {
                currentForms.put(f.formGuid(), f.controlPoints());
            }
            final List<WarpKeyformPositions> zeroEdits = new ArrayList<>();
            for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                if (cell.formGuid().equals(defaultGuid)) continue;
                if (extractWarpPoseAngles(cell, axisByGuid, defaults) == null) continue;
                if (!defaultPoints.equals(currentForms.get(cell.formGuid()))) {
                    zeroEdits.add(new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), defaultPoints));
                }
            }
            if (!zeroEdits.isEmpty()) {
                warp.setOrdinaryKeyformPositions(snap, zeroEdits);
                snap = warp.authoringSnapshot();
            }

            final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
            for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                if (cell.formGuid().equals(defaultGuid)) continue;
                final double[] angles = extractWarpPoseAngles(cell, axisByGuid, defaults);
                if (angles == null) continue;

                for (WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                    final Parameter p = paramByGuid.get(coord.parameterGuid());
                    if (p != null) {
                        p.setValue(coord.value());
                    }
                }
                model.update();

                final List<Point2> parentCanvas = warp.evaluationSnapshot().canvasControlPoints();
                List<Point2> targetCanvas =
                        projector.projectCanvasPoints(canvasRest, layer, angles[0], angles[1], angles[2], strength);
                // Preserve ancestor RotationDeformer cross-axis corner tilt so child layers tilt with the head.
                for (RotationRestState rotState : rotationStates) {
                    targetCanvas = applyRigidRotationDelta(
                            targetCanvas, rotState, rotState.rotation().form());
                }
                final List<Point2> nextPoints = parentCanvas.size() == defaultPoints.size()
                        ? mapCanvasTargetsWithGridJacobian(
                                parentCanvas, defaultPoints, targetCanvas, snap.rows(), snap.columns())
                        : CanvasToStoredMapping.fit(canvasRest, defaultPoints)
                                .applyCanvasTargets(defaultPoints, targetCanvas);
                editsByGuid.put(
                        cell.formGuid(), new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), nextPoints));
            }
            if (!editsByGuid.isEmpty()) {
                warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
            }
        } catch (RuntimeException evaluationUnavailable) {
            if (evaluationUnavailable instanceof IllegalArgumentException
                    || evaluationUnavailable instanceof NoSuchElementException) {
                throw evaluationUnavailable;
            }
            applyDirectWarpProjection(
                    warp,
                    initialSnap,
                    axisByGuid,
                    defaults,
                    defaultGuid,
                    defaultPoints,
                    CanvasToStoredMapping.identity(defaultPoints),
                    projector,
                    layer,
                    strength);
        } finally {
            if (!originalParams.isEmpty()) {
                for (SavedParam saved : originalParams.values()) {
                    saved.parameter().setValue(saved.originalValue());
                }
                try {
                    model.update();
                } catch (RuntimeException ignored) {
                    // Best-effort restore update.
                }
            }
        }
    }

    static void applyDirectWarpProjection(
            final WarpDeformer warp,
            final WarpAuthoringSnapshot snap,
            final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid,
            final Map<String, Float> defaults,
            final String defaultGuid,
            final List<Point2> defaultPoints,
            final CanvasToStoredMapping mapping,
            final McpHead3dProjector projector,
            final String layer,
            final double strength) {
        final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            final double[] angles = extractWarpPoseAngles(cell, axisByGuid, defaults);
            if (angles == null) continue;
            final List<Point2> projectedCanvas = projector.projectCanvasPoints(
                    mapping.canvasRest(), layer, angles[0], angles[1], angles[2], strength);
            final List<Point2> nextPoints = mapping.applyCanvasTargets(defaultPoints, projectedCanvas);
            editsByGuid.put(cell.formGuid(), new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), nextPoints));
        }
        if (!editsByGuid.isEmpty()) {
            warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
        }
    }

    record AncestorKinematics(boolean hasActiveAncestorWarp, List<RotationDeformer> activeAncestorRotations) {}

    record RotationRestState(
            RotationDeformer rotation,
            RotationDeformerForm restForm,
            double pivotX,
            double pivotY,
            double parentScale,
            double parentAngleDeg) {}

    static AncestorKinematics discoverActiveAncestors(
            final CubismModel model, final WarpDeformer warp, final Set<ParameterId> axisParamIds) {
        boolean hasActiveWarp = false;
        final List<RotationDeformer> activeRotations = new ArrayList<>();
        final Set<DeformerId> visited = new HashSet<>();
        Deformer cursor = warp;
        for (int depth = 0; depth < MAX_ANCESTOR_DEPTH; depth++) {
            final Optional<DeformerId> parentIdOpt;
            try {
                parentIdOpt = cursor.parentDeformerId();
            } catch (RuntimeException unavailable) {
                break;
            }
            if (parentIdOpt.isEmpty() || !visited.add(parentIdOpt.get())) {
                break;
            }
            final Deformer parent;
            try {
                parent = model.deformers().find(parentIdOpt.get());
            } catch (RuntimeException missing) {
                break;
            }
            boolean sharesAxis = false;
            try {
                for (ParameterId pid : parent.parameterIds()) {
                    if (axisParamIds.contains(pid)) {
                        sharesAxis = true;
                        break;
                    }
                }
            } catch (RuntimeException unavailable) {
                sharesAxis = false;
            }
            if (sharesAxis) {
                if (parent instanceof WarpDeformer) {
                    hasActiveWarp = true;
                } else if (parent instanceof RotationDeformer rot) {
                    activeRotations.add(rot);
                }
            }
            cursor = parent;
        }
        return new AncestorKinematics(hasActiveWarp, List.copyOf(activeRotations));
    }

    /** Resolves an ancestor RotationDeformer's rest canvas pivot by walking top-down from its owning Warp or root. */
    static RotationRestState captureRotationRestState(
            final CubismModel model, final RotationDeformer target, final McpHead3dProjector.Landmarks landmarks) {
        final RotationDeformerForm restForm = target.form();
        final List<RotationDeformer> chain = new ArrayList<>();
        chain.add(target);
        WarpDeformer owningWarp = null;
        final Set<DeformerId> visited = new HashSet<>();
        Deformer cursor = target;
        for (int depth = 0; depth < MAX_ANCESTOR_DEPTH; depth++) {
            final Optional<DeformerId> parentIdOpt;
            try {
                parentIdOpt = cursor.parentDeformerId();
            } catch (RuntimeException unavailable) {
                break;
            }
            if (parentIdOpt.isEmpty() || !visited.add(parentIdOpt.get())) {
                break;
            }
            final Deformer parent = model.deformers().find(parentIdOpt.get());
            if (parent instanceof RotationDeformer parentRot) {
                chain.add(parentRot);
                cursor = parentRot;
            } else if (parent instanceof WarpDeformer parentWarp) {
                owningWarp = parentWarp;
                break;
            } else {
                break;
            }
        }
        Collections.reverse(chain);

        double pivotX = landmarks.centerX();
        double pivotY = landmarks.neckBaseY();
        double parentScale = 1.0;
        double parentAngleDeg = 0.0;
        try {
            final RotationDeformer top = chain.get(0);
            final RotationDeformerForm topForm = top.form();
            if (owningWarp != null) {
                final WarpEvaluationSnapshot warpEval = owningWarp.evaluationSnapshot();
                final double[] p = evaluateWarpBilinear(
                        warpEval.canvasControlPoints(),
                        warpEval.rows(),
                        warpEval.columns(),
                        topForm.originX(),
                        topForm.originY());
                pivotX = p[0];
                pivotY = p[1];
            } else {
                pivotX = topForm.originX();
                pivotY = topForm.originY();
            }
            double accAngleDeg = top.baseAngle() + topForm.angle();
            double accScale = topForm.scale();
            for (int i = 1; i < chain.size(); i++) {
                final RotationDeformer cur = chain.get(i);
                final RotationDeformerForm curForm = cur.form();
                parentScale = accScale;
                parentAngleDeg = accAngleDeg;
                final double rad = Math.toRadians(accAngleDeg);
                final double ox = curForm.originX() * accScale;
                final double oy = curForm.originY() * accScale;
                pivotX += ox * Math.cos(rad) - oy * Math.sin(rad);
                pivotY += ox * Math.sin(rad) + oy * Math.cos(rad);
                accAngleDeg += cur.baseAngle() + curForm.angle();
                accScale *= curForm.scale();
            }
        } catch (RuntimeException fallbackToLandmarks) {
            pivotX = landmarks.centerX();
            pivotY = landmarks.neckBaseY();
            parentScale = 1.0;
            parentAngleDeg = 0.0;
        }
        return new RotationRestState(target, restForm, pivotX, pivotY, parentScale, parentAngleDeg);
    }

    static List<Point2> applyRigidRotationDelta(
            final List<Point2> points, final RotationRestState rest, final RotationDeformerForm pose) {
        final double dAngleDeg = pose.angle() - rest.restForm().angle();
        final double rawDox = (pose.originX() - rest.restForm().originX()) * rest.parentScale();
        final double rawDoy = (pose.originY() - rest.restForm().originY()) * rest.parentScale();
        if (Math.abs(dAngleDeg) <= ROTATION_DELTA_EPSILON
                && Math.abs(rawDox) <= ROTATION_DELTA_EPSILON
                && Math.abs(rawDoy) <= ROTATION_DELTA_EPSILON) {
            return points;
        }
        final double parentRad = Math.toRadians(rest.parentAngleDeg());
        final double dOx = rawDox * Math.cos(parentRad) - rawDoy * Math.sin(parentRad);
        final double dOy = rawDox * Math.sin(parentRad) + rawDoy * Math.cos(parentRad);
        final double rad = Math.toRadians(dAngleDeg);
        final double cosA = Math.cos(rad);
        final double sinA = Math.sin(rad);
        final List<Point2> out = new ArrayList<>(points.size());
        for (Point2 p : points) {
            final double dx = p.x() - rest.pivotX();
            final double dy = p.y() - rest.pivotY();
            final float nx = (float) (rest.pivotX() + dx * cosA - dy * sinA + dOx);
            final float ny = (float) (rest.pivotY() + dx * sinA + dy * cosA + dOy);
            out.add(new Point2(nx, ny));
        }
        return List.copyOf(out);
    }

    static double[] evaluateWarpBilinear(
            final List<Point2> grid, final int rows, final int cols, final double u, final double v) {
        final double cu = Math.max(0.0, Math.min(1.0, u)) * cols;
        final double cv = Math.max(0.0, Math.min(1.0, v)) * rows;
        final int c0 = Math.min(cols - 1, Math.max(0, (int) Math.floor(cu)));
        final int r0 = Math.min(rows - 1, Math.max(0, (int) Math.floor(cv)));
        final double tu = cu - c0;
        final double tv = cv - r0;
        final int cols1 = cols + 1;
        final Point2 p00 = grid.get(r0 * cols1 + c0);
        final Point2 p10 = grid.get(r0 * cols1 + c0 + 1);
        final Point2 p01 = grid.get((r0 + 1) * cols1 + c0);
        final Point2 p11 = grid.get((r0 + 1) * cols1 + c0 + 1);
        final double x0 = p00.x() * (1.0 - tu) + p10.x() * tu;
        final double y0 = p00.y() * (1.0 - tu) + p10.y() * tu;
        final double x1 = p01.x() * (1.0 - tu) + p11.x() * tu;
        final double y1 = p01.y() * (1.0 - tu) + p11.y() * tu;
        return new double[] {x0 * (1.0 - tv) + x1 * tv, y0 * (1.0 - tv) + y1 * tv};
    }

    /**
     * Maps per-point canvas residuals into stored coordinates using local finite-difference inverse
     * Jacobians on the warped parent grid, falling back to a global affine inverse where degenerate.
     */
    static List<Point2> mapCanvasTargetsWithGridJacobian(
            final List<Point2> parentCanvas,
            final List<Point2> storedRest,
            final List<Point2> canvasTargets,
            final int rows,
            final int cols) {
        final CanvasToStoredMapping globalFallback = CanvasToStoredMapping.fit(parentCanvas, storedRest);
        final int cols1 = cols + 1;
        final int expected = (rows + 1) * cols1;
        if (parentCanvas.size() != expected || storedRest.size() != expected || canvasTargets.size() != expected) {
            return globalFallback.applyCanvasTargets(storedRest, canvasTargets);
        }
        final List<Point2> out = new ArrayList<>(expected);
        for (int r = 0; r <= rows; r++) {
            final int rPrev = Math.max(0, r - 1);
            final int rNext = Math.min(rows, r + 1);
            for (int c = 0; c <= cols; c++) {
                final int cPrev = Math.max(0, c - 1);
                final int cNext = Math.min(cols, c + 1);
                final int idx = r * cols1 + c;
                final double dcx =
                        canvasTargets.get(idx).x() - parentCanvas.get(idx).x();
                final double dcy =
                        canvasTargets.get(idx).y() - parentCanvas.get(idx).y();

                final int iL = r * cols1 + cPrev;
                final int iR = r * cols1 + cNext;
                final int iT = rPrev * cols1 + c;
                final int iB = rNext * cols1 + c;

                final double dpxU =
                        parentCanvas.get(iR).x() - parentCanvas.get(iL).x();
                final double dpyU =
                        parentCanvas.get(iR).y() - parentCanvas.get(iL).y();
                final double dpxV =
                        parentCanvas.get(iB).x() - parentCanvas.get(iT).x();
                final double dpyV =
                        parentCanvas.get(iB).y() - parentCanvas.get(iT).y();
                final double det = dpxU * dpyV - dpxV * dpyU;

                final double a, b, cCoeff, d;
                if (Double.isFinite(det) && Math.abs(det) >= AFFINE_DET_EPSILON) {
                    final double dsxU =
                            storedRest.get(iR).x() - storedRest.get(iL).x();
                    final double dsyU =
                            storedRest.get(iR).y() - storedRest.get(iL).y();
                    final double dsxV =
                            storedRest.get(iB).x() - storedRest.get(iT).x();
                    final double dsyV =
                            storedRest.get(iB).y() - storedRest.get(iT).y();
                    a = (dsxU * dpyV - dsxV * dpyU) / det;
                    b = (-dsxU * dpxV + dsxV * dpxU) / det;
                    cCoeff = (dsyU * dpyV - dsyV * dpyU) / det;
                    d = (-dsyU * dpxV + dsyV * dpxU) / det;
                } else {
                    a = globalFallback.a();
                    b = globalFallback.b();
                    cCoeff = globalFallback.c();
                    d = globalFallback.d();
                }
                final float sx = (float) (storedRest.get(idx).x() + a * dcx + b * dcy);
                final float sy = (float) (storedRest.get(idx).y() + cCoeff * dcx + d * dcy);
                out.add(new Point2(sx, sy));
            }
        }
        return List.copyOf(out);
    }

    void executeProjectHead3dRotation(
            final CubismModel model, final String objectId, final Map<String, Object> op, final double strength) {
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof RotationDeformer rotation)) {
            throw new IllegalArgumentException("Deformer is not a RotationDeformer: " + objectId);
        }
        final RotationAuthoringSnapshot snap = rotation.authoringSnapshot();
        final Map<?, ?> rawHeadRef = op.get("headReference") instanceof Map<?, ?> m ? m : null;
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid =
                resolveHead3dRotationAxes(snap, op.get("axes"), rawHeadRef);
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        final String defaultGuid = defaultRotationFormGuid(snap);
        final RotationDeformerForm defaultForm = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Rotation form not found"))
                .value();

        final Map<String, RotationKeyformForm> editsByGuid = new LinkedHashMap<>();
        for (RotationAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            final double[] angles = extractRotationPoseAngles(cell, axisByGuid, defaults);
            if (angles == null) continue;
            final RotationDeformerForm updated;
            if (strength == 0.0) {
                updated = defaultForm;
            } else {
                final float deltaAngle =
                        McpHead3dProjector.rotationAngleForPose(angles[0], angles[1], angles[2], strength);
                updated = new RotationDeformerForm(
                        defaultForm.angle() + deltaAngle,
                        defaultForm.originX(),
                        defaultForm.originY(),
                        defaultForm.scale(),
                        defaultForm.reflectedX(),
                        defaultForm.reflectedY());
            }
            editsByGuid.put(cell.formGuid(), new RotationKeyformForm(cell.coordinates(), cell.formGuid(), updated));
        }
        if (!editsByGuid.isEmpty()) {
            rotation.setOrdinaryKeyformForms(snap, List.copyOf(editsByGuid.values()));
        }
    }

    static Map<String, McpWarpHeadVolumePlan.Axis> resolveHead3dWarpAxes(
            final WarpAuthoringSnapshot snap, final Object rawAxesObj, final Map<?, ?> rawHeadRef) {
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid = new LinkedHashMap<>();
        if (rawAxesObj instanceof List<?> rawAxes && !rawAxes.isEmpty()) {
            for (Object item : rawAxes) {
                if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Axis must be an object");
                final String guid = resolveWarpAxisGuid(snap, m.get("parameterGuid"), m.get("parameterId"));
                final McpWarpHeadVolumePlan.Component comp =
                        McpWarpHeadVolumePlan.Component.valueOf(identity(m.get("component"), 16));
                final double degPerUnit = finiteFloat(m.get("degreesPerUnit"));
                if (axisByGuid.putIfAbsent(guid, new McpWarpHeadVolumePlan.Axis(guid, comp, degPerUnit)) != null) {
                    throw new IllegalArgumentException("Duplicate axis in project_head_3d: " + guid);
                }
            }
            return axisByGuid;
        }
        final double yawDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_YAW_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "yawDeg", McpHead3dProjector.DEFAULT_YAW_DEG);
        final double pitchDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_PITCH_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "pitchDeg", McpHead3dProjector.DEFAULT_PITCH_DEG);
        final double rollDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_ROLL_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "rollDeg", McpHead3dProjector.DEFAULT_ROLL_DEG);
        for (WarpAuthoringSnapshot.Axis axis : snap.axes()) {
            final String id = axis.parameterId().value();
            final double span = Math.max(
                    1.0,
                    Math.max(
                            Math.abs(axis.maximum() - axis.defaultValue()),
                            Math.abs(axis.defaultValue() - axis.minimum())));
            if (PARAM_ANGLE_X.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.YAW, yawDeg / span));
            } else if (PARAM_ANGLE_Y.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.PITCH, pitchDeg / span));
            } else if (PARAM_ANGLE_Z.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.ROLL, rollDeg / span));
            }
        }
        if (axisByGuid.isEmpty()) {
            throw new IllegalArgumentException(
                    "project_head_3d requires axes or bound ParamAngleX/ParamAngleY/ParamAngleZ on target deformer");
        }
        return axisByGuid;
    }

    static Map<String, McpWarpHeadVolumePlan.Axis> resolveHead3dRotationAxes(
            final RotationAuthoringSnapshot snap, final Object rawAxesObj, final Map<?, ?> rawHeadRef) {
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid = new LinkedHashMap<>();
        if (rawAxesObj instanceof List<?> rawAxes && !rawAxes.isEmpty()) {
            for (Object item : rawAxes) {
                if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Axis must be an object");
                final String guid = resolveRotationAxisGuid(snap, m.get("parameterGuid"), m.get("parameterId"));
                final McpWarpHeadVolumePlan.Component comp =
                        McpWarpHeadVolumePlan.Component.valueOf(identity(m.get("component"), 16));
                final double degPerUnit = finiteFloat(m.get("degreesPerUnit"));
                if (axisByGuid.putIfAbsent(guid, new McpWarpHeadVolumePlan.Axis(guid, comp, degPerUnit)) != null) {
                    throw new IllegalArgumentException("Duplicate axis in project_head_3d: " + guid);
                }
            }
            return axisByGuid;
        }
        final double yawDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_YAW_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "yawDeg", McpHead3dProjector.DEFAULT_YAW_DEG);
        final double pitchDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_PITCH_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "pitchDeg", McpHead3dProjector.DEFAULT_PITCH_DEG);
        final double rollDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_ROLL_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "rollDeg", McpHead3dProjector.DEFAULT_ROLL_DEG);
        for (RotationAuthoringSnapshot.Axis axis : snap.axes()) {
            final String id = axis.parameterId().value();
            final double span = Math.max(
                    1.0,
                    Math.max(
                            Math.abs(axis.maximum() - axis.defaultValue()),
                            Math.abs(axis.defaultValue() - axis.minimum())));
            if (PARAM_ANGLE_X.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.YAW, yawDeg / span));
            } else if (PARAM_ANGLE_Y.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.PITCH, pitchDeg / span));
            } else if (PARAM_ANGLE_Z.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.ROLL, rollDeg / span));
            }
        }
        if (axisByGuid.isEmpty()) {
            throw new IllegalArgumentException(
                    "project_head_3d requires axes or bound ParamAngleX/ParamAngleY/ParamAngleZ on RotationDeformer");
        }
        return axisByGuid;
    }

    static double[] extractWarpPoseAngles(
            final WarpAuthoringSnapshot.Cell cell,
            final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid,
            final Map<String, Float> defaults) {
        double yaw = 0.0;
        double pitch = 0.0;
        double roll = 0.0;
        for (WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
            final McpWarpHeadVolumePlan.Axis mapped = axisByGuid.get(coord.parameterGuid());
            final float defVal = defaults.getOrDefault(coord.parameterGuid(), 0.0F);
            if (mapped == null) {
                if (Math.abs(coord.value() - defVal) > COORD_EPSILON) {
                    return null;
                }
                continue;
            }
            final double degrees = (coord.value() - defVal) * mapped.degreesPerParameterUnit();
            switch (mapped.component()) {
                case YAW -> yaw = degrees;
                case PITCH -> pitch = degrees;
                case ROLL -> roll = degrees;
            }
        }
        if (Math.abs(yaw) < 1e-6 && Math.abs(pitch) < 1e-6 && Math.abs(roll) < 1e-6) {
            return null;
        }
        return new double[] {yaw, pitch, roll};
    }

    static double[] extractRotationPoseAngles(
            final RotationAuthoringSnapshot.Cell cell,
            final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid,
            final Map<String, Float> defaults) {
        double yaw = 0.0;
        double pitch = 0.0;
        double roll = 0.0;
        for (RotationAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
            final McpWarpHeadVolumePlan.Axis mapped = axisByGuid.get(coord.parameterGuid());
            final float defVal = defaults.getOrDefault(coord.parameterGuid(), 0.0F);
            if (mapped == null) {
                if (Math.abs(coord.value() - defVal) > COORD_EPSILON) {
                    return null;
                }
                continue;
            }
            final double degrees = (coord.value() - defVal) * mapped.degreesPerParameterUnit();
            switch (mapped.component()) {
                case YAW -> yaw = degrees;
                case PITCH -> pitch = degrees;
                case ROLL -> roll = degrees;
            }
        }
        if (Math.abs(yaw) < ANGLE_ZERO_EPSILON
                && Math.abs(pitch) < ANGLE_ZERO_EPSILON
                && Math.abs(roll) < ANGLE_ZERO_EPSILON) {
            return null;
        }
        return new double[] {yaw, pitch, roll};
    }

    /**
     * Reads evaluated canvas control points at rest pose and fits the 2x2 inverse Jacobian from
     * canvas deltas into stored deformer coordinates (handles WARP_NORMALIZED and rotated parents).
     */
    static CanvasToStoredMapping evaluateCanvasToStoredMapping(
            final CubismModel model, final WarpDeformer warp, final List<Point2> defaultPoints) {
        final Map<ParameterId, SavedParam> displaced = new LinkedHashMap<>();
        try {
            Parameters params = null;
            try {
                params = model.parameters();
            } catch (RuntimeException ignored) {
                // Allow minimal test fixtures without parameter collections.
            }
            if (params != null) {
                for (Parameter p : params.all()) {
                    final float current = p.getValue();
                    final float def = p.getDefaultValue();
                    if (Math.abs(current - def) > COORD_EPSILON) {
                        displaced.put(p.id(), new SavedParam(p, current));
                        p.setValue(def);
                    }
                }
            }
            if (!displaced.isEmpty()) {
                model.update();
            }
            final WarpEvaluationSnapshot eval = warp.evaluationSnapshot();
            final List<Point2> canvasRest = eval.canvasControlPoints();
            if (canvasRest.size() != defaultPoints.size()) {
                return CanvasToStoredMapping.identity(defaultPoints);
            }
            return CanvasToStoredMapping.fit(canvasRest, defaultPoints);
        } catch (RuntimeException unavailable) {
            return CanvasToStoredMapping.identity(defaultPoints);
        } finally {
            if (!displaced.isEmpty()) {
                for (SavedParam saved : displaced.values()) {
                    saved.parameter().setValue(saved.originalValue());
                }
                try {
                    model.update();
                } catch (RuntimeException ignored) {
                    // Best-effort restore update.
                }
            }
        }
    }

    record CanvasToStoredMapping(List<Point2> canvasRest, double a, double b, double c, double d) {
        static CanvasToStoredMapping identity(final List<Point2> rest) {
            return new CanvasToStoredMapping(rest, 1.0, 0.0, 0.0, 1.0);
        }

        static CanvasToStoredMapping fit(final List<Point2> canvasRest, final List<Point2> storedRest) {
            final int n = canvasRest.size();
            double meanCx = 0.0, meanCy = 0.0, meanSx = 0.0, meanSy = 0.0;
            for (int i = 0; i < n; i++) {
                meanCx += canvasRest.get(i).x();
                meanCy += canvasRest.get(i).y();
                meanSx += storedRest.get(i).x();
                meanSy += storedRest.get(i).y();
            }
            meanCx /= n;
            meanCy /= n;
            meanSx /= n;
            meanSy /= n;

            double sxx = 0.0, sxy = 0.0, syy = 0.0;
            double sxCx = 0.0, sxCy = 0.0, syCx = 0.0, syCy = 0.0;
            for (int i = 0; i < n; i++) {
                final double dcx = canvasRest.get(i).x() - meanCx;
                final double dcy = canvasRest.get(i).y() - meanCy;
                final double dsx = storedRest.get(i).x() - meanSx;
                final double dsy = storedRest.get(i).y() - meanSy;
                sxx += dcx * dcx;
                sxy += dcx * dcy;
                syy += dcy * dcy;
                sxCx += dsx * dcx;
                sxCy += dsx * dcy;
                syCx += dsy * dcx;
                syCy += dsy * dcy;
            }
            final double det = sxx * syy - sxy * sxy;
            if (!Double.isFinite(det) || Math.abs(det) < AFFINE_DET_EPSILON) {
                return identity(canvasRest);
            }
            final double a = (syy * sxCx - sxy * sxCy) / det;
            final double b = (-sxy * sxCx + sxx * sxCy) / det;
            final double c = (syy * syCx - sxy * syCy) / det;
            final double d = (-sxy * syCx + sxx * syCy) / det;
            if (!Double.isFinite(a) || !Double.isFinite(b) || !Double.isFinite(c) || !Double.isFinite(d)) {
                return identity(canvasRest);
            }
            return new CanvasToStoredMapping(canvasRest, a, b, c, d);
        }

        List<Point2> applyCanvasTargets(final List<Point2> storedRest, final List<Point2> canvasTargets) {
            final int n = storedRest.size();
            final List<Point2> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                final double dcx = canvasTargets.get(i).x() - canvasRest.get(i).x();
                final double dcy = canvasTargets.get(i).y() - canvasRest.get(i).y();
                final float sx = (float) (storedRest.get(i).x() + a * dcx + b * dcy);
                final float sy = (float) (storedRest.get(i).y() + c * dcx + d * dcy);
                out.add(new Point2(sx, sy));
            }
            return List.copyOf(out);
        }
    }

    static String resolveRotationAxisGuid(
            final RotationAuthoringSnapshot snap, final Object rawGuid, final Object rawId) {
        if (rawGuid instanceof String g && !g.isBlank()) return g;
        if (rawId instanceof String id && !id.isBlank()) {
            return snap.axes().stream()
                    .filter(a -> a.parameterId().value().equals(id))
                    .findFirst()
                    .map(RotationAuthoringSnapshot.Axis::parameterGuid)
                    .orElseThrow(() -> new NoSuchElementException("Parameter not bound on RotationDeformer: " + id));
        }
        throw new IllegalArgumentException("Axis requires parameterId or parameterGuid");
    }

    static String defaultRotationFormGuid(final RotationAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (RotationAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().stream()
                    .allMatch(c -> Math.abs(c.value() - defaults.get(c.parameterGuid())) <= COORD_EPSILON)) {
                return cell.formGuid();
            }
        }
        return snap.forms().isEmpty() ? null : snap.forms().get(0).formGuid();
    }

    static double finiteDouble(final Object raw) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("Expected finite number");
        final double v = n.doubleValue();
        if (!Double.isFinite(v)) throw new IllegalArgumentException("Expected finite number");
        return v;
    }

    /** Projects all non-default Warp keyforms using a 3D ellipsoidal volume model in one batch write. */
    static void executeProjectHeadVolume(
            final CubismModel model, final String objectKind, final String objectId, final Map<String, Object> op) {
        if (!"warp_deformer".equals(objectKind)) {
            throw new IllegalArgumentException("project_head_volume requires objectKind=warp_deformer");
        }
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException("Deformer is not a WarpDeformer: " + objectId);
        }
        final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
        if (!(op.get("axes") instanceof List<?> rawAxes) || rawAxes.isEmpty()) {
            throw new IllegalArgumentException("project_head_volume requires non-empty axes");
        }
        final List<McpWarpHeadVolumePlan.Axis> axes = new ArrayList<>(rawAxes.size());
        for (Object item : rawAxes) {
            if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Axis must be an object");
            final String guid = resolveWarpAxisGuid(snap, m.get("parameterGuid"), m.get("parameterId"));
            final McpWarpHeadVolumePlan.Component comp =
                    McpWarpHeadVolumePlan.Component.valueOf(identity(m.get("component"), 16));
            final double degPerUnit = finiteFloat(m.get("degreesPerUnit"));
            axes.add(new McpWarpHeadVolumePlan.Axis(guid, comp, degPerUnit));
        }
        final McpWarpHeadVolumePlan.Profile profile = resolveVolumeProfile(snap, op.get("profile"));
        final double anchorBottom = resolveAnchorBottom(op.get("profile"));
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid = new LinkedHashMap<>();
        for (McpWarpHeadVolumePlan.Axis axis : axes) {
            if (axisByGuid.putIfAbsent(axis.parameterGuid(), axis) != null) {
                throw new IllegalArgumentException("Duplicate axis in project_head_volume: " + axis.parameterGuid());
            }
        }
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Warp form not found"))
                .controlPoints();
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point2 p : defaultPoints) {
            if (p.y() < minY) minY = p.y();
            if (p.y() > maxY) maxY = p.y();
        }
        final double spanY = Math.max(MIN_RADIUS, maxY - minY);
        final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            double yaw = 0.0;
            double pitch = 0.0;
            double roll = 0.0;
            boolean nonDefaultUnlisted = false;
            for (WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                final McpWarpHeadVolumePlan.Axis mapped = axisByGuid.get(coord.parameterGuid());
                final float defVal = defaults.getOrDefault(coord.parameterGuid(), 0.0F);
                if (mapped == null) {
                    if (Math.abs(coord.value() - defVal) > COORD_EPSILON) {
                        nonDefaultUnlisted = true;
                        break;
                    }
                    continue;
                }
                final double degrees = (coord.value() - defVal) * mapped.degreesPerParameterUnit();
                final double maxDeg = mapped.component() == McpWarpHeadVolumePlan.Component.ROLL ? 180.0 : 85.0;
                if (!Double.isFinite(degrees) || Math.abs(degrees) > maxDeg) {
                    throw new IllegalArgumentException("Projected angle out of bounds: " + degrees);
                }
                switch (mapped.component()) {
                    case YAW -> yaw = degrees;
                    case PITCH -> pitch = degrees;
                    case ROLL -> roll = degrees;
                }
            }
            if (nonDefaultUnlisted || (yaw == 0.0 && pitch == 0.0 && roll == 0.0)) continue;
            final List<Point2> projected = new ArrayList<>(defaultPoints.size());
            for (Point2 p : defaultPoints) {
                final Point2 raw = McpWarpHeadVolumePlan.project(p.x(), p.y(), profile, yaw, pitch, roll);
                if (anchorBottom > 0.0) {
                    final double v01 = Math.max(0.0, Math.min(1.0, (p.y() - minY) / spanY));
                    final double weight = 1.0 - anchorBottom * v01 * v01;
                    projected.add(new Point2((float) (p.x() + (raw.x() - p.x()) * weight), (float)
                            (p.y() + (raw.y() - p.y()) * weight)));
                } else {
                    projected.add(raw);
                }
            }
            editsByGuid.put(
                    cell.formGuid(),
                    new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), List.copyOf(projected)));
        }
        if (!editsByGuid.isEmpty()) {
            warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
        }
    }

    static McpWarpHeadVolumePlan.Profile resolveVolumeProfile(
            final WarpAuthoringSnapshot snap, final Object rawProfile) {
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Warp form not found"))
                .controlPoints();
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point2 p : defaultPoints) {
            if (p.x() < minX) minX = p.x();
            if (p.y() < minY) minY = p.y();
            if (p.x() > maxX) maxX = p.x();
            if (p.y() > maxY) maxY = p.y();
        }
        final double defCx = (minX + maxX) * HALF;
        final double defCy = (minY + maxY) * HALF;
        final double halfW = Math.max(MIN_RADIUS, (maxX - minX) * HALF);
        final double halfH = Math.max(MIN_RADIUS, (maxY - minY) * HALF);
        // Expand auto-fit radii beyond grid edges so outer columns avoid the r=1 vertical slope cliff.
        final double defRx = halfW * DEFAULT_VOLUME_RADIUS_MARGIN;
        final double defRy = halfH * DEFAULT_VOLUME_RADIUS_MARGIN;
        final double defDepth = halfW * DEFAULT_VOLUME_DEPTH_RATIO;
        final double defCam = Math.max(defRx, defRy) * DEFAULT_CAMERA_DISTANCE_RATIO;

        if (!(rawProfile instanceof Map<?, ?> m)) {
            return new McpWarpHeadVolumePlan.Profile(defCx, defCy, defRx, defRy, defDepth, defCam);
        }
        final double cx = McpToolArgParsers.optionalDouble(m, "centerX", defCx);
        final double cy = McpToolArgParsers.optionalDouble(m, "centerY", defCy);
        final double rx = McpToolArgParsers.optionalDouble(m, "radiusX", defRx);
        final double ry = McpToolArgParsers.optionalDouble(m, "radiusY", defRy);
        final double depth = McpToolArgParsers.optionalDouble(
                m, "depth", (rx / DEFAULT_VOLUME_RADIUS_MARGIN) * DEFAULT_VOLUME_DEPTH_RATIO);
        final double cam =
                McpToolArgParsers.optionalDouble(m, "cameraDistance", Math.max(rx, ry) * DEFAULT_CAMERA_DISTANCE_RATIO);
        return new McpWarpHeadVolumePlan.Profile(cx, cy, rx, ry, depth, cam);
    }

    static double resolveAnchorBottom(final Object rawProfile) {
        if (!(rawProfile instanceof Map<?, ?> m)) {
            return MIN_ANCHOR_BOTTOM;
        }
        final double val = McpToolArgParsers.optionalDouble(m, "anchorBottom", MIN_ANCHOR_BOTTOM);
        if (val < MIN_ANCHOR_BOTTOM || val > MAX_ANCHOR_BOTTOM) {
            throw new IllegalArgumentException(
                    "profile.anchorBottom must be in [" + MIN_ANCHOR_BOTTOM + ", " + MAX_ANCHOR_BOTTOM + "]");
        }
        return val;
    }
}
