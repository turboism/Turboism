package dev.turboism.sdk.cubism.hook;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Parameter;

/**
 * Override-based lifecycle hooks for Cubism parameters.
 *
 * @deprecated Subscribe to {@link dev.turboism.sdk.cubism.event.ParameterValueEvent} via
 *     {@code EventBus} instead.
 */
@Deprecated(since = "0.70.20", forRemoval = false)
@CubismEditor
public interface ParameterHooks {

    /**
     * Runs before a parameter value write; the returned value is passed to the next hook and the
     * final value is sent to the native call.
     *
     * @param parameter the parameter
     * @param value the value
     * @return the before set parameter value
     */
    @CubismEditor(from = "5.0.00")
    default float beforeSetParameterValue(final Parameter parameter, final float value) {
        return value;
    }

    /**
     * Runs only when the parameter value actually changed.
     *
     * @param parameter the parameter
     * @param oldValue the old value
     * @param newValue the new value
     */
    @CubismEditor(from = "5.0.00")
    default void onParameterValueChanged(final Parameter parameter, final float oldValue, final float newValue) {}

    /**
     * Runs after the value write completed with the value that was applied.
     *
     * @param parameter the parameter
     * @param value the value
     */
    @CubismEditor(from = "5.0.00")
    default void afterSetParameterValue(final Parameter parameter, final float value) {}
}
