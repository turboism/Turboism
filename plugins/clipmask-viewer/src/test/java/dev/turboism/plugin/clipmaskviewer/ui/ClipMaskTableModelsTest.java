package dev.turboism.plugin.clipmaskviewer.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskViewerState;
import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.test.plugin.FakePluginContext;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClipMaskTableModelsTest {

    @Test
    void maskPrimaryModelRowsFollowMaskUsersOrderAndRenderCells() {
        final StateFixture fixture = new StateFixture(
                record("mask-1", "ArtMesh_9", false),
                record("user-1", "A", false, "mask-1", "mask-2"),
                record("user-2", "B", false, "mask-1"));
        final ClipMaskTableModels.MaskPrimaryTableModel model =
                new ClipMaskTableModels.MaskPrimaryTableModel(fixture.state, fixture.localization);

        assertEquals(2, model.getRowCount());
        assertEquals(4, model.getColumnCount());
        assertEquals("mask-1", model.getMaskGuidAt(0));
        assertEquals("mask-2", model.getMaskGuidAt(1));
        assertEquals("table.mask.column", model.getColumnName(0));
        assertEquals("table.id", model.getColumnName(1));
        assertEquals("table.type.column", model.getColumnName(2));
        assertEquals("table.masks.column", model.getColumnName(3));
        assertEquals("mask-1", model.getValueAt(0, 0));
        assertEquals("ArtMesh_9", model.getValueAt(0, 1));
        assertEquals("target.kind.art_mesh", model.getValueAt(0, 2));
        // mask without its own record: no GUID, no "not found" text, id falls back to —
        assertEquals("value.none", model.getValueAt(1, 0));
        assertEquals("value.none", model.getValueAt(1, 1));
        assertEquals("value.none", model.getValueAt(1, 2));
        assertTrue(String.valueOf(model.getValueAt(0, 3)).contains("user-1"));
        assertTrue(String.valueOf(model.getValueAt(0, 3)).contains("user-2"));
    }

    @Test
    void userPrimaryModelPutsDupeBucketMembersFirst() {
        final StateFixture fixture = new StateFixture(
                record("plain-1", "Plain One", false, "mask-9"),
                record("dupe-1", "Dupe One", false, "mask-1", "mask-2"),
                record("dupe-2", "Dupe Two", false, "mask-2", "mask-1"),
                record("plain-2", "Plain Two", false, "mask-9"));
        final ClipMaskTableModels.UserPrimaryTableModel model =
                new ClipMaskTableModels.UserPrimaryTableModel(fixture.state, fixture.localization);

        assertEquals(4, model.getRowCount());
        assertEquals(4, model.getColumnCount());
        assertEquals("dupe-1", model.getUserAt(0).guid());
        assertEquals("dupe-2", model.getUserAt(1).guid());
        assertEquals("plain-1", model.getUserAt(2).guid());
        assertEquals("plain-2", model.getUserAt(3).guid());
        assertEquals("table.user.column", model.getColumnName(0));
        assertEquals("table.id", model.getColumnName(1));
        assertEquals("table.type.column", model.getColumnName(2));
        assertEquals("table.users.column", model.getColumnName(3));
        assertEquals("dupe-1", model.getValueAt(0, 0));
        assertEquals("Dupe One", model.getValueAt(0, 1));
        assertEquals("target.kind.art_mesh", model.getValueAt(0, 2));
        assertTrue(String.valueOf(model.getValueAt(0, 3)).contains("mask-1"));
        assertTrue(String.valueOf(model.getValueAt(0, 3)).contains("mask-2"));
    }

    @Test
    void userPrimaryModelRendersEmptyIdAsNoneAndInvertedMarker() {
        final StateFixture fixture =
                new StateFixture(record("plain-1", "", false, "mask-9"), record("inv-1", "InvId", true, "mask-9"));
        final ClipMaskTableModels.UserPrimaryTableModel model =
                new ClipMaskTableModels.UserPrimaryTableModel(fixture.state, fixture.localization);

        assertEquals("InvId", model.getValueAt(0, 1));
        assertEquals("value.none", model.getValueAt(1, 1));
        assertEquals("inv-1" + "  " + "node.inverted", model.getValueAt(0, 0));
        assertEquals("plain-1", model.getValueAt(1, 0));
        assertFalse(String.valueOf(model.getValueAt(0, 0)).contains("InvId"));
    }

    @Test
    void userPrimaryModelOmitsRecordsWithoutMasks() {
        final StateFixture fixture =
                new StateFixture(record("user-1", "A", false, "mask-1"), record("empty-1", "E", false));
        final ClipMaskTableModels.UserPrimaryTableModel model =
                new ClipMaskTableModels.UserPrimaryTableModel(fixture.state, fixture.localization);

        assertEquals(1, model.getRowCount());
        assertEquals("user-1", model.getUserAt(0).guid());
    }

    @Test
    void highlightedGuidsMarkMatchingRows() {
        final StateFixture fixture =
                new StateFixture(record("user-1", "A", false, "mask-1"), record("user-2", "B", false, "mask-2"));
        final ClipMaskTableModels.MaskPrimaryTableModel maskModel =
                new ClipMaskTableModels.MaskPrimaryTableModel(fixture.state, fixture.localization);
        final ClipMaskTableModels.UserPrimaryTableModel userModel =
                new ClipMaskTableModels.UserPrimaryTableModel(fixture.state, fixture.localization);

        maskModel.setHighlightedGuids(Set.of("mask-1"));
        userModel.setHighlightedGuids(Set.of("user-2"));

        assertTrue(maskModel.isRowHighlighted(0));
        assertFalse(maskModel.isRowHighlighted(1));
        assertFalse(userModel.isRowHighlighted(0));
        assertTrue(userModel.isRowHighlighted(1));
    }

    @Test
    void filtersRowsByAllowedTargetKindsAndDisplaysLocalizedTypeColumn() {
        final StateFixture fixture = new StateFixture(
                new ClipMaskRecord("mask-1", "ArtMesh_M", "MaskMesh", false, List.of(), ClipMaskTargetKind.ART_MESH),
                new ClipMaskRecord(
                        "mesh-1", "ArtMesh_1", "MeshUser", false, List.of("mask-1"), ClipMaskTargetKind.ART_MESH),
                new ClipMaskRecord(
                        "path-1", "ArtPath_1", "PathUser", false, List.of("mask-1"), ClipMaskTargetKind.ART_PATH),
                new ClipMaskRecord("part-1", "Part_1", "PartUser", false, List.of("mask-1"), ClipMaskTargetKind.PART),
                new ClipMaskRecord(
                        "alias-1", "Alias_1", "AliasUser", false, List.of("mask-1"), ClipMaskTargetKind.ALIAS));
        final ClipMaskTableModels.MaskPrimaryTableModel maskModel =
                new ClipMaskTableModels.MaskPrimaryTableModel(fixture.state, fixture.localization);
        final ClipMaskTableModels.UserPrimaryTableModel userModel =
                new ClipMaskTableModels.UserPrimaryTableModel(fixture.state, fixture.localization);

        assertEquals(4, userModel.getRowCount());
        userModel.setAllowedTargetKinds(Set.of(ClipMaskTargetKind.PART, ClipMaskTargetKind.ALIAS));
        assertEquals(2, userModel.getRowCount());
        assertEquals("target.kind.alias", userModel.getValueAt(0, 2));
        assertEquals("target.kind.part", userModel.getValueAt(1, 2));

        maskModel.setAllowedTargetKinds(Set.of(ClipMaskTargetKind.PART));
        assertEquals(1, maskModel.getRowCount());
        assertTrue(String.valueOf(maskModel.getValueAt(0, 3)).contains("PartUser"));
        assertFalse(String.valueOf(maskModel.getValueAt(0, 3)).contains("MeshUser"));

        maskModel.setAllowedTargetKinds(Set.of());
        assertEquals(0, maskModel.getRowCount());
    }

    private static final class StateFixture {
        private final ClipMaskViewerState state = new ClipMaskViewerState();
        private final PluginLocalization localization = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

        private StateFixture(final ClipMaskRecord... records) {
            state.refreshData(service(records));
        }
    }

    private static CubismClipMaskService service(final ClipMaskRecord... records) {
        return () -> List.of(records);
    }

    private static ClipMaskRecord record(
            final String guid, final String id, final boolean inverted, final String... masks) {
        return new ClipMaskRecord(guid, id, guid, inverted, List.of(masks));
    }
}
