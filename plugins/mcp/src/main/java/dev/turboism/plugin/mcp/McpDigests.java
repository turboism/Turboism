package dev.turboism.plugin.mcp;

import dev.turboism.plugin.ioutils.PluginSha256;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Computes deterministic canonical JSON representations and lowercase SHA-256 hex digests for MCP. */
final class McpDigests {

    private McpDigests() {}

    static String sha256Hex(final byte[] bytes) {
        return PluginSha256.hex(bytes);
    }

    static Object canonical(final Object value) {
        if (value instanceof Map<?, ?> map) {
            final var sorted = new TreeMap<String, Object>();
            map.forEach((k, v) -> sorted.put((String) k, canonical(v)));
            return sorted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(McpDigests::canonical).toList();
        }
        return value;
    }

    static String canonicalJsonSha256Hex(final Object value) {
        final String encoded = Json.stringify(Map.of("value", canonical(value)));
        return sha256Hex(encoded.getBytes(StandardCharsets.UTF_8));
    }
}
