package dev.turboism.script.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared permission primitives, static permission manifest loading, service-gate indexing,
 * and public SDK type discovery for {@link GatewayPermissionPolicy}.
 */
final class GatewayPermissionPrimitives {

    static final String AVAILABLE_PROBE_METHOD = "isAvailable";
    static final String CUBISM_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.";
    static final String CUBISM_EDIT_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.edit.";
    static final String APPEARANCE_MODEL_PACKAGE_PREFIX = "dev.turboism.sdk.ui.appearance.model.";

    static final Set<String> TERMINAL_VERBS = Set.of("close", "cancel", "dispose", "release", "unregister");
    static final Set<String> OBJECT_ZERO_ARG_READ_METHODS = Set.of("hashCode", "toString");
    static final Set<String> CUBISM_ANY_READ_PERMISSIONS = Set.of(
            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
            PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
            PermissionIds.TURBOISM_CUBISM_MESH_READ,
            PermissionIds.TURBOISM_CUBISM_PROJECT_READ);

    static final String STATIC_PERMISSION_MANIFEST_RESOURCE = "python-sdk-static-permission-manifest.json";
    static final Map<Class<?>, Map<String, ServiceGate>> SERVICE_GATE_ROWS_BY_API = indexServiceGateRows();
    static final Map<Class<?>, ServiceGateBinding> SERVICE_GATE_BINDINGS_BY_API = buildServiceGateBindings();
    static final StaticPermissionManifest STATIC_PERMISSION_MANIFEST = loadStaticPermissionManifest();

    private GatewayPermissionPrimitives() {}

    private static Map<Class<?>, Map<String, ServiceGate>> indexServiceGateRows() {
        final Map<Class<?>, Map<String, ServiceGate>> mutable = new LinkedHashMap<>();
        for (final ServiceGate row : ServiceGateInstaller.rows()) {
            mutable.computeIfAbsent(row.api(), ignored -> new LinkedHashMap<>()).put(row.method(), row);
        }
        final Map<Class<?>, Map<String, ServiceGate>> frozen = new LinkedHashMap<>();
        for (final Map.Entry<Class<?>, Map<String, ServiceGate>> entry : mutable.entrySet()) {
            frozen.put(entry.getKey(), Map.copyOf(entry.getValue()));
        }
        return Map.copyOf(frozen);
    }

    private static Map<Class<?>, ServiceGateBinding> buildServiceGateBindings() {
        final Map<Class<?>, ServiceGateBinding> map = new LinkedHashMap<>();
        for (final Map.Entry<Class<?>, Map<String, ServiceGate>> entry : SERVICE_GATE_ROWS_BY_API.entrySet()) {
            final Class<?> api = entry.getKey();
            final Map<String, ServiceGate> rows = entry.getValue();
            final String capabilityPermission = capabilityWritePermissionFor(api);
            final Map<String, PermissionDecision> decisions = new LinkedHashMap<>(rows.size() * 2);
            for (final Map.Entry<String, ServiceGate> rowEntry : rows.entrySet()) {
                final ServiceGate row = rowEntry.getValue();
                final PermissionDecision decision;
                if (row.access() == ServiceGate.Access.TERMINAL) {
                    decision = PermissionDecision.allow(null);
                } else if (row.permissionId() != null) {
                    final HandleCapabilityScope scope = row.access() == ServiceGate.Access.READ
                            ? HandleCapabilityScope.readOnly(row.permissionId())
                            : HandleCapabilityScope.full(row.permissionId());
                    decision = PermissionDecision.requireOne(row.permissionId(), scope);
                } else if (row.access() == ServiceGate.Access.WRITE) {
                    if (capabilityPermission != null) {
                        decision = PermissionDecision.requireOne(
                                capabilityPermission, HandleCapabilityScope.full(capabilityPermission));
                    } else {
                        decision = PermissionDecision.denyWhenNarrowed(
                                "Narrowed script session denied capability-gated write "
                                        + api.getName()
                                        + "#"
                                        + row.method(),
                                HandleCapabilityScope.unprivileged());
                    }
                } else {
                    decision = PermissionDecision.allow(HandleCapabilityScope.unprivilegedReadOnly());
                }
                decisions.put(rowEntry.getKey(), decision);
            }
            map.put(api, new ServiceGateBinding(api, Map.copyOf(decisions), collectZeroArgTerminals(api)));
        }
        return Map.copyOf(map);
    }

