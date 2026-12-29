package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Paginated result of a read-only bidirectional reference graph query.
 *
 * @param subject the queried node
 * @param direction the requested traversal direction
 * @param roleFilter the applied role filter (empty when unfiltered)
 * @param totalCount total matching edges across all pages
 * @param countsByRole total matching edge counts per role across all pages
 * @param edges the bounded list of edges in this page
 * @param nextCursor opaque cursor for the next page, or empty when no further pages exist
 * @param unavailableExtractors sorted list of optional host extractors that were unavailable on
 *     the current Cubism version or model
 */
@CubismEditor(from = "5.0.00")
public record ModelReferencePage(
        ModelReferenceNode subject,
        ModelReferenceDirection direction,
        Set<ModelReferenceRole> roleFilter,
        int totalCount,
        Map<ModelReferenceRole, Integer> countsByRole,
        List<ModelReferenceEdge> edges,
        Optional<String> nextCursor,
        List<String> unavailableExtractors) {

    /**
     * Validates and defensively copies all collections.
     *
     * @param subject the queried node
     * @param direction the traversal direction
     * @param roleFilter the applied role filter
     * @param totalCount total matching edges across all pages
     * @param countsByRole total matching edge counts per role
     * @param edges the edges on this page
     * @param nextCursor next page cursor
     * @param unavailableExtractors unavailable optional extractors
     */
    public ModelReferencePage {
        subject = Objects.requireNonNull(subject, "subject");
        direction = Objects.requireNonNull(direction, "direction");
        roleFilter = Set.copyOf(Objects.requireNonNull(roleFilter, "roleFilter"));
        if (totalCount < 0) {
            throw new IllegalArgumentException("totalCount must be non-negative: " + totalCount);
        }
        final EnumMap<ModelReferenceRole, Integer> copiedCounts = new EnumMap<>(ModelReferenceRole.class);
        Objects.requireNonNull(countsByRole, "countsByRole").forEach((role, count) -> {
            Objects.requireNonNull(role, "role");
            if (count == null || count < 0) {
                throw new IllegalArgumentException("countsByRole values must be non-negative");
            }
            copiedCounts.put(role, count);
        });
        countsByRole = Map.copyOf(copiedCounts);
        edges = List.copyOf(Objects.requireNonNull(edges, "edges"));
        nextCursor = Objects.requireNonNull(nextCursor, "nextCursor");
        unavailableExtractors = List.copyOf(Objects.requireNonNull(unavailableExtractors, "unavailableExtractors"));
    }
}
