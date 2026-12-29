package dev.turboism.adapter.cubism.deformertree;

import dev.turboism.adapter.cubism.customtree.CustomTreeHostProfile;
import dev.turboism.adapter.cubism.customtree.TreeNodeSelectors;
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
        NodeSelectors nodeSelectors)
        implements CustomTreeHostProfile {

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

    @Override
    public String panelOwner() {
        return deformerPanelOwner;
    }

    @Override
    public String treeTablePrefix() {
        return deformerTreeTablePrefix;
    }

    @Override
    public TreeNodeSelectors treeNodeSelectors() {
        return nodeSelectors.toShared();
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
        return forReviewedVersion(CustomTreeHostProfile.latestVersion(TABLE))
                .orElseThrow(() -> new IllegalStateException("Missing default deformer-tree-custom-object profile."));
    }

    private static DeformerTreeCustomObjectHostProfile reviewed(final VersionFacts facts) {
        final String panel = facts.value(DEFORMER_PANEL_OWNER_KEY);
        CustomTreeHostProfile.validateDeclaredScope(TABLE, facts, List.of(panel));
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
                NodeSelectors.fromShared(TreeNodeSelectors.fromFacts(facts)));
    }
}
