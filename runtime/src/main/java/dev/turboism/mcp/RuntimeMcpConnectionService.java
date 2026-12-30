package dev.turboism.mcp;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.mcp.McpConnectionService;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Permission-scoped plugin view over the process MCP connection registry. */
public final class RuntimeMcpConnectionService implements McpConnectionService {

    private final String pluginId;
    private final PermissionChecker permissions;
    private final McpConnectionRegistry registry;
    private final DisposableScope disposableScope;
    private final PluginEventOwnerKey eventOwner;

    /**
     * Creates a new {@code RuntimeMcpConnectionService} instance without a plugin disposal scope or
     * dedicated event owner.
     *
     * @param pluginId the plugin id
     * @param permissions the permissions
     * @param registry the registry
     */
    public RuntimeMcpConnectionService(
            final String pluginId, final PermissionChecker permissions, final McpConnectionRegistry registry) {
        this(pluginId, permissions, registry, null, null);
    }

    /**
     * Creates a new {@code RuntimeMcpConnectionService} instance bound to a plugin disposal scope
     * and event owner.
     *
     * @param pluginId the plugin id
     * @param permissions the permissions
     * @param registry the registry
     * @param disposableScope optional plugin disposal scope used to revoke publications and
     *     subscriptions on unload
     * @param eventOwner optional plugin event owner key for broker-isolated subscriptions
     */
    public RuntimeMcpConnectionService(
            final String pluginId,
            final PermissionChecker permissions,
            final McpConnectionRegistry registry,
            final DisposableScope disposableScope,
            final PluginEventOwnerKey eventOwner) {
        this.pluginId = requireText(pluginId, "pluginId");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.disposableScope = disposableScope;
        this.eventOwner = eventOwner;
    }

    @Override
    public Optional<McpHttpConnection> current() {
        permissions.check(PermissionIds.TURBOISM_MCP_CONNECTION_READ, "mcp.connection.read");
        return registry.current();
    }

    @Override
    public Registration publish(final McpHttpConnection connection) {
        permissions.check(PermissionIds.TURBOISM_MCP_CONNECTION_PUBLISH, "mcp.connection.publish");
        final McpHttpConnection validated = Objects.requireNonNull(connection, "connection");
        if (disposableScope != null && disposableScope.isSealed()) {
            throw new IllegalStateException("Plugin disposable scope is sealed");
        }
        final Registration underlying = registry.publish(pluginId, validated);
        if (disposableScope == null) {
            return underlying;
        }
        final AtomicBoolean closed = new AtomicBoolean();
        final Registration idempotent = () -> {
            if (closed.compareAndSet(false, true)) {
                underlying.close();
            }
        };
        final Registration adopted;
        try {
            adopted = disposableScope.register(idempotent);
        } catch (RuntimeException fenced) {
            idempotent.close();
            throw fenced;
        }
        return () -> {
            idempotent.close();
            adopted.close();
        };
    }

    @Override
    public Registration subscribe(final Consumer<Optional<McpHttpConnection>> listener) {
        permissions.check(PermissionIds.TURBOISM_MCP_CONNECTION_READ, "mcp.connection.read");
        final Consumer<Optional<McpHttpConnection>> target = Objects.requireNonNull(listener, "listener");
        if (disposableScope != null && disposableScope.isSealed()) {
            return () -> {};
        }
        final Registration underlying;
        if (eventOwner != null) {
            try {
                underlying = registry.subscribe(eventOwner, target);
            } catch (IllegalStateException retired) {
                if (disposableScope != null && disposableScope.isSealed()) {
                    return () -> {};
                }
                throw retired;
            }
        } else {
            underlying = registry.subscribe(target);
        }
        if (disposableScope == null) {
            return underlying;
        }
        final AtomicBoolean closed = new AtomicBoolean();
        final Registration idempotent = () -> {
            if (closed.compareAndSet(false, true)) {
                underlying.close();
            }
        };
        final Registration adopted;
        try {
            adopted = disposableScope.register(idempotent);
        } catch (RuntimeException fenced) {
            idempotent.close();
            return () -> {};
        }
        return () -> {
            idempotent.close();
            adopted.close();
        };
    }

    private static String requireText(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
