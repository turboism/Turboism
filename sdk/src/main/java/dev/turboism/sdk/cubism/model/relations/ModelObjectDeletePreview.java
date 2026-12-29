package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Structured, read-only deletion impact preview bound to a model revision token.
 *
 * @param target the evaluated model object reference
 * @param targetName the display name of the evaluated object
 * @param policy the evaluated deletion policy
 * @param status overall safety classification ({@code READY}, {@code NEEDS_CONFIRMATION}, or
 *     {@code BLOCKED})
 * @param blockReasons non-empty list of blocking reasons when {@code status} is
 *     {@link ModelObjectDeleteStatus#BLOCKED}
 * @param countsByCategory total impact counts per {@link ModelObjectDeleteImpactCategory} across
 *     the entire model (unfiltered by pagination)
 * @param totalImpactCount total number of impact entries matching the request's category filter
 * @param items bounded page of impact items
 * @param nextCursor opaque cursor for the next page, or empty when no further pages exist
 * @param stateToken optional compare-and-swap document/model/history state token captured with this
 *     preview
 * @param unavailableExtractors sorted list of optional host extractors that were unavailable on the
 *     current Cubism version or model
 */
@CubismEditor(from = "5.0.00")
public record ModelObjectDeletePreview(
        ModelObjectReference target,
        String targetName,
        ModelObjectDeletePolicy policy,
        ModelObjectDeleteStatus status,
        List<String> blockReasons,
        Map<ModelObjectDeleteImpactCategory, Integer> countsByCategory,
        int totalImpactCount,
        List<ModelObjectDeleteImpactItem> items,
        Optional<String> nextCursor,
        Optional<ModelObjectStateToken> stateToken,
        List<String> unavailableExtractors) {

    /**
     * Validates and defensively copies all collections and bounds.
     *
     * @param target the evaluated target reference
     * @param targetName the target display name
     * @param policy the evaluated deletion policy
     * @param status the safety classification
     * @param blockReasons reasons blocking deletion
     * @param countsByCategory total counts per impact category
     * @param totalImpactCount total matching impact count
     * @param items paginated impact items
     * @param nextCursor next page cursor
     * @param stateToken optional CAS state token
     * @param unavailableExtractors unavailable optional extractors
     */
    public ModelObjectDeletePreview {
        target = Objects.requireNonNull(target, "target");
        targetName = RelationContracts.requireStrippedText(
                targetName, "targetName", RelationContracts.MAX_IDENTIFIER_LENGTH);
        policy = Objects.requireNonNull(policy, "policy");
        status = Objects.requireNonNull(status, "status");
        blockReasons = List.copyOf(Objects.requireNonNull(blockReasons, "blockReasons"));
        final EnumMap<ModelObjectDeleteImpactCategory, Integer> copiedCounts =
                new EnumMap<>(ModelObjectDeleteImpactCategory.class);
        for (ModelObjectDeleteImpactCategory category : ModelObjectDeleteImpactCategory.values()) {
            final Integer count =
                    Objects.requireNonNull(countsByCategory, "countsByCategory").getOrDefault(category, 0);
            if (count == null || count < 0) {
                throw new IllegalArgumentException("countsByCategory values must be non-negative");
            }
            copiedCounts.put(category, count);
        }
        countsByCategory = Map.copyOf(copiedCounts);
        if (totalImpactCount < 0) {
            throw new IllegalArgumentException("totalImpactCount must be non-negative: " + totalImpactCount);
        }
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        nextCursor = Objects.requireNonNull(nextCursor, "nextCursor");
        stateToken = Objects.requireNonNull(stateToken, "stateToken");
        unavailableExtractors = List.copyOf(Objects.requireNonNull(unavailableExtractors, "unavailableExtractors"));
    }
}
