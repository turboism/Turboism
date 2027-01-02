package dev.turboism.permissions;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.permissions.SdkPermissionPolicyContract.CubismEntityMethodPolicy;
import dev.turboism.permissions.SdkPermissionPolicyContract.CubismEntityPolicy;
import dev.turboism.permissions.SdkPermissionPolicyContract.FacadeAccessorRule;
import dev.turboism.permissions.SdkPermissionPolicyContract.GatewayDomainPolicy;
import dev.turboism.permissions.SdkPermissionPolicyContract.GatewayPhase;
import dev.turboism.permissions.SdkPermissionPolicyContract.MethodRule;
import dev.turboism.permissions.SdkPermissionPolicyContract.PackagePrefixDomain;
import dev.turboism.permissions.SdkPermissionPolicyContract.PrefixRule;
import dev.turboism.permissions.SdkPermissionPolicyContract.StaticMethodRule;
import dev.turboism.permissions.SdkPermissionPolicyContract.ThreadAffinity;
import dev.turboism.permissions.SdkPermissionPolicyContract.ThreadAffinityRule;
import dev.turboism.permissions.SdkPermissionPolicyContract.UnavailableContextAccessor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private JSON parsers for extended sections of {@link SdkPermissionPolicyContract}
 * ({@code gatewayDomains}, {@code cubismEntities}, {@code staticMethods}, and {@code threadAffinity}).
 */
final class SdkPermissionPolicyContractParsers {

    private SdkPermissionPolicyContractParsers() {}

