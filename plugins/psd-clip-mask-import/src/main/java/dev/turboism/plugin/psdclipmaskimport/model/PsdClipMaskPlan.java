package dev.turboism.plugin.psdclipmaskimport.model;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Plugin-private previewable import plan built from all PSD relationship
 * candidates of the active model.
 *
 * <p>Items keep PSD/source order. {@code assignments} are ready to write,
 * {@code conflicts} are ready to write only after explicit overwrite
 * confirmation, and {@code skips} are never written. Every item preserves all
 * contributing source layer references in order.</p>
 *
 * @param assignments the assignments
 * @param conflicts the conflicts
 * @param skips the skips
 */
public record PsdClipMaskPlan(List<Assignment> assignments, List<Conflict> conflicts, List<Skip> skips) {
    /**
     * Creates a new {@code PsdClipMaskPlan} instance.
     *
     * @param assignments the assignments
     * @param conflicts the conflicts
     * @param skips the skips
     */
    public PsdClipMaskPlan {
        assignments = List.copyOf(Objects.requireNonNull(assignments, "assignments"));
        conflicts = List.copyOf(Objects.requireNonNull(conflicts, "conflicts"));
        skips = List.copyOf(Objects.requireNonNull(skips, "skips"));
    }

    /**
     * True when there is nothing the user could confirm.
     *
     * @return {@code true} if is empty
     */
    public boolean isEmpty() {
        return assignments.isEmpty() && conflicts.isEmpty();
    }

    /**
     * One contributing PSD relationship (document + layer) of an item.
     *
     * @param documentId the document id
     * @param layerId the layer id
     */
    public record SourceRef(String documentId, String layerId) {
        /**
         * Creates a new {@code SourceRef} instance.
         *
         * @param documentId the document id
         * @param layerId the layer id
         */
        public SourceRef {
            documentId = Objects.requireNonNull(documentId, "documentId");
            layerId = Objects.requireNonNull(layerId, "layerId");
        }
    }

    /**
     * A target whose masks were aggregated from one or more relationships of a
     * single PSD document, with no overwrite conflict, in PSD/source order.
     *
     * @param targetArtMeshId the target art mesh id
     * @param orderedMaskArtMeshIds the ordered mask art mesh ids
     * @param sourceLayers the source layers
     */
    public record Assignment(
            ArtMeshId targetArtMeshId, List<ArtMeshId> orderedMaskArtMeshIds, List<SourceRef> sourceLayers) {
        /**
         * Creates a new {@code Assignment} instance.
         *
         * @param targetArtMeshId the target art mesh id
         * @param orderedMaskArtMeshIds the ordered mask art mesh ids
         * @param sourceLayers the source layers
         */
        public Assignment {
            targetArtMeshId = Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
            orderedMaskArtMeshIds = List.copyOf(Objects.requireNonNull(orderedMaskArtMeshIds, "orderedMaskArtMeshIds"));
            sourceLayers = List.copyOf(Objects.requireNonNull(sourceLayers, "sourceLayers"));
        }
    }

    /**
     * A target whose current clip state differs from the planned state (masks
     * or inversion) and would be overwritten on confirmation. The planned
     * inversion is always {@code false}; {@code existingInverted} is the
     * current host value.
     *
     * @param targetArtMeshId the target art mesh id
     * @param existingMaskArtMeshIds the existing mask art mesh ids
     * @param existingInverted whether existing inverted is enabled
     * @param plannedMaskArtMeshIds the planned mask art mesh ids
     * @param sourceLayers the source layers
     */
    public record Conflict(
            ArtMeshId targetArtMeshId,
            List<ArtMeshId> existingMaskArtMeshIds,
            boolean existingInverted,
            List<ArtMeshId> plannedMaskArtMeshIds,
            List<SourceRef> sourceLayers) {
        /**
         * Creates a new {@code Conflict} instance.
         *
         * @param targetArtMeshId the target art mesh id
         * @param existingMaskArtMeshIds the existing mask art mesh ids
         * @param existingInverted whether existing inverted is enabled
         * @param plannedMaskArtMeshIds the planned mask art mesh ids
         * @param sourceLayers the source layers
         */
        public Conflict {
            targetArtMeshId = Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
            existingMaskArtMeshIds =
                    List.copyOf(Objects.requireNonNull(existingMaskArtMeshIds, "existingMaskArtMeshIds"));
            plannedMaskArtMeshIds = List.copyOf(Objects.requireNonNull(plannedMaskArtMeshIds, "plannedMaskArtMeshIds"));
            sourceLayers = List.copyOf(Objects.requireNonNull(sourceLayers, "sourceLayers"));
        }
    }

    /**
     * An unresolvable, ambiguous, or no-change relationship that will never be written.
     *
     * @param targetArtMeshId the target art mesh id
     * @param sourceLayers the source layers
     * @param reason the reason
     * @param detail the detail
     */
    public record Skip(ArtMeshId targetArtMeshId, List<SourceRef> sourceLayers, SkipReason reason, String detail) {
        /**
         * Creates a new {@code Skip} instance.
         *
         * @param targetArtMeshId the target art mesh id
         * @param sourceLayers the source layers
         * @param reason the reason
         * @param detail the detail
         */
        public Skip {
            targetArtMeshId = Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
            sourceLayers = List.copyOf(Objects.requireNonNull(sourceLayers, "sourceLayers"));
            reason = Objects.requireNonNull(reason, "reason");
            detail = Objects.requireNonNull(detail, "detail");
        }
    }

    /** Why a relationship became a {@link Skip} instead of an {@link Assignment} or {@link Conflict}. */
    public enum SkipReason {
        /** The ArtMesh bound to the PSD layer does not exist in the model. */
        TARGET_UNRESOLVED,
        /** One or more mask identities from the clipping base subtree do not exist in the model. */
        MASK_UNRESOLVED,
        /** The clipping base layer id cannot be found in its PSD document. */
        BASE_LAYER_UNRESOLVED,
        /** The clipping base subtree resolves to no usable mask identities (empty or self-only). */
        NO_RESOLVED_MASKS,
        /** The target has valid relationships in more than one PSD document; ownership cannot be proven. */
        AMBIGUOUS_DOCUMENT,
        /** The planned ordered masks already match the current clip list; no write is needed. */
        ALREADY_MATCHES
    }

    /**
     * Returns the localization key for a skip reason.
     *
     * @param reason skip reason enum value
     * @return localization key
     */
    public static String skipReasonKey(final SkipReason reason) {
        return "psd.clip-mask-import.skip."
                + reason.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /**
     * Formats ArtMesh identifiers as a comma-separated string.
     *
     * @param ids ordered ArtMesh identifiers
     * @return comma-separated identifier list
     */
    public static String formatIds(final List<ArtMeshId> ids) {
        final StringBuilder joined = new StringBuilder();
        for (int index = 0; index < ids.size(); index++) {
            if (index > 0) {
                joined.append(", ");
            }
            joined.append(ids.get(index).value());
        }
        return joined.toString();
    }
}
