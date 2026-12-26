package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AnimationResourceAndCollectedExportSdkTest {

    @Test
    void resourceModelsEnforceDefensiveCopiesAndBrokenSemantics() {
        final AnimationResourceTrackRef trackRef =
                new AnimationResourceTrackRef("scene-1", "Scene 1", "track-1", "Model Track");
        final AnimationResourceEntry validEntry = new AnimationResourceEntry(
                "res-1",
                "hero.cmo3",
                Optional.of("Hero Model"),
                Optional.of("root-1"),
                AnimationResourceKind.MODEL,
                Optional.of("/work/hero.cmo3"),
                true,
                true,
                List.of(trackRef));
        assertFalse(validEntry.isBroken());

        final AnimationResourceEntry invalidEntry = new AnimationResourceEntry(
                "res-2",
                "missing.wav",
                Optional.empty(),
                Optional.of("grp-audio"),
                AnimationResourceKind.SOUND,
                Optional.of("/work/missing.wav"),
                false,
                true,
                List.of());
        assertTrue(invalidEntry.isBroken());

        final AnimationResourceEntry unavailableEntry = new AnimationResourceEntry(
                "res-3",
                "offline.moc3",
                Optional.empty(),
                Optional.of("root-1"),
                AnimationResourceKind.MOC3,
                Optional.of("/work/offline.moc3"),
                true,
                false,
                List.of());
        assertTrue(unavailableEntry.isBroken());

        final AnimationResourceGroup root = new AnimationResourceGroup(
                "root-1", "Root", Optional.empty(), List.of("res-1", "res-3"), List.of("grp-audio"));
        final AnimationResourceGroup audioGroup =
                new AnimationResourceGroup("grp-audio", "Audio", Optional.of("root-1"), List.of("res-2"), List.of());
        final AnimationResourceTree tree = new AnimationResourceTree(
                Optional.of("root-1"),
                List.of(root, audioGroup),
                List.of(validEntry, invalidEntry, unavailableEntry),
                List.of(invalidEntry, unavailableEntry));

        assertEquals(Optional.of("root-1"), tree.rootGroupGuid());
        assertEquals(2, tree.groups().size());
        assertEquals(3, tree.entries().size());
        assertEquals(2, tree.brokenEntries().size());
        assertThrows(UnsupportedOperationException.class, () -> tree.entries().clear());
        assertThrows(
                UnsupportedOperationException.class, () -> tree.brokenEntries().clear());
    }

    @Test
    void animationDocumentDefaultResourceMethodsFailClosed() {
        final AnimationDocument minimal = new AnimationDocument() {
            @Override
            public String animationName() {
                return "Demo.can3";
            }

            @Override
            public int sceneCount() {
                return 0;
            }

            @Override
            public List<String> sceneNames() {
                return List.of();
            }

            @Override
            public Optional<String> currentSceneName() {
                return Optional.empty();
            }
        };
        final UserFileHandle readHandle = stubHandle(UserFileMode.READ, "audio.wav", false);

        assertThrows(UnsupportedOperationException.class, minimal::resources);
        assertThrows(UnsupportedOperationException.class, () -> minimal.renameResource("r1", "New"));
        assertThrows(UnsupportedOperationException.class, () -> minimal.relinkResource("r1", readHandle));
        assertThrows(UnsupportedOperationException.class, () -> minimal.createResourceGroup(null, "Folder", -1));
        assertThrows(UnsupportedOperationException.class, () -> minimal.renameResourceGroup("g1", "Folder2"));
        assertThrows(UnsupportedOperationException.class, () -> minimal.moveResourceEntry("r1", "g1", 0));
        assertThrows(UnsupportedOperationException.class, () -> minimal.removeResourceGroup("g1"));
        assertEquals("cubism.animation.document.manage-resources", CubismOperation.MANAGE_ANIMATION_RESOURCES.id());
    }

    @Test
    void collectedExportRequestAcceptsDirectoryBundleAndZipSingleFile() {
        assertEquals(UserFileMode.WRITE, EditorFileCommand.EXPORT_COLLECTED_ANIMATION.mode());
        assertEquals(
                EditorFileCommand.OPEN.supportedVersions(),
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION.supportedVersions());
        assertTrue(EditorFileCommand.EXPORT_COLLECTED_ANIMATION.supports("5.0.00"));
        assertTrue(EditorFileCommand.EXPORT_COLLECTED_ANIMATION.supports("5.3.05"));
        assertFalse(EditorFileCommand.EXPORT_COLLECTED_ANIMATION.supports("5.9.99"));
        assertEquals(
                new EditorCollectedAnimationExportOptions(false, true, true),
                EditorCollectedAnimationExportOptions.defaults());

        final UserFileHandle bundleHandle = stubHandle(UserFileMode.WRITE, "collected.can3", true);
        final UserFileHandle zipHandle = stubHandle(UserFileMode.WRITE, "collected.zip", false);

        final EditorFileCommandRequest dirReq = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                bundleHandle,
                EditorOverwritePolicy.REPLACE_EXISTING,
                Optional.of(new EditorCollectedAnimationExportOptions(false, true, true)));
        assertEquals(EditorFileCommand.EXPORT_COLLECTED_ANIMATION, dirReq.command());

        final EditorFileCommandRequest zipReq = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipHandle,
                EditorOverwritePolicy.REJECT_EXISTING,
                Optional.of(new EditorCollectedAnimationExportOptions(true, false, false)));
        assertEquals(EditorFileCommand.EXPORT_COLLECTED_ANIMATION, zipReq.command());

        // Mismatched archiveAsZip vs bundleScoped must be rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                        zipHandle,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(new EditorCollectedAnimationExportOptions(false, true, true))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                        bundleHandle,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));

        // Wrong options type must be rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                        bundleHandle,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(EditorVideoExportOptions.defaults())));

        // READ handle must be rejected
        final UserFileHandle readHandle = stubHandle(UserFileMode.READ, "collected.can3", true);
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                        readHandle,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(EditorCollectedAnimationExportOptions.defaults())));
    }

    private static UserFileHandle stubHandle(final UserFileMode mode, final String name, final boolean bundle) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "stub-" + name;
            }

            @Override
            public UserFileMode mode() {
                return mode;
            }

            @Override
            public String displayName() {
                return name;
            }

            @Override
            public dev.turboism.sdk.ui.UserFileLifetime lifetime() {
                return dev.turboism.sdk.ui.UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public dev.turboism.sdk.ui.UserFileHandleState state() {
                return dev.turboism.sdk.ui.UserFileHandleState.ACTIVE;
            }

            @Override
            public boolean isBundleGrant() {
                return bundle;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }
}
