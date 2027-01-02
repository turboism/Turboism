package dev.turboism.adapter.cubism.optimization.renderpass;

import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Reviewed render-system traversal and debug-label allocation targets across all admitted Cubism
 * Editor versions.
 *
 * <p>Across reviewed generations the render system lives in one internal class per generation:
 * {@code com/live2d/graphics3d/rendering/d} delegates scene traversal through
 * {@code GEntity.traverse(Function2)}, and {@code com/live2d/graphics3d/rendering/e} recurses through
 * {@code e.a(GEntity, boolean, boolean, boolean, ArrayList)}. The reviewed
 * {@code target-classes/render-pass-traversal} table states the render system, its render
 * implementation descriptor, the shader error helper, the recursive-traversal flag, and the
 * proven rewrite-site count per generation, so this record only carries the selection.</p>
 *
 * <p>Traversal uses {@code Entities.iterator()}, reads {@code GEntity.getRenderer()} repeatedly per
 * entity, iterates sorted renderer lists with {@code Iterator}, and constructs {@code pre draw[i]}
 * and {@code post draw[i]} strings on every mesh draw call.</p>
 *
 * @param digest the digest
 * @param version the version
 * @param renderSystemOwner the render system owner
 * @param renderImplDescriptor the render impl descriptor
 * @param shaderHelperOwner the shader helper owner
 * @param hasRecursiveTraverseMethod whether has recursive traverse method
 * @param hasIgnoreGroupRenderer whether has ignore group renderer
 * @param hasPartRelativeDrawOrder whether has part relative draw order
 * @param hasAliasRelativeDrawOrder whether has alias relative draw order
 * @param matrixValuesMethod the matrix values method
 * @param matrixValuesDescriptor the matrix values descriptor
 * @param sortingLayerType the sorting layer type
 * @param expectedSites the expected sites
 */
