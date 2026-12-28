package dev.turboism.script.gateway;

import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * Package-private collaborator enforcing static/receiver permissions, capability-scope
 * propagation, and special {@code OwProjectService#saveProjectAs(UserFileHandle)} guards
 * for {@link PythonSdkGatewaySession}.
 */
final class GatewayInvocationPermissions {

    private final String ownerId;
    private final ObjectHandleRegistry handles;
    private final Set<String> grantedPermissionIds;
    private final boolean narrowed;
    private final int owProjectSaveAsUserFileHandleMethodId;
    private final ThreadLocal<HandleCapabilityScope> activeCapabilityScope = new ThreadLocal<>();
    private volatile Runnable permissionCheckObserver;
    private volatile Runnable capabilityScopeMutationObserver;

    GatewayInvocationPermissions(
            final String ownerId,
            final ObjectHandleRegistry handles,
            final Set<String> grantedPermissionIds,
            final boolean narrowed,
            final int owProjectSaveAsUserFileHandleMethodId) {
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.grantedPermissionIds = Objects.requireNonNull(grantedPermissionIds, "grantedPermissionIds");
        this.narrowed = narrowed;
        this.owProjectSaveAsUserFileHandleMethodId = owProjectSaveAsUserFileHandleMethodId;
    }

    void setPermissionCheckObserverForTest(final Runnable observer) {
        this.permissionCheckObserver = observer;
    }

    void setCapabilityScopeMutationObserverForTest(final Runnable observer) {
        this.capabilityScopeMutationObserver = observer;
    }

    HandleCapabilityScope currentCapabilityScope() {
        return activeCapabilityScope.get();
    }

    Runnable capabilityScopeMutationObserver() {
        return capabilityScopeMutationObserver;
    }

    void setActiveCapabilityScope(final HandleCapabilityScope scope, final Runnable observer) {
        if (scope == null) {
            activeCapabilityScope.remove();
        } else {
            activeCapabilityScope.set(scope);
        }
        if (observer != null) {
            observer.run();
        }
    }

    void clearCapabilityScope() {
        activeCapabilityScope.remove();
    }

    void restoreCapabilityScope(final HandleCapabilityScope previousScope) {
        if (previousScope != null) {
            activeCapabilityScope.set(previousScope);
        } else {
            activeCapabilityScope.remove();
        }
    }

    <T> T withCapabilityScope(final HandleCapabilityScope scope, final Callable<T> action) throws Exception {
        final HandleCapabilityScope previous = activeCapabilityScope.get();
        if (Objects.equals(previous, scope)) {
            return action.call();
        }
        final Runnable observer = capabilityScopeMutationObserver;
        if (scope == null) {
            activeCapabilityScope.remove();
        } else {
            activeCapabilityScope.set(scope);
        }
        if (observer != null) {
            observer.run();
        }
        try {
            return action.call();
        } finally {
            if (previous == null) {
                activeCapabilityScope.remove();
            } else {
                activeCapabilityScope.set(previous);
            }
            if (observer != null) {
                observer.run();
            }
        }
    }

    void requirePermission(final String permissionId) {
        GatewayPermissionPolicy.requirePermission(grantedPermissionIds, permissionId);
    }

    HandleCapabilityScope checkStaticCallPermissions(
            final String ownerBinaryName, final String memberName, final Object[] wireArgs, final boolean staticCall) {
        final Runnable observer = permissionCheckObserver;
        if (observer != null) {
            observer.run();
        }
        final List<GatewayPermissionPolicy.StaticHandleArgument> handleArgs = collectStaticHandleArguments(wireArgs);
        return GatewayPermissionPolicy.checkStaticCallPermissions(
                ownerBinaryName,
                memberName,
                wireArgs == null ? 0 : wireArgs.length,
                staticCall,
                handleArgs,
                grantedPermissionIds,
                narrowed);
    }

    HandleCapabilityScope checkReceiverPermissions(
            final Object receiver,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final int argCount,
            final boolean readOnly) {
        final Runnable observer = permissionCheckObserver;
        if (observer != null) {
            observer.run();
        }
        return GatewayPermissionPolicy.checkReceiverPermissions(
                receiver, capabilityScope, memberName, argCount, readOnly, grantedPermissionIds, narrowed);
    }

    void enforceOwProjectSaveAsFileWriteIfNeeded(
            final Object receiver, final String memberName, final int methodId, final Object[] args) {
        if (!(receiver instanceof OwProjectService)
                || !"saveProjectAs".equals(memberName)
                || args == null
                || args.length != 1) {
            return;
        }
        if ((methodId >= 0 && methodId == owProjectSaveAsUserFileHandleMethodId) || isUserFileHandleWireArg(args[0])) {
            GatewayPermissionPolicy.checkOwProjectSaveAsUserFileHandle(grantedPermissionIds);
        }
    }

    private boolean isUserFileHandleWireArg(final Object wireArg) {
        if (wireArg instanceof UserFileHandle) {
            return true;
        }
        if (wireArg instanceof Map<?, ?> map && map.get("$h") instanceof Number handleNum) {
            return handles.resolve(ownerId, handleNum.longValue()) instanceof UserFileHandle;
        }
        return false;
    }

    private List<GatewayPermissionPolicy.StaticHandleArgument> collectStaticHandleArguments(final Object[] wireArgs) {
        if (wireArgs == null || wireArgs.length == 0) {
            return List.of();
        }
        List<GatewayPermissionPolicy.StaticHandleArgument> collected = null;
        for (final Object wireArg : wireArgs) {
            collected = collectStaticHandleArgumentsFromValue(wireArg, 0, collected);
        }
        return collected == null ? List.of() : collected;
    }

    private List<GatewayPermissionPolicy.StaticHandleArgument> collectStaticHandleArgumentsFromValue(
            final Object value, final int depth, List<GatewayPermissionPolicy.StaticHandleArgument> collected) {
        if (value == null || depth > 16) {
            return collected;
        }
        if (value instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                final long handleId = hid.longValue();
                final ObjectHandleRegistry.ResolvedHandle resolved = handles.resolveWithScope(ownerId, handleId);
                if (collected == null) {
                    collected = new ArrayList<>(4);
                }
                collected.add(new GatewayPermissionPolicy.StaticHandleArgument(
                        resolved.target(), resolved.capabilityScope()));
                return collected;
            }
            if (map.containsKey("$e") || map.containsKey("$cls") || map.containsKey("$cb") || map.containsKey("$cbm")) {
                return collected;
            }
            for (final Object entryValue : map.values()) {
                collected = collectStaticHandleArgumentsFromValue(entryValue, depth + 1, collected);
            }
            return collected;
        }
        if (value instanceof Collection<?> collection) {
            for (final Object element : collection) {
                collected = collectStaticHandleArgumentsFromValue(element, depth + 1, collected);
            }
            return collected;
        }
        if (value instanceof Object[] array) {
            for (final Object element : array) {
                collected = collectStaticHandleArgumentsFromValue(element, depth + 1, collected);
            }
            return collected;
        }
        if (value instanceof String
                || value instanceof Number
                || value instanceof Boolean
                || value instanceof Character
                || value instanceof byte[]
                || value instanceof Class<?>
                || value instanceof Enum<?>
                || value.getClass().isRecord()) {
            return collected;
        }
        if (collected == null) {
            collected = new ArrayList<>(4);
        }
        collected.add(new GatewayPermissionPolicy.StaticHandleArgument(value, null));
        return collected;
    }
}
