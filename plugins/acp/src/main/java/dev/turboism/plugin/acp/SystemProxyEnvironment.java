package dev.turboism.plugin.acp;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Propagates the operating system's configured network proxy into spawned agent environments.
 *
 * <p>Turboism enables {@code java.net.useSystemProxies=true} for the host JVM, but external CLI
 * runtimes such as Go, Node, and Rust read {@code HTTP_PROXY}, {@code HTTPS_PROXY}, and
 * {@code ALL_PROXY} from the process environment instead of OS proxy APIs.</p>
 */
final class SystemProxyEnvironment {

    private static final URI HTTP_PROBE_URI = URI.create("http://example.com");
    private static final URI HTTPS_PROBE_URI = URI.create("https://example.com");
    private static final String HTTP_SCHEME = "http://";
    private static final String SOCKS5_SCHEME = "socks5://";
    private static final String HTTP_PROXY = "HTTP_PROXY";
    private static final String HTTPS_PROXY = "HTTPS_PROXY";
    private static final String ALL_PROXY = "ALL_PROXY";
    private static final String NO_PROXY = "NO_PROXY";
    private static final String LOWER_HTTP_PROXY = "http_proxy";
    private static final String LOWER_HTTPS_PROXY = "https_proxy";
    private static final String LOWER_NO_PROXY = "no_proxy";
    private static final List<String> LOOPBACK_BYPASS = List.of("localhost", "127.0.0.1", "::1");
    private static final String COMMA = ",";
    private static final String COLON = ":";
    private static final String OPEN_BRACKET = "[";
    private static final String CLOSE_BRACKET = "]";

    private SystemProxyEnvironment() {}

    /** Injects OS-resolved proxy variables into {@code environment} when absent. */
    static void apply(final Map<String, String> environment) {
        apply(environment, ProxySelector.getDefault(), AgentLocator.isWindows());
    }

    static void apply(final Map<String, String> environment, final ProxySelector selector, final boolean windows) {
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