public record RenderPassTraversalTarget(
        HostArtifactDigest digest,
        String version,
        String renderSystemOwner,
        String renderImplDescriptor,
        String shaderHelperOwner,
        boolean hasRecursiveTraverseMethod,
        boolean hasIgnoreGroupRenderer,
        boolean hasPartRelativeDrawOrder,
        boolean hasAliasRelativeDrawOrder,
        String matrixValuesMethod,
        String matrixValuesDescriptor,
        String sortingLayerType,
        int expectedSites) {

    /** Target-class table resource base name under {@code target-classes/}. */
    public static final String TARGET_TABLE = "render-pass-traversal";

    /** Reviewed Cubism versions sharing the render-pass traversal and draw-label shapes. */
    public static final Set<String> SUPPORTED_VERSIONS = TargetClassTable.supportedVersions(TARGET_TABLE);

    /** Table value id naming the render system that owns the render pass. */
    private static final String RENDER_SYSTEM_OWNER_VALUE = "renderSystemOwner";

    /** Table value id naming the private render implementation descriptor. */
    private static final String RENDER_IMPL_DESCRIPTOR_VALUE = "renderImplDescriptor";

    /** Table value id naming the shader error helper. */
    private static final String SHADER_HELPER_OWNER_VALUE = "shaderHelperOwner";

    /** Table flag id stating whether traversal recurses through its own method. */
    private static final String HAS_RECURSIVE_TRAVERSE_METHOD_FLAG = "hasRecursiveTraverseMethod";

    /** Table flag id stating whether {@code GEntity.setIgnoreGroupRenderer} exists. */
    private static final String HAS_IGNORE_GROUP_RENDERER_FLAG = "hasIgnoreGroupRenderer";

    /** Table flag id stating whether {@code CPart.setRelativeDrawOrder} exists. */
    private static final String HAS_PART_RELATIVE_DRAW_ORDER_FLAG = "hasPartRelativeDrawOrder";

    /** Table flag id stating whether {@code CAlias.setRelativeDrawOrder} exists. */
    private static final String HAS_ALIAS_RELATIVE_DRAW_ORDER_FLAG = "hasAliasRelativeDrawOrder";

    /** Table value id naming {@code GMatrix44}'s float-array getter method. */
    private static final String MATRIX_VALUES_METHOD_VALUE = "matrixValuesMethod";

    /** Table value id naming {@code GMatrix44}'s float-array getter descriptor. */
    private static final String MATRIX_VALUES_DESCRIPTOR_VALUE = "matrixValuesDescriptor";

    /** Table value id naming {@code AGRenderer.setSortingLayer}'s parameter type descriptor. */
    private static final String SORTING_LAYER_TYPE_VALUE = "sortingLayerType";

    /** Table value id naming the proven rewrite-site count. */
    private static final String EXPECTED_SITES_VALUE = "expectedSites";

    /** Private render-pass implementation method name across all reviewed versions. */
    public static final String RENDER_IMPL_METHOD = OptimizationRenderHostNames.RENDER_IMPL_METHOD;

    /** Recursive entity traversal method name on Cubism 5.3.x. */
    public static final String TRAVERSE_METHOD = OptimizationRenderHostNames.TRAVERSE_METHOD;

    /** Descriptor of {@code rendering/e.a(GEntity, Z, Z, Z, ArrayList)}. */
    public static final String TRAVERSE_DESCRIPTOR =
            "(Lcom/live2d/graphics3d/entity/GEntity;ZZZLjava/util/ArrayList;)V";

    /** Entity owner exposing child collections, enabled flag, and renderer cache. */
    public static final String ENTITY_OWNER = "com/live2d/graphics3d/entity/GEntity";

    /** Child collection owner exposing the backing {@code java.util.List}. */
    public static final String ENTITIES_OWNER = "com/live2d/graphics3d/entity/Entities";

    /** Base component owner exposing {@code setEnabled(Z)V}. */
    public static final String COMPONENT_OWNER = "com/live2d/graphics3d/component/GComponent";

    /** Base renderer component owner. */
    public static final String RENDERER_OWNER = "com/live2d/graphics3d/component/AGRenderer";

    /** Group renderer component owner. */
    public static final String GROUP_RENDERER_OWNER = "com/live2d/graphics3d/component/GGroupRenderer";

    /** Drawable model component owner exposing {@code setRelativeDrawOrder(I)V}. */
    public static final String DRAWABLE_OWNER = "com/live2d/cubism/doc/model/drawable/ACDrawable";

    /** Part model component owner exposing {@code setRelativeDrawOrder(I)V} on Cubism 5.3.x. */
    public static final String PART_OWNER = "com/live2d/cubism/doc/model/parts/CPart";

    /** Alias model component owner exposing {@code setRelativeDrawOrder(I)V} on Cubism 5.3.x. */
    public static final String ALIAS_OWNER =
            TargetClassTable.uniqueValue("optimization-render-host-names", "aliasOwner");

    /** Form-animation onion-skin entity owner exposing {@code setRelativeDrawOrder(I)V}. */
    public static final String ONION_SKIN_FORM_OWNER =
            "com/live2d/cubism/view/context/OnionSkinForFormAnimationView$OnionSkinForFormAnimation";

    /** Modeling-view onion-skin entity owner exposing {@code setRelativeDrawOrder(I)V}. */
    public static final String ONION_SKIN_MODEL_OWNER =
            "com/live2d/cubism/view/context/OnionSkinForModelingView$OnionSkinForModel";

    /** Camera owner exposing projection and world-to-camera matrices. */
    public static final String CAMERA_OWNER = "com/live2d/graphics3d/GCamera";

    /** 4x4 matrix owner exposing its backing {@code float[]}. */
    public static final String MATRIX_OWNER = "com/live2d/graphics3d/type/GMatrix44";

    /** Concrete {@code ArrayList} subclass used for the render list field. */
    public static final String CARRAY_LIST_OWNER = "com/live2d/type/CArrayList";

    /** Sorting-info component owner. */
    public static final String SORTING_INFO_OWNER = OptimizationRenderHostNames.SORTING_INFO_OWNER;

    /** Shader error helper method the rewritten traversal calls. */
    public static final String SHADER_DEFAULT_METHOD = OptimizationRenderHostNames.SHADER_DEFAULT_METHOD;

    /**
     * Tail of the shader error helper descriptor every reviewed generation declares; the leading
     * parameter type is the generation's own shader helper owner.
     */
    private static final String SHADER_DEFAULT_DESCRIPTOR_TAIL =
            ";Lcom/jogamp/opengl/GL;Ljava/lang/String;ZILjava/lang/Object;)I";

    /** Expected rewrite site count on Cubism 5.0.x–5.2.x. */
    public static final int EXPECTED_SITES_50 = 8;

    /** Expected rewrite site count on Cubism 5.3.x. */
    public static final int EXPECTED_SITES_53 = 9;

    /** Render systems the reviewed table may name across admitted generations. */
    private static final Set<String> REVIEWED_RENDER_SYSTEMS = OptimizationRenderHostNames.renderSystemValues();

    /** Render implementation descriptors the reviewed table may name. */
    private static final Set<String> REVIEWED_RENDER_IMPL_DESCRIPTORS =
            OptimizationRenderHostNames.renderImplDescriptorValues();

    /** Shader error helpers the reviewed table may name across admitted generations. */
    private static final Set<String> REVIEWED_SHADER_HELPERS = OptimizationRenderHostNames.shaderHelperValues();

    /** Proven rewrite-site counts the reviewed table may name. */
    private static final Set<Integer> REVIEWED_SITE_COUNTS = Set.of(EXPECTED_SITES_50, EXPECTED_SITES_53);

    private static final String GET_CHILDREN_METHOD = "getChildren";
    private static final String GET_CHILDREN_DESCRIPTOR = "()Lcom/live2d/graphics3d/entity/Entities;";
    private static final String GET_PARENT_ENTITY_METHOD = "getParentEntity";
    private static final String GET_OWNER_ENTITY_METHOD = "getOwnerEntity";
    private static final String GET_ENTITY_METHOD = "getEntity";
    private static final String ENTITY_GETTER_DESCRIPTOR = "()Lcom/live2d/graphics3d/entity/GEntity;";
    private static final String GET_SIZE_METHOD = "getSize";
    private static final String INT_GETTER_DESCRIPTOR = "()I";
    private static final String GET_ENABLED_METHOD = "getEnabled";
    private static final String BOOLEAN_GETTER_DESCRIPTOR = "()Z";
    private static final String GET_IGNORE_GROUP_METHOD = "getIgnoreGroupRenderer";
    private static final String GET_RENDERER_METHOD = "getRenderer";
    private static final String GET_RENDERER_DESCRIPTOR = "()Lcom/live2d/graphics3d/component/AGRenderer;";
    private static final String GET_LIST_METHOD = "getList";
    private static final String GET_LIST_DESCRIPTOR = "()Ljava/util/List;";
    private static final String GET_SORTING_INFO_METHOD = "getSortingInfo";
    private static final String GET_SORTING_INFO_DESCRIPTOR = OptimizationRenderHostNames.GET_SORTING_INFO_DESCRIPTOR;
    private static final String GET_PROJECTION_MATRIX_METHOD = "getProjectionMatrix";
    private static final String GET_WORLD_TO_CAMERA_MATRIX_METHOD = "getWorldToCameraMatrix";
    private static final String MATRIX_GETTER_DESCRIPTOR = "()Lcom/live2d/graphics3d/type/GMatrix44;";

    /**
     * Validates non-null metadata fields.
     *
     * @param digest reviewed Cubism JAR digest
     * @param version Cubism Editor version string
     * @param renderSystemOwner internal name of the render system owner class
     * @param renderImplDescriptor JVM descriptor of {@code renderImpl}
     * @param shaderHelperOwner internal name of the shader helper owner class
     * @param hasRecursiveTraverseMethod whether this version uses recursive traversal
     * @param hasIgnoreGroupRenderer whether {@code GEntity.setIgnoreGroupRenderer} exists
     * @param hasPartRelativeDrawOrder whether {@code CPart.setRelativeDrawOrder} exists
     * @param hasAliasRelativeDrawOrder whether {@code CAlias.setRelativeDrawOrder} exists
     * @param matrixValuesMethod externalized {@code GMatrix44} float-array getter method name
     * @param matrixValuesDescriptor JVM descriptor of {@code matrixValuesMethod}
     * @param sortingLayerType JVM field descriptor of the sorting-layer enum type
     * @param expectedSites expected total render-pass rewrite site count
     */
    public RenderPassTraversalTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(renderSystemOwner, "renderSystemOwner");
        Objects.requireNonNull(renderImplDescriptor, "renderImplDescriptor");
        Objects.requireNonNull(shaderHelperOwner, "shaderHelperOwner");
        Objects.requireNonNull(matrixValuesMethod, "matrixValuesMethod");
        Objects.requireNonNull(matrixValuesDescriptor, "matrixValuesDescriptor");
        Objects.requireNonNull(sortingLayerType, "sortingLayerType");
        if (expectedSites <= 0) {
            throw new IllegalArgumentException("expectedSites must be positive: " + expectedSites);
        }
    }

    /**
     * Resolves the reviewed render-pass target for an admitted Cubism artifact digest.
     *
     * @param digest host JAR digest
     * @return reviewed target metadata, or empty when unreviewed
     */
    public static Optional<RenderPassTraversalTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .filter(SUPPORTED_VERSIONS::contains)
                .map(version -> targetForVersion(digest, version));
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<RenderPassTraversalTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, RenderPassTraversalTarget::of);
    }

    /**
     * Returns every reviewed target across all admitted Cubism releases in chronological order.
     *
     * @return immutable list of reviewed targets
     */
    public static List<RenderPassTraversalTarget> all() {
        return ReviewedHostArtifacts.allReviewed(RenderPassTraversalTarget::of);
    }

    /**
     * Returns the exact descriptor of the shader error helper this generation declares.
     *
     * @return the reviewed {@code a(Shader,String,boolean,int,Object) int} descriptor
     */
    public String shaderDefaultDescriptor() {
        return "(L" + shaderHelperOwner + SHADER_DEFAULT_DESCRIPTOR_TAIL;
    }

    /**
     * Returns host methods required by the rewritten render-pass bytecode.
     *
     * @return immutable dependency list verified before arming the transformer
     */
    public List<Dep> dependencies() {
        final List<Dep> deps = new ArrayList<>();
        deps.add(new Dep(ENTITY_OWNER, GET_CHILDREN_METHOD, GET_CHILDREN_DESCRIPTOR));
        deps.add(new Dep(ENTITY_OWNER, GET_PARENT_ENTITY_METHOD, ENTITY_GETTER_DESCRIPTOR));
        deps.add(new Dep(ENTITY_OWNER, GET_ENABLED_METHOD, BOOLEAN_GETTER_DESCRIPTOR));
        deps.add(new Dep(ENTITY_OWNER, GET_RENDERER_METHOD, GET_RENDERER_DESCRIPTOR));
        deps.add(new Dep(ENTITIES_OWNER, GET_LIST_METHOD, GET_LIST_DESCRIPTOR));
        deps.add(new Dep(ENTITIES_OWNER, GET_OWNER_ENTITY_METHOD, ENTITY_GETTER_DESCRIPTOR));
        deps.add(new Dep(ENTITIES_OWNER, GET_PARENT_ENTITY_METHOD, ENTITY_GETTER_DESCRIPTOR));
        deps.add(new Dep(ENTITIES_OWNER, GET_SIZE_METHOD, INT_GETTER_DESCRIPTOR));
        deps.add(new Dep(COMPONENT_OWNER, GET_ENTITY_METHOD, ENTITY_GETTER_DESCRIPTOR));
        deps.add(new Dep(RENDERER_OWNER, GET_ENABLED_METHOD, BOOLEAN_GETTER_DESCRIPTOR));
        deps.add(new Dep(RENDERER_OWNER, GET_SORTING_INFO_METHOD, GET_SORTING_INFO_DESCRIPTOR));
        deps.add(new Dep(CAMERA_OWNER, GET_PROJECTION_MATRIX_METHOD, MATRIX_GETTER_DESCRIPTOR));
        deps.add(new Dep(CAMERA_OWNER, GET_WORLD_TO_CAMERA_MATRIX_METHOD, MATRIX_GETTER_DESCRIPTOR));
        deps.add(new Dep(MATRIX_OWNER, matrixValuesMethod, matrixValuesDescriptor));
        if (hasRecursiveTraverseMethod) {
            deps.add(new Dep(ENTITY_OWNER, GET_IGNORE_GROUP_METHOD, BOOLEAN_GETTER_DESCRIPTOR));
        }
        return List.copyOf(deps);
    }

    /**
     * Resolves one reviewed generation from the target-class table.
     *
     * <p>The table block states every version-varying fact of the generation. A block that names
     * an owner outside the reviewed sets, or scopes a class list without its render system,
     * refuses the hook so a new review cannot widen the rewritten surface.</p>
     */
    private static RenderPassTraversalTarget targetForVersion(final HostArtifactDigest digest, final String version) {
        final String renderSystemOwner = TargetClassTable.value(TARGET_TABLE, version, RENDER_SYSTEM_OWNER_VALUE);
        final String renderImplDescriptor = TargetClassTable.value(TARGET_TABLE, version, RENDER_IMPL_DESCRIPTOR_VALUE);
        final String shaderHelperOwner = TargetClassTable.value(TARGET_TABLE, version, SHADER_HELPER_OWNER_VALUE);
        final boolean hasIgnoreGroupRenderer =
                TargetClassTable.flag(TARGET_TABLE, version, HAS_IGNORE_GROUP_RENDERER_FLAG);
        final boolean hasPartRelativeDrawOrder =
                TargetClassTable.flag(TARGET_TABLE, version, HAS_PART_RELATIVE_DRAW_ORDER_FLAG);
        final boolean hasAliasRelativeDrawOrder =
                TargetClassTable.flag(TARGET_TABLE, version, HAS_ALIAS_RELATIVE_DRAW_ORDER_FLAG);
        final String matrixValuesMethod = TargetClassTable.value(TARGET_TABLE, version, MATRIX_VALUES_METHOD_VALUE);
        final String matrixValuesDescriptor =
                TargetClassTable.value(TARGET_TABLE, version, MATRIX_VALUES_DESCRIPTOR_VALUE);
        final String sortingLayerType = TargetClassTable.value(TARGET_TABLE, version, SORTING_LAYER_TYPE_VALUE);
        final int expectedSites = Integer.parseInt(TargetClassTable.value(TARGET_TABLE, version, EXPECTED_SITES_VALUE));
        if (!TargetClassTable.classes(TARGET_TABLE, version).contains(renderSystemOwner)) {
            throw new IllegalStateException("target class table '" + TARGET_TABLE + "' scopes no render system '"
                    + renderSystemOwner + "' for version " + version);
        }
        if (!REVIEWED_RENDER_SYSTEMS.contains(renderSystemOwner)
                || !REVIEWED_RENDER_IMPL_DESCRIPTORS.contains(renderImplDescriptor)
                || !REVIEWED_SHADER_HELPERS.contains(shaderHelperOwner)
                || !REVIEWED_SITE_COUNTS.contains(expectedSites)) {
            throw new IllegalStateException("target class table '" + TARGET_TABLE
                    + "' names an unreviewed render system, descriptor, shader helper, or site count for version "
                    + version);
        }
        return new RenderPassTraversalTarget(
                digest,
                version,
                renderSystemOwner,
                renderImplDescriptor,
                shaderHelperOwner,
                TargetClassTable.flag(TARGET_TABLE, version, HAS_RECURSIVE_TRAVERSE_METHOD_FLAG),
                hasIgnoreGroupRenderer,
                hasPartRelativeDrawOrder,
                hasAliasRelativeDrawOrder,
                matrixValuesMethod,
                matrixValuesDescriptor,
                sortingLayerType,
                expectedSites);
    }

    /**
     * Identifies a reviewed host member required by the rewritten bytecode.
     *
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     */
    public record Dep(String owner, String name, String descriptor) {
        /**
         * Validates non-null dependency coordinates.
         *
         * @param owner the owner
         * @param name the name
         * @param descriptor the descriptor
         */
        public Dep {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }
}
