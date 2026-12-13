package dev.turboism.sdk.cubism.model;

import java.util.Objects;
import java.util.OptionalInt;

final class ModelContracts {

    static final int MAX_IDENTIFIER_LENGTH = 256;
    static final int MAX_INSERT_POINT_COUNT = 64;

    private ModelContracts() {}

    static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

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

    static void requireFinite(final float value, final String name) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    static void requireNonNegative(final int value, final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
    }

    static OptionalInt requireNonNegative(final OptionalInt value, final String name) {
        if (value == null) {
            throw new NullPointerException(name);
        }
        if (value.isPresent()) {
            requireNonNegative(value.getAsInt(), name);
        }
        return value;
    }
}
