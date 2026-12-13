package dev.turboism.sdk.ui;

import java.util.Objects;

final class UiContracts {

    static final int MAX_PNG_BYTES = 1024 * 1024;
    static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    static final int MAX_ACTION_LABEL_LENGTH = 64;
    static final int MAX_ID_LENGTH = 128;
    static final int MAX_LABEL_LENGTH = 128;
    static final int MAX_TITLE_LENGTH = 256;
    static final int MAX_URL_LENGTH = 2_048;
    static final int MAX_TEXT_VALUE_LENGTH = 4_096;

    static final int MAX_ACTIONS = 4;
    static final int MAX_DETAIL_ROWS = 12;
    static final int MAX_FIELD_OPTIONS = 32;
    static final int MAX_FIELDS = 64;
    static final int MAX_CHOICES = 128;

    private UiContracts() {}

    static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    static String requireBoundedText(final String value, final String name, final int maxLength) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(name + " must be bounded non-blank text");
        }
        return value;
    }

    static String requireRangeText(final String value, final String name, final int maxLength) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(name + " must contain 1-" + maxLength + " characters");
        }
        return value;
    }

    static String requireLengthAtMost(final String value, final String name, final int maxLength) {
        Objects.requireNonNull(value, name);
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(name + " exceeds " + maxLength + " characters");
        }
        return value;
    }
}
