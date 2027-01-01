package dev.turboism.delivery.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.core.io.Sha256;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import org.junit.jupiter.api.Test;

final class DetachedEd25519VerifierTest {

    private static final DetachedEd25519Verifier.Spec TEST_SPEC = new DetachedEd25519Verifier.Spec(
            "turboism-test-sig-v1", 1, "payloadSha256", 4096, 64, false, true);

    private static final class TestVerificationException extends Exception {
        private final DetachedEd25519Verifier.FailureKind kind;

        private TestVerificationException(
                final DetachedEd25519Verifier.FailureKind kind, final String message, final Throwable cause) {
            super(message, cause);
            this.kind = kind;
        }
    }

    @Test
    void decodesValid44ByteSpkiPublicKeyFromBase64AndPem() throws Exception {
        final KeyPair keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final byte[] encoded = keyPair.getPublic().getEncoded();
        assertEquals(Ed25519PublicKeys.X509_SPKI_DER_BYTES, encoded.length);

        final String base64 = Base64.getEncoder().encodeToString(encoded);
        final PublicKey fromBase64 = Ed25519PublicKeys.decodeSpkiBase64(base64);
        assertArrayEquals(encoded, fromBase64.getEncoded());

        final String pem = "-----BEGIN PUBLIC KEY-----\n" + base64 + "\n-----END PUBLIC KEY-----\n";
        final PublicKey fromPem = Ed25519PublicKeys.decodeSpkiPem(pem);
        assertArrayEquals(encoded, fromPem.getEncoded());
    }

    @Test
    void rejectsNonEd25519OrMalformedSpkiPublicKeys() {
        final String tooShortBase64 = Base64.getEncoder().encodeToString(new byte[43]);
        assertThrows(IllegalArgumentException.class, () -> Ed25519PublicKeys.decodeSpkiBase64(tooShortBase64));
        assertThrows(IllegalArgumentException.class, () -> Ed25519PublicKeys.decodeSpkiBase64("not-base64!!!"));
        assertThrows(
                IllegalArgumentException.class,
                () -> Ed25519PublicKeys.decodeSpkiPem("-----BEGIN PUBLIC KEY-----\nAAAA\n-----END PUBLIC KEY-----"));
    }

    @Test
    void parsesAndVerifiesDetachedEd25519EnvelopeAndRejectsTampering() throws Exception {
        final KeyPair trustedPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final KeyPair untrustedPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final byte[] payload = "{\"version\":\"1.0.0\"}".getBytes(StandardCharsets.UTF_8);
        final String sha256 = Sha256.hex(payload);
        final String signatureBase64 = Base64.getEncoder().encodeToString(sign(trustedPair, payload));

        final String envelopeJson = """
                {
                  "format": "turboism-test-sig-v1",
                  "schemaVersion": 1,
                  "algorithm": "Ed25519",
                  "keyId": "release-key-1",
                  "payloadSha256": "%s",
                  "signature": "%s"
                }
                """.formatted(sha256, signatureBase64);

        final DetachedEd25519Envelope envelope = DetachedEd25519Verifier.parseEnvelope(
                envelopeJson.getBytes(StandardCharsets.UTF_8), TEST_SPEC, TestVerificationException::new);
        assertEquals("release-key-1", envelope.keyId());
        assertEquals(sha256, envelope.payloadSha256());

        final String verifiedHash = DetachedEd25519Verifier.verifyPayload(
                payload, envelope, trustedPair.getPublic(), TestVerificationException::new);
        assertEquals(sha256, verifiedHash);

        final TestVerificationException wrongKey = assertThrows(
                TestVerificationException.class,
                () -> DetachedEd25519Verifier.verifyPayload(
                        payload, envelope, untrustedPair.getPublic(), TestVerificationException::new));
        assertEquals(DetachedEd25519Verifier.FailureKind.SIGNATURE_INVALID, wrongKey.kind);

        final TestVerificationException tampered = assertThrows(
                TestVerificationException.class,
                () -> DetachedEd25519Verifier.verifyPayload(
                        "{\"version\":\"1.0.1\"}".getBytes(StandardCharsets.UTF_8),
                        envelope,
                        trustedPair.getPublic(),
                        TestVerificationException::new));
        assertEquals(DetachedEd25519Verifier.FailureKind.PAYLOAD_HASH_MISMATCH, tampered.kind);
    }

    private static byte[] sign(final KeyPair pair, final byte[] payload) throws Exception {
        final Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(payload);
        return signer.sign();
    }
}
