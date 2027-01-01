package dev.turboism.adapter.cubism.optimization.warpgrid;

import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Defines reviewed host classes and descriptors for warp grid point interpolation.
 *
 * <p>{@code com.live2d.cubism.doc.model.deformer.warp.o.a} transforms deformer points across a
 * 2D control grid. Isolating cold out-of-bounds extrapolation from the in-bounds loop reduces
 * register pressure and hoists cell-stride invariants while keeping IEEE-754 bit parity.</p>
 *
 * @param digest the digest
 * @param version the version
 */
public record WarpGridInterpolationTarget(HostArtifactDigest digest, String version) {

    /** Internal name of the warp grid helper owner. */
    public static final String OWNER = OptimizationDeformHostNames.WARP_GRID_INTERPOLATION_OWNER;

    /** Hot point-interpolation method name on {@code o}. */
    public static final String METHOD = OptimizationDeformHostNames.WARP_GRID_INTERPOLATION_METHOD;

    /** JVM descriptor of {@code o.a(float[], float[], int, int, int, float[], int, int, boolean)}. */
    public static final String DESCRIPTOR = "([F[FIII[FIIZ)V";

    /** JVM descriptor of the out-of-bounds run delegate returning the next index. */
    public static final String OOB_RUN_DESCRIPTOR = "([F[FIII[FIIZ)I";

    /** Static singleton field name on {@code o}. */
    public static final String SINGLETON_FIELD = OptimizationDeformHostNames.SINGLETON_FIELD3;

    /** Internal name of {@code CSimpleGrid}. */
    public static final String SIMPLE_GRID_OWNER = "com/live2d/cubism/doc/model/deformer/warp/bezier/CSimpleGrid";

    /** Extended normalized inverse-lookup method on {@code CSimpleGrid}. */
    public static final String SIMPLE_GRID_GET01_EX_METHOD = "get01_ex";

    /** Descriptor of {@code CSimpleGrid.get01_ex(float, float, GVector2, float[])}. */
    public static final String SIMPLE_GRID_GET01_EX_DESCRIPTOR = "(FFLcom/live2d/graphics3d/type/GVector2;[F)[F";

    /** Internal name of {@code warp.grid.a} border grid inverse evaluator. */
    public static final String BORDER_GRID_OWNER = OptimizationDeformHostNames.BORDER_GRID_OWNER;

    /** Internal name of {@code warp.grid.a$b} border cell entry. */
    public static final String BORDER_GRID_ITEM_OWNER = OptimizationDeformHostNames.BORDER_GRID_ITEM_OWNER;

    /** Method name of extended border-grid lookup on {@code warp.grid.a}. */
    public static final String BORDER_GRID_METHOD = OptimizationDeformHostNames.BORDER_GRID_METHOD;

    /** Descriptor of {@code warp.grid.a.a(float, float, GVector2, float[])}. */
    public static final String BORDER_GRID_DESCRIPTOR = "(FFLcom/live2d/graphics3d/type/GVector2;[F)[F";

    /** Descriptor of {@link WarpGridInterpolationBridge} border-grid solver slot. */
    public static final String BORDER_GRID_SOLVE_DESCRIPTOR = "(Ljava/lang/Object;FFLjava/lang/Object;[F)[F";

    /** Internal name of {@code GRectF}. */
    public static final String GRECTF_OWNER = "com/live2d/graphics3d/type/GRectF";

    /** Internal name of {@code GVector2}. */
    public static final String GVECTOR2_OWNER = "com/live2d/graphics3d/type/GVector2";

    /** Internal name of {@code CWarpDeformer}. */
    public static final String WARP_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformer";

    /** Internal name of {@code CWarpDeformerForm}. */
    public static final String WARP_FORM_OWNER = "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerForm";

    /** Internal name of {@code CWarpDeformerSource}. */
    public static final String WARP_SOURCE_OWNER = "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerSource";

    /** Deformer form accessor name. */
    public static final String GET_CALCULATED_FORM_METHOD = "getCalculatedForm";

