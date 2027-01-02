package dev.turboism.bootstrap.contributor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.bootstrap.contributor.lifecycle.EditApiDispatchHookContributor;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EditApiDispatchHookCleanupTest {

    @Test
    void failureToCloseDispatcherStillRemovesEveryToggleResource() {
        final List<String> closed = new ArrayList<>();
        final IllegalStateException dispatchFailure = new IllegalStateException("dispatcher");
        final IllegalArgumentException toggleFailure = new IllegalArgumentException("toggle");

        final Exception failure = assertThrows(
                Exception.class,
                () -> EditApiDispatchHookContributor.closeResources(
                        List.of(() -> closed.add("first"), () -> {
                            closed.add("second");
                            throw toggleFailure;
                        }),
                        () -> {
                            closed.add("dispatcher");
                            throw dispatchFailure;
                        }));

        assertEquals(List.of("dispatcher", "second", "first"), closed);
        assertSame(dispatchFailure, failure);
        assertEquals(List.of(toggleFailure), List.of(failure.getSuppressed()));
    }

    @Test
    void fatalDispatcherErrorPrioritizedOverSecondaryToggleException() {
        final List<String> closed = new ArrayList<>();
        final OutOfMemoryError fatal = new OutOfMemoryError("dispatcher fatal");
        final IllegalStateException secondary = new IllegalStateException("toggle cleanup failure");

        final OutOfMemoryError thrown = assertThrows(
                OutOfMemoryError.class,
                () -> EditApiDispatchHookContributor.closeResources(
                        List.of(() -> closed.add("first"), () -> {
                            closed.add("second");
                            throw secondary;
                        }),
                        () -> {
                            closed.add("dispatcher");
                            throw fatal;
                        }));

        assertEquals(List.of("dispatcher", "second", "first"), closed);
        assertSame(fatal, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(secondary, thrown.getSuppressed()[0]);
    }

    @Test
    void subsequentFatalToggleErrorPromotedOverPrimaryDispatcherException() {
        final List<String> closed = new ArrayList<>();
        final IllegalStateException primary = new IllegalStateException("dispatcher failure");
        final OutOfMemoryError fatal = new OutOfMemoryError("toggle fatal");

        final OutOfMemoryError thrown = assertThrows(
                OutOfMemoryError.class,
                () -> EditApiDispatchHookContributor.closeResources(
                        List.of(() -> closed.add("first"), () -> {
                            closed.add("second");
                            throw fatal;
                        }),
                        () -> {
                            closed.add("dispatcher");
                            throw primary;
                        }));

        assertEquals(List.of("dispatcher", "second", "first"), closed);
        assertSame(fatal, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(primary, thrown.getSuppressed()[0]);
    }

    @Test
    void failedCreationStillClosesResourcesWhenNoDispatcherExists() throws Exception {
        final List<String> closed = new ArrayList<>();

        EditApiDispatchHookContributor.closeResources(List.of(() -> closed.add("toggle")), null);

        assertEquals(List.of("toggle"), closed);
    }
}
