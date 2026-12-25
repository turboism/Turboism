package dev.turboism.sdk.cubism.owmotion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.EventMessageSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionEventSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionGroupSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionPreviewState;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionSettingsUpdateRequest;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class OwMotionServiceTest {

    @Test
    void unavailableSentinelFailsClosedAndCubismFacadeDefaultsToUnavailable() {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final OwMotionService service = facade.owMotions();

        final IllegalStateException groupsEx = assertThrows(IllegalStateException.class, service::listGroups);
        assertTrue(groupsEx.getMessage().contains("listGroups"));
        assertThrows(IllegalStateException.class, () -> service.listMotions(null));
        assertThrows(IllegalStateException.class, () -> service.motion("Idle_0"));
        assertThrows(IllegalStateException.class, () -> service.importMotion("Idle", Path.of("idle.motion3.json")));
        assertThrows(IllegalStateException.class, () -> service.assignGroup("Idle_0", "Tap"));
        assertThrows(
                IllegalStateException.class,
                () -> service.updateMotionSettings(
                        new MotionSettingsUpdateRequest("Idle_0", true, null, null, false, null, false)));
        assertThrows(IllegalStateException.class, () -> service.bindAudio("Idle_0", Path.of("voice.wav")));
        assertThrows(IllegalStateException.class, () -> service.clearAudio("Idle_0"));
        assertThrows(IllegalStateException.class, () -> service.deleteMotion("Idle_0"));
        assertThrows(IllegalStateException.class, () -> service.previewPlay("Idle_0"));
        assertThrows(IllegalStateException.class, service::previewStop);
        assertThrows(IllegalStateException.class, () -> service.listEvents("Idle_0"));
        assertThrows(IllegalStateException.class, service::recentEventMessages);
    }

    @Test
    void snapshotsDefensivelyCopyLists() {
        final List<String> ids = new ArrayList<>(List.of("Idle_0"));
        final MotionGroupSnapshot group = new MotionGroupSnapshot("Idle", ids);
        ids.add("Idle_1");
        assertEquals(List.of("Idle_0"), group.motionIds());

        final List<MotionEventSnapshot> events = new ArrayList<>(List.of(new MotionEventSnapshot(120, "blink")));
        final List<EventMessageSnapshot> msgs = new ArrayList<>(List.of(new EventMessageSnapshot("blink", 1000L)));
        final MotionPreviewState state = new MotionPreviewState(true, "Idle_0", events, msgs);
        events.clear();
        msgs.clear();
        assertEquals(1, state.motionEvents().size());
        assertEquals(1, state.eventMessages().size());
    }
}
