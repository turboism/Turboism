package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Cross-mesh spatial Glue skinning weight transfer, read-only preview, and weight cleanup service.
 *
 * <p>All spatial sampling, weight pruning, and normalization run synchronously using existing
 * verified SDK contracts ({@link dev.turboism.sdk.cubism.model.Drawable},
 * {@link dev.turboism.sdk.cubism.model.Glues}, and {@link AuthoringTransactionService}).
 * Multi-Glue write operations pre-validate all inputs before opening a single native Undo group.</p>
 */
@CubismEditor(from = "5.0.00")
public interface SkinningWeightTransferService {

    /**
     * Computes a read-only spatial weight transfer preview without modifying model state or Undo history.
     *
     * @param request transfer parameters, sampling mode, optional mirror axis, and Glue mapping
     * @return immutable preview statistics including matched/unmatched counts and bounded sample indices
     */
    WeightTransferPreview previewWeightTransfer(WeightTransferRequest request);

    /**
     * Transfers Glue skinning weights from a source ArtMesh to a target ArtMesh inside a single
     * native Undo group.
     *
     * @param request transfer parameters, sampling mode, optional mirror axis, Glue mapping, and optional cleanup
     * @return immutable apply statistics including affected and newly created Glue IDs
     */
    WeightTransferApplyResult applyWeightTransfer(WeightTransferRequest request);

    /**
     * Prunes, filters, and deterministically re-normalizes Glue skinning weights on one ArtMesh.
     *
     * <p>When {@link WeightCleanupRequest#dryRun()} is {@code true}, performs a read-only calculation
     * without modifying any Glue or Undo history. Otherwise commits all Glue updates in a single
     * native Undo group.</p>
     *
     * @param request cleanup thresholds, maximum influences, optional filters, fallback policy, and dry-run flag
     * @return immutable cleanup statistics
     */
    WeightCleanupResult cleanupWeights(WeightCleanupRequest request);

    /**
     * Creates a service backed by the supplied {@link CubismFacade}'s active model and transaction service.
     *
     * @param facade Cubism host facade
     * @return service delegating to the facade's active model and authoring transaction service
     */
    static SkinningWeightTransferService forFacade(final CubismFacade facade) {
        Objects.requireNonNull(facade, "facade");
        return new SkinningWeightTransferService() {
            @Override
            public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
                Objects.requireNonNull(request, "request");
                final CubismModel model = requireActiveModel(facade);
                return SkinningWeightTransferEngine.previewTransfer(model, request);
            }

            @Override
            public WeightTransferApplyResult applyWeightTransfer(final WeightTransferRequest request) {
                Objects.requireNonNull(request, "request");
                final CubismModel model = requireActiveModel(facade);
                return SkinningWeightTransferEngine.applyTransfer(model, facade.authoringTransactions(), request);
            }

            @Override
            public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
                Objects.requireNonNull(request, "request");
                final CubismModel model = requireActiveModel(facade);
                return SkinningWeightTransferEngine.cleanupWeights(model, facade.authoringTransactions(), request);
            }

