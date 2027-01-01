package dev.turboism.script.gateway;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.permissions.SdkPermissionPolicyContract;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.UserFileAccessService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Shared permission primitives, static permission manifest loading, declarative policy evaluation,
 * service-gate indexing, and public SDK type discovery for {@link GatewayPermissionPolicy}.
 */
final class GatewayPermissionPrimitives {

    static final String AVAILABLE_PROBE_METHOD = "isAvailable";
    static final String CUBISM_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.";

    static final Set<String> TERMINAL_VERBS = Set.of("close", "cancel", "dispose", "release", "unregister");
    static final Set<String> OBJECT_ZERO_ARG_READ_METHODS = Set.of("hashCode", "toString");
    static final Set<String> CUBISM_ANY_READ_PERMISSIONS = Set.of(
            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
            PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
            PermissionIds.TURBOISM_CUBISM_MESH_READ,
            PermissionIds.TURBOISM_CUBISM_PROJECT_READ);

    static final SdkPermissionPolicyContract POLICY_CONTRACT = SdkPermissionPolicyContract.loadDefault();
    static final Map<Class<?>, Map<String, ServiceGate>> SERVICE_GATE_ROWS_BY_API = indexServiceGateRows();
    static final Map<Class<?>, ServiceGateBinding> SERVICE_GATE_BINDINGS_BY_API = buildServiceGateBindings();
    static final StaticPermissionManifest STATIC_PERMISSION_MANIFEST = buildStaticPermissionManifest();
    private static final Map<Class<?>, Supplier<Object>> UNAVAILABLE_SERVICE_SUPPLIERS = Map.of(
            SelectionQueryService.class, SelectionQueryService::unavailable,
            ModelHierarchyQueryService.class, ModelHierarchyQueryService::unavailable,
            CubismReadCapabilityService.class, CubismReadCapabilityService::unavailable,
            ModelObjectService.class, ModelObjectService::unavailable,
            UserFileAccessService.class, UserFileAccessService::unavailable,
            PluginConfigRegistry.class, PluginConfigRegistry::unavailable,
            PluginStorage.class, PluginStorage::unavailable,
            AsyncHostReadService.class, AsyncHostReadService::unavailable);

    static final Map<String, UnavailableAccessorBinding> UNAVAILABLE_CONTEXT_ACCESSORS =
            buildUnavailableContextAccessors();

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

    static String capabilityWritePermissionFor(final Class<?> api) {
        return POLICY_CONTRACT.capabilityWritePermissionFor(api);
    }

    static SdkPermissionPolicyContract.ServicePolicy resolvePreFacadeGatewayPolicy(final Class<?> concreteClass) {
        for (final SdkPermissionPolicyContract.ServicePolicy policy : POLICY_CONTRACT.preFacadeGatewayPolicies()) {
            if (policy.api().isAssignableFrom(concreteClass)) {
                return policy;
            }
        }
        return null;
    }

    static SdkPermissionPolicyContract.ServicePolicy resolvePostFacadeGatewayPolicy(final Class<?> concreteClass) {
        for (final SdkPermissionPolicyContract.ServicePolicy policy : POLICY_CONTRACT.postFacadeGatewayPolicies()) {
            if (policy.api().isAssignableFrom(concreteClass)) {
                return policy;
            }
        }
        return null;
    }

    static SdkPermissionPolicyContract.PackagePrefixDomain resolvePackagePrefixDomain(
            final List<SdkPermissionPolicyContract.PackagePrefixDomain> domains,
            final List<Class<?>> publicSdkTypes,
            final boolean isRecord) {
        for (final SdkPermissionPolicyContract.PackagePrefixDomain domain : domains) {
            if (domain.excludeRecords() && isRecord) {
                continue;
            }
            for (final Class<?> sdkType : publicSdkTypes) {
                if (sdkType.getName().startsWith(domain.packagePrefix())) {
                    return domain;
                }
            }
        }
        return null;
    }

    static HandleCapabilityScope enforcePackagePrefixDomain(
            final SdkPermissionPolicyContract.PackagePrefixDomain domain,
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        if (domain.allowZeroArgTerminals()
                && argCount == 0
                && isZeroArgTerminal(metadata.publicSdkZeroArgTerminals(), memberName)) {
            return null;
        }
        SdkPermissionPolicyContract.MethodRule matched = null;
        if (memberName != null && !domain.prefixRules().isEmpty()) {
            for (final SdkPermissionPolicyContract.PrefixRule prefixRule : domain.prefixRules()) {
                if (memberName.startsWith(prefixRule.prefix())) {
                    matched = prefixRule.rule();
                    break;
                }
            }
        }
        if (matched == null) {
            matched = domain.defaultRule();
        }
        return enforceRulePermissions(
                matched, metadata.primarySdkTypeName(), memberName, grantedPermissionIds, narrowed);
    }

