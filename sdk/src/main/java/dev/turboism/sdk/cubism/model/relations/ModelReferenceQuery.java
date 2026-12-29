package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only query parameters for paginated bidirectional reference traversal.
 *
 * @param kind the queried subject node kind
 * @param id the queried subject node identifier
 * @param direction edge traversal direction ({@code INCOMING}, {@code OUTGOING}, or {@code BOTH})
 * @param roles optional role filter; empty set matches all roles
 * @param cursor optional opaque pagination cursor returned by a previous page
 * @param limit maximum number of edges to return on this page (bounded by {@link #MAX_LIMIT})
 */
@CubismEditor(from = "5.0.00")
public record ModelReferenceQuery(
        ModelReferenceNodeKind kind,
        String id,
        ModelReferenceDirection direction,
        Set<ModelReferenceRole> roles,
        Optional<String> cursor,
        int limit) {

    /** Default page size when callers do not specify an explicit limit. */
    public static final int DEFAULT_LIMIT = 50;

    /** Maximum number of edges returned in a single page. */
    public static final int MAX_LIMIT = 200;

    /**
     * Validates query fields, cursor syntax, and page size bounds.
     *
     * @param kind the queried subject node kind
     * @param id the queried subject node identifier
     * @param direction edge traversal direction
     * @param roles optional role filter
     * @param cursor optional pagination cursor
     * @param limit maximum number of edges per page
     */
    public ModelReferenceQuery {
        kind = Objects.requireNonNull(kind, "kind");
        id = RelationContracts.requireStrippedText(id, "id", RelationContracts.MAX_IDENTIFIER_LENGTH);
        direction = Objects.requireNonNull(direction, "direction");
        roles = Set.copyOf(Objects.requireNonNull(roles, "roles"));
        cursor = Objects.requireNonNull(cursor, "cursor").map(ModelReferenceQuery::validateCursor);
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT + ": " + limit);
        }
    }

    /**
     * Creates a default query for all roles in {@code direction} starting at the first page.
     *
     * @param kind the subject node kind
     * @param id the subject node identifier
     * @param direction the traversal direction
     * @return a bounded query with {@link #DEFAULT_LIMIT}
     */
    public static ModelReferenceQuery of(
            final ModelReferenceNodeKind kind, final String id, final ModelReferenceDirection direction) {
        return new ModelReferenceQuery(kind, id, direction, Set.of(), Optional.empty(), DEFAULT_LIMIT);
    }

    /**
     * Creates a default query for a {@link ModelObjectReference} in {@code direction}.
     *
     * @param reference the model object reference
     * @param direction the traversal direction
     * @return a bounded query with {@link #DEFAULT_LIMIT}
     */
    public static ModelReferenceQuery of(
            final ModelObjectReference reference, final ModelReferenceDirection direction) {
        Objects.requireNonNull(reference, "reference");
        return of(ModelReferenceNodeKind.fromModelObjectKind(reference.kind()), reference.id(), direction);
    }

    static String validateCursor(final String raw) {
        final String stripped = RelationContracts.requireStrippedText(raw, "cursor", 64);
        parseCursorOffset(Optional.of(stripped));
        return stripped;
    }

    static int parseCursorOffset(final Optional<String> cursor) {
        if (cursor.isEmpty()) {
            return 0;
        }
        final String value = cursor.orElseThrow();
        if (!value.startsWith("offset:")) {
            throw new IllegalArgumentException("Invalid pagination cursor: " + value);
        }
        final String digits = value.substring("offset:".length());
        if (digits.isEmpty()) {
            throw new IllegalArgumentException("Invalid pagination cursor: " + value);
        }
        final int offset;
        try {
            offset = Integer.parseInt(digits);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("Invalid pagination cursor: " + value, invalid);
        }
        if (offset < 0) {
            throw new IllegalArgumentException("Pagination cursor offset must be non-negative: " + offset);
        }
        return offset;
    }

    static String encodeCursorOffset(final int offset) {
        return "offset:" + offset;
    }
}
