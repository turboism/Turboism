package dev.turboism.sdk.config;

import java.util.Objects;
import java.util.OptionalInt;
import java.util.regex.Pattern;

final class ConfigContracts {

    static final Pattern KEY_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,127}");
    static final int MAX_KEY_LENGTH = 128;
    static final int MAX_LABEL_LENGTH = 256;
    static final int MAX_COLUMNS = 128;
    static final int MAX_OPTIONS = 128;

    private ConfigContracts() {}

    static String requireKey(final String value) {
        final String key = requireText(value, "key", MAX_KEY_LENGTH);
        if (!KEY_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException("key must be a lowercase config key");
        }
        return key;
    }

    static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    static String requireText(final String value, final String name, final int maximum) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(name + " must contain 1-" + maximum + " characters");
        }
        return value;
    }

    static OptionalInt requireIndex(final OptionalInt value) {
        final OptionalInt index = Objects.requireNonNull(value, "index");
        if (index.isPresent() && index.getAsInt() < 0) {
            throw new IllegalArgumentException("index must not be negative");
        }
        return index;
    }
}
