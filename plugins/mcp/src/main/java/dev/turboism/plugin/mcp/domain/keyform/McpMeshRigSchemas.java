package dev.turboism.plugin.mcp.domain.keyform;

import java.util.Map;

/** McpMeshRigSchemas definition for mcp mesh rig schemas. */
public final class McpMeshRigSchemas {
    /**
     * Handles definition.
     *
     * @return result of definition
     */
    public static Map<String, Object> definition() {
        var fields = McpRigSupport.landmarkInputFields("vertexIndex", "REPLACE_POSITIONS_FROM_DEFAULT");
        var input = McpRigSupport.landmarkInputSchema(fields);
        return Map.of(
                "name",
                McpMeshRigDomain.PLAN,
                "title",
                "Preview landmark-driven stored ArtMesh rig",
                "description",
                "Read-only plan from an issued meshes.read snapshot. Explicit GUIDs must cover its one to three ordinary axes. Each axis needs unique declared keys on both sides of an exact default and a complete independent Cartesian grid (max 65 cells). Negative/positive endpoint landmark displacements use native stored coordinates, source topology vertexIndex, 1..16 unique noncoincident anchors per side. Inverse-square-distance interpolation reproduces exact anchors; other vertices get normalized weighted displacements. Each key interpolates default-to-declared-extreme displacement; Axis fields add. Optional cornerCorrections declare two or three distinct bound axis GUIDs with NEGATIVE/POSITIVE sides and residual-displacement anchors, not absolute positions. At most 20 unique pair/triple side maps (12 pair quadrants + 8 triple octants for three axes). Weights multiply only the declared axes' nonnegative normalized magnitudes on their specified sides, zero when any declared axis is default or on its opposite side; endpoint-corner weight is one. Undeclared axes do not affect that residual: pair corrections extend across all third-axis keys; triple corrections vanish on any default plane. Corrections use the same landmark interpolation and do not alter default/single-axis forms. These are stored key plans, not proof of evaluated interpolation or visual quality. REPLACE_POSITIONS_FROM_DEFAULT replaces target positions, preserving source positions/UV/indices, stored draw orders, default and axes/cells. Max 64 edits, 4096 planned points, 240KiB output. Not perspective/anatomy inference, foldover/art/visual acceptance. Returns keyforms.write request for separate admission/CAS. Does not write, move pose/selection, render or start a transaction.",
                "inputSchema",
                input,
                "outputSchema",
                McpRigSupport.rigOutputSchema(Map.of("const", "REPLACE_POSITIONS_FROM_DEFAULT")),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }
}
