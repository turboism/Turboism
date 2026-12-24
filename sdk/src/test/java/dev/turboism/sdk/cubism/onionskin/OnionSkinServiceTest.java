package dev.turboism.sdk.cubism.onionskin;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class OnionSkinServiceTest {

    @Test
    void unavailableSentinelFailsClosedAndReturnsDefaults() {
        final OnionSkinService service = OnionSkinService.unavailable();
        assertFalse(service.isAvailable());
        assertEquals(OnionSkinSnapshot.defaults(), service.snapshot());
        assertEquals(
                OnionSkinViewSettings.defaults(OnionSkinView.ANIMATION), service.settings(OnionSkinView.ANIMATION));
        assertFalse(service.markers().sceneAvailable());
        assertTrue(service.markers().frames().isEmpty());

        assertThrows(
                UnsupportedOperationException.class,
                () -> service.updateSettings(OnionSkinView.ANIMATION, OnionSkinSettingsPatch.empty()));
        assertThrows(UnsupportedOperationException.class, () -> service.setEnabled(OnionSkinView.MODELING, true));
        assertThrows(UnsupportedOperationException.class, () -> service.addMarker(10));
        assertThrows(UnsupportedOperationException.class, () -> service.removeMarker(10));
        assertThrows(UnsupportedOperationException.class, () -> service.setMarkersLocked(true));
        assertThrows(UnsupportedOperationException.class, () -> service.navigateMarker(OnionSkinMarkerDirection.NEXT));
        assertThrows(UnsupportedOperationException.class, () -> service.observe(snapshot -> {}));
    }

    @Test
    void valueTypesValidateBoundsAndPatchAppliesCleanly() {
        final OnionSkinColor color = new OnionSkinColor(12, 34, 56, 200);
        assertEquals(color, OnionSkinColor.fromArgb(color.toArgb()));
        assertThrows(IllegalArgumentException.class, () -> new OnionSkinColor(256, 0, 0, 255));
        assertThrows(IllegalArgumentException.class, () -> new OnionSkinFrameSideSettings(-1.0f, 0, color));
        assertThrows(IllegalArgumentException.class, () -> new OnionSkinFrameSideSettings(2.0f, 11, color));

        final OnionSkinViewSettings base = OnionSkinViewSettings.defaults(OnionSkinView.ANIMATION);
        final OnionSkinSettingsPatch patch = new OnionSkinSettingsPatch(
                Optional.of(true),
                Optional.of(OnionSkinDisplayTarget.KEYFRAMES_ONLY),
                Optional.of(3),
                Optional.of(4.0f),
                Optional.of(2),
                Optional.of(color),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(15.5f),
                Optional.of(-7.5f),
                Optional.of(false),
                Optional.of(false),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
        final OnionSkinViewSettings patched = patch.applyTo(base);
        assertTrue(patched.enabled());
        assertEquals(OnionSkinDisplayTarget.KEYFRAMES_ONLY, patched.displayTarget());
        assertEquals(3, patched.frameInterval());
        assertEquals(4.0f, patched.past().frameCount());
        assertEquals(2, patched.past().opacityDropOff());
        assertEquals(color, patched.past().tintColor());
        assertEquals(15.5f, patched.offsetX());
        assertEquals(-7.5f, patched.offsetY());
        assertFalse(patched.displayInFront());
        assertFalse(patched.showWhilePlaying());

        final OnionSkinMarkerState markers = new OnionSkinMarkerState(List.of(20, 5, 20, 10), true, true);
        assertEquals(List.of(5, 10, 20), markers.frames());
        assertTrue(markers.locked());
        assertTrue(markers.sceneAvailable());
    }

    @Test
    void cubismFacadeDefaultReturnsUnavailableOnionSkinService() {
        final CubismFacade facade = (CubismFacade) java.lang.reflect.Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        assertFalse(facade.onionSkin().isAvailable());
    }
}
