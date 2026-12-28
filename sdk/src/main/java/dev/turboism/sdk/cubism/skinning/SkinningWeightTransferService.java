package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Cross-ArtMesh spatial Glue weight transfer, read-only preview, and deterministic weight cleanup.
 *
 * <p>Builds exclusively on verified SDK {@link dev.turboism.sdk.cubism.model.Drawable},
 * {@link dev.turboism.sdk.cubism.model.Glues}, {@link dev.turboism.sdk.cubism.model.Glue}, and
 * {@link dev.turboism.sdk.cubism.transaction.AuthoringTransactionService} contracts so all
 * multi-Glue updates commit or roll back inside a single native Editor Undo group.</p>
 */
@CubismEditor(from = "5.0.00")
public interface SkinningWeightTransferService {

    /** Maximum vertices admitted per ArtMesh in a single weight transfer or cleanup request. */
    int MAX_VERTICES_PER_MESH = 100_000;

    /** Maximum triangles admitted per ArtMesh in a single weight transfer request. */
    int MAX_TRIANGLES_PER_MESH = 200_000;

    /** Maximum Glues admitted in a single weight transfer or cleanup request. */
    int MAX_GLUES_PER_REQUEST = 128;

    /** Maximum unmatched vertex indices included in a preview or apply summary payload. */
    int MAX_UNMATCHED_SAMPLE_INDICES = 256;

    /**
     * Computes a read-only preview of spatial weight transfer without mutating the model or Undo stack.
     *
     * @param request validated weight transfer parameters
     * @return bounded coverage statistics and per-Glue change summary
     */
    WeightTransferPreview previewWeightTransfer(WeightTransferRequest request);

    /**
     * Transfers Glue vertex weights from the source ArtMesh to the target ArtMesh inside one native Undo group.
     *
     * @param request validated weight transfer parameters
     * @return applied summary including updated and newly created Glue IDs
     */
    WeightTransferResult applyWeightTransfer(WeightTransferRequest request);

    /**
     * Prunes and deterministically renormalizes Glue weights on an ArtMesh, optionally as a read-only dry run.
     *
     * @param request validated weight cleanup parameters and dry-run flag
     * @return cleanup statistics and per-Glue change summary
     */
    WeightCleanupResult cleanupWeights(WeightCleanupRequest request);

    /**
     * Creates a service backed by the given {@link CubismFacade} whose writes execute inside
     * {@link dev.turboism.sdk.cubism.transaction.AuthoringTransactionService#execute}.
     *
     * @param cubism active Cubism facade
     * @return facade-backed weight transfer and cleanup service
     */
    static SkinningWeightTransferService forFacade(final CubismFacade cubism) {
        Objects.requireNonNull(cubism, "cubism");
        return new DefaultSkinningWeightTransferService(cubism, null);
    }

    /**
     * Creates a service bound directly to an active {@link CubismModel} for callers that already own
     * an active authoring transaction on the host UI thread.
     *
     * @param model active Cubism model
     * @return model-backed weight transfer and cleanup service
     */
    static SkinningWeightTransferService forModel(final CubismModel model) {
        Objects.requireNonNull(model, "model");
        return new DefaultSkinningWeightTransferService(null, model);
    }

