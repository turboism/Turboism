package dev.turboism.sdk.cubism.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class ModelUpdateEventTest {
    @Test
    void acceptsOnlyUpdateModelCorrelations() {
        final CubismOperationEvent update = operation(CubismOperation.UPDATE_MODEL);

        assertEquals(update, new ModelUpdateEvent.Before(update).operation());
        assertEquals(update, new ModelUpdateEvent.On(update).operation());
        final ModelUpdateEvent.After defaultAfter = new ModelUpdateEvent.After(update);
        assertEquals(update, defaultAfter.operation());
        assertTrue(defaultAfter.confirmed());

        final ModelUpdateEvent.After unconfirmedAfter = new ModelUpdateEvent.After(update, false);
        assertEquals(update, unconfirmedAfter.operation());
        assertFalse(unconfirmedAfter.confirmed());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelUpdateEvent.Before(operation(CubismOperation.OPEN_DOCUMENT)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelUpdateEvent.After(operation(CubismOperation.OPEN_DOCUMENT), false));
    }

    private static CubismOperationEvent operation(final CubismOperation operation) {
        return new CubismOperationEvent(
                1L, operation, CubismOperationOrigin.TURBOISM_API, Optional.of("ModelA"), Optional.empty());
    }
}