    static HandleCapabilityScope enforceFacadeAccessorRule(
            final SdkPermissionPolicyContract.FacadeAccessorRule rule, final Set<String> grantedPermissionIds) {
        for (final String permissionId : rule.requiredAll()) {
            requirePermission(grantedPermissionIds, permissionId);
        }
        if (!rule.requiredAny().isEmpty()) {
            boolean matchedAny = false;
            for (final String permissionId : rule.requiredAny()) {
                if (grantedPermissionIds.contains(permissionId)) {
                    matchedAny = true;
                    break;
                }
            }
            if (!matchedAny) {
                throw new CubismPermissionException("Script or plugin did not declare required permission: "
                        + rule.requiredAny().iterator().next());
            }
        }
        return rule.access() == ServiceGate.Access.READ
                ? HandleCapabilityScope.readOnly(rule.requiredAll(), rule.requiredAny())
                : HandleCapabilityScope.full(rule.requiredAll(), rule.requiredAny());
    }

    private static HandleCapabilityScope enforceRulePermissions(
            final SdkPermissionPolicyContract.MethodRule rule,
            final String typeName,
            final String memberName,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        if (rule.denyInNarrowed() && narrowed) {
            throw new CubismPermissionException(
                    "Narrowed script session denied unmapped " + typeName + " method: " + memberName);
        }
        if (rule.unprivileged()) {
            return rule.access() == ServiceGate.Access.READ
                    ? HandleCapabilityScope.unprivilegedReadOnly()
                    : HandleCapabilityScope.unprivileged();
        }
        if (rule.unprivilegedWhenUnnarrowed() && !narrowed) {
            return HandleCapabilityScope.unprivileged();
        }
        for (final String permissionId : rule.requiredAll()) {
            requirePermission(grantedPermissionIds, permissionId);
        }
        if (!rule.requiredAny().isEmpty()) {
            boolean matchedAny = false;
            for (final String permissionId : rule.requiredAny()) {
                if (grantedPermissionIds.contains(permissionId)) {
                    matchedAny = true;
                    break;
                }
            }
            if (!matchedAny) {
                throw new CubismPermissionException("Script or plugin did not declare required permission: "
                        + rule.requiredAny().iterator().next());
            }
        }
        return rule.access() == ServiceGate.Access.READ
                ? HandleCapabilityScope.readOnly(rule.requiredAll(), rule.requiredAny())
                : HandleCapabilityScope.full(rule.requiredAll(), rule.requiredAny());
    }

    static HandleCapabilityScope enforceGatewayServicePolicy(
            final SdkPermissionPolicyContract.ServicePolicy servicePolicy,
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        final SdkPermissionPolicyContract.GatewayPolicy gw = servicePolicy.gateway();
        if (gw.requirePropagatedScope()) {
            if (narrowed && capabilityScope == null) {
                throw new CubismPermissionException("Narrowed script session denied unscoped access to "
                        + metadata.primarySdkTypeName()
                        + "#"
                        + memberName);
            }
            if (capabilityScope != null && !capabilityScope.isSatisfiedBy(grantedPermissionIds)) {
                throw new CubismPermissionException("Narrowed script session lacks propagated capability scope for "
                        + metadata.primarySdkTypeName()
                        + "#"
                        + memberName);
            }
        }
        if (gw.allowZeroArgTerminals() && argCount == 0 && isTerminalVerb(memberName)) {
            return null;
        }
        SdkPermissionPolicyContract.MethodRule matched =
                memberName == null ? null : gw.methods().get(memberName);
        if (matched == null && gw.allowObjectReadMethods() && isObjectReadMethod(memberName, argCount)) {
            matched = gw.objectReadRule();
        }
        if (matched == null && memberName != null && !gw.prefixRules().isEmpty()) {
            for (final SdkPermissionPolicyContract.PrefixRule prefixRule : gw.prefixRules()) {
                if (memberName.startsWith(prefixRule.prefix())) {
                    matched = prefixRule.rule();
                    break;
                }
            }
        }
        if (matched == null && gw.readQueryRule() != null && isReadQueryMethod(memberName)) {
            matched = gw.readQueryRule();
        }
        if (matched == null) {
            matched = gw.defaultRule();
        }
        return enforceMethodRule(
                servicePolicy, gw, matched, metadata, capabilityScope, memberName, grantedPermissionIds, narrowed);
    }

