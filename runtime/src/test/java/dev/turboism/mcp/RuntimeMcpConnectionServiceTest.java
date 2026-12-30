package dev.turboism.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class RuntimeMcpConnectionServiceTest {

    @Test
    void independentlyChecksReadAndPublishPermissions() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final Set<String> granted = Set.of("turboism.mcp.connection.publish");
        final RuntimeMcpConnectionService service = new RuntimeMcpConnectionService(
                "mcp",
                (permission, operation) -> {
                    if (!granted.contains(permission)) {
                        throw new CubismPermissionException("denied");
                    }
                },
                registry);

        service.publish(connection());
        assertThrows(CubismPermissionException.class, service::current);
        assertThrows(CubismPermissionException.class, () -> service.subscribe(snapshot -> {}));
        assertEquals(43123, registry.current().orElseThrow().endpoint().getPort());
    }

    @Test
    void subscribeReplaysThenRelaysChangesUnderReadPermission() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final RuntimeMcpConnectionService service =
                new RuntimeMcpConnectionService("mcp", (permission, operation) -> {}, registry);
        final java.util.List<Optional<dev.turboism.sdk.mcp.McpHttpConnection>> seen = new java.util.ArrayList<>();

        final dev.turboism.sdk.plugin.Registration subscription = service.subscribe(seen::add);
        assertEquals(1, seen.size());

        final dev.turboism.sdk.plugin.Registration publication = service.publish(connection());
        publication.close();
        subscription.close();
        service.publish(connection());

        assertEquals(3, seen.size());
        assertTrue(seen.get(0).isEmpty());
        assertEquals(43123, seen.get(1).orElseThrow().endpoint().getPort());
        assertTrue(seen.get(2).isEmpty());
    }

    @Test
    void publishedSnapshotsPreserveTheStdioLaunchDescriptor() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final RuntimeMcpConnectionService service =
                new RuntimeMcpConnectionService("mcp", (permission, operation) -> {}, registry);
        final dev.turboism.sdk.mcp.McpStdioLaunch launch = new dev.turboism.sdk.mcp.McpStdioLaunch(
                java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java")
                        .toAbsolutePath()
                        .toString(),
                java.util.List.of("-cp", "plugin.jar", "dev.turboism.plugin.mcp.TurboismMcpBridge", "/state"));
        final java.util.List<Optional<dev.turboism.sdk.mcp.McpHttpConnection>> seen = new java.util.ArrayList<>();

        service.subscribe(seen::add);
        service.publish(new McpHttpConnection(URI.create("http://127.0.0.1:43123/mcp"), "2025-11-25", launch));

        assertEquals(launch, service.current().orElseThrow().stdioLaunch().orElseThrow());
        assertEquals(launch, seen.get(1).orElseThrow().stdioLaunch().orElseThrow());
    }

    @Test
    void closingDisposableScopeRevokesUnclosedPublicationSlotForOtherPlugins() throws Exception {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final RuntimeMcpConnectionService serviceA =
                new RuntimeMcpConnectionService("plugin.a", (permission, operation) -> {}, registry, scopeA, null);
        final RuntimeMcpConnectionService serviceB =
                new RuntimeMcpConnectionService("plugin.b", (permission, operation) -> {}, registry, scopeB, null);

        serviceA.publish(connection(43123));
        assertThrows(IllegalStateException.class, () -> serviceB.publish(connection(43124)));

        scopeA.close();
        assertTrue(registry.current().isEmpty());

        final Registration pubB = serviceB.publish(connection(43124));
        assertEquals(43124, registry.current().orElseThrow().endpoint().getPort());
        pubB.close();
        scopeB.close();
    }

    @Test
    void closingDisposableScopeUnsubscribesListenerAutomatically() throws Exception {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final DisposableScope scope = new DisposableScope();
        final RuntimeMcpConnectionService service =
                new RuntimeMcpConnectionService("plugin.sub", (permission, operation) -> {}, registry, scope, null);
        final List<Optional<McpHttpConnection>> seen = new ArrayList<>();

        service.subscribe(seen::add);
        assertEquals(1, seen.size());

        final Registration first = registry.publish("mcp", connection(43123));
        assertEquals(2, seen.size());

        scope.close();
        first.close();
        registry.publish("mcp", connection(43124));
        assertEquals(2, seen.size());
    }

    @Test
    void sealedDisposableScopeRejectsPublishAndReturnsNoopSubscribe() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final DisposableScope scope = new DisposableScope();
        final RuntimeMcpConnectionService service =
                new RuntimeMcpConnectionService("plugin.sealed", (permission, operation) -> {}, registry, scope, null);
        scope.seal();

        assertThrows(IllegalStateException.class, () -> service.publish(connection()));

        final List<Optional<McpHttpConnection>> seen = new ArrayList<>();
        final Registration sub = service.subscribe(seen::add);
        registry.publish("mcp", connection(43125));
        sub.close();
        assertTrue(seen.isEmpty());
    }

    @Test
    void doubleClosingPublicationAcrossPluginAndScopeIsStrictlyIdempotent() throws Exception {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final DisposableScope scope = new DisposableScope();
        final RuntimeMcpConnectionService service =
                new RuntimeMcpConnectionService("plugin.mcp", (permission, operation) -> {}, registry, scope, null);
        final AtomicInteger revocations = new AtomicInteger();
        registry.subscribe(snapshot -> {
            if (snapshot.isEmpty()) {
                revocations.incrementAndGet();
            }
        });
        assertEquals(1, revocations.get());

        final Registration publication = service.publish(connection(43123));
        scope.register(publication);
        scope.close();

        assertEquals(2, revocations.get(), "Revocation must be published strictly once on unload");
    }

    private static McpHttpConnection connection() {
        return connection(43123);
    }

    private static McpHttpConnection connection(final int port) {
        return new McpHttpConnection(URI.create("http://127.0.0.1:" + port + "/mcp"), "2025-11-25");
    }
}
