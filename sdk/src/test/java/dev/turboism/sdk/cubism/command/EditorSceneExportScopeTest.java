package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EditorSceneExportScopeTest {

    @Test
    void scopeFactoriesAndValidation() {
        EditorSceneExportScope active = EditorSceneExportScope.activeScene();
        assertEquals(EditorSceneExportScope.SelectionMode.ACTIVE_SCENE, active.mode());
        assertTrue(active.sceneIdentifiers().isEmpty());
        assertFalse(active.isMultiScene());

        EditorSceneExportScope flagged = EditorSceneExportScope.exportFlaggedScenes();
        assertEquals(EditorSceneExportScope.SelectionMode.EXPORT_FLAGGED_SCENES, flagged.mode());
        assertTrue(flagged.sceneIdentifiers().isEmpty());
        assertTrue(flagged.isMultiScene());

        List<String> mutable = new ArrayList<>(List.of("scene-guid-1", "Scene Two"));
        EditorSceneExportScope explicit = EditorSceneExportScope.explicitScenes(mutable);
        mutable.add("mutated");
        assertEquals(EditorSceneExportScope.SelectionMode.EXPLICIT_SCENES, explicit.mode());
        assertEquals(List.of("scene-guid-1", "Scene Two"), explicit.sceneIdentifiers());
        assertTrue(explicit.isMultiScene());

        assertThrows(NullPointerException.class, () -> new EditorSceneExportScope(null, List.of()));
        assertThrows(
                NullPointerException.class,
                () -> new EditorSceneExportScope(EditorSceneExportScope.SelectionMode.ACTIVE_SCENE, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorSceneExportScope(EditorSceneExportScope.SelectionMode.ACTIVE_SCENE, List.of("a")));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorSceneExportScope(
                        EditorSceneExportScope.SelectionMode.EXPORT_FLAGGED_SCENES, List.of("a")));
        assertThrows(IllegalArgumentException.class, () -> EditorSceneExportScope.explicitScenes(List.of()));
        assertThrows(IllegalArgumentException.class, () -> EditorSceneExportScope.explicitScenes(List.of("   ")));
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertThrows(NullPointerException.class, () -> EditorSceneExportScope.explicitScenes(withNull));
    }

    @Test
    void exportOptionDefaultsAndLegacyConstructorsDefaultToActiveScene() {
        assertEquals(
                EditorSceneExportScope.activeScene(),
                EditorMotionExportOptions.defaults().sceneScope());
        assertEquals(
                EditorSceneExportScope.activeScene(),
                EditorPngSequenceExportOptions.defaults().sceneScope());
        assertEquals(
                EditorSceneExportScope.activeScene(),
                EditorAnimatedGifExportOptions.defaults().sceneScope());
        assertEquals(
                EditorSceneExportScope.activeScene(),
                EditorVideoExportOptions.defaults().sceneScope());

        assertThrows(
                NullPointerException.class,
                () -> new EditorMotionExportOptions(
                        EditorModelTrackTarget.first(),
                        false,
                        EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                        EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        true,
                        false,
                        false,
                        null));
        assertThrows(
                NullPointerException.class,
                () -> new EditorPngSequenceExportOptions(0, 0, 0.0, 0, 0, true, 100, 4, null));
        assertThrows(
                NullPointerException.class,
                () -> new EditorAnimatedGifExportOptions(0, 0, 0.0, 0, 0, false, true, 80, null));
        assertThrows(
                NullPointerException.class,
                () -> new EditorVideoExportOptions(
                        0, 0, 0.0, 0, 0, false, 90, false, EditorVideoExportOptions.VideoFormat.MP4, null));
    }

    @Test
    void multiSceneExportRequestsRequireBundleWriteGrantAndPreserveSingleSceneRules() {
        UserFileHandle singleWrite = handle(UserFileMode.WRITE, false);
        UserFileHandle bundleWrite = handle(UserFileMode.WRITE, true);
        UserFileHandle bundleRead = handle(UserFileMode.READ, true);

        EditorSceneExportScope flagged = EditorSceneExportScope.exportFlaggedScenes();
        EditorSceneExportScope explicit = EditorSceneExportScope.explicitScenes(List.of("Scene 1"));

        // EXPORT_MOTION
        EditorMotionExportOptions motionFlagged = new EditorMotionExportOptions(
                EditorModelTrackTarget.first(),
                false,
                EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                true,
                false,
                false,
                flagged);
        EditorMotionExportOptions motionExplicit = new EditorMotionExportOptions(
                EditorModelTrackTarget.first(),
                false,
                EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                true,
                false,
                false,
                explicit);
        assertEquals(
                "export.motion",
                new EditorFileCommandRequest(
                                EditorFileCommand.EXPORT_MOTION,
                                bundleWrite,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(motionFlagged))
                        .commandId());
        assertEquals(
                "export.motion",
                new EditorFileCommandRequest(
                                EditorFileCommand.EXPORT_MOTION,
                                bundleWrite,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                Optional.of(motionExplicit))
                        .commandId());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MOTION,
                        singleWrite,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(motionFlagged)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MOTION,
                        bundleWrite,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(EditorMotionExportOptions.defaults())));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MOTION,
                        bundleRead,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(motionFlagged)));

        // EXPORT_PNG_SEQUENCE
        EditorPngSequenceExportOptions pngFlagged =
                new EditorPngSequenceExportOptions(0, 0, 0.0, 0, 0, true, 100, 4, flagged);
        assertEquals(
                "export.png.sequence",
                new EditorFileCommandRequest(
                                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                                bundleWrite,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(pngFlagged))
                        .commandId());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_PNG_SEQUENCE,
                        singleWrite,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(pngFlagged)));

        // EXPORT_ANIMATED_GIF
        EditorAnimatedGifExportOptions gifFlagged =
                new EditorAnimatedGifExportOptions(0, 0, 0.0, 0, 0, false, true, 80, flagged);
        assertEquals(
                "export.animated.gif",
                new EditorFileCommandRequest(
                                EditorFileCommand.EXPORT_ANIMATED_GIF,
                                bundleWrite,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(gifFlagged))
                        .commandId());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_ANIMATED_GIF,
                        singleWrite,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(gifFlagged)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_ANIMATED_GIF,
                        bundleWrite,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(EditorAnimatedGifExportOptions.defaults())));

        // EXPORT_VIDEO
        EditorVideoExportOptions videoExplicit = new EditorVideoExportOptions(
                0, 0, 0.0, 0, 0, false, 90, false, EditorVideoExportOptions.VideoFormat.MP4, explicit);
        assertEquals(
                "export.video",
                new EditorFileCommandRequest(
                                EditorFileCommand.EXPORT_VIDEO,
                                bundleWrite,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(videoExplicit))
                        .commandId());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_VIDEO,
                        singleWrite,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(videoExplicit)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_VIDEO,
                        bundleWrite,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(EditorVideoExportOptions.defaults())));
    }

    private static UserFileHandle handle(final UserFileMode mode, final boolean bundleGrant) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "grant-" + mode + "-" + bundleGrant;
            }

            @Override
            public String displayName() {
                return bundleGrant ? "bundle/output" : "output.file";
            }

            @Override
            public UserFileMode mode() {
                return mode;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.ONE_OPERATION;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public boolean isBundleGrant() {
                return bundleGrant;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }
}