    private static HandleCapabilityScope enforceMethodRule(
            final SdkPermissionPolicyContract.ServicePolicy servicePolicy,
            final SdkPermissionPolicyContract.GatewayPolicy gw,
            final SdkPermissionPolicyContract.MethodRule rule,
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        if (gw.requirePropagatedScope()
                && rule.access() == ServiceGate.Access.WRITE
                && capabilityScope != null
                && capabilityScope.readOnly()) {
            throw new CubismPermissionException("Read-only capability scope denied write method "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        if (rule.denyInNarrowed() && narrowed) {
            throw new CubismPermissionException("Narrowed script session denied unmapped "
                    + servicePolicy.api().getSimpleName()
                    + " method: "
                    + memberName);
        }
        if (rule.unprivileged()) {
            return rule.access() == ServiceGate.Access.READ
                    ? HandleCapabilityScope.unprivilegedReadOnly()
                    : HandleCapabilityScope.unprivileged();
        }
        if (rule.unprivilegedWhenUnnarrowed() && !narrowed) {
            return HandleCapabilityScope.unprivileged();
        }
        for (final String permissionId : rule.requiredAll()) {
            requirePermission(grantedPermissionIds, permissionId);
        }
        if (!rule.requiredAny().isEmpty()) {
            boolean matchedAny = false;
            for (final String permissionId : rule.requiredAny()) {
                if (grantedPermissionIds.contains(permissionId)) {
                    matchedAny = true;
                    break;
                }
            }
            if (!matchedAny) {
                throw new CubismPermissionException("Script or plugin did not declare required permission: "
                        + rule.requiredAny().iterator().next());
            }
        }
        return rule.access() == ServiceGate.Access.READ
                ? HandleCapabilityScope.readOnly(rule.requiredAll(), rule.requiredAny())
                : HandleCapabilityScope.full(rule.requiredAll(), rule.requiredAny());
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

    private static StaticPermissionManifest buildStaticPermissionManifest() {
        final Map<String, StaticPermissionEntry> byOwnerMethod = new LinkedHashMap<>();
        final Map<String, StaticPermissionEntry> byOwnerMethodArity = new LinkedHashMap<>();
        for (final SdkPermissionPolicyContract.StaticMethodRule rule : POLICY_CONTRACT.staticMethods()) {
            final String ownerBinary = rule.owner().getName();
            final StaticPermissionEntry parsed = new StaticPermissionEntry(
                    rule.requiredAllPermissions(),
                    rule.requiredAnyPermissions(),
                    rule.denyInNarrowed(),
                    rule.readOnly());
            if (rule.argCount() != null) {
                byOwnerMethodArity.put(ownerBinary + "#" + rule.method() + "/" + rule.argCount(), parsed);
            } else {
                byOwnerMethod.put(ownerBinary + "#" + rule.method(), parsed);
            }
        }
        return new StaticPermissionManifest(Map.copyOf(byOwnerMethod), Map.copyOf(byOwnerMethodArity));
    }

    private static Map<String, UnavailableAccessorBinding> buildUnavailableContextAccessors() {
        final Map<String, UnavailableAccessorBinding> map = new LinkedHashMap<>();
        for (final SdkPermissionPolicyContract.UnavailableContextAccessor entry :
                POLICY_CONTRACT.gatewayDomains().unavailableContextAccessors().values()) {
            final Class<?> serviceApi = entry.serviceApi();
            final Supplier<Object> unavailableSupplier = UNAVAILABLE_SERVICE_SUPPLIERS.get(serviceApi);
            if (unavailableSupplier == null) {
                throw new IllegalStateException("Configured unavailableContextAccessor "
                        + entry.method()
                        + " -> "
                        + serviceApi.getName()
                        + " is not registered in UNAVAILABLE_SERVICE_SUPPLIERS");
            }
            map.put(entry.method(), new UnavailableAccessorBinding(serviceApi, unavailableSupplier));
        }
        return Map.copyOf(map);
    }

    /**
     * Retained as an empty marker enum for the permission convergence ratchet; all package-prefix
     * gateway domains are now declared in {@link SdkPermissionPolicyContract#gatewayDomains()}.
     */
    enum ExplicitDomain {
        NONE
    }

    record UnavailableAccessorBinding(Class<?> serviceApi, Supplier<Object> unavailableSupplier) {}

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
