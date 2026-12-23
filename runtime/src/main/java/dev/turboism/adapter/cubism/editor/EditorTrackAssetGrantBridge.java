package dev.turboism.adapter.cubism.editor;

import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;

/**
 * Runtime-internal bridge allowing {@code dev.turboism.userfile} to register its read-grant path
 * resolver without introducing a reverse dependency from {@code dev.turboism.adapter} to
 * {@code dev.turboism.userfile}.
 */
public final class EditorTrackAssetGrantBridge {

    private static volatile Function<UserFileHandle, Path> readFileResolver = handle -> null;

    private EditorTrackAssetGrantBridge() {}

    /**
     * Registers the runtime read-file grant resolver.
     *
     * @param resolver non-null function mapping an active READ {@link UserFileHandle} to its
     *     validated host {@link Path}, or {@code null} when rejected
     */
    public static void registerReadFileResolver(final Function<UserFileHandle, Path> resolver) {
        readFileResolver = Objects.requireNonNull(resolver, "resolver");
    }

    static Path resolveReadFile(final UserFileHandle handle) {
        return readFileResolver.apply(Objects.requireNonNull(handle, "handle"));
    }
}
