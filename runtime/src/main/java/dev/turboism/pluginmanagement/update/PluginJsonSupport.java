package dev.turboism.pluginmanagement.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.runtime.json.RuntimeJsonFields;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Shared JSON mapper and typed field-parsing helpers for plugin management state and metadata.
 */
public final class PluginJsonSupport {

    private PluginJsonSupport() {}

    /**
     * Returns the strict runtime JSON mapper.
     *
     * @return strict {@link ObjectMapper}
     */
    public static ObjectMapper strict() {
        return RuntimeJson.strict();
    }

    /**
     * Returns the standard runtime JSON mapper.
     *
     * @return standard {@link ObjectMapper}
     */
    public static ObjectMapper standard() {
        return RuntimeJson.standard();
    }

    /**
     * Parses an optional positive {@code long} field from catalog state JSON.
     *
     * @param node JSON field node
     * @return parsed positive long, or empty if absent/null
     * @throws IOException if the field is malformed or non-positive
     */
    public static OptionalLong optionalPositiveLong(final JsonNode node) throws IOException {
        return RuntimeJsonFields.optionalPositiveLong(
                node,
                Long.MAX_VALUE,
                ignored -> new IOException("invalid integer field in catalog state"),
                ignored -> new IOException("catalogVersion must be positive"));
    }

    /**
     * Parses an optional ISO-8601 {@link Instant} field from catalog state JSON.
     *
     * @param node JSON field node
     * @return parsed instant, or empty if absent/null
     * @throws IOException if the field is malformed
     */
    public static Optional<Instant> optionalInstant(final JsonNode node) throws IOException {
        return RuntimeJsonFields.optionalInstant(
                node,
                false,
                ignored -> new IOException("invalid timestamp in catalog state"),
                (ignored, cause) -> new IOException("invalid timestamp in catalog state", cause));
    }

    /**
     * Parses an optional HTTP ETag string field from catalog state JSON.
     *
     * @param node JSON field node
     * @param maxLength maximum allowed length
     * @return parsed ETag, or empty if absent/null
     * @throws IOException if the field is malformed
     */
    public static Optional<String> optionalEtag(final JsonNode node, final int maxLength) throws IOException {
        return RuntimeJsonFields.optionalEtag(
                node, maxLength, ignored -> new IOException("invalid etag in catalog state"));
    }
}
