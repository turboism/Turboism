package dev.turboism.sdk.script;

import java.util.Objects;

final class ScriptContracts {

    static final int MAX_ARGUMENTS = 64;
    static final int MAX_IDENTIFIER_LENGTH = 128;
    static final int MAX_NAME_LENGTH = 256;
    static final int MAX_ENTRY_LENGTH = 512;
    static final int MAX_FAILURE_MESSAGE_LENGTH = 2_048;
    static final int MAX_ARGUMENT_VALUE_LENGTH = 4_096;

    private ScriptContracts() {}

    static String requireTrimmedText(final String value, final String field, final int maxLength) {
        return requireTrimmedText(value, field, field, maxLength);
    }

    static String requireTrimmedText(
            final String value, final String nullName, final String errorLabel, final int maxLength) {
        final String normalized = Objects.requireNonNull(value, nullName).trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(errorLabel + " must contain 1-" + maxLength + " characters");
        }
        return normalized;
    }
}
