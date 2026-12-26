package dev.turboism.sdk.cubism.owproject;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ViewerWindowState;
import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectCapabilities;
import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectStateSnapshot;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

final class OwProjectServiceTest {

    @Test
    void unavailableSentinelFailsClosedOnEveryOperation() {
        final OwProjectService unavailable = OwProjectService.unavailable();
        assertThrows(IllegalStateException.class, unavailable::capabilities);
        assertThrows(IllegalStateException.class, unavailable::readState);
        assertThrows(IllegalStateException.class, unavailable::saveProject);
        assertThrows(IllegalStateException.class, () -> unavailable.saveProjectAs(Path.of("sample.model3.json")));
        assertThrows(IllegalStateException.class, () -> unavailable.saveProjectAs((UserFileHandle) null));
        assertThrows(IllegalStateException.class, () -> unavailable.setDirty(true));
    }

    @Test
    void snapshotsAndViewerWindowStatePreserveDefaultsAndCompatibility() {
        final ProjectCapabilities caps = new ProjectCapabilities(true, true, true, true, null);
        assertEquals("", caps.unavailableReason());

        final ProjectStateSnapshot state = new ProjectStateSnapshot(true, null, null, true);
        assertEquals("", state.projectPath());
        assertEquals("", state.model3JsonName());

        final ViewerWindowState legacyCtor =
                new ViewerWindowState(true, true, false, true, "/tmp/a.model3.json", "Smile", 2, true);
        assertEquals("", legacyCtor.model3JsonName());
        assertFalse(legacyCtor.dirty());

        final ViewerWindowState full = new ViewerWindowState(
                true, true, false, true, "/tmp/a.model3.json", "Smile", 2, true, "a.model3.json", true);
        assertEquals("a.model3.json", full.model3JsonName());
        assertEquals(true, full.dirty());
    }
}
