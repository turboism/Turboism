package dev.turboism.plugin.acp.support;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Propagates a configured or OS-level network proxy into spawned agent environments.
 *
 * <p>Turboism enables {@code java.net.useSystemProxies=true} for the host JVM, but external CLI
 * runtimes such as Go, Node, and Rust read {@code HTTP_PROXY}, {@code HTTPS_PROXY}, and
 * {@code ALL_PROXY} from the process environment instead of OS proxy APIs.</p>
 */
public final class SystemProxyEnvironment {

    private static final URI HTTP_PROBE_URI = URI.create("http://example.com");
    private static final URI HTTPS_PROBE_URI = URI.create("https://example.com");
    private static final String HTTP_SCHEME = "http://";
    private static final String SOCKS5_SCHEME = "socks5://";
    private static final String SCHEME_DELIMITER = "://";
    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https", "socks5", "socks5h", "socks4");
    private static final int MIN_PORT = 1;
    private static final int MAX_PORT = 65535;
    private static final String HTTP_PROXY = "HTTP_PROXY";
    private static final String HTTPS_PROXY = "HTTPS_PROXY";
    private static final String ALL_PROXY = "ALL_PROXY";
    private static final String NO_PROXY = "NO_PROXY";
    private static final String LOWER_HTTP_PROXY = "http_proxy";
    private static final String LOWER_HTTPS_PROXY = "https_proxy";
    private static final String LOWER_ALL_PROXY = "all_proxy";
    private static final String LOWER_NO_PROXY = "no_proxy";
    private static final List<String> LOOPBACK_BYPASS = List.of("localhost", "127.0.0.1", "::1");
    private static final String COMMA = ",";
    private static final String COLON = ":";
    private static final String OPEN_BRACKET = "[";
    private static final String CLOSE_BRACKET = "]";

    private SystemProxyEnvironment() {}

    /**
     * Validates and normalizes a user-configured proxy address.
     *
     * <p>Accepts {@code host:port} (defaulting to {@code http://}) or a proxy URL with an allowed
     * scheme and explicit port. Returns empty when blank, malformed, or containing credentials.</p>
     */
    static Optional<String> normalizeConfiguredProxy(final String raw) {
        if (raw == null) return Optional.empty();
        final String trimmed = raw.strip();
        if (trimmed.isEmpty() || containsControlOrWhitespace(trimmed)) {
            return Optional.empty();
        }
        final String candidate = trimmed.contains(SCHEME_DELIMITER) ? trimmed : HTTP_SCHEME + trimmed;
        final URI parsed;
        try {
            parsed = new URI(candidate);
        } catch (URISyntaxException failure) {
            return Optional.empty();
        }
        final String scheme =
                parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
        if (!ALLOWED_SCHEMES.contains(scheme)) return Optional.empty();
        if (parsed.getRawUserInfo() != null) return Optional.empty();
        if ((parsed.getRawPath() != null && !parsed.getRawPath().isEmpty())
                || parsed.getRawQuery() != null
                || parsed.getRawFragment() != null) {
            return Optional.empty();
        }
        final String host = parsed.getHost();
        final int port = parsed.getPort();
        if (host == null || host.isBlank() || port < MIN_PORT || port > MAX_PORT) {
            return Optional.empty();
        }
        return Optional.of(scheme + SCHEME_DELIMITER + formatHost(host) + COLON + port);
    }

    /**
     * Builds environment overrides for a validated user-configured proxy URL.
     *
     * @param rawProxy the raw proxy
     * @return the result
     */
    public static Map<String, String> environmentForConfiguredProxy(final String rawProxy) {
        return environmentForConfiguredProxy(rawProxy, AgentLocator.isWindows());
    }

    /**
     * Handles environment for configured proxy.
     *
     * @param rawProxy the raw proxy
     * @param windows the windows
     * @return the result
     */
    public static Map<String, String> environmentForConfiguredProxy(final String rawProxy, final boolean windows) {
        final Optional<String> normalized = normalizeConfiguredProxy(rawProxy);
        if (normalized.isEmpty()) return Map.of();
        final String proxyUrl = normalized.get();
        final LinkedHashMap<String, String> overrides = new LinkedHashMap<>();
        putVariable(overrides, HTTP_PROXY, LOWER_HTTP_PROXY, proxyUrl, windows);
        putVariable(overrides, HTTPS_PROXY, LOWER_HTTPS_PROXY, proxyUrl, windows);
        putVariable(overrides, ALL_PROXY, LOWER_ALL_PROXY, proxyUrl, windows);
        ensureLoopbackBypass(overrides, windows);
        return Map.copyOf(overrides);
    }

