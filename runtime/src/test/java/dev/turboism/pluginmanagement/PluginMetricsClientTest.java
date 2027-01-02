package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PluginMetricsClientTest {

    @TempDir
    Path tempHome;

    @Test
    void formatCompactCountScalesLargeNumbersAndClampsNegatives() {
        assertEquals("0", PluginMetricsClient.formatCompactCount(-5));
        assertEquals("42", PluginMetricsClient.formatCompactCount(42));
        assertEquals("1.2k", PluginMetricsClient.formatCompactCount(1_240));
        assertEquals("2M", PluginMetricsClient.formatCompactCount(2_000_000));
    }

    @Test
    void loadOrCreateClientIdPersistsAcrossInvocations() {
        final String first = PluginMetricsClient.loadOrCreateClientId(tempHome);
        final String second = PluginMetricsClient.loadOrCreateClientId(tempHome);
        assertEquals(first, second);
        assertTrue(first.startsWith("desktop-"));
    }

    @Test
    void loadOrCreateClientIdReplacesMalformedStoredIdentifier() throws Exception {
        final String first = PluginMetricsClient.loadOrCreateClientId(tempHome);
        final Path idFile = tempHome.resolve("state/runtime/plugin-management/plugin-metrics-client-id");
        Files.writeString(idFile, "bad id with spaces", StandardCharsets.UTF_8);

        final String regenerated = PluginMetricsClient.loadOrCreateClientId(tempHome);

        assertNotEquals(first, regenerated);
        assertTrue(regenerated.startsWith("desktop-"));
        assertEquals(
                regenerated, Files.readString(idFile, StandardCharsets.UTF_8).trim());
    }

    @Test
    void fetchRecordAndToggleLikeRoundTripJsonPayloads() throws Exception {
        final AtomicReference<String> lastBody = new AtomicReference<>();
        final AtomicReference<String> lastClientHeader = new AtomicReference<>();
        final AtomicReference<StubHttpConnection> lastConnection = new AtomicReference<>();
        final PluginMetricsClient client = new PluginMetricsClient(
                URI.create("https://plugin.turboism.dev/api/v2/metrics"),
                URI.create("https://plugin.turboism.dev/api/v2/metrics/download"),
                URI.create("https://plugin.turboism.dev/api/v2/metrics/like"),
                uri -> {
                    final StubHttpConnection conn = new StubHttpConnection(uri, lastBody, lastClientHeader);
                    lastConnection.set(conn);
                    return conn;
                });

        final PluginMetricsClient.MetricsSnapshot snapshot = client.fetchMetrics("desktop-test-1");
        assertFalse(lastConnection.get().getInstanceFollowRedirects());
        assertFalse(lastConnection.get().getUseCaches());
        assertEquals("desktop-test-1", lastClientHeader.get());
        assertEquals(
                new PluginMetricsClient.MetricCounts(5L, 2L), snapshot.metrics().get("com.acme.demo"));
        assertTrue(snapshot.likedIds().contains("com.acme.demo"));

        final PluginMetricsClient.MetricCounts afterDownload =
                client.recordDownload("com.acme.demo", "1.2.3", "desktop-test-1");
        assertFalse(lastConnection.get().getInstanceFollowRedirects());
        assertFalse(lastConnection.get().getUseCaches());
        assertEquals(6L, afterDownload.downloads());
        assertEquals("desktop-test-1", lastClientHeader.get());
        assertTrue(lastBody.get().contains("\"source\":\"client\""));
        assertTrue(lastBody.get().contains("\"version\":\"1.2.3\""));

        lastClientHeader.set(null);
        final PluginMetricsClient.LikeToggleResult toggled = client.toggleLike("com.acme.demo", "desktop-test-1");
        assertFalse(lastConnection.get().getInstanceFollowRedirects());
        assertFalse(lastConnection.get().getUseCaches());
        assertTrue(toggled.liked());
        assertEquals(3L, toggled.likes());
        assertEquals("desktop-test-1", lastClientHeader.get());
        assertTrue(lastBody.get().contains("\"pluginId\":\"com.acme.demo\""));
    }

    private static final class StubHttpConnection extends HttpURLConnection {
        private final URI targetUri;
        private final AtomicReference<String> lastBody;
        private final AtomicReference<String> lastClientHeader;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        StubHttpConnection(
                final URI targetUri,
                final AtomicReference<String> lastBody,
                final AtomicReference<String> lastClientHeader)
                throws IOException {
            super(targetUri.toURL());
            this.targetUri = targetUri;
            this.lastBody = lastBody;
            this.lastClientHeader = lastClientHeader;
        }

        @Override
        public void setRequestProperty(final String key, final String value) {
            if (PluginMetricsClient.CLIENT_ID_HEADER.equalsIgnoreCase(key)) {
                lastClientHeader.set(value);
            }
            super.setRequestProperty(key, value);
        }

        @Override
        public OutputStream getOutputStream() {
            return out;
        }

        @Override
        public int getResponseCode() {
            if (out.size() > 0) {
                lastBody.set(out.toString(StandardCharsets.UTF_8));
            }
            return 200;
        }

        @Override
        public InputStream getInputStream() {
            final String path = targetUri.getPath();
            final String json;
            if (path.endsWith("/download")) {
                json = "{\"ok\":true,\"pluginId\":\"com.acme.demo\",\"downloads\":6,\"likes\":2}";
            } else if (path.endsWith("/like")) {
                json = "{\"ok\":true,\"pluginId\":\"com.acme.demo\",\"liked\":true,\"downloads\":6,\"likes\":3}";
            } else {
                json =
                        "{\"metrics\":{\"com.acme.demo\":{\"downloads\":5,\"likes\":2}},\"likedIds\":[\"com.acme.demo\"]}";
            }
            return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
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
