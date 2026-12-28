package dev.turboism.adapter.cubism.deformertree;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.CubismVersionAdapter;
import dev.turboism.mapping.verification.CubismVersionAdapter.VersionFacts;
import dev.turboism.mapping.verification.HostArtifactDigest;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed per-version Deformer palette and tree-node selector profile backed by
 * {@code target-classes/deformer-tree-custom-object.json}.
 */
public record DeformerTreeCustomObjectHostProfile(
        String hostVersion,
        String deformerPanelOwner,
        String deformerTreeTablePrefix,
        String buildTreeMethod,
        String buildTreeDesc,
        String attachTableMethod,
        String attachTableDesc,
        String treeCellRendererClass,
        String treeNodeBaseClass,
        NodeSelectors nodeSelectors) {

    /** Target-class table name for Deformer tree custom-object bindings. */
    public static final String TABLE = "deformer-tree-custom-object";

    private static final String DEFORMER_PANEL_OWNER_KEY = "deformerPanelOwner";
    private static final String DEFORMER_TREE_TABLE_PREFIX_KEY = "deformerTreeTablePrefix";
    private static final String BUILD_TREE_METHOD_KEY = "buildTreeMethod";
    private static final String BUILD_TREE_DESC_KEY = "buildTreeDesc";
    private static final String ATTACH_TABLE_METHOD_KEY = "attachTableMethod";
    private static final String ATTACH_TABLE_DESC_KEY = "attachTableDesc";
    private static final String TREE_CELL_RENDERER_CLASS_KEY = "treeCellRendererClass";
    private static final String TREE_NODE_BASE_CLASS_KEY = "treeNodeBaseClass";
    private static final String NODE_GET_USER_OBJECT_METHOD_KEY = "nodeGetUserObjectMethod";
    private static final String NODE_SET_USER_OBJECT_METHOD_KEY = "nodeSetUserObjectMethod";
    private static final String NODE_SET_GUID_METHOD_KEY = "nodeSetGuidMethod";
    private static final String NODE_GET_CHILDREN_METHOD_KEY = "nodeGetChildrenMethod";
    private static final String NODE_SET_CHILDREN_METHOD_KEY = "nodeSetChildrenMethod";
    private static final String NODE_SET_NAME_METHOD_KEY = "nodeSetNameMethod";
    private static final String NODE_SET_VISIBLE_METHOD_KEY = "nodeSetVisibleMethod";
    private static final String NODE_SET_LOCKED_METHOD_KEY = "nodeSetLockedMethod";
    private static final String NODE_SET_ID_METHOD_KEY = "nodeSetIdMethod";

    private static final CubismVersionAdapter<DeformerTreeCustomObjectHostProfile> PROFILES =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, DeformerTreeCustomObjectHostProfile::reviewed);

    /** Reviewed obfuscated member names on the shared Cubism tree-node base class. */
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
         * Validates that all reviewed tree-node selector method names are non-blank.
         *
         * @param getUserObjectMethod obfuscated method name for reading a node's user object
         * @param setUserObjectMethod obfuscated method name for setting a node's user object
         * @param setGuidMethod obfuscated method name for assigning a node's GUID
         * @param getChildrenMethod obfuscated method name for reading child nodes
         * @param setChildrenMethod obfuscated method name for replacing child nodes
         * @param setNameMethod obfuscated method name for setting a node's display name
         * @param setVisibleMethod obfuscated method name for toggling a node's visibility
         * @param setLockedMethod obfuscated method name for toggling a node's lock state
         * @param setIdMethod obfuscated method name for assigning a node's identifier
         */
        public NodeSelectors {
            getUserObjectMethod = Requirements.text(getUserObjectMethod, NODE_GET_USER_OBJECT_METHOD_KEY);
            setUserObjectMethod = Requirements.text(setUserObjectMethod, NODE_SET_USER_OBJECT_METHOD_KEY);
            setGuidMethod = Requirements.text(setGuidMethod, NODE_SET_GUID_METHOD_KEY);
            getChildrenMethod = Requirements.text(getChildrenMethod, NODE_GET_CHILDREN_METHOD_KEY);
            setChildrenMethod = Requirements.text(setChildrenMethod, NODE_SET_CHILDREN_METHOD_KEY);
            setNameMethod = Requirements.text(setNameMethod, NODE_SET_NAME_METHOD_KEY);
            setVisibleMethod = Requirements.text(setVisibleMethod, NODE_SET_VISIBLE_METHOD_KEY);
            setLockedMethod = Requirements.text(setLockedMethod, NODE_SET_LOCKED_METHOD_KEY);
            setIdMethod = Requirements.text(setIdMethod, NODE_SET_ID_METHOD_KEY);
        }
    }

    /**
     * Validates that all reviewed Deformer palette and tree-node host profile fields are present.
     *
     * @param hostVersion reviewed Cubism Editor host version string
     * @param deformerPanelOwner internal class name of the Deformer palette owner
     * @param deformerTreeTablePrefix internal class-name prefix of the Deformer tree-table
     * @param buildTreeMethod obfuscated method name that builds the Deformer tree model
     * @param buildTreeDesc JVM method descriptor of {@code buildTreeMethod}
     * @param attachTableMethod obfuscated method name that attaches the Deformer tree-table
     * @param attachTableDesc JVM method descriptor of {@code attachTableMethod}
     * @param treeCellRendererClass internal class name of the Deformer tree cell renderer
     * @param treeNodeBaseClass internal class name of the shared Cubism tree-node base class
     * @param nodeSelectors reviewed tree-node member selectors
     */
    public DeformerTreeCustomObjectHostProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        deformerPanelOwner = Requirements.text(deformerPanelOwner, DEFORMER_PANEL_OWNER_KEY);
        deformerTreeTablePrefix = Requirements.text(deformerTreeTablePrefix, DEFORMER_TREE_TABLE_PREFIX_KEY);
        buildTreeMethod = Requirements.text(buildTreeMethod, BUILD_TREE_METHOD_KEY);
        buildTreeDesc = Requirements.text(buildTreeDesc, BUILD_TREE_DESC_KEY);
        attachTableMethod = Requirements.text(attachTableMethod, ATTACH_TABLE_METHOD_KEY);
        attachTableDesc = Requirements.text(attachTableDesc, ATTACH_TABLE_DESC_KEY);
        treeCellRendererClass = Requirements.text(treeCellRendererClass, TREE_CELL_RENDERER_CLASS_KEY);
        treeNodeBaseClass = Requirements.text(treeNodeBaseClass, TREE_NODE_BASE_CLASS_KEY);
        nodeSelectors = Objects.requireNonNull(nodeSelectors, "nodeSelectors");
    }

    /**
     * Resolves the reviewed profile for a verified Cubism host artifact digest.
     *
     * @param artifact verified host artifact digest
     * @return matching reviewed profile when recognized
     */
    public static Optional<DeformerTreeCustomObjectHostProfile> forArtifact(final HostArtifactDigest artifact) {
        return PROFILES.forArtifact(artifact);
    }

    /**
     * Resolves the reviewed profile for a declared Cubism Editor version string.
     *
     * @param version declared Cubism Editor version string
     * @return matching reviewed profile when recognized
     */
    public static Optional<DeformerTreeCustomObjectHostProfile> forReviewedVersion(final String version) {
        if (version == null) {
            return Optional.empty();
        }
        return PROFILES.forReviewedVersion(version);
    }

    /**
     * Returns the default profile used when running outside a reviewed host artifact digest.
     *
     * @return latest reviewed Deformer tree host profile
     */
    public static DeformerTreeCustomObjectHostProfile defaultProfile() {
        String latest = null;
        for (final String version : TargetClassTable.load(TABLE).keySet()) {
            latest = version;
        }
        return forReviewedVersion(latest)
                .orElseThrow(() -> new IllegalStateException("Missing default deformer-tree-custom-object profile."));
    }

    private static DeformerTreeCustomObjectHostProfile reviewed(final VersionFacts facts) {
        final String panel = facts.value(DEFORMER_PANEL_OWNER_KEY);
        final List<String> expectedDeclared = List.of(panel);
        final List<String> declared = facts.classes();
        if (!declared.equals(expectedDeclared)) {
            throw new IllegalStateException(TABLE + " scopes " + declared + " for version " + facts.version()
                    + " but names " + expectedDeclared);
        }
        return new DeformerTreeCustomObjectHostProfile(
                facts.version(),
                panel,
                facts.value(DEFORMER_TREE_TABLE_PREFIX_KEY),
                facts.value(BUILD_TREE_METHOD_KEY),
                facts.value(BUILD_TREE_DESC_KEY),
                facts.value(ATTACH_TABLE_METHOD_KEY),
                facts.value(ATTACH_TABLE_DESC_KEY),
                facts.value(TREE_CELL_RENDERER_CLASS_KEY),
                facts.value(TREE_NODE_BASE_CLASS_KEY),
                new NodeSelectors(
                        facts.value(NODE_GET_USER_OBJECT_METHOD_KEY),
                        facts.value(NODE_SET_USER_OBJECT_METHOD_KEY),
                        facts.value(NODE_SET_GUID_METHOD_KEY),
                        facts.value(NODE_GET_CHILDREN_METHOD_KEY),
                        facts.value(NODE_SET_CHILDREN_METHOD_KEY),
                        facts.value(NODE_SET_NAME_METHOD_KEY),
                        facts.value(NODE_SET_VISIBLE_METHOD_KEY),
                        facts.value(NODE_SET_LOCKED_METHOD_KEY),
                        facts.value(NODE_SET_ID_METHOD_KEY)));
    }
}
