package dev.turboism.plugin.mcp.domain.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpMeshRigDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpMeshRigSchemas;
import dev.turboism.plugin.mcp.domain.keyform.McpWarpHeadVolumePlan;
import dev.turboism.plugin.mcp.domain.keyform.McpWarpRigDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpWarpRigSchemas;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class McpSchemaValidationRegressionTest {
    @Test
    void oneOfRequiresExactlyOneMatchAndStillAppliesSiblingConstraints() {
        assertFalse(McpJsonSchema.validates(
                2, Map.of("oneOf", List.of(Map.of("type", "integer"), Map.of("type", "number")))));
        assertTrue(McpJsonSchema.validates(
                2.5, Map.of("oneOf", List.of(Map.of("type", "integer"), Map.of("type", "number")))));
        assertFalse(McpJsonSchema.validates(
                2, Map.of("minimum", 3, "oneOf", List.of(Map.of("type", "integer"), Map.of("type", "string")))));
    }

    @Test
    void strictNumericBoundsDoNotAdmitZeroSizedGeometry() {
        final Map<String, Object> schema = Map.of("type", "number", "exclusiveMinimum", 0, "exclusiveMaximum", 10);
        assertFalse(McpJsonSchema.validates(0, schema));
        assertFalse(McpJsonSchema.validates(10, schema));
        assertTrue(McpJsonSchema.validates(0.5, schema));
    }

    @Test
    void nonfiniteAndNonJsonValuesAreRejectedEvenBelowUnconstrainedMembers() {
        for (Number number : List.of(Double.NaN, Double.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertFalse(McpJsonSchema.validates(Map.of("extra", List.of(number)), Map.of("type", "object")));
            assertFalse(McpJsonSchema.validates(List.of(number), Map.of()));
        }
        assertFalse(McpJsonSchema.validates(Map.of("extra", new Object()), Map.of()));
    }

    @Test
    void stringLengthsCountUnicodeCodePoints() {
        assertTrue(McpJsonSchema.validates("😀", Map.of("type", "string", "minLength", 1, "maxLength", 1)));
        assertFalse(McpJsonSchema.validates("😀x", Map.of("type", "string", "maxLength", 1)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sharedTransactionReceiptHistoryAndStepSchemasAreClosedAndImmutable() {
        final Map<String, Object> history = McpTransactionDomain.historySnapshotOutputSchema();
        assertEquals("object", history.get("type"));
        assertEquals(Boolean.FALSE, history.get("additionalProperties"));
        assertEquals(
                List.of("availability", "generation", "revision", "position", "canUndo", "canRedo"),
                history.get("required"));
        final Map<String, Object> historyProps = (Map<String, Object>) history.get("properties");
        assertEquals(
                List.of("availability", "generation", "revision", "position", "canUndo", "canRedo"),
                List.copyOf(historyProps.keySet()));
        assertThrows(UnsupportedOperationException.class, () -> history.put("extra", true));

        final Map<String, Object> receipt = McpTransactionDomain.receiptOutputSchema();
        assertEquals("object", receipt.get("type"));
        assertEquals(Boolean.FALSE, receipt.get("additionalProperties"));
        assertEquals(List.of("transactionId", "label", "historyBefore", "historyAfter"), receipt.get("required"));
        final Map<String, Object> receiptProps = (Map<String, Object>) receipt.get("properties");
        assertEquals(
                List.of("transactionId", "label", "historyBefore", "historyAfter", "historyEntryId"),
                List.copyOf(receiptProps.keySet()));
        assertEquals(history, receiptProps.get("historyBefore"));
        assertEquals(history, receiptProps.get("historyAfter"));
        assertThrows(UnsupportedOperationException.class, () -> receipt.put("extra", true));

        final Map<String, Object> step = McpTransactionDomain.executedStepOutputSchema();
        assertEquals("object", step.get("type"));
        assertEquals(Boolean.FALSE, step.get("additionalProperties"));
        assertEquals(List.of("id", "tool", "output"), step.get("required"));
        final Map<String, Object> stepProps = (Map<String, Object>) step.get("properties");
        assertEquals(List.of("id", "tool", "output", "diagnosticId"), List.copyOf(stepProps.keySet()));
        assertThrows(UnsupportedOperationException.class, () -> step.put("extra", true));
    }

    @Test
    @SuppressWarnings("unchecked")
    void meshAndWarpRigSchemasPreserveFieldSetsRequiredListsConstraintsAndIsolation() {
        final List<String> expectedLandmarkOrder = List.of(
                "documentId",
                "modelId",
                "objectId",
                "snapshotId",
                "operationId",
                "axes",
                "policy",
                "cornerCorrections");
        final List<String> expectedLandmarkRequired =
                List.of("documentId", "modelId", "objectId", "snapshotId", "operationId", "axes", "policy");

        final Map<String, Object> meshDef = McpMeshRigSchemas.definition();
        assertEquals(McpMeshRigDomain.PLAN, meshDef.get("name"));
        final Map<String, Object> meshInput = (Map<String, Object>) meshDef.get("inputSchema");
        assertEquals("object", meshInput.get("type"));
        assertEquals(Boolean.FALSE, meshInput.get("additionalProperties"));
        assertEquals(expectedLandmarkRequired, meshInput.get("required"));
        final Map<String, Object> meshProps = (Map<String, Object>) meshInput.get("properties");
        assertEquals(expectedLandmarkOrder, List.copyOf(meshProps.keySet()));
        assertEquals(Map.of("const", "REPLACE_POSITIONS_FROM_DEFAULT"), meshProps.get("policy"));
        assertEquals(Set.of("vertexIndex", "dx", "dy"), anchorKeys(meshProps));
        assertThrows(UnsupportedOperationException.class, () -> meshInput.put("extra", true));
        assertThrows(UnsupportedOperationException.class, () -> meshProps.put("extra", true));

        final Map<String, Object> meshOutput = (Map<String, Object>) meshDef.get("outputSchema");
        final List<Map<String, Object>> meshOneOf = (List<Map<String, Object>>) meshOutput.get("oneOf");
        assertEquals(2, meshOneOf.size());
        final Map<String, Object> meshSuccessProps =
                (Map<String, Object>) meshOneOf.get(0).get("properties");
        assertEquals(Boolean.FALSE, meshOneOf.get(0).get("additionalProperties"));
        assertEquals(Map.of("const", "REPLACE_POSITIONS_FROM_DEFAULT"), meshSuccessProps.get("policy"));
        assertEquals(Map.of("const", McpKeyformWriteDomain.WRITE), meshSuccessProps.get("writeTool"));
        assertEquals(Boolean.FALSE, meshOneOf.get(1).get("additionalProperties"));
        assertEquals(
                Map.of("const", false), ((Map<String, Object>) meshOneOf.get(1).get("properties")).get("ok"));

        final Map<String, Object> warpDef = McpWarpRigSchemas.definition();
        assertEquals(McpWarpRigDomain.PLAN, warpDef.get("name"));
        final Map<String, Object> warpInput = (Map<String, Object>) warpDef.get("inputSchema");
        assertEquals("object", warpInput.get("type"));
        assertEquals(Boolean.FALSE, warpInput.get("additionalProperties"));
        assertEquals(expectedLandmarkRequired, warpInput.get("required"));
        final Map<String, Object> warpUnionProps = (Map<String, Object>) warpInput.get("properties");
        assertEquals(
                Map.of("enum", List.of("REPLACE_CONTROLS_FROM_DEFAULT", McpWarpHeadVolumePlan.POLICY)),
                warpUnionProps.get("policy"));
        assertTrue(warpUnionProps.containsKey("headVolume"));
        assertTrue(((Map<String, Object>) warpUnionProps.get("axes")).containsKey("oneOf"));

        final List<Map<String, Object>> warpInputOneOf = (List<Map<String, Object>>) warpInput.get("oneOf");
        assertEquals(2, warpInputOneOf.size());
        final Map<String, Object> warpLandmarkBranch = warpInputOneOf.get(0);
        assertEquals(Boolean.FALSE, warpLandmarkBranch.get("additionalProperties"));
        assertEquals(expectedLandmarkRequired, warpLandmarkBranch.get("required"));
        final Map<String, Object> warpLandmarkProps = (Map<String, Object>) warpLandmarkBranch.get("properties");
        assertEquals(expectedLandmarkOrder, List.copyOf(warpLandmarkProps.keySet()));
        assertFalse(warpLandmarkProps.containsKey("headVolume"));
        assertEquals(Map.of("const", "REPLACE_CONTROLS_FROM_DEFAULT"), warpLandmarkProps.get("policy"));
        assertEquals(Set.of("controlPointIndex", "dx", "dy"), anchorKeys(warpLandmarkProps));

        final Map<String, Object> warpOutput = (Map<String, Object>) warpDef.get("outputSchema");
        final List<Map<String, Object>> warpOutOneOf = (List<Map<String, Object>>) warpOutput.get("oneOf");
        assertEquals(2, warpOutOneOf.size());
        final Map<String, Object> warpSuccessProps =
                (Map<String, Object>) warpOutOneOf.get(0).get("properties");
        assertEquals(
                Map.of("enum", List.of("REPLACE_CONTROLS_FROM_DEFAULT", McpWarpHeadVolumePlan.POLICY)),
                warpSuccessProps.get("policy"));
        assertEquals(Map.of("const", McpKeyformWriteDomain.WRITE), warpSuccessProps.get("writeTool"));
        assertEquals(meshOneOf.get(1), warpOutOneOf.get(1));
    }

    @SuppressWarnings("unchecked")
    private static Set<String> anchorKeys(final Map<String, Object> landmarkProps) {
        final Map<String, Object> axes = (Map<String, Object>) landmarkProps.get("axes");
        final Map<String, Object> axisItem = (Map<String, Object>) axes.get("items");
        final Map<String, Object> axisProps = (Map<String, Object>) axisItem.get("properties");
        final Map<String, Object> negAnchors = (Map<String, Object>) axisProps.get("negativeAnchors");
        final Map<String, Object> anchor = (Map<String, Object>) negAnchors.get("items");
        return ((Map<String, Object>) anchor.get("properties")).keySet();
    }
}
