package dev.turboism.update;

import dev.turboism.delivery.http.HttpConnectionFactory;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import dev.turboism.test.concurrent.Await;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class HttpUpdateTransportTest {
    @Test
    void productionUrlConnectionPathUsesTheFixedEndpointAndReturnsTheBoundedResponse() throws Exception {
        final FakeConnection connection = new FakeConnection(200, bytes("{}"));
        connection.etag = "\"server-etag\"";
        final AtomicReference<URI> openedEndpoint = new AtomicReference<>();
        final HttpUpdateTransport transport = new HttpUpdateTransport(Duration.ofSeconds(1), endpoint -> {
            openedEndpoint.set(endpoint);
            return connection;
        });

        final UpdateTransport.Response response = transport
                .fetch(Optional.of("\"client-etag\""))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        assertEquals(HttpUpdateTransport.ENDPOINT, openedEndpoint.get());
        assertEquals(200, response.statusCode());
        assertArrayEquals(bytes("{}"), response.body());
        assertEquals(Optional.of("\"server-etag\""), response.etag());
        assertEquals("\"client-etag\"", connection.requestProperties.get("If-None-Match"));
        assertEquals("gzip", connection.requestProperties.get("Accept-Encoding"));
        assertFalse(connection.getInstanceFollowRedirects());
        assertTrue(awaitTrue(connection.disconnected), "connection teardown must complete");
    }

    @Test
    void decompressesGzipDiscoveryResponsesWithinTheBoundedLimit() throws Exception {
        final byte[] payload = bytes("{\"schemaVersion\":1,\"latest\":{\"version\":\"1.0.0\"}}");
        final java.io.ByteArrayOutputStream compressed = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream gzip = new java.util.zip.GZIPOutputStream(compressed)) {
            gzip.write(payload);
        }
        final FakeConnection connection = new FakeConnection(200, compressed.toByteArray());
        connection.contentEncoding = "gzip";
        final HttpUpdateTransport transport = transport(Duration.ofSeconds(1), connection);

        final UpdateTransport.Response response =
                transport.fetch(Optional.empty()).toCompletableFuture().get(2, TimeUnit.SECONDS);

        assertEquals(200, response.statusCode());
        assertArrayEquals(payload, response.body());
        assertTrue(awaitTrue(connection.disconnected), "connection teardown must complete");
    }

    /** Waits briefly for an asynchronous teardown flag set off the caller thread. */
    private static boolean awaitTrue(final AtomicBoolean flag) {
        Await.condition("flag set to true", flag::get, Duration.ofSeconds(2));
        return flag.get();
    }

    @Test
    void cancellingTheReturnedStageClosesTheBodyAndConnection() throws Exception {
        final BlockingInputStream body = new BlockingInputStream();
        final FakeConnection connection = new FakeConnection(200, body);
        final HttpUpdateTransport transport = transport(Duration.ofSeconds(2), connection);

        final CompletionStage<UpdateTransport.Response> returned = transport.fetch(Optional.empty());
        assertTrue(body.readStarted.await(2, TimeUnit.SECONDS));

        assertTrue(returned.toCompletableFuture().cancel(true));
        assertTrue(body.closed.await(2, TimeUnit.SECONDS));
        assertTrue(connection.disconnected.get());
        assertThrows(
                CancellationException.class,
                () -> returned.toCompletableFuture().join());
    }

    @Test
    void cancellingARealLoopbackHttpUrlConnectionReturnsBeforeTheRemoteBodyIsReleased() throws Exception {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final CountDownLatch firstByteSent = new CountDownLatch(1);
        final CountDownLatch releaseBody = new CountDownLatch(1);
        server.createContext("/", exchange -> {
            try {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write('x');
                exchange.getResponseBody().flush();
                firstByteSent.countDown();
                releaseBody.await(4, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        Thread canceller = null;
        try {
            final URI loopback =
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            final HttpUpdateTransport transport = new HttpUpdateTransport(Duration.ofSeconds(10), endpoint -> {
                assertEquals(HttpUpdateTransport.ENDPOINT, endpoint);
                return (HttpURLConnection) loopback.toURL().openConnection();
            });
            final CompletionStage<UpdateTransport.Response> returned = transport.fetch(Optional.empty());
            assertTrue(firstByteSent.await(2, TimeUnit.SECONDS));
            final CountDownLatch cancelReturned = new CountDownLatch(1);
            canceller = new Thread(
                    () -> {
                        returned.toCompletableFuture().cancel(true);
                        cancelReturned.countDown();
                    },
                    "update-cancel-caller");
            canceller.setDaemon(true);
            canceller.start();
            assertTrue(
                    cancelReturned.await(500, TimeUnit.MILLISECONDS),
                    "cancellation must not wait for the remote response body");
            assertThrows(
                    CancellationException.class,
                    () -> returned.toCompletableFuture().join());
        } finally {
            releaseBody.countDown();
            if (canceller != null) canceller.join(2_000);
            server.stop(0);
        }
    }

    @Test
    void cancellationRunsABlockingDisconnectOffTheCallingThread() throws Exception {
        final BlockingInputStream body = new BlockingInputStream();
        final BlockingDisconnectConnection connection = new BlockingDisconnectConnection(body);
        final CompletionStage<UpdateTransport.Response> returned =
                new HttpUpdateTransport(Duration.ofSeconds(2), ignored -> connection).fetch(Optional.empty());
        final CountDownLatch cancelReturned = new CountDownLatch(1);
        final Thread caller = new Thread(
                () -> {
                    returned.toCompletableFuture().cancel(true);
                    cancelReturned.countDown();
                },
                "update-cancel-caller");
        caller.setDaemon(true);
        try {
            assertTrue(body.readStarted.await(2, TimeUnit.SECONDS));
            caller.start();
            assertTrue(cancelReturned.await(500, TimeUnit.MILLISECONDS), "cancellation must not wait for disconnect");
            assertTrue(connection.disconnectStarted.await(2, TimeUnit.SECONDS));
            assertFalse("update-cancel-caller".equals(connection.disconnectThread));
        } finally {
            connection.releaseDisconnect.countDown();
            caller.join(2_000);
        }
        assertTrue(body.closed.await(2, TimeUnit.SECONDS));
        assertTrue(connection.disconnectCompleted.get());
        assertThrows(
                CancellationException.class,
                () -> returned.toCompletableFuture().join());
    }

    @Test
    void absoluteDeadlineStopsAStalledReadEvenWhenTheReadTimeoutWouldBeReset() throws Exception {
        final BlockingInputStream body = new BlockingInputStream();
        final FakeConnection connection = new FakeConnection(200, body);
        final HttpUpdateTransport transport = transport(Duration.ofMillis(60), connection);

        final CompletionStage<UpdateTransport.Response> returned = transport.fetch(Optional.empty());
        assertTrue(body.readStarted.await(2, TimeUnit.SECONDS));

        assertThrows(
                ExecutionException.class, () -> returned.toCompletableFuture().get(2, TimeUnit.SECONDS));
        assertTrue(body.closed.await(2, TimeUnit.SECONDS));
        assertTrue(connection.disconnected.get());
    }

    @Test
    void absoluteDeadlineStopsASlowDripAfterTheFirstChunk() throws Exception {
        final SlowDripInputStream body = new SlowDripInputStream();
        final FakeConnection connection = new FakeConnection(200, body);
        final HttpUpdateTransport transport = transport(Duration.ofMillis(70), connection);

        final CompletionStage<UpdateTransport.Response> returned = transport.fetch(Optional.empty());
        assertTrue(body.secondReadStarted.await(2, TimeUnit.SECONDS));

        assertThrows(
                ExecutionException.class, () -> returned.toCompletableFuture().get(2, TimeUnit.SECONDS));
        assertTrue(body.closed.await(2, TimeUnit.SECONDS));
        assertEquals(2, body.reads.get());
        assertTrue(connection.disconnected.get());
    }

    @Test
    void cancellationBeforeConnectionRegistrationClosesAResourceRegisteredLater() throws Exception {
        final FakeConnection connection = new FakeConnection(200, bytes("{}"));
        final LateConnectionFactory factory = new LateConnectionFactory(connection);
        final HttpUpdateTransport transport = new HttpUpdateTransport(Duration.ofSeconds(2), factory);

        final CompletionStage<UpdateTransport.Response> returned = transport.fetch(Optional.empty());
        assertTrue(factory.openStarted.await(2, TimeUnit.SECONDS));
        assertTrue(returned.toCompletableFuture().cancel(true));
        factory.release.countDown();

        assertTrue(factory.openReturned.await(2, TimeUnit.SECONDS));
        assertTrue(awaitTrue(connection.disconnected), "the late registration must still be torn down");
    }

    @Test
    void rejectsAnOversizedResponseBeforeReadingAndDoesNotFollowRedirects() throws Exception {
        final FakeConnection oversized = new FakeConnection(200, bytes("ignored"));
        oversized.contentLength = (long) UpdateDiscoveryParser.MAX_BYTES + 1L;
        final HttpUpdateTransport oversizedTransport = transport(Duration.ofSeconds(1), oversized);

        assertThrows(
                ExecutionException.class,
                () -> oversizedTransport
                        .fetch(Optional.empty())
                        .toCompletableFuture()
                        .get(2, TimeUnit.SECONDS));
        assertTrue(awaitTrue(oversized.disconnected), "oversized response teardown must complete");

        final FakeConnection redirect = new FakeConnection(302, bytes("redirect-body"));
        final HttpUpdateTransport redirectTransport = transport(Duration.ofSeconds(1), redirect);
        final UpdateTransport.Response response =
                redirectTransport.fetch(Optional.empty()).toCompletableFuture().get(2, TimeUnit.SECONDS);

        assertEquals(302, response.statusCode());
        assertArrayEquals(bytes("redirect-body"), response.body());
        assertFalse(redirect.getInstanceFollowRedirects());
        assertTrue(awaitTrue(redirect.disconnected), "redirect response teardown must complete");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void responseCompletionDoesNotWaitForConnectionTeardown(final boolean oversized) throws Exception {
        final BlockingDisconnectConnection connection =
                new BlockingDisconnectConnection(new ByteArrayInputStream(bytes("redirect-body")));
        ((FakeConnection) connection).responseCode = oversized ? 200 : 302;
        if (oversized) ((FakeConnection) connection).contentLength = (long) UpdateDiscoveryParser.MAX_BYTES + 1L;
        try {
            final var result = transport(Duration.ofSeconds(2), connection)
                    .fetch(Optional.empty())
                    .toCompletableFuture();
            if (oversized) {
                assertThrows(ExecutionException.class, () -> result.get(2, TimeUnit.SECONDS));
            } else {
                assertEquals(302, result.get(2, TimeUnit.SECONDS).statusCode());
                assertFalse(connection.getInstanceFollowRedirects());
            }
            assertTrue(connection.disconnectStarted.await(2, TimeUnit.SECONDS));
            assertFalse(connection.disconnectCompleted.get(), "cleanup is still behind the test latch");
        } finally {
            connection.releaseDisconnect.countDown();
        }
        assertTrue(awaitTrue(connection.disconnectCompleted), "released cleanup must finish");
    }

    @Test
    void channelAwareTransportQueriesBetaAndNightlyEndpointsWhileKeepingStableUnchanged() throws Exception {
        assertEquals(
                URI.create("https://api.turboism.dev/v1/releases/stable.json"),
                HttpUpdateTransport.endpointForChannel(dev.turboism.core.FrameworkBuildInfo.Channel.STABLE));
        assertEquals(
                URI.create("https://api.turboism.dev/v1/releases/beta.json"),
                HttpUpdateTransport.endpointForChannel(dev.turboism.core.FrameworkBuildInfo.Channel.BETA));
        assertEquals(
                URI.create("https://api.turboism.dev/v1/releases/nightly.json"),
                HttpUpdateTransport.endpointForChannel(dev.turboism.core.FrameworkBuildInfo.Channel.NIGHTLY));

        final FakeConnection betaConn = new FakeConnection(200, bytes("{}"));
        final AtomicReference<URI> betaUri = new AtomicReference<>();
        final HttpUpdateTransport betaTransport =
                new HttpUpdateTransport(UpdateDiscovery.CHANNEL_BETA, Duration.ofSeconds(1), endpoint -> {
                    betaUri.set(endpoint);
                    return betaConn;
                });
        betaTransport.fetch(Optional.empty()).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(URI.create("https://api.turboism.dev/v1/releases/beta.json"), betaUri.get());

        final FakeConnection nightlyConn = new FakeConnection(200, bytes("{}"));
        final AtomicReference<URI> nightlyUri = new AtomicReference<>();
        final HttpUpdateTransport nightlyTransport =
                new HttpUpdateTransport(UpdateDiscovery.CHANNEL_NIGHTLY, Duration.ofSeconds(1), endpoint -> {
                    nightlyUri.set(endpoint);
                    return nightlyConn;
                });
        nightlyTransport.fetch(Optional.empty()).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(URI.create("https://api.turboism.dev/v1/releases/nightly.json"), nightlyUri.get());
    }

    private static HttpUpdateTransport transport(final Duration deadline, final FakeConnection connection) {
        return new HttpUpdateTransport(deadline, ignored -> connection);
    }

    private static byte[] bytes(final String value) {
        return value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static final class LateConnectionFactory implements HttpConnectionFactory {
        private final FakeConnection connection;
        private final CountDownLatch openStarted = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final CountDownLatch openReturned = new CountDownLatch(1);

        private LateConnectionFactory(final FakeConnection connection) {
            this.connection = connection;
        }

        @Override
        public HttpURLConnection open(final URI endpoint) {
            openStarted.countDown();
            boolean interrupted = false;
            while (true) {
                try {
                    release.await();
                    break;
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
            openReturned.countDown();
            return connection;
        }
    }

    private static class FakeConnection extends HttpURLConnection {
        private final InputStream input;
        private final AtomicBoolean disconnected = new AtomicBoolean();
        private final Map<String, String> requestProperties = new HashMap<>();
        private int responseCode;
        private long contentLength = -1L;
        private String etag;
        private String contentEncoding;

        private FakeConnection(final int responseCode, final InputStream input) throws Exception {
            super(HttpUpdateTransport.ENDPOINT.toURL());
            this.responseCode = responseCode;
            this.input = input;
        }

        private FakeConnection(final int responseCode, final byte[] input) throws Exception {
            this(responseCode, new ByteArrayInputStream(input));
        }

        @Override
        public void disconnect() {
            disconnected.set(true);
            try {
                input.close();
            } catch (IOException ignored) {
                // Test resource cleanup is idempotent.
            }
        }

        @Override
        public boolean usingProxy() {
            return false;
        }

        @Override
        public void connect() {}

        @Override
        public int getResponseCode() {
            return responseCode;
        }

        @Override
        public InputStream getInputStream() {
            return input;
        }

        @Override
        public InputStream getErrorStream() {
            return input;
        }

        @Override
        public long getContentLengthLong() {
            return contentLength;
        }

        @Override
        public String getHeaderField(final String name) {
            if ("ETag".equalsIgnoreCase(name)) {
                return etag;
            }
            if ("Content-Encoding".equalsIgnoreCase(name)) {
                return contentEncoding;
            }
            return null;
        }

        @Override
        public void setRequestProperty(final String key, final String value) {
            requestProperties.put(key, value);
        }
    }

    private static final class BlockingDisconnectConnection extends FakeConnection {
        private final CountDownLatch disconnectStarted = new CountDownLatch(1);
        private final CountDownLatch releaseDisconnect = new CountDownLatch(1);
        private final AtomicBoolean disconnectCompleted = new AtomicBoolean();
        private volatile String disconnectThread;

        private BlockingDisconnectConnection(final InputStream input) throws Exception {
            super(200, input);
        }

        @Override
        public void disconnect() {
            disconnectThread = Thread.currentThread().getName();
            disconnectStarted.countDown();
            boolean interrupted = false;
            while (true) {
                try {
                    releaseDisconnect.await();
                    break;
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
            disconnectCompleted.set(true);
        }
    }

    private static class BlockingInputStream extends InputStream {
        private final CountDownLatch readStarted = new CountDownLatch(1);
        protected final CountDownLatch closed = new CountDownLatch(1);
        private volatile boolean isClosed;

        @Override
        public int read(final byte[] buffer, final int offset, final int length) throws IOException {
            readStarted.countDown();
            try {
                closed.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted", interrupted);
            }
            throw new IOException("closed");
        }

        @Override
        public int read() throws IOException {
            return read(new byte[1], 0, 1);
        }

        @Override
        public void close() {
            isClosed = true;
            closed.countDown();
        }
    }

    private static final class SlowDripInputStream extends BlockingInputStream {
        private final AtomicInteger reads = new AtomicInteger();
        private final CountDownLatch secondReadStarted = new CountDownLatch(1);

        @Override
        public int read(final byte[] buffer, final int offset, final int length) throws IOException {
            if (reads.incrementAndGet() == 1) {
                buffer[offset] = 'x';
                return 1;
            }
            secondReadStarted.countDown();
            return super.read(buffer, offset, length);
        }
    }
}
