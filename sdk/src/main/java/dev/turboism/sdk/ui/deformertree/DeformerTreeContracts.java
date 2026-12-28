package dev.turboism.sdk.ui.deformertree;

import java.util.Objects;

final class DeformerTreeContracts {

    private DeformerTreeContracts() {}

    static String requireText(final String value, final String fieldName) {
        Objects.requireNonNull(value, fieldName);
        final String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return trimmed;
    }
}
