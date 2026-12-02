package dev.turboism.adapter.cubism.optimization.renderpass;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.internal.ReviewedVersions;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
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
 */
public record RenderPassTraversalTarget(
        HostArtifactDigest digest,
        String version,
        String renderSystemOwner,
        String renderImplDescriptor,
        String shaderHelperOwner,
        boolean hasRecursiveTraverseMethod,
        int expectedSites) {

    /** Reviewed Cubism versions sharing the render-pass traversal and draw-label shapes. */
    public static final Set<String> SUPPORTED_VERSIONS = ReviewedVersions.since("5.0.00");

    /** Target-class table resource base name under {@code target-classes/}. */
    public static final String TARGET_TABLE = "render-pass-traversal";

    /** Table value id naming the render system that owns the render pass. */
    private static final String RENDER_SYSTEM_OWNER_VALUE = "renderSystemOwner";

    /** Table value id naming the private render implementation descriptor. */
    private static final String RENDER_IMPL_DESCRIPTOR_VALUE = "renderImplDescriptor";

    /** Table value id naming the shader error helper. */
    private static final String SHADER_HELPER_OWNER_VALUE = "shaderHelperOwner";

    /** Table flag id stating whether traversal recurses through its own method. */
    private static final String HAS_RECURSIVE_TRAVERSE_METHOD_FLAG = "hasRecursiveTraverseMethod";

    /** Table value id naming the proven rewrite-site count. */
    private static final String EXPECTED_SITES_VALUE = "expectedSites";

    /** Render system internal class name on Cubism 5.0.x–5.2.x. */
    public static final String RENDER_SYSTEM_50 = "com/live2d/graphics3d/rendering/d";

    /** Render system internal class name on Cubism 5.3.x. */
    public static final String RENDER_SYSTEM_53 = "com/live2d/graphics3d/rendering/e";

    /** Private render-pass implementation method name across all reviewed versions. */
    public static final String RENDER_IMPL_METHOD = "b";

    /** Descriptor of {@code rendering/d.b} on Cubism 5.0.x–5.2.x. */
    public static final String RENDER_IMPL_DESCRIPTOR_50 = "(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;Z)V";

    /** Descriptor of {@code rendering/e.b} on Cubism 5.3.x. */
    public static final String RENDER_IMPL_DESCRIPTOR_53 = "(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;ZZ)V";

    /** Recursive entity traversal method name on Cubism 5.3.x. */
    public static final String TRAVERSE_METHOD = "a";

    /** Descriptor of {@code rendering/e.a(GEntity, Z, Z, Z, ArrayList)}. */
    public static final String TRAVERSE_DESCRIPTOR =
            "(Lcom/live2d/graphics3d/entity/GEntity;ZZZLjava/util/ArrayList;)V";

    /** Shader error helper owner on Cubism 5.0.x–5.1.x. */
    public static final String SHADER_HELPER_50 = "com/live2d/graphics3d/shader/w";

    /** Shader error helper owner on Cubism 5.2.x. */
    public static final String SHADER_HELPER_52 = "com/live2d/graphics3d/shader/y";

    /** Shader error helper owner on Cubism 5.3.x. */
    public static final String SHADER_HELPER_53 = "com/live2d/graphics3d/shader/A";

    /** Entity owner exposing child collections, enabled flag, and renderer cache. */
    public static final String ENTITY_OWNER = "com/live2d/graphics3d/entity/GEntity";

    /** Child collection owner exposing the backing {@code java.util.List}. */
    public static final String ENTITIES_OWNER = "com/live2d/graphics3d/entity/Entities";

    /** Base renderer component owner. */
    public static final String RENDERER_OWNER = "com/live2d/graphics3d/component/AGRenderer";

    /** Group renderer component owner. */
    public static final String GROUP_RENDERER_OWNER = "com/live2d/graphics3d/component/GGroupRenderer";

    /** Concrete {@code ArrayList} subclass used for the render list field. */
    public static final String CARRAY_LIST_OWNER = "com/live2d/type/CArrayList";

    /** Sorting-info component owner. */
    public static final String SORTING_INFO_OWNER = "com/live2d/graphics3d/component/a/b";

    /** Shader error helper method the rewritten traversal calls. */
    public static final String SHADER_DEFAULT_METHOD = "a";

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
    private static final Set<String> REVIEWED_RENDER_SYSTEMS = Set.of(RENDER_SYSTEM_50, RENDER_SYSTEM_53);

    /** Render implementation descriptors the reviewed table may name. */
    private static final Set<String> REVIEWED_RENDER_IMPL_DESCRIPTORS =
            Set.of(RENDER_IMPL_DESCRIPTOR_50, RENDER_IMPL_DESCRIPTOR_53);

    /** Shader error helpers the reviewed table may name across admitted generations. */
    private static final Set<String> REVIEWED_SHADER_HELPERS =
            Set.of(SHADER_HELPER_50, SHADER_HELPER_52, SHADER_HELPER_53);

    /** Proven rewrite-site counts the reviewed table may name. */
    private static final Set<Integer> REVIEWED_SITE_COUNTS = Set.of(EXPECTED_SITES_50, EXPECTED_SITES_53);

    private static final String GET_CHILDREN_METHOD = "getChildren";
    private static final String GET_CHILDREN_DESCRIPTOR = "()Lcom/live2d/graphics3d/entity/Entities;";
    private static final String GET_ENABLED_METHOD = "getEnabled";
    private static final String BOOLEAN_GETTER_DESCRIPTOR = "()Z";
    private static final String GET_IGNORE_GROUP_METHOD = "getIgnoreGroupRenderer";
    private static final String GET_RENDERER_METHOD = "getRenderer";
    private static final String GET_RENDERER_DESCRIPTOR = "()Lcom/live2d/graphics3d/component/AGRenderer;";
    private static final String GET_LIST_METHOD = "getList";
    private static final String GET_LIST_DESCRIPTOR = "()Ljava/util/List;";
    private static final String GET_SORTING_INFO_METHOD = "getSortingInfo";
    private static final String GET_SORTING_INFO_DESCRIPTOR =
            "(Lcom/live2d/graphics3d/GCamera;)Lcom/live2d/graphics3d/component/a/b;";

    /** Validates non-null metadata fields. */
    public RenderPassTraversalTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(renderSystemOwner, "renderSystemOwner");
        Objects.requireNonNull(renderImplDescriptor, "renderImplDescriptor");
        Objects.requireNonNull(shaderHelperOwner, "shaderHelperOwner");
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
     * <p>A compatibility-bound host carries a digest that no review covers, so the digest-keyed
     * lookup cannot answer it. The declared reviewed generation selects the same contract, and the
     * installer still proves that contract against the loaded bytes before it weaves.</p>
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<RenderPassTraversalTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.artifactOf(cubismVersion).flatMap(RenderPassTraversalTarget::of);
    }

    /**
     * Returns every reviewed target across all admitted Cubism releases in chronological order.
     *
     * @return immutable list of reviewed targets
     */
    public static List<RenderPassTraversalTarget> all() {
        return ReviewedHostArtifacts.all().stream()
                .flatMap(artifact -> of(artifact).stream())
                .toList();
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
        deps.add(new Dep(ENTITY_OWNER, GET_ENABLED_METHOD, BOOLEAN_GETTER_DESCRIPTOR));
        deps.add(new Dep(ENTITY_OWNER, GET_RENDERER_METHOD, GET_RENDERER_DESCRIPTOR));
        deps.add(new Dep(ENTITIES_OWNER, GET_LIST_METHOD, GET_LIST_DESCRIPTOR));
        deps.add(new Dep(RENDERER_OWNER, GET_ENABLED_METHOD, BOOLEAN_GETTER_DESCRIPTOR));
        deps.add(new Dep(RENDERER_OWNER, GET_SORTING_INFO_METHOD, GET_SORTING_INFO_DESCRIPTOR));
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
                expectedSites);
    }

    /** Identifies a reviewed host member required by the rewritten bytecode. */
    public record Dep(String owner, String name, String descriptor) {
        /** Validates non-null dependency coordinates. */
        public Dep {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }
}
