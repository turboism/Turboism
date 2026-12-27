package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectCapabilities;
import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectStateSnapshot;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeOwProjectBridgeTest {

    @TempDir
    Path tempDir;

    @Test
    void failsClosedWhenViewerClosedOrProjectMissing() {
        final OwPreviewDiagnosticsHostProfile profile = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");

        final OwProjectService closed = new NativeOwProjectBridge(() -> null, profile);
        assertThrows(IllegalStateException.class, closed::readState);
        assertThrows(IllegalStateException.class, closed::saveProject);
        assertThrows(IllegalStateException.class, () -> closed.saveProjectAs(tempDir.resolve("a.model3.json")));
        assertThrows(IllegalStateException.class, () -> closed.setDirty(true));

        final NativeOwWindowController.LiveOwSession noProject =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), null, new Object(), null, null);
        final OwProjectService missingProject = new NativeOwProjectBridge(() -> noProject, profile);
        assertThrows(IllegalStateException.class, missingProject::saveProject);
        assertThrows(IllegalStateException.class, () -> missingProject.setDirty(false));
    }

    @Test
    void readsStateTogglesDirtyAndPersistsProjectViaSharedSupport() {
        final OwPreviewDiagnosticsHostProfile profile = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");
        final Path initialPath = tempDir.resolve("haru.model3.json");
        final FakeOwProject project = new FakeOwProject(initialPath.toString(), "haru.model3.json", true);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);

        final OwProjectService service = new NativeOwProjectBridge(() -> session, profile);
        final ProjectCapabilities caps = service.capabilities();
        assertTrue(caps.projectStateSupported());
        assertTrue(caps.saveProjectSupported());
        assertTrue(caps.saveProjectAsSupported());
        assertTrue(caps.dirtyControlSupported());

        final ProjectStateSnapshot initial = service.readState();
        assertTrue(initial.projectLoaded());
        assertEquals(initialPath.toString(), initial.projectPath());
        assertEquals("haru.model3.json", initial.model3JsonName());
        assertTrue(initial.dirty());

        final ProjectStateSnapshot saved = service.saveProject();
        assertFalse(saved.dirty());
        assertEquals(initialPath.toFile(), project.lastSavedFile);

        final ProjectStateSnapshot dirtied = service.setDirty(true);
        assertTrue(dirtied.dirty());
        assertTrue(project.dirty);

        final Path targetPath = tempDir.resolve("haru_copy.model3.json");
        final ProjectStateSnapshot savedAs = service.saveProjectAs(targetPath);
        assertFalse(savedAs.dirty());
        assertEquals(targetPath.toAbsolutePath().normalize().toString(), savedAs.projectPath());
        assertEquals("haru_copy.model3.json", savedAs.model3JsonName());
        assertEquals(targetPath.toAbsolutePath().normalize().toFile(), project.lastSavedFile);
    }

    public static final class FakeOwProject {
        private String model3JsonFilePath;
        private String model3JsonName;
        boolean dirty;
        File lastSavedFile;

        FakeOwProject(final String path, final String name, final boolean dirty) {
            this.model3JsonFilePath = path;
            this.model3JsonName = name;
            this.dirty = dirty;
        }

        public String getModel3JsonFilePath() {
            return model3JsonFilePath;
        }

        public void setModel3JsonFilePath(final String path) {
            this.model3JsonFilePath = path;
            this.model3JsonName = Path.of(path).getFileName().toString();
        }

        public String getModel3JsonName() {
            return model3JsonName;
        }

        public boolean isDirty() {
            return dirty;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }

        public void saveModel3Json_exe(final File file) {
            this.lastSavedFile = file;
        }
    }
}
