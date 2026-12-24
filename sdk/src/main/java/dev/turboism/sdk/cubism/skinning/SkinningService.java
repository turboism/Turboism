package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Creates native Glue Skinning inside one Editor Undo group.
 *
 * <p>When called inside an active {@link dev.turboism.sdk.cubism.transaction.AuthoringTransactionService}
 * transaction, skinning joins that transaction's shared Undo group; otherwise it runs in a
 * standalone coordinator-managed transaction.</p>
 */
@CubismEditor
public interface SkinningService {
    /**
     * Reports native availability and connected rotation chains on the active model.
     *
     * @return the inspect
     */
    Inspection inspect();

    /**
     * Applies existing mesh geometry to a parent-first rotation chain without dialogs using default options.
     *
     * @param artMeshId the art mesh ID
     * @param rotationDeformerIds the rotation deformer IDs
     * @return the apply
     */
    List<String> apply(String artMeshId, List<String> rotationDeformerIds);

    /**
     * Applies existing mesh geometry to a parent-first rotation chain with explicit native skinning options.
     *
     * @param request skinning target, rotation chain, and native options
     * @return created Glue identifiers
     */
    default List<String> apply(final ApplyRequest request) {
        Objects.requireNonNull(request, "request");
        if (!SkinningOptions.defaults().equals(request.options())) {
            throw new UnsupportedOperationException("Custom skinning options are unsupported");
        }
        return apply(request.artMeshId(), request.rotationDeformerIds());
    }

    /**
     * Keeps hosts without a native provider compatible with this optional service.
     *
     * @return the unavailable
     */
    static SkinningService unavailable() {
        return new SkinningService() {
            @Override
            public Inspection inspect() {
                return new Inspection(false, List.of(), List.of(), List.of());
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> rotationDeformerIds) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<String> apply(final ApplyRequest request) {
                throw new UnsupportedOperationException();
            }
        };
    }

    /** Weight calculation algorithm used by Cubism's native Glue Skinning engine. */
    enum WeightAlgorithm {
        /** Cubism's default simple-curve weight distribution. */
        SIMPLE_CURVE,
        /** Distance-based weight distribution controlled by {@link SkinningOptions#power()}. */
        DISTANCE
    }

    /**
     * Immutable native Glue Skinning options mapped to Cubism's {@code GlueSkinningSetting}.
     *
     * @param weightAlgorithm weight calculation algorithm
     * @param power distance-falloff exponent used by {@link WeightAlgorithm#DISTANCE}
     */
    record SkinningOptions(WeightAlgorithm weightAlgorithm, float power) {
        /**
         * Validates that the algorithm is non-null and the power exponent is finite.
         *
         * @param weightAlgorithm weight calculation algorithm
         * @param power distance-falloff exponent
         */
        public SkinningOptions {
            Objects.requireNonNull(weightAlgorithm, "weightAlgorithm");
            if (!Float.isFinite(power)) {
                throw new IllegalArgumentException("power must be finite");
            }
        }

        /**
         * Returns the native Cubism default skinning options ({@link WeightAlgorithm#SIMPLE_CURVE}, {@code 0.0f}).
         *
         * @return default skinning options
         */
        public static SkinningOptions defaults() {
            return new SkinningOptions(WeightAlgorithm.SIMPLE_CURVE, 0.0f);
        }
    }

    /**
     * Request to apply native Glue Skinning to one ArtMesh and rotation chain with typed options.
     *
     * @param artMeshId target ArtMesh identifier
     * @param rotationDeformerIds parent-first connected rotation deformer chain
     * @param options native skinning options ({@code null} defaults to {@link SkinningOptions#defaults()})
     */
    record ApplyRequest(String artMeshId, List<String> rotationDeformerIds, SkinningOptions options) {
        /**
         * Normalizes collections and fills default options when {@code null}.
         *
         * @param artMeshId target ArtMesh identifier
         * @param rotationDeformerIds parent-first connected rotation deformer chain
         * @param options native skinning options
         */
        public ApplyRequest {
            Objects.requireNonNull(artMeshId, "artMeshId");
            rotationDeformerIds = rotationDeformerIds == null ? List.of() : List.copyOf(rotationDeformerIds);
            options = options == null ? SkinningOptions.defaults() : options;
        }

        /**
         * Creates a skinning request using native default options.
         *
         * @param artMeshId target ArtMesh identifier
         * @param rotationDeformerIds parent-first connected rotation deformer chain
         */
        public ApplyRequest(final String artMeshId, final List<String> rotationDeformerIds) {
            this(artMeshId, rotationDeformerIds, SkinningOptions.defaults());
        }
    }

    /**
     * Carries detached identities; Glue identities do not prove Skinning provenance.
     *
     * @param available the available
     * @param artMeshIds the art mesh IDs
     * @param rotationChains the rotation chains
     * @param glueIds the glue IDs
     */
    record Inspection(
            boolean available, List<String> artMeshIds, List<List<String>> rotationChains, List<String> glueIds) {
        /**
         * Creates a new {@code Inspection} instance.
         *
         * @param available the available
         * @param artMeshIds the art mesh IDs
         * @param rotationChains the rotation chains
         * @param glueIds the glue IDs
         */
        public Inspection {
            artMeshIds = List.copyOf(artMeshIds);
            rotationChains = rotationChains.stream().map(List::copyOf).toList();
            glueIds = List.copyOf(glueIds);
        }
    }
}
