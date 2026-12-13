package dev.turboism.sdk.ui.settings;

import java.util.Objects;
import java.util.regex.Pattern;

final class SettingsContracts {

    static final Pattern ID_PATTERN = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}");
    static final Pattern TAB_ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    static final int MAX_LINK_LABEL_LENGTH = 64;
    static final int MAX_ID_LENGTH = 128;
    static final int MAX_TAB_TITLE_LENGTH = 128;
    static final int MAX_LABEL_LENGTH = 256;
    static final int MAX_NOTE_LENGTH = 512;
    static final int MAX_RESULT_TEXT_LENGTH = 4_096;
    static final int MAX_OPTIONS = 128;
    static final int MAX_COLUMNS = 128;

    private SettingsContracts() {}

    static String requireId(final String value) {
        final String id = requireText(value, "id", MAX_ID_LENGTH);
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("id contains unsupported characters");
        }
        return id;
    }

    static String requireContributionId(final String value) {
        Objects.requireNonNull(value, "id");
        if (!ID_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("id contains unsupported characters");
        }
        return value;
    }

    static String requireText(final String value, final String name, final int max) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > max) {
            throw new IllegalArgumentException(name + " must contain 1-" + max + " characters");
        }
        return value;
    }
}
