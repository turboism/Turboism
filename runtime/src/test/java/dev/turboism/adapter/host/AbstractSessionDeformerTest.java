package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.jupiter.api.Test;

class AbstractSessionDeformerTest {
    @Test
    void sessionDeformerRequiresNonNullModelIdHostAndDelegate() {
        var host = connectedHost();
        long generation = host.generation();
        var delegate = proxy(Deformer.class, "plain");
        var modelId = new ModelId("model");

        var nullModelId = assertThrows(
                NullPointerException.class, () -> new SessionDeformer(host, generation, generation, null, delegate));
        assertEquals("modelId", nullModelId.getMessage());

        var nullHost = assertThrows(
                NullPointerException.class, () -> new SessionDeformer(null, generation, generation, modelId, delegate));
        assertEquals("host", nullHost.getMessage());

        var nullDelegate = assertThrows(
                NullPointerException.class, () -> new SessionDeformer(host, generation, generation, modelId, null));
        assertEquals("delegate", nullDelegate.getMessage());
    }

    @Test
    void concreteWrappersRemainDistinctAndShareAbstractBase() {
        var host = connectedHost();
        long generation = host.generation();
        var modelId = new ModelId("model");

        Deformer plain = new SessionDeformer(host, generation, generation, modelId, proxy(Deformer.class, "plain"));
        Deformer warp = new SessionWarpDeformer(host, generation, proxy(WarpDeformer.class, "warp"));
        Deformer rotation = new SessionRotationDeformer(host, generation, proxy(RotationDeformer.class, "rotation"));

        assertInstanceOf(AbstractSessionDeformer.class, plain);
        assertInstanceOf(AbstractSessionDeformer.class, warp);
        assertInstanceOf(AbstractSessionDeformer.class, rotation);
        assertFalse(warp instanceof SessionDeformer);
        assertFalse(rotation instanceof SessionDeformer);
    }

    @Test
    void uiReturnsUnavailableWhenModelIdIsNull() {
        var host = connectedHost();
        long generation = host.generation();

        var warp = new SessionWarpDeformer(host, generation, strictProxy(WarpDeformer.class));
        var rotation = new SessionRotationDeformer(host, generation, strictProxy(RotationDeformer.class));

        for (var ui : List.of(warp.ui(), rotation.ui())) {
            assertTrue(ui.partPaletteEntry().isEmpty());
            assertTrue(ui.deformerPaletteEntry().isEmpty());
            assertTrue(ui.nativeLabelColor().isEmpty());
            assertThrows(UnsupportedOperationException.class, () -> ui.setNativeLabelColor(null));
        }
    }

    @Test
    void uiThrowsIllegalStateExceptionAfterDisconnectOrReconnectWhenModelIdPresent() {
        for (boolean reconnect : List.of(false, true)) {
            var host = connectedHost();
            long generation = host.generation();
            var modelId = new ModelId("model");

            var plain = new SessionDeformer(host, generation, generation, modelId, proxy(Deformer.class, "plain"));
            var warp =
                    new SessionWarpDeformer(host, generation, generation, modelId, proxy(WarpDeformer.class, "warp"));
            var rotation = new SessionRotationDeformer(
                    host, generation, generation, modelId, proxy(RotationDeformer.class, "rotation"));

            if (reconnect) {
                host.connect(() -> {
                    throw new AssertionError("No model lookup expected");
                });
            } else {
                host.deactivate();
            }

            assertThrows(IllegalStateException.class, plain::ui);
            assertThrows(IllegalStateException.class, warp::ui);
            assertThrows(IllegalStateException.class, rotation::ui);
        }
    }

    @Test
    void unwrapDeformerUnwrapsAllThreeWrappersAndRejectsNullForeignOrStale() {
        var host = connectedHost();
        long generation = host.generation();
        var modelId = new ModelId("model");

        var plainDelegate = proxy(Deformer.class, "plain");
        var warpDelegate = proxy(WarpDeformer.class, "warp");
        var rotationDelegate = proxy(RotationDeformer.class, "rotation");

        var plain = new SessionDeformer(host, generation, generation, modelId, plainDelegate);
        var warp = new SessionWarpDeformer(host, generation, warpDelegate);
        var rotation = new SessionRotationDeformer(host, generation, rotationDelegate);

        assertSame(plainDelegate, host.unwrapDeformer(generation, plain));
        assertSame(warpDelegate, host.unwrapDeformer(generation, warp));
        assertSame(rotationDelegate, host.unwrapDeformer(generation, rotation));

        assertThrows(IllegalStateException.class, () -> host.unwrapDeformer(generation, null));
        assertThrows(IllegalStateException.class, () -> host.unwrapDeformer(generation, plainDelegate));
        assertThrows(IllegalStateException.class, () -> host.unwrapDeformer(generation + 1, plain));
        assertThrows(IllegalStateException.class, () -> host.unwrapDeformer(generation + 1, warp));
        assertThrows(IllegalStateException.class, () -> host.unwrapDeformer(generation + 1, rotation));
    }

    private static DynamicCubismModelAccess connectedHost() {
        var host = new DynamicCubismModelAccess();
        host.connect(() -> {
            throw new AssertionError("No model lookup expected");
        });
        return host;
    }

    private static <T extends Deformer> T strictProxy(final Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (o, method, args) -> {
            throw new AssertionError("Unexpected method: " + method.getName());
        }));
    }

    private static <T extends Deformer> T proxy(final Class<T> type, final String id) {
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (o, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    default -> throw new AssertionError("Unexpected method: " + method.getName());
                }));
    }
}
