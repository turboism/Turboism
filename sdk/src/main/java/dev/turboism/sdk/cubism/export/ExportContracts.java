package dev.turboism.sdk.cubism.export;

import java.util.Objects;
import java.util.regex.Pattern;

final class ExportContracts {

    static final int MAX_KEY_LENGTH = 128;
    static final Pattern KEY_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,127}");

    private ExportContracts() {}

    static String requireBoundedKey(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(name + " must contain 1-" + MAX_KEY_LENGTH + " characters");
        }
        return requireKey(value, name);
    }

    static String requireKey(final String value, final String name) {
        if (value.length() > MAX_KEY_LENGTH || !KEY_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(name + " must be a lowercase config key");
        }
        return value;
    }

    static String requireReasonKey(final String value) {
        Objects.requireNonNull(value, "reasonKey");
        if (value.length() > MAX_KEY_LENGTH || !KEY_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("reasonKey must be a lowercase key");
        }
        return value;
    }
}
