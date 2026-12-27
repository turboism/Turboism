package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

final class VerifiedCommandSupportTest {

    private static final Path COMMAND_SOURCE_DIR = Path.of("src/main/java/dev/turboism/adapter/cubism/command");
    private static final Pattern DISCARDED_BEGIN_CANVAS_EDIT = Pattern.compile("^\\s*support\\.beginCanvasEdit\\s*\\(");
    private static final Pattern CAPTURED_BEGIN_CANVAS_EDIT = Pattern.compile("=\\s*support\\.beginCanvasEdit\\s*\\(");
    private static final String CUSTOM_RESTORATION_MARKER = "@canvas-edit-custom-restoration:";
    private static final Map<String, Integer> ALLOWED_CUSTOM_RESTORATION_FILES =
            Map.of("VerifiedValidationAndToolsCommandExecutor.java", 1);

    @Test
    void executeCanvasSimpleUndoEditCommitsSnapshotMarksDirtyAndRestoresOnSingleUndo() {
        final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
        final VerifiedCommandSupport support = host.commandSupport();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedExtendedEditorCommandsTest.FakeForm form =
                new VerifiedExtendedEditorCommandsTest.FakeForm(new float[] {2.0f, 4.0f});
        final VerifiedExtendedEditorCommandsTest.FakeForm target =
                new VerifiedExtendedEditorCommandsTest.FakeForm(new float[] {8.0f, 16.0f});

        final EditorCommandResult result =
                support.executeCanvasSimpleUndoEdit(context, "test.simple-undo", "Test Simple Undo", undoRegistrar -> {
                    undoRegistrar.admit(form);
                    form.interpolate(target, 1.0f);
                });

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertArrayEquals(new float[] {8.0f, 16.0f}, form.values());
        assertEquals(1, host.undoPosition);
        assertEquals(1, host.lastModified);
        assertFalse(host.editing);
        assertEquals(List.of(form), host.lastAdmittedUndoTargets());

        host.undo();
        assertEquals(0, host.undoPosition);
        assertArrayEquals(new float[] {2.0f, 4.0f}, form.values());
    }

    @Test
    void executeCanvasSimpleUndoEditFailsClosedAndRollsBackWhenZeroSnapshotsAdmitted() {
        final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
        final VerifiedCommandSupport support = host.commandSupport();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> support.executeCanvasSimpleUndoEdit(context, "test.empty-tx", "Empty Tx", undoRegistrar -> {
                    // Deliberately admit zero SimpleUndo snapshots.
                }));

