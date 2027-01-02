package dev.turboism.delivery.crypto;

import java.util.Objects;

/**
 * Validated 6-field detached Ed25519 signature envelope parsed from strict JSON.
 *
 * @param format envelope format identifier
 * @param schemaVersion envelope schema version
 * @param algorithm signature algorithm identifier
 * @param keyId lowercase kebab-case signing key identifier
 * @param payloadSha256 lowercase 64-hex SHA-256 digest of the signed payload
 * @param signatureBytes defensive copy of the 64-byte Ed25519 signature
 */
public record DetachedEd25519Envelope(
        String format, int schemaVersion, String algorithm, String keyId, String payloadSha256, byte[] signatureBytes) {

    /** Exact byte length of a raw Ed25519 signature. */
    public static final int SIGNATURE_BYTES = 64;

    /** Exact standard Base64 character length of a 64-byte Ed25519 signature (with {@code ==} padding). */
    public static final int SIGNATURE_BASE64_LENGTH = 88;

    /** Default maximum accepted detached signature envelope size (16 KiB). */
    public static final int DEFAULT_MAX_ENVELOPE_BYTES = 16 * 1024;

    /**
     * Validates non-null envelope fields and defensively copies {@code signatureBytes}.
     *
     * @param format envelope format identifier
     * @param schemaVersion envelope schema version
     * @param algorithm signature algorithm identifier
     * @param keyId lowercase kebab-case signing key identifier
     * @param payloadSha256 lowercase 64-hex SHA-256 digest of the signed payload
     * @param signatureBytes 64-byte Ed25519 signature
     */
    public DetachedEd25519Envelope {
        format = Objects.requireNonNull(format, "format");
        algorithm = Objects.requireNonNull(algorithm, "algorithm");
        keyId = Objects.requireNonNull(keyId, "keyId");
        payloadSha256 = Objects.requireNonNull(payloadSha256, "payloadSha256");
        signatureBytes =
                Objects.requireNonNull(signatureBytes, "signatureBytes").clone();
    }

    /**
     * Returns a defensive copy of the 64-byte Ed25519 signature.
     *
     * @return copy of the signature bytes
     */
    @Override
    public byte[] signatureBytes() {
        return signatureBytes.clone();
    }
}
