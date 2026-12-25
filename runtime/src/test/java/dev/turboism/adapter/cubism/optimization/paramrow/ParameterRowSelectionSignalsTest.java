package dev.turboism.adapter.cubism.optimization.paramrow;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.plugin.Registration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class ParameterRowSelectionSignalsTest {

    @Test
    void sessionBrokersIsolateSelectionSignalsAndCleanUpOnClose() {
        final RuntimeEventBroker firstBroker = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker secondBroker = RuntimeEventBroker.synchronousOnly();
        final AtomicInteger firstCount = new AtomicInteger();
        final AtomicInteger secondCount = new AtomicInteger();

        final Registration firstSession = ParameterRowSelectionSignals.attachEventBroker(firstBroker);
        final Registration firstObserver =
                ParameterRowSelectionSignals.subscribe(firstBroker, firstCount::incrementAndGet);
        try {
            ParameterRowSelectionSignals.fire();
            assertEquals(1, firstCount.get());
            assertEquals(0, secondCount.get());

            // Switching to a second session broker must not leak signals back to the first session.
            final Registration secondSession = ParameterRowSelectionSignals.attachEventBroker(secondBroker);
            final Registration secondObserver =
                    ParameterRowSelectionSignals.subscribe(secondBroker, secondCount::incrementAndGet);
            try {
                ParameterRowSelectionSignals.fire();
                assertEquals(1, firstCount.get());
                assertEquals(1, secondCount.get());

                secondObserver.close();
                ParameterRowSelectionSignals.fire();
                assertEquals(1, secondCount.get());
            } finally {
                secondSession.close();
            }
        } finally {
            firstObserver.close();
            firstSession.close();
        }
    }
}
