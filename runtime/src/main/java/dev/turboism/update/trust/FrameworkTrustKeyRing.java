package dev.turboism.update.trust;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.delivery.crypto.Ed25519PublicKeys;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Parser and validator for the dedicated framework-update Ed25519 trusted keyring document.
 *
 * <p>Plugin catalog keys are never accepted or merged into this keyring.</p>
 */
public final class FrameworkTrustKeyRing {
    /** Bundled classpath resource path inside the defining runtime JAR. */
    public static final String RESOURCE = "/META-INF/turboism/framework-update-trusted-keys.json";

    /** Maximum permitted keyring document size in bytes. */
    public static final int LIMIT = 16384;

    private static final int MAX_KEY_COUNT = 8;
    private static final int MAX_REVOKED_COUNT = 32;
    private static final int MAX_KEY_ID_LENGTH = 64;
    private static final ObjectMapper JSON = RuntimeJson.strict();

    /**
     * Parsed framework-update keyring containing trusted public keys and revoked key identifiers.
     *
     * @param keys map of key ID to decoded Ed25519 public key
     * @param revoked set of revoked key IDs
     */
    public record KeyRing(Map<String, PublicKey> keys, Set<String> revoked) {
        /**
         * Creates an immutable {@code KeyRing}.
         *
         * @param keys map of key ID to decoded Ed25519 public key
         * @param revoked set of revoked key IDs
         */
        public KeyRing {
            keys = Map.copyOf(keys);
            revoked = Set.copyOf(revoked);
        }

        /**
         * Returns the active (non-revoked) trusted public keys.
         *
         * @return unmodifiable map of active key IDs to public keys
         */
        public Map<String, PublicKey> activeKeys() {
            final var active = new HashMap<>(keys);
            revoked.forEach(active::remove);
            return Map.copyOf(active);
        }
    }

    private FrameworkTrustKeyRing() {}

    /**
     * Parses and validates a framework-update keyring JSON document.
     *
     * @param bytes raw UTF-8 JSON bytes
     * @return parsed immutable {@link KeyRing}
     * @throws IOException if the size, encoding, schema, or any key entry is invalid
     */
    public static KeyRing parse(final byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > LIMIT) {
            throw new IOException("Invalid framework keyring size");
        }
        final JsonNode root = JSON.readTree(strictUtf8(bytes));
        if (root == null
                || !root.isObject()
                || root.size() != 3
                || !root.path("schemaVersion").isIntegralNumber()
                || !root.path("schemaVersion").canConvertToInt()
                || root.path("schemaVersion").intValue() != 1
                || !root.path("keys").isObject()
                || root.path("keys").size() > MAX_KEY_COUNT
                || !root.path("revoked").isArray()
                || root.path("revoked").size() > MAX_REVOKED_COUNT) {
            throw new IOException("Invalid framework keyring schema");
        }
        final Map<String, PublicKey> keys = new HashMap<>();
        final var fields = root.path("keys").fields();
        while (fields.hasNext()) {
            final var entry = fields.next();
            if (!validId(entry.getKey()) || !entry.getValue().isTextual()) {
                throw new IOException("Invalid framework key entry");
            }
            try {
                final PublicKey key =
                        Ed25519PublicKeys.decodeSpkiBase64(entry.getValue().textValue());
                keys.put(entry.getKey(), key);
            } catch (IllegalArgumentException invalid) {
                throw new IOException("Invalid framework public key", invalid);
            }
        }
        final Set<String> revoked = new HashSet<>();
        for (final var id : root.path("revoked")) {
            if (!id.isTextual() || !validId(id.textValue()) || !revoked.add(id.textValue())) {
                throw new IOException("Invalid revoked framework key");
            }
        }
        return new KeyRing(keys, revoked);
    }

    private static String strictUtf8(final byte[] bytes) throws IOException {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException invalid) {
            throw new IOException("Invalid UTF-8 in framework keyring", invalid);
        }
    }

    private static boolean validId(final String id) {
        return id.length() <= MAX_KEY_ID_LENGTH && id.matches("[a-z0-9]+(?:-[a-z0-9]+)*");
    }
}
