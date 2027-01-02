package dev.turboism.adapter.cubism.optimization.warpdeform.support;

import static dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors.*;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.ModelUpdateTargetTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import java.util.List;
import java.util.Map;

/**
 * Reviewed target-class table loading, consistency validation, and per-version host metadata lookup.
 */
public final class WarpDeformTargetTable {

    private WarpDeformTargetTable() {}

    /** Table value id naming the overlay loop owner. */
    public static final String OVERLAY_OWNER_VALUE = "overlayOwner";

    /** Table value id naming the selection-draw view owner. */
    public static final String OVERLAY_VIEW_OWNER_VALUE = "overlayViewOwner";

    /** Table value id naming the overlay loop descriptor. */
    public static final String OVERLAY_METHOD_DESCRIPTOR_VALUE = "overlayMethodDescriptor";

    /** Table flag id stating whether the generation hosts the legacy overlay model. */
    public static final String LEGACY_OVERLAY_MODEL_FLAG = "legacyOverlayModel";

    /** Table flag id stating whether the generation exposes the subset affecter update. */
    public static final String SUPPORTS_SUBSET_AFFECTERS_FLAG = "supportsSubsetAffecters";

    /** Table value id naming the copy information holder owner. */
    public static final String COPY_INFO_OWNER_VALUE = "copyInfoOwner";

    /** Table value id naming the copy mode enum owner. */
    public static final String COPY_MODE_OWNER_VALUE = "copyModeOwner";

    /** Table value id naming the host utility {@code util.B}. */
    public static final String UTIL_B_OWNER_VALUE = "utilBOwner";

    /** Table value id naming the canvas-to-local transform interface. */
    public static final String TRANSFORM_INTERFACE_OWNER_VALUE = "transformInterfaceOwner";

    /** Table value id naming the morph target helper {@code morphTarget.C}. */
    public static final String MORPH_C_OWNER_VALUE = "morphCOwner";

    /** Table value id naming the morph target helper {@code morphTarget.y}. */
    public static final String MORPH_Y_OWNER_VALUE = "morphYOwner";

    /** Table value id naming the morph target helper {@code morphTarget.x}. */
    public static final String MORPH_X_OWNER_VALUE = "morphXOwner";

    /** Table value id naming the conflict polygon owner. */
    public static final String CONFLICT_POLY_OWNER_VALUE = "conflictPolyOwner";

    /** Table value id naming the rotation helper {@code CRotationDeformer$a}. */
    public static final String ROT_HELPER_OWNER_VALUE = "rotHelperOwner";

    /** Table value id naming the sorting-layer enum owner. */
    public static final String SORTING_LAYER_OWNER_VALUE = "sortingLayerOwner";

    /** Table value id naming the sorting-layer enum value owner. */
    public static final String SORTING_LAYER_VALUE_OWNER_VALUE = "sortingLayerValueOwner";

    /** Table value id naming the base mesh owner. */
    public static final String MESH_BASE_OWNER_VALUE = "meshBaseOwner";

    /** Table value id naming the float GPU buffer owner. */
    public static final String FLOAT_BUFFER_OWNER_VALUE = "floatBufferOwner";

    /** Table value id naming the int GPU buffer owner. */
    public static final String INT_BUFFER_OWNER_VALUE = "intBufferOwner";

    /** Table value id naming the {@code CColor} companion. */
    public static final String CCOLOR_COMPANION_OWNER_VALUE = "ccolorCompanionOwner";

    /** Table value id naming the host debug gate owner. */
    public static final String DEBUG_FLAG_OWNER_VALUE = "debugFlagOwner";

    private static final Map<String, List<String>> REVIEWED_TABLES = TargetClassTable.load(TARGET_TABLE);

    /**
     * Reviewed value ids backed by a compile-time owner constant of this family.
     *
     * <p>Other hooks quote these owners inside constant descriptors, so the table cannot drive
     * those descriptors directly. Every remaining value id lives only in the table and reaches
     * the hook through {@link #hostValue(String, String)}.</p>
     */
    private static final Map<String, String> PINNED_HOST_VALUES = Map.ofEntries(
            Map.entry(COPY_INFO_OWNER_VALUE, COPY_INFO_OWNER),
            Map.entry(COPY_MODE_OWNER_VALUE, COPY_MODE_OWNER),
            Map.entry(TRANSFORM_INTERFACE_OWNER_VALUE, TRANSFORM_INTERFACE_OWNER),
            Map.entry(ROT_HELPER_OWNER_VALUE, ROT_HELPER_OWNER),
            Map.entry(SORTING_LAYER_OWNER_VALUE, SORTING_LAYER_OWNER),
            Map.entry(SORTING_LAYER_VALUE_OWNER_VALUE, SORTING_LAYER_VALUE_OWNER),
            Map.entry(MESH_BASE_OWNER_VALUE, MESH_BASE_OWNER),
            Map.entry(FLOAT_BUFFER_OWNER_VALUE, FLOAT_BUFFER_OWNER),
            Map.entry(INT_BUFFER_OWNER_VALUE, INT_BUFFER_OWNER),
            Map.entry(CCOLOR_COMPANION_OWNER_VALUE, CCOLOR_COMPANION_OWNER),
            Map.entry(DEBUG_FLAG_OWNER_VALUE, DEBUG_FLAG_OWNER));

