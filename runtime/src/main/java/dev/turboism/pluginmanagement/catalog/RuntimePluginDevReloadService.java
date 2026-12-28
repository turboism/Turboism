package dev.turboism.pluginmanagement.catalog;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.userfile.UserFileGrantResolver;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Permission-gated runtime implementation of {@link PluginDevReloadService}.
 *
 * <p>Enforces {@code turboism.plugin.dev.reload}, resolves user-granted package handles via
 * {@link UserFileGrantResolver}, and fail-closed protects {@code turboism.core}, the MCP bridge
 * plugin ({@code dev.turboism.plugin.mcp}), and the calling plugin itself.</p>
 */
public final class RuntimePluginDevReloadService implements PluginDevReloadService {

    /** Protected MCP bridge plugin ID that cannot be hot-reloaded or disabled remotely. */
    public static final String MCP_PLUGIN_ID = "dev.turboism.plugin.mcp";

    private final String callerPluginId;
    private final PermissionChecker permissions;
    private final RuntimePluginManagementService management;

    /**
     * Creates a permission-gated dev reload service bound to one caller plugin scope.
     *
     * @param callerPluginId authenticated calling plugin id
     * @param permissions permission checker for the calling plugin
     * @param management runtime plugin management service
     */
    public RuntimePluginDevReloadService(
            final String callerPluginId,
            final PermissionChecker permissions,
            final RuntimePluginManagementService management) {
        if (callerPluginId == null || callerPluginId.isBlank()) {
            throw new IllegalArgumentException("callerPluginId must not be blank");
        }
        this.callerPluginId = callerPluginId;
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.management = Objects.requireNonNull(management, "management");
    }

    @Override
    public HotReloadOutcome hotReload(final UserFileHandle packageHandle) {
        permissions.check(PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD, "plugin.dev.hot_reload");
        Objects.requireNonNull(packageHandle, "packageHandle");
        final Path resolved = UserFileGrantResolver.resolveReadFile(callerPluginId, packageHandle);
        if (resolved == null) {
            return HotReloadOutcome.rejected(
                    "USER_FILE_GRANT_REJECTED", "User file grant is missing, expired, or invalid.");
        }
        return management.hotReloadLocalPackage(resolved, callerPluginId);
    }

    @Override
    public HotReloadOutcome setEnabled(final String pluginId, final boolean enabled) {
        permissions.check(PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD, "plugin.dev.set_enabled");
        if (pluginId == null || pluginId.isBlank()) {
            return HotReloadOutcome.rejected("PLUGIN_ID_INVALID", "Plugin id must not be blank.");
        }
        final String normalized = pluginId.strip();
        if (CorePluginManagement.CORE_PLUGIN_ID.equals(normalized)) {
            return HotReloadOutcome.rejected(
                    "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be modified.");
        }
        if (isProtectedPlugin(normalized, callerPluginId)) {
            return HotReloadOutcome.rejected(
                    "PLUGIN_SELF_PROTECTED", "Protected bridge or calling plugin cannot be modified remotely.");
        }
        return management.setEnabledForDev(normalized, enabled, callerPluginId);
    }

    /**
     * Returns whether the given target plugin is protected from remote dev reload or enablement changes.
     *
     * @param targetPluginId candidate target plugin id
     * @param callerPluginId authenticated calling plugin id
     * @return {@code true} if the target is protected
     */
    public static boolean isProtectedPlugin(final String targetPluginId, final String callerPluginId) {
        if (targetPluginId == null) {
            return false;
        }
        return MCP_PLUGIN_ID.equals(targetPluginId)
                || (callerPluginId != null && callerPluginId.equals(targetPluginId));
    }
}
