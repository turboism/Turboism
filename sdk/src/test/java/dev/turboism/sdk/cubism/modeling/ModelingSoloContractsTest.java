package dev.turboism.sdk.cubism.modeling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.event.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class ModelingSoloContractsTest {

    private static final Color MASK_COLOR = new Color(0.25f, 0.5f, 0.75f, 0.8f);

    @Test
    void modelingSoloStateDeduplicatesAndValidatesDisplayControlsInvariant() {
        final ModelingSoloState legacy = new ModelingSoloState(
                true,
                List.of("ArtMesh1", "ArtMesh2", "ArtMesh1"),
                MASK_COLOR,
                false,
                Optional.empty(),
                Optional.empty());
        assertEquals(List.of("ArtMesh1", "ArtMesh2"), legacy.targetObjectIds());
        assertFalse(legacy.supportsDisplayControls());
        assertTrue(legacy.applyOpacity().isEmpty());
        assertTrue(legacy.applyColor().isEmpty());

        final ModelingSoloState modern = new ModelingSoloState(
                true, List.of("ArtMesh1"), MASK_COLOR, true, Optional.of(true), Optional.of(false));
        assertTrue(modern.supportsDisplayControls());
        assertEquals(Optional.of(true), modern.applyOpacity());
        assertEquals(Optional.of(false), modern.applyColor());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelingSoloState(
                        false, List.of(" "), MASK_COLOR, false, Optional.empty(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelingSoloState(false, List.of(), MASK_COLOR, false, Optional.of(true), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelingSoloState(false, List.of(), MASK_COLOR, true, Optional.of(true), Optional.empty()));
    }

    @Test
    void modelingSoloUpdateRequestTracksChangesAndDisplayControls() {
        final ModelingSoloUpdateRequest empty = new ModelingSoloUpdateRequest(
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        assertFalse(empty.hasChanges());
        assertFalse(empty.modifiesDisplayControls());

        final ModelingSoloUpdateRequest coreOnly = new ModelingSoloUpdateRequest(
                Optional.of(true),
                Optional.of(List.of("D_Warp1", "ArtMesh1", "D_Warp1")),
                Optional.of(MASK_COLOR),
                Optional.empty(),
                Optional.empty());
        assertTrue(coreOnly.hasChanges());
        assertFalse(coreOnly.modifiesDisplayControls());
        assertEquals(Optional.of(List.of("D_Warp1", "ArtMesh1")), coreOnly.targetObjectIds());

        final ModelingSoloUpdateRequest displayControls = new ModelingSoloUpdateRequest(
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(false), Optional.of(true));
        assertTrue(displayControls.hasChanges());
        assertTrue(displayControls.modifiesDisplayControls());
    }

    @Test
    void unavailableServiceFailsClosedAndConvenienceDefaultsDelegateToUpdate() {
        final ModelingSoloService unavailable = ModelingSoloService.unavailable();
        assertFalse(unavailable.isAvailable());
        assertThrows(UnsupportedOperationException.class, unavailable::state);
        assertThrows(UnsupportedOperationException.class, () -> unavailable.setActive(true));
        assertThrows(UnsupportedOperationException.class, () -> unavailable.setApplyOpacity(true));

        final AtomicReference<ModelingSoloUpdateRequest> captured = new AtomicReference<>();
        final ModelingSoloState expected = new ModelingSoloState(
                true, List.of("ArtMesh1"), MASK_COLOR, true, Optional.of(true), Optional.of(false));
        final ModelingSoloService stub = new ModelingSoloService() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public ModelingSoloState state() {
                return expected;
            }

            @Override
            public ModelingSoloState update(final ModelingSoloUpdateRequest request) {
                captured.set(request);
                return expected;
            }
        };

        stub.setActive(true);
        assertEquals(Optional.of(true), captured.get().active());
        stub.setTargetObjectIds(List.of("ArtMesh1"));
        assertEquals(Optional.of(List.of("ArtMesh1")), captured.get().targetObjectIds());
        stub.setMaskColor(MASK_COLOR);
        assertEquals(Optional.of(MASK_COLOR), captured.get().maskColorRgba());
        stub.setApplyOpacity(true);
        assertEquals(Optional.of(true), captured.get().applyOpacity());
        stub.setApplyColor(false);
        assertEquals(Optional.of(false), captured.get().applyColor());
    }

    @Test
    void stateChangedEventDeclaresAsyncDeliveryMode() {
        final TurboismEvent.Delivery delivery =
                ModelingSoloStateChangedEvent.class.getAnnotation(TurboismEvent.Delivery.class);
        assertNotNull(delivery, "ModelingSoloStateChangedEvent must declare @TurboismEvent.Delivery");
        assertEquals(TurboismEvent.DeliveryMode.ASYNC, delivery.value());

        final ModelingSoloState before =
                new ModelingSoloState(false, List.of(), MASK_COLOR, false, Optional.empty(), Optional.empty());
        final ModelingSoloState after =
                new ModelingSoloState(true, List.of("ArtMesh1"), MASK_COLOR, false, Optional.empty(), Optional.empty());
        final ModelingSoloStateChangedEvent event = new ModelingSoloStateChangedEvent(before, after);
        assertEquals(before, event.previousState());
        assertEquals(after, event.currentState());
    }
}
