package dev.turboism.pluginmanagement.update;

import dev.turboism.delivery.crypto.DetachedEd25519Envelope;
import dev.turboism.delivery.crypto.DetachedEd25519Verifier;
import dev.turboism.delivery.crypto.Ed25519PublicKeys;
import java.security.PublicKey;
import java.util.function.Function;

/**
 * Adapter bridging Plugin Directory v2 catalog verification to {@code dev.turboism.delivery.crypto}.
 */
public final class CatalogSignatureSupport {

    /** Maximum accepted detached signature envelope size (16 KiB). */
    public static final int MAX_SIGNATURE_BYTES = DetachedEd25519Envelope.DEFAULT_MAX_ENVELOPE_BYTES;

    private static final int MAX_KEY_ID_LENGTH = 100;

    /**
     * Verified cryptographic result containing the resolved signing key ID and lowercase SHA-256 hex digest.
     *
     * @param keyId signing key identifier from the envelope
     * @param catalogSha256Hex verified lowercase 64-hex SHA-256 digest of the catalog bytes
     */
    public record VerifiedSignature(String keyId, String catalogSha256Hex) {}

    /**
     * Factory creating domain-specific verification exceptions from code, message, and optional cause.
     *
     * @param <E> exception type
     */
    @FunctionalInterface
    public interface RejectionFactory<E extends Throwable> {
        /**
         * Creates a rejection exception.
         *
         * @param code stable machine-readable error code
         * @param message diagnostic message
         * @param cause optional underlying cause
         * @return exception to throw
         */
        E create(String code, String message, Throwable cause);
    }

    private CatalogSignatureSupport() {}

    /**
     * Decodes a 44-byte X.509 SPKI Ed25519 public key from PEM text.
     *
     * @param pem PEM-encoded public key
     * @return decoded Ed25519 public key
     */
    public static PublicKey decodeSpkiPem(final String pem) {
        return Ed25519PublicKeys.decodeSpkiPem(pem);
    }

    /**
     * Parses a detached catalog signature envelope, resolves its trusted key via {@code keyResolver},
     * checks {@code catalogBytes} size bounds, and verifies SHA-256 + Ed25519 over {@code catalogBytes}.
     *
     * @param catalogBytes identity-encoded {@code catalog.json} bytes
     * @param sigBytes identity-encoded {@code catalog.json.sig} bytes
     * @param signatureFormat expected envelope format string
     * @param schemaVersion expected envelope schema version
     * @param maxCatalogBytes maximum permitted catalog payload size
     * @param keyResolver resolves and authorizes the trusted {@link PublicKey} for an envelope {@code keyId}
     * @param rejections domain exception factory
     * @param <E> exception type
     * @return verified key ID and SHA-256 hex digest
     * @throws E if any verification check fails
     */
    public static <E extends Throwable> VerifiedSignature verifyCatalogBytes(
            final byte[] catalogBytes,
            final byte[] sigBytes,
            final String signatureFormat,
            final int schemaVersion,
            final int maxCatalogBytes,
            final Function<String, PublicKey> keyResolver,
            final RejectionFactory<E> rejections)
            throws E {
        final DetachedEd25519Verifier.Spec spec = new DetachedEd25519Verifier.Spec(
                signatureFormat, schemaVersion, "catalogSha256", MAX_SIGNATURE_BYTES, MAX_KEY_ID_LENGTH, false, true);
        final DetachedEd25519Verifier.FailureFactory<E> failures =
                (kind, message, cause) -> rejections.create(mapErrorCode(kind), message, cause);

        final DetachedEd25519Envelope envelope = DetachedEd25519Verifier.parseEnvelope(sigBytes, spec, failures);
        final PublicKey publicKey = keyResolver.apply(envelope.keyId());

        if (catalogBytes.length == 0 || catalogBytes.length > maxCatalogBytes) {
            throw rejections.create("PLUGIN_CATALOG_SIZE_INVALID", "catalog size is out of bounds", null);
        }

        final String actualSha256Hex =
                DetachedEd25519Verifier.verifyPayload(catalogBytes, envelope, publicKey, failures);
        return new VerifiedSignature(envelope.keyId(), actualSha256Hex);
    }

    private static String mapErrorCode(final DetachedEd25519Verifier.FailureKind kind) {
        return switch (kind) {
            case UNSUPPORTED_FORMAT -> "PLUGIN_CATALOG_SIGNATURE_FORMAT_INVALID";
            case UNSUPPORTED_SCHEMA_VERSION -> "PLUGIN_CATALOG_SIGNATURE_SCHEMA_INVALID";
            case UNSUPPORTED_ALGORITHM -> "PLUGIN_CATALOG_SIGNATURE_ALGORITHM_INVALID";
            case INVALID_KEY_ID -> "PLUGIN_CATALOG_UNKNOWN_KEY_ID";
            case PAYLOAD_HASH_MISMATCH -> "PLUGIN_CATALOG_HASH_MISMATCH";
            case SIGNATURE_INVALID -> "PLUGIN_CATALOG_SIGNATURE_INVALID";
            case ENVELOPE_SIZE_INVALID,
                    MALFORMED_ENVELOPE,
                    MISSING_ENVELOPE_FIELD,
                    INVALID_HASH,
                    INVALID_SIGNATURE,
                    INVALID_SIGNATURE_BASE64,
                    INVALID_SIGNATURE_LENGTH -> "PLUGIN_CATALOG_SIGNATURE_ENVELOPE_INVALID";
        };
    }
}
