package dev.turboism.sdk.cubism.mirror;

import java.util.Objects;

final class MirrorContracts {

    private MirrorContracts() {}

    static String requireText(final String value, final String fieldName) {
        Objects.requireNonNull(value, fieldName);
        final String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return trimmed;
    }
}
