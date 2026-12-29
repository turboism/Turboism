package dev.turboism.plugin.mcp.transport;

import java.net.URI;
import java.util.Locale;

/**
 * Loopback Host, Origin, Accept, and Content-Type header guards for {@link McpHttpServer}.
 */
final class McpHttpRequestGuards {
    private McpHttpRequestGuards() {}

    /**
     * Accepts only {@code 127.0.0.1}, {@code localhost}, and {@code [::1]} — each
     * with an optional {@code :port} suffix — as the {@code Host} header of an
     * incoming request. A missing or foreign value fails closed.
     */
    static boolean hostAllowed(final String host) {
        if (host == null) {
            return false;
        }
        final String value = host.strip();
        if (value.isEmpty()) {
            return false;
        }
        if (value.startsWith("[")) {
            final int close = value.indexOf(']');
            if (close < 0 || !"::1".equals(value.substring(1, close))) {
                return false;
            }
            final String suffix = value.substring(close + 1);
            return suffix.isEmpty() || (suffix.startsWith(":") && isPort(suffix.substring(1)));
        }
        final int colon = value.indexOf(':');
        if (colon >= 0 && !isPort(value.substring(colon + 1))) {
            return false;
        }
        final String name = colon < 0 ? value : value.substring(0, colon);
        return "127.0.0.1".equals(name) || "localhost".equalsIgnoreCase(name);
    }

    private static boolean isPort(final String text) {
        if (text.isEmpty() || text.length() > 5) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            if (!Character.isDigit(text.charAt(index))) {
                return false;
            }
        }
        try {
            return Integer.parseInt(text) <= 65535;
        } catch (NumberFormatException overflow) {
            return false;
        }
    }

    static boolean originAllowed(final String origin) {
        if (origin == null || origin.isBlank()) return true;
        try {
            final URI value = URI.create(origin);
            final String scheme = value.getScheme();
            final String host = value.getHost();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && host != null
                    && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "::1".equals(host))
                    && value.getRawUserInfo() == null
                    && value.getRawQuery() == null
                    && value.getRawFragment() == null
                    && (value.getRawPath() == null || value.getRawPath().isEmpty() || "/".equals(value.getRawPath()));
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    static boolean acceptsMcp(final String accept) {
        if (accept == null) return false;
        final String normalized = accept.toLowerCase(Locale.ROOT);
        return normalized.contains("application/json") && normalized.contains("text/event-stream");
    }

    static boolean isJson(final String contentType) {
        if (contentType == null) return false;
        final String normalized = contentType.toLowerCase(Locale.ROOT).strip();
        return normalized.equals("application/json") || normalized.startsWith("application/json;");
    }
}
