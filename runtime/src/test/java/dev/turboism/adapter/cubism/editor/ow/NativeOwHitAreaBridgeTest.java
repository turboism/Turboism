package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.HitAreaSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class NativeOwHitAreaBridgeTest {

    @Test
    void hostProfileCoversAllTwentyOneReviewedCubismVersions() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, OwHitAreaHostProfile.reviewedVersions());

        for (final String version : reviewed) {
            final OwHitAreaHostProfile profile = OwHitAreaHostProfile.requireVersion(version);
            assertEquals(version, profile.version());
            assertNotNull(profile.hitAreaSdkClass());
            assertNotNull(profile.projectModelGetter());
            assertNotNull(profile.modelHitAreasGetter());
            assertNotNull(profile.hitAreaNameGetter());
            assertNotNull(profile.hitAreaNameSetter());
        }
    }

    @Test
    void failsClosedWhenViewerClosedOrProjectMissing() {
        final String latestVersion = ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .max(String::compareTo)
                .orElseThrow();
        final OwHitAreaHostProfile profile = OwHitAreaHostProfile.requireVersion(latestVersion);

        final OwHitAreaService closed =
                new NativeOwHitAreaBridge(() -> null, profile, getClass().getClassLoader());
        assertThrows(IllegalStateException.class, closed::listHitAreas);
        assertThrows(IllegalStateException.class, () -> closed.hitArea("Head"));
        assertThrows(IllegalStateException.class, closed::listAvailableDrawables);
        assertThrows(IllegalStateException.class, () -> closed.createHitArea("D_HEAD", "Head"));
        assertThrows(IllegalStateException.class, () -> closed.renameHitArea("Head", "Head2"));
        assertThrows(IllegalStateException.class, () -> closed.bindHitAreaDrawable("Head", "D_BODY"));
        assertThrows(IllegalStateException.class, () -> closed.deleteHitArea("Head"));

        final NativeOwWindowController.LiveOwSession noProject =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), null, new Object(), null, null);
        final OwHitAreaService missingProject =
                new NativeOwHitAreaBridge(() -> noProject, profile, getClass().getClassLoader());
        assertThrows(IllegalStateException.class, missingProject::listHitAreas);
    }

    @Test
    void readsRenamesAndDeletesHitAreasAndListsAvailableDrawables() {
        final String latestVersion = ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .max(String::compareTo)
                .orElseThrow();
        final OwHitAreaHostProfile profile = OwHitAreaHostProfile.requireVersion(latestVersion);

        final FakeDrawableView dHead = new FakeDrawableView("ArtMeshHead");
        final FakeDrawableView dBody = new FakeDrawableView("ArtMeshBody");
        final FakeHitArea head = new FakeHitArea("HitHead", "Head", dHead);
        final FakeHitArea body = new FakeHitArea("HitBody", "Body", dBody);
        final FakeModel model = new FakeModel(List.of(head, body), List.of(dHead, dBody));
        final FakeProject project = new FakeProject(model);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);

        final OwHitAreaService service =
                new NativeOwHitAreaBridge(() -> session, profile, getClass().getClassLoader());

        final List<HitAreaSnapshot> initial = service.listHitAreas();
        assertEquals(2, initial.size());
        assertEquals("Head", initial.get(0).name());
        assertEquals("ArtMeshHead", initial.get(0).drawableId());

        final HitAreaSnapshot byName = service.hitArea("Body");
        assertEquals("HitBody", byName.id());
        assertEquals("ArtMeshBody", byName.drawableId());

        assertEquals(List.of("ArtMeshHead", "ArtMeshBody"), service.listAvailableDrawables());

        final HitAreaSnapshot renamed = service.renameHitArea("Head", "Face");
        assertEquals("Face", renamed.name());
        assertTrue(project.dirty);

        final List<HitAreaSnapshot> afterDelete = service.deleteHitArea("Face");
        assertEquals(1, afterDelete.size());
        assertEquals("Body", afterDelete.get(0).name());
    }

    public static final class FakeDrawableId {
        private final String value;

        FakeDrawableId(final String value) {
            this.value = value;
        }

        public String getIdString() {
            return value;
        }

        @Override
        public String toString() {
            return value;
        }
    }

    public static final class FakeDrawableView {
        private final FakeDrawableId id;

        FakeDrawableView(final String id) {
            this.id = new FakeDrawableId(id);
        }

        public FakeDrawableId getId() {
            return id;
        }
    }

    public static final class FakeCoreModel {
        private final FakeDrawableView[] drawables;

        FakeCoreModel(final List<FakeDrawableView> drawables) {
            this.drawables = drawables.toArray(FakeDrawableView[]::new);
        }

        public FakeDrawableView[] getDrawableViews() {
            return drawables;
        }
    }

    public static final class FakeHitArea {
        private final String id;
        private String name;
        private final FakeDrawableView drawable;

        FakeHitArea(final String id, final String name, final FakeDrawableView drawable) {
            this.id = id;
            this.name = name;
            this.drawable = drawable;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public FakeDrawableView getDrawable() {
            return drawable;
        }
    }

    public static final class FakeModel {
        private final List<FakeHitArea> hitAreas;
        private final FakeCoreModel coreModel;

        FakeModel(final List<FakeHitArea> hitAreas, final List<FakeDrawableView> drawables) {
            this.hitAreas = new ArrayList<>(hitAreas);
            this.coreModel = new FakeCoreModel(drawables);
        }

        public List<FakeHitArea> getHitAreas() {
            return hitAreas;
        }

        public FakeCoreModel getSdkModel() {
            return coreModel;
        }

        public void updateModel() {}
    }

    public static final class FakeProject {
        private final FakeModel model;
        boolean dirty;

        FakeProject(final FakeModel model) {
            this.model = model;
        }

        public FakeModel getModel() {
            return model;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }
    }
}
