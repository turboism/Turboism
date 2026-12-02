package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** Reports reviewed native features and rejects generators without verified authoring bridges. */
final class McpAdvancedRiggingDomain {
    static final String CAPABILITIES = "turboism.rig.advanced.capabilities";
    static final String AUTO_SWAY = "turboism.rig.advanced.auto_sway";
    static final String APPLY_3D_ROTATION = "turboism.rig.advanced.apply_3d_rotation";
    static final String AUTO_FACIAL = "turboism.rig.advanced.auto_facial";
    private static final String OK = "ok";
    private static final String CODE = "code";
    private static final String REASON = "reason";
    private static final String AVAILABILITY = "availability";
    private static final String NATIVE_AVAILABILITY = "nativeAvailability";
    private static final String MINIMUM_VERSION = "minimumCubismVersion";
    private static final String HOST_VERSION = "cubismVersion";
    private static final String TARGET_SDK = "targetSdkVersion";
    private static final String FEATURES = "features";
    private static final String FEATURE = "feature";
    private static final String TARGET_IDS = "targetIds";
    private static final String PARAMETER_IDS = "parameterIds";
    private static final String INVALID_ARGUMENTS = "INVALID_ARGUMENTS";
    private static final String UNKNOWN_TOOL = "UNKNOWN_TOOL";
    private static final String SUCCESS = "OK";
    private static final String ARGUMENT_REASON =
            "Supply distinct, non-blank targetIds and parameterIds within the advertised bounds.";
    private static final String UNKNOWN_REASON = "The advanced rigging tool name is unknown.";
    private static final String CAPABILITY_REASON =
            "Availability describes verified MCP authoring access. nativeAvailability describes class presence on reviewed hosts. "
                    + "Minimum versions bound reviewed support, not historical feature introduction. "
                    + "A null Target SDK means the reader is unavailable or no model is active.";
    private static final String TITLE = "Inspect advanced rigging availability";
    private static final String DESCRIPTION =
            "Read reviewed native feature presence and non-interactive MCP readiness. Generator calls never open dialogs.";
    private static final int MAX_TARGETS = 256;
    private static final int MAX_PARAMETERS = 3;
    private static final int XY_PARAMETERS = 2;
    private static final int MIN_IDS = 1;
    private static final int MAX_ID_LENGTH = 4096;
    private static final Map<String, NativeCubism5MotionBridge.Feature> ACTIONS = Map.of(
            AUTO_SWAY, NativeCubism5MotionBridge.Feature.AUTO_SWAY,
            APPLY_3D_ROTATION, NativeCubism5MotionBridge.Feature.APPLY_3D_ROTATION,
            AUTO_FACIAL, NativeCubism5MotionBridge.Feature.AUTO_FACIAL);
    private static final List<String> ACTION_ARGUMENTS = List.of(TARGET_IDS, PARAMETER_IDS);
    private static final List<String> STATES =
            List.of(NativeCubism5MotionBridge.AVAILABLE, NativeCubism5MotionBridge.UNAVAILABLE);

    private final McpExecutionBridge execution;
    private final NativeCubism5MotionBridge nativeBridge;

    /** Readers must enforce host permissions and return null when the observation is unavailable. */
    McpAdvancedRiggingDomain(
            final McpExecutionBridge execution,
            final Supplier<String> hostVersion,
            final Supplier<String> targetSdkVersion) {
        this(execution, new NativeCubism5MotionBridge(hostVersion, targetSdkVersion));
    }

    McpAdvancedRiggingDomain(final McpExecutionBridge execution, final NativeCubism5MotionBridge nativeBridge) {
        this.execution = Objects.requireNonNull(execution);
        this.nativeBridge = Objects.requireNonNull(nativeBridge);
    }

    McpToolCatalog tools() {
        final List<McpRegisteredTool> registrations = new ArrayList<>();
        registrations.add(registration(CAPABILITIES, null));
        ACTIONS.forEach((name, feature) -> registrations.add(registration(name, feature)));
        return McpToolCatalog.of(List.copyOf(registrations));
    }

