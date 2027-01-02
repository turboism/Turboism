package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.owmotion.OwMotionService;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionEventSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionGroupSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionPreviewState;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionSnapshot;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeOwMotionBridgeTest {

    @Test
    void hostProfileCoversAllTwentyOneReviewedCubismVersionsWithDualGenerationSplit() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, OwMotionHostProfile.reviewedVersions());

        int v1Count = 0;
        int v2Count = 0;
        for (final String version : reviewed) {
            final OwMotionHostProfile profile = OwMotionHostProfile.requireVersion(version);
            assertEquals(version, profile.version());
            assertNotNull(profile.projectDirtySetter());
            if (profile.isV1()) {
                v1Count++;
                assertNotNull(profile.v1ProjectMotionsGetter());
                assertNotNull(profile.v1MotionClass());
            } else {
                assertTrue(profile.isV2());
                v2Count++;
                assertNotNull(profile.appProjectClass());
                assertNotNull(profile.motionTreeClass());
                assertNotNull(profile.motionEntryClass());
            }
        }
        assertEquals(11, v1Count);
        assertEquals(10, v2Count);
    }

    @Test
    void failsClosedWhenViewerClosedOrProjectMissing() {
        final OwMotionHostProfile profile = latestV2Profile();
        final OwMotionService closed =
                new NativeOwMotionBridge(() -> null, profile, getClass().getClassLoader());
        assertThrows(IllegalStateException.class, closed::listGroups);
        assertThrows(IllegalStateException.class, () -> closed.listMotions(null));
        assertThrows(IllegalStateException.class, () -> closed.motion("Idle_0"));
        assertThrows(IllegalStateException.class, () -> closed.previewPlay("Idle_0"));
        assertThrows(IllegalStateException.class, closed::previewStop);
        assertThrows(IllegalStateException.class, closed::recentEventMessages);
    }

    @Test
    void v2ReadsUpdatesDeletesAndPreviewsMotionsWithEvents() {
        final OwMotionHostProfile profile = latestV2Profile();

        final FakeV2MotionEntry entry = new FakeV2MotionEntry("Idle_0", "/tmp/idle.motion3.json", 2.5f);
        final FakeV2GroupNode idleGroup = new FakeV2GroupNode("Idle", List.of(entry));
        final FakeV2Tree tree = new FakeV2Tree(List.of(idleGroup));
        final FakeV2AppProject appProject = new FakeV2AppProject(tree);
        final FakeV2Project project = new FakeV2Project(appProject);
        final FakeV2PreviewController previewController = new FakeV2PreviewController();
        final FakeV2UiModel uiModel = new FakeV2UiModel(previewController);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), uiModel, project, null, previewController, null);

        final OwMotionService service =
                new NativeOwMotionBridge(() -> session, profile, getClass().getClassLoader());

        final List<MotionGroupSnapshot> groups = service.listGroups();
        assertEquals(1, groups.size());
        assertEquals("Idle", groups.get(0).name());
        assertEquals(List.of("/tmp/idle.motion3.json"), groups.get(0).motionIds());

        final List<MotionSnapshot> motions = service.listMotions("Idle");
        assertEquals(1, motions.size());
        assertEquals("/tmp/idle.motion3.json", motions.get(0).id());
        assertEquals("Idle_0", motions.get(0).name());
        assertEquals(2.5f, motions.get(0).durationSeconds());

        final MotionSnapshot updated = service.updateMotionSettings(
                new MotionSettingsUpdateRequest("Idle_0", true, true, 150, false, 200, false));
        assertTrue(updated.loop());
        assertTrue(updated.fadeInAvailableInLoop());
        assertEquals(150, updated.fadeInOverrideMs());
        assertEquals(200, updated.fadeOutOverrideMs());
        assertTrue(project.dirty);

        final MotionSnapshot clearedAudio = service.clearAudio("Idle_0");
        assertEquals("", clearedAudio.soundFilePath());

        final List<MotionEventSnapshot> events = service.listEvents("Idle_0");
        assertEquals(1, events.size());
        assertEquals(500, events.get(0).timeMs());
        assertEquals("wink", events.get(0).value());

        final MotionPreviewState played = service.previewPlay("Idle_0");
        assertTrue(played.playing());
        assertEquals("/tmp/idle.motion3.json", played.activeMotionId());
        assertEquals(entry.sdkWrapper, previewController.lastPlayedMotion);

        final MotionPreviewState stopped = service.previewStop();
        assertFalse(stopped.playing());
        assertTrue(previewController.motionManager.stopped);

        final List<MotionSnapshot> remaining = service.deleteMotion("Idle_0");
        assertTrue(remaining.isEmpty());
    }

    @Test
    void v2ImportMotionReadsHostStatusAndFailsWithoutDirtyingOnRejection(@TempDir final Path tempDir) throws Exception {
        final OwMotionHostProfile profile = latestV2Profile();
        final FakeV2Tree tree = new FakeV2Tree(new ArrayList<>());
        final FakeV2AppProject appProject = new FakeV2AppProject(tree);
        final FakeV2Project project = new FakeV2Project(appProject);
        final FakeV2PreviewController previewController = new FakeV2PreviewController();
        final FakeV2UiModel uiModel = new FakeV2UiModel(previewController);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), uiModel, project, null, previewController, null);
        final OwMotionService service =
                new NativeOwMotionBridge(() -> session, profile, getClass().getClassLoader());

        final Path motionFile = Files.writeString(tempDir.resolve("wave.motion3.json"), "{}");
        final MotionSnapshot imported = service.importMotion("Idle", motionFile);
        assertEquals("wave.motion3.json", imported.name());
        assertEquals("Idle", imported.groupName());
        assertTrue(project.dirty);
        assertEquals(1, service.listMotions("Idle").size());

        project.dirty = false;
        appProject.importStatus = FakeV2ImportStatus.FAILED_INVALID_FILE;
        final Path rejectedFile = Files.writeString(tempDir.resolve("tap.motion3.json"), "{}");
        final IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> service.importMotion("", rejectedFile));
        assertTrue(failure instanceof OwViewerSessionKernel.HostStatusFailure);
        final OwViewerSessionKernel.HostStatusFailure statusFailure = (OwViewerSessionKernel.HostStatusFailure) failure;
        assertEquals("FAILED_INVALID_FILE", statusFailure.hostStatus());
        assertTrue(statusFailure.getMessage().contains("tap.motion3.json"), statusFailure.getMessage());
        assertFalse(project.dirty);
        assertEquals(1, service.listMotions("Idle").size());
    }

    @Test
    void v1ReadsUpdatesAndPreviewsMotions() {
        final OwMotionHostProfile profile = firstV1Profile();

        final FakeV1MotionData m0 = new FakeV1MotionData("Tap_0", "Tap", "/tmp/tap.motion3.json", 1250);
        final FakeV1Project project = new FakeV1Project(List.of(m0));
        final FakeV1PreviewWidget previewWidget = new FakeV1PreviewWidget();
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, previewWidget, null, null);

        final OwMotionService service =
                new NativeOwMotionBridge(() -> session, profile, getClass().getClassLoader());

        assertEquals(1, service.listGroups().size());
        assertEquals("Tap", service.listGroups().get(0).name());
        assertEquals("/tmp/tap.motion3.json", service.motion("Tap_0").id());
        assertEquals("Tap_0", service.motion("Tap_0").name());

        final MotionSnapshot updated = service.updateMotionSettings(
                new MotionSettingsUpdateRequest("Tap_0", true, false, 100, false, 250, false));
        assertTrue(updated.loop());
        assertEquals(100, updated.fadeInOverrideMs());
        assertEquals(250, updated.fadeOutOverrideMs());

        final MotionPreviewState played = service.previewPlay("Tap_0");
        assertTrue(played.playing());
        assertEquals(m0, previewWidget.lastMotion);

        final MotionPreviewState stopped = service.previewStop();
        assertFalse(stopped.playing());
        assertTrue(previewWidget.motionManager.stopped);
    }

    private static OwMotionHostProfile latestV2Profile() {
        return ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted()
                .map(OwMotionHostProfile::requireVersion)
                .filter(OwMotionHostProfile::isV2)
                .reduce((first, second) -> second)
                .orElseThrow();
    }

    private static OwMotionHostProfile firstV1Profile() {
        return ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted()
                .map(OwMotionHostProfile::requireVersion)
                .filter(OwMotionHostProfile::isV1)
                .findFirst()
                .orElseThrow();
    }

    public static final class FakeV2MotionEvent {
        public int getFirst() {
            return 500;
        }

        public String getSecond() {
            return "wink";
        }
    }

    public static final class FakeV2FileInfo {
        private final String path;
        private final String name;

        FakeV2FileInfo(final String path, final String name) {
            this.path = path;
            this.name = name;
        }

        public String a() {
            return path;
        }

        public String b() {
            return name;
        }
    }

    public static final class FakeV2MotionSetting {
        Integer fadeInOverride;
        Integer fadeOutOverride;
        String soundPath = "/tmp/voice.wav";

        public Integer b() {
            return fadeInOverride;
        }

        public Integer d() {
            return fadeOutOverride;
        }

        public String e() {
            return soundPath;
        }

        public void a(final String path) {
            this.soundPath = path;
        }

        public File f() {
            return soundPath == null || soundPath.isBlank() ? null : new File(soundPath);
        }
    }

    public static final class FakeV2MotionEntry {
        final Object sdkWrapper = new Object();
        private final FakeV2FileInfo fileInfo;
        private final FakeV2MotionSetting setting = new FakeV2MotionSetting();
        private final File file;
        private final float duration;
        private boolean loop;
        private boolean fadeInLoop;

        FakeV2MotionEntry(final String name, final String path, final float duration) {
            this.fileInfo = new FakeV2FileInfo(path, name);
            this.file = new File(path);
            this.duration = duration;
        }

        public Object a() {
            return sdkWrapper;
        }

        public FakeV2FileInfo b() {
            return fileInfo;
        }

        public FakeV2MotionSetting c() {
            return setting;
        }

        public File d() {
            return file;
        }

        public float e() {
            return duration;
        }

        public boolean f() {
            return loop;
        }

        public void a(final boolean loop) {
            this.loop = loop;
        }

        public boolean g() {
            return fadeInLoop;
        }

        public void b(final boolean value) {
            this.fadeInLoop = value;
        }

        public List<FakeV2MotionEvent> i() {
            return List.of(new FakeV2MotionEvent());
        }

        public int j() {
            return 500;
        }

        public int k() {
            return 500;
        }

        public void a(final int fadeInMs) {
            this.setting.fadeInOverride = fadeInMs;
        }

        public void b(final int fadeOutMs) {
            this.setting.fadeOutOverride = fadeOutMs;
        }

        public void l() {
            this.setting.fadeInOverride = null;
        }

        public void m() {
            this.setting.fadeOutOverride = null;
        }
    }

    public static final class FakeV2GroupNode {
        private final String name;
        private final List<FakeV2MotionEntry> motions;

        FakeV2GroupNode(final String name, final List<FakeV2MotionEntry> motions) {
            this.name = name;
            this.motions = new ArrayList<>(motions);
        }

        public String a() {
            return name;
        }

        public List<FakeV2MotionEntry> b() {
            return motions;
        }

        List<FakeV2MotionEntry> motions() {
            return motions;
        }
    }

    public static final class FakeV2Tree {
        private final List<FakeV2GroupNode> groups;

        FakeV2Tree(final List<FakeV2GroupNode> groups) {
            this.groups = new ArrayList<>(groups);
        }

        public List<FakeV2GroupNode> a() {
            return groups;
        }

        public List<FakeV2MotionEntry> b() {
            final List<FakeV2MotionEntry> all = new ArrayList<>();
            for (final FakeV2GroupNode group : groups) {
                all.addAll(group.b());
            }
            return all;
        }

        public String a(final FakeV2MotionEntry entry) {
            for (final FakeV2GroupNode group : groups) {
                if (group.b().contains(entry)) {
                    return group.a();
                }
            }
            return "";
        }

        public void removeMotion(final FakeV2MotionEntry entry) {
            for (final FakeV2GroupNode group : groups) {
                group.motions.remove(entry);
            }
        }

        public void registerImportedMotion(final FakeV2MotionEntry entry) {
            if (groups.isEmpty()) {
                groups.add(new FakeV2GroupNode("Imported", List.of(entry)));
                return;
            }
            groups.get(0).motions().add(entry);
        }

        public void a(final FakeV2MotionEntry entry, final String groupName) {
            for (final FakeV2GroupNode group : groups) {
                group.motions().remove(entry);
            }
            FakeV2GroupNode target = null;
            for (final FakeV2GroupNode group : groups) {
                if (group.a().equals(groupName)) {
                    target = group;
                    break;
                }
            }
            if (target == null) {
                target = new FakeV2GroupNode(groupName, List.of());
                groups.add(target);
            }
            target.motions().add(entry);
        }
    }

    /** Mirrors the reviewed v2 {@code OWAppProject} motion import status enum. */
    public enum FakeV2ImportStatus {
        SUCCEED,
        FAILED_INVALID_FILE
    }

    public static final class FakeV2AppProject {
        private final FakeV2Tree tree;
        FakeV2ImportStatus importStatus = FakeV2ImportStatus.SUCCEED;

        FakeV2AppProject(final FakeV2Tree tree) {
            this.tree = tree;
        }

        public FakeV2ImportStatus a(final File file) {
            if (importStatus != FakeV2ImportStatus.SUCCEED) {
                return importStatus;
            }
            final String path = file.getAbsoluteFile().toPath().normalize().toString();
            tree.registerImportedMotion(new FakeV2MotionEntry(file.getName(), path, 1.0f));
            return importStatus;
        }

        public FakeV2Tree c() {
            return tree;
        }

        public List<FakeV2MotionEntry> m() {
            return tree.b();
        }

        public String c(final FakeV2MotionEntry entry) {
            return tree.a(entry);
        }

        public void a(final FakeV2MotionEntry entry) {
            tree.removeMotion(entry);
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

    public static final class FakeMotionManager {
        boolean stopped;

        public boolean a() {
            return stopped;
        }

        public void d() {
            this.stopped = true;
        }

        public void e() {}
    }

    public static final class FakeV2PreviewController {
        final FakeMotionManager motionManager = new FakeMotionManager();
        Object lastPlayedMotion;

        public FakeMotionManager a() {
            return motionManager;
        }

        public void a(final Object motion, final Object hintBoard, final File soundFile) {
            this.lastPlayedMotion = motion;
            this.motionManager.stopped = false;
        }
    }

    public static final class FakeV2UiModel {
        private final FakeV2PreviewController previewController;

        FakeV2UiModel(final FakeV2PreviewController previewController) {
            this.previewController = previewController;
        }

        public FakeV2PreviewController b() {
            return previewController;
        }
    }

    public static final class FakeV1MotionData {
        private final String name;
        private String groupName;
        private String filePath;
        private final int durationMs;
        private boolean loop;
        private boolean fadeInLoop;
        private Integer fadeInOverride;
        private Integer fadeOutOverride;
        private String soundPath = "";

        FakeV1MotionData(final String name, final String groupName, final String filePath, final int durationMs) {
            this.name = name;
            this.groupName = groupName;
            this.filePath = filePath;
            this.durationMs = durationMs;
        }

        public String getMotionName() {
            return name;
        }

        public String getGroupName() {
            return groupName;
        }

        public void setGroupName(final String groupName) {
            this.groupName = groupName;
        }

        public String getFilePath() {
            return filePath;
        }

        public int getDurationMSec() {
            return durationMs;
        }

        public boolean isLoop() {
            return loop;
        }

        public void setLoop(final boolean loop) {
            this.loop = loop;
        }

        public boolean isFadeInAvailableInLoop() {
            return fadeInLoop;
        }

        public void setFadeInAvailableInLoop(final boolean value) {
            this.fadeInLoop = value;
        }

        public int getFadeInMsec_original() {
            return 500;
        }

        public int getFadeOutMsec_original() {
            return 500;
        }

        public Integer getFadeIn_rewrite() {
            return fadeInOverride;
        }

        public void setFadeIn_rewrite(final Integer value, final boolean notify) {
            this.fadeInOverride = value;
        }

        public Integer getFadeOut_rewrite() {
            return fadeOutOverride;
        }

        public void setFadeOut_rewrite(final Integer value, final boolean notify) {
            this.fadeOutOverride = value;
        }

        public String getSoundFilePath() {
            return soundPath;
        }

        public void removeSoundFile() {
            this.soundPath = "";
        }
    }

    public static final class FakeV1Project {
        private final List<FakeV1MotionData> motions;
        boolean dirty;

        FakeV1Project(final List<FakeV1MotionData> motions) {
            this.motions = new ArrayList<>(motions);
        }

        public List<FakeV1MotionData> getMotions() {
            return motions;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }
    }

    public static final class FakeV1PreviewWidget {
        final FakeMotionManager motionManager = new FakeMotionManager();
        Object lastMotion;

        public FakeMotionManager getMainMotionManager() {
            return motionManager;
        }

        public void startMotion(final Object motion) {
            this.lastMotion = motion;
            this.motionManager.stopped = false;
        }
    }
}