        assertTrue(failure.getMessage().contains("at least one SimpleUndo snapshot"));
        assertEquals(0, host.undoPosition, "zero-snapshot commit refusal must roll back the empty undo group");
        assertEquals(0, host.lastModified, "zero-snapshot commit refusal must not mark the document dirty");
        assertFalse(host.editing, "zero-snapshot commit refusal must close the edit state");
    }

    @Test
    void executeCanvasSimpleUndoEditRejectsNestedEditWithoutRunningAction() {
        final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
        host.editing = true;
        final VerifiedCommandSupport support = host.commandSupport();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final boolean[] ran = {false};

        final EditorCommandResult result = support.executeCanvasSimpleUndoEdit(
                context, "test.nested-edit", "Nested Edit", undoRegistrar -> ran[0] = true);

        assertEquals(EditorCommandResult.Status.INVALID_STATE, result.status());
        assertFalse(ran[0], "action must not run while a canvas edit is already active");
        assertEquals(0, host.undoPosition);
        assertEquals(0, host.lastModified);
        assertTrue(host.editing);
    }

    @Test
    void executeCanvasSimpleUndoEditRollsBackAdmittedSnapshotsOnFailure() {
        final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
        final VerifiedCommandSupport support = host.commandSupport();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedExtendedEditorCommandsTest.FakeForm form =
                new VerifiedExtendedEditorCommandsTest.FakeForm(new float[] {5.0f, 6.0f});
        final VerifiedExtendedEditorCommandsTest.FakeForm target =
                new VerifiedExtendedEditorCommandsTest.FakeForm(new float[] {50.0f, 60.0f});

        assertThrows(
                IllegalStateException.class,
                () -> support.executeCanvasSimpleUndoEdit(context, "test.rollback", "Rollback Test", undoRegistrar -> {
                    undoRegistrar.admit(form);
                    form.interpolate(target, 1.0f);
                    throw new IllegalStateException("simulated failure after mutation");
                }));

        assertArrayEquals(new float[] {5.0f, 6.0f}, form.values(), "rollback must restore the admitted snapshot");
        assertEquals(0, host.undoPosition);
        assertEquals(0, host.lastModified);
        assertFalse(host.editing);
    }

    @Test
    void executeCanvasSimpleUndoEditRollsBackPartialOpenWhenBeginCanvasEditThrows() {
        final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
        host.failOnBeginCanvasEditAfterPartialOpen = true;
        final VerifiedCommandSupport support = host.commandSupport();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final boolean[] readbackRan = {false};

        assertThrows(
                RuntimeException.class,
                () -> support.executeCanvasSimpleUndoEdit(
                        context,
                        "test.partial-open",
                        "Partial Open Test",
                        undoRegistrar -> {},
                        () -> readbackRan[0] = true));

        assertTrue(readbackRan[0], "rollback readback must run after partial-open rollback");
        assertEquals(0, host.undoPosition, "partial-open failure must roll back the Undo position");
        assertEquals(0, host.lastModified, "partial-open failure must not mark the document dirty");
        assertFalse(host.editing, "partial-open failure must close the edit state");
    }

    @Test
    void executeCanvasSimpleUndoEditFailsClosedWhenRollbackReadbackDetectsMismatch() {
        final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
        final VerifiedCommandSupport support = host.commandSupport();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedExtendedEditorCommandsTest.FakeForm form =
                new VerifiedExtendedEditorCommandsTest.FakeForm(new float[] {1.0f, 2.0f});

        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> support.executeCanvasSimpleUndoEdit(
                        context,
                        "test.readback-mismatch",
                        "Readback Mismatch Test",
                        undoRegistrar -> {
                            undoRegistrar.admit(form);
                            throw new IllegalStateException("simulated failure");
                        },
                        () -> {
                            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                                    "simulated readback mismatch", null);
                        }));

        assertEquals(0, host.undoPosition);
        assertEquals(0, host.lastModified);
        assertFalse(host.editing);
    }

    @Test
    void commandExecutorsNeverDiscardBeginCanvasEditWithoutExplicitCustomRestorationContract() throws Exception {
        assertTrue(Files.isDirectory(COMMAND_SOURCE_DIR), "missing command source directory: " + COMMAND_SOURCE_DIR);
        final List<Path> executorSources;
        try (Stream<Path> stream = Files.list(COMMAND_SOURCE_DIR)) {
            executorSources = stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith("Verified")
                            && path.getFileName().toString().endsWith("CommandExecutor.java"))
                    .sorted()
                    .toList();
        }
        assertFalse(executorSources.isEmpty(), "expected Verified*CommandExecutor.java files to inspect");

        for (final Path source : executorSources) {
            final String fileName = source.getFileName().toString();
            final List<String> lines = Files.readAllLines(source);
            int customRestorationCount = 0;
            int capturedCount = 0;
            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i);
                if (DISCARDED_BEGIN_CANVAS_EDIT.matcher(line).find()) {
                    final boolean hasMarker = line.contains(CUSTOM_RESTORATION_MARKER)
                            || (i > 0 && lines.get(i - 1).contains(CUSTOM_RESTORATION_MARKER));
                    assertTrue(
                            hasMarker && ALLOWED_CUSTOM_RESTORATION_FILES.containsKey(fileName),
                            "Hollow beginCanvasEdit without GroupUndo capture or allowlisted custom restoration in "
                                    + fileName + ":" + (i + 1)
                                    + " — use support.executeCanvasSimpleUndoEdit(...) instead");
                    customRestorationCount++;
                }
                final Matcher captured = CAPTURED_BEGIN_CANVAS_EDIT.matcher(line);
                if (captured.find()) {
                    capturedCount++;
                }
            }
            if (ALLOWED_CUSTOM_RESTORATION_FILES.containsKey(fileName)) {
                assertEquals(
                        ALLOWED_CUSTOM_RESTORATION_FILES.get(fileName),
                        customRestorationCount,
                        "Unexpected custom-restoration beginCanvasEdit count in " + fileName);
            }
            if (capturedCount > 0) {
                final String fullSource = String.join("\n", lines);
                assertTrue(
                        fullSource.contains("admitSimpleUndo("),
                        fileName + " captures beginCanvasEdit but never calls admitSimpleUndo");
            }
        }
    }
}
