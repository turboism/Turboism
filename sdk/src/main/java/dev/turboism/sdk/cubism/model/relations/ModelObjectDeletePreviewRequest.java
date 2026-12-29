package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only request for computing a paginated deletion impact preview.
 *
 * @param target the model object to evaluate for deletion
 * @param policy the deletion policy to simulate
 * @param categories optional impact category filter; empty set includes all categories
 * @param cursor optional pagination cursor returned by a previous preview page
 * @param limit maximum number of impact items returned on this page (bounded by {@link #MAX_LIMIT})
 */
@CubismEditor(from = "5.0.00")
public record ModelObjectDeletePreviewRequest(
        ModelObjectReference target,
        ModelObjectDeletePolicy policy,
        Set<ModelObjectDeleteImpactCategory> categories,
        Optional<String> cursor,
        int limit) {

    /** Default page size when callers do not specify an explicit limit. */
    public static final int DEFAULT_LIMIT = ModelReferenceQuery.DEFAULT_LIMIT;

    /** Maximum number of impact items returned in a single page. */
    public static final int MAX_LIMIT = ModelReferenceQuery.MAX_LIMIT;

    /**
     * Validates target, policy, category filter, cursor syntax, and page size bounds.
     *
     * @param target the target model object reference
     * @param policy the deletion policy to evaluate
     * @param categories optional impact category filter
     * @param cursor optional pagination cursor
     * @param limit maximum number of items per page
     */
    public ModelObjectDeletePreviewRequest {
        target = Objects.requireNonNull(target, "target");
        policy = Objects.requireNonNull(policy, "policy");
        categories = Set.copyOf(Objects.requireNonNull(categories, "categories"));
        cursor = Objects.requireNonNull(cursor, "cursor").map(ModelReferenceQuery::validateCursor);
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT + ": " + limit);
        }
    }

    /**
     * Creates a default preview request for {@code target} and {@code policy} covering all impact
     * categories starting from the first page.
     *
     * @param target the target model object reference
     * @param policy the deletion policy to evaluate
     * @return a bounded preview request with {@link #DEFAULT_LIMIT}
     */
    public static ModelObjectDeletePreviewRequest of(
            final ModelObjectReference target, final ModelObjectDeletePolicy policy) {
        return new ModelObjectDeletePreviewRequest(target, policy, Set.of(), Optional.empty(), DEFAULT_LIMIT);
    }
}
