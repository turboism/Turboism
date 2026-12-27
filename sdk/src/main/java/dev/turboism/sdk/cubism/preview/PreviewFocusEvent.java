package dev.turboism.sdk.cubism.preview;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed focus and lifecycle notification emitted by {@link PreviewFrameService} whenever the
 * focused preview surface changes or no preview remains available.
 *
 * <p>{@link Kind#FOCUSED} always carries the resolved {@link PreviewFrameSource} scoped to the
 * subscribing plugin; {@link Kind#CLEARED} always carries an empty source.</p>
 *
 * @param kind the transition kind, never {@code null}
 * @param source the focused preview source when {@link Kind#FOCUSED}, empty when {@link Kind#CLEARED}
 */
@CubismEditor(from = "5.0.00")
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record PreviewFocusEvent(Kind kind, Optional<PreviewFrameSource> source) implements TurboismEvent {

    /** Focus and lifecycle transition kind for a preview surface. */
    public enum Kind {
        /** A preview surface is now focused (or became the active preview surface). */
        FOCUSED,
        /** No preview surface remains focused or displayable. */
        CLEARED
    }

    /**
     * Validates that {@code kind} and {@code source} are consistent and non-null.
     *
     * @param kind the transition kind, never {@code null}
     * @param source the focused preview source when {@link Kind#FOCUSED}, empty when {@link Kind#CLEARED}
     */
    public PreviewFocusEvent {
        kind = Objects.requireNonNull(kind, "kind");
        source = Objects.requireNonNull(source, "source");
        if (kind == Kind.FOCUSED && source.isEmpty()) {
            throw new IllegalArgumentException("FOCUSED preview event must carry a source");
        }
        if (kind == Kind.CLEARED && source.isPresent()) {
            throw new IllegalArgumentException("CLEARED preview event must not carry a source");
        }
    }

    /**
     * Creates a {@link Kind#FOCUSED} event for {@code source}.
     *
     * @param source the focused preview surface source, never {@code null}
     * @return the focused event
     */
    public static PreviewFocusEvent focused(final PreviewFrameSource source) {
        return new PreviewFocusEvent(Kind.FOCUSED, Optional.of(Objects.requireNonNull(source, "source")));
    }

    /**
     * Creates a {@link Kind#CLEARED} event announcing that no preview surface is active.
     *
     * @return the cleared event
     */
    public static PreviewFocusEvent cleared() {
        return new PreviewFocusEvent(Kind.CLEARED, Optional.empty());
    }
}
