package dev.turboism.sdk.cubism.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.modeling.PartLockEvent;
import dev.turboism.sdk.cubism.modeling.PartVisibilityEvent;
import org.junit.jupiter.api.Test;

class PartEventTest {

    @Test
    void opacityBeforeSealsMutationAfterCallback() {
        final PartOpacityEvent.Before retained;
        try (PartOpacityEvent.Before.Callback callback = PartOpacityEvent.Before.openCallback(part(), 0.5F, 0.25F)) {
            retained = callback.event();
            retained.setOpacity(0.75F);
            assertEquals(0.75F, retained.opacity());
        }

        assertThrows(IllegalStateException.class, () -> retained.setOpacity(1.0F));
    }

    @Test
    void nameBeforeSealsMutationAfterCallback() {
        final PartNameEvent.Before retained;
        try (PartNameEvent.Before.Callback callback = PartNameEvent.Before.openCallback(part(), "Arm", "Arm L")) {
            retained = callback.event();
            retained.setName("Arm R");
            assertEquals("Arm R", retained.name());
        }

        assertThrows(IllegalStateException.class, () -> retained.setName("Root"));
    }

    @Test
    void visibilityBeforeSealsMutationAndCancellationAfterCallback() {
        final PartVisibilityEvent.Before retained;
        try (PartVisibilityEvent.Before.Callback callback =
                PartVisibilityEvent.Before.openCallback(part(), false, false)) {
            retained = callback.event();
            retained.setVisible(true);
            assertEquals(true, retained.visible());
            assertEquals(false, retained.requestedVisible());
        }

        assertThrows(IllegalStateException.class, () -> retained.setVisible(false));
        assertThrows(IllegalStateException.class, () -> retained.cancel("late"));
    }

    @Test
    void lockBeforeSealsMutationAndCancellationAfterCallback() {
        final PartLockEvent.Before retained;
        try (PartLockEvent.Before.Callback callback = PartLockEvent.Before.openCallback(part(), true, true)) {
            retained = callback.event();
            retained.setLocked(false);
            assertEquals(false, retained.locked());
            assertEquals(true, retained.requestedLocked());
        }

        assertThrows(IllegalStateException.class, () -> retained.setLocked(true));
        assertThrows(IllegalStateException.class, () -> retained.cancel("late"));
    }

    private static Part part() {
        return new Part() {
            @Override
            public PartId id() {
                return new PartId("PartArmL");
            }

            @Override
            public String name() {
                return "Arm L";
            }

            @Override
            public void setName(final String name) {}

            @Override
            public float getOpacity() {
                return 0.5F;
            }

            @Override
            public int parentIndex() {
                return -1;
            }

            @Override
            public void setOpacity(final float opacity) {}
        };
    }
}
