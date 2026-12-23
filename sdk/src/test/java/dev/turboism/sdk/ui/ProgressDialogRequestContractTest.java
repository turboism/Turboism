package dev.turboism.sdk.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ProgressDialogRequestContractTest {

    @Test
    void constructsNonCancellableAndCancellableRequests() {
        final ProgressDialogRequest plain = new ProgressDialogRequest("batch.import", "Importing", "Starting...");
        assertEquals("batch.import", plain.id());
        assertEquals("Importing", plain.title());
        assertEquals("Starting...", plain.initialMessage());
        assertNull(plain.cancelLabel());
        assertNull(plain.onCancel());
        assertFalse(plain.cancellable());

        final AtomicBoolean cancelled = new AtomicBoolean();
        final ProgressDialogRequest cancellable = plain.withCancel("Cancel", () -> cancelled.set(true));
        assertTrue(cancellable.cancellable());
        assertEquals("Cancel", cancellable.cancelLabel());
        cancellable.onCancel().run();
        assertTrue(cancelled.get());
    }

    @Test
    void rejectsInvalidBoundsAndCancelCallbackWithoutLabel() {
        assertThrows(IllegalArgumentException.class, () -> new ProgressDialogRequest(" ", "Title", "Msg"));
        assertThrows(IllegalArgumentException.class, () -> new ProgressDialogRequest("id", " ", "Msg"));
        assertThrows(NullPointerException.class, () -> new ProgressDialogRequest("id", "Title", null));
        assertThrows(IllegalArgumentException.class, () -> new ProgressDialogRequest("id", "Title", "Msg", " ", null));
        assertThrows(
                IllegalArgumentException.class, () -> new ProgressDialogRequest("id", "Title", "Msg", null, () -> {}));
    }

    @Test
    void unavailableServiceFailsClosedForOpenProgressDialog() {
        final ProgressDialogRequest request = new ProgressDialogRequest("id", "Title", "Msg");
        assertThrows(
                UnsupportedOperationException.class,
                () -> UiHostCapabilityService.unavailable().openProgressDialog(request));
        assertThrows(
                NullPointerException.class,
                () -> UiHostCapabilityService.unavailable().openProgressDialog(null));
    }
}
