package dev.turboism.adapter.cubism.editor.physics.simulator;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Pure conversion helpers for Physics Simulator cursor tracking axes and host GUID strings. */
public final class PhysicsSimulatorWindowSupport {

    private static final String AXIS_NONE = "NONE";
    private static final String AXIS_X = "X";
    private static final String AXIS_Y = "Y";
    private static final String AXIS_X_REVERSED = "X_R";
    private static final String AXIS_Y_REVERSED = "Y_R";

    private PhysicsSimulatorWindowSupport() {}

    /**
     * Converts a host {@code TrackCursorType} enum constant into an SDK {@link PhysicsSimulatorService.CursorAxis}.
     *
     * @param rawType host enum value, or {@code null}
     * @return mapped SDK cursor axis
     */
    public static PhysicsSimulatorService.CursorAxis axisOf(final Object rawType) {
        if (!(rawType instanceof Enum<?> value)) {
            return PhysicsSimulatorService.CursorAxis.NONE;
        }
        return switch (value.name()) {
            case AXIS_X -> PhysicsSimulatorService.CursorAxis.X;
            case AXIS_Y -> PhysicsSimulatorService.CursorAxis.Y;
            case AXIS_X_REVERSED -> PhysicsSimulatorService.CursorAxis.X_REVERSED;
            case AXIS_Y_REVERSED -> PhysicsSimulatorService.CursorAxis.Y_REVERSED;
            default -> PhysicsSimulatorService.CursorAxis.NONE;
        };
    }

    /**
     * Resolves the host {@code TrackCursorType} enum constant for an SDK {@link PhysicsSimulatorService.CursorAxis}.
     *
     * @param enumClass host {@code TrackCursorType} enum class
     * @param axis SDK cursor axis
     * @return host enum constant
     */
    public static Object trackCursorType(final Class<?> enumClass, final PhysicsSimulatorService.CursorAxis axis) {
        final String constant =
                switch (axis) {
                    case X -> AXIS_X;
                    case Y -> AXIS_Y;
                    case X_REVERSED -> AXIS_X_REVERSED;
                    case Y_REVERSED -> AXIS_Y_REVERSED;
                    default -> AXIS_NONE;
                };
        // Host TrackCursorType enum is resolved reflectively for Enum.valueOf lookup.
        @SuppressWarnings({"rawtypes", "unchecked"})
        final Object resolved = Enum.valueOf((Class<? extends Enum>) enumClass, constant.toUpperCase(Locale.ROOT));
        return resolved;
    }

    /**
     * Formats a host GUID object as its UUID string when available, falling back to {@code toString()}.
     *
     * @param rawGuid host GUID instance, or {@code null}
     * @param uuidGetter zero-arg getter method name for UUID text
     * @return GUID text or empty string when null
     */
    public static String guidText(final Object rawGuid, final String uuidGetter) {
        if (rawGuid == null) {
            return "";
        }
        final Object value = HostHandleBinder.tryInvokeZeroArg(rawGuid, uuidGetter);
        if (value instanceof String text) {
            return text;
        }
        return rawGuid.toString();
    }

    /**
     * Converts a host list object into a list of non-null strings.
     *
     * @param value raw host list object, or {@code null}
     * @return converted list of strings, or empty list when not a list
     */
    public static List<String> strings(final Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        final List<String> result = new ArrayList<>(list.size());
        for (final Object item : list) {
            result.add(item == null ? "" : item.toString());
        }
        return result;
    }

    /**
     * Converts a host map of warning lists into a {@code Map<String, List<String>>}.
     *
     * @param value raw host map object, or {@code null}
     * @return converted map of warning strings, or empty map when not a map
     */
    public static Map<String, List<String>> warningMap(final Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        final Map<String, List<String>> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            result.put(String.valueOf(entry.getKey()), strings(entry.getValue()));
        }
        return result;
    }
}