    private McpRegisteredTool registration(final String name, final NativeCubism5MotionBridge.Feature feature) {
        return McpRegisteredTool.typed(
                immutableMap(
                        entry("name", name),
                        entry("title", TITLE),
                        entry("description", DESCRIPTION),
                        entry("inputSchema", inputSchema(feature)),
                        entry("outputSchema", outputSchema(feature == null)),
                        entry("annotations", Map.of("readOnlyHint", feature == null, "destructiveHint", false))),
                feature == null ? McpOperationEffect.READ : McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.UI_THREAD,
                false,
                execution,
                arguments -> call(name, arguments));
    }

    Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        final NativeCubism5MotionBridge.Feature feature = ACTIONS.get(name);
        final boolean capabilities = CAPABILITIES.equals(name);
        if (!capabilities && feature == null) {
            return envelope(actionFailure(null, UNKNOWN_TOOL, UNKNOWN_REASON));
        }
        if (!validArguments(arguments, feature)) {
            return envelope(
                    capabilities
                            ? capabilityFailure(INVALID_ARGUMENTS, ARGUMENT_REASON)
                            : actionFailure(feature, INVALID_ARGUMENTS, ARGUMENT_REASON));
        }
        if (!capabilities) {
            final var observation = nativeBridge.observe(feature, nativeBridge.version());
            return envelope(actionFailure(feature, NativeCubism5MotionBridge.UNAVAILABLE, observation.reason()));
        }
        final String version = nativeBridge.version();
        final Map<String, Object> features = new LinkedHashMap<>();
        for (var candidate : NativeCubism5MotionBridge.Feature.values()) {
            final var observation = nativeBridge.observe(candidate, version);
            features.put(
                    candidate.id,
                    Map.of(
                            AVAILABILITY, observation.availability(),
                            NATIVE_AVAILABILITY, observation.nativeAvailability(),
                            MINIMUM_VERSION, candidate.minimumVersion,
                            REASON, observation.reason()));
        }
        return envelope(immutableMap(
                entry(OK, true),
                entry(CODE, SUCCESS),
                entry(REASON, CAPABILITY_REASON),
                entry(HOST_VERSION, version),
                entry(TARGET_SDK, nativeBridge.targetSdk()),
                entry(FEATURES, features)));
    }

    private static boolean validArguments(
            final Map<String, Object> arguments, final NativeCubism5MotionBridge.Feature feature) {
        if (feature == null) return arguments == null || arguments.isEmpty();
        if (arguments == null || !arguments.keySet().equals(java.util.Set.copyOf(ACTION_ARGUMENTS))) return false;
        final boolean rotation = feature == NativeCubism5MotionBridge.Feature.APPLY_3D_ROTATION;
        return validIds(arguments.get(TARGET_IDS), MIN_IDS, MAX_TARGETS)
                && validIds(
                        arguments.get(PARAMETER_IDS),
                        rotation ? XY_PARAMETERS : MIN_IDS,
                        rotation ? XY_PARAMETERS : MAX_PARAMETERS);
    }

    private static boolean validIds(final Object value, final int minimum, final int maximum) {
        if (!(value instanceof List<?> ids) || ids.size() < minimum || ids.size() > maximum) return false;
        try {
            for (Object id : ids) McpDomainSupport.text(id, MAX_ID_LENGTH);
            return ids.stream().distinct().count() == ids.size();
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    private static Map<String, Object> actionFailure(
            final NativeCubism5MotionBridge.Feature feature, final String code, final String reason) {
        return immutableMap(
                entry(OK, false),
                entry(CODE, code),
                entry(FEATURE, feature == null ? null : feature.id),
                entry(AVAILABILITY, NativeCubism5MotionBridge.UNAVAILABLE),
                entry(REASON, reason));
    }

    private static Map<String, Object> capabilityFailure(final String code, final String reason) {
        return immutableMap(
                entry(OK, false),
                entry(CODE, code),
                entry(REASON, reason),
                entry(HOST_VERSION, null),
                entry(TARGET_SDK, null),
                entry(FEATURES, null));
    }

    private static Map<String, Object> inputSchema(final NativeCubism5MotionBridge.Feature feature) {
        if (feature == null) return object(Map.of());
        final boolean rotation = feature == NativeCubism5MotionBridge.Feature.APPLY_3D_ROTATION;
        final Map<String, Object> parameters = immutableMap(
                entry("type", "array"),
                entry("items", id()),
                entry("uniqueItems", true),
                entry("minItems", rotation ? XY_PARAMETERS : MIN_IDS),
                entry("maxItems", rotation ? XY_PARAMETERS : MAX_PARAMETERS));
        return object(Map.of(
                TARGET_IDS,
                immutableMap(
                        entry("type", "array"),
                        entry("items", id()),
                        entry("uniqueItems", true),
                        entry("minItems", MIN_IDS),
                        entry("maxItems", MAX_TARGETS)),
                PARAMETER_IDS,
                parameters));
    }

    private static Map<String, Object> outputSchema(final boolean capabilities) {
        if (!capabilities)
            return object(Map.of(
                    OK,
                    booleanSchema(),
                    CODE,
                    stringSchema(),
                    FEATURE,
                    nullableString(),
                    AVAILABILITY,
                    enumSchema(STATES),
                    REASON,
                    stringSchema()));
        final Map<String, Object> feature = object(Map.of(
                AVAILABILITY,
                enumSchema(STATES),
                NATIVE_AVAILABILITY,
                enumSchema(STATES),
                MINIMUM_VERSION,
                stringSchema(),
                REASON,
                stringSchema()));
        final Map<String, Object> features = new LinkedHashMap<>();
        for (var candidate : NativeCubism5MotionBridge.Feature.values()) features.put(candidate.id, feature);
        return object(Map.of(
                OK,
                booleanSchema(),
                CODE,
                stringSchema(),
                REASON,
                stringSchema(),
                HOST_VERSION,
                nullableString(),
                TARGET_SDK,
                nullableString(),
                FEATURES,
                nullable(object(features))));
    }
}
