package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServiceUnavailableException;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Exhaustive gate test covering every {@link PluginService} enum constant and every
 * {@link ServiceGateInstaller} {@link ServiceGate.Access#WRITE} row against
 * {@link GatewayPermissionPolicy} and {@link GeneratedSdkDispatcher}.
 *
 * <p>Prevents newly added top-level SDK services from silently falling through narrowed-session
 * discovery or receiver permission checks, and prevents non-Cubism write methods registered in
 * {@link ServiceGateInstaller} from being misclassified as read-only in generated Python SDK
 * dispatch metadata.</p>
 */
final class PluginServiceGatewayPermissionExhaustiveTest {

    private static final String UNMAPPED_DENY_PREFIX = "Narrowed script session denied access to unmapped SDK service ";

    /**
     * Explicit set of {@link PluginService} entries intentionally visible in narrowed sessions
     * even when no permissions are granted (unprivileged infrastructure or per-method gated host
     * capability surfaces with unprivileged read methods).
     */
    private static final Set<PluginService> UNPRIVILEGED_DISCOVERY_SERVICES = Set.of(
            PluginService.LOCALIZATION,
            PluginService.TASKS,
            PluginService.SCRIPTS,
            PluginService.RUNTIME_SETTINGS,
            PluginService.UI_RESOURCES,
            PluginService.UI_HOST);

    @Test
    void everyPluginServiceHasExplicitNarrowedDiscoveryPolicy() {
        final List<String> missingMappings = new ArrayList<>();
        final List<String> leakedWithoutPermissions = new ArrayList<>();

        for (final PluginService service : PluginService.values()) {
            final Class<?> type = service.type();
            if (!GatewayPermissionPolicy.isServicePermittedInNarrowedSession(type, PermissionIds.KNOWN_IDS)) {
                missingMappings.add(service.name() + " (" + type.getName() + ")");
            }
            final boolean permittedWithNone =
                    GatewayPermissionPolicy.isServicePermittedInNarrowedSession(type, Set.of());
            if (UNPRIVILEGED_DISCOVERY_SERVICES.contains(service)) {
                assertTrue(
                        permittedWithNone,
                        "Unprivileged service " + service.name() + " should remain visible with empty permissions");
            } else if (permittedWithNone) {
                leakedWithoutPermissions.add(service.name() + " (" + type.getName() + ")");
            }
        }

        assertTrue(
                missingMappings.isEmpty(),
                "PluginService entries missing from GatewayPermissionPolicy.isServicePermittedInNarrowedSession:\n"
                        + String.join("\n", missingMappings));
        assertTrue(
                leakedWithoutPermissions.isEmpty(),
                "Privileged PluginService entries permitted with empty permissions:\n"
                        + String.join("\n", leakedWithoutPermissions));
    }

    @Test
    void everyPluginServicePublicMethodIsMappedInNarrowedReceiverPermissions() {
        final List<String> unmappedMethods = new ArrayList<>();

        for (final PluginService service : PluginService.values()) {
            final Class<?> type = service.type();
            final Object receiver = stubProxy(type);
            final Method[] methods = type.getMethods();
            Arrays.sort(methods, Comparator.comparing(Method::getName).thenComparingInt(Method::getParameterCount));

            for (final Method method : methods) {
                if (method.getDeclaringClass() == Object.class
                        || !Modifier.isPublic(method.getModifiers())
                        || Modifier.isStatic(method.getModifiers())
                        || method.isSynthetic()
                        || method.isBridge()) {
                    continue;
                }
                final boolean readOnly = resolveDispatcherReadOnly(type.getName(), method.getName());
                try {
                    GatewayPermissionPolicy.checkReceiverPermissions(
                            receiver,
                            method.getName(),
                            method.getParameterCount(),
                            readOnly,
                            PermissionIds.KNOWN_IDS,
                            true);
                } catch (CubismPermissionException ex) {
                    if (ex.getMessage() != null && ex.getMessage().startsWith(UNMAPPED_DENY_PREFIX)) {
                        unmappedMethods.add(service.name()
                                + " -> "
                                + type.getName()
                                + "#"
                                + method.getName()
                                + "/"
                                + method.getParameterCount()
                                + ": "
                                + ex.getMessage());
                    }
                }
            }
        }

        assertTrue(
                unmappedMethods.isEmpty(),
                "PluginService public methods fell into the unmapped narrowed-session default deny branch:\n"
                        + String.join("\n", unmappedMethods));
    }

    @Test
    void everyServiceGateWriteRowIsClassifiedNonReadOnlyInGeneratedDispatcher() {
        final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
        final List<String> misclassified = new ArrayList<>();
        int verifiedWriteRows = 0;

        for (final ServiceGate row : ServiceGateInstaller.rows()) {
            if (row.access() != ServiceGate.Access.WRITE) {
                continue;
            }
            final String ownerName = row.api().getName();
            final List<Integer> methodIds = findInstanceMethodIds(dispatcher, ownerName, row.method());
            for (final int methodId : methodIds) {
                verifiedWriteRows++;
                if (dispatcher.isReadOnly(methodId)) {
                    misclassified.add(ownerName + "#" + row.method() + " (methodId=" + methodId + ")");
                }
            }
        }

        assertTrue(verifiedWriteRows > 0, "Expected at least one ServiceGate WRITE row in GeneratedSdkDispatcher");
        assertTrue(
                misclassified.isEmpty(),
                "ServiceGateInstaller WRITE rows misclassified as readOnly=true in GeneratedSdkDispatcher:\n"
                        + String.join("\n", misclassified));
    }

    @Test
    void modelSelectionServiceDiscoveryAndPermissionsInNarrowedSession() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ModelSelectionService selectionService = stubProxy(ModelSelectionService.class);
            final PluginContext caller = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(ModelSelectionService.class, selectionService)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)))
                    .build();

            final PluginServiceDirectory noPermDir =
                    GatewayPermissionPolicy.narrowContext(caller, Set.of()).services();
            assertFalse(noPermDir.installed().contains(PluginService.MODEL_SELECTION));
            assertTrue(noPermDir.find(ModelSelectionService.class).isEmpty());
            assertThrows(PluginServiceUnavailableException.class, () -> noPermDir.require(ModelSelectionService.class));

            final PluginServiceDirectory readOnlyDir = GatewayPermissionPolicy.narrowContext(
                            caller, Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ))
                    .services();
            assertTrue(readOnlyDir.installed().contains(PluginService.MODEL_SELECTION));
            assertTrue(readOnlyDir.find(ModelSelectionService.class).isPresent());
            assertNotNull(readOnlyDir.require(ModelSelectionService.class));

            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            selectionService,
                            "selectObject",
                            2,
                            false,
                            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            true));
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            selectionService,
                            "selectParameter",
                            1,
                            false,
                            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            true));

            assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                    selectionService,
                    "selectObject",
                    2,
                    false,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    true));
            assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                    selectionService,
                    "selectParameter",
                    1,
                    false,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    true));
        } finally {
            scope.close();
        }
    }

    @Test
    void pluginCatalogServiceDiscoveryAndPermissionIsolationInNarrowedSession() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final PluginCatalogService catalog = stubProxy(PluginCatalogService.class);
            final UserFileHandle handle = stubProxy(UserFileHandle.class);
            final PluginContext caller = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(PluginCatalogService.class, catalog)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_PLUGIN_CATALOG_READ),
                            perm(PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT)))
                    .build();

            // Without permissions: hidden from directory and denied on direct invocation.
            final PluginServiceDirectory noPermDir =
                    GatewayPermissionPolicy.narrowContext(caller, Set.of()).services();
            assertFalse(noPermDir.installed().contains(PluginService.PLUGIN_CATALOG));
            assertTrue(noPermDir.find(PluginCatalogService.class).isEmpty());
            assertThrows(PluginServiceUnavailableException.class, () -> noPermDir.require(PluginCatalogService.class));
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            catalog, "listPlugins", 0, true, Set.of(), true));
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            catalog, "inspectPackage", 1, true, Set.of(), true));

            // With only catalog.read: catalog queries allowed, inspectPackage denied.
            final PluginServiceDirectory readOnlyDir = GatewayPermissionPolicy.narrowContext(
                            caller, Set.of(PermissionIds.TURBOISM_PLUGIN_CATALOG_READ))
                    .services();
            assertTrue(readOnlyDir.installed().contains(PluginService.PLUGIN_CATALOG));
            final PluginCatalogService readOnlyService = readOnlyDir.require(PluginCatalogService.class);
            assertDoesNotThrow(readOnlyService::listPlugins);
            assertDoesNotThrow(() -> readOnlyService.pluginDetails("demo.plugin"));
            assertDoesNotThrow(readOnlyService::devContract);
            assertThrows(CubismPermissionException.class, () -> readOnlyService.inspectPackage(handle));
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            catalog,
                            "inspectPackage",
                            1,
                            true,
                            Set.of(PermissionIds.TURBOISM_PLUGIN_CATALOG_READ),
                            true));

            // With only package.inspect: inspectPackage allowed, catalog queries denied.
            final PluginServiceDirectory inspectOnlyDir = GatewayPermissionPolicy.narrowContext(
                            caller, Set.of(PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT))
                    .services();
            assertTrue(inspectOnlyDir.installed().contains(PluginService.PLUGIN_CATALOG));
            final PluginCatalogService inspectOnlyService = inspectOnlyDir.require(PluginCatalogService.class);
            assertDoesNotThrow(() -> inspectOnlyService.inspectPackage(handle));
            assertThrows(CubismPermissionException.class, inspectOnlyService::listPlugins);
            assertThrows(CubismPermissionException.class, () -> inspectOnlyService.pluginDetails("demo.plugin"));
            assertThrows(CubismPermissionException.class, inspectOnlyService::devContract);
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            catalog,
                            "listPlugins",
                            0,
                            true,
                            Set.of(PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT),
                            true));
        } finally {
            scope.close();
        }
    }

    @Test
    void pluginDevReloadServiceDiscoveryPermissionsAndReadOnlyClassification() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final PluginDevReloadService devReload = stubProxy(PluginDevReloadService.class);
            final UserFileHandle handle = stubProxy(UserFileHandle.class);
            final PluginContext caller = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(PluginDevReloadService.class, devReload)
                    .permissions(List.of(perm(PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD)))
                    .build();

            // Without permissions: hidden from directory and denied on direct invocation.
            final PluginServiceDirectory noPermDir =
                    GatewayPermissionPolicy.narrowContext(caller, Set.of()).services();
            assertFalse(noPermDir.installed().contains(PluginService.PLUGIN_DEV_RELOAD));
            assertTrue(noPermDir.find(PluginDevReloadService.class).isEmpty());
            assertThrows(
                    PluginServiceUnavailableException.class, () -> noPermDir.require(PluginDevReloadService.class));
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            devReload, "hotReload", 1, false, Set.of(), true));
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            devReload, "setEnabled", 2, false, Set.of(), true));

            // With turboism.plugin.dev.reload: discoverable and permitted.
            final PluginServiceDirectory permittedDir = GatewayPermissionPolicy.narrowContext(
                            caller, Set.of(PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD))
                    .services();
            assertTrue(permittedDir.installed().contains(PluginService.PLUGIN_DEV_RELOAD));
            final PluginDevReloadService narrowedService = permittedDir.require(PluginDevReloadService.class);
            assertDoesNotThrow(() -> narrowedService.hotReload(handle));
            assertDoesNotThrow(() -> narrowedService.setEnabled("demo.plugin", true));
            assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                    devReload, "hotReload", 1, false, Set.of(PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD), true));
            assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                    devReload, "setEnabled", 2, false, Set.of(PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD), true));

            // GeneratedSdkDispatcher must classify hotReload and setEnabled as non-read-only.
            final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
            final List<Integer> hotReloadIds =
                    findInstanceMethodIds(dispatcher, PluginDevReloadService.class.getName(), "hotReload");
            assertFalse(hotReloadIds.isEmpty(), "Expected PluginDevReloadService#hotReload in GeneratedSdkDispatcher");
            for (final int id : hotReloadIds) {
                assertFalse(
                        dispatcher.isReadOnly(id),
                        "PluginDevReloadService#hotReload must be readOnly=false (methodId=" + id + ")");
            }

            final List<Integer> setEnabledIds =
                    findInstanceMethodIds(dispatcher, PluginDevReloadService.class.getName(), "setEnabled");
            assertFalse(
                    setEnabledIds.isEmpty(), "Expected PluginDevReloadService#setEnabled in GeneratedSdkDispatcher");
            for (final int id : setEnabledIds) {
                assertFalse(
                        dispatcher.isReadOnly(id),
                        "PluginDevReloadService#setEnabled must be readOnly=false (methodId=" + id + ")");
            }
        } finally {
            scope.close();
        }
    }

    private static List<Integer> findInstanceMethodIds(
            final GeneratedSdkDispatcher dispatcher, final String ownerBinaryName, final String memberName) {
        final List<Integer> matches = new ArrayList<>();
        for (int id = 0; ; id++) {
            final String member = dispatcher.memberName(id);
            if (member.isEmpty()) {
                break;
            }
            if (!dispatcher.isStaticCall(id)
                    && memberName.equals(member)
                    && ownerBinaryName.equals(dispatcher.ownerBinaryName(id))) {
                matches.add(id);
            }
        }
        return matches;
    }

    private static boolean resolveDispatcherReadOnly(final String ownerBinaryName, final String memberName) {
        final List<Integer> ids = findInstanceMethodIds(GeneratedSdkDispatcher.INSTANCE, ownerBinaryName, memberName);
        if (ids.isEmpty()) {
            return false;
        }
        for (final int id : ids) {
            if (!GeneratedSdkDispatcher.INSTANCE.isReadOnly(id)) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static <T> T stubProxy(final Class<T> iface) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "Stub[" + iface.getSimpleName() + "]";
                    default -> null;
                };
            }
            final Class<?> rt = method.getReturnType();
            if (rt == boolean.class) {
                return true;
            }
            if (rt == int.class) {
                return 0;
            }
            if (rt == long.class) {
                return 0L;
            }
            if (rt == double.class) {
                return 0.0;
            }
            if (rt == float.class) {
                return 0.0f;
            }
            if (rt == Optional.class) {
                return Optional.empty();
            }
            if (rt == List.class) {
                return List.of();
            }
            if (rt == Set.class) {
                return Set.of();
            }
            return null;
        });
    }

    private static PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }
}
