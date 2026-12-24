package dev.turboism.sdk.cubism.psd;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Result of opening or stopping a PSD handle, with a runtime-sanitized diagnostic.
 * OPENED means the default application launch was accepted, not that the editor finished loading.
 * STOPPED means owned work has settled; it does not imply deletion of any file.
 *
 * @param status the status
 * @param diagnostic the diagnostic
 */
@CubismEditor
public record PsdFileOperationResult(Status status, String diagnostic) {
    /**
     * Creates a new {@code PsdFileOperationResult} instance.
     *
     * @param status the status
     * @param diagnostic the diagnostic
     */
    public PsdFileOperationResult {
        status = Objects.requireNonNull(status, "status");
        diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    /** Outcome of one authorized file-handle operation. */
    @CubismEditor
    public enum Status {
        /** Opened option. */
        OPENED,
        /** Stopped option. */
        STOPPED,
        /** Unavailable option. */
        UNAVAILABLE,
        /** Rejected option. */
        REJECTED,
        /** Failed option. */
        FAILED
    }
}
