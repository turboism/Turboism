package dev.turboism.delivery.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

final class DeliveryHttpPrimitivesTest {

    @Test
    void securityDefaultsDisableRedirectsAndCaching() throws Exception {
        final StubConnection connection = new StubConnection(URI.create("https://api.turboism.dev/v1/test"), null);
        HttpSecurityDefaults.configure(connection, "GET", 1500, 2500);
        assertFalse(connection.getInstanceFollowRedirects());
        assertFalse(connection.getUseCaches());
        assertEquals(1500, connection.getConnectTimeout());
        assertEquals(2500, connection.getReadTimeout());
        assertEquals("GET", connection.getRequestMethod());
    }

    @Test
    void boundedBodiesEnforceMaxBytesAndDeadline() throws Exception {
        final byte[] data = "hello-delivery".getBytes(StandardCharsets.UTF_8);
        final long deadline = HttpDeadlines.deadlineNanos(Duration.ofSeconds(5));
        assertArrayEquals(
                data,
                HttpBoundedBodies.readBounded(
                        new ByteArrayInputStream(data),
                        data.length,
                        HttpBoundedBodies.DEFAULT_BUFFER_BYTES,
                        () -> HttpDeadlines.checkDeadline(deadline, "interrupted", "timed out"),
                        "too large",
                        "interrupted"));

        assertThrows(
                IOException.class,
                () -> HttpBoundedBodies.readBounded(
                        new ByteArrayInputStream(data),
                        data.length - 1,
                        HttpBoundedBodies.DEFAULT_BUFFER_BYTES,
                        () -> HttpDeadlines.checkDeadline(deadline, "interrupted", "timed out"),
                        "too large",
                        "interrupted"));
    }

    @Test
    void redirectPolicyResolvesSafeHttpsTargetsAndEnforcesHopLimit() throws Exception {
        final URI base = URI.create("https://github.com/turboism/repo/releases/download/v1/a.jar");
        assertTrue(HttpRedirectPolicy.isRedirect(302));
        assertFalse(HttpRedirectPolicy.isRedirect(200));

        final StubConnection okRedirect =
                new StubConnection(base, "https://objects.githubusercontent.com/blob/123");
        final URI resolved = HttpRedirectPolicy.resolveNextHop(
                okRedirect, base, 302, 0, 3, (hop, status, next) -> {
                    if (!"https".equals(next.getScheme())) {
                        throw new IOException("non-https redirect rejected");
                    }
                });
        assertEquals("https", resolved.getScheme());

        final StubConnection downgrade = new StubConnection(base, "http://example.com/insecure.jar");
        assertThrows(
                IOException.class,
                () -> HttpRedirectPolicy.resolveNextHop(downgrade, base, 302, 0, 3, (hop, status, next) -> {
                    if (!"https".equals(next.getScheme())) {
                        throw new IOException("non-https redirect rejected");
                    }
                }));

        assertThrows(
                IOException.class,
                () -> HttpRedirectPolicy.resolveNextHop(okRedirect, base, 302, 3, 3, (hop, status, next) -> {}));
    }

    private static final class StubConnection extends HttpURLConnection {
        private final String location;

        StubConnection(final URI uri, final String location) throws IOException {
            super(uri.toURL());
            this.location = location;
        }

        @Override
        public String getHeaderField(final String name) {
            return "Location".equalsIgnoreCase(name) ? location : null;
        }

        @Override
        public void disconnect() {}

        @Override
        public boolean usingProxy() {
            return false;
        }

        @Override
        public void connect() {}
    }
}
