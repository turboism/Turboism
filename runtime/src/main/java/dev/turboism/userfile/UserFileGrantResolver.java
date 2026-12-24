package dev.turboism.userfile;

import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Runtime-internal authorization helper that resolves an opaque {@link UserFileHandle} issued by
 * {@link RuntimeUserFileAccessService} into a validated {@link Path} for host-side read operations.
 *
 * <p>Forged or non-runtime {@link UserFileHandle} implementations, non-{@link UserFileMode#READ}
 * handles, revoked/closed handles, symlinks, and non-regular files are rejected fail-closed.</p>
 */
public final class UserFileGrantResolver {

    private UserFileGrantResolver() {}

    /**
     * Resolves an active {@link UserFileMode#READ} grant owned by {@code callerPluginId} to its
     * validated host {@link Path}, or returns {@code null} when rejected.
     *
     * @param callerPluginId authenticated plugin ID owning the active Cubism facade
     * @param handle opaque SDK user-file handle
     * @return validated host path, or {@code null} if rejected
     */
    public static Path resolveReadFile(final String callerPluginId, final UserFileHandle handle) {
        Objects.requireNonNull(handle, "handle");
        if (callerPluginId == null || callerPluginId.isBlank()) {
            return null;
        }
        if (!(handle instanceof RuntimeUserFileHandle runtimeHandle)) {
            return null;
        }
        if (!runtimeHandle.ownedByPlugin(callerPluginId)) {
            return null;
        }
        if (runtimeHandle.mode() != UserFileMode.READ) {
            return null;
        }
        if (runtimeHandle.beginAttempt() != UserFileHandleState.ACTIVE) {
            return null;
        }
        final Path target = runtimeHandle.target();
        if (!isValidReadablePath(target)) {
            return null;
        }
        return target;
    }

    private static boolean isValidReadablePath(final Path target) {
        if (target == null) {
            return false;
        }
        try {
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            if (Files.isSymbolicLink(target)) {
                return false;
            }
            return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                    && Files.isReadable(target)
                    && target.toRealPath().equals(target);
        } catch (final java.io.IOException | SecurityException failure) {
            return false;
        }
    }
}