    private static boolean containsControlOrWhitespace(final String value) {
        for (int index = 0; index < value.length(); index++) {
            final char current = value.charAt(index);
            if (current <= 0x20 || current == 0x7F) return true;
        }
        return false;
    }

    /**
     * Injects OS-resolved proxy variables into {@code environment} when absent.
     *
     * @param environment the environment
     */
    public static void apply(final Map<String, String> environment) {
        apply(environment, ProxySelector.getDefault(), AgentLocator.isWindows());
    }

    /**
     * Handles apply.
     *
     * @param environment the environment
     * @param selector the selector
     * @param windows the windows
     */
    public static void apply(
            final Map<String, String> environment, final ProxySelector selector, final boolean windows) {
        Objects.requireNonNull(environment, "environment");
        if (selector == null || hasVariable(environment, ALL_PROXY)) {
            return;
        }
        boolean injected = false;
        if (!hasVariable(environment, HTTPS_PROXY)) {
            final String httpsProxy = resolveProxyUrl(selector, HTTPS_PROBE_URI);
            if (httpsProxy != null) {
                putVariable(environment, HTTPS_PROXY, LOWER_HTTPS_PROXY, httpsProxy, windows);
                injected = true;
            }
        }
        if (!hasVariable(environment, HTTP_PROXY)) {
            final String httpProxy = resolveProxyUrl(selector, HTTP_PROBE_URI);
            if (httpProxy != null) {
                putVariable(environment, HTTP_PROXY, LOWER_HTTP_PROXY, httpProxy, windows);
                injected = true;
            }
        }
        if (injected) {
            ensureLoopbackBypass(environment, windows);
        }
    }

    private static String resolveProxyUrl(final ProxySelector selector, final URI target) {
        final List<Proxy> proxies;
        try {
            proxies = selector.select(target);
        } catch (RuntimeException ignored) {
            return null;
        }
        if (proxies == null) return null;
        for (Proxy proxy : proxies) {
            if (proxy == null || proxy.type() == Proxy.Type.DIRECT) continue;
            if (!(proxy.address() instanceof InetSocketAddress address)) continue;
            final String host = address.getHostString();
            final int port = address.getPort();
            if (host == null || host.isBlank() || port <= 0) continue;
            final String scheme = proxy.type() == Proxy.Type.SOCKS ? SOCKS5_SCHEME : HTTP_SCHEME;
            return scheme + formatHost(host.strip()) + COLON + port;
        }
        return null;
    }

    private static String formatHost(final String host) {
        if (host.contains(COLON) && !host.startsWith(OPEN_BRACKET)) {
            return OPEN_BRACKET + host + CLOSE_BRACKET;
        }
        return host;
    }

    private static void ensureLoopbackBypass(final Map<String, String> environment, final boolean windows) {
        final String existing = findValue(environment, NO_PROXY);
        final LinkedHashSet<String> entries = new LinkedHashSet<>();
        if (existing != null && !existing.isBlank()) {
            for (String token : existing.split(COMMA)) {
                final String trimmed = token.strip();
                if (!trimmed.isEmpty()) entries.add(trimmed);
            }
        }
        for (String loopback : LOOPBACK_BYPASS) {
            if (entries.stream().noneMatch(entry -> entry.equalsIgnoreCase(loopback))) {
                entries.add(loopback);
            }
        }
        putVariable(environment, NO_PROXY, LOWER_NO_PROXY, String.join(COMMA, entries), windows);
    }

    private static boolean hasVariable(final Map<String, String> environment, final String name) {
        final String value = findValue(environment, name);
        return value != null && !value.isBlank();
    }

    private static String findValue(final Map<String, String> environment, final String name) {
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static void putVariable(
            final Map<String, String> environment,
            final String upperName,
            final String lowerName,
            final String value,
            final boolean windows) {
        if (windows) {
            final String existingKey = environment.keySet().stream()
                    .filter(key -> key != null && key.equalsIgnoreCase(upperName))
                    .findFirst()
                    .orElse(upperName);
            environment.put(existingKey, value);
            return;
        }
        environment.put(upperName, value);
        environment.put(lowerName, value);
    }
}