    @SuppressWarnings(
            "deprecation") // Retains deprecated PhysicsEditorService permission policy for plugin compatibility
    static String capabilityWritePermissionFor(final Class<?> api) {
        if (api == ViewContextMenuRegistry.class) {
            return PermissionIds.TURBOISM_UI_TOOLBAR_CONTRIBUTE;
        }
        if (api == PhysicsEditorService.class
                || api == HostTableSurfaceService.class
                || api == HostPanelSurfaceService.class
                || api == WarpAltMirrorParticipation.class
                || api.getName().startsWith(CUBISM_SDK_PACKAGE_PREFIX)) {
            return PermissionIds.TURBOISM_CUBISM_MODEL_WRITE;
        }
        return null;
    }

    static Set<String> collectZeroArgTerminals(final Class<?> type) {
        Set<String> found = null;
        for (final Method method : type.getMethods()) {
            if (method.getDeclaringClass() != Object.class
                    && !Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && TERMINAL_VERBS.contains(method.getName())) {
                if (found == null) {
                    found = new LinkedHashSet<>(4);
                }
                found.add(method.getName());
            }
        }
        return found == null ? Set.of() : Set.copyOf(found);
    }

    static boolean isTerminalVerb(final String memberName) {
        return memberName != null && TERMINAL_VERBS.contains(memberName);
    }

    static boolean isZeroArgTerminal(final Set<String> zeroArgTerminals, final String memberName) {
        return memberName != null && !zeroArgTerminals.isEmpty() && zeroArgTerminals.contains(memberName);
    }

    static boolean hasAnyCubismReadPermission(final Set<String> grantedPermissionIds) {
        return grantedPermissionIds.contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ)
                || grantedPermissionIds.contains(PermissionIds.TURBOISM_CUBISM_PARAMETER_READ)
                || grantedPermissionIds.contains(PermissionIds.TURBOISM_CUBISM_MESH_READ)
                || grantedPermissionIds.contains(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
    }

