package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService.UserDataSnapshot;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeOwUserDataBridgeTest {

    @Test
    void hostProfileCoversAllTwentyOneReviewedCubismVersionsWithDualGenerationSplit() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, OwUserDataHostProfile.reviewedVersions());

        int v1Count = 0;
        int v2Count = 0;
        for (final String version : reviewed) {
            final OwUserDataHostProfile profile = OwUserDataHostProfile.requireVersion(version);
            assertEquals(version, profile.version());
            assertNotNull(profile.projectDirtySetter());
            if (profile.isV1()) {
                v1Count++;
                assertNotNull(profile.v1ProjectUserDataGetter());
                assertNotNull(profile.v1UserDataClass());
            } else {
                assertTrue(profile.isV2());
                v2Count++;
                assertNotNull(profile.appProjectClass());
                assertNotNull(profile.appProjectUserDataHolderGetter());
                assertNotNull(profile.appProjectImportUserDataMethod());
                assertNotNull(profile.appProjectUnloadUserDataMethod());
            }
        }
        assertEquals(11, v1Count);
        assertEquals(10, v2Count);
    }

    @Test
    void failsClosedWhenViewerClosedOrProjectMissing() {
        final OwUserDataHostProfile profile = latestV2Profile();
        final OwUserDataService closed =
                new NativeOwUserDataBridge(() -> null, profile, getClass().getClassLoader());
        assertThrows(IllegalStateException.class, closed::listUserData);
        assertThrows(IllegalStateException.class, closed::unloadUserData);
    }

    @Test
    void v2ListsImportsAndUnloadsUserData(@TempDir final Path tempDir) throws Exception {
        final OwUserDataHostProfile profile = latestV2Profile();
        final Path userDataFile = Files.writeString(tempDir.resolve("model.userdata3.json"), "{}");

        final FakeV2AppProject appProject = new FakeV2AppProject();
        final FakeV2Project project = new FakeV2Project(appProject);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);

        final OwUserDataService service =
                new NativeOwUserDataBridge(() -> session, profile, getClass().getClassLoader());

        final UserDataSnapshot empty = service.listUserData();
        assertFalse(empty.loaded());
        assertTrue(empty.entries().isEmpty());

        final UserDataSnapshot imported = service.importUserData(userDataFile);
        assertTrue(imported.loaded());
        assertEquals(userDataFile.toAbsolutePath().normalize().toString(), imported.filePath());
        assertEquals(1, imported.entries().size());
        assertEquals("ArtMesh", imported.entries().get(0).targetType());
        assertEquals("D_EYE", imported.entries().get(0).targetId());
        assertEquals("highlight", imported.entries().get(0).value());
        assertTrue(project.dirty);

        final UserDataSnapshot unloaded = service.unloadUserData();
        assertFalse(unloaded.loaded());
        assertTrue(unloaded.entries().isEmpty());
    }

    @Test
    void v2ImportFailurePropagatesHostStatusWithoutDirtyingOrRefreshingSnapshot(@TempDir final Path tempDir)
            throws Exception {
        final OwUserDataHostProfile profile = latestV2Profile();
        final Path userDataFile = Files.writeString(tempDir.resolve("model.userdata3.json"), "{}");
        final Path existingFile = Files.writeString(tempDir.resolve("existing.userdata3.json"), "{}");

        final FakeV2AppProject appProject = new FakeV2AppProject();
        appProject.b(existingFile.toFile());
        final FakeV2Project project = new FakeV2Project(appProject);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);
        final OwUserDataService service =
                new NativeOwUserDataBridge(() -> session, profile, getClass().getClassLoader());

        appProject.importStatus = FakeV2ImportStatus.FAILED_INVALID_FILE;
        final IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> service.importUserData(userDataFile));
        assertTrue(failure instanceof OwViewerSessionKernel.HostStatusFailure);
        final OwViewerSessionKernel.HostStatusFailure statusFailure = (OwViewerSessionKernel.HostStatusFailure) failure;
        assertEquals("FAILED_INVALID_FILE", statusFailure.hostStatus());
        assertTrue(statusFailure.getMessage().contains("FAILED_INVALID_FILE"), statusFailure.getMessage());
        assertTrue(statusFailure.getMessage().contains(userDataFile.toString()), statusFailure.getMessage());
        assertFalse(project.dirty);

        final UserDataSnapshot retained = service.listUserData();
        assertTrue(retained.loaded());
        assertEquals(existingFile.toAbsolutePath().normalize().toString(), retained.filePath());
    }

    @Test
    void v1ListsAndUnloadsUserData() {
        final OwUserDataHostProfile profile = firstV1Profile();
        final FakeV1Node node = new FakeV1Node("ArtMesh", "D_HAIR", "gloss");
        final FakeV1Parsed parsed = new FakeV1Parsed(List.of(node));
        final FakeV1Json json = new FakeV1Json(new File("/tmp/v1.userdata3.json"), parsed);
        final FakeV1UserData userData = new FakeV1UserData(json);
        final FakeV1Project project = new FakeV1Project(userData);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);

        final OwUserDataService service =
                new NativeOwUserDataBridge(() -> session, profile, getClass().getClassLoader());

        final UserDataSnapshot listed = service.listUserData();
        assertTrue(listed.loaded());
        assertEquals("/tmp/v1.userdata3.json", listed.filePath());
        assertEquals(1, listed.entries().size());
        assertEquals("D_HAIR", listed.entries().get(0).targetId());
        assertEquals("gloss", listed.entries().get(0).value());

        final UserDataSnapshot unloaded = service.unloadUserData();
        assertFalse(unloaded.loaded());
        assertTrue(userData.deleted);
        assertTrue(project.dirty);
    }

    private static OwUserDataHostProfile latestV2Profile() {
        return ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted()
                .map(OwUserDataHostProfile::requireVersion)
                .filter(OwUserDataHostProfile::isV2)
                .reduce((first, second) -> second)
                .orElseThrow();
    }

    private static OwUserDataHostProfile firstV1Profile() {
        return ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted()
                .map(OwUserDataHostProfile::requireVersion)
                .filter(OwUserDataHostProfile::isV1)
                .findFirst()
                .orElseThrow();
    }

    /** Mirrors the reviewed v2 {@code OWAppProject} UserData import status enum. */
    public enum FakeV2ImportStatus {
        SUCCEED,
        FAILED_INVALID_FILE
    }

    public static final class FakeV2Item {
        public String a() {
            return "ArtMesh";
        }

        public String b() {
            return "D_EYE";
        }

        public String c() {
            return "highlight";
        }
    }

    public static final class FakeV2Entry {
        private final File file;

        FakeV2Entry(final File file) {
            this.file = file;
        }

        public File getFile() {
            return file;
        }

        public List<FakeV2Item> getUserDataList() {
            return List.of(new FakeV2Item());
        }
    }

    public static final class FakeV2Holder {
        FakeV2Entry entry;

        public FakeV2Entry b() {
            return entry;
        }
    }

    public static final class FakeV2AppProject {
        private final FakeV2Holder holder = new FakeV2Holder();
        FakeV2ImportStatus importStatus = FakeV2ImportStatus.SUCCEED;

        public FakeV2Holder g() {
            return holder;
        }

        public FakeV2ImportStatus b(final File file) {
            if (importStatus != FakeV2ImportStatus.SUCCEED) {
                return importStatus;
            }
            holder.entry = new FakeV2Entry(file);
            return importStatus;
        }

        public void q() {
            holder.entry = null;
        }
    }

    public static final class FakeV2Project {
        private final FakeV2AppProject appProject;
        boolean dirty;

        FakeV2Project(final FakeV2AppProject appProject) {
            this.appProject = appProject;
        }

        public FakeV2AppProject getOwProject() {
            return appProject;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }
    }

    public static final class FakeV1Node {
        public final String a;
        public final String b;
        public final String c;

        FakeV1Node(final String target, final String id, final String value) {
            this.a = target;
            this.b = id;
            this.c = value;
        }
    }

    public static final class FakeV1Parsed {
        public final List<FakeV1Node> c;

        FakeV1Parsed(final List<FakeV1Node> nodes) {
            this.c = nodes;
        }
    }

    public static final class FakeV1Json {
        private final File file;
        private final FakeV1Parsed parsed;

        FakeV1Json(final File file, final FakeV1Parsed parsed) {
            this.file = file;
            this.parsed = parsed;
        }

        public File b() {
            return file;
        }

        public FakeV1Parsed a() {
            return parsed;
        }
    }

    public static final class FakeV1UserData {
        private final FakeV1Json json;
        boolean deleted;

        FakeV1UserData(final FakeV1Json json) {
            this.json = json;
        }

        public FakeV1Json getUserDataJson() {
            return json;
        }

        public void delete() {
            this.deleted = true;
        }
    }

    public static final class FakeV1Project {
        private FakeV1UserData userData;
        boolean dirty;

        FakeV1Project(final FakeV1UserData userData) {
            this.userData = userData;
        }

        public FakeV1UserData getUserData() {
            return userData;
        }

        public void setUserData(final FakeV1UserData userData) {
            this.userData = userData;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }
    }
}
