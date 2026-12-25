package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.CubismEditor;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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
     * Generates a rotation deformer chain from a Deform Path curve on an ArtMesh, attaches
     * {@code CCurveForRotationDeformerExtension}, and applies native Glue Skinning in a single Undo group.
     *
     * @param request deform path skinning target, curve selector, edit level, and native skinning options
     * @return created rotation deformer IDs, created Glue IDs, and curve extension state
     */
    default DeformPathSkinningResult applyFromDeformPath(final DeformPathSkinningRequest request) {
        Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Deform path skinning is unsupported");
    }

    /**
     * Applies native Glue Skinning to multiple ArtMeshes sharing one parent-first connected rotation chain
     * in a single Undo group without dialogs.
     *
     * @param request target ArtMesh IDs, shared rotation chain, and native skinning options
     * @return per-ArtMesh and combined created Glue identifiers
     */
    default MultiApplyResult applyMulti(final MultiApplyRequest request) {
        Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Multi-mesh skinning is unsupported");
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
                return new Inspection(false, List.of(), List.of(), List.of(), List.of());
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> rotationDeformerIds) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<String> apply(final ApplyRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public DeformPathSkinningResult applyFromDeformPath(final DeformPathSkinningRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public MultiApplyResult applyMulti(final MultiApplyRequest request) {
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
     * Read-only element snapshot from Cubism's {@code CCurveForRotationDeformerExtension.CurveElement}.
     *
     * @param rotationDeformerId rotation deformer ID associated with this curve sample
     * @param tOnCurve normalized curve parameter position {@code t_onCurve}
     * @param controlPoint whether this sample corresponds to a primary control point ({@code isCtrlPt})
     */
    record CurveExtensionElement(String rotationDeformerId, float tOnCurve, boolean controlPoint) {
        /**
         * Validates that {@code rotationDeformerId} is non-null and {@code tOnCurve} is finite.
         *
         * @param rotationDeformerId rotation deformer ID associated with this curve sample
         * @param tOnCurve normalized curve parameter position
         * @param controlPoint whether this sample corresponds to a primary control point
         */
        public CurveExtensionElement {
            rotationDeformerId = Objects.requireNonNull(rotationDeformerId, "rotationDeformerId");
            if (!Float.isFinite(tOnCurve)) {
                throw new IllegalArgumentException("tOnCurve must be finite");
            }
        }
    }

    /**
     * Read-only snapshot of Cubism's {@code CCurveForRotationDeformerExtension} attached to a root rotation deformer.
     *
     * @param rootRotationDeformerId ID of the root rotation deformer owning the extension
     * @param elements ordered curve elements mapping rotation deformers along the deform path
     */
    record RotationCurveExtension(String rootRotationDeformerId, List<CurveExtensionElement> elements) {
        /**
         * Validates required fields and defensively copies {@code elements}.
         *
         * @param rootRotationDeformerId ID of the root rotation deformer owning the extension
         * @param elements ordered curve elements mapping rotation deformers along the deform path
         */
        public RotationCurveExtension {
            rootRotationDeformerId = Objects.requireNonNull(rootRotationDeformerId, "rootRotationDeformerId");
            elements = elements == null ? List.of() : List.copyOf(elements);
        }
    }

    /**
     * Request to generate a rotation deformer chain from a Deform Path curve and apply native Glue Skinning.
     *
     * @param artMeshId primary ArtMesh ID owning the Deform Path curve
     * @param curveId optional curve ID selector when multiple curves exist on the extension
     * @param editLevel optional Deform Path edit level ({@code 0..5}); empty uses the active editor edit level
     * @param additionalArtMeshIds optional additional ArtMesh IDs to bind to the generated rotation chain
     * @param options native skinning options ({@code null} defaults to {@link SkinningOptions#defaults()})
     */
    record DeformPathSkinningRequest(
            String artMeshId,
            Optional<String> curveId,
            Optional<Integer> editLevel,
            List<String> additionalArtMeshIds,
            SkinningOptions options) {
        /**
         * Validates required fields and normalizes optional and collection inputs.
         *
         * @param artMeshId primary ArtMesh ID owning the Deform Path curve
         * @param curveId optional curve ID selector
         * @param editLevel optional Deform Path edit level
         * @param additionalArtMeshIds optional additional ArtMesh IDs
         * @param options native skinning options
         */
        public DeformPathSkinningRequest {
            Objects.requireNonNull(artMeshId, "artMeshId");
            curveId = curveId == null ? Optional.empty() : curveId;
            editLevel = editLevel == null ? Optional.empty() : editLevel;
            additionalArtMeshIds = additionalArtMeshIds == null ? List.of() : List.copyOf(additionalArtMeshIds);
            options = options == null ? SkinningOptions.defaults() : options;
        }

        /**
         * Creates a deform path skinning request for one ArtMesh using active edit level and default options.
         *
         * @param artMeshId primary ArtMesh ID owning the Deform Path curve
         */
        public DeformPathSkinningRequest(final String artMeshId) {
            this(artMeshId, Optional.empty(), Optional.empty(), List.of(), SkinningOptions.defaults());
        }

        /**
         * Creates a deform path skinning request for one ArtMesh with optional curve, edit level, and options.
         *
         * @param artMeshId primary ArtMesh ID owning the Deform Path curve
         * @param curveId optional curve ID selector
         * @param editLevel optional Deform Path edit level
         * @param options native skinning options
         */
        public DeformPathSkinningRequest(
                final String artMeshId,
                final Optional<String> curveId,
                final Optional<Integer> editLevel,
                final SkinningOptions options) {
            this(artMeshId, curveId, editLevel, List.of(), options);
        }
    }

    /**
     * Readback of a Deform Path Skinning operation.
     *
     * @param artMeshId primary ArtMesh ID whose Deform Path generated the rotation chain
     * @param createdRotationDeformerIds ordered parent-first IDs of newly created rotation deformers
     * @param createdGlueIds ordered IDs of newly created Glues
     * @param curveExtension read-only snapshot of the created {@code CCurveForRotationDeformerExtension}
     */
    record DeformPathSkinningResult(
            String artMeshId,
            List<String> createdRotationDeformerIds,
            List<String> createdGlueIds,
            Optional<RotationCurveExtension> curveExtension) {
        /**
         * Validates required fields and defensively copies list and optional fields.
         *
         * @param artMeshId primary ArtMesh ID
         * @param createdRotationDeformerIds ordered IDs of newly created rotation deformers
         * @param createdGlueIds ordered IDs of newly created Glues
         * @param curveExtension optional snapshot of the created curve extension
         */
        public DeformPathSkinningResult {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            createdRotationDeformerIds =
                    createdRotationDeformerIds == null ? List.of() : List.copyOf(createdRotationDeformerIds);
            createdGlueIds = createdGlueIds == null ? List.of() : List.copyOf(createdGlueIds);
            curveExtension = curveExtension == null ? Optional.empty() : curveExtension;
        }
    }

    /**
     * Request to apply native Glue Skinning to multiple ArtMeshes sharing one rotation deformer chain.
     *
     * @param artMeshIds ordered list of unique target ArtMesh IDs
     * @param rotationDeformerIds parent-first connected rotation deformer chain
     * @param options native skinning options ({@code null} defaults to {@link SkinningOptions#defaults()})
     */
    record MultiApplyRequest(List<String> artMeshIds, List<String> rotationDeformerIds, SkinningOptions options) {
        /**
         * Normalizes collections and fills default options when {@code null}.
         *
         * @param artMeshIds ordered list of unique target ArtMesh IDs
         * @param rotationDeformerIds parent-first connected rotation deformer chain
         * @param options native skinning options
         */
        public MultiApplyRequest {
            artMeshIds = artMeshIds == null ? List.of() : List.copyOf(artMeshIds);
            rotationDeformerIds = rotationDeformerIds == null ? List.of() : List.copyOf(rotationDeformerIds);
            options = options == null ? SkinningOptions.defaults() : options;
        }

        /**
         * Creates a multi-mesh skinning request using native default options.
         *
         * @param artMeshIds ordered list of unique target ArtMesh IDs
         * @param rotationDeformerIds parent-first connected rotation deformer chain
         */
        public MultiApplyRequest(final List<String> artMeshIds, final List<String> rotationDeformerIds) {
            this(artMeshIds, rotationDeformerIds, SkinningOptions.defaults());
        }
    }

    /**
     * Readback of a multi-ArtMesh Glue Skinning operation.
     *
     * @param createdGlueIdsByArtMesh map from each target ArtMesh ID to its newly created Glue IDs
     * @param allCreatedGlueIds combined ordered list of all newly created Glue IDs
     */
    record MultiApplyResult(Map<String, List<String>> createdGlueIdsByArtMesh, List<String> allCreatedGlueIds) {
        /**
         * Defensively copies the per-ArtMesh map and combined Glue ID list preserving insertion order.
         *
         * @param createdGlueIdsByArtMesh map from each target ArtMesh ID to its newly created Glue IDs
         * @param allCreatedGlueIds combined ordered list of all newly created Glue IDs
         */
        public MultiApplyResult {
            final LinkedHashMap<String, List<String>> copied = new LinkedHashMap<>();
            if (createdGlueIdsByArtMesh != null) {
                for (Map.Entry<String, List<String>> entry : createdGlueIdsByArtMesh.entrySet()) {
                    copied.put(
                            Objects.requireNonNull(entry.getKey(), "artMeshId"),
                            entry.getValue() == null ? List.of() : List.copyOf(entry.getValue()));
                }
            }
            createdGlueIdsByArtMesh = Collections.unmodifiableMap(copied);
            allCreatedGlueIds = allCreatedGlueIds == null ? List.of() : List.copyOf(allCreatedGlueIds);
        }
    }

    /**
     * Carries detached identities; Glue identities do not prove Skinning provenance.
     *
     * @param available the available
     * @param artMeshIds the art mesh IDs
     * @param rotationChains the rotation chains
     * @param glueIds the glue IDs
     * @param rotationCurveExtensions read-only snapshots of {@code CCurveForRotationDeformerExtension} on rotation deformers
     */
    record Inspection(
            boolean available,
            List<String> artMeshIds,
            List<List<String>> rotationChains,
            List<String> glueIds,
            List<RotationCurveExtension> rotationCurveExtensions) {
        /**
         * Creates a new {@code Inspection} instance.
         *
         * @param available the available
         * @param artMeshIds the art mesh IDs
         * @param rotationChains the rotation chains
         * @param glueIds the glue IDs
         * @param rotationCurveExtensions read-only snapshots of {@code CCurveForRotationDeformerExtension}
         */
        public Inspection {
            artMeshIds = List.copyOf(artMeshIds);
            rotationChains = rotationChains.stream().map(List::copyOf).toList();
            glueIds = List.copyOf(glueIds);
            rotationCurveExtensions =
                    rotationCurveExtensions == null ? List.of() : List.copyOf(rotationCurveExtensions);
        }

        /**
         * Creates a new {@code Inspection} instance with empty rotation curve extensions.
         *
         * @param available the available
         * @param artMeshIds the art mesh IDs
         * @param rotationChains the rotation chains
         * @param glueIds the glue IDs
         */
        public Inspection(
                final boolean available,
                final List<String> artMeshIds,
                final List<List<String>> rotationChains,
                final List<String> glueIds) {
            this(available, artMeshIds, rotationChains, glueIds, List.of());
        }
    }
}