    static {
        verifyReviewedTable();
    }

    /**
     * Returns one reviewed table value for an admitted generation.
     *
     * @param cubismVersion reviewed Cubism version
     * @param id table value id this record declares
     * @return the reviewed value
     */
    public static String hostValue(final String cubismVersion, final String id) {
        return TargetClassTable.value(TARGET_TABLE, cubismVersion, id);
    }

    /**
     * Returns one reviewed behavioural flag for an admitted generation.
     *
     * @param cubismVersion reviewed Cubism version
     * @param id table flag id this record declares
     * @return the reviewed flag
     */
    public static boolean hostFlag(final String cubismVersion, final String id) {
        return TargetClassTable.flag(TARGET_TABLE, cubismVersion, id);
    }

    /**
     * Proves that every reviewed table block agrees with this family's owner constants.
     *
     * <p>Other hooks in this family quote some owners inside compile-time descriptors, so the
     * table cannot drive those descriptors directly. This check keeps one reviewed statement: a
     * table block that disagrees with a constant refuses the family instead of weaving a stale
     * descriptor. The overlay shape must also stay consistent, because the loop owner, its
     * descriptor, and the subset affecter support follow the same host generation.</p>
     */
    private static void verifyReviewedTable() {
        for (final String cubismVersion : REVIEWED_TABLES.keySet()) {
            final Map<String, String> values = TargetClassTable.values(TARGET_TABLE, cubismVersion);
            for (final Map.Entry<String, String> pinned : PINNED_HOST_VALUES.entrySet()) {
                final String declared = values.get(pinned.getKey());
                if (!pinned.getValue().equals(declared)) {
                    throw new IllegalStateException("target class table '" + TARGET_TABLE + "' declares '"
                            + pinned.getKey() + "' as " + declared + " but the owner constant is "
                            + pinned.getValue() + " for version " + cubismVersion);
                }
            }
            final boolean legacyOverlayModel = hostFlag(cubismVersion, LEGACY_OVERLAY_MODEL_FLAG);
            final boolean subsetAffecters = hostFlag(cubismVersion, SUPPORTS_SUBSET_AFFECTERS_FLAG);
            final boolean overlayOwnerReviewed = (legacyOverlayModel ? LEGACY_OVERLAY_VIEW_OWNER : OVERLAY_HELPER_OWNER)
                    .equals(values.get(OVERLAY_OWNER_VALUE));
            final boolean viewOwnerReviewed = (legacyOverlayModel ? LEGACY_OVERLAY_VIEW_OWNER : OVERLAY_VIEW_OWNER)
                    .equals(values.get(OVERLAY_VIEW_OWNER_VALUE));
            final boolean descriptorReviewed = (legacyOverlayModel
                            ? LEGACY_OVERLAY_DESCRIPTOR
                            : OVERLAY_HELPER_DESCRIPTOR)
                    .equals(values.get(OVERLAY_METHOD_DESCRIPTOR_VALUE));
            if (!overlayOwnerReviewed
                    || !viewOwnerReviewed
                    || !descriptorReviewed
                    || (legacyOverlayModel && subsetAffecters)) {
                throw new IllegalStateException("target class table '" + TARGET_TABLE
                        + "' declares an inconsistent overlay shape for version " + cubismVersion);
            }
        }
    }

    /**
     * Returns whether the reviewed target-class table contains an entry for {@code cubismVersion}.
     *
     * @param cubismVersion reviewed Cubism version string
     * @return {@code true} if reviewed
     */
    public static boolean containsVersion(final String cubismVersion) {
        return REVIEWED_TABLES.containsKey(cubismVersion);
    }

    /**
     * Returns the reviewed target class list for {@code cubismVersion}.
     *
     * @param cubismVersion reviewed Cubism version string
     * @return immutable list of target class internal names
     */
    public static List<String> targetClassesFor(final String cubismVersion) {
        return REVIEWED_TABLES.get(cubismVersion);
    }

    /**
     * Resolves the {@link ModelUpdateTargetTable.Row} matching {@code digest} or {@code version}.
     *
     * @param digest host artifact digest
     * @param version Cubism version string
     * @return matching model-update target row
     */
    public static ModelUpdateTargetTable.Row modelUpdateRow(final HostArtifactDigest digest, final String version) {
        ModelUpdateTargetTable.Row versionMatch = null;
        for (final ModelUpdateTargetTable.Row row : ModelUpdateTargetTable.all()) {
            if (row.digest().equals(digest)) {
                return row;
            }
            if (row.version().equals(version)) {
                versionMatch = row;
            }
        }
        if (versionMatch != null) {
            return versionMatch;
        }
        throw new IllegalStateException("no model-update row for version " + version);
    }
}