    static Set<Class<?>> parseTypeSet(final JsonNode node, final String context, final ClassLoader classLoader) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw new IllegalStateException(
                    "SDK permission policy contract '" + context + "' must be a non-empty JSON array");
        }
        final Set<Class<?>> types = new LinkedHashSet<>();
        int index = 0;
        for (final JsonNode item : node) {
            if (item == null || !item.isTextual() || item.asText().isBlank()) {
                throw new IllegalStateException(context + "[" + index + "] must be a non-blank class name");
            }
            final Class<?> resolved = SdkPermissionPolicyContract.resolveClass(item.asText(), classLoader);
            if (!types.add(resolved)) {
                throw new IllegalStateException("Duplicate entry in " + context + ": " + resolved.getName());
            }
            index++;
        }
        return Set.copyOf(types);
    }

    static void validateUnprivilegedTypeSets(
            final Set<Class<?>> unprivilegedValueTypes,
            final Set<Class<?>> unprivilegedInfrastructureTypes,
            final Map<Class<?>, SdkPermissionPolicyContract.ServicePolicy> servicesByApi) {
        for (final Class<?> valueType : unprivilegedValueTypes) {
            if (unprivilegedInfrastructureTypes.contains(valueType)) {
                throw new IllegalStateException("SDK permission policy type cannot be in both "
                        + "unprivilegedValueTypes and unprivilegedInfrastructureTypes: "
                        + valueType.getName());
            }
            final SdkPermissionPolicyContract.ServicePolicy conflicting = servicesByApi.get(valueType);
            if (conflicting != null
                    && (conflicting.topLevelService() || conflicting.serviceGate() || conflicting.gateway() != null)) {
                throw new IllegalStateException("SDK permission policy unprivilegedValueTypes entry "
                        + valueType.getName()
                        + " conflicts with service policy");
            }
        }
    }

    static GatewayDomainPolicy parseGatewayDomains(
            final JsonNode node, final Set<Class<?>> unprivilegedInfrastructureTypes, final ClassLoader classLoader) {
        if (node == null || !node.isObject()) {
            throw new IllegalStateException("SDK permission policy contract 'gatewayDomains' must be a JSON object");
        }
        final List<PackagePrefixDomain> preFacade = new ArrayList<>();
        final List<PackagePrefixDomain> postFacade = new ArrayList<>();
        final Set<String> seenPrefixes = new LinkedHashSet<>();
        final JsonNode domainsNode = node.get("packagePrefixDomains");
        if (domainsNode == null || !domainsNode.isArray()) {
            throw new IllegalStateException("gatewayDomains.packagePrefixDomains must be a JSON array");
        }
        int idx = 0;
        for (final JsonNode item : domainsNode) {
            final String ctx = "gatewayDomains.packagePrefixDomains[" + idx + "]";
            if (item == null || !item.isObject()) {
                throw new IllegalStateException(ctx + " must be a JSON object");
            }
            final String packagePrefix = SdkPermissionPolicyContract.requireNonBlankText(item, "packagePrefix", ctx);
            if (!seenPrefixes.add(packagePrefix)) {
                throw new IllegalStateException(
                        "Duplicate gatewayDomains.packagePrefixDomains entry: " + packagePrefix);
            }
            final String phaseText = SdkPermissionPolicyContract.requireNonBlankText(item, "phase", ctx);
            final GatewayPhase phase;
            try {
                phase = GatewayPhase.valueOf(phaseText);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalStateException(ctx + ".phase has unsupported value: " + phaseText, invalid);
            }
            final boolean excludeRecords = item.path("excludeRecords").asBoolean(false);
            final boolean allowZeroArgTerminals =
                    item.path("allowZeroArgTerminals").asBoolean(false);
            final List<PrefixRule> prefixRules = new ArrayList<>();
            final JsonNode prefixNode = item.get("prefixRules");
            if (prefixNode != null && !prefixNode.isNull()) {
                if (!prefixNode.isArray()) {
                    throw new IllegalStateException(ctx + ".prefixRules must be a JSON array");
                }
                int pIdx = 0;
                for (final JsonNode pItem : prefixNode) {
                    final String pCtx = ctx + ".prefixRules[" + pIdx + "]";
                    if (pItem == null || !pItem.isObject()) {
                        throw new IllegalStateException(pCtx + " must be a JSON object");
                    }
                    final String prefix = SdkPermissionPolicyContract.requireNonBlankText(pItem, "prefix", pCtx);
                    prefixRules.add(new PrefixRule(prefix, SdkPermissionPolicyContract.parseMethodRule(pItem, pCtx)));
                    pIdx++;
                }
            }
            final MethodRule defaultRule =
                    SdkPermissionPolicyContract.parseMethodRule(item.get("defaultRule"), ctx + ".defaultRule");
            final PackagePrefixDomain domain = new PackagePrefixDomain(
                    packagePrefix, phase, excludeRecords, allowZeroArgTerminals, List.copyOf(prefixRules), defaultRule);
            if (phase == GatewayPhase.PRE_FACADE) {
                preFacade.add(domain);
            } else {
                postFacade.add(domain);
            }
            idx++;
        }

        final Map<String, FacadeAccessorRule> facadeAccessors = new LinkedHashMap<>();
        final JsonNode accessorsNode = node.get("cubismFacadeAccessors");
        if (accessorsNode == null || !accessorsNode.isArray()) {
            throw new IllegalStateException("gatewayDomains.cubismFacadeAccessors must be a JSON array");
        }
        idx = 0;
        for (final JsonNode item : accessorsNode) {
            final String ctx = "gatewayDomains.cubismFacadeAccessors[" + idx + "]";
            if (item == null || !item.isObject()) {
                throw new IllegalStateException(ctx + " must be a JSON object");
            }
            final String method = SdkPermissionPolicyContract.requireNonBlankText(item, "method", ctx);
            final Set<String> requiredAll =
                    SdkPermissionPolicyContract.parsePermissionSet(item.get("requiredAll"), ctx + ".requiredAll");
            final Set<String> requiredAny =
                    SdkPermissionPolicyContract.parsePermissionSet(item.get("requiredAny"), ctx + ".requiredAny");
            if (requiredAll.isEmpty() && requiredAny.isEmpty()) {
                throw new IllegalStateException(ctx + " must declare requiredAll or requiredAny permissions");
            }
            final ServiceGate.Access access =
                    SdkPermissionPolicyContract.parseAccess(item.get("access"), ctx + ".access");
            SdkPermissionPolicyContract.validateAccessPermissionConsistency(
                    access, requiredAll, requiredAny, ctx + " (CubismFacade#" + method + ")");
            if (facadeAccessors.put(method, new FacadeAccessorRule(method, requiredAll, requiredAny, access)) != null) {
                throw new IllegalStateException("Duplicate gatewayDomains.cubismFacadeAccessors entry: " + method);
            }
            idx++;
        }

        final Map<String, UnavailableContextAccessor> unavailableAccessors = new LinkedHashMap<>();
        final JsonNode unavailNode = node.get("unavailableContextAccessors");
        if (unavailNode == null || !unavailNode.isArray()) {
            throw new IllegalStateException("gatewayDomains.unavailableContextAccessors must be a JSON array");
        }
        idx = 0;
        for (final JsonNode item : unavailNode) {
            final String ctx = "gatewayDomains.unavailableContextAccessors[" + idx + "]";
            if (item == null || !item.isObject()) {
                throw new IllegalStateException(ctx + " must be a JSON object");
            }
            final String method = SdkPermissionPolicyContract.requireNonBlankText(item, "method", ctx);
            final String serviceApiName = SdkPermissionPolicyContract.requireNonBlankText(item, "serviceApi", ctx);
            final Class<?> serviceApi = SdkPermissionPolicyContract.resolveClass(serviceApiName, classLoader);
            if (unavailableAccessors.put(method, new UnavailableContextAccessor(method, serviceApi)) != null) {
                throw new IllegalStateException(
                        "Duplicate gatewayDomains.unavailableContextAccessors entry: " + method);
            }
            idx++;
        }

        return new GatewayDomainPolicy(
                List.copyOf(preFacade),
                List.copyOf(postFacade),
                Map.copyOf(facadeAccessors),
                Set.copyOf(unprivilegedInfrastructureTypes),
                Map.copyOf(unavailableAccessors));
    }

    static Map<Class<?>, CubismEntityPolicy> parseCubismEntities(final JsonNode node, final ClassLoader classLoader) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw new IllegalStateException(
                    "SDK permission policy contract 'cubismEntities' must be a non-empty JSON array");
        }
        final Map<Class<?>, CubismEntityPolicy> byApi = new LinkedHashMap<>();
        int entityIdx = 0;
        for (final JsonNode entityNode : node) {
            final String ctx = "cubismEntities[" + entityIdx + "]";
            if (entityNode == null || !entityNode.isObject()) {
                throw new IllegalStateException(ctx + " must be a JSON object");
            }
            final String apiName = SdkPermissionPolicyContract.requireNonBlankText(entityNode, "api", ctx);
            final Class<?> api = SdkPermissionPolicyContract.resolveClass(apiName, classLoader);
            final JsonNode methodsNode = entityNode.get("methods");
            if (methodsNode == null || !methodsNode.isArray() || methodsNode.isEmpty()) {
                throw new IllegalStateException(ctx + ".methods must be a non-empty JSON array");
            }
            final List<CubismEntityMethodPolicy> methods = new ArrayList<>(methodsNode.size());
            final Map<String, List<CubismEntityMethodPolicy>> byName = new LinkedHashMap<>();
            final Set<String> seenKeys = new LinkedHashSet<>();
            int mIdx = 0;
            for (final JsonNode mNode : methodsNode) {
                final String mCtx = ctx + ".methods[" + mIdx + "]";
                if (mNode == null || !mNode.isObject()) {
                    throw new IllegalStateException(mCtx + " must be a JSON object");
                }
                final String methodName = SdkPermissionPolicyContract.requireNonBlankText(mNode, "method", mCtx);
                final JsonNode descNode = mNode.get("descriptor");
                final String descriptor;
                if (descNode == null || descNode.isNull()) {
                    descriptor = null;
                } else if (descNode.isTextual() && descNode.asText().startsWith("(")) {
                    descriptor = descNode.asText();
                } else {
                    throw new IllegalStateException(mCtx + ".descriptor must be null or a JVM method descriptor");
                }
                final String dedupeKey = descriptor == null ? methodName : methodName + descriptor;
                if (!seenKeys.add(dedupeKey)) {
                    throw new IllegalStateException(
                            "Duplicate cubismEntities method entry " + api.getName() + "#" + dedupeKey);
                }
                final String operationId = SdkPermissionPolicyContract.requireNonBlankText(mNode, "operationId", mCtx);
                final ServiceGate.Access access =
                        SdkPermissionPolicyContract.parseAccess(mNode.get("access"), mCtx + ".access");
                final Set<String> requiredAll = SdkPermissionPolicyContract.parsePermissionSet(
                        mNode.get("requiredAllPermissions"), mCtx + ".requiredAllPermissions");
                final Set<String> requiredAny = SdkPermissionPolicyContract.parsePermissionSet(
                        mNode.get("requiredAnyPermissions"), mCtx + ".requiredAnyPermissions");
                if (requiredAll.isEmpty() && requiredAny.isEmpty()) {
                    throw new IllegalStateException(
                            mCtx + " (" + api.getName() + "#" + methodName + ") must declare permissions");
                }
                final boolean readOnlyProbe = mNode.path("readOnlyProbe").asBoolean(false);
                SdkPermissionPolicyContract.validateAccessPermissionConsistency(
                        access, requiredAll, requiredAny, mCtx + " (" + api.getName() + "#" + methodName + ")");
                final CubismEntityMethodPolicy entry = new CubismEntityMethodPolicy(
                        methodName, descriptor, operationId, access, requiredAll, requiredAny, readOnlyProbe);
                methods.add(entry);
                byName.computeIfAbsent(methodName, ignored -> new ArrayList<>()).add(entry);
                mIdx++;
            }
            final Map<String, List<CubismEntityMethodPolicy>> frozenByName = new LinkedHashMap<>();
            for (final Map.Entry<String, List<CubismEntityMethodPolicy>> e : byName.entrySet()) {
                frozenByName.put(e.getKey(), List.copyOf(e.getValue()));
            }
            final CubismEntityPolicy entityPolicy =
                    new CubismEntityPolicy(api, List.copyOf(methods), Map.copyOf(frozenByName));
            if (byApi.put(api, entityPolicy) != null) {
                throw new IllegalStateException("Duplicate cubismEntities entry for " + api.getName());
            }
            entityIdx++;
        }
        return Map.copyOf(byApi);
    }

    static List<StaticMethodRule> parseStaticMethods(final JsonNode node, final ClassLoader classLoader) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw new IllegalStateException(
                    "SDK permission policy contract 'staticMethods' must be a non-empty JSON array");
        }
        final List<StaticMethodRule> rules = new ArrayList<>(node.size());
        final Set<String> seenKeys = new LinkedHashSet<>();
        int idx = 0;
        for (final JsonNode item : node) {
            final String ctx = "staticMethods[" + idx + "]";
            if (item == null || !item.isObject()) {
                throw new IllegalStateException(ctx + " must be a JSON object");
            }
            final String ownerName = SdkPermissionPolicyContract.requireNonBlankText(item, "owner", ctx)
                    .replace('/', '.');
            final Class<?> owner = SdkPermissionPolicyContract.resolveClass(ownerName, classLoader);
            final String method = SdkPermissionPolicyContract.requireNonBlankText(item, "method", ctx);
            final JsonNode argCountNode = item.get("argCount");
            final Integer argCount;
            if (argCountNode == null || argCountNode.isNull()) {
                argCount = null;
            } else if (argCountNode.isInt() && argCountNode.intValue() >= 0) {
                argCount = argCountNode.intValue();
            } else {
                throw new IllegalStateException(ctx + ".argCount must be a non-negative integer");
            }
            final Set<String> reqAll = SdkPermissionPolicyContract.parsePermissionSet(
                    item.get("requiredAllPermissions"), ctx + ".requiredAllPermissions");
            final Set<String> reqAny = SdkPermissionPolicyContract.parsePermissionSet(
                    item.get("requiredAnyPermissions"), ctx + ".requiredAnyPermissions");
            final boolean denyInNarrowed = item.path("denyInNarrowed").asBoolean(false);
            final boolean readOnly = item.path("readOnly").asBoolean(true);
            if (!denyInNarrowed && reqAll.isEmpty() && reqAny.isEmpty()) {
                throw new IllegalStateException(
                        ctx + " (" + owner.getName() + "#" + method + ") must declare permissions or denyInNarrowed");
            }
            final String dedupeKey =
                    argCount == null ? owner.getName() + "#" + method : owner.getName() + "#" + method + "/" + argCount;
            if (!seenKeys.add(dedupeKey)) {
                throw new IllegalStateException("Duplicate staticMethods entry: " + dedupeKey);
            }
            rules.add(new StaticMethodRule(owner, method, argCount, reqAll, reqAny, denyInNarrowed, readOnly));
            idx++;
        }
        return List.copyOf(rules);
    }

    static List<ThreadAffinityRule> parseThreadAffinity(final JsonNode node, final ClassLoader classLoader) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw new IllegalStateException(
                    "SDK permission policy contract 'threadAffinity' must be a non-empty JSON array");
        }
        final List<ThreadAffinityRule> rules = new ArrayList<>(node.size());
        final Set<String> seenKeys = new LinkedHashSet<>();
        int idx = 0;
        for (final JsonNode item : node) {
            final String ctx = "threadAffinity[" + idx + "]";
            if (item == null || !item.isObject()) {
                throw new IllegalStateException(ctx + " must be a JSON object");
            }
            final String ownerName = SdkPermissionPolicyContract.requireNonBlankText(item, "owner", ctx)
                    .replace('/', '.');
            final Class<?> owner = SdkPermissionPolicyContract.resolveClass(ownerName, classLoader);
            final String method = SdkPermissionPolicyContract.requireNonBlankText(item, "method", ctx);
            final JsonNode descNode = item.get("descriptor");
            final String descriptor;
            if (descNode == null || descNode.isNull()) {
                descriptor = null;
            } else if (descNode.isTextual() && descNode.asText().startsWith("(")) {
                descriptor = descNode.asText();
            } else {
                throw new IllegalStateException(ctx + ".descriptor must be null or a JVM method descriptor");
            }
            final String affinityText = SdkPermissionPolicyContract.requireNonBlankText(item, "affinity", ctx);
            final ThreadAffinity affinity;
            try {
                affinity = ThreadAffinity.valueOf(affinityText);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalStateException(ctx + ".affinity has unsupported value: " + affinityText, invalid);
            }
            final String dedupeKey =
                    descriptor == null ? owner.getName() + "#" + method : owner.getName() + "#" + method + descriptor;
            if (!seenKeys.add(dedupeKey)) {
                throw new IllegalStateException("Duplicate threadAffinity entry: " + dedupeKey);
            }
            rules.add(new ThreadAffinityRule(owner, method, descriptor, affinity));
            idx++;
        }
        return List.copyOf(rules);
    }
}
