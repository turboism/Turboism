package dev.turboism.adapter.cubism.onionskin;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.onionskin.OnionSkinDisplayTarget;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerDirection;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSettingsPatch;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSnapshot;
import dev.turboism.sdk.cubism.onionskin.OnionSkinView;
import dev.turboism.sdk.cubism.onionskin.OnionSkinViewSettings;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

final class RuntimeOnionSkinServiceTest {

    @Test
    void settingsMarkersAndEventDrivenObservationWorkWithoutPolling() throws Exception {
        final FakeHostBackend backend = new FakeHostBackend(true);
        final RuntimeOnionSkinState state = new RuntimeOnionSkinState();
        final NativeOnionSkinBridge bridge = new NativeOnionSkinBridge(backend, state);
        final RuntimeOnionSkinService service = new RuntimeOnionSkinService(bridge, state);

        assertTrue(service.isAvailable());
        final List<OnionSkinSnapshot> observed = new CopyOnWriteArrayList<>();
        final Registration registration = service.observe(observed::add);

        assertTrue(service.setEnabled(OnionSkinView.ANIMATION, true));
        final OnionSkinViewSettings updated = service.updateSettings(
                OnionSkinView.ANIMATION,
                new OnionSkinSettingsPatch(
                        Optional.empty(),
                        Optional.of(OnionSkinDisplayTarget.ONION_SKIN_MARKERS),
                        Optional.of(2),
                        Optional.of(3.0f),
                        Optional.of(4),
                        Optional.empty(),
                        Optional.of(2.0f),
                        Optional.of(3),
                        Optional.empty(),
                        Optional.of(12.0f),
                        Optional.of(-4.0f),
                        Optional.of(true),
                        Optional.of(false),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertEquals(OnionSkinDisplayTarget.ONION_SKIN_MARKERS, updated.displayTarget());
        assertEquals(2, updated.frameInterval());
        assertEquals(3.0f, updated.past().frameCount());

        final OnionSkinMarkerState afterAdd = service.addMarker(12);
        assertEquals(List.of(12), afterAdd.frames());
        service.addMarker(24);
        assertEquals(List.of(12, 24), service.markers().frames());
        assertTrue(service.setMarkersLocked(true).locked());
        assertEquals(Optional.of(12), service.navigateMarker(OnionSkinMarkerDirection.NEXT));
        assertEquals(Optional.of(24), service.navigateMarker(OnionSkinMarkerDirection.NEXT));
        assertEquals(Optional.of(12), service.navigateMarker(OnionSkinMarkerDirection.PREVIOUS));
        assertEquals(List.of(24), service.removeMarker(12).frames());

        assertFalse(observed.isEmpty(), "Event-driven observer must receive pushed updates");
        final int countBeforeHostPush = observed.size();
        javax.swing.SwingUtilities.invokeAndWait(
                () -> backend.simulateExternalHostChange(OnionSkinView.MODELING, true));
        assertTrue(observed.size() > countBeforeHostPush, "Host callback must push new snapshot immediately");
        assertTrue(observed.get(observed.size() - 1).modeling().enabled());

        final int countBeforeClose = observed.size();
        registration.close();
        javax.swing.SwingUtilities.invokeAndWait(
                () -> backend.simulateExternalHostChange(OnionSkinView.MODELING, false));
        assertEquals(countBeforeClose, observed.size(), "Closed registration must not receive further updates");
    }

    @Test
    void unavailableBackendFailsClosed() {
        final FakeHostBackend backend = new FakeHostBackend(false);
        final RuntimeOnionSkinState state = new RuntimeOnionSkinState();
        final RuntimeOnionSkinService service =
                new RuntimeOnionSkinService(new NativeOnionSkinBridge(backend, state), state);

        assertFalse(service.isAvailable());
        assertEquals(OnionSkinSnapshot.defaults(), service.snapshot());
        assertFalse(service.markers().sceneAvailable());
        assertThrows(UnsupportedOperationException.class, () -> service.setEnabled(OnionSkinView.ANIMATION, true));
        assertThrows(UnsupportedOperationException.class, () -> service.addMarker(5));
        assertThrows(UnsupportedOperationException.class, () -> service.navigateMarker(OnionSkinMarkerDirection.NEXT));
    }

    @Test
    void resetSessionDetachesCallbacksAndReattachesCleanlyWithoutLeaking() throws Exception {
        final FakeHostBackend backend = new FakeHostBackend(true);
        final RuntimeOnionSkinState state = new RuntimeOnionSkinState();
        final NativeOnionSkinBridge bridge = new NativeOnionSkinBridge(backend, state);
        final RuntimeOnionSkinService service = new RuntimeOnionSkinService(bridge, state);

        final List<OnionSkinSnapshot> observed = new CopyOnWriteArrayList<>();
        service.observe(observed::add);
        assertEquals(1, backend.attachCount);
        assertEquals(0, backend.detachCount);

        service.resetSession();
        assertEquals(1, backend.detachCount, "resetSession must detach injected host callbacks");
        assertNull(backend.hostCallback, "Detached callback reference must be cleared");

        // External host change after reset must not notify old observers
        final int countAfterReset = observed.size();
        javax.swing.SwingUtilities.invokeAndWait(
                () -> backend.simulateExternalHostChange(OnionSkinView.MODELING, true));
        assertEquals(countAfterReset, observed.size());

        // Re-observing in a new session re-attaches cleanly once
        final List<OnionSkinSnapshot> observedSession2 = new CopyOnWriteArrayList<>();
        final Registration reg2 = service.observe(observedSession2::add);
        assertEquals(2, backend.attachCount);
        final int beforePush2 = observedSession2.size();
        javax.swing.SwingUtilities.invokeAndWait(
                () -> backend.simulateExternalHostChange(OnionSkinView.ANIMATION, true));
        assertTrue(observedSession2.size() > beforePush2);
        reg2.close();
    }

    private static final class FakeHostBackend implements NativeOnionSkinBridge.HostBackend {
        private final boolean available;
        private final Map<OnionSkinView, OnionSkinViewSettings> views = new EnumMap<>(OnionSkinView.class);
        private final TreeSet<Integer> markerFrames = new TreeSet<>();
        private boolean markersLocked;
        private int currentFrame = 0;
        private Runnable hostCallback;
        private int attachCount;
        private int detachCount;

        FakeHostBackend(final boolean available) {
            this.available = available;
            for (final OnionSkinView view : OnionSkinView.values()) {
                views.put(view, OnionSkinViewSettings.defaults(view));
            }
        }

        void simulateExternalHostChange(final OnionSkinView view, final boolean enabled) {
            final OnionSkinViewSettings next = new OnionSkinSettingsPatch(
                            Optional.of(enabled),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty())
                    .applyTo(views.get(view));
            views.put(view, next);
            if (hostCallback != null) {
                hostCallback.run();
            }
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public OnionSkinSnapshot readSnapshot() {
            return new OnionSkinSnapshot(
                    views.get(OnionSkinView.MODELING),
                    views.get(OnionSkinView.ANIMATION),
                    views.get(OnionSkinView.FORM_ANIMATION),
                    readMarkers());
        }

        @Override
        public OnionSkinViewSettings updateSettings(final OnionSkinView view, final OnionSkinSettingsPatch patch) {
            final OnionSkinViewSettings updated = patch.applyTo(views.get(view));
            views.put(view, updated);
            return updated;
        }

        @Override
        public boolean setEnabled(final OnionSkinView view, final boolean enabled) {
            updateSettings(
                    view,
                    new OnionSkinSettingsPatch(
                            Optional.of(enabled),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty()));
            return enabled;
        }

        @Override
        public OnionSkinMarkerState readMarkers() {
            return new OnionSkinMarkerState(new ArrayList<>(markerFrames), markersLocked, available);
        }

        @Override
        public OnionSkinMarkerState addMarker(final int frame) {
            markerFrames.add(frame);
            return readMarkers();
        }

        @Override
        public OnionSkinMarkerState removeMarker(final int frame) {
            markerFrames.remove(frame);
            return readMarkers();
        }

        @Override
        public OnionSkinMarkerState setMarkersLocked(final boolean locked) {
            this.markersLocked = locked;
            return readMarkers();
        }

        @Override
        public Optional<Integer> navigateMarker(final OnionSkinMarkerDirection direction) {
            final Integer target = direction == OnionSkinMarkerDirection.NEXT
                    ? markerFrames.higher(currentFrame)
                    : markerFrames.lower(currentFrame);
            if (target != null) {
                currentFrame = target;
            }
            return Optional.ofNullable(target);
        }

        @Override
        public void attachChangeCallback(final Runnable onHostChange) {
            this.attachCount++;
            this.hostCallback = onHostChange;
        }

        @Override
        public void detachCallbacks() {
            this.detachCount++;
            this.hostCallback = null;
        }
    }
}
