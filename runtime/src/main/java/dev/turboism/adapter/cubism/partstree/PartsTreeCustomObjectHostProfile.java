package dev.turboism.adapter.cubism.partstree;

import dev.turboism.adapter.cubism.customtree.CustomTreeHostProfile;
import dev.turboism.adapter.cubism.customtree.TreeNodeSelectors;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.CubismVersionAdapter;
import dev.turboism.mapping.verification.CubismVersionAdapter.VersionFacts;
import dev.turboism.mapping.verification.HostArtifactDigest;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed per-version Parts palette, tree-node, and Inspector selector profile backed by
 * {@code target-classes/parts-tree-custom-object.json}.
 *
 * @param hostVersion the host version
 * @param partsPanelOwner the parts panel owner
 * @param partsTableModelOwner the parts table model owner
 * @param inspectorCtrlOwner the inspector ctrl owner
 * @param partsTreeTablePrefix the parts tree table prefix
 * @param buildTreeMethod the build tree method
 * @param buildTreeDesc the build tree desc
 * @param buildTreeDescPrefix the build tree desc prefix
 * @param attachTableMethod the attach table method
 * @param attachTableDesc the attach table desc
 * @param tableValueMethod the table value method
 * @param tableValueDesc the table value desc
 * @param inspectorSetSelectionMethod the inspector set selection method
 * @param inspectorSetSelectionDesc the inspector set selection desc
 * @param treeCellRendererClass the tree cell renderer class
 * @param partsVisualMetaClass the parts visual meta class
 * @param inspectorContainerClass the inspector container class
 * @param treeNodeBaseClass the tree node base class
 * @param nodeSelectors the node selectors
 */
