package dev.turboism.update;

import dev.turboism.update.apply.FrameworkUpdateResources;
import dev.turboism.update.trust.FrameworkTrustKeyRing;
import java.io.IOException;
import java.security.PublicKey;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Dedicated framework-update authority. Plugin catalog keys never implicitly authorize agent replacement. */
final class FrameworkUpdateTrust {
    static final String RESOURCE = FrameworkTrustKeyRing.RESOURCE;
    private static final int LIMIT = FrameworkTrustKeyRing.LIMIT;

    record Policy(Map<String, PublicKey> keys, Set<String> revoked) {
        Policy {
            keys = Map.copyOf(keys);
            revoked = Set.copyOf(revoked);
        }

        Map<String, PublicKey> activeKeys() {
            final var active = new HashMap<>(keys);
            revoked.forEach(active::remove);
            return Map.copyOf(active);
        }
    }

    private FrameworkUpdateTrust() {}

    static Policy bundled() throws IOException {
        final byte[] bytes = FrameworkUpdateResources.read(RESOURCE, LIMIT);
        // Missing authority disables installation; never borrow marketplace or stage-supplied keys.
        return bytes == null ? new Policy(Map.of(), Set.of()) : parse(bytes);
    }

    static Policy parse(final byte[] bytes) throws IOException {
        final FrameworkTrustKeyRing.KeyRing keyRing = FrameworkTrustKeyRing.parse(bytes);
        return new Policy(keyRing.keys(), keyRing.revoked());
    }
}
