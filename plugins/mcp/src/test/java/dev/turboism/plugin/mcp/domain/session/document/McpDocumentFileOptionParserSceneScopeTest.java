package dev.turboism.plugin.mcp.domain.session.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorMotionExportOptions;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class McpDocumentFileOptionParserSceneScopeTest {

    @Test
    void parsesExportMotionFlaggedSceneScopeFromString() {
        Optional<EditorMotionExportOptions> parsed = McpDocumentFileOptionParser.parseOptions(
                        EditorFileCommand.EXPORT_MOTION, Map.of("sceneScope", "EXPORT_FLAGGED_SCENES"))
                .map(EditorMotionExportOptions.class::cast);
        assertTrue(parsed.isPresent());
        assertEquals(EditorSceneExportScope.exportFlaggedScenes(), parsed.get().sceneScope());
    }

    @Test
    void parsesExportMotionExplicitSceneScopeFromObject() {
        Optional<EditorMotionExportOptions> parsed = McpDocumentFileOptionParser.parseOptions(
                        EditorFileCommand.EXPORT_MOTION,
                        Map.of(
                                "sceneScope",
                                Map.of("mode", "EXPLICIT_SCENES", "sceneIdentifiers", List.of("SceneA", "SceneB"))))
                .map(EditorMotionExportOptions.class::cast);
        assertTrue(parsed.isPresent());
        assertEquals(
                EditorSceneExportScope.explicitScenes(List.of("SceneA", "SceneB")),
                parsed.get().sceneScope());
    }

    @Test
    void rejectsExplicitScenesStringWithoutIdentifiers() {
        assertThrows(
                IllegalArgumentException.class,
                () -> McpDocumentFileOptionParser.parseOptions(
                        EditorFileCommand.EXPORT_MOTION, Map.of("sceneScope", "EXPLICIT_SCENES")));
    }
}
