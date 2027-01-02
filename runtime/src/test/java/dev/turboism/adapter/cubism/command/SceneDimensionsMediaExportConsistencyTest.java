package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import dev.turboism.adapter.cubism.editor.EditorDocumentReadAccessTest;
import dev.turboism.adapter.cubism.editor.EditorDocumentTestFixtures;
import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies end-to-end dimension consistency between {@code CSceneDocument},
 * {@code AnimationScene.setWidth/setHeight}, Undo/Redo, and
 * {@link VerifiedMediaExportCommandExecutor#resolveSceneExportBounds}.
 */
final class SceneDimensionsMediaExportConsistencyTest {

    @Test
    void defaultMediaExportBoundsFollowSceneDocumentAfterSdkResizeAndUndo() {
        final EditorDocumentTestFixtures.Fixture fixture = new EditorDocumentTestFixtures.Fixture();
        EditorDocumentTestFixtures.Host.setDocument(fixture.document);
        final EditorDocumentTestFixtures.SceneDocument sceneDoc = EditorDocumentTestFixtures.Host.instance()
                .currentProject()
                .animation()
                .sceneDocs()
                .get(0);
        final EditorDocumentTestFixtures.SceneSource sceneSource = sceneDoc.sceneSource();

        // Start with diverged legacy CMvMovieInfo (800x600) vs CSceneDocument canvas (1280x720).
        sceneSource.movieInfo().setWidth(800);
        sceneSource.movieInfo().setHeight(600);
        sceneDoc.setWidth(1280);
        sceneDoc.setHeight(720);

        final VerifiedMediaExportCommandExecutor mediaExecutor =
                new VerifiedMediaExportCommandExecutor(new VerifiedEditorFileCommandOperations(
                        mediaExportBoundsResolver(),
                        null,
                        VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE));

        final VerifiedMediaExportCommandExecutor.SceneExportBounds initialBounds =
                mediaExecutor.resolveSceneExportBounds(sceneDoc, 0, 0, 0.0, 0, 0);
        assertNotNull(initialBounds);
        assertEquals(1280, initialBounds.width());
        assertEquals(720, initialBounds.height());

        // Resize via SDK AnimationScene (ProjectedScene -> CSceneDocument.setWidth/setHeight).
        final var model = new dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess(
                        EditorDocumentReadAccessTest.writeResolverForTests("5.3.05"), "session-export")
                .active();
        final var scene = model.animationDocuments().get(0).scenes().get(0);
        assertEquals(1280, scene.width());
        assertEquals(720, scene.height());

        scene.setWidth(1920);
        scene.setHeight(1080);

        final VerifiedMediaExportCommandExecutor.SceneExportBounds resizedBounds =
                mediaExecutor.resolveSceneExportBounds(sceneDoc, 0, 0, 0.0, 0, 0);
        assertNotNull(resizedBounds);
        assertEquals(1920, resizedBounds.width());
        assertEquals(1080, resizedBounds.height());
        assertEquals(1920, model.animationDocuments().get(0).scenes().get(0).width());
        assertEquals(1080, model.animationDocuments().get(0).scenes().get(0).height());
        // Legacy CMvMovieInfo remained untouched at 800x600.
        assertEquals(800, sceneSource.movieInfo().width());
        assertEquals(600, sceneSource.movieInfo().height());

        // Undo restores height to 720 for both SDK read and default media export bounds.
        sceneDoc.currentEditMode().undoLastCommitted();
        final VerifiedMediaExportCommandExecutor.SceneExportBounds undoneBounds =
                mediaExecutor.resolveSceneExportBounds(sceneDoc, 0, 0, 0.0, 0, 0);
        assertNotNull(undoneBounds);
        assertEquals(1920, undoneBounds.width());
        assertEquals(720, undoneBounds.height());
        assertEquals(720, model.animationDocuments().get(0).scenes().get(0).height());
    }

    private static VerifiedMemberResolver mediaExportBoundsResolver() {
        final List<StaticSelector> selectors = List.of(
                EditorTestFixtures.method(
                        "cubism.editor-command.file.media.scene-width",
                        EditorDocumentTestFixtures.SceneDocument.class,
                        "getWidth",
                        "()I"),
                EditorTestFixtures.method(
                        "cubism.editor-command.file.media.scene-height",
                        EditorDocumentTestFixtures.SceneDocument.class,
                        "getHeight",
                        "()I"),
                EditorTestFixtures.method(
                        "cubism.editor-command.file.scene.movie-info",
                        EditorDocumentTestFixtures.SceneDocument.class,
                        "movieInfo",
                        "()L" + EditorTestFixtures.internal(EditorDocumentTestFixtures.MovieInfo.class) + ";"),
                EditorTestFixtures.method(
                        "cubism.editor-command.file.movie-info.duration",
                        EditorDocumentTestFixtures.MovieInfo.class,
                        "duration",
                        "()I"),
                EditorTestFixtures.method(
                        "cubism.editor-command.file.movie-info.fps",
                        EditorDocumentTestFixtures.MovieInfo.class,
                        "fps",
                        "()D"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-ui.file-commands",
                Set.of("cubism.editor-ui.file-commands"),
                selectors,
                SceneDimensionsMediaExportConsistencyTest.class.getClassLoader());
    }
}
