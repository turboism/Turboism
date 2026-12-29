package dev.turboism.plugin.rotationchainikfk.ui;

import dev.turboism.sdk.action.UiActionEvent;
import java.util.Optional;

/** Helpers for extracting typed values from UI action events. */
public final class RotationChainActionValues {

    private RotationChainActionValues() {}

    /**
     * Extracts a boolean toggle value from {@code event}, if present.
     *
     * @param event UI action event
     * @return toggle value when present
     */
    public static Optional<Boolean> extractToggle(final Optional<UiActionEvent> event) {
        return event.map(UiActionEvent::value)
                .filter(UiActionEvent.ToggleValue.class::isInstance)
                .map(v -> ((UiActionEvent.ToggleValue) v).value());
    }

    /**
     * Extracts a string selection value from {@code event}, if present.
     *
     * @param event UI action event
     * @return selection value when present
     */
    public static Optional<String> extractSelection(final Optional<UiActionEvent> event) {
        return event.map(UiActionEvent::value)
                .filter(UiActionEvent.SelectionValue.class::isInstance)
                .map(v -> ((UiActionEvent.SelectionValue) v).value());
    }

    /**
     * Extracts a string text value from {@code event}, if present.
     *
     * @param event UI action event
     * @return text value when present
     */
    public static Optional<String> extractText(final Optional<UiActionEvent> event) {
        return event.map(UiActionEvent::value)
                .filter(UiActionEvent.TextValue.class::isInstance)
                .map(v -> ((UiActionEvent.TextValue) v).value());
    }

    /**
     * Parses a finite float from {@code raw}.
     *
     * @param raw raw string input
     * @return parsed finite float when valid
     */
    public static Optional<Float> parseFloat(final String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            final float parsed = Float.parseFloat(raw.trim());
            return Float.isFinite(parsed) ? Optional.of(parsed) : Optional.empty();
        } catch (final NumberFormatException ex) {
            return Optional.empty();
        }
    }
}
