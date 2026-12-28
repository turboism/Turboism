package dev.turboism.ui.contribution;

import dev.turboism.internal.Requirements;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact, generation-bound admission state for one Editor UI provider family.
 *
 * @param family the family
 * @param status the status
 * @param hostGeneration the host generation
 * @param verificationEvidence the verification evidence
 * @param failureCode the failure code
 * @param diagnosticId the diagnostic id
 */
public record EditorUiProviderAdmission(
        EditorUiFamily family,
        Status status,
        long hostGeneration,
        Optional<VerificationEvidence> verificationEvidence,
        Optional<EditorUiContributionFailure.Code> failureCode,
        Optional<String> diagnosticId) {
    private static final int DIAGNOSTIC_ID_MAX_LENGTH = 128;

    /**
     * Creates a new {@code EditorUiProviderAdmission} instance.
     *
     * @param family the family
     * @param status the status
     * @param hostGeneration the host generation
     * @param verificationEvidence the verification evidence
     * @param failureCode the failure code
     * @param diagnosticId the diagnostic id
     */
    public EditorUiProviderAdmission {
        family = Objects.requireNonNull(family, "family");
        status = Objects.requireNonNull(status, "status");
        verificationEvidence = Objects.requireNonNull(verificationEvidence, "verificationEvidence");
        failureCode = Objects.requireNonNull(failureCode, "failureCode");
        diagnosticId = normalizedDiagnosticId(diagnosticId);
        if (status == Status.ADMITTED) {
            if (hostGeneration <= 0
                    || verificationEvidence.isEmpty()
                    || failureCode.isPresent()
                    || diagnosticId.isPresent()) {
                throw new IllegalArgumentException(
                        "admitted UI provider requires one positive host generation and exact evidence");
            }
        } else if (hostGeneration != 0
                || verificationEvidence.isPresent()
                || failureCode.isEmpty()
                || diagnosticId.isEmpty()) {
            throw new IllegalArgumentException(
                    "safe-mode UI provider requires one bounded diagnostic and no host evidence");
        }
    }

    /**
     * Builds a refusal for one family, naming both the failure class and a diagnostic to look up.
     *
     * @param family the family the provider would have served
     * @param failureCode why the provider is not admitted
     * @param diagnosticId stable lower-cased identifier of the diagnostic explaining the refusal;
     *     at most 128 characters matching {@code [a-z0-9][a-z0-9._-]*}
     * @return a safe-mode admission carrying no host generation and no verification evidence
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code diagnosticId} is blank or malformed
     */
    public static EditorUiProviderAdmission safeMode(
            final EditorUiFamily family,
            final EditorUiContributionFailure.Code failureCode,
            final String diagnosticId) {
        return new EditorUiProviderAdmission(
                family,
                Status.SAFE_MODE,
                0,
                Optional.empty(),
                Optional.of(Objects.requireNonNull(failureCode, "failureCode")),
                Optional.of(requireDiagnosticId(diagnosticId)));
    }

    /**
     * Builds a refusal for the default reason: the host mapping this provider needs was not
     * verified.
     *
     * @param family the family the provider would have served
     * @param diagnosticId stable lower-cased diagnostic identifier, bounded as described on
     *     {@link #safeMode(EditorUiFamily, EditorUiContributionFailure.Code, String)}
     * @return a safe-mode admission with failure code {@code MAPPING_NOT_VERIFIED}
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code diagnosticId} is blank or malformed
     */
    public static EditorUiProviderAdmission safeMode(final EditorUiFamily family, final String diagnosticId) {
        return safeMode(family, EditorUiContributionFailure.Code.MAPPING_NOT_VERIFIED, diagnosticId);
    }

    /**
     * Admits a provider for one specific host generation, backed by verification evidence.
     *
     * <p>The admission is deliberately not open-ended: it is valid only while the host snapshot
     * still reports {@code hostGeneration}, so a host restart or reload invalidates it rather than
     * silently carrying over.
     *
     * @param family the family the provider serves
     * @param hostGeneration the host generation this admission is bound to; must be positive
     * @param verificationEvidence the reviewed, hash-anchored material justifying admission
     * @return an admitted admission carrying no failure code and no diagnostic
     * @throws NullPointerException if {@code family} or {@code verificationEvidence} is {@code null}
     * @throws IllegalArgumentException if {@code hostGeneration} is not positive
     */
    public static EditorUiProviderAdmission admitted(
            final EditorUiFamily family, final long hostGeneration, final VerificationEvidence verificationEvidence) {
        return new EditorUiProviderAdmission(
                family,
                Status.ADMITTED,
                hostGeneration,
                Optional.of(Objects.requireNonNull(verificationEvidence, "verificationEvidence")),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * @return whether the provider may touch the host at all; {@code false} means safe mode, in
     *     which case {@code failureCode()} and {@code diagnosticId()} are both present
     */
    public boolean isAdmitted() {
        return status == Status.ADMITTED;
    }

    /**
     * @param generation the host generation currently reported by the host snapshot
     * @return whether this admission is both admitted and still bound to that exact generation; a
     *     stale admission must be refused rather than reused across host generations
     */
    public boolean isAdmittedTo(final long generation) {
        return isAdmitted() && hostGeneration == generation;
    }

    private static Optional<String> normalizedDiagnosticId(final Optional<String> value) {
        Objects.requireNonNull(value, "diagnosticId");
        return value.map(EditorUiProviderAdmission::requireDiagnosticId);
    }

    private static String requireDiagnosticId(final String value) {
        final String normalized = Requirements.text(value, "diagnosticId").toLowerCase(Locale.ROOT);
        if (normalized.length() > DIAGNOSTIC_ID_MAX_LENGTH || !normalized.matches("[a-z0-9][a-z0-9._-]*")) {
            throw new IllegalArgumentException("diagnosticId must be a bounded stable identifier");
        }
        return normalized;
    }

    /** Whether a provider's evidence admitted it for production use. */
    public enum Status {
        /** Not admitted: the provider may only run in safe mode. */
        SAFE_MODE,
        /** Verified evidence admitted the provider for the connected host. */
        ADMITTED
    }

    /**
     * Reviewed verification material for one exact provider implementation.
     *
     * @param hostVersion the host version
     * @param artifactSize the artifact size
     * @param artifactSha256 the artifact sha256
     * @param verificationSlice the verification slice
     */
    public record VerificationEvidence(
            String hostVersion, long artifactSize, String artifactSha256, String verificationSlice) {
        /**
         * Creates a new {@code VerificationEvidence} instance.
         *
         * @param hostVersion the host version
         * @param artifactSize the artifact size
         * @param artifactSha256 the artifact sha256
         * @param verificationSlice the verification slice
         */
        public VerificationEvidence {
            hostVersion = Requirements.text(hostVersion, "hostVersion");
            if (artifactSize < 0) {
                throw new IllegalArgumentException("artifactSize must not be negative");
            }
            artifactSha256 = requireSha256(artifactSha256, "artifactSha256");
            verificationSlice = Requirements.text(verificationSlice, "verificationSlice");
        }

        private static String requireSha256(final String value, final String name) {
            final String normalized = Requirements.text(value, name).toLowerCase(Locale.ROOT);
            if (!normalized.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(name + " must be 64 lowercase hexadecimal characters");
            }
            return normalized;
        }
    }
}
