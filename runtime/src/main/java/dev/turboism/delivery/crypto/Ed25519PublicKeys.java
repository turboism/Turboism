package dev.turboism.delivery.crypto;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Objects;

/**
 * Shared X.509 SPKI Ed25519 public key decoding and signature verification primitives.
 *
 * <p>Enforces the exact 44-byte X.509 SubjectPublicKeyInfo DER encoding for Ed25519 public keys
 * across both raw Base64 and PEM inputs. Key trust stores and revocation/purpose policies are
 * owned exclusively by callers.</p>
 */
public final class Ed25519PublicKeys {

    /** Exact DER byte length of an X.509 SubjectPublicKeyInfo Ed25519 public key. */
    public static final int X509_SPKI_DER_BYTES = 44;

    /** Standard JCA algorithm name for Ed25519 keys and signatures. */
    public static final String ALGORITHM_ED25519 = "Ed25519";

    private static final String PEM_BEGIN = "-----BEGIN PUBLIC KEY-----";
    private static final String PEM_END = "-----END PUBLIC KEY-----";

    private Ed25519PublicKeys() {}

    /**
     * Decodes a raw Base64-encoded 44-byte X.509 SPKI Ed25519 public key.
     *
     * @param base64 Base64-encoded X.509 SPKI DER bytes
     * @return decoded Ed25519 {@link PublicKey}
     * @throws IllegalArgumentException if the input is not valid Base64, not 44 bytes, or not a valid Ed25519 SPKI key
     */
    public static PublicKey decodeSpkiBase64(final String base64) {
        Objects.requireNonNull(base64, "base64");
        if (base64.isEmpty()) {
            throw new IllegalArgumentException("Ed25519 SPKI Base64 public key is empty");
        }
        try {
            final byte[] der = Base64.getDecoder().decode(base64);
            if (der.length != X509_SPKI_DER_BYTES) {
                throw new IllegalArgumentException(
                        "Expected " + X509_SPKI_DER_BYTES + "-byte Ed25519 X.509 SPKI DER, got: " + der.length);
            }
            return KeyFactory.getInstance(ALGORITHM_ED25519).generatePublic(new X509EncodedKeySpec(der));
        } catch (IllegalArgumentException | GeneralSecurityException invalid) {
            throw new IllegalArgumentException("Invalid Ed25519 X.509 SPKI public key", invalid);
        }
    }

    /**
     * Decodes a PEM-armored 44-byte X.509 SPKI Ed25519 public key.
     *
     * @param pem PEM text containing an Ed25519 {@code PUBLIC KEY} block
     * @return decoded Ed25519 {@link PublicKey}
     * @throws IllegalArgumentException if the PEM text is empty, malformed, or not a 44-byte Ed25519 SPKI key
     */
    public static PublicKey decodeSpkiPem(final String pem) {
        Objects.requireNonNull(pem, "pem");
        final String stripped =
                pem.replace(PEM_BEGIN, "").replace(PEM_END, "").replaceAll("\\s+", "");
        if (stripped.isEmpty()) {
            throw new IllegalArgumentException("PEM public key is empty");
        }
        return decodeSpkiBase64(stripped);
    }

    /**
     * Verifies an Ed25519 signature over {@code data} using {@code publicKey}.
     *
     * @param data exact signed payload bytes
     * @param signature 64-byte Ed25519 signature
     * @param publicKey trusted Ed25519 public key
     * @return {@code true} if the signature is cryptographically valid; {@code false} otherwise
     */
    public static boolean verify(final byte[] data, final byte[] signature, final PublicKey publicKey) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(publicKey, "publicKey");
        try {
            final Signature verifier = Signature.getInstance(ALGORITHM_ED25519);
            verifier.initVerify(publicKey);
            verifier.update(data);
            return verifier.verify(signature);
        } catch (GeneralSecurityException failure) {
            return false;
        }
    }
}
