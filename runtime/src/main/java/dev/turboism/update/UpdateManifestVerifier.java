package dev.turboism.update;

import dev.turboism.delivery.crypto.DetachedEd25519Envelope;
import dev.turboism.delivery.crypto.DetachedEd25519Verifier;
import dev.turboism.delivery.crypto.Ed25519PublicKeys;
import dev.turboism.internal.core.CoreUpdateService;
import java.io.IOException;
import java.security.PublicKey;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Cryptographic and release identity verifier for in-Cubism framework update manifests.
 */
public final class UpdateManifestVerifier {

    /** Signature format. */
    public static final String SIGNATURE_FORMAT = "turboism-update-manifest-sig-v1";
    /** Signature schema version. */
    public static final int SIGNATURE_SCHEMA_VERSION = 1;
    /** Max envelope bytes. */
    public static final int MAX_ENVELOPE_BYTES = DetachedEd25519Envelope.DEFAULT_MAX_ENVELOPE_BYTES; // 16 KiB
    /** Ed25519 signature bytes. */
    public static final int ED25519_SIGNATURE_BYTES = DetachedEd25519Envelope.SIGNATURE_BYTES;

    private static final DetachedEd25519Verifier.Spec ENVELOPE_SPEC = new DetachedEd25519Verifier.Spec(
            SIGNATURE_FORMAT, SIGNATURE_SCHEMA_VERSION, "manifestSha256", MAX_ENVELOPE_BYTES, 64, true, false);

    private static final DetachedEd25519Verifier.FailureFactory<UpdateManifestVerificationException> FAILURES =
            UpdateManifestVerifier::mapFailure;

    private final Map<String, PublicKey> trustedKeys;
    private final Set<String> revokedKeys;

    /**
     * Creates a new {@code UpdateManifestVerifier} instance.
     *
     * @param trustedKeys the trusted keys
     */
    public UpdateManifestVerifier(final Map<String, PublicKey> trustedKeys) {
        this(trustedKeys, Set.of());
    }

    /**
     * Historical keys may remain trusted across rotation; explicit revocation overrides trust.
     *
     * @param trustedKeys the trusted keys
     * @param revokedKeys the revoked keys
     */
    public UpdateManifestVerifier(final Map<String, PublicKey> trustedKeys, final Set<String> revokedKeys) {
        this.revokedKeys = Set.copyOf(revokedKeys);
        this.trustedKeys = Map.copyOf(Objects.requireNonNull(trustedKeys, "trustedKeys"));
        if (this.trustedKeys.isEmpty()) {
            throw new IllegalArgumentException("trustedKeys must not be empty");
        }
    }

    /**
     * Verifies manifest bytes and detached signature envelope against trusted keys and expected context.
     *
     * @param manifestBytes the manifest bytes
     * @param signatureEnvelopeBytes the signature envelope bytes
     * @param context the context
     * @param now the now
     * @return the verify
     * @throws UpdateManifestVerificationException if an error occurs
     */
    public TrustedUpdateManifest verify(
            final byte[] manifestBytes,
            final byte[] signatureEnvelopeBytes,
            final UpdateVerificationContext context,
            final Instant now)
            throws UpdateManifestVerificationException {

        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(now, "now");
        final UpdateManifest manifest = authenticate(manifestBytes, signatureEnvelopeBytes);
        validateContextPolicy(manifest, context);
        return new TrustedUpdateManifest(
                manifest, manifest.keyId(), now, context.installedFrameworkHashes(), context.hasInstalledReceipt());
    }

