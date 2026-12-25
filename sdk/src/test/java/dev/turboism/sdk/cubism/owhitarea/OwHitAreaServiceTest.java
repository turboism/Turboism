package dev.turboism.sdk.cubism.owhitarea;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.HitAreaSnapshot;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.Test;

final class OwHitAreaServiceTest {

    @Test
    void unavailableSentinelFailsClosedAndCubismFacadeDefaultsToUnavailable() {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final OwHitAreaService service = facade.owHitAreas();

        final IllegalStateException listEx = assertThrows(IllegalStateException.class, service::listHitAreas);
        assertTrue(listEx.getMessage().contains("listHitAreas"));
        assertThrows(IllegalStateException.class, () -> service.hitArea("Head"));
        assertThrows(IllegalStateException.class, service::listAvailableDrawables);
        assertThrows(IllegalStateException.class, () -> service.createHitArea("Head", "D_HEAD"));
        assertThrows(IllegalStateException.class, () -> service.renameHitArea("Head", "HeadNew"));
        assertThrows(IllegalStateException.class, () -> service.bindHitAreaDrawable("Head", "D_HEAD2"));
        assertThrows(IllegalStateException.class, () -> service.deleteHitArea("Head"));
    }

    @Test
    void snapshotValidatesFields() {
        final HitAreaSnapshot snap = new HitAreaSnapshot("HitAreaHead", "Head", "ArtMeshHead");
        assertEquals("HitAreaHead", snap.id());
        assertEquals("Head", snap.name());
        assertEquals("ArtMeshHead", snap.drawableId());
        assertThrows(NullPointerException.class, () -> new HitAreaSnapshot(null, "Head", "ArtMeshHead"));
        assertThrows(NullPointerException.class, () -> new HitAreaSnapshot("HitAreaHead", null, "ArtMeshHead"));
    }
}
