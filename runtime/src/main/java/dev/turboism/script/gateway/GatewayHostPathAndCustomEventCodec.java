package dev.turboism.script.gateway;

import dev.turboism.sdk.event.PluginCustomEvent;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Package-private collaborator managing host-issued {@code $p} {@link Path} tokens and
 * {@link PluginCustomEvent} wire encoding/decoding for {@link PythonSdkGatewaySession}.
 */
final class GatewayHostPathAndCustomEventCodec {

    private static final int PATH_TOKEN_BYTES = 24;
    private static final SecureRandom PATH_TOKEN_RANDOM = new SecureRandom();

    private final String ownerId;
    private final Object pathTokensLock = new Object();
    private final Map<String, IssuedHostPath> issuedHostPaths = new LinkedHashMap<>(64, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, IssuedHostPath> eldest) {
            return size() > PythonSdkGatewaySession.MAX_ISSUED_PATH_TOKENS;
        }
    };
    private boolean pathTokensClosed;

    GatewayHostPathAndCustomEventCodec(final String ownerId) {
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
    }

    void closePathTokens() {
        synchronized (pathTokensLock) {
            pathTokensClosed = true;
            issuedHostPaths.clear();
        }
    }

    Map<String, Object> issueHostPathEnvelope(final Path path) {
        final String token;
        synchronized (pathTokensLock) {
            if (pathTokensClosed) {
                throw new IllegalStateException("Gateway session is closed for owner: " + ownerId);
            }
            String candidate;
            do {
                candidate = generatePathToken();
            } while (issuedHostPaths.containsKey(candidate));
            issuedHostPaths.put(candidate, new IssuedHostPath(ownerId, path));
            token = candidate;
        }
        return Map.of("$p", token, "v", path.toString());
    }

    Path resolveHostPath(final Object wireValue) {
        final Path resolved = tryResolveHostPath(wireValue);
        if (resolved != null) {
            return resolved;
        }
        throw new SecurityException("Direct host filesystem Path construction from guest wire is forbidden");
    }

    Path tryResolveHostPath(final Object wireValue) {
        if (wireValue instanceof Map<?, ?> map && map.get("$p") instanceof String token && !token.isEmpty()) {
            final IssuedHostPath issued;
            synchronized (pathTokensLock) {
                issued = pathTokensClosed ? null : issuedHostPaths.get(token);
            }
            if (issued != null && ownerId.equals(issued.ownerId())) {
                return issued.path();
            }
        }
        return null;
    }

    private static String generatePathToken() {
        final byte[] randomBytes = new byte[PATH_TOKEN_BYTES];
        PATH_TOKEN_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    static boolean isWireTagMap(final Map<?, ?> map, final Set<String> reservedWireTags) {
        for (Object key : map.keySet()) {
            if (key instanceof String s && reservedWireTags.contains(s)) {
                return true;
            }
        }
        return false;
    }

    static Map<String, Object> encodeCustomEvent(final PluginCustomEvent event, final Set<String> reservedWireTags) {
        final Map<String, Object> fields = new LinkedHashMap<>(8);
        fields.put("provider_id", event.providerId());
        fields.put("event_id", event.eventId());
        fields.put("contract_version", event.contractVersion());
        fields.put("payload", encodeCustomEventPayload(event.payload(), reservedWireTags));
        final Map<String, Object> envelope = new LinkedHashMap<>(4);
        envelope.put("$r", PluginCustomEvent.class.getName());
        envelope.put("f", fields);
        return envelope;
    }

    private static Object encodeCustomEventPayload(final Object value, final Set<String> reservedWireTags) {
        if (value == null
                || value instanceof Boolean
                || value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long
                || value instanceof Float
                || value instanceof Double
                || value instanceof String) {
            return value;
        }
        if (value instanceof byte[] bytes) {
            return bytes.clone();
        }
        if (value instanceof List<?> list) {
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(encodeCustomEventPayload(item, reservedWireTags));
            }
            return out;
        }
        if (value instanceof Map<?, ?> map) {
            boolean allPlainStringKeys = true;
            for (Object key : map.keySet()) {
                if (!(key instanceof String s) || reservedWireTags.contains(s)) {
                    allPlainStringKeys = false;
                    break;
                }
            }
            if (allPlainStringKeys) {
                final Map<String, Object> out = new LinkedHashMap<>(map.size() * 2);
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    out.put((String) entry.getKey(), encodeCustomEventPayload(entry.getValue(), reservedWireTags));
                }
                return out;
            }
            final List<Object> entries = new ArrayList<>(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                final List<Object> pair = new ArrayList<>(2);
                pair.add(encodeCustomEventPayload(entry.getKey(), reservedWireTags));
                pair.add(encodeCustomEventPayload(entry.getValue(), reservedWireTags));
                entries.add(pair);
            }
            return Map.of("$map", entries);
        }
        throw new IllegalArgumentException(
                "Unsupported PluginCustomEvent payload value type: " + value.getClass().getName());
    }

    static PluginCustomEvent decodeCustomEvent(final Object wireValue, final Set<String> reservedWireTags) {
        if (wireValue instanceof PluginCustomEvent existing) {
            return existing;
        }
        if (!(wireValue instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException(
                    "Expected PluginCustomEvent wire map, got " + wireValue.getClass().getName());
        }
        final Map<?, ?> fields;
        if (rawMap.get("$r") instanceof String rtype) {
            if (!PluginCustomEvent.class.getName().equals(rtype)) {
                throw new IllegalArgumentException("Unexpected record type for PluginCustomEvent: " + rtype);
            }
            if (!(rawMap.get("f") instanceof Map<?, ?> fieldMap)) {
                throw new IllegalArgumentException("Malformed PluginCustomEvent record fields");
            }
            fields = fieldMap;
        } else {
            if (isWireTagMap(rawMap, reservedWireTags)) {
                throw new IllegalArgumentException("Host handles and wire tags are forbidden in PluginCustomEvent");
            }
            fields = rawMap;
        }
        final Object providerId =
                fields.containsKey("provider_id") ? fields.get("provider_id") : fields.get("providerId");
        final Object eventId = fields.containsKey("event_id") ? fields.get("event_id") : fields.get("eventId");
        final Object contractVersion =
                fields.containsKey("contract_version") ? fields.get("contract_version") : fields.get("contractVersion");
        if (!(providerId instanceof String p)
                || !(eventId instanceof String e)
                || !(contractVersion instanceof String v)) {
            throw new IllegalArgumentException(
                    "PluginCustomEvent requires String providerId, eventId, and contractVersion");
        }
        final Map<String, ?> payload = decodeCustomEventPayload(fields.get("payload"), reservedWireTags);
        return new PluginCustomEvent(p, e, v, payload);
    }

    static Map<String, ?> decodeCustomEventPayload(
            final Object wireValue, final Set<String> reservedWireTags) {
        if (wireValue == null) {
            return Map.of();
        }
        if (!(wireValue instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(
                    "PluginCustomEvent payload must be a string-keyed map, got " + wireValue.getClass().getName());
        }
        final Map<String, Object> decoded = decodeCustomPayloadMap(map, 1, reservedWireTags);
        return PluginCustomEvent.sanitizePayload(decoded);
    }

    private static Map<String, Object> decodeCustomPayloadMap(
            final Map<?, ?> map, final int depth, final Set<String> reservedWireTags) {
        if (depth > PluginCustomEvent.MAX_PAYLOAD_DEPTH) {
            throw new IllegalArgumentException("PluginCustomEvent payload nesting depth exceeds maximum of "
                    + PluginCustomEvent.MAX_PAYLOAD_DEPTH);
        }
        if (map.size() == 1 && map.get("$map") instanceof List<?> entries) {
            final Map<String, Object> out = new LinkedHashMap<>(entries.size() * 2);
            for (Object rawPair : entries) {
                if (!(rawPair instanceof List<?> pair) || pair.size() != 2 || !(pair.get(0) instanceof String key)) {
                    throw new IllegalArgumentException(
                            "PluginCustomEvent payload map keys must be non-null String values");
                }
                out.put(key, decodeCustomPayloadValue(pair.get(1), depth + 1, reservedWireTags));
            }
            return out;
        }
        if (isWireTagMap(map, reservedWireTags)) {
            throw new IllegalArgumentException(
                    "Host handles and reserved wire tags are forbidden in PluginCustomEvent payloads");
        }
        final Map<String, Object> out = new LinkedHashMap<>(map.size() * 2);
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException("PluginCustomEvent payload map keys must be non-null String values");
            }
            out.put(key, decodeCustomPayloadValue(entry.getValue(), depth + 1, reservedWireTags));
        }
        return out;
    }

    private static Object decodeCustomPayloadValue(
            final Object wireValue, final int depth, final Set<String> reservedWireTags) {
        if (wireValue == null
                || wireValue instanceof Boolean
                || wireValue instanceof Byte
                || wireValue instanceof Short
                || wireValue instanceof Integer
                || wireValue instanceof Long
                || wireValue instanceof Float
                || wireValue instanceof Double
                || wireValue instanceof String) {
            return wireValue;
        }
        if (wireValue instanceof byte[] bytes) {
            return bytes.clone();
        }
        if (wireValue instanceof List<?> list) {
            if (depth > PluginCustomEvent.MAX_PAYLOAD_DEPTH) {
                throw new IllegalArgumentException("PluginCustomEvent payload nesting depth exceeds maximum of "
                        + PluginCustomEvent.MAX_PAYLOAD_DEPTH);
            }
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(decodeCustomPayloadValue(item, depth + 1, reservedWireTags));
            }
            return out;
        }
        if (wireValue instanceof Map<?, ?> map) {
            return decodeCustomPayloadMap(map, depth, reservedWireTags);
        }
        throw new IllegalArgumentException(
                "Unsupported PluginCustomEvent payload value type: " + wireValue.getClass().getName());
    }

    private record IssuedHostPath(String ownerId, Path path) {}
}
