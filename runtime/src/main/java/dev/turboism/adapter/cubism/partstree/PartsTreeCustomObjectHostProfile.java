package dev.turboism.adapter.cubism.partstree;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.CubismVersionAdapter;
import dev.turboism.mapping.verification.CubismVersionAdapter.VersionFacts;
import dev.turboism.mapping.verification.HostArtifactDigest;
import java.util.List;
import java.util.Optional;

/**
 * Reviewed per-version Parts palette and Inspector selector profile backed by
 * {@code target-classes/parts-tree-custom-object.json}.
 */
public record PartsTreeCustomObjectHostProfile(
        String hostVersion,
        String partsPanelOwner,
        String partsTableModelOwner,
        String inspectorCtrlOwner,
        String partsTreeTablePrefix,
        String buildTreeMethod,
        String buildTreeDescPrefix,
        String attachTableMethod,
        String attachTableDesc,
        String tableValueMethod,
        String tableValueDesc,
        String inspectorSetSelectionMethod,
        String inspectorSetSelectionDesc) {

    public static final String TABLE = "parts-tree-custom-object";

    private static final String PARTS_PANEL_OWNER_KEY = "partsPanelOwner";
    private static final String PARTS_TABLE_MODEL_OWNER_KEY = "partsTableModelOwner";
    private static final String INSPECTOR_CTRL_OWNER_KEY = "inspectorCtrlOwner";
    private static final String PARTS_TREE_TABLE_PREFIX_KEY = "partsTreeTablePrefix";
    private static final String BUILD_TREE_METHOD_KEY = "buildTreeMethod";
    private static final String BUILD_TREE_DESC_PREFIX_KEY = "buildTreeDescPrefix";
    private static final String ATTACH_TABLE_METHOD_KEY = "attachTableMethod";
    private static final String ATTACH_TABLE_DESC_KEY = "attachTableDesc";
    private static final String TABLE_VALUE_METHOD_KEY = "tableValueMethod";
    private static final String TABLE_VALUE_DESC_KEY = "tableValueDesc";
    private static final String INSPECTOR_SET_SELECTION_METHOD_KEY = "inspectorSetSelectionMethod";
    private static final String INSPECTOR_SET_SELECTION_DESC_KEY = "inspectorSetSelectionDesc";

    private static final CubismVersionAdapter<PartsTreeCustomObjectHostProfile> PROFILES =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, PartsTreeCustomObjectHostProfile::reviewed);

    public PartsTreeCustomObjectHostProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        partsPanelOwner = Requirements.text(partsPanelOwner, PARTS_PANEL_OWNER_KEY);
        partsTableModelOwner = Requirements.text(partsTableModelOwner, PARTS_TABLE_MODEL_OWNER_KEY);
        inspectorCtrlOwner = Requirements.text(inspectorCtrlOwner, INSPECTOR_CTRL_OWNER_KEY);
        partsTreeTablePrefix = Requirements.text(partsTreeTablePrefix, PARTS_TREE_TABLE_PREFIX_KEY);
        buildTreeMethod = Requirements.text(buildTreeMethod, BUILD_TREE_METHOD_KEY);
        buildTreeDescPrefix = Requirements.text(buildTreeDescPrefix, BUILD_TREE_DESC_PREFIX_KEY);
        attachTableMethod = Requirements.text(attachTableMethod, ATTACH_TABLE_METHOD_KEY);
        attachTableDesc = Requirements.text(attachTableDesc, ATTACH_TABLE_DESC_KEY);
        tableValueMethod = Requirements.text(tableValueMethod, TABLE_VALUE_METHOD_KEY);
        tableValueDesc = Requirements.text(tableValueDesc, TABLE_VALUE_DESC_KEY);
        inspectorSetSelectionMethod =
                Requirements.text(inspectorSetSelectionMethod, INSPECTOR_SET_SELECTION_METHOD_KEY);
        inspectorSetSelectionDesc = Requirements.text(inspectorSetSelectionDesc, INSPECTOR_SET_SELECTION_DESC_KEY);
    }

    /** Resolves the reviewed profile for a verified Cubism host artifact digest. */
    public static Optional<PartsTreeCustomObjectHostProfile> forArtifact(final HostArtifactDigest artifact) {
        return PROFILES.forArtifact(artifact);
    }

    /** Resolves the reviewed profile for a declared Cubism Editor version string. */
    public static Optional<PartsTreeCustomObjectHostProfile> forReviewedVersion(final String version) {
        if (version == null) {
            return Optional.empty();
        }
        return PROFILES.forReviewedVersion(version);
    }

    /** Returns the default profile used when running outside a reviewed host artifact digest. */
    public static PartsTreeCustomObjectHostProfile defaultProfile() {
        String latest = null;
        for (final String version : TargetClassTable.load(TABLE).keySet()) {
            latest = version;
        }
        return forReviewedVersion(latest)
                .orElseThrow(() -> new IllegalStateException("Missing default parts-tree-custom-object profile."));
    }

    private static PartsTreeCustomObjectHostProfile reviewed(final VersionFacts facts) {
        final String panel = facts.value(PARTS_PANEL_OWNER_KEY);
        final String tableModel = facts.value(PARTS_TABLE_MODEL_OWNER_KEY);
        final String inspector = facts.value(INSPECTOR_CTRL_OWNER_KEY);
        final List<String> declared = facts.classes();
        if (!declared.equals(List.of(panel, tableModel, inspector))) {
            throw new IllegalStateException(TABLE + " scopes " + declared + " for version " + facts.version()
                    + " but names " + List.of(panel, tableModel, inspector));
        }
        return new PartsTreeCustomObjectHostProfile(
                facts.version(),
                panel,
                tableModel,
                inspector,
                facts.value(PARTS_TREE_TABLE_PREFIX_KEY),
                facts.value(BUILD_TREE_METHOD_KEY),
                facts.value(BUILD_TREE_DESC_PREFIX_KEY),
                facts.value(ATTACH_TABLE_METHOD_KEY),
                facts.value(ATTACH_TABLE_DESC_KEY),
                facts.value(TABLE_VALUE_METHOD_KEY),
                facts.value(TABLE_VALUE_DESC_KEY),
                facts.value(INSPECTOR_SET_SELECTION_METHOD_KEY),
                facts.value(INSPECTOR_SET_SELECTION_DESC_KEY));
    }
}
