package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.BoundaryNarrowingPolicy;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.io.BoundedLineReader;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.script.ScriptService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.resource.UiResourceService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Unprivileged infrastructure inventory, event payload mutation enforcement, appearance-model
 * package-prefix fallback, and standalone context narrowing delegates for
 * {@link GatewayPermissionPolicy}.
 */
final class GatewayHostUiDomainPolicy {

    static final Set<Class<?>> UNPRIVILEGED_INFRASTRUCTURE_TYPES = Set.of(
            PluginContext.class,
            PluginServiceDirectory.class,
            PluginDescriptor.class,
            PluginLogger.class,
            PluginPaths.class,
            PluginPermission.class,
            UiScheduler.class,
            DiagnosticReport.class,
            DisposableScope.class,
            Registration.class,
            PluginLocalization.class,
            PluginTaskScheduler.class,
            ScriptService.class,
            ScriptRunHandle.class,
            RuntimeSettingsService.class,
            UiResourceService.class,
            BoundedLineReader.class,
            CancellationToken.class,
            McpHttpConnection.class,
            McpStdioLaunch.class);

    static final HandleCapabilityScope SCOPE_EVENT_SUBSCRIBE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_EVENT_SUBSCRIBE);

    static final Map<Class<?>, Map<String, ServiceGate>> NARROWED_SERVICE_GATE_TABLES =
            buildNarrowedServiceGateTables();

    private GatewayHostUiDomainPolicy() {}

    static HandleCapabilityScope enforceHostUiExplicitDomain(
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final String memberName,
            final Set<String> grantedPermissionIds) {
        if (metadata.explicitDomain() == GatewayPermissionPrimitives.ExplicitDomain.APPEARANCE_MODEL) {
            if (memberName != null && (memberName.startsWith("set") || memberName.startsWith("replace"))) {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                return GatewayCubismDomainPolicy.SCOPE_CUBISM_MODEL_WRITE;
            }
            return HandleCapabilityScope.unprivilegedReadOnly();
        }
        throw new IllegalStateException("Unexpected Host/UI domain: " + metadata.explicitDomain());
    }

    static HandleCapabilityScope enforceEventPayload(
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final String memberName,
            final Set<String> grantedPermissionIds) {
        if (memberName == null || memberName.isEmpty()) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }
        final boolean isMutator =
                "cancel".equals(memberName) || memberName.startsWith("set") || memberName.startsWith("replace");
        if (!isMutator) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }
        final Set<String> requiredPermissions = metadata.eventRequiredPermissions();
        if (!requiredPermissions.isEmpty()) {
            for (final String requiredPermission : requiredPermissions) {
                if (PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT.equals(requiredPermission)) {
                    GatewayPermissionPrimitives.requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                } else {
                    GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, requiredPermission);
                }
            }
        } else if (CancellableEvent.class.isAssignableFrom(metadata.concreteClass())) {
            throw new CubismPermissionException("Unmapped CancellableEvent mutation denied: "
                    + metadata.concreteClass().getName()
                    + "#"
                    + memberName);
        } else if (metadata.cubismEventPayload()) {
            GatewayPermissionPrimitives.requireAnyPermission(
                    grantedPermissionIds,
                    PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                    PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        return null;
    }

    static Object unavailableHostUiContextAccessor(final String methodName, final Set<String> scriptPermissions) {
        return switch (methodName) {
            case "userFiles" ->
                GatewayPermissionPolicy.isServicePermittedInNarrowedSession(
                                UserFileAccessService.class, scriptPermissions)
                        ? null
                        : UserFileAccessService.unavailable();
            case "config" ->
                GatewayPermissionPolicy.isServicePermittedInNarrowedSession(
                                PluginConfigRegistry.class, scriptPermissions)
                        ? null
                        : PluginConfigRegistry.unavailable();
            case "storage" ->
                GatewayPermissionPolicy.isServicePermittedInNarrowedSession(PluginStorage.class, scriptPermissions)
                        ? null
                        : PluginStorage.unavailable();
            case "hostReads" ->
                GatewayPermissionPolicy.isServicePermittedInNarrowedSession(
                                AsyncHostReadService.class, scriptPermissions)
                        ? null
                        : AsyncHostReadService.unavailable();
            default -> null;
        };
    }

    static PluginContext narrowStandaloneContext(
            final PluginContext delegate, final BoundaryNarrowingPolicy narrowingPolicy) {
        final PluginServiceDirectory narrowedDirectory = narrowServiceDirectory(delegate.services(), narrowingPolicy);
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "toString" ->
                                "NarrowedPluginContext[" + delegate.getClass().getName() + "]";
                            default -> throw new IllegalStateException("Unexpected Object method: " + method);
                        };
                    }
                    final int argCount = args == null ? 0 : args.length;
                    if (argCount == 0) {
                        if ("permissions".equals(method.getName())) {
                            return narrowingPolicy.filteredPermissions();
                        }
                        if ("services".equals(method.getName())) {
                            return narrowedDirectory;
                        }
                        if ("eventBus".equals(method.getName())) {
                            return narrowingPolicy.narrowEventBus(delegate.eventBus());
                        }
                        if ("cubism".equals(method.getName())) {
                            return narrowingPolicy.narrowCubismFacade(delegate.cubism());
                        }
                        final Object unavailable = narrowingPolicy.unavailableContextAccessor(method.getName());
                        if (unavailable != null) {
                            return unavailable;
                        }
                    }
                    try {
                        return GatewayPermissionPrimitives.invokeDelegateMethod(delegate, method, args);
                    } catch (InvocationTargetException targetFailure) {
                        final Throwable cause = targetFailure.getCause();
                        FatalErrors.rethrowIfFatal(cause);
                        throw cause;
                    }
                });
    }

    private static PluginServiceDirectory narrowServiceDirectory(
            final PluginServiceDirectory delegate, final BoundaryNarrowingPolicy narrowingPolicy) {
        return new PluginServiceDirectory() {
            @Override
            public Set<PluginService> installed() {
                final EnumSet<PluginService> filtered = EnumSet.noneOf(PluginService.class);
                for (final PluginService service : delegate.installed()) {
                    if (narrowingPolicy.isServicePermitted(service.type())) {
                        filtered.add(service);
                    }
                }
                return Collections.unmodifiableSet(filtered);
            }

            @Override
            public <T> Optional<T> find(final Class<T> serviceType) {
                Objects.requireNonNull(serviceType, "serviceType");
                if (!narrowingPolicy.isServicePermitted(serviceType)) {
                    return Optional.empty();
                }
                final Optional<T> found = delegate.find(serviceType);
                if (found.isEmpty()) {
                    return Optional.empty();
                }
                final Map<String, ServiceGate> narrowedTable = narrowingPolicy.serviceGateTable(serviceType);
                if (narrowedTable != null) {
                    final T rawOrInstalled = found.orElseThrow();
                    final ServiceGateInstaller.InstalledGate installed =
                            ServiceGateInstaller.unwrapInstalled(rawOrInstalled);
                    final T realDelegate = installed != null ? serviceType.cast(installed.delegate()) : rawOrInstalled;
                    final List<ServiceGate> effectiveRows = List.copyOf(narrowedTable.values());
                    return Optional.of(ServiceGateInstaller.install(
                            serviceType,
                            realDelegate,
                            narrowingPolicy.narrowedChecker(),
                            installed != null ? installed.scope() : null,
                            installed != null ? installed.scopeActive() : null,
                            effectiveRows));
                }
                return found;
            }
        };
    }

    private static Map<Class<?>, Map<String, ServiceGate>> buildNarrowedServiceGateTables() {
        final Map<Class<?>, Map<String, ServiceGate>> tables = new LinkedHashMap<>();
        for (final Class<?> api : GatewayPermissionPrimitives.SERVICE_GATE_ROWS_BY_API.keySet()) {
            final List<ServiceGate> baseRows = ServiceGateInstaller.rowsFor(api);
            final List<ServiceGate> effectiveRows = new ArrayList<>(baseRows.size());
            for (final ServiceGate row : baseRows) {
                if (row.permissionId() == null && row.access() == ServiceGate.Access.WRITE) {
                    final String capabilityPermission = GatewayPermissionPrimitives.capabilityWritePermissionFor(api);
                    if (capabilityPermission != null) {
                        effectiveRows.add(new ServiceGate(
                                row.api(), row.method(), capabilityPermission, row.operationId(), row.access()));
                        continue;
                    }
                }
                effectiveRows.add(row);
            }
            tables.put(api, ServiceGateInstaller.admitTable(api, List.copyOf(effectiveRows)));
        }
        return Map.copyOf(tables);
    }
}
