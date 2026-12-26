package dev.turboism.sdk.cubism.owdiagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.DiagnosticsCapabilities;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.ModelStatisticsSnapshot;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderEntry;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderItemType;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderSnapshot;
import java.util.List;
import org.junit.jupiter.api.Test;

final class OwDiagnosticsServiceTest {

    @Test
    void unavailableSentinelFailsClosedOnEveryOperation() {
        final OwDiagnosticsService unavailable = OwDiagnosticsService.unavailable();
        assertThrows(IllegalStateException.class, unavailable::capabilities);
        assertThrows(IllegalStateException.class, unavailable::readStatistics);
        assertThrows(IllegalStateException.class, unavailable::readRenderOrder);
    }

    @Test
    void snapshotsNormalizeOptionalFieldsAndValidateTypes() {
        assertEquals("", new DiagnosticsCapabilities(true, false, false, null).unavailableReason());
        assertEquals("", new ModelStatisticsSnapshot(null, 100, 100, 1, 2, 3, 0, null, false).statisticsText());
        final RenderOrderSnapshot ro = new RenderOrderSnapshot(false, null, null);
        assertEquals(List.of(), ro.entries());
        assertEquals("", ro.unavailableReason());
        assertEquals("", new RenderOrderEntry(0, null, RenderOrderItemType.DRAWABLE, 500).id());
        assertThrows(NullPointerException.class, () -> new RenderOrderEntry(0, "D0", null, 500));
    }
}
