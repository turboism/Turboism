package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.Test;

/** Verifies generation-guarded composition getters across all four Session entity wrappers. */
final class SessionCompositionGuardTest {

    @Test
    void sessionWrappersForwardCompositionGettersAndRejectStaleGeneration() {
        final DynamicCubismModelAccess host = new DynamicCubismModelAccess();
        host.connect(() -> {
            throw new AssertionError("Retained session views must not re-query active model");
        });
        final long generation = host.generation();

        final Drawable rawDrawable = proxy(Drawable.class, ColorComposition.OVERLAY, AlphaComposition.CONJOINT);
        final Drawables rawDrawables = proxyCollection(Drawables.class, rawDrawable);
        final Drawable sessionDrawable = new SessionDrawables(
                        host, generation, generation, new ModelId("Model1"), rawDrawables)
                .find(new ArtMeshId("Mesh1"));

        final ArtPath rawArtPath = proxy(ArtPath.class, ColorComposition.SOFTLIGHT, null);
        final ArtPaths rawArtPaths = proxyCollection(ArtPaths.class, rawArtPath);
        final ArtPath sessionArtPath = new SessionArtPaths(host, generation, rawArtPaths).find(new ArtPathId("Path1"));

        final Part rawPart = proxy(Part.class, ColorComposition.HSL_COLOR, AlphaComposition.ATOP);
        final Parts rawParts = proxyCollection(Parts.class, rawPart);
        final Part sessionPart = new SessionParts(host, generation, generation, new ModelId("Model1"), rawParts)
                .find(new PartId("Part1"));

        final Alias rawAlias = proxy(Alias.class, ColorComposition.LINEARLIGHT_TSL, AlphaComposition.DISJOINT);
        final Aliases rawAliases = proxyCollection(Aliases.class, rawAlias);
        final Alias sessionAlias = new SessionAliases(host, generation, rawAliases).find(new AliasId("Alias1"));

        assertEquals(ColorComposition.OVERLAY, sessionDrawable.colorComposition());
        assertEquals(AlphaComposition.CONJOINT, sessionDrawable.alphaComposition());
        assertEquals(ColorComposition.SOFTLIGHT, sessionArtPath.colorComposition());
        assertEquals(ColorComposition.HSL_COLOR, sessionPart.colorComposition());
        assertEquals(ColorComposition.LINEARLIGHT_TSL, sessionAlias.colorComposition());

        host.connect(() -> {
            throw new AssertionError("Reconnected session should invalidate previous generation");
        });

        assertThrows(IllegalStateException.class, sessionDrawable::colorComposition);
        assertThrows(IllegalStateException.class, sessionDrawable::alphaComposition);
        assertThrows(IllegalStateException.class, sessionArtPath::colorComposition);
        assertThrows(IllegalStateException.class, sessionPart::colorComposition);
        assertThrows(IllegalStateException.class, sessionAlias::colorComposition);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> iface, final ColorComposition color, final AlphaComposition alpha) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(), new Class<?>[] {iface}, (p, method, args) -> switch (method.getName()) {
                    case "colorComposition" -> color;
                    case "alphaComposition" -> alpha;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxyCollection(final Class<T> iface, final Object item) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(), new Class<?>[] {iface}, (p, method, args) -> switch (method.getName()) {
                    case "find" -> item;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
