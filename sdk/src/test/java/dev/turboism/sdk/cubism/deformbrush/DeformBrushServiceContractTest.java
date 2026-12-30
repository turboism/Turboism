package dev.turboism.sdk.cubism.deformbrush;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import java.lang.reflect.Proxy;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class DeformBrushServiceContractTest {

    @Test
    void capabilitiesSupportsMatchesVersionBoundaries() {
        final DeformBrushCapabilities unavailable = DeformBrushCapabilities.unavailable();
        assertFalse(unavailable.available());
        assertEquals("", unavailable.cubismVersion());
        for (final DeformBrushKind kind : DeformBrushKind.values()) {
            assertFalse(unavailable.supports(kind));
        }

        final DeformBrushCapabilities v50 =
                new DeformBrushCapabilities(true, true, true, false, false, false, "5.0.06");
        assertTrue(v50.supports(DeformBrushKind.DEFORM));
        assertTrue(v50.supports(DeformBrushKind.RESHAPE_WARP_DEFORMER));
        assertFalse(v50.supports(DeformBrushKind.EXPANSION));
        assertFalse(v50.supports(DeformBrushKind.MESH_EDITOR_DEFORM));

        final DeformBrushCapabilities v5300 =
                new DeformBrushCapabilities(true, true, true, true, true, false, "5.3.00");
        assertTrue(v5300.supports(DeformBrushKind.EXPANSION));
        assertTrue(v5300.shapeAndRotationSupported());
        assertFalse(v5300.supports(DeformBrushKind.MESH_EDITOR_DEFORM));

        final DeformBrushCapabilities v5304 = new DeformBrushCapabilities(true, true, true, true, true, true, "5.3.04");
        for (final DeformBrushKind kind : DeformBrushKind.values()) {
            assertTrue(v5304.supports(kind));
        }
    }

    @Test
    void updateValidatesRangesAndBuilderSemantics() {
        final DeformBrushSettingsUpdate empty =
                DeformBrushSettingsUpdate.builder().build();
        assertTrue(empty.isEmpty());
        assertFalse(empty.requiresShapeAndRotation());

        final DeformBrushSettingsUpdate full = DeformBrushSettingsUpdate.builder()
                .size(120.0F)
                .hardness(0.5F)
                .level(0.8F)
                .pressureAdjustsSize(true)
                .shape(DeformBrushShape.SQUARE)
                .rotationDegrees(45.0F)
                .build();
        assertFalse(full.isEmpty());
        assertTrue(full.requiresShapeAndRotation());
        assertEquals(Optional.of(120.0F), full.size());
        assertEquals(Optional.of(0.5F), full.hardness());
        assertEquals(Optional.of(0.8F), full.level());
        assertEquals(Optional.of(true), full.pressureAdjustsSize());
        assertEquals(Optional.of(DeformBrushShape.SQUARE), full.shape());
        assertEquals(Optional.of(45.0F), full.rotationDegrees());

        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder().size(0.05F).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder().size(10_001.0F).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder().size(Float.NaN).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder().hardness(-0.1F).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder().hardness(1.1F).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder().level(0.0F).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder().level(1.5F).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder()
                        .rotationDegrees(-181.0F)
                        .build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformBrushSettingsUpdate.builder()
                        .rotationDegrees(181.0F)
                        .build());
    }

    @Test
    void unavailableServiceFailsClosedAndFacadeDefaultsToUnavailable() {
        final DeformBrushService unavailable = DeformBrushService.unavailable();
        assertFalse(unavailable.isAvailable());
        assertEquals(DeformBrushCapabilities.unavailable(), unavailable.capabilities());
        assertTrue(unavailable.readAll().isEmpty());
        assertThrows(IllegalStateException.class, () -> unavailable.read(DeformBrushKind.DEFORM));
        assertThrows(
                IllegalStateException.class,
                () -> unavailable.update(
                        DeformBrushKind.DEFORM,
                        DeformBrushSettingsUpdate.builder().size(50.0F).build()));
        assertThrows(
                IllegalStateException.class,
                () -> unavailable.setShape(DeformBrushKind.DEFORM, DeformBrushShape.CIRCLE));
        assertThrows(IllegalStateException.class, () -> unavailable.setRotationDegrees(DeformBrushKind.DEFORM, 15.0F));

        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        assertSame(DeformBrushService.unavailable(), facade.deformBrush());
    }
}
