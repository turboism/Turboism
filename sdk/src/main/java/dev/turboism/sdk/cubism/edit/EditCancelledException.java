package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Thrown when an edit operation cannot run because the session was cancelled.
 *
 * <p>The {@link #source()} records who cancelled the session so plugins can distinguish a user
 * cancelling the modal dialog from a host-forced teardown or their own earlier {@code cancel()}.
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public final class EditCancelledException extends EditSessionException {
    /** Stable diagnostic code carried by every cancellation failure. */
    public static final String CODE = "cubism.edit.cancelled";

    /** Serialized cancellation source. */
    private final CancelSource source;

    /**
     * Creates a cancellation failure recording who cancelled the session.
     *
     * @param source the source
     */
    public EditCancelledException(final CancelSource source) {
        super(CODE, "Cubism edit session was cancelled by " + Objects.requireNonNull(source, "source"));
        this.source = source;
    }

    /**
     * Creates a cancellation failure with a more specific diagnostic code.
     *
     * @param code the code
     * @param message the detail message
     * @param source the source
     */
    public EditCancelledException(final String code, final String message, final CancelSource source) {
        super(code, message);
        this.source = Objects.requireNonNull(source, "source");
    }

    /**
     * Returns who cancelled the session, never {@code null}.
     *
     * @return the source
     */
    public CancelSource source() {
        return source;
    }
}
