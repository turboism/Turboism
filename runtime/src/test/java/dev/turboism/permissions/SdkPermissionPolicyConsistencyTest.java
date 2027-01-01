package dev.turboism.permissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.core.event.EventSubscriptionPermissionCatalog;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginService;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Cross-layer consistency and fail-closed validation tests for the declarative JSON permission
 * policy contract ({@value SdkPermissionPolicyContract#RESOURCE_PATH}).
 */
final class SdkPermissionPolicyConsistencyTest {

    @Test
    void everyPluginServiceIsDeclaredWithExplicitDiscoveryPolicy() {
        final SdkPermissionPolicyContract contract = SdkPermissionPolicyContract.loadDefault();
        for (final PluginService service : PluginService.values()) {
            final Class<?> type = service.type();
            final SdkPermissionPolicyContract.ServicePolicy policy = contract.servicePolicy(type);
            assertNotNull(
                    policy,
                    () -> "PluginService " + type.getName() + " must be declared in sdk-permission-policy.json");
            assertNotNull(
                    policy.discovery(),
                    () -> "PluginService " + type.getName() + " must declare an explicit discovery rule");
            assertTrue(
                    policy.topLevelService(),
                    () -> "PluginService " + type.getName() + " must have topLevelService = true");
        }
    }

    @Test
    void serviceGateAndGatewayPoliciesNeverOverlapOnSameInterface() {
        final SdkPermissionPolicyContract contract = SdkPermissionPolicyContract.loadDefault();
        for (final SdkPermissionPolicyContract.ServicePolicy policy :
                contract.servicesByApi().values()) {
            if (policy.serviceGate()) {
                assertNull(
                        policy.gateway(),
                        () -> "ServiceGate interface "
                                + policy.api().getName()
                                + " must not also declare a duplicate gateway policy");
                assertFalse(
                        policy.serviceGateRows().isEmpty(),
                        () -> "ServiceGate interface " + policy.api().getName() + " must declare at least one row");
            } else {
                assertTrue(
                        policy.serviceGateRows().isEmpty(),
                        () -> "Non-ServiceGate interface " + policy.api().getName()
                                + " must not have ServiceGate rows");
            }
        }
    }

    @Test
    void eventSubscriptionCatalogMatchesDeclarativeEventPolicy() {
        final SdkPermissionPolicyContract.EventPolicy policy =
                SdkPermissionPolicyContract.loadDefault().eventPolicy();
        assertFalse(policy.rootSupertypes().isEmpty());
        assertFalse(policy.exactRules().isEmpty());
        assertFalse(policy.assignableRules().isEmpty());
        assertFalse(policy.coversRules().isEmpty());

        for (final Class<? extends EventBus.TurboismEvent> root : policy.rootSupertypes()) {
            assertEquals(
                    Set.of(),
                    EventSubscriptionPermissionCatalog.requiredPermissions(root),
                    () -> "Root supertype " + root.getName() + " must require no subscription-time permissions");
        }
        policy.exactRules()
                .forEach((eventType, expected) -> assertEquals(
                        expected,
                        EventSubscriptionPermissionCatalog.requiredPermissions(eventType),
                        () -> "Exact rule mismatch for " + eventType.getName()));
        for (final SdkPermissionPolicyContract.EventRule rule : policy.assignableRules()) {
            final Set<String> actual = EventSubscriptionPermissionCatalog.requiredPermissions(rule.eventType());
            assertTrue(
                    actual.containsAll(rule.permissions()),
                    () -> "Assignable rule permissions missing for "
                            + rule.eventType().getName() + ": " + actual);
        }
        for (final SdkPermissionPolicyContract.EventRule rule : policy.coversRules()) {
            final Set<String> actual = EventSubscriptionPermissionCatalog.requiredPermissions(rule.eventType());
            assertTrue(
                    actual.containsAll(rule.permissions()),
                    () -> "Covers rule permissions missing for "
                            + rule.eventType().getName() + ": " + actual);
        }
    }

    @Test
    void pythonStaticPermissionManifestUsesKnownPermissionIdsAndConsistentBeforeEventOwners() throws IOException {
        final Path manifestPath = resolveRepoFile("scripts/python-sdk-static-permission-manifest.json");
        assertTrue(Files.isRegularFile(manifestPath), "Missing manifest: " + manifestPath);
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(manifestPath, StandardCharsets.UTF_8));
        final JsonNode entries = root.get("entries");
        assertNotNull(entries);
        assertTrue(entries.isArray() && !entries.isEmpty());

        final Set<String> declaredEventTypes = new LinkedHashSet<>();
        final SdkPermissionPolicyContract.EventPolicy eventPolicy =
                SdkPermissionPolicyContract.loadDefault().eventPolicy();
        for (final SdkPermissionPolicyContract.EventRule rule : eventPolicy.assignableRules()) {
            declaredEventTypes.add(rule.eventType().getName());
        }
        declaredEventTypes.addAll(
                eventPolicy.exactRules().keySet().stream().map(Class::getName).toList());

        for (final JsonNode entry : entries) {
            validateManifestPermissionArray(entry.get("requiredAllPermissions"));
            validateManifestPermissionArray(entry.get("requiredAnyPermissions"));
            final String owner = entry.path("owner").asText("");
            final String method = entry.path("method").asText("");
            if (("openCallback".equals(method) || "<init>".equals(method)) && owner.endsWith("$Before")) {
                final String binaryName = owner.replace('/', '.');
                assertTrue(
                        declaredEventTypes.contains(binaryName),
                        () -> "Static manifest "
                                + method
                                + " owner "
                                + binaryName
                                + " must also be governed by sdk-permission-policy.json events");
            }
        }
    }

    @Test
    void parserFailsClosedOnInvalidFormatSchemaUnknownPermissionUnknownClassAndDuplicates() {
        assertInvalidContract("""
                { "format": "wrong/v1", "schemaVersion": 1, "services": [{}], "events": {} }
                """, "Unsupported SDK permission policy contract format");

        assertInvalidContract("""
                { "format": "turboism.sdk-permission-policy/v1", "schemaVersion": 99, "services": [{}], "events": {} }
                """, "Unsupported SDK permission policy contract schemaVersion");

        assertInvalidContract("""
                {
                  "format": "turboism.sdk-permission-policy/v1",
                  "schemaVersion": 1,
                  "services": [
                    {
                      "api": "dev.turboism.sdk.does.NotExist",
                      "serviceGate": false,
                      "topLevelService": false
                    }
                  ],
                  "events": { "rootSupertypes": [], "exactRules": [], "assignableRules": [], "coversRules": [] }
                }
                """, "unknown class");

        assertInvalidContract("""
                {
                  "format": "turboism.sdk-permission-policy/v1",
                  "schemaVersion": 1,
                  "services": [
                    {
                      "api": "dev.turboism.sdk.performance.PerformanceProbeService",
                      "serviceGate": true,
                      "topLevelService": true,
                      "methods": [
                        { "method": "isAvailable", "permissionId": "turboism.not.a.real.permission", "operationId": "perf.avail", "access": "READ" }
                      ]
                    }
                  ],
                  "events": { "rootSupertypes": [], "exactRules": [], "assignableRules": [], "coversRules": [] }
                }
                """, "Unknown permission ID");

        assertInvalidContract("""
                {
                  "format": "turboism.sdk-permission-policy/v1",
                  "schemaVersion": 1,
                  "services": [
                    { "api": "dev.turboism.sdk.performance.PerformanceProbeService", "serviceGate": false, "topLevelService": true },
                    { "api": "dev.turboism.sdk.performance.PerformanceProbeService", "serviceGate": false, "topLevelService": true }
                  ],
                  "events": { "rootSupertypes": [], "exactRules": [], "assignableRules": [], "coversRules": [] }
                }
                """, "Duplicate SDK permission policy entry");

        assertInvalidContract("""
                {
                  "format": "turboism.sdk-permission-policy/v1",
                  "schemaVersion": 1,
                  "services": [
                    { "api": "dev.turboism.sdk.performance.PerformanceProbeService", "serviceGate": false, "topLevelService": true }
                  ],
                  "events": {
                    "rootSupertypes": ["dev.turboism.sdk.event.TurboismEvent"],
                    "exactRules": [{"eventType": "dev.turboism.sdk.action.ActionInvocationEvent$BeforeVeto", "permissions": ["turboism.action.invocation.intercept"]}],
                    "assignableRules": [{"eventType": "dev.turboism.sdk.cubism.event.ParameterValueEvent$Before", "permissions": ["turboism.cubism.model.intercept"]}],
                    "coversRules": [{"eventType": "dev.turboism.sdk.action.ActionInvocationEvent", "permissions": ["turboism.action.invocation.observe"]}]
                  },
                  "unprivilegedValueTypes": ["dev.turboism.sdk.ui.UiInlineLabel"],
                  "unprivilegedInfrastructureTypes": ["dev.turboism.sdk.ui.UiInlineLabel"]
                }
                """, "cannot be in both unprivilegedValueTypes and unprivilegedInfrastructureTypes");
    }

    @Test
    void declarativeUnprivilegedTypeListsAreDisjointAndConsistent() {
        final SdkPermissionPolicyContract contract = SdkPermissionPolicyContract.loadDefault();
        assertFalse(contract.unprivilegedValueTypes().isEmpty());
        assertFalse(contract.unprivilegedInfrastructureTypes().isEmpty());
        for (final Class<?> valueType : contract.unprivilegedValueTypes()) {
            assertFalse(
                    contract.unprivilegedInfrastructureTypes().contains(valueType),
                    () -> "Type must not appear in both unprivileged lists: " + valueType.getName());
            assertTrue(
                    contract.unprivilegedStaticParamTypes().contains(valueType),
                    () -> "Unprivileged value type must be allowed as static param: " + valueType.getName());
        }
        assertFalse(
                contract.unprivilegedStaticParamTypes().contains(dev.turboism.sdk.plugin.PluginContext.class),
                "PluginContext must remain privileged for static method and constructor arguments");
        assertFalse(
                contract.unprivilegedStaticParamTypes().contains(dev.turboism.sdk.plugin.PluginServiceDirectory.class),
                "PluginServiceDirectory must remain privileged for static method and constructor arguments");
    }

    private static void validateManifestPermissionArray(final JsonNode array) {
        if (array == null || !array.isArray()) {
            return;
        }
        for (final JsonNode item : array) {
            final String permissionId = item.asText();
            assertTrue(
                    PermissionIds.KNOWN_IDS.contains(permissionId),
                    () -> "Unknown permission ID in python-sdk-static-permission-manifest.json: " + permissionId);
        }
    }

    private static void assertInvalidContract(final String json, final String expectedMessageSubstring) {
        final IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> SdkPermissionPolicyContract.parse(
                        new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)),
                        SdkPermissionPolicyConsistencyTest.class.getClassLoader()));
        assertTrue(
                ex.getMessage().contains(expectedMessageSubstring),
                () -> "Expected error containing '" + expectedMessageSubstring + "', got: " + ex.getMessage());
    }

    private static Path resolveRepoFile(final String relativePath) {
        Path current = Path.of("").toAbsolutePath();
        for (int i = 0; i < 6 && current != null; i++) {
            final Path candidate = current.resolve(relativePath);
            if (Files.exists(candidate)) {
                return candidate;
            }
            current = current.getParent();
        }
        return Path.of(relativePath).toAbsolutePath();
    }
}
