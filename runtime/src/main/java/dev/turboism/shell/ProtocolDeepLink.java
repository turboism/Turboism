package dev.turboism.shell;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates {@code turboism://plugin/<id>} URIs and plugin identifiers received over the
 * local protocol intake channel.
 */
final class ProtocolDeepLink {

    private static final int MAX_PLUGIN_ID_LENGTH = 128;
    private static final Pattern PLUGIN_ID_PATTERN =
            Pattern.compile("^[a-zA-Z0-9._-]{1," + MAX_PLUGIN_ID_LENGTH + "}$");
    private static final Pattern PROTOCOL_URI_PATTERN =
            Pattern.compile("^(?i)turboism://plugin/([a-zA-Z0-9._-]{1," + MAX_PLUGIN_ID_LENGTH + "})/?$");

    private ProtocolDeepLink() {}

    /**
     * Parses a {@code turboism://plugin/<id>} URI and returns the validated plugin identifier or slug.
     *
     * @param uri raw URI string
     * @return validated plugin identifier, or empty when malformed
     */
    static Optional<String> parsePluginId(final String uri) {
        if (uri == null || uri.isBlank()) {
            return Optional.empty();
        }
        final Matcher matcher = PROTOCOL_URI_PATTERN.matcher(uri.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        final String candidate = matcher.group(1);
        return isValidPluginId(candidate) ? Optional.of(candidate) : Optional.empty();
    }

    /**
     * Validates a standalone plugin identifier or slug against strict {@code [a-zA-Z0-9._-]+} syntax,
     * rejecting path traversal sequences and excessive length.
     *
     * @param pluginId candidate plugin identifier or slug
     * @return {@code true} when strictly valid
     */
    static boolean isValidPluginId(final String pluginId) {
        if (pluginId == null || pluginId.isEmpty() || pluginId.length() > MAX_PLUGIN_ID_LENGTH) {
            return false;
        }
        if (".".equals(pluginId) || "..".equals(pluginId) || pluginId.contains("..")) {
            return false;
        }
        return PLUGIN_ID_PATTERN.matcher(pluginId).matches();
    }
}
