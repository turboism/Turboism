package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/** Stable failure classification for model-object automation. */
@CubismEditor
public final class ModelObjectOperationException extends RuntimeException {

    /** Stable failure classification callers should branch on instead of parsing messages. */
    public enum Code {
        /** Unavailable option. */
        UNAVAILABLE,
        /** Not found option. */
        NOT_FOUND,
        /** Conflict option. */
        CONFLICT,
        /** Invalid request option. */
        INVALID_REQUEST,
        /** Stale option. */
        STALE,
        /** Committed option. */
        COMMITTED,
        /** Failed option. */
        FAILED
    }

    /** Serialized operation error code. */
    private final Code code;
    /** Serialized reference to any partially committed object. */
    private final java.util.Optional<ModelObjectReference> committedReference;

    /**
     * Creates a new {@code ModelObjectOperationException} instance.
     *
     * @param code the code
     * @param message the detail message
     */
    public ModelObjectOperationException(final Code code, final String message) {
        this(code, message, null, java.util.Optional.empty());
    }

    /**
     * Creates a new {@code ModelObjectOperationException} instance.
     *
     * @param code the code
     * @param message the detail message
     * @param cause the underlying cause
     */
    public ModelObjectOperationException(final Code code, final String message, final Throwable cause) {
        this(code, message, cause, java.util.Optional.empty());
    }

    /**
     * Creates a new {@code ModelObjectOperationException} instance.
     *
     * @param code the code
     * @param message the detail message
     * @param cause the underlying cause
     * @param committedReference the committed reference
     */
    public ModelObjectOperationException(
            final Code code,
            final String message,
            final Throwable cause,
            final java.util.Optional<ModelObjectReference> committedReference) {
        super(Objects.requireNonNull(message, "message"), cause);
        this.code = Objects.requireNonNull(code, "code");
        this.committedReference = Objects.requireNonNull(committedReference, "committedReference");
        if (code != Code.COMMITTED && this.committedReference.isPresent()) {
            throw new IllegalArgumentException("committedReference is only valid for COMMITTED failures");
        }
    }

    /**
     * @return the stable classification callers should branch on, in
     *     preference to parsing the message: whether the operation was
     *     unavailable, targeted something absent, conflicted, was malformed,
     *     acted on stale state, or simply failed
     */
    public Code code() {
        return code;
    }

    /**
     * @return the stable object reference captured before a committed operation's
     *     descriptor readback failed; empty for every other failure classification
     */
    public java.util.Optional<ModelObjectReference> committedReference() {
        return committedReference;
    }
}
