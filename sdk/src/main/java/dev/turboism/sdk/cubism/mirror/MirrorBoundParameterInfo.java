package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Snapshot of one model parameter and its optional key binding state on a target object.
 *
 * @param parameterId user-visible parameter identifier
 * @param parameterGuid native parameter GUID string
 * @param name display name
 * @param minValue minimum range bound
 * @param defaultValue default rest value
 * @param maxValue maximum range bound
 * @param blendShape whether the parameter is a BlendShape parameter
 * @param keyValues bound keyform values on the inspected object (empty if unbound)
 */
@CubismEditor
public record MirrorBoundParameterInfo(
        String parameterId,
        String parameterGuid,
        String name,
        float minValue,
        float defaultValue,
        float maxValue,
        boolean blendShape,
        List<Float> keyValues) {
    /** Validates identifiers and copies key lists defensively. */
    public MirrorBoundParameterInfo {
        parameterId = requireText(parameterId, "parameterId");
        parameterGuid = parameterGuid == null ? "" : parameterGuid.trim();
        name = name == null || name.isBlank() ? parameterId : name.trim();
        keyValues = List.copyOf(Objects.requireNonNull(keyValues, "keyValues"));
    }

    private static String requireText(final String value, final String fieldName) {
        Objects.requireNonNull(value, fieldName);
        final String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return trimmed;
    }
}