    /**
     * Returns a fail-closed unavailable implementation.
     *
     * @return unavailable weight transfer service
     */
    static SkinningWeightTransferService unavailable() {
        return new SkinningWeightTransferService() {
            @Override
            public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
                Objects.requireNonNull(request, "request");
                throw new UnsupportedOperationException("Skinning weight transfer is unavailable.");
            }

            @Override
            public WeightTransferResult applyWeightTransfer(final WeightTransferRequest request) {
                Objects.requireNonNull(request, "request");
                throw new UnsupportedOperationException("Skinning weight transfer is unavailable.");
            }

            @Override
            public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
                Objects.requireNonNull(request, "request");
                throw new UnsupportedOperationException("Skinning weight cleanup is unavailable.");
            }
        };
    }

    /** Spatial sampling mode used to map target ArtMesh vertices onto the source ArtMesh. */
    enum TransferMode {
        /** 2D barycentric coordinate interpolation over source ArtMesh triangles. */
        INTERPOLATE,
        /** Nearest source vertex within a non-negative finite distance tolerance. */
        NEAREST,
        /** Direct 1-to-1 vertex index transfer requiring identical vertex count and triangle topology. */
        TOPOLOGY
    }

    /** Coordinate space from which ArtMesh vertex positions are sampled. */
    enum GeometrySpace {
        /** Authored base source geometry from {@code Drawable.authoringSnapshot().sourceGeometry()}. */
        SOURCE,
        /** Current keyform geometry from {@code Drawable.geometry()}. */
        CURRENT_KEYFORM
    }

    /** Fallback policy when pruning removes all valid influences from a previously bound vertex. */
    enum EmptyRowPolicy {
        /** Keep the single highest-weight original influence normalized to {@code 1.0f}. */
        KEEP_DOMINANT,
        /** Reject the cleanup request with {@link EmptyWeightRowException} before any write occurs. */
        REJECT
    }

    /**
     * Exception thrown when a weight transfer or cleanup request exceeds hard vertex, triangle, or Glue budgets.
     */
    final class BudgetExceededException extends RuntimeException {
        /**
         * Creates a new {@code BudgetExceededException}.
         *
         * @param message descriptive budget violation message
         */
        public BudgetExceededException(final String message) {
            super(Objects.requireNonNull(message, "message"));
        }
    }

    /**
     * Exception thrown when {@link EmptyRowPolicy#REJECT} is active and pruning removes all valid influences
     * from one or more bound vertices.
     */
    final class EmptyWeightRowException extends IllegalArgumentException {
        /** Bounded list of vertex indices whose weights were completely pruned. */
        private final List<Integer> offendingVertexIndices;

        /**
         * Creates a new {@code EmptyWeightRowException}.
         *
         * @param message descriptive error message
         * @param offendingVertexIndices bounded list of vertex indices whose weights were completely pruned
         */
        public EmptyWeightRowException(final String message, final List<Integer> offendingVertexIndices) {
            super(Objects.requireNonNull(message, "message"));
            this.offendingVertexIndices =
                    offendingVertexIndices == null ? List.of() : List.copyOf(offendingVertexIndices);
        }

        /**
         * Returns the bounded list of offending vertex indices.
         *
         * @return immutable list of offending vertex indices
         */
        public List<Integer> offendingVertexIndices() {
            return offendingVertexIndices;
        }
    }

    /**
     * Options controlling Glue weight pruning and deterministic renormalization.
     *
     * @param maxInfluences maximum number of surviving Glue influences per vertex (positive integer)
     * @param cutoff minimum weight threshold in {@code [0, 1]} below which influences are pruned
     * @param restrictToGlueIds optional Glue ID whitelist; empty admits all Glues attached to the ArtMesh
     * @param vertexIndices optional subset of vertex indices to clean; empty cleans all vertices
     * @param emptyRowPolicy policy when pruning empties a previously bound vertex (defaults to {@link EmptyRowPolicy#KEEP_DOMINANT})
     */
    record WeightCleanupOptions(
            int maxInfluences,
            float cutoff,
            List<String> restrictToGlueIds,
            List<Integer> vertexIndices,
            EmptyRowPolicy emptyRowPolicy) {

        /**
         * Validates cleanup bounds and defensively copies collection inputs.
         *
         * @param maxInfluences maximum number of surviving Glue influences per vertex
         * @param cutoff minimum weight threshold in {@code [0, 1]}
         * @param restrictToGlueIds optional Glue ID whitelist
         * @param vertexIndices optional subset of vertex indices
         * @param emptyRowPolicy empty-row fallback policy
         */
        public WeightCleanupOptions {
            if (maxInfluences < 1) {
                throw new IllegalArgumentException("maxInfluences must be >= 1, got: " + maxInfluences);
            }
            if (!Float.isFinite(cutoff) || cutoff < 0.0f || cutoff > 1.0f) {
                throw new IllegalArgumentException("cutoff must be finite within [0, 1], got: " + cutoff);
            }
            restrictToGlueIds = copyNonBlankStrings(restrictToGlueIds, "restrictToGlueIds");
            vertexIndices = copyUniqueNonNegativeInts(vertexIndices, "vertexIndices");
            emptyRowPolicy = emptyRowPolicy == null ? EmptyRowPolicy.KEEP_DOMINANT : emptyRowPolicy;
        }
    }

    /**
     * Request to preview or apply spatial Glue weight transfer from one ArtMesh to another.
     *
     * @param sourceArtMeshId source ArtMesh identifier owning the reference Glue bindings
     * @param targetArtMeshId target ArtMesh identifier receiving transferred weights
     * @param mode spatial sampling mode ({@link TransferMode#INTERPOLATE}, {@link TransferMode#NEAREST}, or {@link TransferMode#TOPOLOGY})
     * @param geometrySpace coordinate space for vertex positions (defaults to {@link GeometrySpace#SOURCE})
     * @param tolerance non-negative finite distance cap (required for {@link TransferMode#NEAREST}; optional fallback for {@link TransferMode#INTERPOLATE})
     * @param mirrorAxis optional horizontal X symmetry axis projecting source X as {@code 2 * mirrorAxis - x}
     * @param glueMapping optional explicit map from source Glue ID to target Glue ID
     * @param targetGlueIds optional filter restricting which target Glue IDs are updated
     * @param vertexIndices optional subset of target ArtMesh vertex indices; empty transfers all vertices
     * @param cleanupOptions optional post-transfer pruning and normalization options
     */
    record WeightTransferRequest(
            String sourceArtMeshId,
            String targetArtMeshId,
            TransferMode mode,
            GeometrySpace geometrySpace,
            Optional<Float> tolerance,
            Optional<Float> mirrorAxis,
            Map<String, String> glueMapping,
            List<String> targetGlueIds,
            List<Integer> vertexIndices,
            Optional<WeightCleanupOptions> cleanupOptions) {

        /**
         * Validates transfer parameters and normalizes optional and collection fields.
         *
         * @param sourceArtMeshId source ArtMesh identifier
         * @param targetArtMeshId target ArtMesh identifier
         * @param mode spatial sampling mode
         * @param geometrySpace coordinate space for vertex positions
         * @param tolerance optional non-negative finite distance tolerance
         * @param mirrorAxis optional horizontal X symmetry axis
         * @param glueMapping optional explicit source-to-target Glue ID mapping
         * @param targetGlueIds optional target Glue ID filter
         * @param vertexIndices optional target vertex index subset
         * @param cleanupOptions optional post-transfer cleanup options
         */
        public WeightTransferRequest {
            sourceArtMeshId = requireNonBlank(sourceArtMeshId, "sourceArtMeshId");
            targetArtMeshId = requireNonBlank(targetArtMeshId, "targetArtMeshId");
            if (sourceArtMeshId.equals(targetArtMeshId)) {
                throw new IllegalArgumentException("sourceArtMeshId and targetArtMeshId must differ");
            }
            mode = Objects.requireNonNull(mode, "mode");
            geometrySpace = geometrySpace == null ? GeometrySpace.SOURCE : geometrySpace;
            tolerance = tolerance == null ? Optional.empty() : tolerance;
            if (tolerance.isPresent()) {
                final float tol = tolerance.get();
                if (!Float.isFinite(tol) || tol < 0.0f) {
                    throw new IllegalArgumentException("tolerance must be finite and non-negative, got: " + tol);
                }
            }
            if (mode == TransferMode.NEAREST && tolerance.isEmpty()) {
                throw new IllegalArgumentException("tolerance is required for NEAREST transfer mode");
            }
            mirrorAxis = mirrorAxis == null ? Optional.empty() : mirrorAxis;
            if (mirrorAxis.isPresent() && !Float.isFinite(mirrorAxis.get())) {
                throw new IllegalArgumentException("mirrorAxis must be finite");
            }
            glueMapping = copyNonBlankStringMap(glueMapping, "glueMapping");
            targetGlueIds = copyNonBlankStrings(targetGlueIds, "targetGlueIds");
            vertexIndices = copyUniqueNonNegativeInts(vertexIndices, "vertexIndices");
            cleanupOptions = cleanupOptions == null ? Optional.empty() : cleanupOptions;
        }
    }

    /**
     * Per-Glue summary of planned or applied weight transfer changes.
     *
     * @param sourceGlueId source Glue ID whose weights were sampled
     * @param targetGlueId existing target Glue ID, or planned/created target Glue name/ID
     * @param createNew {@code true} if a new Glue is planned or was created for this mapping
     * @param bindingCountBefore number of vertex bindings on the target Glue before transfer
     * @param bindingCountAfter number of vertex bindings on the target Glue after transfer
     * @param changedBindings number of vertex bindings added, removed, or modified on this Glue
     */
    record GlueTransferSummary(
            String sourceGlueId,
            String targetGlueId,
            boolean createNew,
            int bindingCountBefore,
            int bindingCountAfter,
            int changedBindings) {

        /**
         * Validates non-null IDs and non-negative counts.
         *
         * @param sourceGlueId source Glue ID
         * @param targetGlueId target Glue ID or planned name
         * @param createNew whether a new Glue is created
         * @param bindingCountBefore binding count before transfer
         * @param bindingCountAfter binding count after transfer
         * @param changedBindings changed binding count
         */
        public GlueTransferSummary {
            sourceGlueId = requireNonBlank(sourceGlueId, "sourceGlueId");
            targetGlueId = requireNonBlank(targetGlueId, "targetGlueId");
            requireNonNegative(bindingCountBefore, "bindingCountBefore");
            requireNonNegative(bindingCountAfter, "bindingCountAfter");
            requireNonNegative(changedBindings, "changedBindings");
        }
    }

    /**
     * Read-only preview summary of a spatial weight transfer plan.
     *
     * @param sourceArtMeshId source ArtMesh ID
     * @param targetArtMeshId target ArtMesh ID
     * @param mode spatial sampling mode used
     * @param geometrySpace geometry space used
     * @param totalTargetVertices total target vertices evaluated in the request
     * @param matchedVertices number of target vertices successfully matched to source geometry
     * @param unmatchedVertices number of target vertices with no match
     * @param unmatchedVertexIndices bounded sample of unmatched target vertex indices
     * @param unmatchedIndicesTruncated {@code true} if {@code unmatchedVertexIndices} was truncated to {@link #MAX_UNMATCHED_SAMPLE_INDICES}
     * @param affectedGlueIds ordered list of affected target Glue IDs or planned names
     * @param glueSummaries per-Glue change summaries
     * @param totalChangedBindings total vertex bindings changed across all Glues
     */
    record WeightTransferPreview(
            String sourceArtMeshId,
            String targetArtMeshId,
            TransferMode mode,
            GeometrySpace geometrySpace,
            int totalTargetVertices,
            int matchedVertices,
            int unmatchedVertices,
            List<Integer> unmatchedVertexIndices,
            boolean unmatchedIndicesTruncated,
            List<String> affectedGlueIds,
            List<GlueTransferSummary> glueSummaries,
            int totalChangedBindings) {

        /**
         * Validates preview statistics and defensively copies lists.
         *
         * @param sourceArtMeshId source ArtMesh ID
         * @param targetArtMeshId target ArtMesh ID
         * @param mode transfer mode
         * @param geometrySpace geometry space
         * @param totalTargetVertices total evaluated target vertices
         * @param matchedVertices matched vertex count
         * @param unmatchedVertices unmatched vertex count
         * @param unmatchedVertexIndices bounded unmatched vertex indices
         * @param unmatchedIndicesTruncated whether unmatched indices were truncated
         * @param affectedGlueIds affected Glue IDs
         * @param glueSummaries per-Glue summaries
         * @param totalChangedBindings total changed binding count
         */
        public WeightTransferPreview {
            sourceArtMeshId = requireNonBlank(sourceArtMeshId, "sourceArtMeshId");
            targetArtMeshId = requireNonBlank(targetArtMeshId, "targetArtMeshId");
            mode = Objects.requireNonNull(mode, "mode");
            geometrySpace = Objects.requireNonNull(geometrySpace, "geometrySpace");
            requireNonNegative(totalTargetVertices, "totalTargetVertices");
            requireNonNegative(matchedVertices, "matchedVertices");
            requireNonNegative(unmatchedVertices, "unmatchedVertices");
            unmatchedVertexIndices = unmatchedVertexIndices == null ? List.of() : List.copyOf(unmatchedVertexIndices);
            affectedGlueIds = affectedGlueIds == null ? List.of() : List.copyOf(affectedGlueIds);
            glueSummaries = glueSummaries == null ? List.of() : List.copyOf(glueSummaries);
            requireNonNegative(totalChangedBindings, "totalChangedBindings");
        }
    }

    /**
     * Result of applying a spatial weight transfer to the model.
     *
     * @param summary coverage and per-Glue change summary
     * @param updatedGlueIds IDs of existing Glues whose bindings were updated
     * @param createdGlueIds IDs of newly created Glues
     * @param applied {@code true} if at least one Glue was created or modified
     */
    record WeightTransferResult(
            WeightTransferPreview summary, List<String> updatedGlueIds, List<String> createdGlueIds, boolean applied) {

        /**
         * Validates result fields and defensively copies lists.
         *
         * @param summary coverage and per-Glue summary
         * @param updatedGlueIds updated Glue IDs
         * @param createdGlueIds created Glue IDs
         * @param applied whether any Glue changed
         */
        public WeightTransferResult {
            summary = Objects.requireNonNull(summary, "summary");
            updatedGlueIds = updatedGlueIds == null ? List.of() : List.copyOf(updatedGlueIds);
            createdGlueIds = createdGlueIds == null ? List.of() : List.copyOf(createdGlueIds);
        }
    }

    /**
     * Request to prune and renormalize Glue weights on an ArtMesh.
     *
     * @param artMeshId target ArtMesh identifier
     * @param options cleanup options (max influences, cutoff, filters, empty-row policy)
     * @param dryRun when {@code true}, computes and returns summary statistics without mutating the model
     */
    record WeightCleanupRequest(String artMeshId, WeightCleanupOptions options, boolean dryRun) {

        /**
         * Validates required cleanup request fields.
         *
         * @param artMeshId target ArtMesh identifier
         * @param options cleanup options
         * @param dryRun dry-run flag
         */
        public WeightCleanupRequest {
            artMeshId = requireNonBlank(artMeshId, "artMeshId");
            options = Objects.requireNonNull(options, "options");
        }
    }

    /**
     * Per-Glue summary of weight cleanup changes.
     *
     * @param glueId Glue identifier
     * @param bindingCountBefore binding count before cleanup
     * @param bindingCountAfter binding count after cleanup
     * @param removedBindings number of bindings pruned from this Glue
     * @param renormalizedBindings number of surviving bindings whose weight changed after renormalization
     */
    record GlueCleanupSummary(
            String glueId,
            int bindingCountBefore,
            int bindingCountAfter,
            int removedBindings,
            int renormalizedBindings) {

        /**
         * Validates non-null ID and non-negative counts.
         *
         * @param glueId Glue identifier
         * @param bindingCountBefore binding count before cleanup
         * @param bindingCountAfter binding count after cleanup
         * @param removedBindings removed binding count
         * @param renormalizedBindings renormalized binding count
         */
        public GlueCleanupSummary {
            glueId = requireNonBlank(glueId, "glueId");
            requireNonNegative(bindingCountBefore, "bindingCountBefore");
            requireNonNegative(bindingCountAfter, "bindingCountAfter");
            requireNonNegative(removedBindings, "removedBindings");
            requireNonNegative(renormalizedBindings, "renormalizedBindings");
        }
    }

    /**
     * Result of previewing or applying Glue weight cleanup on an ArtMesh.
     *
     * @param artMeshId target ArtMesh identifier
     * @param dryRun {@code true} if no model writes were performed
     * @param applied {@code true} if at least one Glue binding was written to the model
     * @param totalVerticesInspected number of vertices inspected by cleanup
     * @param modifiedVertices number of vertices whose weights changed
     * @param fallbackVertices number of vertices preserved via {@link EmptyRowPolicy#KEEP_DOMINANT}
     * @param affectedGlueIds ordered list of Glue IDs modified (or planned to be modified in dry run)
     * @param glueSummaries per-Glue cleanup summaries
     * @param totalRemovedBindings total bindings pruned across all Glues
     * @param totalRenormalizedBindings total surviving bindings renormalized across all Glues
     */
    record WeightCleanupResult(
            String artMeshId,
            boolean dryRun,
            boolean applied,
            int totalVerticesInspected,
            int modifiedVertices,
            int fallbackVertices,
            List<String> affectedGlueIds,
            List<GlueCleanupSummary> glueSummaries,
            int totalRemovedBindings,
            int totalRenormalizedBindings) {

        /**
         * Validates cleanup result fields and defensively copies lists.
         *
         * @param artMeshId target ArtMesh identifier
         * @param dryRun dry-run flag
         * @param applied whether writes were applied
         * @param totalVerticesInspected total inspected vertex count
         * @param modifiedVertices modified vertex count
         * @param fallbackVertices fallback vertex count
         * @param affectedGlueIds affected Glue IDs
         * @param glueSummaries per-Glue summaries
         * @param totalRemovedBindings total removed binding count
         * @param totalRenormalizedBindings total renormalized binding count
         */
        public WeightCleanupResult {
            artMeshId = requireNonBlank(artMeshId, "artMeshId");
            requireNonNegative(totalVerticesInspected, "totalVerticesInspected");
            requireNonNegative(modifiedVertices, "modifiedVertices");
            requireNonNegative(fallbackVertices, "fallbackVertices");
            affectedGlueIds = affectedGlueIds == null ? List.of() : List.copyOf(affectedGlueIds);
            glueSummaries = glueSummaries == null ? List.of() : List.copyOf(glueSummaries);
            requireNonNegative(totalRemovedBindings, "totalRemovedBindings");
            requireNonNegative(totalRenormalizedBindings, "totalRenormalizedBindings");
        }
    }

    private static String requireNonBlank(final String value, final String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must be non-blank");
        }
        return value;
    }

    private static void requireNonNegative(final int value, final String field) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " must be non-negative, got: " + value);
        }
    }

    private static List<String> copyNonBlankStrings(final List<String> values, final String field) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        final List<String> copy = List.copyOf(values);
        for (String item : copy) {
            if (item == null || item.isBlank()) {
                throw new IllegalArgumentException(field + " must contain only non-blank strings");
            }
        }
        if (copy.stream().distinct().count() != copy.size()) {
            throw new IllegalArgumentException(field + " must not contain duplicates");
        }
        return copy;
    }

    private static List<Integer> copyUniqueNonNegativeInts(final List<Integer> values, final String field) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        final List<Integer> copy = List.copyOf(values);
        for (Integer item : copy) {
            if (item == null || item < 0) {
                throw new IllegalArgumentException(field + " must contain only non-negative integers");
            }
        }
        if (copy.stream().distinct().count() != copy.size()) {
            throw new IllegalArgumentException(field + " must not contain duplicate vertex indices");
        }
        return copy;
    }

    private static Map<String, String> copyNonBlankStringMap(final Map<String, String> values, final String field) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        final LinkedHashMap<String, String> copy = new LinkedHashMap<>(values.size());
        for (Map.Entry<String, String> entry : values.entrySet()) {
            final String key = requireNonBlank(entry.getKey(), field + " key");
            final String val = requireNonBlank(entry.getValue(), field + " value");
            copy.put(key, val);
        }
        return Collections.unmodifiableMap(copy);
    }
}
