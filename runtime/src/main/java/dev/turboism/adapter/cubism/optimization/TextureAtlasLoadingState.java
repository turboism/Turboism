package dev.turboism.adapter.cubism.optimization;

import java.util.function.BooleanSupplier;

/**
 * Shared read-only signal reporting whether texture-atlas initialization (or one of its detached
 * solver workers) is currently executing on the calling thread.
 */
public final class TextureAtlasLoadingState {

    private static final BooleanSupplier ALWAYS_FALSE = () -> false;

    private static volatile BooleanSupplier initializingSupplier = ALWAYS_FALSE;

    private TextureAtlasLoadingState() {}

    /**
     * Registers the supplier owned by {@code TextureAtlasLoading}.
     *
     * @param supplier the supplier
     */
    public static void registerInitializingSupplier(final BooleanSupplier supplier) {
        initializingSupplier = supplier == null ? ALWAYS_FALSE : supplier;
    }

    /**
     * Returns whether the calling thread is inside an active texture-atlas initialization scope.
     *
     * @return {@code true} if is initializing
     */
    public static boolean isInitializing() {
        return initializingSupplier.getAsBoolean();
    }
}