public record PartsTreeCustomObjectHostProfile(
        String hostVersion,
        String partsPanelOwner,
        String partsTableModelOwner,
        String inspectorCtrlOwner,
        String partsTreeTablePrefix,
        String buildTreeMethod,
        String buildTreeDesc,
        String buildTreeDescPrefix,
        String attachTableMethod,
        String attachTableDesc,
        String tableValueMethod,
        String tableValueDesc,
        String inspectorSetSelectionMethod,
        String inspectorSetSelectionDesc,
        String treeCellRendererClass,
        String partsVisualMetaClass,
        String inspectorContainerClass,
        String treeNodeBaseClass,
        NodeSelectors nodeSelectors)
        implements CustomTreeHostProfile {

    /** Table. */
    public static final String TABLE = "parts-tree-custom-object";

    private static final String PARTS_PANEL_OWNER_KEY = "partsPanelOwner";
    private static final String PARTS_TABLE_MODEL_OWNER_KEY = "partsTableModelOwner";
    private static final String INSPECTOR_CTRL_OWNER_KEY = "inspectorCtrlOwner";
    private static final String PARTS_TREE_TABLE_PREFIX_KEY = "partsTreeTablePrefix";
    private static final String BUILD_TREE_METHOD_KEY = "buildTreeMethod";
    private static final String BUILD_TREE_DESC_KEY = "buildTreeDesc";
    private static final String BUILD_TREE_DESC_PREFIX_KEY = "buildTreeDescPrefix";
    private static final String ATTACH_TABLE_METHOD_KEY = "attachTableMethod";
    private static final String ATTACH_TABLE_DESC_KEY = "attachTableDesc";
    private static final String TABLE_VALUE_METHOD_KEY = "tableValueMethod";
    private static final String TABLE_VALUE_DESC_KEY = "tableValueDesc";
    private static final String INSPECTOR_SET_SELECTION_METHOD_KEY = "inspectorSetSelectionMethod";
    private static final String INSPECTOR_SET_SELECTION_DESC_KEY = "inspectorSetSelectionDesc";
    private static final String TREE_CELL_RENDERER_CLASS_KEY = "treeCellRendererClass";
    private static final String PARTS_VISUAL_META_CLASS_KEY = "partsVisualMetaClass";
    private static final String INSPECTOR_CONTAINER_CLASS_KEY = "inspectorContainerClass";
    private static final String TREE_NODE_BASE_CLASS_KEY = "treeNodeBaseClass";

    private static final CubismVersionAdapter<PartsTreeCustomObjectHostProfile> PROFILES =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, PartsTreeCustomObjectHostProfile::reviewed);

    /**
     * Reviewed obfuscated member names on the shared Cubism tree-node base class.
     *
     * @param getUserObjectMethod the get user object method
     * @param setUserObjectMethod the set user object method
     * @param setGuidMethod the set guid method
     * @param getChildrenMethod the get children method
     * @param setChildrenMethod the set children method
     * @param setNameMethod the set name method
     * @param setVisibleMethod the set visible method
     * @param setLockedMethod the set locked method
     * @param setIdMethod the set id method
     */
    public record NodeSelectors(
            String getUserObjectMethod,
            String setUserObjectMethod,
            String setGuidMethod,
            String getChildrenMethod,
            String setChildrenMethod,
            String setNameMethod,
            String setVisibleMethod,
            String setLockedMethod,
            String setIdMethod) {

        /**
         * Creates a new {@code NodeSelectors} instance.
         *
         * @param getUserObjectMethod the get user object method
         * @param setUserObjectMethod the set user object method
         * @param setGuidMethod the set guid method
         * @param getChildrenMethod the get children method
         * @param setChildrenMethod the set children method
         * @param setNameMethod the set name method
         * @param setVisibleMethod the set visible method
         * @param setLockedMethod the set locked method
         * @param setIdMethod the set id method
         */
        public NodeSelectors {
            final TreeNodeSelectors validated = new TreeNodeSelectors(
                    getUserObjectMethod,
                    setUserObjectMethod,
                    setGuidMethod,
                    getChildrenMethod,
                    setChildrenMethod,
                    setNameMethod,
                    setVisibleMethod,
                    setLockedMethod,
                    setIdMethod);
            getUserObjectMethod = validated.getUserObjectMethod();
            setUserObjectMethod = validated.setUserObjectMethod();
            setGuidMethod = validated.setGuidMethod();
            getChildrenMethod = validated.getChildrenMethod();
            setChildrenMethod = validated.setChildrenMethod();
            setNameMethod = validated.setNameMethod();
            setVisibleMethod = validated.setVisibleMethod();
            setLockedMethod = validated.setLockedMethod();
            setIdMethod = validated.setIdMethod();
        }

        private TreeNodeSelectors toShared() {
            return new TreeNodeSelectors(
                    getUserObjectMethod,
                    setUserObjectMethod,
                    setGuidMethod,
                    getChildrenMethod,
                    setChildrenMethod,
                    setNameMethod,
                    setVisibleMethod,
                    setLockedMethod,
                    setIdMethod);
        }

        private static NodeSelectors fromShared(final TreeNodeSelectors selectors) {
            return new NodeSelectors(
                    selectors.getUserObjectMethod(),
                    selectors.setUserObjectMethod(),
                    selectors.setGuidMethod(),
                    selectors.getChildrenMethod(),
                    selectors.setChildrenMethod(),
                    selectors.setNameMethod(),
                    selectors.setVisibleMethod(),
                    selectors.setLockedMethod(),
                    selectors.setIdMethod());
        }
    }

    /**
     * Creates a new {@code PartsTreeCustomObjectHostProfile} instance.
     *
     * @param hostVersion the host version
     * @param partsPanelOwner the parts panel owner
     * @param partsTableModelOwner the parts table model owner
     * @param inspectorCtrlOwner the inspector ctrl owner
     * @param partsTreeTablePrefix the parts tree table prefix
     * @param buildTreeMethod the build tree method
     * @param buildTreeDesc the build tree desc
     * @param buildTreeDescPrefix the build tree desc prefix
     * @param attachTableMethod the attach table method
     * @param attachTableDesc the attach table desc
     * @param tableValueMethod the table value method
     * @param tableValueDesc the table value desc
     * @param inspectorSetSelectionMethod the inspector set selection method
     * @param inspectorSetSelectionDesc the inspector set selection desc
     * @param treeCellRendererClass the tree cell renderer class
     * @param partsVisualMetaClass the parts visual meta class
     * @param inspectorContainerClass the inspector container class
     * @param treeNodeBaseClass the tree node base class
     * @param nodeSelectors the node selectors
     */
    public PartsTreeCustomObjectHostProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        partsPanelOwner = Requirements.text(partsPanelOwner, PARTS_PANEL_OWNER_KEY);
        if (partsTableModelOwner != null) {
            partsTableModelOwner = Requirements.text(partsTableModelOwner, PARTS_TABLE_MODEL_OWNER_KEY);
        }
        inspectorCtrlOwner = Requirements.text(inspectorCtrlOwner, INSPECTOR_CTRL_OWNER_KEY);
        partsTreeTablePrefix = Requirements.text(partsTreeTablePrefix, PARTS_TREE_TABLE_PREFIX_KEY);
        buildTreeMethod = Requirements.text(buildTreeMethod, BUILD_TREE_METHOD_KEY);
        buildTreeDesc = Requirements.text(buildTreeDesc, BUILD_TREE_DESC_KEY);
        buildTreeDescPrefix = Requirements.text(buildTreeDescPrefix, BUILD_TREE_DESC_PREFIX_KEY);
        attachTableMethod = Requirements.text(attachTableMethod, ATTACH_TABLE_METHOD_KEY);
        attachTableDesc = Requirements.text(attachTableDesc, ATTACH_TABLE_DESC_KEY);
        tableValueMethod = Requirements.text(tableValueMethod, TABLE_VALUE_METHOD_KEY);
        tableValueDesc = Requirements.text(tableValueDesc, TABLE_VALUE_DESC_KEY);
        inspectorSetSelectionMethod =
                Requirements.text(inspectorSetSelectionMethod, INSPECTOR_SET_SELECTION_METHOD_KEY);
        inspectorSetSelectionDesc = Requirements.text(inspectorSetSelectionDesc, INSPECTOR_SET_SELECTION_DESC_KEY);
        treeCellRendererClass = Requirements.text(treeCellRendererClass, TREE_CELL_RENDERER_CLASS_KEY);
        partsVisualMetaClass = Requirements.text(partsVisualMetaClass, PARTS_VISUAL_META_CLASS_KEY);
        inspectorContainerClass = Requirements.text(inspectorContainerClass, INSPECTOR_CONTAINER_CLASS_KEY);
        treeNodeBaseClass = Requirements.text(treeNodeBaseClass, TREE_NODE_BASE_CLASS_KEY);
        nodeSelectors = Objects.requireNonNull(nodeSelectors, "nodeSelectors");
    }

    @Override
    public String panelOwner() {
        return partsPanelOwner;
    }

    @Override
    public String treeTablePrefix() {
        return partsTreeTablePrefix;
    }

    @Override
    public TreeNodeSelectors treeNodeSelectors() {
        return nodeSelectors.toShared();
    }

    /**
     * Resolves the reviewed profile for a verified Cubism host artifact digest.
     *
     * @param artifact the artifact
     * @return the for artifact
     */
    public static Optional<PartsTreeCustomObjectHostProfile> forArtifact(final HostArtifactDigest artifact) {
        return PROFILES.forArtifact(artifact);
    }

    /**
     * Resolves the reviewed profile for a declared Cubism Editor version string.
     *
     * @param version the version
     * @return the for reviewed version
     */
    public static Optional<PartsTreeCustomObjectHostProfile> forReviewedVersion(final String version) {
        if (version == null) {
            return Optional.empty();
        }
        return PROFILES.forReviewedVersion(version);
    }

    /**
     * Returns the default profile used when running outside a reviewed host artifact digest.
     *
     * @return the default profile
     */
    public static PartsTreeCustomObjectHostProfile defaultProfile() {
        return forReviewedVersion(CustomTreeHostProfile.latestVersion(TABLE))
                .orElseThrow(() -> new IllegalStateException("Missing default parts-tree-custom-object profile."));
    }

    private static PartsTreeCustomObjectHostProfile reviewed(final VersionFacts facts) {
        final String panel = facts.value(PARTS_PANEL_OWNER_KEY);
        final String tableModel =
                TargetClassTable.values(TABLE, facts.version()).get(PARTS_TABLE_MODEL_OWNER_KEY);
        final String inspector = facts.value(INSPECTOR_CTRL_OWNER_KEY);
        final List<String> expectedDeclared =
                tableModel != null ? List.of(panel, tableModel, inspector) : List.of(panel, inspector);
        CustomTreeHostProfile.validateDeclaredScope(TABLE, facts, expectedDeclared);
        return new PartsTreeCustomObjectHostProfile(
                facts.version(),
                panel,
                tableModel,
                inspector,
                facts.value(PARTS_TREE_TABLE_PREFIX_KEY),
                facts.value(BUILD_TREE_METHOD_KEY),
                facts.value(BUILD_TREE_DESC_KEY),
                facts.value(BUILD_TREE_DESC_PREFIX_KEY),
                facts.value(ATTACH_TABLE_METHOD_KEY),
                facts.value(ATTACH_TABLE_DESC_KEY),
                facts.value(TABLE_VALUE_METHOD_KEY),
                facts.value(TABLE_VALUE_DESC_KEY),
                facts.value(INSPECTOR_SET_SELECTION_METHOD_KEY),
                facts.value(INSPECTOR_SET_SELECTION_DESC_KEY),
                facts.value(TREE_CELL_RENDERER_CLASS_KEY),
                facts.value(PARTS_VISUAL_META_CLASS_KEY),
                facts.value(INSPECTOR_CONTAINER_CLASS_KEY),
                facts.value(TREE_NODE_BASE_CLASS_KEY),
                NodeSelectors.fromShared(TreeNodeSelectors.fromFacts(facts)));
    }
}
