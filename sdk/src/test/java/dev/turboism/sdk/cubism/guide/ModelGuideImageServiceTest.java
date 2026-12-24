package dev.turboism.sdk.cubism.guide;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class ModelGuideImageServiceTest {

    @Test
    void unavailableSentinelFailsClosedAndReturnsEmptyList() {
        final ModelGuideImageService service = ModelGuideImageService.unavailable();
        assertFalse(service.isAvailable());
        assertTrue(service.list().isEmpty());

        final GuideImageId id = GuideImageId.of("GuideImage_1");
        final ModelGuideImageImportRequest importRequest = new ModelGuideImageImportRequest(
                "Reference", new byte[] {1, 2, 3}, true, 0.8f, ModelGuideImageTransform.identity());
        final ModelGuideImageUpdate update =
                new ModelGuideImageUpdate(Optional.of(false), Optional.of(0.5f), Optional.empty());

        assertThrows(UnsupportedOperationException.class, () -> service.importImage(importRequest));
        assertThrows(UnsupportedOperationException.class, () -> service.setVisible(id, false));
        assertThrows(UnsupportedOperationException.class, () -> service.update(id, update));
        assertThrows(UnsupportedOperationException.class, () -> service.remove(id));
        assertThrows(UnsupportedOperationException.class, () -> service.observe(images -> {}));
    }

    @Test
    void valueTypesValidateInvariantsAndDefensiveCopies() {
        assertThrows(IllegalArgumentException.class, () -> GuideImageId.of("   "));
        assertThrows(IllegalArgumentException.class, () -> new ModelGuideImageTransform(0f, 0f, 0f, 1f, 0f));
        assertThrows(IllegalArgumentException.class, () -> new ModelGuideImageTransform(0f, 0f, 1f, -2f, 0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelGuideImageImportRequest(
                        "Guide", new byte[0], true, 1.0f, ModelGuideImageTransform.identity()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelGuideImageUpdate(Optional.empty(), Optional.of(1.5f), Optional.empty()));

        final byte[] sourceBytes = new byte[] {10, 20, 30};
        final ModelGuideImageImportRequest request = new ModelGuideImageImportRequest(
                "PoseSheet", sourceBytes, true, 0.75f, ModelGuideImageTransform.identity());
        sourceBytes[0] = 99;
        assertEquals(10, request.imageBytes()[0]);
    }

    @Test
    void cubismFacadeDefaultReturnsUnavailableModelGuideImageService() {
        final CubismFacade facade = (CubismFacade) java.lang.reflect.Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        assertFalse(facade.modelGuideImages().isAvailable());
    }
}
