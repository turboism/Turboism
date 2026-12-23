package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Typed read projection of a model's Eye Blink and Lip Sync parameter groups.
 *
 * <p>These groups correspond to Cubism's {@code CEffectParameterGroups} and are exported into the
 * {@code Groups} array ({@code EyeBlink} and {@code LipSync}) of {@code .model3.json}. They are
 * completely distinct from UI parameter palette folders ({@link ParameterGroup}).</p>
 */
@CubismEditor(from = "5.0.00")
public interface EffectParameterGroups {

    /**
     * Returns the ordered parameter IDs assigned to the Eye Blink group.
     *
     * @return ordered Eye Blink parameter IDs
     */
    List<ParameterId> eyeBlinkParameterIds();

    /**
     * Returns the ordered parameter IDs assigned to the Lip Sync group.
     *
     * @return ordered Lip Sync parameter IDs
     */
    List<ParameterId> lipSyncParameterIds();

    /**
     * Immutable replacement specification for a model's Eye Blink and Lip Sync parameter groups.
     *
     * @param eyeBlinkParameterIds ordered, duplicate-free parameter IDs for the Eye Blink group
     * @param lipSyncParameterIds ordered, duplicate-free parameter IDs for the Lip Sync group
     */
    @CubismEditor(from = "5.0.00")
    record DocumentSpec(List<ParameterId> eyeBlinkParameterIds, List<ParameterId> lipSyncParameterIds) {

        /**
         * Validates and defensively copies the Eye Blink and Lip Sync parameter ID lists.
         *
         * @param eyeBlinkParameterIds ordered, duplicate-free parameter IDs for the Eye Blink group
         * @param lipSyncParameterIds ordered, duplicate-free parameter IDs for the Lip Sync group
         */
        public DocumentSpec {
            eyeBlinkParameterIds = validateGroup(eyeBlinkParameterIds, "eyeBlinkParameterIds");
            lipSyncParameterIds = validateGroup(lipSyncParameterIds, "lipSyncParameterIds");
        }

        private static List<ParameterId> validateGroup(final List<ParameterId> ids, final String label) {
            Objects.requireNonNull(ids, label);
            final Set<ParameterId> seen = new LinkedHashSet<>(ids.size());
            for (final ParameterId id : ids) {
                Objects.requireNonNull(id, label + " element");
                if (!seen.add(id)) {
                    throw new IllegalArgumentException("Duplicate parameter ID in " + label + ": " + id.value());
                }
            }
            return List.copyOf(ids);
        }
    }
}
