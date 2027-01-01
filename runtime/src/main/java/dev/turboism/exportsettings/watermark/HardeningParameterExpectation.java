package dev.turboism.exportsettings.watermark;

import java.util.List;
import java.util.Objects;

/**
 * Expected evaluable contract of one parameter in a staged {@code .moc3} artifact.
 *
 * <p>Shared between hardening (which may remap internal physics parameter IDs) and staging
 * validation (which verifies every expected parameter's range, default, repeat flag, and baked
 * key positions against the Core-loaded model).</p>
 *
 * @param id the parameter ID
 * @param minimumValue the minimum value
 * @param maximumValue the maximum value
 * @param defaultValue the default value
 * @param repeat whether repeat is enabled
 * @param keys the baked key positions
 */
public record HardeningParameterExpectation(
        String id, float minimumValue, float maximumValue, float defaultValue, Boolean repeat, List<Float> keys) {

    /**
     * Creates a new {@code HardeningParameterExpectation} instance.
     *
     * @param id the parameter ID
     * @param minimumValue the minimum value
     * @param maximumValue the maximum value
     * @param defaultValue the default value
     * @param repeat whether repeat is enabled
     * @param keys the baked key positions
     */
    public HardeningParameterExpectation {
        id = Objects.requireNonNull(id, "id");
        keys = keys == null ? List.of() : List.copyOf(keys);
    }
}
