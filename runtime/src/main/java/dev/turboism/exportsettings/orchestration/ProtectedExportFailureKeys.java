package dev.turboism.exportsettings.orchestration;

/**
 * Bounded failure identity keys shared between {@code dev.turboism.exportsettings} and its
 * staged orchestration coordinators.
 */
public final class ProtectedExportFailureKeys {

    /** Session was not admitted before arming or lost admission before execution. */
    public static final String NOT_ADMITTED_KEY = "protected-export.not-admitted";

    /** Preflight validation or planner admission failed. */
    public static final String PREFLIGHT_FAILED_KEY = "protected-export.preflight-failed";

    /** Disposable copy serialization, opening, or identity binding failed. */
    public static final String BIND_FAILED_KEY = "protected-export.bind-failed";

    /** Deformer flattening failed on the disposable copy. */
    public static final String FLATTEN_FAILED_KEY = "protected-export.flatten-failed";

    /** ArtMesh or settings identity obfuscation failed on the disposable copy. */
    public static final String OBFUSCATE_FAILED_KEY = "protected-export.obfuscation-failed";

    /** Capturing a sampled behavior snapshot on the disposable copy failed. */
    public static final String BEHAVIOR_CAPTURE_FAILED_KEY = "protected-export.behavior-capture-failed";

    /** Flattened or obfuscated behavior drifted beyond the allowed threshold. */
    public static final String BEHAVIOR_MISMATCH_KEY = "protected-export.behavior-mismatch";

    /** Export was cancelled by the user or aborted before completion. */
    public static final String EXPORT_CANCELLED_KEY = "protected-export.export-cancelled";

    /** Native export invocation or staging failed. */
    public static final String EXPORT_FAILED_KEY = "protected-export.export-failed";

    /** Session admission was revoked while an export was in progress. */
    public static final String REVOKED_KEY = "protected-export.revoked";

    /** Native export callback did not arrive within the configured timeout. */
    public static final String EXPORT_TIMEOUT_KEY = "protected-export.export-timeout";

    /** Post-export artifact hardening or watermarking failed before validation. */
    public static final String HARDEN_FAILED_KEY = "protected-export.hardening-failed";

    /** Staged output validation failed. */
    public static final String VALIDATION_FAILED_KEY = "protected-export.validation-failed";

    /** Restoring the original authoring document or closing the disposable copy failed. */
    public static final String RESTORE_FAILED_KEY = "protected-export.restore-failed";

    /** Publishing validated artifacts to the user's destination failed. */
    public static final String PUBLISH_FAILED_KEY = "protected-export.publish-failed";

    private ProtectedExportFailureKeys() {}
}
