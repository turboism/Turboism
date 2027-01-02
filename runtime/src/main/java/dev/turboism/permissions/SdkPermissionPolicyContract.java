package dev.turboism.permissions;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable declarative SDK permission policy contract loaded from the shared JSON resource
 * {@value #RESOURCE_PATH}.
 *
 * <p>Serves as the single source of truth for {@link ServiceGateInstaller} rows, gateway service
 * discovery and per-method permission rules, capability write fallback permissions, and
 * {@code EventSubscriptionPermissionCatalog} mappings. Any missing resource, malformed JSON,
 * unknown class, duplicate service entry, or unknown permission ID fails fast during
 * initialization.</p>
 */
public final class SdkPermissionPolicyContract {

    /** Classpath resource location for the bundled permission policy contract. */
    public static final String RESOURCE_PATH = "/dev/turboism/permissions/sdk-permission-policy.json";

    /** Expected contract format identifier. */
    public static final String EXPECTED_FORMAT = "turboism.sdk-permission-policy/v1";

    /** Expected schema version. */
    public static final int EXPECTED_SCHEMA_VERSION = 1;

    private static final SdkPermissionPolicyContract DEFAULT = loadFromResource();

    private final List<ServiceGate> serviceGateRows;
    private final Map<Class<?>, ServicePolicy> servicesByApi;
    private final List<ServicePolicy> preFacadeGatewayPolicies;
    private final List<ServicePolicy> postFacadeGatewayPolicies;
    private final EventPolicy eventPolicy;
    private final GatewayDomainPolicy gatewayDomains;
    private final Map<Class<?>, CubismEntityPolicy> cubismEntitiesByApi;
    private final List<StaticMethodRule> staticMethods;
    private final List<ThreadAffinityRule> threadAffinityRules;
    private final Set<Class<?>> unprivilegedValueTypes;
    private final Set<Class<?>> unprivilegedInfrastructureTypes;
    private final Set<Class<?>> unprivilegedStaticParamTypes;

    private SdkPermissionPolicyContract(
            final List<ServiceGate> serviceGateRows,
            final Map<Class<?>, ServicePolicy> servicesByApi,
            final List<ServicePolicy> preFacadeGatewayPolicies,
            final List<ServicePolicy> postFacadeGatewayPolicies,
            final EventPolicy eventPolicy,
            final GatewayDomainPolicy gatewayDomains,
            final Map<Class<?>, CubismEntityPolicy> cubismEntitiesByApi,
            final List<StaticMethodRule> staticMethods,
            final List<ThreadAffinityRule> threadAffinityRules,
            final Set<Class<?>> unprivilegedValueTypes,
            final Set<Class<?>> unprivilegedInfrastructureTypes) {
        this.serviceGateRows = List.copyOf(serviceGateRows);
        this.servicesByApi = Map.copyOf(servicesByApi);
        this.preFacadeGatewayPolicies = List.copyOf(preFacadeGatewayPolicies);
        this.postFacadeGatewayPolicies = List.copyOf(postFacadeGatewayPolicies);
        this.eventPolicy = Objects.requireNonNull(eventPolicy, "eventPolicy");
        this.gatewayDomains = Objects.requireNonNull(gatewayDomains, "gatewayDomains");
        this.cubismEntitiesByApi = Map.copyOf(cubismEntitiesByApi);
        this.staticMethods = List.copyOf(staticMethods);
        this.threadAffinityRules = List.copyOf(threadAffinityRules);
        this.unprivilegedValueTypes = Set.copyOf(unprivilegedValueTypes);
        this.unprivilegedInfrastructureTypes = Set.copyOf(unprivilegedInfrastructureTypes);
        final Set<Class<?>> staticParamTypes = new LinkedHashSet<>(this.unprivilegedValueTypes);
        for (final Class<?> infraType : this.unprivilegedInfrastructureTypes) {
            if (infraType == PluginContext.class || infraType == PluginServiceDirectory.class) {
                continue;
            }
            final ServicePolicy policy = this.servicesByApi.get(infraType);
            if (policy != null && policy.topLevelService()) {
                continue;
            }
            staticParamTypes.add(infraType);
        }
        this.unprivilegedStaticParamTypes = Set.copyOf(staticParamTypes);
    }

    /**
     * Returns the default permission policy contract loaded from {@value #RESOURCE_PATH}.
     *
     * @return the immutable default contract
     */
    public static SdkPermissionPolicyContract loadDefault() {
        return DEFAULT;
    }

    /**
     * Parses and validates a permission policy contract JSON stream using the given class loader.
     *
     * @param stream the JSON input stream
     * @param classLoader the class loader used to resolve SDK interface and event types
     * @return the immutable parsed contract
     */
    public static SdkPermissionPolicyContract parse(final InputStream stream, final ClassLoader classLoader) {
        if (stream == null) {
            throw new IllegalStateException("SDK permission policy contract stream must not be null");
        }
        final JsonNode root;
        try {
            root = RuntimeJson.strict().readTree(stream);
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to parse SDK permission policy contract JSON", failure);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("SDK permission policy contract root must be a JSON object");
        }
        final String format = requireNonBlankText(root, "format", "root");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalStateException("Unsupported SDK permission policy contract format: " + format
                    + " (expected " + EXPECTED_FORMAT + ")");
        }
        final JsonNode schemaVersionNode = root.get("schemaVersion");
        if (schemaVersionNode == null
                || !schemaVersionNode.isInt()
                || schemaVersionNode.intValue() != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalStateException(
                    "Unsupported SDK permission policy contract schemaVersion: " + schemaVersionNode);
        }

        final JsonNode servicesNode = root.get("services");
        if (servicesNode == null || !servicesNode.isArray() || servicesNode.isEmpty()) {
            throw new IllegalStateException("SDK permission policy contract 'services' must be a non-empty JSON array");
        }

        final List<ServiceGate> gateRows = new ArrayList<>();
        final Map<Class<?>, ServicePolicy> byApi = new LinkedHashMap<>();
        final List<ServicePolicy> preFacade = new ArrayList<>();
        final List<ServicePolicy> postFacade = new ArrayList<>();

        int index = 0;
        for (final JsonNode item : servicesNode) {
            final String context = "services[" + index + "]";
            final ServicePolicy policy = parseServicePolicy(item, context, classLoader);
            if (byApi.put(policy.api(), policy) != null) {
                throw new IllegalStateException("Duplicate SDK permission policy entry for "
                        + policy.api().getName());
            }
            if (policy.serviceGate()) {
                gateRows.addAll(policy.serviceGateRows());
            }
            if (policy.gateway() != null) {
                if (policy.gateway().phase() == GatewayPhase.PRE_FACADE) {
                    preFacade.add(policy);
                } else {
                    postFacade.add(policy);
                }
            }
            index++;
        }

        final EventPolicy events = parseEventPolicy(root.get("events"), classLoader);
        final Set<Class<?>> unprivilegedValueTypes = SdkPermissionPolicyContractParsers.parseTypeSet(
                root.get("unprivilegedValueTypes"), "unprivilegedValueTypes", classLoader);
        final Set<Class<?>> unprivilegedInfrastructureTypes = SdkPermissionPolicyContractParsers.parseTypeSet(
                root.get("unprivilegedInfrastructureTypes"), "unprivilegedInfrastructureTypes", classLoader);
        SdkPermissionPolicyContractParsers.validateUnprivilegedTypeSets(
                unprivilegedValueTypes, unprivilegedInfrastructureTypes, byApi);
        final GatewayDomainPolicy gatewayDomains = SdkPermissionPolicyContractParsers.parseGatewayDomains(
                root.get("gatewayDomains"), unprivilegedInfrastructureTypes, classLoader);
        final Map<Class<?>, CubismEntityPolicy> cubismEntities =
                SdkPermissionPolicyContractParsers.parseCubismEntities(root.get("cubismEntities"), classLoader);
        final List<StaticMethodRule> staticMethods =
                SdkPermissionPolicyContractParsers.parseStaticMethods(root.get("staticMethods"), classLoader);
        final List<ThreadAffinityRule> threadAffinity =
                SdkPermissionPolicyContractParsers.parseThreadAffinity(root.get("threadAffinity"), classLoader);
        return new SdkPermissionPolicyContract(
                gateRows,
                byApi,
                preFacade,
                postFacade,
                events,
                gatewayDomains,
                cubismEntities,
                staticMethods,
                threadAffinity,
                unprivilegedValueTypes,
                unprivilegedInfrastructureTypes);
    }

    private static SdkPermissionPolicyContract loadFromResource() {
        try (InputStream stream = SdkPermissionPolicyContract.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                throw new IllegalStateException("SDK permission policy contract resource is missing: " + RESOURCE_PATH);
            }
            return parse(stream, SdkPermissionPolicyContract.class.getClassLoader());
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Failed to read SDK permission policy contract resource: " + RESOURCE_PATH, failure);
        }
    }

    /**
     * Returns all {@link ServiceGate} rows declared for interfaces with {@code serviceGate = true}.
     *
     * @return immutable list of service gate rows in declaration order
     */
    public List<ServiceGate> serviceGateRows() {
        return serviceGateRows;
    }

    /**
     * Returns all declared service policies keyed by SDK interface class.
     *
     * @return immutable map of service policies
     */
    public Map<Class<?>, ServicePolicy> servicesByApi() {
        return servicesByApi;
    }

    /**
     * Returns the declared service policy for {@code api}, or {@code null} when absent.
     *
     * @param api SDK interface class
     * @return matching service policy, or {@code null}
     */
    public ServicePolicy servicePolicy(final Class<?> api) {
        return api == null ? null : servicesByApi.get(api);
    }

    /**
     * Returns the capability write fallback permission for {@code api}, or {@code null} when none
     * is declared.
     *
     * @param api SDK interface class
     * @return fallback permission ID or {@code null}
     */
    public String capabilityWritePermissionFor(final Class<?> api) {
        final ServicePolicy policy = servicePolicy(api);
        return policy == null ? null : policy.capabilityWritePermission();
    }

    /**
     * Evaluates whether {@code serviceType} is visible in a narrowed session with {@code granted}
     * permissions. Returns {@code null} when no discovery rule is declared for {@code serviceType}.
     *
     * @param serviceType SDK service interface class
     * @param granted granted permission IDs
     * @return {@code true} or {@code false} when a discovery rule exists, or {@code null}
     */
    public Boolean isServicePermittedInNarrowedSession(final Class<?> serviceType, final Set<String> granted) {
        final ServicePolicy policy = servicePolicy(serviceType);
        if (policy == null || policy.discovery() == null) {
            return null;
        }
        return policy.discovery().isPermitted(granted);
    }

    /**
     * Returns gateway-enforced service policies evaluated before {@code CubismFacade} fallback.
     *
     * @return immutable list of pre-facade gateway service policies
     */
    public List<ServicePolicy> preFacadeGatewayPolicies() {
        return preFacadeGatewayPolicies;
    }

    /**
     * Returns gateway-enforced service policies evaluated after {@code CubismFacade} fallback.
     *
     * @return immutable list of post-facade gateway service policies
     */
    public List<ServicePolicy> postFacadeGatewayPolicies() {
        return postFacadeGatewayPolicies;
    }

    /**
     * Returns the declarative event subscription permission policy.
     *
     * @return the event policy
     */
    public EventPolicy eventPolicy() {
        return eventPolicy;
    }

    /**
     * Returns the declarative gateway domain rules (package-prefix domains, CubismFacade accessors,
     * unprivileged infrastructure types, and unavailable context accessors).
     *
     * @return the gateway domain policy
     */
    public GatewayDomainPolicy gatewayDomains() {
        return gatewayDomains;
    }

    /**
     * Returns all declared Cubism entity policies keyed by SDK interface class.
     *
     * @return immutable map of Cubism entity policies
     */
    public Map<Class<?>, CubismEntityPolicy> cubismEntitiesByApi() {
        return cubismEntitiesByApi;
    }

    /**
     * Returns the declared Cubism entity policy for {@code api}, or {@code null} when absent.
     *
     * @param api SDK entity interface class
     * @return matching entity policy, or {@code null}
     */
    public CubismEntityPolicy cubismEntityPolicy(final Class<?> api) {
        return api == null ? null : cubismEntitiesByApi.get(api);
    }

    /**
     * Returns all declared static SDK method permission rules.
     *
     * @return immutable list of static method permission rules
     */
    public List<StaticMethodRule> staticMethods() {
        return staticMethods;
    }

    /**
     * Returns all declared UI-thread affinity rules.
     *
     * @return immutable list of UI-thread affinity rules
     */
    public List<ThreadAffinityRule> threadAffinityRules() {
        return threadAffinityRules;
    }

    /**
     * Returns all SDK types declared as unprivileged pure value objects or in-memory builders.
     *
     * @return immutable set of unprivileged value types
     */
    public Set<Class<?>> unprivilegedValueTypes() {
        return unprivilegedValueTypes;
    }

    /**
     * Returns whether {@code type} is declared in {@code unprivilegedValueTypes}.
     *
     * @param type SDK class or interface
     * @return {@code true} when declared as an unprivileged value type
     */
    public boolean isUnprivilegedValueType(final Class<?> type) {
        return type != null && unprivilegedValueTypes.contains(type);
    }

    /**
     * Returns all SDK types declared as unprivileged core infrastructure.
     *
     * @return immutable set of unprivileged infrastructure types
     */
    public Set<Class<?>> unprivilegedInfrastructureTypes() {
        return unprivilegedInfrastructureTypes;
    }

    /**
     * Returns whether {@code type} is declared in {@code unprivilegedInfrastructureTypes}.
     *
     * @param type SDK class or interface
     * @return {@code true} when declared as an unprivileged infrastructure type
     */
    public boolean isUnprivilegedInfrastructureType(final Class<?> type) {
        return type != null && unprivilegedInfrastructureTypes.contains(type);
    }

    /**
     * Returns all unprivileged SDK types that may be passed as static-method or constructor
     * arguments without requiring a static permission manifest entry (all
     * {@code unprivilegedValueTypes} plus non-top-level, non-context/directory
     * {@code unprivilegedInfrastructureTypes}).
     *
     * @return immutable set of unprivileged static/constructor parameter types
     */
    public Set<Class<?>> unprivilegedStaticParamTypes() {
        return unprivilegedStaticParamTypes;
    }

    private static ServicePolicy parseServicePolicy(
            final JsonNode node, final String context, final ClassLoader classLoader) {
        if (node == null || !node.isObject()) {
            throw new IllegalStateException(context + " must be a JSON object");
        }
        final String apiName = requireNonBlankText(node, "api", context);
        final Class<?> api = resolveClass(apiName, classLoader);
        final boolean serviceGate = node.path("serviceGate").asBoolean(false);
        final boolean topLevelService = node.path("topLevelService").asBoolean(false);
        final DiscoveryRule discovery = parseDiscoveryRule(node.get("discovery"), context + ".discovery");
        final String capabilityWritePermission =
                optionalPermissionId(node.get("capabilityWritePermission"), context + ".capabilityWritePermission");

        final List<ServiceGate> rows;
        if (serviceGate) {
            final JsonNode methodsNode = node.get("methods");
            if (methodsNode == null || !methodsNode.isArray() || methodsNode.isEmpty()) {
                throw new IllegalStateException(context + " has serviceGate=true and must declare non-empty 'methods'");
            }
            rows = parseServiceGateRows(api, methodsNode, context + ".methods");
        } else {
            rows = List.of();
        }

        final GatewayPolicy gateway = parseGatewayPolicy(node.get("gateway"), context + ".gateway");
        return new ServicePolicy(
                api, serviceGate, topLevelService, discovery, capabilityWritePermission, rows, gateway);
    }

    private static List<ServiceGate> parseServiceGateRows(
            final Class<?> api, final JsonNode methodsNode, final String context) {
        final List<ServiceGate> rows = new ArrayList<>(methodsNode.size());
        int index = 0;
        for (final JsonNode item : methodsNode) {
            final String itemContext = context + "[" + index + "]";
            if (item == null || !item.isObject()) {
                throw new IllegalStateException(itemContext + " must be a JSON object");
            }
            final String method = requireNonBlankText(item, "method", itemContext);
            final String permissionId = optionalPermissionId(item.get("permissionId"), itemContext + ".permissionId");
            final String operationId = requireNonBlankText(item, "operationId", itemContext);
            final ServiceGate.Access access = parseAccess(item.get("access"), itemContext + ".access");
            validateAccessPermissionConsistency(
                    access,
                    permissionId != null ? Set.of(permissionId) : Set.of(),
                    Set.of(),
                    itemContext + " (" + api.getName() + "#" + method + ")");
            rows.add(new ServiceGate(api, method, permissionId, operationId, access));
            index++;
        }
        return List.copyOf(rows);
    }

    private static DiscoveryRule parseDiscoveryRule(final JsonNode node, final String context) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isObject()) {
            throw new IllegalStateException(context + " must be a JSON object");
        }
        final boolean unprivileged = node.path("unprivileged").asBoolean(false);
        final Set<String> requiredAll = parsePermissionSet(node.get("requiredAll"), context + ".requiredAll");
        final Set<String> requiredAny = parsePermissionSet(node.get("requiredAny"), context + ".requiredAny");
        if (!unprivileged && requiredAll.isEmpty() && requiredAny.isEmpty()) {
            throw new IllegalStateException(
                    context + " must set unprivileged=true or declare requiredAll/requiredAny permissions");
        }
        return new DiscoveryRule(unprivileged, requiredAll, requiredAny);
    }

    private static GatewayPolicy parseGatewayPolicy(final JsonNode node, final String context) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isObject()) {
            throw new IllegalStateException(context + " must be a JSON object");
        }
        final String phaseText = requireNonBlankText(node, "phase", context);
        final GatewayPhase phase;
        try {
            phase = GatewayPhase.valueOf(phaseText);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException(context + ".phase has unsupported value: " + phaseText, invalid);
        }
        final boolean allowZeroArgTerminals = node.path("allowZeroArgTerminals").asBoolean(false);
        final boolean requirePropagatedScope =
                node.path("requirePropagatedScope").asBoolean(false);
        final boolean allowObjectReadMethods =
                node.path("allowObjectReadMethods").asBoolean(false);

        final Map<String, MethodRule> methods = new LinkedHashMap<>();
        final JsonNode methodsNode = node.get("methods");
        if (methodsNode != null && !methodsNode.isNull()) {
            if (!methodsNode.isArray()) {
                throw new IllegalStateException(context + ".methods must be a JSON array");
            }
            int i = 0;
            for (final JsonNode item : methodsNode) {
                final String itemCtx = context + ".methods[" + i + "]";
                if (item == null || !item.isObject()) {
                    throw new IllegalStateException(itemCtx + " must be a JSON object");
                }
                final String methodName = requireNonBlankText(item, "method", itemCtx);
                final MethodRule rule = parseMethodRule(item, itemCtx);
                if (methods.put(methodName, rule) != null) {
                    throw new IllegalStateException("Duplicate gateway method rule " + methodName + " in " + context);
                }
                i++;
            }
        }

        final List<PrefixRule> prefixRules = new ArrayList<>();
        final JsonNode prefixNode = node.get("prefixRules");
        if (prefixNode != null && !prefixNode.isNull()) {
            if (!prefixNode.isArray()) {
                throw new IllegalStateException(context + ".prefixRules must be a JSON array");
            }
            int i = 0;
            for (final JsonNode item : prefixNode) {
                final String itemCtx = context + ".prefixRules[" + i + "]";
                if (item == null || !item.isObject()) {
                    throw new IllegalStateException(itemCtx + " must be a JSON object");
                }
                final String prefix = requireNonBlankText(item, "prefix", itemCtx);
                prefixRules.add(new PrefixRule(prefix, parseMethodRule(item, itemCtx)));
                i++;
            }
        }

        final MethodRule readQueryRule = parseOptionalMethodRule(node.get("readQueryRule"), context + ".readQueryRule");
        final MethodRule objectReadRule =
                parseOptionalMethodRule(node.get("objectReadRule"), context + ".objectReadRule");
        final MethodRule defaultRule = parseMethodRule(node.get("defaultRule"), context + ".defaultRule");
        return new GatewayPolicy(
                phase,
                allowZeroArgTerminals,
                requirePropagatedScope,
                allowObjectReadMethods,
                Map.copyOf(methods),
                List.copyOf(prefixRules),
                readQueryRule,
                objectReadRule,
                defaultRule);
    }

    private static MethodRule parseOptionalMethodRule(final JsonNode node, final String context) {
        if (node == null || node.isNull()) {
            return null;
        }
        return parseMethodRule(node, context);
    }

    static MethodRule parseMethodRule(final JsonNode node, final String context) {
        if (node == null || !node.isObject()) {
            throw new IllegalStateException(context + " must be a JSON object");
        }
        final boolean unprivileged = node.path("unprivileged").asBoolean(false);
        final boolean denyInNarrowed = node.path("denyInNarrowed").asBoolean(false);
        final boolean unprivilegedWhenUnnarrowed =
                node.path("unprivilegedWhenUnnarrowed").asBoolean(false);
        final Set<String> requiredAll = parsePermissionSet(node.get("requiredAll"), context + ".requiredAll");
        final Set<String> requiredAny = parsePermissionSet(node.get("requiredAny"), context + ".requiredAny");
        final ServiceGate.Access access = parseAccess(node.get("access"), context + ".access");
        validateAccessPermissionConsistency(access, requiredAll, requiredAny, context);
        return new MethodRule(
                unprivileged, denyInNarrowed, unprivilegedWhenUnnarrowed, requiredAll, requiredAny, access);
    }

    private static EventPolicy parseEventPolicy(final JsonNode node, final ClassLoader classLoader) {
        if (node == null || !node.isObject()) {
            throw new IllegalStateException("SDK permission policy contract 'events' must be a JSON object");
        }
        final Set<Class<? extends EventBus.TurboismEvent>> roots = new LinkedHashSet<>();
        final JsonNode rootsNode = node.get("rootSupertypes");
        if (rootsNode == null || !rootsNode.isArray() || rootsNode.isEmpty()) {
            throw new IllegalStateException("events.rootSupertypes must be a non-empty JSON array");
        }
        for (final JsonNode item : rootsNode) {
            if (item == null || !item.isTextual() || item.asText().isBlank()) {
                throw new IllegalStateException("events.rootSupertypes entries must be non-blank strings");
            }
            roots.add(resolveEventClass(item.asText(), classLoader));
        }

        final Map<Class<? extends EventBus.TurboismEvent>, Set<String>> exactRules = new LinkedHashMap<>();
        for (final EventRule rule : parseEventRuleList(node.get("exactRules"), "events.exactRules", classLoader)) {
            if (exactRules.put(rule.eventType(), rule.permissions()) != null) {
                throw new IllegalStateException("Duplicate events.exactRules entry for "
                        + rule.eventType().getName());
            }
        }
        final List<EventRule> assignableRules =
                parseEventRuleList(node.get("assignableRules"), "events.assignableRules", classLoader);
        final List<EventRule> coversRules =
                parseEventRuleList(node.get("coversRules"), "events.coversRules", classLoader);
        return new EventPolicy(Set.copyOf(roots), Map.copyOf(exactRules), assignableRules, coversRules);
    }

    private static List<EventRule> parseEventRuleList(
            final JsonNode node, final String context, final ClassLoader classLoader) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw new IllegalStateException(context + " must be a non-empty JSON array");
        }
        final List<EventRule> rules = new ArrayList<>(node.size());
        int i = 0;
        for (final JsonNode item : node) {
            final String itemCtx = context + "[" + i + "]";
            if (item == null || !item.isObject()) {
                throw new IllegalStateException(itemCtx + " must be a JSON object");
            }
            final String eventTypeName = requireNonBlankText(item, "eventType", itemCtx);
            final Class<? extends EventBus.TurboismEvent> eventType = resolveEventClass(eventTypeName, classLoader);
            final Set<String> permissions = parsePermissionSet(item.get("permissions"), itemCtx + ".permissions");
            if (permissions.isEmpty()) {
                throw new IllegalStateException(itemCtx + ".permissions must be non-empty");
            }
            rules.add(new EventRule(eventType, permissions));
            i++;
        }
        return List.copyOf(rules);
    }

    static ServiceGate.Access parseAccess(final JsonNode node, final String context) {
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            throw new IllegalStateException(context + " must be a non-blank access value");
        }
        try {
            return ServiceGate.Access.valueOf(node.asText());
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException(context + " has unsupported access value: " + node.asText(), invalid);
        }
    }

    private static String optionalPermissionId(final JsonNode node, final String context) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual() || node.asText().isBlank()) {
            throw new IllegalStateException(context + " must be null or a non-blank permission ID");
        }
        final String permissionId = node.asText();
        validatePermissionId(permissionId, context);
        return permissionId;
    }

    static Set<String> parsePermissionSet(final JsonNode node, final String context) {
        if (node == null || node.isNull()) {
            return Set.of();
        }
        if (!node.isArray()) {
            throw new IllegalStateException(context + " must be a JSON array");
        }
        final Set<String> permissions = new LinkedHashSet<>();
        int index = 0;
        for (final JsonNode item : node) {
            if (item == null || !item.isTextual() || item.asText().isBlank()) {
                throw new IllegalStateException(context + "[" + index + "] must be a non-blank permission ID");
            }
            final String permissionId = item.asText();
            validatePermissionId(permissionId, context + "[" + index + "]");
            permissions.add(permissionId);
            index++;
        }
        return permissions.isEmpty() ? Set.of() : java.util.Collections.unmodifiableSet(permissions);
    }

    private static void validatePermissionId(final String permissionId, final String context) {
        if (!PermissionIds.KNOWN_IDS.contains(permissionId)) {
            throw new IllegalStateException("Unknown permission ID '" + permissionId + "' at " + context);
        }
    }

    static void validateAccessPermissionConsistency(
            final ServiceGate.Access access,
            final Set<String> requiredAll,
            final Set<String> requiredAny,
            final String context) {
        if (access != ServiceGate.Access.READ || !requiredAny.isEmpty()) {
            return;
        }
        for (final String permissionId : requiredAll) {
            if (isWriteOnlyPermission(permissionId)) {
                throw new IllegalStateException("Inconsistent READ access paired with write-only permission '"
                        + permissionId
                        + "' at "
                        + context);
            }
        }
    }

    private static boolean isWriteOnlyPermission(final String permissionId) {
        return permissionId != null && permissionId.endsWith(".write");
    }

    static String requireNonBlankText(final JsonNode parent, final String field, final String context) {
        final JsonNode node = parent.get(field);
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            throw new IllegalStateException(context + "." + field + " must be a non-blank string");
        }
        return node.asText();
    }

    static Class<?> resolveClass(final String binaryName, final ClassLoader classLoader) {
        final ClassLoader effectiveLoader =
                classLoader != null ? classLoader : SdkPermissionPolicyContract.class.getClassLoader();
        try {
            return effectiveLoader.loadClass(binaryName);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(
                    "SDK permission policy contract references unknown class: " + binaryName, missing);
        }
    }

    private static Class<? extends EventBus.TurboismEvent> resolveEventClass(
            final String binaryName, final ClassLoader classLoader) {
        final Class<?> resolved = resolveClass(binaryName, classLoader);
        if (!EventBus.TurboismEvent.class.isAssignableFrom(resolved)) {
            throw new IllegalStateException("SDK permission policy event type is not a TurboismEvent: " + binaryName);
        }
        return resolved.asSubclass(EventBus.TurboismEvent.class);
    }

    /** Evaluation phase for gateway-enforced domain policies relative to {@code CubismFacade}. */
    public enum GatewayPhase {
        /** Evaluated before {@code CubismFacade} special accessor rules. */
        PRE_FACADE,
        /** Evaluated after {@code CubismFacade} special accessor rules. */
        POST_FACADE
    }

    /**
     * Narrowed-session discovery rule for one SDK service interface.
     *
     * @param unprivileged whether the service is visible even with zero permissions
     * @param requiredAll permissions that must all be granted
     * @param requiredAny permissions of which at least one must be granted (when non-empty)
     */
    public record DiscoveryRule(boolean unprivileged, Set<String> requiredAll, Set<String> requiredAny) {

        /**
         * Evaluates whether this discovery rule is satisfied by {@code granted}.
         *
         * @param granted granted permission IDs
         * @return {@code true} when permitted
         */
        public boolean isPermitted(final Set<String> granted) {
            if (unprivileged) {
                return true;
            }
            if (!requiredAll.isEmpty() && !granted.containsAll(requiredAll)) {
                return false;
            }
            if (!requiredAny.isEmpty()) {
                for (final String candidate : requiredAny) {
                    if (granted.contains(candidate)) {
                        return true;
                    }
                }
                return false;
            }
            return !requiredAll.isEmpty();
        }
    }

    /**
     * Permission rule for a gateway-enforced method or fallback branch.
     *
     * @param unprivileged whether the method requires no permission
     * @param denyInNarrowed whether the method is unconditionally denied in narrowed sessions
     * @param unprivilegedWhenUnnarrowed whether non-narrowed sessions bypass permission checks
     * @param requiredAll permissions that must all be granted
     * @param requiredAny permissions of which at least one must be granted (when non-empty)
     * @param access access classification determining read-only vs full capability scope
     */
    public record MethodRule(
            boolean unprivileged,
            boolean denyInNarrowed,
            boolean unprivilegedWhenUnnarrowed,
            Set<String> requiredAll,
            Set<String> requiredAny,
            ServiceGate.Access access) {}

    /**
     * Prefix-matched method rule for gateway-enforced services.
     *
     * @param prefix method name prefix
     * @param rule rule applied when the method name starts with {@code prefix}
     */
    public record PrefixRule(String prefix, MethodRule rule) {}

    /**
     * Gateway enforcement policy for an interface not directly managed by {@link ServiceGateInstaller}.
     *
     * @param phase evaluation phase relative to {@code CubismFacade}
     * @param allowZeroArgTerminals whether zero-argument terminal verbs bypass permission checks
     * @param requirePropagatedScope whether narrowed sessions require a non-null propagated handle scope
     * @param allowObjectReadMethods whether {@code equals}/{@code hashCode}/{@code toString} match {@code objectReadRule}
     * @param methods explicit method-name rules
     * @param prefixRules ordered method-name prefix rules
     * @param readQueryRule optional rule applied to read-query method names
     * @param objectReadRule optional rule applied to {@link Object} read methods
     * @param defaultRule fallback rule applied when no explicit rule matches
     */
    public record GatewayPolicy(
            GatewayPhase phase,
            boolean allowZeroArgTerminals,
            boolean requirePropagatedScope,
            boolean allowObjectReadMethods,
            Map<String, MethodRule> methods,
            List<PrefixRule> prefixRules,
            MethodRule readQueryRule,
            MethodRule objectReadRule,
            MethodRule defaultRule) {}

    /**
     * Unified declarative policy entry for one SDK service or sub-handle interface.
     *
     * @param api SDK interface class
     * @param serviceGate whether this interface is registered in {@link ServiceGateInstaller}
     * @param topLevelService whether this interface is a top-level plugin service
     * @param discovery optional narrowed-session discovery rule
     * @param capabilityWritePermission optional fallback permission for unprivileged WRITE gate rows
     * @param serviceGateRows service gate rows when {@code serviceGate} is {@code true}
     * @param gateway optional gateway enforcement policy when {@code serviceGate} is {@code false}
     */
    public record ServicePolicy(
            Class<?> api,
            boolean serviceGate,
            boolean topLevelService,
            DiscoveryRule discovery,
            String capabilityWritePermission,
            List<ServiceGate> serviceGateRows,
            GatewayPolicy gateway) {}

    /**
     * Declarative permission rule for one event type.
     *
     * @param eventType event interface or class
     * @param permissions required permission IDs
     */
    public record EventRule(Class<? extends EventBus.TurboismEvent> eventType, Set<String> permissions) {}

    /**
     * Declarative event subscription permission catalog.
     *
     * @param rootSupertypes root event interfaces whose subscriptions are authorized per concrete delivery
     * @param exactRules exact-match event type rules (typically {@code BeforeVeto} intercept events)
     * @param assignableRules rules matching when {@code subscriptionType.isAssignableFrom(rule.eventType())}
     * @param coversRules rules matching when {@code subscriptionType} covers {@code rule.eventType()} in either direction
     */
    public record EventPolicy(
            Set<Class<? extends EventBus.TurboismEvent>> rootSupertypes,
            Map<Class<? extends EventBus.TurboismEvent>, Set<String>> exactRules,
            List<EventRule> assignableRules,
            List<EventRule> coversRules) {}

    /**
     * Declarative gateway domain rule matching a whole SDK subpackage prefix.
     *
     * @param packagePrefix binary package prefix ending with {@code '.'}
     * @param phase evaluation phase relative to {@code CubismFacade}
     * @param excludeRecords whether Java {@link Record} types are excluded from this domain
     * @param allowZeroArgTerminals whether zero-argument terminal verbs bypass permission checks
     * @param prefixRules ordered method-name prefix rules
     * @param defaultRule fallback rule applied when no prefix rule matches
     */
    public record PackagePrefixDomain(
            String packagePrefix,
            GatewayPhase phase,
            boolean excludeRecords,
            boolean allowZeroArgTerminals,
            List<PrefixRule> prefixRules,
            MethodRule defaultRule) {}

    /**
     * Declarative permission and scope rule for a zero-argument {@code CubismFacade} accessor.
     *
     * @param method accessor method name on {@code CubismFacade}
     * @param requiredAll permissions that must all be granted
     * @param requiredAny permissions of which at least one must be granted (when non-empty)
     * @param access access classification determining read-only vs full capability scope
     */
    public record FacadeAccessorRule(
            String method, Set<String> requiredAll, Set<String> requiredAny, ServiceGate.Access access) {}

    /**
     * Declarative mapping from a zero-argument {@code PluginContext} accessor method to the SDK
     * service whose {@code unavailable()} sentinel is returned when narrowed out.
     *
     * @param method zero-argument accessor method name on {@code PluginContext}
     * @param serviceApi SDK service interface class
     */
    public record UnavailableContextAccessor(String method, Class<?> serviceApi) {}

    /**
     * Declarative gateway domain tables replacing hardcoded package-prefix branches,
     * {@code CubismFacade} accessor checks, unprivileged infrastructure sets, and unavailable
     * {@code PluginContext} accessor mappings.
     *
     * @param preFacadePackageDomains package-prefix domains evaluated before {@code CubismFacade}
     * @param postFacadePackageDomains package-prefix domains evaluated after {@code CubismFacade}
     * @param cubismFacadeAccessors zero-arg {@code CubismFacade} accessor rules keyed by method name
     * @param unprivilegedInfrastructureTypes unprivileged SDK infrastructure interfaces
     * @param unavailableContextAccessors {@code PluginContext} unavailable service mappings keyed by method name
     */
    public record GatewayDomainPolicy(
            List<PackagePrefixDomain> preFacadePackageDomains,
            List<PackagePrefixDomain> postFacadePackageDomains,
            Map<String, FacadeAccessorRule> cubismFacadeAccessors,
            Set<Class<?>> unprivilegedInfrastructureTypes,
            Map<String, UnavailableContextAccessor> unavailableContextAccessors) {}

    /**
     * Declarative permission policy for one method on a Cubism entity interface.
     *
     * @param method method name
     * @param descriptor optional JVM method descriptor for overloaded methods
     * @param operationId diagnostic operation identifier for permission checks
     * @param access access classification ({@code READ} or {@code WRITE})
     * @param requiredAllPermissions permissions that must all be granted
     * @param requiredAnyPermissions permissions of which at least one must be granted (when non-empty)
     * @param readOnlyProbe whether this method is a read-only write-capability probe allowlist entry
     */
    public record CubismEntityMethodPolicy(
            String method,
            String descriptor,
            String operationId,
            ServiceGate.Access access,
            Set<String> requiredAllPermissions,
            Set<String> requiredAnyPermissions,
            boolean readOnlyProbe) {}

    /**
     * Declarative permission policy for one Cubism entity interface.
     *
     * @param api SDK entity interface class
     * @param methods ordered list of declared method policies
     * @param methodsByName method policies grouped by method name
     */
    public record CubismEntityPolicy(
            Class<?> api,
            List<CubismEntityMethodPolicy> methods,
            Map<String, List<CubismEntityMethodPolicy>> methodsByName) {}

    /**
     * Declarative permission rule for one static SDK method.
     *
     * @param owner declaring SDK class or interface
     * @param method static method name
     * @param argCount optional parameter count for overload disambiguation
     * @param requiredAllPermissions permissions that must all be granted
     * @param requiredAnyPermissions permissions of which at least one must be granted (when non-empty)
     * @param denyInNarrowed whether the method is unconditionally denied in narrowed sessions
     * @param readOnly whether the method is read-only
     */
    public record StaticMethodRule(
            Class<?> owner,
            String method,
            Integer argCount,
            Set<String> requiredAllPermissions,
            Set<String> requiredAnyPermissions,
            boolean denyInNarrowed,
            boolean readOnly) {}

    /** UI-thread affinity exception classification for SDK methods. */
    public enum ThreadAffinity {
        /** Method must never be invoked on the Swing/Cubism UI thread. */
        FORBIDS_UI_THREAD,
        /** Method is safe to invoke off the Swing/Cubism UI thread. */
        UI_THREAD_EXEMPT
    }

    /**
     * Declarative UI-thread affinity exception rule for one SDK method.
     *
     * @param owner declaring SDK class or interface
     * @param method method name
     * @param descriptor optional JVM method descriptor for overload disambiguation
     * @param affinity thread-affinity classification
     */
    public record ThreadAffinityRule(Class<?> owner, String method, String descriptor, ThreadAffinity affinity) {}
}
