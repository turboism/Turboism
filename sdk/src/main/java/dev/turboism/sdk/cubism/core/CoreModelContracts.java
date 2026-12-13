package dev.turboism.sdk.cubism.core;

final class CoreModelContracts {

    private CoreModelContracts() {}

    static void requireFinite(final float value, final String name) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