    /** Deformer form accessor descriptor. */
    public static final String GET_CALCULATED_FORM_DESCRIPTOR =
            "()Lcom/live2d/cubism/doc/model/deformer/warp/CWarpDeformerForm;";

    /** Deformer source accessor name. */
    public static final String GET_SOURCE_METHOD = "getSource";

    /** Deformer source accessor descriptor. */
    public static final String GET_SOURCE_DESCRIPTOR =
            "()Lcom/live2d/cubism/doc/model/deformer/warp/CWarpDeformerSource;";

    /** Grid position array accessor name on {@code CWarpDeformerForm}. */
    public static final String GET_POSITIONS_METHOD = "getPositions";

    /** Grid position array accessor descriptor on {@code CWarpDeformerForm}. */
    public static final String GET_POSITIONS_DESCRIPTOR = "()[F";

    /** Grid column count accessor name on {@code CWarpDeformerSource}. */
    public static final String GET_COL_METHOD = "getCol";

    /** Grid column count accessor descriptor on {@code CWarpDeformerSource}. */
    public static final String GET_COL_DESCRIPTOR = "()I";

    /** Grid row count accessor name on {@code CWarpDeformerSource}. */
    public static final String GET_ROW_METHOD = "getRow";

    /** Grid row count accessor descriptor on {@code CWarpDeformerSource}. */
    public static final String GET_ROW_DESCRIPTOR = "()I";

    /** Quad-interpolation mode predicate name on {@code CWarpDeformerSource}. */
    public static final String IS_QUAD_TRANSFORM_METHOD = "isQuadTransform";

    /** Quad-interpolation mode predicate descriptor on {@code CWarpDeformerSource}. */
    public static final String IS_QUAD_TRANSFORM_DESCRIPTOR = "()Z";

    /** Reviewed Cubism versions sharing the warp grid interpolation bytecode shape. */
    public static final Set<String> SUPPORTED_VERSIONS =
            TargetClassTable.supportedVersions("optimization-deform-host-names");

    /**
     * Creates a new {@code WarpGridInterpolationTarget} instance.
     *
     * @param digest the digest
     * @param version the version
     */
    public WarpGridInterpolationTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
    }

    /**
     * Resolves a reviewed target from an admitted host artifact digest.
     *
     * @param digest the digest
     * @return the resulting optional
     */
    public static Optional<WarpGridInterpolationTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .filter(SUPPORTED_VERSIONS::contains)
                .map(version -> new WarpGridInterpolationTarget(digest, version));
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<WarpGridInterpolationTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, WarpGridInterpolationTarget::of);
    }

    /**
     * Returns every reviewed target in version order.
     *
     * @return the contracts this family resolves, oldest reviewed release first
     */
    public static List<WarpGridInterpolationTarget> all() {
        return ReviewedHostArtifacts.allReviewed(WarpGridInterpolationTarget::of);
    }

    /**
     * Returns host caller and model dependencies verified before arming the weave.
     *
     * @return the dependencies
     */
    public List<Dep> dependencies() {
        return List.of(
                new Dep(WARP_DEFORMER_OWNER, GET_CALCULATED_FORM_METHOD, GET_CALCULATED_FORM_DESCRIPTOR),
                new Dep(WARP_DEFORMER_OWNER, GET_SOURCE_METHOD, GET_SOURCE_DESCRIPTOR),
                new Dep(WARP_FORM_OWNER, GET_POSITIONS_METHOD, GET_POSITIONS_DESCRIPTOR),
                new Dep(WARP_SOURCE_OWNER, GET_COL_METHOD, GET_COL_DESCRIPTOR),
                new Dep(WARP_SOURCE_OWNER, GET_ROW_METHOD, GET_ROW_DESCRIPTOR),
                new Dep(WARP_SOURCE_OWNER, IS_QUAD_TRANSFORM_METHOD, IS_QUAD_TRANSFORM_DESCRIPTOR));
    }

    /**
     * Identifies one reviewed host dependency verified prior to retransformation.
     *
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     */
    public record Dep(String owner, String name, String descriptor) {
        /**
         * Creates a new {@code Dep} instance.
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
