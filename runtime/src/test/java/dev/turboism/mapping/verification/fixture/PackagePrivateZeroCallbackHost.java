package dev.turboism.mapping.verification.fixture;

public final class PackagePrivateZeroCallbackHost {

    private PackagePrivateZeroCallbackHost() {}

    public static Class<?> callbackType() {
        return Callback.class;
    }

    public static Object createCallback(final String value) {
        return (Callback) () -> value;
    }

    public static Object invoke(final Callback callback) {
        return callback.run();
    }

    interface Callback {
        String run();
    }
}
