package dev.turboism.plugin.mcp.geometry.pose;

import dev.turboism.plugin.mcp.geometry.quality.McpEvaluatedMeshQuality;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private schema builders and mesh-defect analysis helpers for
 * {@link McpPreCommitGeometryGate}.
 */
public final class McpGeometryGateSupport {

    private McpGeometryGateSupport() {}

    static Map<String, Object> policyInputSchema() {
        return Map.of(
                "type",
                "string",
                "enum",
                List.of("enforce", "warn_only"),
                "description",
                "Pre-commit incremental geometry safety gate policy: 'enforce' (default, rolls back on new NaN/topology/flip/degenerate/collapse regressions) or 'warn_only' (allows write while returning full safetyReport diagnostics).");
    }

    static Map<String, Object> safetyReportSchema() {
        final Map<String, Object> coordEntryProps = new LinkedHashMap<>();
        coordEntryProps.put("parameterId", Map.of("type", "string"));
        coordEntryProps.put("value", Map.of("type", "number"));
        final Map<String, Object> coordEntrySchema = new LinkedHashMap<>();
        coordEntrySchema.put("type", "object");
        coordEntrySchema.put("properties", Collections.unmodifiableMap(coordEntryProps));
        coordEntrySchema.put("required", List.of("parameterId", "value"));
        coordEntrySchema.put("additionalProperties", false);
        final Map<String, Object> coordPoseSchema =
                Map.of("type", "array", "items", Collections.unmodifiableMap(coordEntrySchema));

        final Map<String, Object> violationProps = new LinkedHashMap<>();
        violationProps.put(
                "reason",
                Map.of(
                        "type",
                        "string",
                        "enum",
                        List.of(
                                McpPreCommitGeometryGate.Reason.GEOMETRY_NON_FINITE.name(),
                                McpPreCommitGeometryGate.Reason.GEOMETRY_INVALID_TOPOLOGY.name(),
                                McpPreCommitGeometryGate.Reason.GEOMETRY_NEW_FLIP.name(),
                                McpPreCommitGeometryGate.Reason.GEOMETRY_NEW_DEGENERATE.name(),
                                McpPreCommitGeometryGate.Reason.GEOMETRY_NEW_COLLAPSE.name())));
        violationProps.put("targetId", Map.of("type", "string"));
        violationProps.put("targetName", Map.of("type", "string"));
        violationProps.put("coordinates", coordPoseSchema);
        violationProps.put("triangleIndices", Map.of("type", "array", "items", Map.of("type", "integer")));
        violationProps.put("count", Map.of("type", "integer", "minimum", 0));
        violationProps.put("baselineCount", Map.of("type", "integer", "minimum", 0));
        violationProps.put("candidateCount", Map.of("type", "integer", "minimum", 0));
        violationProps.put("message", Map.of("type", "string"));

        final Map<String, Object> violationSchema = new LinkedHashMap<>();
        violationSchema.put("type", "object");
        violationSchema.put("properties", Collections.unmodifiableMap(violationProps));
        violationSchema.put(
                "required",
                List.of(
                        "reason",
                        "targetId",
                        "targetName",
                        "coordinates",
                        "triangleIndices",
                        "count",
                        "baselineCount",
                        "candidateCount",
                        "message"));
        violationSchema.put("additionalProperties", false);

        final Map<String, Object> warningDetailProps = new LinkedHashMap<>();
        warningDetailProps.put("checkedTargets", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("totalTargets", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("checkedCoordinates", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("totalCoordinates", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingNonFiniteCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingInvalidTopologyCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingFlipCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingDegenerateCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingCollapseCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("violationCount", Map.of("type", "integer", "minimum", 0));
        final Map<String, Object> warningDetailsSchema = new LinkedHashMap<>();
        warningDetailsSchema.put("type", "object");
        warningDetailsSchema.put("properties", Collections.unmodifiableMap(warningDetailProps));
        warningDetailsSchema.put("additionalProperties", false);

        final Map<String, Object> warningProps = new LinkedHashMap<>();
        warningProps.put("code", Map.of("type", "string"));
        warningProps.put("message", Map.of("type", "string"));
        warningProps.put("details", Collections.unmodifiableMap(warningDetailsSchema));
        final Map<String, Object> warningSchema = new LinkedHashMap<>();
        warningSchema.put("type", "object");
        warningSchema.put("properties", Collections.unmodifiableMap(warningProps));
        warningSchema.put("required", List.of("code", "message"));
        warningSchema.put("additionalProperties", false);

        final Map<String, Object> coverageProps = new LinkedHashMap<>();
        coverageProps.put("mode", Map.of("type", "string", "enum", List.of("scoped", "full")));
        coverageProps.put("checkedTargets", Map.of("type", "integer", "minimum", 0));
        coverageProps.put("totalTargets", Map.of("type", "integer", "minimum", 0));
        coverageProps.put("checkedCoordinates", Map.of("type", "integer", "minimum", 0));
        coverageProps.put("totalCoordinates", Map.of("type", "integer", "minimum", 0));
        coverageProps.put("sampled", Map.of("type", "boolean"));
        final Map<String, Object> coverageSchema = new LinkedHashMap<>();
        coverageSchema.put("type", "object");
        coverageSchema.put("properties", Collections.unmodifiableMap(coverageProps));
        coverageSchema.put(
                "required",
                List.of("mode", "checkedTargets", "totalTargets", "checkedCoordinates", "totalCoordinates", "sampled"));
        coverageSchema.put("additionalProperties", false);

        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("safe", Map.of("type", "boolean"));
        props.put("policy", Map.of("type", "string", "enum", List.of("enforce", "warn_only")));
        props.put("affectedTargets", Map.of("type", "array", "items", Map.of("type", "string")));
        props.put("affectedCoordinates", Map.of("type", "array", "items", coordPoseSchema));
        props.put("newNonFiniteCount", Map.of("type", "integer", "minimum", 0));
        props.put("newInvalidTopologyCount", Map.of("type", "integer", "minimum", 0));
        props.put("newFlipCount", Map.of("type", "integer", "minimum", 0));
        props.put("newDegenerateCount", Map.of("type", "integer", "minimum", 0));
        props.put("newCollapseCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingNonFiniteCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingInvalidTopologyCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingFlipCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingDegenerateCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingCollapseCount", Map.of("type", "integer", "minimum", 0));
        props.put("violations", Map.of("type", "array", "items", Collections.unmodifiableMap(violationSchema)));
        props.put("warnings", Map.of("type", "array", "items", Collections.unmodifiableMap(warningSchema)));
        props.put("coverage", Collections.unmodifiableMap(coverageSchema));

        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("type", "object");
        root.put("properties", Collections.unmodifiableMap(props));
        root.put(
                "required",
                List.of(
                        "safe",
                        "policy",
                        "affectedTargets",
                        "affectedCoordinates",
                        "newNonFiniteCount",
                        "newInvalidTopologyCount",
                        "newFlipCount",
                        "newDegenerateCount",
                        "newCollapseCount",
                        "preexistingNonFiniteCount",
                        "preexistingInvalidTopologyCount",
                        "preexistingFlipCount",
                        "preexistingDegenerateCount",
                        "preexistingCollapseCount",
                        "violations",
                        "warnings",
                        "coverage"));
        root.put("additionalProperties", false);
        return Collections.unmodifiableMap(root);
    }

    record MeshDefectState(
            int nonFiniteCount,
            int invalidTopologyCount,
            BitSet invalidTopologyTriangles,
            BitSet flippedTriangles,
            BitSet degenerateTriangles,
            BitSet collapseTriangles) {
        static final MeshDefectState CLEAN =
                new MeshDefectState(0, 0, new BitSet(), new BitSet(), new BitSet(), new BitSet());
    }

    static MeshDefectState analyzeMesh(
            final McpEvaluatedMeshQuality.Thresholds thresholds,
            final float[] evalPos,
            final float[] restPos,
            final int[] indices) {
        int nonFiniteCount = 0;
        if (evalPos != null) {
            for (float v : evalPos) {
                if (!Float.isFinite(v)) {
                    nonFiniteCount++;
                }
            }
        }

        int invalidTopologyCount = 0;
        final BitSet invalidTopoTris = new BitSet();
        if (evalPos == null || evalPos.length < 6 || (evalPos.length % 2) != 0) {
            invalidTopologyCount++;
        }
        if (indices == null || indices.length < 3 || (indices.length % 3) != 0) {
            invalidTopologyCount++;
        }

        final int vertexCount = evalPos == null ? 0 : evalPos.length / 2;
        if (indices != null) {
            for (int t = 0, triIndex = 0; t + 2 < indices.length; t += 3, triIndex++) {
                final int i0 = indices[t];
                final int i1 = indices[t + 1];
                final int i2 = indices[t + 2];
                if (i0 < 0
                        || i1 < 0
                        || i2 < 0
                        || i0 >= vertexCount
                        || i1 >= vertexCount
                        || i2 >= vertexCount
                        || i0 == i1
                        || i1 == i2
                        || i2 == i0) {
                    invalidTopologyCount++;
                    invalidTopoTris.set(triIndex);
                }
            }
        }

        final BitSet flipped = new BitSet();
        final BitSet degenerate = new BitSet();
        final BitSet collapsed = new BitSet();

        if (evalPos != null
                && restPos != null
                && indices != null
                && restPos.length == evalPos.length
                && evalPos.length >= 6
                && indices.length >= 3) {
            McpEvaluatedMeshQuality.evaluateMesh(
                    "",
                    "",
                    evalPos,
                    restPos,
                    indices,
                    thresholds,
                    0,
                    (triIndex, i0, i1, i2, inverted, isDegenerate, strain, stretch, minAngle, aspect) -> {
                        if (inverted) {
                            flipped.set(triIndex);
                        } else if (isDegenerate) {
                            final double evalArea = Math.abs(McpEvaluatedMeshQuality.signedDoubleArea(
                                    evalPos[i0 * 2],
                                    evalPos[i0 * 2 + 1],
                                    evalPos[i1 * 2],
                                    evalPos[i1 * 2 + 1],
                                    evalPos[i2 * 2],
                                    evalPos[i2 * 2 + 1]));
                            if (evalArea <= McpEvaluatedMeshQuality.MIN_AREA_EPSILON) {
                                degenerate.set(triIndex);
                            } else {
                                collapsed.set(triIndex);
                            }
                        }
                    });
        }

        return new MeshDefectState(
                nonFiniteCount, invalidTopologyCount, invalidTopoTris, flipped, degenerate, collapsed);
    }

    static Map<String, float[]> buildRestPositions(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final McpSoftwarePoseEvaluator.CompiledGeometrySnapshot compiledBase,
            final Set<String> targetSet) {
        final Map<String, Float> defaultParams =
                new HashMap<>(baseline.parametersById().size());
        for (McpSoftwarePoseEvaluator.ParameterSpec spec :
                baseline.parametersById().values()) {
            defaultParams.put(spec.id(), spec.defaultValue());
        }
        final Map<String, float[]> rest = new HashMap<>(targetSet.size());
        for (McpSoftwarePoseEvaluator.EvaluatedGeometryMesh mesh :
                McpSoftwarePoseEvaluator.evaluateGeometry(compiledBase, defaultParams)) {
            if (targetSet.contains(mesh.id()) && mesh.positions() != null && mesh.positions().length >= 6) {
                rest.put(mesh.id(), mesh.positions());
            }
        }
        return rest;
    }

    static float[] resolveRestPositions(
            final String targetId,
            final Map<String, float[]> restPositionsById,
            final McpSoftwarePoseEvaluator.EvaluatedGeometryMesh baseMesh,
            final McpSoftwarePoseEvaluator.EvaluatedGeometryMesh candMesh) {
        final float[] rest = restPositionsById.get(targetId);
        if (rest != null && candMesh.positions() != null && rest.length == candMesh.positions().length) {
            return rest;
        }
        if (baseMesh != null
                && baseMesh.positions() != null
                && candMesh.positions() != null
                && baseMesh.positions().length == candMesh.positions().length) {
            return baseMesh.positions();
        }
        return candMesh.positions();
    }

    static Map<String, McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> indexById(
            final List<McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> meshes) {
        final Map<String, McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> map = new HashMap<>(meshes.size());
        for (McpSoftwarePoseEvaluator.EvaluatedGeometryMesh m : meshes) {
            map.put(m.id(), m);
        }
        return map;
    }

    static BitSet difference(final BitSet candidate, final BitSet baseline) {
        final BitSet delta = (BitSet) candidate.clone();
        delta.andNot(baseline);
        return delta;
    }

    static List<Integer> boundedIndices(final BitSet bits, final int limit) {
        if (bits.isEmpty()) {
            return List.of();
        }
        final List<Integer> out = new ArrayList<>(Math.min(limit, bits.cardinality()));
        for (int idx = bits.nextSetBit(0); idx >= 0 && out.size() < limit; idx = bits.nextSetBit(idx + 1)) {
            out.add(idx);
        }
        return List.copyOf(out);
    }
}
