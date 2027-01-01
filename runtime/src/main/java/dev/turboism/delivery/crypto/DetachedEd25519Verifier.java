package dev.turboism.delivery.crypto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.io.StrictUtf8;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared parser and cryptographic verifier for 6-field detached Ed25519 signature envelopes.
 *
 * <p>Unifies strict UTF-8 decoding (rejecting BOM and invalid sequences), strict JSON object
 * validation, exact 6-field schema checking, 88-character Base64 / 64-byte Ed25519 signature
 * enforcement, constant-time {@link MessageDigest#isEqual(byte[], byte[])} SHA-256 pre-checking,
 * and {@code Ed25519} verification. Callers supply their own format specification, isolated key
 * lookup policy, and domain exception mapping.</p>
 */
public final class DetachedEd25519Verifier {

    private static final ObjectMapper STRICT_MAPPER = RuntimeJson.strict();
    private static final Pattern KEY_ID_PATTERN = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    private DetachedEd25519Verifier() {}

    /** Reason category reported to a caller's domain exception mapper. */
    public enum FailureKind {
        /** Envelope byte length is zero or exceeds {@link Spec#maxEnvelopeBytes()}. */
        ENVELOPE_SIZE_INVALID,
        /** Envelope bytes are not valid BOM-free UTF-8 strict JSON object or contain unknown/malformed fields. */
        MALFORMED_ENVELOPE,
        /** A required envelope field is missing. */
        MISSING_ENVELOPE_FIELD,
        /** Envelope {@code format} does not match {@link Spec#expectedFormat()}. */
        UNSUPPORTED_FORMAT,
        /** Envelope {@code schemaVersion} does not match {@link Spec#expectedSchemaVersion()}. */
        UNSUPPORTED_SCHEMA_VERSION,
        /** Envelope {@code algorithm} is not {@code Ed25519}. */
        UNSUPPORTED_ALGORITHM,
        /** Envelope {@code keyId} is missing, oversized, or not lowercase kebab-case. */
        INVALID_KEY_ID,
        /** Envelope SHA-256 digest field is not a valid 64-character hex string. */
        INVALID_HASH,
        /** Envelope {@code signature} field is not a string. */
        INVALID_SIGNATURE,
        /** Envelope {@code signature} is not valid 88-character Base64. */
        INVALID_SIGNATURE_BASE64,
        /** Decoded Ed25519 signature is not exactly 64 bytes. */
        INVALID_SIGNATURE_LENGTH,
        /** Computed SHA-256 digest of payload bytes does not match the envelope digest. */
        PAYLOAD_HASH_MISMATCH,
        /** Ed25519 cryptographic signature verification failed over payload bytes. */
        SIGNATURE_INVALID
    }

    /**
     * Maps a shared verification failure category to a domain-specific exception.
     *
     * @param <E> caller exception type
     */
    @FunctionalInterface
    public interface FailureFactory<E extends Throwable> {
        /**
         * Creates the domain-specific exception for a verification rejection.
         *
         * @param kind rejection category
         * @param message diagnostic detail message
         * @param cause optional underlying cause (may be {@code null})
         * @return exception to throw
         */
        E create(FailureKind kind, String message, Throwable cause);
    }

    /**
     * Domain-specific schema parameters for a 6-field detached Ed25519 envelope.
     *
     * @param expectedFormat expected {@code format} field value
     * @param expectedSchemaVersion expected {@code schemaVersion} integer value
     * @param sha256FieldName JSON field name carrying the 64-hex SHA-256 digest
     * @param maxEnvelopeBytes maximum accepted envelope size in bytes
     * @param maxKeyIdLength maximum accepted {@code keyId} character length
     * @param normalizeSha256Lowercase whether uppercase hex characters in the digest field are lowercased before checking
     * @param validateAlgorithmInEnvelope whether to reject non-Ed25519 {@code algorithm} during envelope parsing
     */
    public record Spec(
            String expectedFormat,
            int expectedSchemaVersion,
            String sha256FieldName,
            int maxEnvelopeBytes,
            int maxKeyIdLength,
            boolean normalizeSha256Lowercase,
            boolean validateAlgorithmInEnvelope) {

        /**
         * Validates envelope specification parameters.
         *
         * @param expectedFormat expected {@code format} field value
         * @param expectedSchemaVersion expected {@code schemaVersion} integer value
         * @param sha256FieldName JSON field name carrying the 64-hex SHA-256 digest
         * @param maxEnvelopeBytes maximum accepted envelope size in bytes
         * @param maxKeyIdLength maximum accepted {@code keyId} character length
         * @param normalizeSha256Lowercase whether uppercase hex characters are lowercased
         * @param validateAlgorithmInEnvelope whether non-Ed25519 algorithms are rejected during parse
         */
        public Spec {
            expectedFormat = Objects.requireNonNull(expectedFormat, "expectedFormat");
            sha256FieldName = Objects.requireNonNull(sha256FieldName, "sha256FieldName");
            if (maxEnvelopeBytes <= 0) {
                throw new IllegalArgumentException("maxEnvelopeBytes must be positive");
            }
            if (maxKeyIdLength <= 0) {
                throw new IllegalArgumentException("maxKeyIdLength must be positive");
            }
        }
    }

    /**
     * Parses and validates a 6-field detached Ed25519 signature envelope.
     *
     * @param envelopeBytes raw detached signature JSON bytes
     * @param spec domain envelope specification
     * @param failures domain exception factory
     * @param <E> caller exception type
     * @return validated {@link DetachedEd25519Envelope}
     * @throws E if any size, UTF-8, JSON, schema, or signature encoding check fails
     */
    public static <E extends Throwable> DetachedEd25519Envelope parseEnvelope(
            final byte[] envelopeBytes, final Spec spec, final FailureFactory<E> failures) throws E {
        Objects.requireNonNull(envelopeBytes, "envelopeBytes");
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(failures, "failures");

        if (envelopeBytes.length == 0 || envelopeBytes.length > spec.maxEnvelopeBytes()) {
            throw failures.create(
                    FailureKind.ENVELOPE_SIZE_INVALID,
                    "Signature envelope size outside bounds: " + envelopeBytes.length,
                    null);
        }

        final ObjectNode root = parseStrictObject(envelopeBytes, failures);
        final Set<String> requiredKeys = Set.of(
                "format", "schemaVersion", "algorithm", "keyId", spec.sha256FieldName(), "signature");

        for (final String key : requiredKeys) {
            if (!root.has(key)) {
                throw failures.create(FailureKind.MISSING_ENVELOPE_FIELD, "Missing required field: " + key, null);
            }
        }
        if (root.size() != requiredKeys.size()) {
            throw failures.create(FailureKind.MALFORMED_ENVELOPE, "Unknown envelope field", null);
        }

        final JsonNode formatNode = root.get("format");
        if (formatNode == null
                || !formatNode.isTextual()
                || !spec.expectedFormat().equals(formatNode.textValue())) {
            throw failures.create(FailureKind.UNSUPPORTED_FORMAT, "Unsupported signature format: " + formatNode, null);
        }

        final JsonNode schemaNode = root.get("schemaVersion");
        if (schemaNode == null
                || !schemaNode.isIntegralNumber()
                || !schemaNode.canConvertToInt()
                || schemaNode.intValue() != spec.expectedSchemaVersion()) {
            throw failures.create(
                    FailureKind.UNSUPPORTED_SCHEMA_VERSION, "Unsupported schema version: " + schemaNode, null);
        }

        final JsonNode algoNode = root.get("algorithm");
        if (algoNode == null || !algoNode.isTextual()) {
            throw failures.create(FailureKind.MALFORMED_ENVELOPE, "algorithm must be string", null);
        }
        final String algorithm = algoNode.textValue();
        if (spec.validateAlgorithmInEnvelope() && !Ed25519PublicKeys.ALGORITHM_ED25519.equals(algorithm)) {
            throw failures.create(FailureKind.UNSUPPORTED_ALGORITHM, "Unsupported algorithm: " + algorithm, null);
        }

        final JsonNode keyIdNode = root.get("keyId");
        if (keyIdNode == null
                || !keyIdNode.isTextual()
                || keyIdNode.textValue().isEmpty()
                || keyIdNode.textValue().length() > spec.maxKeyIdLength()
                || !KEY_ID_PATTERN.matcher(keyIdNode.textValue()).matches()) {
            throw failures.create(FailureKind.INVALID_KEY_ID, "Invalid keyId format: " + keyIdNode, null);
        }
        final String keyId = keyIdNode.textValue();

        final JsonNode hashNode = root.get(spec.sha256FieldName());
        if (hashNode == null || !hashNode.isTextual()) {
            throw failures.create(FailureKind.INVALID_HASH, spec.sha256FieldName() + " must be string", null);
        }
        final String rawHash = hashNode.textValue();
        final String normalizedHash = spec.normalizeSha256Lowercase() ? rawHash.toLowerCase(Locale.ROOT) : rawHash;
        if (!Sha256.isHex(normalizedHash)) {
            throw failures.create(
                    FailureKind.INVALID_HASH, "Invalid " + spec.sha256FieldName() + " hex string", null);
        }

        final JsonNode sigNode = root.get("signature");
        if (sigNode == null || !sigNode.isTextual()) {
            throw failures.create(FailureKind.INVALID_SIGNATURE, "signature must be string", null);
        }
        final String signatureBase64 = sigNode.textValue();
        final byte[] signatureBytes;
        try {
            signatureBytes = Base64.getDecoder().decode(signatureBase64);
        } catch (IllegalArgumentException badBase64) {
            throw failures.create(
                    FailureKind.INVALID_SIGNATURE_BASE64, "Signature is not valid Base64", badBase64);
        }
        if (signatureBytes.length != DetachedEd25519Envelope.SIGNATURE_BYTES) {
            throw failures.create(
                    FailureKind.INVALID_SIGNATURE_LENGTH,
                    "Ed25519 signature must be exactly 64 bytes, got: " + signatureBytes.length,
                    null);
        }
        if (signatureBase64.length() != DetachedEd25519Envelope.SIGNATURE_BASE64_LENGTH) {
            throw failures.create(
                    FailureKind.INVALID_SIGNATURE_BASE64,
                    "Ed25519 signature Base64 must be exactly 88 characters, got: " + signatureBase64.length(),
                    null);
        }

        return new DetachedEd25519Envelope(
                formatNode.textValue(), schemaNode.intValue(), algorithm, keyId, normalizedHash, signatureBytes);
    }

    /**
     * Verifies payload bytes against a parsed envelope and resolved public key using a constant-time
     * SHA-256 pre-check followed by Ed25519 verification.
     *
     * @param payloadBytes exact signed payload bytes
     * @param envelope parsed detached signature envelope
     * @param publicKey resolved trusted Ed25519 public key
     * @param failures domain exception factory
     * @param <E> caller exception type
     * @return lowercase 64-hex SHA-256 digest of {@code payloadBytes}
     * @throws E if the SHA-256 pre-check or Ed25519 signature verification fails
     */
    public static <E extends Throwable> String verifyPayload(
            final byte[] payloadBytes,
            final DetachedEd25519Envelope envelope,
            final PublicKey publicKey,
            final FailureFactory<E> failures)
            throws E {
        Objects.requireNonNull(payloadBytes, "payloadBytes");
        Objects.requireNonNull(envelope, "envelope");
        Objects.requireNonNull(publicKey, "publicKey");
        Objects.requireNonNull(failures, "failures");

        final byte[] computedHash = Sha256.bytes(payloadBytes);
        final byte[] expectedHash = HexFormat.of().parseHex(envelope.payloadSha256());
        if (!MessageDigest.isEqual(computedHash, expectedHash)) {
            throw failures.create(
                    FailureKind.PAYLOAD_HASH_MISMATCH, "Payload SHA-256 digest does not match signature envelope", null);
        }
        if (!Ed25519PublicKeys.verify(payloadBytes, envelope.signatureBytes(), publicKey)) {
            throw failures.create(
                    FailureKind.SIGNATURE_INVALID, "Ed25519 signature verification failed over payload bytes", null);
        }
        return HexFormat.of().formatHex(computedHash);
    }

    private static <E extends Throwable> ObjectNode parseStrictObject(
            final byte[] bytes, final FailureFactory<E> failures) throws E {
        if (StrictUtf8.hasBom(bytes)) {
            throw failures.create(FailureKind.MALFORMED_ENVELOPE, "Signature envelope must not start with UTF-8 BOM", null);
        }
        final String text;
        try {
            text = StrictUtf8.decodeStrict(bytes);
        } catch (CharacterCodingException invalidUtf8) {
            throw failures.create(
                    FailureKind.MALFORMED_ENVELOPE, "Signature envelope is not valid UTF-8", invalidUtf8);
        }
        try {
            final JsonNode tree = STRICT_MAPPER.readTree(text);
            if (!(tree instanceof ObjectNode root)) {
                throw failures.create(
                        FailureKind.MALFORMED_ENVELOPE, "Signature envelope must be a JSON object", null);
            }
            return root;
        } catch (IOException malformed) {
            throw failures.create(
                    FailureKind.MALFORMED_ENVELOPE,
                    "Signature envelope is not valid JSON: " + malformed.getMessage(),
                    malformed);
        }
    }
}
