package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link Drawables.HitTestBounds} and {@link Drawables.HitTestArtMeshRequest}. */
final class HitTestArtMeshContractTest {

    @Test
    void hitTestBoundsAcceptsFinitePositiveDimensions() {
        final Drawables.HitTestBounds bounds = new Drawables.HitTestBounds(-12.5f, 34.0f, 100.0f, 200.5f);
        assertEquals(-12.5f, bounds.x());
        assertEquals(34.0f, bounds.y());
        assertEquals(100.0f, bounds.width());
        assertEquals(200.5f, bounds.height());
    }

    @Test
    void hitTestBoundsRejectsNonFiniteOrNonPositiveValues() {
        assertThrows(IllegalArgumentException.class, () -> new Drawables.HitTestBounds(Float.NaN, 0f, 10f, 10f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestBounds(Float.POSITIVE_INFINITY, 0f, 10f, 10f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestBounds(0f, Float.NEGATIVE_INFINITY, 10f, 10f));
        assertThrows(IllegalArgumentException.class, () -> new Drawables.HitTestBounds(0f, 0f, 0f, 10f));
        assertThrows(IllegalArgumentException.class, () -> new Drawables.HitTestBounds(0f, 0f, -5f, 10f));
        assertThrows(IllegalArgumentException.class, () -> new Drawables.HitTestBounds(0f, 0f, 10f, 0f));
        assertThrows(IllegalArgumentException.class, () -> new Drawables.HitTestBounds(0f, 0f, 10f, -1f));
        assertThrows(IllegalArgumentException.class, () -> new Drawables.HitTestBounds(0f, 0f, Float.NaN, 10f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestBounds(0f, 0f, 10f, Float.POSITIVE_INFINITY));
    }

    @Test
    void hitTestRequestDefaultsAndEffectiveValues() {
        final Drawables.HitTestArtMeshRequest request = Drawables.HitTestArtMeshRequest.of("  Head Hit  ");
        assertEquals("Head Hit", request.name());
        assertEquals(Optional.empty(), request.id());
        assertEquals(Optional.empty(), request.parentPartId());
        assertEquals(Drawables.HitTestArtMeshRequest.APPEND_INDEX, request.index());
        assertEquals(Optional.empty(), request.bounds());
        assertEquals(OptionalInt.empty(), request.drawOrder());
        assertEquals(Optional.empty(), request.opacity());
        assertEquals(Drawables.HitTestArtMeshRequest.DEFAULT_DRAW_ORDER, request.effectiveDrawOrder());
        assertEquals(Drawables.HitTestArtMeshRequest.DEFAULT_OPACITY, request.effectiveOpacity());
    }

    @Test
    void hitTestRequestExplicitValuesAndValidation() {
        final Drawables.HitTestBounds bounds = new Drawables.HitTestBounds(10f, 20f, 300f, 400f);
        final Drawables.HitTestArtMeshRequest request = new Drawables.HitTestArtMeshRequest(
                "Body Hit",
                Optional.of(new ArtMeshId("HitAreaBody")),
                Optional.of(new PartId("PartRoot")),
                2,
                Optional.of(bounds),
                OptionalInt.of(750),
                Optional.of(0.5f));
        assertEquals("Body Hit", request.name());
        assertEquals(Optional.of(new ArtMeshId("HitAreaBody")), request.id());
        assertEquals(Optional.of(new PartId("PartRoot")), request.parentPartId());
        assertEquals(2, request.index());
        assertEquals(Optional.of(bounds), request.bounds());
        assertEquals(750, request.effectiveDrawOrder());
        assertEquals(0.5f, request.effectiveOpacity());

        // Boundary values are valid.
        final Drawables.HitTestArtMeshRequest minBounds = new Drawables.HitTestArtMeshRequest(
                "Min", Optional.empty(), Optional.empty(), 0, Optional.empty(), OptionalInt.of(0), Optional.of(0.0f));
        assertEquals(0, minBounds.effectiveDrawOrder());
        assertEquals(0.0f, minBounds.effectiveOpacity());

        final Drawables.HitTestArtMeshRequest maxBounds = new Drawables.HitTestArtMeshRequest(
                "Max",
                Optional.empty(),
                Optional.empty(),
                -1,
                Optional.empty(),
                OptionalInt.of(1000),
                Optional.of(1.0f));
        assertEquals(1000, maxBounds.effectiveDrawOrder());
        assertEquals(1.0f, maxBounds.effectiveOpacity());

        // Invalid fields fail fast.
        assertThrows(IllegalArgumentException.class, () -> Drawables.HitTestArtMeshRequest.of("   "));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestArtMeshRequest(
                        "BadIndex",
                        Optional.empty(),
                        Optional.empty(),
                        -2,
                        Optional.empty(),
                        OptionalInt.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestArtMeshRequest(
                        "LowOrder",
                        Optional.empty(),
                        Optional.empty(),
                        -1,
                        Optional.empty(),
                        OptionalInt.of(-1),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestArtMeshRequest(
                        "HighOrder",
                        Optional.empty(),
                        Optional.empty(),
                        -1,
                        Optional.empty(),
                        OptionalInt.of(1001),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestArtMeshRequest(
                        "LowOpacity",
                        Optional.empty(),
                        Optional.empty(),
                        -1,
                        Optional.empty(),
                        OptionalInt.empty(),
                        Optional.of(-0.01f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestArtMeshRequest(
                        "HighOpacity",
                        Optional.empty(),
                        Optional.empty(),
                        -1,
                        Optional.empty(),
                        OptionalInt.empty(),
                        Optional.of(1.01f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Drawables.HitTestArtMeshRequest(
                        "NaNOpacity",
                        Optional.empty(),
                        Optional.empty(),
                        -1,
                        Optional.empty(),
                        OptionalInt.empty(),
                        Optional.of(Float.NaN)));
    }

    @Test
    void defaultDrawablesCreateHitTestAndDrawableIsHitTestThrowUnsupported() {
        final Drawables drawables = new Drawables() {
            @Override
            public java.util.List<Drawable> all() {
                return java.util.List.of();
            }

            @Override
            public Drawable find(final ArtMeshId id) {
                throw new java.util.NoSuchElementException(id.value());
            }
        };
        assertThrows(
                UnsupportedOperationException.class,
                () -> drawables.createHitTest(Drawables.HitTestArtMeshRequest.of("Hit")));

        final Drawable minimalDrawable = (Drawable) java.lang.reflect.Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        assertThrows(UnsupportedOperationException.class, minimalDrawable::isHitTest);
        assertTrue(Drawables.HitTestArtMeshRequest.DEFAULT_DRAW_ORDER == 1000);
    }
}