    /**
     * Authenticates the exact published bytes and schema, without new-release admission.
     * This can inspect an old signed installation manifest but does not establish installation
     * ownership or bind it to a local build/root. It does not return a planner-authorizing result.
     *
     * @param manifestBytes the manifest bytes
     * @param signatureEnvelopeBytes the signature envelope bytes
     * @return the authenticate
     * @throws UpdateManifestVerificationException if an error occurs
     */
    public UpdateManifest authenticate(final byte[] manifestBytes, final byte[] signatureEnvelopeBytes)
            throws UpdateManifestVerificationException {
        Objects.requireNonNull(manifestBytes, "manifestBytes");
        Objects.requireNonNull(signatureEnvelopeBytes, "signatureEnvelopeBytes");

        // Step 0: Check manifest bytes length before hash and signature calculation
        if (manifestBytes.length == 0 || manifestBytes.length > UpdateManifest.MAX_MANIFEST_BYTES) {
            throw new UpdateManifestVerificationException(
                    "MANIFEST_SIZE_INVALID", "Manifest bytes size outside bounds: " + manifestBytes.length);
        }

        // Step 1: Parse and validate detached signature envelope
        final DetachedEd25519Envelope envelope =
                DetachedEd25519Verifier.parseEnvelope(signatureEnvelopeBytes, ENVELOPE_SPEC, FAILURES);

        // Step 2: Check algorithm and keyId against the isolated framework update trust store
        if (!Ed25519PublicKeys.ALGORITHM_ED25519.equals(envelope.algorithm())) {
            throw new UpdateManifestVerificationException(
                    "UNSUPPORTED_ALGORITHM", "Unsupported signature algorithm: " + envelope.algorithm());
        }
        if (revokedKeys.contains(envelope.keyId())) {
            throw new UpdateManifestVerificationException("REVOKED_KEY", "Signing key is revoked");
        }
        final PublicKey publicKey = trustedKeys.get(envelope.keyId());
        if (publicKey == null) {
            throw new UpdateManifestVerificationException(
                    "UNKNOWN_KEY", "Signing keyId is not recognized or trusted: " + envelope.keyId());
        }

        // Steps 3-4: Constant-time SHA-256 pre-check and Ed25519 verification over exact manifest bytes
        DetachedEd25519Verifier.verifyPayload(manifestBytes, envelope, publicKey, FAILURES);

        // Step 5: Strict manifest JSON parse
        final UpdateManifest manifest;
        try {
            manifest = UpdateManifest.parse(manifestBytes);
        } catch (IOException | IllegalArgumentException parseError) {
            throw new UpdateManifestVerificationException(
                    "MALFORMED_MANIFEST", "Failed to strictly parse manifest: " + parseError.getMessage(), parseError);
        }

        // Step 6: Verify keyId consistency between envelope and manifest body
        if (!manifest.keyId().equals(envelope.keyId())) {
            throw new UpdateManifestVerificationException(
                    "KEY_ID_MISMATCH",
                    "Key ID in manifest (" + manifest.keyId() + ") does not match envelope (" + envelope.keyId() + ")");
        }

        return manifest;
    }

    private static UpdateManifestVerificationException mapFailure(
            final DetachedEd25519Verifier.FailureKind kind, final String message, final Throwable cause) {
        final String code =
                switch (kind) {
                    case ENVELOPE_SIZE_INVALID -> "ENVELOPE_SIZE_INVALID";
                    case MALFORMED_ENVELOPE -> "MALFORMED_ENVELOPE";
                    case MISSING_ENVELOPE_FIELD -> "MISSING_ENVELOPE_FIELD";
                    case UNSUPPORTED_FORMAT -> "UNSUPPORTED_FORMAT";
                    case UNSUPPORTED_SCHEMA_VERSION -> "UNSUPPORTED_SCHEMA_VERSION";
                    case UNSUPPORTED_ALGORITHM -> "UNSUPPORTED_ALGORITHM";
                    case INVALID_KEY_ID -> "INVALID_KEY_ID";
                    case INVALID_HASH -> "INVALID_HASH";
                    case INVALID_SIGNATURE -> "INVALID_SIGNATURE";
                    case INVALID_SIGNATURE_BASE64 -> "INVALID_SIGNATURE_BASE64";
                    case INVALID_SIGNATURE_LENGTH -> "INVALID_SIGNATURE_LENGTH";
                    case PAYLOAD_HASH_MISMATCH -> "MANIFEST_HASH_MISMATCH";
                    case SIGNATURE_INVALID -> "SIGNATURE_INVALID";
                };
        return cause == null
                ? new UpdateManifestVerificationException(code, message)
                : new UpdateManifestVerificationException(code, message, cause);
    }

