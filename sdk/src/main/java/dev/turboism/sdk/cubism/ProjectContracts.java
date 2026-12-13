package dev.turboism.sdk.cubism;

import java.util.Objects;

final class ProjectContracts {

    private ProjectContracts() {}

    static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
