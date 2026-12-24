package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Native extended interpolation diagnostics for one parameter binding or BlendShape morph target.
 *
 * <p>Preserves source and binary compatibility with {@link ParameterInterpolation} by exposing
 * host-reported illegal state, enabled state, and generated extended key values additively.</p>
 *
 * @param settings the configured interpolation settings
 * @param enabled whether extended interpolation is active for this parameter on the target object
 * @param illegal whether the host marks this parameter's extended interpolation setting as illegal
 * @param containsIllegal whether the target object's extended interpolation state contains any illegal setting
 * @param extendedKeys generated extended interpolation key values reported by the host, in host order
 */
@CubismEditor(from = "5.0.00")
public record ParameterInterpolationDiagnostics(
        ParameterInterpolation settings,
        boolean enabled,
        boolean illegal,
        boolean containsIllegal,
        List<Float> extendedKeys) {
    /**
     * Validates and defensively copies the diagnostic snapshot.
     *
     * @param settings the configured interpolation settings
     * @param enabled whether extended interpolation is active
     * @param illegal whether this parameter's extended interpolation setting is illegal
     * @param containsIllegal whether the target object contains any illegal extended interpolation setting
     * @param extendedKeys generated extended interpolation key values
     */
    public ParameterInterpolationDiagnostics {
        Objects.requireNonNull(settings, "settings");
        extendedKeys = List.copyOf(Objects.requireNonNull(extendedKeys, "extendedKeys"));
        for (Float key : extendedKeys) {
            if (key == null || !Float.isFinite(key)) {
                throw new IllegalArgumentException("extendedKeys must contain only finite values");
            }
        }
    }
}