    static boolean hasAnyPermission(final Set<String> granted, final String... candidates) {
        for (final String candidate : candidates) {
            if (granted.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    static boolean isObjectReadMethod(final String memberName, final int argCount) {
        if (memberName == null || memberName.isEmpty()) {
            return false;
        }
        if ("equals".equals(memberName) && argCount == 1) {
            return true;
        }
        return argCount == 0 && OBJECT_ZERO_ARG_READ_METHODS.contains(memberName);
    }

    static boolean isReadQueryMethod(final String memberName) {
        if (memberName == null || memberName.isEmpty()) {
            return false;
        }
        return "exists".equals(memberName)
                || "size".equals(memberName)
                || "count".equals(memberName)
                || "current".equals(memberName)
                || "list".equals(memberName)
                || "all".equals(memberName)
                || "snapshot".equals(memberName)
                || memberName.startsWith("read")
                || memberName.startsWith("get")
                || memberName.startsWith("find")
                || memberName.startsWith("list")
                || memberName.startsWith("has")
                || memberName.startsWith("is")
                || memberName.startsWith("contains")
                || memberName.startsWith("current")
                || memberName.startsWith("snapshot")
                || memberName.startsWith("stat");
    }

    static void requirePermission(final Set<String> grantedPermissionIds, final String permissionId) {
        if (!grantedPermissionIds.contains(permissionId)) {
            throw new CubismPermissionException(
                    "Script or plugin did not declare required permission: " + permissionId);
        }
    }

    static void requireAnyPermission(
            final Set<String> grantedPermissionIds,
            final String primaryPermissionId,
            final String fallbackPermissionId) {
        if (!grantedPermissionIds.contains(primaryPermissionId)
                && !grantedPermissionIds.contains(fallbackPermissionId)) {
            throw new CubismPermissionException(
                    "Script or plugin did not declare required permission: " + primaryPermissionId);
        }
    }

    static Object invokeDelegateMethod(final Object delegate, final Method method, final Object[] args)
            throws IllegalAccessException, InvocationTargetException {
        return HostHandleBinder.invokeMethod(method, delegate, args);
    }

    static List<Class<?>> computePublicSdkTypes(final Class<?> concreteClass) {
        final LinkedHashSet<Class<?>> result = new LinkedHashSet<>();
        Class<?> current = concreteClass;
        while (current != null && current != Object.class) {
            if (Modifier.isPublic(current.getModifiers())
                    && !current.isEnum()
                    && current.getName().startsWith("dev.turboism.sdk.")
                    && !current.getName().startsWith("dev.turboism.sdk.ui.window.")) {
                result.add(current);
            }
            for (final Class<?> iface : current.getInterfaces()) {
                collectSdkInterfaces(iface, result);
            }
            current = current.getSuperclass();
        }
        return List.copyOf(result);
    }

    private static void collectSdkInterfaces(final Class<?> iface, final Set<Class<?>> sink) {
        if (Modifier.isPublic(iface.getModifiers())
                && iface.getName().startsWith("dev.turboism.sdk.")
                && !iface.getName().startsWith("dev.turboism.sdk.ui.window.")) {
            sink.add(iface);
        }
        for (final Class<?> parent : iface.getInterfaces()) {
            collectSdkInterfaces(parent, sink);
        }
    }

    private static StaticPermissionManifest loadStaticPermissionManifest() {
        final ObjectMapper mapper = RuntimeJson.strict();
        try (InputStream resource =
                GatewayPermissionPrimitives.class.getResourceAsStream(STATIC_PERMISSION_MANIFEST_RESOURCE)) {
            if (resource == null) {
                throw new IllegalStateException(
                        "Missing static permission manifest resource: " + STATIC_PERMISSION_MANIFEST_RESOURCE);
            }
            return parseStaticPermissionManifest(mapper.readTree(resource), STATIC_PERMISSION_MANIFEST_RESOURCE);
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Failed to load static permission manifest resource: " + STATIC_PERMISSION_MANIFEST_RESOURCE,
                    failure);
        }
    }

    private static StaticPermissionManifest parseStaticPermissionManifest(final JsonNode root, final String source) {
        if (root == null || !root.isObject() || root.path("schemaVersion").asInt(-1) != 1) {
            throw new IllegalStateException("Invalid static permission manifest schema in " + source);
        }
        final JsonNode entries = root.path("entries");
        if (!entries.isArray()) {
            throw new IllegalStateException("Static permission manifest missing entries array in " + source);
        }
        final Map<String, StaticPermissionEntry> byOwnerMethod = new LinkedHashMap<>();
        final Map<String, StaticPermissionEntry> byOwnerMethodArity = new LinkedHashMap<>();
        for (final JsonNode node : entries) {
            final String ownerInternal = node.path("owner").asText("");
            final String method = node.path("method").asText("");
            if (ownerInternal.isEmpty() || method.isEmpty()) {
                throw new IllegalStateException("Malformed static permission manifest entry in " + source);
            }
            final String ownerBinary = ownerInternal.replace('/', '.');
            final Set<String> reqAll = readStringSet(node.path("requiredAllPermissions"));
            final Set<String> reqAny = readStringSet(node.path("requiredAnyPermissions"));
            final boolean denyInNarrowed = node.path("denyInNarrowed").asBoolean(false);
            final boolean readOnly = node.path("readOnly").asBoolean(true);
            final StaticPermissionEntry parsed = new StaticPermissionEntry(reqAll, reqAny, denyInNarrowed, readOnly);
            if (node.hasNonNull("argCount")) {
                final int argCount = node.path("argCount").asInt(-1);
                byOwnerMethodArity.put(ownerBinary + "#" + method + "/" + argCount, parsed);
            } else {
                byOwnerMethod.put(ownerBinary + "#" + method, parsed);
            }
        }
        return new StaticPermissionManifest(Map.copyOf(byOwnerMethod), Map.copyOf(byOwnerMethodArity));
    }

    private static Set<String> readStringSet(final JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray() || arrayNode.isEmpty()) {
            return Set.of();
        }
        final Set<String> values = new LinkedHashSet<>();
        for (final JsonNode item : arrayNode) {
            final String text = item.asText("");
            if (!text.isEmpty()) {
                values.add(text);
            }
        }
        return Set.copyOf(values);
    }

    enum ExplicitDomain {
        NONE,
        EVENT_BUS,
        ACTION_REGISTRY,
        MENU_REGISTRY,
        USER_FILE_ACCESS,
        PLUGIN_CONFIG_REGISTRY,
        PLUGIN_CONFIG_STORE,
        PLUGIN_STORAGE,
        ASYNC_HOST_READ,
        MAIN_TOOLBAR,
        PALETTE_TOOLBAR,
        MESH_TOOL,
        CONTEXT_MENU,
        HOST_VIEW_PANEL_OR_PARTS_TREE,
        HOST_DIALOG_AUTOMATION,
        EXPORT_SETTINGS_CONTRIBUTION,
        APPEARANCE_SERVICE,
        PALETTE_ENTRY,
        APPEARANCE_MODEL,
        WORKSPACE,
        SCENE_TABLE,
        HOST_TABLE_SURFACE,
        HOST_PANEL_SURFACE,
        ACTION_CATALOG,
        RECENT_FILE,
        SCREENSHOT_OR_PREVIEW,
        RECENT_PREVIEW_CONTRIBUTION,
        RECENT_PREVIEW_CACHE,
        CUBISM_LOG,
        MCP_CONNECTION,
        PERFORMANCE_PROBE,
        PROJECT_WORK_TIME,
        EDITOR_AUTO_BACKUP,
        CUBISM_EDIT,
        FILE_CHOOSER_HISTORY,
        AUTO_MESH_ALGORITHM,
        TEMPORARY_DEFORM_TOOL,
        EDITOR_COMMAND,
        AUTHORING_TRANSACTION,
        UI_HOST_CAPABILITY,
        EXTERNAL_APP_LINK,
        SKINNING,
        DEFORM_PATH,
        DEFORM_BRUSH,
        TEMP_SNAPSHOT,
        OW_PROJECT
    }

    record ServiceGateBinding(Class<?> api, Map<String, PermissionDecision> decisions, Set<String> zeroArgTerminals) {}

    static final class PermissionDecision {
        private enum Kind {
            ALLOW,
            REQUIRE_ONE,
            DENY_WHEN_NARROWED
        }

        private final Kind kind;
        private final String permissionId;
        private final HandleCapabilityScope scope;
        private final String narrowedDenyMessage;

        private PermissionDecision(
                final Kind kind,
                final String permissionId,
                final HandleCapabilityScope scope,
                final String narrowedDenyMessage) {
            this.kind = kind;
            this.permissionId = permissionId;
            this.scope = scope;
            this.narrowedDenyMessage = narrowedDenyMessage;
        }

        static PermissionDecision allow(final HandleCapabilityScope scope) {
            return new PermissionDecision(Kind.ALLOW, null, scope, null);
        }

        static PermissionDecision requireOne(final String permissionId, final HandleCapabilityScope scope) {
            return new PermissionDecision(Kind.REQUIRE_ONE, permissionId, scope, null);
        }

        static PermissionDecision denyWhenNarrowed(
                final String narrowedDenyMessage, final HandleCapabilityScope unnarrowedScope) {
            return new PermissionDecision(Kind.DENY_WHEN_NARROWED, null, unnarrowedScope, narrowedDenyMessage);
        }

        HandleCapabilityScope enforce(final Set<String> grantedPermissionIds, final boolean narrowed) {
            return switch (kind) {
                case ALLOW -> scope;
                case REQUIRE_ONE -> {
                    requirePermission(grantedPermissionIds, permissionId);
                    yield scope;
                }
                case DENY_WHEN_NARROWED -> {
                    if (narrowed) {
                        throw new CubismPermissionException(narrowedDenyMessage);
                    }
                    yield scope;
                }
            };
        }
    }

    record StaticPermissionEntry(
            Set<String> requiredAllPermissions,
            Set<String> requiredAnyPermissions,
            boolean denyInNarrowed,
            boolean readOnly) {
        HandleCapabilityScope toScope() {
            if (requiredAllPermissions.isEmpty() && requiredAnyPermissions.isEmpty()) {
                return null;
            }
            return readOnly
                    ? HandleCapabilityScope.readOnly(requiredAllPermissions, requiredAnyPermissions)
                    : HandleCapabilityScope.full(requiredAllPermissions, requiredAnyPermissions);
        }
    }

    record StaticPermissionManifest(
            Map<String, StaticPermissionEntry> byOwnerMethod, Map<String, StaticPermissionEntry> byOwnerMethodArity) {
        StaticPermissionEntry lookup(final String ownerBinary, final String method, final int argCount) {
            if (ownerBinary == null || ownerBinary.isEmpty() || method == null || method.isEmpty()) {
                return null;
            }
            final StaticPermissionEntry exact = byOwnerMethodArity.get(ownerBinary + "#" + method + "/" + argCount);
            if (exact != null) {
                return exact;
            }
            return byOwnerMethod.get(ownerBinary + "#" + method);
        }
    }
}