    private static void validateContextPolicy(final UpdateManifest manifest, final UpdateVerificationContext context)
            throws UpdateManifestVerificationException {

        // Exact expected release identity matching
        if (!manifest.version().equals(context.expectedVersion())) {
            throw new UpdateManifestVerificationException(
                    "VERSION_MISMATCH",
                    "Manifest version (" + manifest.version() + ") does not match expected ("
                            + context.expectedVersion() + ")");
        }
        if (!manifest.channel().equals(context.expectedChannel())) {
            throw new UpdateManifestVerificationException(
                    "CHANNEL_MISMATCH",
                    "Manifest channel (" + manifest.channel() + ") does not match expected ("
                            + context.expectedChannel() + ")");
        }
        if (manifest.buildNumber() != context.expectedBuildNumber()) {
            throw new UpdateManifestVerificationException(
                    "BUILD_NUMBER_MISMATCH",
                    "Manifest buildNumber (" + manifest.buildNumber() + ") does not match expected ("
                            + context.expectedBuildNumber() + ")");
        }
        if (!manifest.sourceRevision().equals(context.expectedSourceRevision())) {
            throw new UpdateManifestVerificationException(
                    "SOURCE_REVISION_MISMATCH",
                    "Manifest sourceRevision (" + manifest.sourceRevision() + ") does not match expected ("
                            + context.expectedSourceRevision() + ")");
        }

        // Reject replay/downgrade independently of the expected identity (which can itself be old).
        final InstalledBuild installed = context.installedBuild();
        if (installed.version().isEmpty()) {
            throw new UpdateManifestVerificationException("INSTALLED_IDENTITY_UNKNOWN", "Installed version is unknown");
        }
        if (!installed.channel().equals(manifest.channel())) {
            if (!context.allowChannelSwitch() || !CoreUpdateService.isSelectableChannel(manifest.channel())) {
                throw new UpdateManifestVerificationException(
                        "INSTALLED_CHANNEL_MISMATCH", "Cross-channel update not admitted");
            }
        }
        final int versionOrder = UpdateVersion.parseInstalled(manifest.version())
                .compareTo(installed.version().orElseThrow());
        if (installed.buildNumber().isPresent()) {
            if (manifest.buildNumber() <= installed.buildNumber().getAsLong()) {
                // Equal builds are rejected even if version or source differs: never reinterpret an identity.
                throw new UpdateManifestVerificationException("BUILD_NOT_NEWER", "Target build must be strictly newer");
            }
        } else if (!installed.channel().equals(manifest.channel()) && !installed.localBuild()) {
            throw new UpdateManifestVerificationException(
                    "INSTALLED_IDENTITY_UNKNOWN", "Cross-channel update requires an installed build number");
        } else if (versionOrder <= 0) {
            throw new UpdateManifestVerificationException(
                    "VERSION_NOT_NEWER", "Historical install requires newer numeric version");
        }

        // Semantic check: minimumUpdaterVersion <= currentUpdaterVersion
        final UpdateVersion minUpdater;
        final UpdateVersion currentUpdater;
        try {
            minUpdater = UpdateVersion.parseInstalled(manifest.minimumUpdaterVersion());
            currentUpdater = UpdateVersion.parseInstalled(context.currentUpdaterVersion());
        } catch (IllegalArgumentException e) {
            throw new UpdateManifestVerificationException(
                    "MALFORMED_VERSION", "Failed to semantically parse updater version: " + e.getMessage(), e);
        }
        if (currentUpdater.compareTo(minUpdater) < 0) {
            throw new UpdateManifestVerificationException(
                    "UPDATER_VERSION_TOO_OLD",
                    "Current updater version (" + context.currentUpdaterVersion()
                            + ") is older than manifest requirement (" + manifest.minimumUpdaterVersion() + ")");
        }

        // This slice admits only the concrete Windows x64 contract. 'all' is not a bypass.
        if (!"windows-x64".equals(manifest.targetPlatform())
                || !manifest.targetPlatform().equals(context.supportedPlatform())) {
            throw new UpdateManifestVerificationException(
                    "PLATFORM_UNSUPPORTED", "Target and supported platform must be windows-x64");
        }
    }

    /**
     * Verification refusal carrying a stable machine-readable code.
     *
     * <p>The code identifies the exact gate that refused (for example {@code SIGNATURE_INVALID},
     * {@code UPDATER_VERSION_TOO_OLD} or {@code VERSION_DOWNGRADE}) so callers and diagnostics never have to
     * parse the message text.</p>
     */
    public static final class UpdateManifestVerificationException extends Exception {
        /** Error code. */
        private final String errorCode;

        /**
         * Creates a new {@code UpdateManifestVerificationException} instance.
         *
         * @param errorCode the error code
         * @param message the message
         */
        public UpdateManifestVerificationException(final String errorCode, final String message) {
            super(errorCode + ": " + message);
            this.errorCode = errorCode;
        }

        /**
         * Creates a new {@code UpdateManifestVerificationException} instance.
         *
         * @param errorCode the error code
         * @param message the message
         * @param cause the cause
         */
        public UpdateManifestVerificationException(
                final String errorCode, final String message, final Throwable cause) {
            super(errorCode + ": " + message, cause);
            this.errorCode = errorCode;
        }

        /**
         * Returns the stable verification code of this refusal.
         *
         * @return the machine-readable code recorded when the refusal was raised
         */
        public String errorCode() {
            return errorCode;
        }
    }
}
