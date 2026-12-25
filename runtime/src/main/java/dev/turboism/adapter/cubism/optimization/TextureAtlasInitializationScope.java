package dev.turboism.adapter.cubism.optimization;

/**
 * Thread-local scope marker indicating whether the current thread is inside texture atlas
 * initialization (either the EDT session or one of its detached mesh solver workers).
 */
public final class TextureAtlasInitializationScope {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = new ThreadLocal<>();

    private TextureAtlasInitializationScope() {}

    /** Marks entry into an atlas initialization scope on the current thread. */
    public static void enter() {
        final Integer current = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(current == null ? 1 : current + 1);
    }

    /** Marks exit from an atlas initialization scope on the current thread. */
    public static void exit() {
        final Integer current = ACTIVE_DEPTH.get();
        if (current == null || current <= 1) {
            ACTIVE_DEPTH.remove();
        } else {
            ACTIVE_DEPTH.set(current - 1);
        }
    }

    /**
     * Returns whether the current thread is executing inside texture atlas initialization.
     *
     * @return {@code true} if the current thread is inside texture atlas initialization
     */
    public static boolean isInitializing() {
        final Integer current = ACTIVE_DEPTH.get();
        return current != null && current > 0;
    }
}
