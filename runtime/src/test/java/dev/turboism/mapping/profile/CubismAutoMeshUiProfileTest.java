package dev.turboism.mapping.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.mapping.verification.ReviewedResourceTable;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Pins the obfuscated auto-mesh UI names against the reviewed {@code automesh-ui} table.
 *
 * <p>The profile reads the baseline row only, so the test proves that every reviewed release
 * declares the same names and that the published constants equal them.</p>
 */
class CubismAutoMeshUiProfileTest {

    private static final String TABLE = "automesh-ui";
    private static final String POPUP_MENU_TYPE = "com.live2d.ui.menu.k";
    private static final String GROW_TYPE = "com.live2d.ui.container.a.c";
    private static final String ALIGNMENT_TYPE = "com.live2d.ui.a.a";
    private static final String EVENT_TYPE = "com.live2d.ui.event.z";
    private static final String EVENT_DIRECT_UPDATE_FIELD = "d";
    private static final String INSPECTOR_EVENT_TYPE = "com.live2d.inspector.e";

    @Test
    void everyReviewedReleaseDeclaresTheSameObfuscatedNames() {
        final List<String> versions =
                List.copyOf(ReviewedResourceTable.load(TABLE).keySet());
        final Map<String, String> baseline = ReviewedResourceTable.values(TABLE, versions.get(0));
        for (final String version : versions) {
            assertEquals(baseline, ReviewedResourceTable.values(TABLE, version), version);
        }
    }

    @Test
    void thePublishedConstantsAreTheTableValues() {
        assertEquals(POPUP_MENU_TYPE, CubismAutoMeshUiProfile.POPUP_MENU_TYPE);
        assertEquals(GROW_TYPE, CubismAutoMeshUiProfile.GROW_TYPE);
        assertEquals(ALIGNMENT_TYPE, CubismAutoMeshUiProfile.ALIGNMENT_TYPE);
        assertEquals(EVENT_TYPE, CubismAutoMeshUiProfile.EVENT_TYPE);
        assertEquals(EVENT_DIRECT_UPDATE_FIELD, CubismAutoMeshUiProfile.EVENT_DIRECT_UPDATE_FIELD);
        assertEquals(INSPECTOR_EVENT_TYPE, CubismAutoMeshUiProfile.INSPECTOR_EVENT_TYPE);
    }
}
