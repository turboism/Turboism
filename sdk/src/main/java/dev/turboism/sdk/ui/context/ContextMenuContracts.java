package dev.turboism.sdk.ui.context;

import java.util.Objects;

final class ContextMenuContracts {

    static final String SYNTHETIC_ACTION_PREFIX = "context-menu.";

    private ContextMenuContracts() {}

    static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
