package dev.turboism.sdk.ui.settings;

/**
 * Validates a proposed settings value before the runtime updates the visible control.
 *
 * @param <T> the value type
 */
@FunctionalInterface
public interface SettingsChangeValidator<T> {

    /**
     * Decides whether the control may move from {@code currentValue} to {@code proposedValue}.
     *
     * @param currentValue the current value
     * @param proposedValue the proposed value
     * @return the validate
     */
    SettingsChangeDecision validate(T currentValue, T proposedValue);

    /**
     * Returns a validator that allows every change.
     *
     * @param <T> the value type
     * @return the accept all
     */
    static <T> SettingsChangeValidator<T> acceptAll() {
        return (current, proposed) -> SettingsChangeDecision.allow();
    }
}
