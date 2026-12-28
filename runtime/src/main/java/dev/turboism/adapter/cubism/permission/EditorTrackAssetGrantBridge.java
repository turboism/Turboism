package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * Runtime-internal bridge allowing {@code dev.turboism.userfile} to register its owner-scoped
 * read-grant path resolver without introducing a reverse dependency from {@code dev.turboism.adapter}
 * to {@code dev.turboism.userfile}.
 */
public final class EditorTrackAssetGrantBridge {

    private static volatile BiFunction<String, UserFileHandle, Path> readFileResolver =
            (callerPluginId, handle) -> null;
    private static volatile BiFunction<String, UserFileHandle, Path> writeFileResolver =
            (callerPluginId, handle) -> null;
    private static final ThreadLocal<String> CALLER_PLUGIN_ID = new ThreadLocal<>();

    private EditorTrackAssetGrantBridge() {}

    /**
     * Registers the runtime owner-scoped read-file grant resolver.
     *
     * @param resolver non-null function mapping {@code (callerPluginId, handle)} to a validated
     *     host {@link Path}, or {@code null} when rejected
     */
    public static void registerReadFileResolver(final BiFunction<String, UserFileHandle, Path> resolver) {
        readFileResolver = Objects.requireNonNull(resolver, "resolver");
    }

    /**
     * Registers the runtime owner-scoped write-file grant resolver.
     *
     * @param resolver non-null function mapping {@code (callerPluginId, handle)} to a validated
     *     host {@link Path}, or {@code null} when rejected
     */
    public static void registerWriteFileResolver(final BiFunction<String, UserFileHandle, Path> resolver) {
        writeFileResolver = Objects.requireNonNull(resolver, "resolver");
    }

    /**
     * Binds the authenticated plugin ID for the duration of a track asset binding operation.
     *
     * @param <T> return value type
     * @param pluginId authenticated plugin identifier
     * @param action callback executed under the caller plugin context
     * @return value produced by {@code action}
     */
    public static <T> T withCallerPlugin(final String pluginId, final Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        final String previous = CALLER_PLUGIN_ID.get();
        CALLER_PLUGIN_ID.set(Objects.requireNonNull(pluginId, "pluginId"));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CALLER_PLUGIN_ID.remove();
            } else {
                CALLER_PLUGIN_ID.set(previous);
            }
        }
    }

    /**
     * Binds the authenticated plugin ID for the duration of a void track asset binding operation.
     *
     * @param pluginId authenticated plugin identifier
     * @param action callback executed under the caller plugin context
     */
    public static void runWithCallerPlugin(final String pluginId, final Runnable action) {
        Objects.requireNonNull(action, "action");
        withCallerPlugin(pluginId, () -> {
            action.run();
            return null;
        });
    }

    /**
     * Resolves a caller-owned read-file grant handle to a validated host path.
     *
     * @param handle user file handle granted for track asset binding
     * @return validated host path, or {@code null} when rejected or unowned
     */
    public static Path resolveReadFile(final UserFileHandle handle) {
        return readFileResolver.apply(CALLER_PLUGIN_ID.get(), Objects.requireNonNull(handle, "handle"));
    }

    /**
     * Resolves a caller-owned write-file grant handle to a validated host path.
     *
     * @param handle user file handle granted for write operations
     * @return validated host path, or {@code null} when rejected or unowned
     */
    public static Path resolveWriteFile(final UserFileHandle handle) {
        return writeFileResolver.apply(CALLER_PLUGIN_ID.get(), Objects.requireNonNull(handle, "handle"));
    }
}