            private CubismModel requireActiveModel(final CubismFacade cubism) {
                if (!cubism.model().isAvailable()) {
                    throw new UnsupportedOperationException("Skinning weight transfer requires an active model");
                }
                return cubism.model().active();
            }
        };
    }

    /**
     * Creates a service backed by a specific {@link CubismModel} and {@link AuthoringTransactionService}.
     *
     * @param model active Cubism model
     * @param transactions synchronous authoring transaction service for write operations
     * @return service bound to {@code model} and {@code transactions}
     */
    static SkinningWeightTransferService forModel(
            final CubismModel model, final AuthoringTransactionService transactions) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(transactions, "transactions");
        return new SkinningWeightTransferService() {
            @Override
            public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
                Objects.requireNonNull(request, "request");
                return SkinningWeightTransferEngine.previewTransfer(model, request);
            }

            @Override
            public WeightTransferApplyResult applyWeightTransfer(final WeightTransferRequest request) {
                Objects.requireNonNull(request, "request");
                return SkinningWeightTransferEngine.applyTransfer(model, transactions, request);
            }

            @Override
            public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
                Objects.requireNonNull(request, "request");
                return SkinningWeightTransferEngine.cleanupWeights(model, transactions, request);
            }
        };
    }

    /**
     * Returns a fail-closed unavailable sentinel service.
     *
     * @return unavailable weight transfer service
     */
    static SkinningWeightTransferService unavailable() {
        return new SkinningWeightTransferService() {
            @Override
            public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
                Objects.requireNonNull(request, "request");
                throw new UnsupportedOperationException("Skinning weight transfer is unavailable");
            }

            @Override
            public WeightTransferApplyResult applyWeightTransfer(final WeightTransferRequest request) {
                Objects.requireNonNull(request, "request");
                throw new UnsupportedOperationException("Skinning weight transfer is unavailable");
            }

            @Override
            public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
                Objects.requireNonNull(request, "request");
                throw new UnsupportedOperationException("Skinning weight cleanup is unavailable");
            }
        };
    }

    /** Spatial or topological sampling mode for cross-mesh weight transfer. */
    @CubismEditor(from = "5.0.00")
    enum TransferMode {
        /** 2D barycentric coordinate interpolation over source mesh triangles. */
        INTERPOLATE,
        /** Nearest source vertex sampling bounded by a finite non-negative distance tolerance. */
        NEAREST,
        /** Direct 1-to-1 vertex index transfer after verifying identical vertex count and triangle topology. */
        TOPOLOGY
    }

    /** Coordinate space used to read source and target ArtMesh vertex positions. */
    @CubismEditor(from = "5.0.00")
    enum GeometrySpace {
        /** Base source geometry from {@link dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot#sourceGeometry()}. */
        SOURCE,
        /** Current evaluated/authoring keyform geometry from {@link dev.turboism.sdk.cubism.model.Drawable#geometry()}. */
        CURRENT_KEYFORM
    }

    /** Policy applied when weight cleanup would remove all remaining influences on a previously bound vertex. */
    @CubismEditor(from = "5.0.00")
    enum EmptyVertexPolicy {
        /** Retains the single highest-weight influence normalized to {@code 1.0f}. */
        KEEP_DOMINANT,
        /** Rejects the cleanup operation before mutating any Glue. */
        REJECT
    }

    /** Exception thrown when a request exceeds explicit mesh, triangle, or Glue size budgets. */
    @CubismEditor(from = "5.0.00")
    final class BudgetExceededException extends IllegalArgumentException {
        /**
         * Creates a new {@code BudgetExceededException}.
         *
         * @param message descriptive budget violation message
         */
        public BudgetExceededException(final String message) {
            super(message);
        }
    }

    /** Exception thrown when cleanup under {@link EmptyVertexPolicy#REJECT} leaves a vertex with zero valid influences. */
    @CubismEditor(from = "5.0.00")
    final class EmptyVertexWeightsException extends IllegalArgumentException {
        /** Offending vertex index on the target ArtMesh. */
        private final int vertexIndex;

        /**
         * Creates a new {@code EmptyVertexWeightsException}.
         *
         * @param vertexIndex offending vertex index on the target ArtMesh
         * @param message descriptive error message
         */
        public EmptyVertexWeightsException(final int vertexIndex, final String message) {
            super(message);
            this.vertexIndex = vertexIndex;
        }

        /**
         * Returns the first vertex index that would lose all valid influences.
         *
         * @return offending vertex index
         */
        public int vertexIndex() {
            return vertexIndex;
        }
    }

    /**
     * Reusable weight pruning and normalization parameters.
     *
     * @param maxInfluences positive maximum number of Glue influences retained per vertex
     * @param cutoff minimum weight threshold in {@code [0, 1]}; weights strictly below are pruned
     * @param restrictToGlueIds optional Glue ID whitelist; empty allows all Glues on the ArtMesh
     * @param emptyVertexPolicy fallback behavior when pruning removes all influences on a vertex
     */
    @CubismEditor(from = "5.0.00")
    record WeightCleanupOptions(
            int maxInfluences, float cutoff, List<String> restrictToGlueIds, EmptyVertexPolicy emptyVertexPolicy) {
        /**
         * Validates cleanup option bounds and defensively copies collections.
         *
         * @param maxInfluences positive maximum influence count
         * @param cutoff finite threshold in {@code [0, 1]}
         * @param restrictToGlueIds optional Glue ID whitelist
         * @param emptyVertexPolicy fallback policy ({@code null} defaults to {@link EmptyVertexPolicy#KEEP_DOMINANT})
         */
        public WeightCleanupOptions {
            if (maxInfluences < 1) {
                throw new IllegalArgumentException("maxInfluences must be >= 1: " + maxInfluences);
            }
            if (!Float.isFinite(cutoff) || cutoff < 0.0F || cutoff > 1.0F) {
                throw new IllegalArgumentException("cutoff must be finite within [0, 1]: " + cutoff);
            }
            restrictToGlueIds = restrictToGlueIds == null ? List.of() : List.copyOf(restrictToGlueIds);
            for (final String id : restrictToGlueIds) {
                if (id == null || id.isBlank()) {
                    throw new IllegalArgumentException("restrictToGlueIds must not contain blank entries");
                }
            }
            emptyVertexPolicy = emptyVertexPolicy == null ? EmptyVertexPolicy.KEEP_DOMINANT : emptyVertexPolicy;
        }
    }

    /**
     * Immutable request for previewing or applying cross-mesh Glue weight transfer.
     *
     * @param sourceArtMeshId source ArtMesh ID providing existing Glue weights
     * @param targetArtMeshId target ArtMesh ID receiving transferred weights
     * @param mode spatial or topological transfer mode
     * @param geometrySpace geometry coordinate space ({@code null} defaults to {@link GeometrySpace#SOURCE})
     * @param tolerance non-negative finite distance limit used by {@link TransferMode#NEAREST}
     * @param mirrorAxis optional X symmetry axis; source X coordinates are projected via {@code 2 * mirrorAxis - x}
     * @param glueMapping optional explicit map from source Glue ID to target Glue ID
     * @param targetGlueIds optional list of existing target Glue IDs to restrict/match
     * @param vertexIndices optional subset of target vertex indices; empty transfers all target vertices
     * @param createMissingGlues whether apply may create missing target Glues for unmatched source Glue partners
     * @param cleanup optional post-transfer cleanup and normalization pass
     */
    @CubismEditor(from = "5.0.00")
    record WeightTransferRequest(
            String sourceArtMeshId,
            String targetArtMeshId,
            TransferMode mode,
            GeometrySpace geometrySpace,
            float tolerance,
            Optional<Float> mirrorAxis,
            Map<String, String> glueMapping,
            List<String> targetGlueIds,
            List<Integer> vertexIndices,
            boolean createMissingGlues,
            Optional<WeightCleanupOptions> cleanup) {
        /**
         * Validates fields and defensively copies collections.
         *
         * @param sourceArtMeshId source ArtMesh ID
         * @param targetArtMeshId target ArtMesh ID
         * @param mode transfer mode
         * @param geometrySpace geometry space
         * @param tolerance nearest-neighbor distance tolerance
         * @param mirrorAxis optional mirror X axis
         * @param glueMapping optional source-to-target Glue ID mapping
         * @param targetGlueIds optional target Glue ID filter
         * @param vertexIndices optional target vertex index subset
         * @param createMissingGlues whether missing target Glues may be created
         * @param cleanup optional cleanup pass
         */
        public WeightTransferRequest {
            if (sourceArtMeshId == null || sourceArtMeshId.isBlank()) {
                throw new IllegalArgumentException("sourceArtMeshId must not be blank");
            }
            if (targetArtMeshId == null || targetArtMeshId.isBlank()) {
                throw new IllegalArgumentException("targetArtMeshId must not be blank");
            }
            mode = Objects.requireNonNull(mode, "mode");
            geometrySpace = geometrySpace == null ? GeometrySpace.SOURCE : geometrySpace;
            if (!Float.isFinite(tolerance) || tolerance < 0.0F) {
                throw new IllegalArgumentException("tolerance must be finite and >= 0: " + tolerance);
            }
            mirrorAxis = mirrorAxis == null ? Optional.empty() : mirrorAxis;
            if (mirrorAxis.isPresent() && !Float.isFinite(mirrorAxis.get())) {
                throw new IllegalArgumentException("mirrorAxis must be finite");
            }
            final LinkedHashMap<String, String> copiedMap = new LinkedHashMap<>();
            if (glueMapping != null) {
                for (final Map.Entry<String, String> entry : glueMapping.entrySet()) {
                    final String src = entry.getKey();
                    final String dst = entry.getValue();
                    if (src == null || src.isBlank() || dst == null || dst.isBlank()) {
                        throw new IllegalArgumentException("glueMapping keys and values must not be blank");
                    }
                    copiedMap.put(src, dst);
                }
            }
            glueMapping = Collections.unmodifiableMap(copiedMap);
            targetGlueIds = targetGlueIds == null ? List.of() : List.copyOf(targetGlueIds);
            for (final String id : targetGlueIds) {
                if (id == null || id.isBlank()) {
                    throw new IllegalArgumentException("targetGlueIds must not contain blank entries");
                }
            }
            vertexIndices = vertexIndices == null ? List.of() : List.copyOf(vertexIndices);
            for (final Integer idx : vertexIndices) {
                if (idx == null || idx < 0) {
                    throw new IllegalArgumentException("vertexIndices must contain non-negative integers");
                }
            }
            cleanup = cleanup == null ? Optional.empty() : cleanup;
        }
    }

    /**
     * Read-only preview statistics for a planned cross-mesh weight transfer.
     *
     * @param sourceArtMeshId source ArtMesh ID
     * @param targetArtMeshId target ArtMesh ID
     * @param mode transfer mode used
     * @param geometrySpace geometry coordinate space used
     * @param matchedVertices count of target vertices successfully matched to source geometry
     * @param unmatchedVertices count of target vertices that could not be matched
     * @param unmatchedVertexIndices bounded sample list of unmatched target vertex indices
     * @param unmatchedVertexIndicesTruncated {@code true} if {@code unmatchedVertexIndices} was truncated to the response bound
     * @param affectedGlueIds existing target Glue IDs that will be updated
     * @param plannedNewGlueCount number of new target Glues that will be created when applied
     * @param updatedBindingCount total number of target Glue vertex bindings after transfer
     * @param changedWeightCount number of individual vertex-Glue bindings whose existence or weights changed
     */
    @CubismEditor(from = "5.0.00")
    record WeightTransferPreview(
            String sourceArtMeshId,
            String targetArtMeshId,
            TransferMode mode,
            GeometrySpace geometrySpace,
            int matchedVertices,
            int unmatchedVertices,
            List<Integer> unmatchedVertexIndices,
            boolean unmatchedVertexIndicesTruncated,
            List<String> affectedGlueIds,
            int plannedNewGlueCount,
            int updatedBindingCount,
            int changedWeightCount) {
        /**
         * Defensively copies list fields.
         *
         * @param sourceArtMeshId source ArtMesh ID
         * @param targetArtMeshId target ArtMesh ID
         * @param mode transfer mode
         * @param geometrySpace geometry space
         * @param matchedVertices matched vertex count
         * @param unmatchedVertices unmatched vertex count
         * @param unmatchedVertexIndices bounded unmatched vertex indices
         * @param unmatchedVertexIndicesTruncated truncation indicator
         * @param affectedGlueIds affected existing target Glue IDs
         * @param plannedNewGlueCount planned new Glue count
         * @param updatedBindingCount total resulting binding count
         * @param changedWeightCount changed binding count
         */
        public WeightTransferPreview {
            sourceArtMeshId = Objects.requireNonNull(sourceArtMeshId, "sourceArtMeshId");
            targetArtMeshId = Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
            mode = Objects.requireNonNull(mode, "mode");
            geometrySpace = Objects.requireNonNull(geometrySpace, "geometrySpace");
            unmatchedVertexIndices = unmatchedVertexIndices == null ? List.of() : List.copyOf(unmatchedVertexIndices);
            affectedGlueIds = affectedGlueIds == null ? List.of() : List.copyOf(affectedGlueIds);
        }
    }

    /**
     * Structured result of applying a cross-mesh weight transfer in a single native Undo group.
     *
     * @param sourceArtMeshId source ArtMesh ID
     * @param targetArtMeshId target ArtMesh ID
     * @param mode transfer mode used
     * @param geometrySpace geometry coordinate space used
     * @param changed {@code true} if at least one Glue was created or modified
     * @param matchedVertices count of matched target vertices
     * @param unmatchedVertices count of unmatched target vertices
     * @param unmatchedVertexIndices bounded sample list of unmatched target vertex indices
     * @param unmatchedVertexIndicesTruncated {@code true} if {@code unmatchedVertexIndices} was truncated
     * @param affectedGlueIds all target Glue IDs updated or created
     * @param createdGlueIds newly created target Glue IDs
     * @param updatedBindingCount total resulting bindings across affected Glues
     * @param changedWeightCount number of bindings added, removed, or modified
     */
    @CubismEditor(from = "5.0.00")
    record WeightTransferApplyResult(
            String sourceArtMeshId,
            String targetArtMeshId,
            TransferMode mode,
            GeometrySpace geometrySpace,
            boolean changed,
            int matchedVertices,
            int unmatchedVertices,
            List<Integer> unmatchedVertexIndices,
            boolean unmatchedVertexIndicesTruncated,
            List<String> affectedGlueIds,
            List<String> createdGlueIds,
            int updatedBindingCount,
            int changedWeightCount) {
        /**
         * Defensively copies list fields.
         *
         * @param sourceArtMeshId source ArtMesh ID
         * @param targetArtMeshId target ArtMesh ID
         * @param mode transfer mode
         * @param geometrySpace geometry space
         * @param changed whether model state changed
         * @param matchedVertices matched vertex count
         * @param unmatchedVertices unmatched vertex count
         * @param unmatchedVertexIndices bounded unmatched vertex indices
         * @param unmatchedVertexIndicesTruncated truncation indicator
         * @param affectedGlueIds all affected Glue IDs
         * @param createdGlueIds newly created Glue IDs
         * @param updatedBindingCount resulting binding count
         * @param changedWeightCount changed binding count
         */
        public WeightTransferApplyResult {
            sourceArtMeshId = Objects.requireNonNull(sourceArtMeshId, "sourceArtMeshId");
            targetArtMeshId = Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
            mode = Objects.requireNonNull(mode, "mode");
            geometrySpace = Objects.requireNonNull(geometrySpace, "geometrySpace");
            unmatchedVertexIndices = unmatchedVertexIndices == null ? List.of() : List.copyOf(unmatchedVertexIndices);
            affectedGlueIds = affectedGlueIds == null ? List.of() : List.copyOf(affectedGlueIds);
            createdGlueIds = createdGlueIds == null ? List.of() : List.copyOf(createdGlueIds);
        }
    }

    /**
     * Immutable request to prune and deterministically normalize Glue skinning weights on one ArtMesh.
     *
     * @param artMeshId target ArtMesh ID
     * @param maxInfluences positive maximum number of Glue influences retained per vertex
     * @param cutoff minimum weight threshold in {@code [0, 1]}
     * @param restrictToGlueIds optional Glue ID whitelist; empty allows all Glues on {@code artMeshId}
     * @param vertexIndices optional subset of vertex indices; empty processes all bound vertices
     * @param emptyVertexPolicy fallback policy when pruning removes all influences on a vertex
     * @param dryRun when {@code true}, computes statistics without modifying any Glue or Undo history
     */
    @CubismEditor(from = "5.0.00")
    record WeightCleanupRequest(
            String artMeshId,
            int maxInfluences,
            float cutoff,
            List<String> restrictToGlueIds,
            List<Integer> vertexIndices,
            EmptyVertexPolicy emptyVertexPolicy,
            boolean dryRun) {
        /**
         * Validates fields and defensively copies collections.
         *
         * @param artMeshId target ArtMesh ID
         * @param maxInfluences positive maximum influence count
         * @param cutoff finite threshold in {@code [0, 1]}
         * @param restrictToGlueIds optional Glue ID whitelist
         * @param vertexIndices optional vertex index subset
         * @param emptyVertexPolicy fallback policy ({@code null} defaults to {@link EmptyVertexPolicy#KEEP_DOMINANT})
         * @param dryRun whether to execute read-only dry run
         */
        public WeightCleanupRequest {
            if (artMeshId == null || artMeshId.isBlank()) {
                throw new IllegalArgumentException("artMeshId must not be blank");
            }
            if (maxInfluences < 1) {
                throw new IllegalArgumentException("maxInfluences must be >= 1: " + maxInfluences);
            }
            if (!Float.isFinite(cutoff) || cutoff < 0.0F || cutoff > 1.0F) {
                throw new IllegalArgumentException("cutoff must be finite within [0, 1]: " + cutoff);
            }
            restrictToGlueIds = restrictToGlueIds == null ? List.of() : List.copyOf(restrictToGlueIds);
            for (final String id : restrictToGlueIds) {
                if (id == null || id.isBlank()) {
                    throw new IllegalArgumentException("restrictToGlueIds must not contain blank entries");
                }
            }
            vertexIndices = vertexIndices == null ? List.of() : List.copyOf(vertexIndices);
            for (final Integer idx : vertexIndices) {
                if (idx == null || idx < 0) {
                    throw new IllegalArgumentException("vertexIndices must contain non-negative integers");
                }
            }
            emptyVertexPolicy = emptyVertexPolicy == null ? EmptyVertexPolicy.KEEP_DOMINANT : emptyVertexPolicy;
        }
    }

    /**
     * Structured result of a weight cleanup or dry-run preview operation.
     *
     * @param artMeshId target ArtMesh ID
     * @param dryRun {@code true} if no model mutation was performed
     * @param changed {@code true} if any Glue bindings changed (or would change in dry run)
     * @param processedVertices number of bound vertices evaluated
     * @param modifiedVertices number of vertices whose bindings or normalized weights changed
     * @param prunedBindingCount number of individual vertex-Glue bindings removed
     * @param fallbackVertices number of vertices where {@link EmptyVertexPolicy#KEEP_DOMINANT} retained a fallback binding
     * @param affectedGlueIds Glue IDs whose bindings changed (or would change)
     * @param totalBindingsBefore total bindings across the ArtMesh's Glues before cleanup
     * @param totalBindingsAfter total bindings across the ArtMesh's Glues after cleanup
     */
    @CubismEditor(from = "5.0.00")
    record WeightCleanupResult(
            String artMeshId,
            boolean dryRun,
            boolean changed,
            int processedVertices,
            int modifiedVertices,
            int prunedBindingCount,
            int fallbackVertices,
            List<String> affectedGlueIds,
            int totalBindingsBefore,
            int totalBindingsAfter) {
        /**
         * Defensively copies list fields.
         *
         * @param artMeshId target ArtMesh ID
         * @param dryRun dry-run indicator
         * @param changed whether bindings changed
         * @param processedVertices processed vertex count
         * @param modifiedVertices modified vertex count
         * @param prunedBindingCount pruned binding count
         * @param fallbackVertices fallback vertex count
         * @param affectedGlueIds affected Glue IDs
         * @param totalBindingsBefore binding count before cleanup
         * @param totalBindingsAfter binding count after cleanup
         */
        public WeightCleanupResult {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            affectedGlueIds = affectedGlueIds == null ? List.of() : List.copyOf(affectedGlueIds);
        }
    }
}
