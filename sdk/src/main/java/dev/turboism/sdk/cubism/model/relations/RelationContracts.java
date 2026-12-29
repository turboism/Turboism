package dev.turboism.sdk.cubism.model.relations;

import java.util.Objects;

final class RelationContracts {

    static final int MAX_IDENTIFIER_LENGTH = 256;

    private RelationContracts() {}

    static String requireStrippedText(final String value, final String name, final int maxLength) {
        final String normalized = Objects.requireNonNull(value, name).strip();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(name + " must not exceed " + maxLength + " characters");
        }
        return normalized;
    }
}
