package dev.turboism.mapping.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Pins the obfuscated Scene palette owners and members against the reviewed {@code scene-table}.
 *
 * <p>The profile reads the baseline row only, so the test proves that every reviewed release
 * declares the same names and that the pinned selectors carry them.</p>
 */
class CubismSceneTableProfileTest {

    private static final String TABLE = "scene-table";
    private static final String CONTROLLER_OWNER = "com/live2d/cubism/view/palette/scene/b";
    private static final String LISTENER_OWNER = "com/live2d/cubism/view/palette/scene/m";
    private static final String SWING_TABLE_OWNER = "com/live2d/ui/swingImpl/E";
    private static final String SWITCH_CONTEXT_OWNER = "com/live2d/util/a/a";

    private static final List<String> VERSIONS =
            List.copyOf(ReviewedResourceTable.load(TABLE).keySet());
    private static final Map<String, String> BASELINE = ReviewedResourceTable.values(TABLE, VERSIONS.get(0));
    private static final Map<String, StaticSelector> BY_ALIAS = CubismSceneTableProfile.REVIEWED_SELECTORS.stream()
            .collect(Collectors.toMap(StaticSelector::alias, selector -> selector));

    @Test
    void everyReviewedReleaseDeclaresTheSameObfuscatedNames() {
        for (final String version : VERSIONS) {
            assertEquals(BASELINE, ReviewedResourceTable.values(TABLE, version), version);
        }
    }

    @Test
    void thePinnedOwnersComeFromTheTable() {
        assertEquals(CONTROLLER_OWNER, BASELINE.get("controllerOwner"));
        assertEquals(LISTENER_OWNER, BASELINE.get("listenerOwner"));
        assertEquals(SWING_TABLE_OWNER, BASELINE.get("swingTableOwner"));
        assertEquals(SWITCH_CONTEXT_OWNER, BASELINE.get("switchContextOwner"));
        assertEquals(
                CONTROLLER_OWNER,
                BY_ALIAS.get(CubismSceneTableProfile.CONTROLLER_CLASS).ownerInternalName());
        assertEquals(
                LISTENER_OWNER,
                BY_ALIAS.get(CubismSceneTableProfile.LISTENER_CLASS).ownerInternalName());
    }

    @Test
    void thePinnedMembersComeFromTheTable() {
        assertEquals(
                BASELINE.get("controllerTableDataField"),
                BY_ALIAS.get(CubismSceneTableProfile.CONTROLLER_TABLE_DATA).memberName());
        assertEquals(
                BASELINE.get("listenerPaletteField"),
                BY_ALIAS.get(CubismSceneTableProfile.LISTENER_PALETTE).memberName());
        assertEquals(
                BASELINE.get("controllerCompletePackMethod"),
                BY_ALIAS.get(CubismSceneTableProfile.CONTROLLER_COMPLETE_PACK).memberName());
        assertEquals(
                BASELINE.get("controllerTableMethod"),
                BY_ALIAS.get(CubismSceneTableProfile.CONTROLLER_TABLE).memberName());
        assertEquals(
                BASELINE.get("controllerSelectedRowMethod"),
                BY_ALIAS.get(CubismSceneTableProfile.CONTROLLER_SELECTED_ROW).memberName());
        assertEquals(
                BASELINE.get("controllerSelectRowMethod"),
                BY_ALIAS.get(CubismSceneTableProfile.CONTROLLER_SELECT_ROW).memberName());
        assertEquals(
                BASELINE.get("controllerSelectRowFallbackMethod"),
                BY_ALIAS.get(CubismSceneTableProfile.CONTROLLER_SELECT_ROW_FALLBACK)
                        .memberName());
        assertEquals(
                BASELINE.get("controllerContentMethod"),
                BY_ALIAS.get(CubismSceneTableProfile.CONTROLLER_CONTENT).memberName());
    }

    @Test
    void theObfuscatedTypeDescriptorsFollowTheTable() {
        assertEquals(
                "()L" + SWING_TABLE_OWNER + ";",
                BY_ALIAS.get(CubismSceneTableProfile.TABLE_SWING).descriptor());
        assertTrue(BY_ALIAS.get(CubismSceneTableProfile.DOCUMENT_SWITCH_SCENE_DEFAULT)
                .descriptor()
                .contains("L" + SWITCH_CONTEXT_OWNER + ";"));
    }
}
