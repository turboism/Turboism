package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorPsdImportOptions;
import dev.turboism.sdk.cubism.command.EditorPsdReimportOptions;
import dev.turboism.sdk.cubism.command.PsdBlendModePolicy;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end synthetic host coverage for REIMPORT_PSD in VerifiedTypedEditorCommandOperations. */
class PsdReimportCommandTest {

    @TempDir
    Path tempDir;

    @Test
    void addAsNewLayeredImageImportsIntoActiveModelUnderGroupUndoWithoutOpeningNewDocument() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("new-outfit.psd");
            Files.writeString(psd, "8BPS-outfit-data");

            final VerifiedTypedEditorCommandOperations ops = host.operations("5.3.05");
            final EditorCommandResult result = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));

            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertEquals("reimport.psd", result.commandId());
            assertEquals(1, host.importCallCount());
            assertSame(host.modelSource, host.lastImportedModelSource());
            assertSame(host.lastGroupUndo(), host.lastImportedGroupUndo());
            assertEquals(0, host.openModelDocumentCount(), "ADD_AS_NEW_LAYERED_IMAGE must not open a new document");
            assertEquals(1, host.beginEditCount());
            assertEquals(1, host.endEditCount());
            assertFalse(host.lastEndEditCancelled(), "successful import must commit GroupUndo");
            assertTrue(host.documentDirty(), "document must be marked dirty after import");
            assertTrue(host.palettesRefreshed(), "editor palettes must be refreshed after import");
        }
    }

    @Test
    void addAsNewLayeredImageRejectsWhenEditingInProgressAndAbortsOnFailure() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-edit"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("prop.psd");
            Files.writeString(psd, "8BPS-prop-data");

            host.setEditing(true);
            final VerifiedTypedEditorCommandOperations ops = host.operations("5.3.05");
            final EditorCommandResult editingResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));

            assertEquals(EditorCommandResult.Status.INVALID_STATE, editingResult.status());
            assertEquals(0, host.beginEditCount());
            assertEquals(0, host.importCallCount());

            // Now clear editing and simulate import failure -> GroupUndo must be aborted
            host.setEditing(false);
            host.setFailNextImport(true);
            final EditorCommandResult failedResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));

            assertEquals(EditorCommandResult.Status.FAILED, failedResult.status());
            assertEquals(1, host.beginEditCount());
            assertEquals(1, host.endEditCount());
            assertEquals(1, host.lastGroupUndoCount(), "failed import must invoke groupUndo.undo() before endEdit");
            assertEquals(
                    List.of("import", "groupUndo.undo", "endEdit(cancel=true)", "updateModelInstances"),
                    host.events(),
                    "groupUndo.undo() must execute before endEdit(true, null), followed by updateModelInstances");
            assertTrue(host.lastEndEditCancelled(), "failed import must abort GroupUndo");
            assertFalse(host.isEditing(), "edit mode must be closed after rollback");
            assertEquals(0, host.importedLayerCount(), "partial import mutations must be rewound by groupUndo.undo()");
            assertEquals(1, host.updateModelInstancesCount(), "rollback must resync derived model instances");
            assertEquals(0, host.lastSyncedLayerCount(), "resync must observe rewound layer count");
            assertTrue(host.completePackRefreshed(), "rollback must refresh editor palettes and repaint canvas");
            assertEquals(0, host.undoPos(), "failed import must not advance native Undo stack");
            assertFalse(host.documentDirty(), "failed import must not mark document dirty");
        }
    }

    @Test
    void useCanvasTxBranchCommitsWithMaskTwoAndRollsBackGroupUndoBeforeCancelOnFailure() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-canvas-tx"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("canvas-tx.psd");
            Files.writeString(psd, "8BPS-canvas-tx-data");

            final VerifiedTypedEditorCommandOperations ops = host.canvasOnlyOperations("5.3.05", true);

            // Failure path: groupUndo.undo() must run before CANVAS_END_EDIT_DEFAULT(..., true, null, 2, null)
            host.setFailNextImport(true);
            final EditorCommandResult failedResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));

            assertEquals(EditorCommandResult.Status.FAILED, failedResult.status());
            assertEquals(1, host.beginEditCount());
            assertEquals(1, host.endEditCount());
            assertEquals(1, host.lastGroupUndoCount(), "canvas branch must invoke groupUndo.undo() before endEdit");
            assertEquals(2, host.lastDefaultMask(), "CANVAS_END_EDIT_DEFAULT must pass mask 2 to preserve isCancel");
            assertTrue(host.lastEndEditCancelled(), "real IEditMode$b.a mask 2 must keep isCancel=true");
            assertEquals(
                    List.of("import", "groupUndo.undo", "endEdit(cancel=true)"),
                    host.events(),
                    "canvas branch must undo group before closing edit");
            assertFalse(host.isEditing(), "edit mode must be closed after canvas rollback");
            assertEquals(0, host.importedLayerCount(), "partial import mutations must be rewound on canvas branch");
            assertEquals(0, host.undoPos(), "cancelled canvas import must not push entry onto native Undo stack");
            assertFalse(host.documentDirty(), "failed canvas import must not mark document dirty");

            // Success path: mask 2 must commit with isCancel=false and advance Undo stack
            host.setFailNextImport(false);
            final EditorCommandResult successResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));

            assertEquals(EditorCommandResult.Status.EXECUTED, successResult.status());
            assertEquals(2, host.lastDefaultMask(), "success path must also pass mask 2 to CANVAS_END_EDIT_DEFAULT");
            assertFalse(host.lastEndEditCancelled(), "success path must commit with isCancel=false");
            assertFalse(host.isEditing(), "edit mode must be closed after commit");
            assertEquals(1, host.importedLayerCount(), "successful import must retain imported layer");
            assertEquals(1, host.undoPos(), "successful import must commit one Undo entry");
            assertTrue(host.documentDirty(), "successful import must mark document dirty");
        }
    }

    @Test
    void addAsNewLayeredImageReturnsUnavailableBeforeBeginEditWhenGroupUndoAliasMissing() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-no-undo-alias"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("missing-undo.psd");
            Files.writeString(psd, "8BPS-missing-undo-data");

            // Case 1: editorModelTx missing cubism.editor-model.undo.group-undo and no canvas fallback
            final VerifiedTypedEditorCommandOperations editorModelMissingUndo =
                    host.editorModelOperationsWithoutGroupUndo("5.3.05");
            final EditorCommandResult editorModelResult = editorModelMissingUndo.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
            assertEquals(EditorCommandResult.Status.UNAVAILABLE, editorModelResult.status());

            // Case 2: canvasTx missing cubism.editor-command.canvas.group-undo
            final VerifiedTypedEditorCommandOperations canvasMissingUndo = host.canvasOnlyOperations("5.3.05", false);
            final EditorCommandResult canvasResult = canvasMissingUndo.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
            assertEquals(EditorCommandResult.Status.UNAVAILABLE, canvasResult.status());

            assertEquals(0, host.beginEditCount(), "beginEdit must never be invoked when group-undo alias is missing");
            assertEquals(0, host.importCallCount(), "import must never be invoked when group-undo alias is missing");
        }
    }

    @Test
    void addAsNewLayeredImageConvergesRollbackFailuresAndPrioritizesFatalErrors() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-rollback-errors"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("rollback-error.psd");
            Files.writeString(psd, "8BPS-rollback-error-data");

            final VerifiedTypedEditorCommandOperations ops = host.canvasOnlyOperations("5.3.05", true);

            // Case 1: non-fatal RuntimeException in groupUndo.undo() still attempts endEdit(true) and throws
            // RollbackFailed
            host.setFailNextImport(true);
            host.setNextGroupUndoFailure(new RuntimeException("simulated groupUndo failure"));
            final VerifiedTypedEditorCommandOperations.RollbackFailed rollbackFailed = assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertEquals(1, host.endEditCount(), "endEdit(true) must still be attempted when groupUndo.undo() throws");
            assertTrue(host.lastEndEditCancelled(), "endEdit must still cancel when groupUndo.undo() throws");
            assertFalse(host.isEditing(), "edit mode must be closed");
            assertNotNull(rollbackFailed.getCause(), "RollbackFailed must preserve cleanup failure cause");

            // Case 2: fatal JVM Error in groupUndo.undo() still attempts endEdit(true) and propagates fatal Error
            final OutOfMemoryError fatalUndoError = new OutOfMemoryError("simulated fatal undo error");
            host.setNextGroupUndoFailure(fatalUndoError);
            final OutOfMemoryError thrown = assertThrows(
                    OutOfMemoryError.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertSame(fatalUndoError, thrown, "fatal Error during rollback must propagate directly");
            assertEquals(2, host.endEditCount(), "endEdit(true) must still be attempted before rethrowing fatal Error");
            assertTrue(
                    thrown.getSuppressed().length >= 1,
                    "primary import failure must be suppressed onto prioritized fatal Error");

            // Case 3: readback verification detects edit mode still open after rollback and throws RollbackFailed
            host.setNextGroupUndoFailure(null);
            host.setLeaveEditingTrueOnEnd(true);
            assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
        }
    }

    @Test
    void productionSplitResolversVerifyUndoPositionResyncAndFailClosedOnMismatch() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-prod-split"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("prod-split.psd");
            Files.writeString(psd, "8BPS-prod-split-data");

            // Production-shaped wiring: fileCommandResolver has only file-command selectors (no canvas.undo-*),
            // editorModelResolver has only editor-model/editor-history selectors (no canvas.undo-*).
            final VerifiedTypedEditorCommandOperations ops = host.productionSplitOperations("5.3.05");

            // Case 1: clean rollback verifies undo position via editor-history aliases and resyncs model + UI
            host.setFailNextImport(true);
            final EditorCommandResult failed = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
            assertEquals(EditorCommandResult.Status.FAILED, failed.status());
            assertEquals(
                    List.of("import", "groupUndo.undo", "endEdit(cancel=true)", "updateModelInstances"), host.events());
            assertEquals(0, host.importedLayerCount());
            assertEquals(1, host.updateModelInstancesCount());
            assertEquals(0, host.lastSyncedLayerCount());
            assertTrue(host.completePackRefreshed(), "completePack palettes and canvas repaint must run on rollback");
            assertTrue(host.palettesRefreshed(), "UpdateManager palettes must also refresh on rollback");
            assertEquals(0, host.undoPos());
            assertFalse(host.isEditing());
            assertFalse(host.documentDirty());

            // Case 2: undo-position mismatch on the production split path must fail closed with RollbackFailed
            host.setIncrementUndoPosOnCancel(true);
            final VerifiedTypedEditorCommandOperations.RollbackFailed mismatch = assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertTrue(
                    mismatch.getMessage().contains("undoPosRestored=false"),
                    "RollbackFailed must report undoPosRestored=false on production split path");
        }
    }

    @Test
    void rollbackFailsClosedWhenBracketDisplacedOrClosedWithoutTouchingForeignGroup() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-bracket-ownership"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("ownership.psd");
            Files.writeString(psd, "8BPS-ownership-data");

            final VerifiedTypedEditorCommandOperations ops = host.productionSplitOperations("5.3.05");
            host.setFailNextImport(true);

            // Case 1: foreign GroupUndo displaces session bracket mid-import -> must NOT undo or cancel foreign group
            final Object foreignGroup = host.newGroupUndo("Foreign Edit");
            host.setOnImportHook(() -> host.setCurrentUndo(foreignGroup));
            final VerifiedTypedEditorCommandOperations.RollbackFailed displaced = assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertTrue(displaced.getMessage().contains("bracketOwned=false"));
            assertEquals(0, host.lastGroupUndoCount(), "displaced session group must not be undone blindly");
            assertEquals(0, host.endEditCount(), "endEdit(true) must NOT be called on a displaced foreign group");
            assertSame(foreignGroup, host.currentUndo(), "foreign group must remain untouched");
            assertTrue(host.isEditing(), "foreign bracket must remain open");

            // Reset edit mode for Case 2: native import already closed the bracket before throwing
            host.setEditing(false);
            host.setCurrentUndo(null);
            host.setOnImportHook(() -> {
                host.setEditingUnchecked(false);
                host.setCurrentUndo(null);
            });
            final VerifiedTypedEditorCommandOperations.RollbackFailed closed = assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertTrue(closed.getMessage().contains("bracketOwned=false"));
            assertEquals(0, host.lastGroupUndoCount(), "already-closed bracket must not double-undo");
            assertEquals(0, host.endEditCount(), "already-closed bracket must not call endEdit(true)");

            // Case 3: ownership check itself throws -> fails closed without calling groupUndo.undo() or endEdit(true)
            host.setOnImportHook(null);
            host.setNextGetCurrentUndoFailure(new RuntimeException("simulated currentUndo read failure"));
            assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertEquals(0, host.lastGroupUndoCount(), "unconfirmed ownership must not call groupUndo.undo()");
            assertEquals(0, host.endEditCount(), "unconfirmed ownership must not call endEdit(true)");
        }
    }

    @Test
    void rollbackFailsClosedOnEndEditAndReadbackFailuresAndHandlesSuccessPathEndEditFailure() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-end-readback-failures"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("end-readback.psd");
            Files.writeString(psd, "8BPS-end-readback-data");

            final VerifiedTypedEditorCommandOperations ops = host.productionSplitOperations("5.3.05");

            // Case 1: endEdit(true) throws during rollback -> fails closed with RollbackFailed
            host.setFailNextImport(true);
            host.setNextEndEditFailure(new RuntimeException("simulated endEdit(true) failure"));
            final VerifiedTypedEditorCommandOperations.RollbackFailed endFailed = assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertNotNull(endFailed.getCause());
            assertEquals(1, host.lastGroupUndoCount());
            host.setEditing(false);
            host.setCurrentUndo(null);
            host.setNextEndEditFailure(null);

            // Case 2: undo-position readback throws during rollback -> fails closed with RollbackFailed
            host.setFailUndoPosOnCall(2, new RuntimeException("simulated undoPos readback failure"));
            final VerifiedTypedEditorCommandOperations.RollbackFailed readbackFailed = assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertNotNull(readbackFailed.getCause());
            host.clearUndoPosFailure();

            // Case 3: endEdit(false) throws on the success path while bracket is still open -> rolls back cleanly
            host.setFailNextImport(false);
            host.setNextEndEditFailureOnce(new RuntimeException("simulated endEdit(false) commit failure"));
            final int layersBefore = host.importedLayerCount();
            final EditorCommandResult commitFailureResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
            assertEquals(EditorCommandResult.Status.FAILED, commitFailureResult.status());
            assertEquals(layersBefore, host.importedLayerCount(), "failed endEdit(false) must rewind imported layer");
            assertFalse(host.isEditing(), "edit bracket must be closed after endEdit(false) rollback");
            assertFalse(host.documentDirty(), "failed endEdit(false) must not mark document dirty");
        }
    }

    @Test
    void verifiedEditorCommandAdapterDispatchesAddAsNewLayeredImageOffEdtAndMutatesOnEdt() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-adapter-edt"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("adapter-outfit.psd");
            Files.writeString(psd, "8BPS-adapter-outfit-data");

            final AtomicBoolean edtResponsiveDuringParse = new AtomicBoolean(false);
            host.setOnParse(() -> {
                final CountDownLatch probe = new CountDownLatch(1);
                SwingUtilities.invokeLater(probe::countDown);
                try {
                    edtResponsiveDuringParse.set(probe.await(2, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });

            final VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");
            final EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));

            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertFalse(host.parsedOnEdt(), "CPsdDocument parsing must execute off the Swing EDT");
            assertFalse(host.constructedOnEdt(), "CLayeredImage construction must execute off the Swing EDT");
            assertTrue(edtResponsiveDuringParse.get(), "Swing EDT must remain responsive during off-EDT PSD parse");
            assertTrue(host.beginEditOnEdt(), "GroupUndo beginEdit must execute on the Swing EDT");
            assertTrue(host.importOnEdt(), "CEPsdImport_Import must execute on the Swing EDT");
            assertTrue(host.endEditOnEdt(), "GroupUndo endEdit must execute on the Swing EDT");
            assertTrue(host.markDirtyOnEdt(), "markDirty must execute on the Swing EDT");
            assertTrue(host.paletteRefreshOnEdt(), "palette refresh must execute on the Swing EDT");
        }
    }

    @Test
    void verifiedEditorCommandAdapterDispatchesOpenPsdOffEdtAndCommitsOnEdt() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-open-psd-edt"), true);
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("new-model-character.psd");
            Files.writeString(psd, "8BPS-new-model-data");
            host.setLayeredImageDimensions(6000, 3000);

            final AtomicBoolean edtResponsiveDuringParse = new AtomicBoolean(false);
            host.setOnParse(() -> {
                final CountDownLatch probe = new CountDownLatch(1);
                SwingUtilities.invokeLater(probe::countDown);
                try {
                    edtResponsiveDuringParse.set(probe.await(2, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });

            final VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");
            final EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.OPEN, psd, EditorOverwritePolicy.REJECT_EXISTING, false, Optional.empty()));

            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertFalse(host.parsedOnEdt(), "CPsdDocument parsing must execute off the Swing EDT");
            assertFalse(host.constructedOnEdt(), "CLayeredImage construction must execute off the Swing EDT");
            assertTrue(edtResponsiveDuringParse.get(), "Swing EDT must remain responsive during off-EDT PSD parse");
            assertTrue(host.importOnEdt(), "CEPsdImport_Import must execute on the Swing EDT");
            assertTrue(host.openModelDocumentOnEdt(), "openModelDocument must execute on the Swing EDT");
            assertTrue(host.paletteRefreshOnEdt(), "palette refresh must execute on the Swing EDT");
            assertEquals(4, host.lastPreviewReductionRatio());
            assertEquals(1, host.openModelDocumentCount());
            assertEquals(0, host.nativeOpenModelCount());
        }
    }

    @Test
    void verifiedEditorCommandAdapterOpenPsdAbortsWithInvalidStateWhenAppDisappearsDuringOffEdtParse()
            throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-open-psd-stale"), true);
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("stale-open.psd");
            Files.writeString(psd, "8BPS-stale-open-data");

            host.setOnParse(host::clearAppInstance);
            final VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");
            final EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.OPEN, psd, EditorOverwritePolicy.REJECT_EXISTING, false, Optional.empty()));

            assertEquals(EditorCommandResult.Status.INVALID_STATE, result.status());
            assertEquals(0, host.importCallCount());
            assertEquals(0, host.openModelDocumentCount());
            assertEquals(0, host.nativeOpenModelCount());
        }
    }

    @Test
    void verifiedEditorCommandAdapterDispatchesNonPsdOpenOnEdt() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-open-non-psd-edt"), true);
        try (URLClassLoader ignored = host.loader) {
            final VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");
            for (final String fileName : List.of("model.cmo3", "scene.can3")) {
                final Path file = tempDir.resolve(fileName);
                Files.writeString(file, "dummy-content");
                final EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.OPEN, file, EditorOverwritePolicy.REJECT_EXISTING, false, Optional.empty()));
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status(), fileName);
                assertTrue(host.nativeOpenModelOnEdt(), "fileOpenModel must execute on the Swing EDT for " + fileName);
            }
            assertEquals(2, host.nativeOpenModelCount());
            assertEquals(0, host.openModelDocumentCount());
        }
    }

    @Test
    void addAsNewLayeredImageAbortsWithInvalidStateWhenDocumentSwitchesOrEditStartsDuringOffEdtParse()
            throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-stale-guard"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("stale-guard.psd");
            Files.writeString(psd, "8BPS-stale-guard-data");

            final VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

            // Case 1: active document switches while off-EDT parse is running
            host.setOnParse(host::switchActiveDocument);
            final EditorCommandResult docSwitchedResult = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
            assertEquals(EditorCommandResult.Status.INVALID_STATE, docSwitchedResult.status());
            assertEquals(0, host.beginEditCount());
            assertEquals(0, host.importCallCount());
            assertFalse(host.documentDirty());

            // Restore original document; Case 2: edit starts while off-EDT parse is running
            host.restoreOriginalDocument();
            host.setOnParse(() -> {
                try {
                    host.setEditing(true);
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
            });
            final EditorCommandResult editStartedResult = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
            assertEquals(EditorCommandResult.Status.INVALID_STATE, editStartedResult.status());
            assertEquals(0, host.beginEditCount());
            assertEquals(0, host.importCallCount());
            assertFalse(host.documentDirty());
        }
    }

    @Test
    void rejectsNonPsdExtensionsMissingOptionsAndSymlinksBeforeMutation() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-guard"));
        try (URLClassLoader ignored = host.loader) {
            final VerifiedTypedEditorCommandOperations ops = host.operations("5.3.05");

            final Path png = tempDir.resolve("art.png");
            Files.writeString(png, "not-a-psd");
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    ops.execute(new ResolvedEditorFileCommand(
                                    EditorFileCommand.REIMPORT_PSD,
                                    png,
                                    EditorOverwritePolicy.REJECT_EXISTING,
                                    false,
                                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())))
                            .status());

            final Path psd = tempDir.resolve("valid.psd");
            Files.writeString(psd, "8BPS-valid");
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    ops.execute(new ResolvedEditorFileCommand(
                                    EditorFileCommand.REIMPORT_PSD, psd, EditorOverwritePolicy.REJECT_EXISTING))
                            .status());

            final Path symlinkPsd = tempDir.resolve("link.psd");
            boolean symlinkCreated = false;
            try {
                Files.createSymbolicLink(symlinkPsd, psd);
                symlinkCreated = true;
            } catch (UnsupportedOperationException | java.io.IOException ignoredOnUnprivilegedHost) {
                // Unprivileged Windows hosts without Developer Mode cannot create symlinks.
            }
            if (symlinkCreated) {
                assertEquals(
                        EditorCommandResult.Status.REJECTED,
                        ops.execute(new ResolvedEditorFileCommand(
                                        EditorFileCommand.REIMPORT_PSD,
                                        symlinkPsd,
                                        EditorOverwritePolicy.REJECT_EXISTING,
                                        false,
                                        Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())))
                                .status());
            }

            assertEquals(0, host.beginEditCount());
            assertEquals(0, host.importCallCount());
        }
    }

    @Test
    void runtimeEditorCommandServiceRequiresWriteReadAndFileReadForReimportPsd() {
        final EditorCommandAdapter adapter = new EditorCommandAdapter() {
            @Override
            public Set<dev.turboism.sdk.cubism.command.EditorCommand> available() {
                return Set.of();
            }

            @Override
            public EditorCommandResult execute(final dev.turboism.sdk.cubism.command.EditorCommand command) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }

            @Override
            public EditorCommandResult execute(
                    final dev.turboism.sdk.cubism.command.EditorParameterizedRequest command) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
            }
        };
        final EditorFileCommandResolver resolver = request -> new ResolvedEditorFileCommand(
                request.command(), tempDir.resolve("art.psd"), request.overwritePolicy(), false, request.options());
        final EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.REIMPORT_PSD,
                readHandle(),
                EditorOverwritePolicy.REJECT_EXISTING,
                Optional.of(EditorPsdReimportOptions.replaceRawImages(List.of(new RawImageId("raw-1")))));

        // Missing WRITE_PERMISSION must be denied
        final RuntimeEditorCommandService readOnlyService = new RuntimeEditorCommandService(
                adapter,
                new dev.turboism.permissions.CubismPermissionGate(
                        "test.plugin",
                        List.of(
                                dev.turboism.test.Stubs.permission(
                                        RuntimeEditorCommandService.READ_PERMISSION, "plugin", "test"),
                                dev.turboism.test.Stubs.permission(
                                        dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ,
                                        "plugin",
                                        "test")),
                        ignored -> {},
                        java.time.Clock.systemUTC()),
                resolver);
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnlyService.execute(request).status());

        // All three permissions (READ + WRITE + FILE_READ) allow execution
        final RuntimeEditorCommandService fullService = new RuntimeEditorCommandService(
                adapter,
                new dev.turboism.permissions.CubismPermissionGate(
                        "test.plugin",
                        List.of(
                                dev.turboism.test.Stubs.permission(
                                        RuntimeEditorCommandService.READ_PERMISSION, "plugin", "test"),
                                dev.turboism.test.Stubs.permission(
                                        RuntimeEditorCommandService.WRITE_PERMISSION, "plugin", "test"),
                                dev.turboism.test.Stubs.permission(
                                        dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ,
                                        "plugin",
                                        "test")),
                        ignored -> {},
                        java.time.Clock.systemUTC()),
                resolver);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                fullService.execute(request).status());
    }

    @Test
    void psdImportAndReimportSupportBlendModePoliciesOn5301PlusAndPreviewReductionRatio() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-5305-modes"), true);
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("character.psd");
            Files.writeString(psd, "8BPS-character-data");
            final VerifiedTypedEditorCommandOperations ops = host.operations("5.3.05");

            // 1. Default OPEN uses FOLLOW_TARGET_VERSION (enum constant "a") and automatic preview ratio
            host.setLayeredImageDimensions(6000, 3000); // >4096 and <=8192 -> recommended ratio 4
            final EditorCommandResult defaultOpen = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.OPEN, psd, EditorOverwritePolicy.REJECT_EXISTING, false, Optional.empty()));
            assertEquals(EditorCommandResult.Status.EXECUTED, defaultOpen.status());
            assertEquals(1, host.fiveArgCallCount());
            assertEquals(0, host.fourArgCallCount());
            assertEquals("a", host.lastModeName());
            assertEquals(4, host.lastPreviewReductionRatio());
            assertEquals(1, host.openModelDocumentCount());

            // 2. Explicit FORCE_5_2_EARLIER (enum constant "b") and explicit previewReductionRatio=2
            final EditorCommandResult force52Open = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.OPEN,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(new EditorPsdImportOptions(PsdBlendModePolicy.FORCE_5_2_EARLIER, OptionalInt.of(2)))));
            assertEquals(EditorCommandResult.Status.EXECUTED, force52Open.status());
            assertEquals(2, host.fiveArgCallCount());
            assertEquals(0, host.fourArgCallCount());
            assertEquals("b", host.lastModeName());
            assertEquals(2, host.lastPreviewReductionRatio());
            assertEquals(2, host.openModelDocumentCount());

            // 3. REIMPORT_PSD ADD_AS_NEW_LAYERED_IMAGE passes FOLLOW_TARGET_VERSION ("a") and FORCE_5_2_EARLIER ("b")
            final EditorCommandResult reimportFollow = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(
                            EditorPsdReimportOptions.addAsNewLayeredImage(PsdBlendModePolicy.FOLLOW_TARGET_VERSION))));
            assertEquals(EditorCommandResult.Status.EXECUTED, reimportFollow.status());
            assertEquals(3, host.fiveArgCallCount());
            assertEquals("a", host.lastModeName());

            final EditorCommandResult reimportForce52 = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage(PsdBlendModePolicy.FORCE_5_2_EARLIER))));
            assertEquals(EditorCommandResult.Status.EXECUTED, reimportForce52.status());
            assertEquals(4, host.fiveArgCallCount());
            assertEquals("b", host.lastModeName());

            // 4. Non-PSD files reject EditorPsdImportOptions before dispatch
            for (final String nonPsdName : List.of("model.cmo3", "scene.can3")) {
                final Path nonPsd = tempDir.resolve(nonPsdName);
                Files.writeString(nonPsd, "dummy");
                final EditorCommandResult rejected = ops.execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.OPEN,
                        nonPsd,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        false,
                        Optional.of(EditorPsdImportOptions.withPreviewReductionRatio(2))));
                assertEquals(EditorCommandResult.Status.REJECTED, rejected.status());
            }
            assertEquals(0, host.nativeOpenModelCount());
        }
    }

    @Test
    void pre5301HostUsesFourArgImportForDefaultAndReturnsUnavailableForForce52Earlier() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-5300-legacy"), false);
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("legacy.psd");
            Files.writeString(psd, "8BPS-legacy-data");

            for (final String legacyVersion : List.of("5.0.00", "5.3.00")) {
                final VerifiedTypedEditorCommandOperations ops = host.operations(legacyVersion);

                // OPEN with FORCE_5_2_EARLIER returns UNAVAILABLE without invoking importer or fallback open
                final int callsBefore = host.fourArgCallCount();
                final EditorCommandResult openUnavailable = ops.execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.OPEN,
                        psd,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        false,
                        Optional.of(EditorPsdImportOptions.withBlendModePolicy(PsdBlendModePolicy.FORCE_5_2_EARLIER))));
                assertEquals(EditorCommandResult.Status.UNAVAILABLE, openUnavailable.status());
                assertEquals(callsBefore, host.fourArgCallCount());
                assertEquals(0, host.nativeOpenModelCount());

                // REIMPORT_PSD with FORCE_5_2_EARLIER returns UNAVAILABLE without starting edit transaction
                final int beginBefore = host.beginEditCount();
                final EditorCommandResult reimportUnavailable = ops.execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.REIMPORT_PSD,
                        psd,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        false,
                        Optional.of(
                                EditorPsdReimportOptions.addAsNewLayeredImage(PsdBlendModePolicy.FORCE_5_2_EARLIER))));
                assertEquals(EditorCommandResult.Status.UNAVAILABLE, reimportUnavailable.status());
                assertEquals(beginBefore, host.beginEditCount());
                assertEquals(callsBefore, host.fourArgCallCount());

                // Default FOLLOW_TARGET_VERSION with explicit previewReductionRatio succeeds via 4-arg overload
                final EditorCommandResult openDefault = ops.execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.OPEN,
                        psd,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        false,
                        Optional.of(EditorPsdImportOptions.withPreviewReductionRatio(8))));
                assertEquals(EditorCommandResult.Status.EXECUTED, openDefault.status());
                assertEquals(callsBefore + 1, host.fourArgCallCount());
                assertEquals(8, host.lastPreviewReductionRatio());

                // Default REIMPORT_PSD succeeds via 4-arg overload
                final EditorCommandResult reimportDefault = ops.execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.REIMPORT_PSD,
                        psd,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        false,
                        Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
                assertEquals(EditorCommandResult.Status.EXECUTED, reimportDefault.status());
                assertEquals(callsBefore + 2, host.fourArgCallCount());
            }
        }
    }

    private static UserFileHandle readHandle() {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "grant-psd";
            }

            @Override
            public String displayName() {
                return "art.psd";
            }

            @Override
            public UserFileMode mode() {
                return UserFileMode.READ;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }

    private static SyntheticCubismHost compileSyntheticHost(final Path outDir) throws Exception {
        return compileSyntheticHost(outDir, false);
    }

    private static SyntheticCubismHost compileSyntheticHost(final Path outDir, final boolean includeFiveArgMode)
            throws Exception {
        final Path srcDir = outDir.resolve("src");
        Files.createDirectories(srcDir);
        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com/live2d/util/a/a.java", """
                package com.live2d.util.a;
                public class a {}
                """);
        sources.put("com/live2d/graphics/psd/CPsdDocument.java", """
                package com.live2d.graphics.psd;
                import java.io.File;
                import javax.swing.SwingUtilities;
                public class CPsdDocument {
                    public static final Companion a = new Companion();
                    public static volatile boolean parsedOnEdt;
                    public static volatile Runnable onParse;
                    public static class Companion {
                        public CPsdDocument a(File f, boolean b1, boolean b2) {
                            parsedOnEdt = SwingUtilities.isEventDispatchThread();
                            final Runnable hook = onParse;
                            if (hook != null) {
                                hook.run();
                            }
                            return new CPsdDocument();
                        }
                    }
                }
                """);
        sources.put("com/live2d/cubism/doc/resources/CLayeredImage.java", """
                package com.live2d.cubism.doc.resources;
                import com.live2d.graphics.psd.CPsdDocument;
                import java.io.File;
                import javax.swing.SwingUtilities;
                public class CLayeredImage {
                    public static volatile boolean constructedOnEdt;
                    public static int nextWidth = 1024;
                    public static int nextHeight = 1024;
                    public final File file;
                    public final String name;
                    public CLayeredImage(CPsdDocument doc, File file, String name) {
                        constructedOnEdt = SwingUtilities.isEventDispatchThread();
                        this.file = file;
                        this.name = name;
                    }
                    public int getWidth() { return nextWidth; }
                    public int getHeight() { return nextHeight; }
                }
                """);
        sources.put("com/live2d/cubism/doc/model/CModelSource.java", """
                package com.live2d.cubism.doc.model;
                import java.util.List;
                public class CModelSource {
                    public static int lastPreviewReductionRatio = -1;
                    public final String name;
                    public final SyntheticTextureManager textureManager = new SyntheticTextureManager();
                    public int importedLayerCount;
                    public int updateModelInstancesCount;
                    public int lastSyncedLayerCount = -1;
                    public List<String> events;
                    public CModelSource(String name) { this.name = name; }
                    public SyntheticTextureManager getTextureManager() { return textureManager; }
                    public void updateModelInstances() {
                        updateModelInstancesCount++;
                        lastSyncedLayerCount = importedLayerCount;
                        if (events != null) {
                            events.add("updateModelInstances");
                        }
                    }
                    public static class SyntheticTextureManager {
                        public void setPreviewReductionRatio(int ratio) {
                            lastPreviewReductionRatio = ratio;
                        }
                    }
                }
                """);
        sources.put("com/live2d/undo/GroupUndo.java", """
                package com.live2d.undo;
                import java.util.List;
                import javax.swing.SwingUtilities;
                public class GroupUndo {
                    public static volatile Throwable nextUndoFailure;
                    public final String label;
                    public final List<String> events;
                    public int undoCount;
                    public boolean undoOnEdt;
                    public Runnable undoAction;
                    public GroupUndo() { this("", null); }
                    public GroupUndo(String label) { this(label, null); }
                    public GroupUndo(String label, List<String> events) {
                        this.label = label;
                        this.events = events;
                    }
                    public void undo() {
                        undoCount++;
                        undoOnEdt = SwingUtilities.isEventDispatchThread();
                        if (events != null) {
                            events.add("groupUndo.undo");
                        }
                        final Throwable failure = nextUndoFailure;
                        if (failure instanceof Error error) {
                            throw error;
                        }
                        if (failure instanceof RuntimeException runtime) {
                            throw runtime;
                        }
                        if (undoAction != null) {
                            undoAction.run();
                        }
                    }
                }
                """);
        final String psdImportSource = includeFiveArgMode ? """
                package com.live2d.cubism.process.psd;
                import com.live2d.cubism.doc.model.CModelSource;
                import com.live2d.cubism.doc.resources.CLayeredImage;
                import com.live2d.undo.GroupUndo;
                import java.io.File;
                import java.util.List;
                import javax.swing.SwingUtilities;
                public class CEPsdImport_Import {
                    public enum a { a, b }
                    public static final CEPsdImport_Import a = new CEPsdImport_Import();
                    public static int callCount;
                    public static int fourArgCallCount;
                    public static int fiveArgCallCount;
                    public static String lastModeName;
                    public static Object lastModelSource;
                    public static Object lastGroupUndo;
                    public static boolean failNext;
                    public static boolean importOnEdt;
                    public static volatile Runnable onImportHook;
                    public List<Object> a(CModelSource src, File f, CLayeredImage img, a mode, GroupUndo undo) {
                        callCount++;
                        fiveArgCallCount++;
                        lastModeName = mode == null ? null : mode.name();
                        importOnEdt = SwingUtilities.isEventDispatchThread();
                        lastModelSource = src;
                        lastGroupUndo = undo;
                        if (undo.events != null) {
                            undo.events.add("import");
                        }
                        src.importedLayerCount++;
                        undo.undoAction = () -> src.importedLayerCount--;
                        final Runnable hook = onImportHook;
                        if (hook != null) {
                            hook.run();
                        }
                        if (failNext) {
                            throw new RuntimeException("simulated psd import failure");
                        }
                        return List.of();
                    }
                }
                """ : """
                package com.live2d.cubism.process.psd;
                import com.live2d.cubism.doc.model.CModelSource;
                import com.live2d.cubism.doc.resources.CLayeredImage;
                import com.live2d.undo.GroupUndo;
                import java.io.File;
                import java.util.List;
                import javax.swing.SwingUtilities;
                public class CEPsdImport_Import {
                    public static final CEPsdImport_Import a = new CEPsdImport_Import();
                    public static int callCount;
                    public static int fourArgCallCount;
                    public static int fiveArgCallCount;
                    public static String lastModeName;
                    public static Object lastModelSource;
                    public static Object lastGroupUndo;
                    public static boolean failNext;
                    public static boolean importOnEdt;
                    public static volatile Runnable onImportHook;
                    public List<Object> a(CModelSource src, File f, CLayeredImage img, GroupUndo undo) {
                        callCount++;
                        fourArgCallCount++;
                        importOnEdt = SwingUtilities.isEventDispatchThread();
                        lastModelSource = src;
                        lastGroupUndo = undo;
                        if (undo.events != null) {
                            undo.events.add("import");
                        }
                        src.importedLayerCount++;
                        undo.undoAction = () -> src.importedLayerCount--;
                        final Runnable hook = onImportHook;
                        if (hook != null) {
                            hook.run();
                        }
                        if (failNext) {
                            throw new RuntimeException("simulated psd import failure");
                        }
                        return List.of();
                    }
                }
                """;
        sources.put("com/live2d/cubism/process/psd/CEPsdImport_Import.java", psdImportSource);
        sources.put("com/live2d/cubism/appCtrl/SyntheticHostApp.java", """
                package com.live2d.cubism.appCtrl;
                import com.live2d.cubism.doc.model.CModelSource;
                import com.live2d.undo.GroupUndo;
                import com.live2d.util.a.a;
                import java.io.File;
                import java.util.ArrayList;
                import java.util.List;
                import javax.swing.SwingUtilities;
                public class SyntheticHostApp {
                    public static SyntheticHostApp INSTANCE;
                    public volatile SyntheticViewContext viewContext;
                    public final SyntheticUpdateManager updateManager = new SyntheticUpdateManager();
                    public final SyntheticCompletePack completePack = new SyntheticCompletePack();
                    public int openModelDocumentCount;
                    public int nativeOpenModelCount;
                    public boolean openModelDocumentOnEdt;
                    public boolean nativeOpenModelOnEdt;
                    public SyntheticHostApp(SyntheticViewContext vc) { this.viewContext = vc; }
                    public static SyntheticHostApp instance() { return INSTANCE; }
                    public SyntheticViewContext currentViewContext() { return viewContext; }
                    public SyntheticUpdateManager getUpdateManager() { return updateManager; }
                    public SyntheticCompletePack getCompletePack() { return completePack; }
                    public void openModel(File f, boolean b) {
                        nativeOpenModelCount++;
                        nativeOpenModelOnEdt = SwingUtilities.isEventDispatchThread();
                    }
                    public void openModelDocument(String n, CModelSource s, File f, boolean b, a p) {
                        openModelDocumentCount++;
                        openModelDocumentOnEdt = SwingUtilities.isEventDispatchThread();
                    }
                    public static class SyntheticCompletePack {
                        public boolean parameterUpdated;
                        public boolean partPaletteUpdated;
                        public boolean deformerPaletteUpdated;
                        public boolean canvasRepainted;
                        public void updateParameter(boolean b) { parameterUpdated = true; }
                        public void updatePartPalette(boolean b) { partPaletteUpdated = true; }
                        public void updateDeformerPalette(boolean b) { deformerPaletteUpdated = true; }
                        public void repaintCanvas(boolean b) { canvasRepainted = true; }
                    }
                    public static class SyntheticUpdateManager {
                        public boolean projectUpdated;
                        public boolean partUpdated;
                        public boolean deformerUpdated;
                        public boolean updatedOnEdt;
                        public void updateProject() {
                            projectUpdated = true;
                            updatedOnEdt = SwingUtilities.isEventDispatchThread();
                        }
                        public void updatePart(boolean b) { partUpdated = true; }
                        public void updateDeformer(boolean b) { deformerUpdated = true; }
                    }
                    public static class SyntheticViewContext {
                        public final SyntheticDocument document;
                        public SyntheticViewContext(SyntheticDocument d) { this.document = d; }
                        public SyntheticDocument document() { return document; }
                    }
                    public static class SyntheticDocument {
                        public final CModelSource modelSource;
                        public final SyntheticEditMode editMode = new SyntheticEditMode();
                        public boolean dirty;
                        public boolean markDirtyOnEdt;
                        public SyntheticDocument(CModelSource s) {
                            this.modelSource = s;
                            s.events = editMode.events;
                        }
                        public CModelSource modelSource() { return modelSource; }
                        public SyntheticEditMode editMode() { return editMode; }
                        public SyntheticUndoManager getUndoManager() { return editMode.undoManager; }
                        public void markDirty() {
                            dirty = true;
                            markDirtyOnEdt = SwingUtilities.isEventDispatchThread();
                        }
                    }
                    public static class SyntheticUndoManager {
                        public int pos;
                        public int getPosCalls;
                        public int failGetPosOnCall;
                        public RuntimeException failGetPosError;
                        public int getPos() {
                            getPosCalls++;
                            if (failGetPosError != null && getPosCalls == failGetPosOnCall) {
                                throw failGetPosError;
                            }
                            return pos;
                        }
                    }
                    public static class SyntheticEditMode {
                        public final SyntheticUndoManager undoManager = new SyntheticUndoManager();
                        public final List<String> events = new ArrayList<>();
                        public volatile boolean editing;
                        public boolean leaveEditingTrueOnEnd;
                        public boolean incrementUndoPosOnCancel;
                        public Throwable nextGetCurrentUndoFailure;
                        public Throwable nextEndEditFailure;
                        public boolean clearEndEditFailureAfterThrow;
                        public int beginCount;
                        public int endCount;
                        public int lastDefaultMask = -1;
                        public boolean lastEndCancelled;
                        public GroupUndo lastGroupUndo;
                        public GroupUndo currentUndo;
                        public boolean beginEditOnEdt;
                        public boolean endEditOnEdt;
                        public SyntheticUndoManager getUndoManager() { return undoManager; }
                        public boolean isEditing() { return editing; }
                        public GroupUndo getCurrentUndo() {
                            final Throwable failure = nextGetCurrentUndoFailure;
                            if (failure instanceof Error error) {
                                throw error;
                            }
                            if (failure instanceof RuntimeException runtime) {
                                throw runtime;
                            }
                            return currentUndo;
                        }
                        public GroupUndo beginEdit(String label) {
                            beginCount++;
                            beginEditOnEdt = SwingUtilities.isEventDispatchThread();
                            editing = true;
                            lastGroupUndo = new GroupUndo(label, events);
                            currentUndo = lastGroupUndo;
                            return lastGroupUndo;
                        }
                        public void endEdit(boolean cancel, Object unused) {
                            final Throwable failure = nextEndEditFailure;
                            if (failure != null) {
                                if (clearEndEditFailureAfterThrow) {
                                    nextEndEditFailure = null;
                                    clearEndEditFailureAfterThrow = false;
                                }
                                if (failure instanceof Error error) {
                                    throw error;
                                }
                                if (failure instanceof RuntimeException runtime) {
                                    throw runtime;
                                }
                            }
                            endCount++;
                            endEditOnEdt = SwingUtilities.isEventDispatchThread();
                            lastEndCancelled = cancel;
                            events.add("endEdit(cancel=" + cancel + ")");
                            // Real ACEditMode.endEdit(true, null) discards the bracket without invoking undo(),
                            // while endEdit(false, null) commits the GroupUndo onto the native Undo stack.
                            if (!cancel || incrementUndoPosOnCancel) {
                                undoManager.pos++;
                            }
                            editing = leaveEditingTrueOnEnd;
                            if (!editing) {
                                currentUndo = null;
                            }
                        }
                    }
                    public static class SyntheticEditModeDefaults {
                        // Faithfully models Kotlin IEditMode$b.a default-parameter bitmask semantics:
                        // bit 0 (1) resets isCancel to false; bit 1 (2) defaults Function1 callback to null.
                        public static boolean a(
                                SyntheticEditMode editMode,
                                boolean isCancel,
                                Object callback,
                                int mask,
                                Object marker) {
                            editMode.lastDefaultMask = mask;
                            if ((mask & 1) != 0) {
                                isCancel = false;
                            }
                            if ((mask & 2) != 0) {
                                callback = null;
                            }
                            editMode.endEdit(isCancel, callback);
                            return true;
                        }
                    }
                }
                """);

        final List<String> paths = new ArrayList<>();
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            final Path file = srcDir.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue());
            paths.add(file.toString());
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available");
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.toString());
        args.addAll(paths);
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)));

        final URLClassLoader loader =
                new URLClassLoader(new URL[] {outDir.toUri().toURL()}, null);
        return new SyntheticCubismHost(loader);
    }

    private static final class SyntheticCubismHost {
        final URLClassLoader loader;
        final Class<?> appClass;
        final Class<?> completePackClass;
        final Class<?> viewClass;
        final Class<?> docClass;
        final Class<?> editModeClass;
        final Class<?> editModeDefaultsClass;
        final Class<?> undoManagerClass;
        final Class<?> modelSourceClass;
        final Class<?> groupUndoClass;
        final Class<?> importClass;
        final Class<?> psdDocClass;
        final Class<?> layeredImageClass;
        final Object modelSource;
        final Object document;
        final Object originalViewContext;
        final Object editMode;
        final Object app;

        SyntheticCubismHost(final URLClassLoader loader) throws Exception {
            this.loader = loader;
            this.appClass = loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp");
            this.completePackClass =
                    loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticCompletePack");
            this.viewClass = loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticViewContext");
            this.docClass = loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticDocument");
            this.editModeClass = loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticEditMode");
            this.editModeDefaultsClass =
                    loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticEditModeDefaults");
            this.undoManagerClass = loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticUndoManager");
            this.modelSourceClass = loader.loadClass("com.live2d.cubism.doc.model.CModelSource");
            this.groupUndoClass = loader.loadClass("com.live2d.undo.GroupUndo");
            this.importClass = loader.loadClass("com.live2d.cubism.process.psd.CEPsdImport_Import");
            this.psdDocClass = loader.loadClass("com.live2d.graphics.psd.CPsdDocument");
            this.layeredImageClass = loader.loadClass("com.live2d.cubism.doc.resources.CLayeredImage");
            this.modelSource = modelSourceClass.getConstructor(String.class).newInstance("ActiveModel");
            this.document = docClass.getConstructor(modelSourceClass).newInstance(modelSource);
            this.editMode = docClass.getMethod("editMode").invoke(document);
            this.originalViewContext = viewClass.getConstructor(docClass).newInstance(document);
            this.app = appClass.getConstructor(viewClass).newInstance(originalViewContext);
            appClass.getField("INSTANCE").set(null, app);
        }

        VerifiedMemberResolver resolver(final String version) {
            return editorModelResolver(version, true);
        }

        VerifiedMemberResolver editorModelResolver(final String version, final boolean includeGroupUndo) {
            final Map<String, StaticSelector> selectors = baseSelectors();
            addEditorModelSelectors(selectors, includeGroupUndo);
            return TestVerifiedResolvers.create(
                    version,
                    "editor-file-commands",
                    Set.of("test.capability"),
                    List.copyOf(selectors.values()),
                    loader);
        }

        VerifiedMemberResolver productionFileCommandResolver(final String version) {
            return TestVerifiedResolvers.create(
                    version,
                    "editor-file-commands",
                    Set.of("test.capability"),
                    List.copyOf(baseSelectors().values()),
                    loader);
        }

        VerifiedMemberResolver productionEditorModelResolver(final String version) {
            final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
            addEditorModelSelectors(selectors, true);
            return TestVerifiedResolvers.create(
                    version, "editor-model", Set.of("test.capability"), List.copyOf(selectors.values()), loader);
        }

        private void addEditorModelSelectors(
                final Map<String, StaticSelector> selectors, final boolean includeGroupUndo) {
            final String appInternal = appClass.getName().replace('.', '/');
            final String completePackInternal = completePackClass.getName().replace('.', '/');
            final String docInternal = docClass.getName().replace('.', '/');
            final String srcInternal = modelSourceClass.getName().replace('.', '/');
            final String editInternal = editModeClass.getName().replace('.', '/');
            final String undoManagerInternal = undoManagerClass.getName().replace('.', '/');
            final String undoInternal = groupUndoClass.getName().replace('.', '/');

            selectors.put(
                    "cubism.editor-model.modeling-document.edit-mode",
                    StaticSelector.method(
                            "cubism.editor-model.modeling-document.edit-mode",
                            docInternal,
                            "editMode",
                            "()L" + editInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_IS_EDITING,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_IS_EDITING,
                            editInternal,
                            "isEditing",
                            "()Z",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-history.document.undo-manager",
                    StaticSelector.method(
                            "cubism.editor-history.document.undo-manager",
                            docInternal,
                            "getUndoManager",
                            "()L" + undoManagerInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-history.manager.position",
                    StaticSelector.method(
                            "cubism.editor-history.manager.position",
                            undoManagerInternal,
                            "getPos",
                            "()I",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.edit-mode.begin",
                    StaticSelector.method(
                            "cubism.editor-model.edit-mode.begin",
                            editInternal,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + undoInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.edit-mode.end",
                    StaticSelector.method(
                            "cubism.editor-model.edit-mode.end",
                            editInternal,
                            "endEdit",
                            "(ZLjava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.edit-mode.current-undo",
                    StaticSelector.method(
                            "cubism.editor-model.edit-mode.current-undo",
                            editInternal,
                            "getCurrentUndo",
                            "()L" + undoInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            if (includeGroupUndo) {
                selectors.put(
                        "cubism.editor-model.undo.group-undo",
                        StaticSelector.method(
                                "cubism.editor-model.undo.group-undo",
                                undoInternal,
                                "undo",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC));
            }
            selectors.put(
                    "cubism.editor-model.modeling-document.mark-dirty",
                    StaticSelector.method(
                            "cubism.editor-model.modeling-document.mark-dirty",
                            docInternal,
                            "markDirty",
                            "()V",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.model-source.update-instances",
                    StaticSelector.method(
                            "cubism.editor-model.model-source.update-instances",
                            srcInternal,
                            "updateModelInstances",
                            "()V",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.app-controller.complete-pack",
                    StaticSelector.method(
                            "cubism.editor-model.app-controller.complete-pack",
                            appInternal,
                            "getCompletePack",
                            "()L" + completePackInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.complete-pack.update-parameter",
                    StaticSelector.method(
                            "cubism.editor-model.complete-pack.update-parameter",
                            completePackInternal,
                            "updateParameter",
                            "(Z)V",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.complete-pack.update-part-palette",
                    StaticSelector.method(
                            "cubism.editor-model.complete-pack.update-part-palette",
                            completePackInternal,
                            "updatePartPalette",
                            "(Z)V",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.complete-pack.update-deformer-palette",
                    StaticSelector.method(
                            "cubism.editor-model.complete-pack.update-deformer-palette",
                            completePackInternal,
                            "updateDeformerPalette",
                            "(Z)V",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    StaticSelector.method(
                            "cubism.editor-model.complete-pack.repaint-canvas",
                            completePackInternal,
                            "repaintCanvas",
                            "(Z)V",
                            StaticSelector.ACCESS_PUBLIC));
        }

        VerifiedMemberResolver canvasOnlyResolver(final String version, final boolean includeGroupUndo) {
            final Map<String, StaticSelector> selectors = baseSelectors();
            final String docInternal = docClass.getName().replace('.', '/');
            final String editInternal = editModeClass.getName().replace('.', '/');
            final String defaultsInternal = editModeDefaultsClass.getName().replace('.', '/');
            final String undoManagerInternal = undoManagerClass.getName().replace('.', '/');
            final String undoInternal = groupUndoClass.getName().replace('.', '/');

            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_EDIT_MODE,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_EDIT_MODE,
                            docInternal,
                            "editMode",
                            "()L" + editInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_IS_EDITING,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_IS_EDITING,
                            editInternal,
                            "isEditing",
                            "()Z",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_MANAGER,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_MANAGER,
                            editInternal,
                            "getUndoManager",
                            "()L" + undoManagerInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_POS,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_POS,
                            undoManagerInternal,
                            "getPos",
                            "()I",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_BEGIN_EDIT,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_BEGIN_EDIT,
                            editInternal,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + undoInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_END_EDIT_DEFAULT,
                    StaticSelector.staticMethod(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_END_EDIT_DEFAULT,
                            defaultsInternal,
                            "a",
                            "(L" + editInternal + ";ZLjava/lang/Object;ILjava/lang/Object;)Z",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            if (includeGroupUndo) {
                selectors.put(
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_GROUP_UNDO,
                        StaticSelector.method(
                                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_GROUP_UNDO,
                                undoInternal,
                                "undo",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC));
            }
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MARK_DIRTY,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MARK_DIRTY,
                            docInternal,
                            "markDirty",
                            "()V",
                            StaticSelector.ACCESS_PUBLIC));

            return TestVerifiedResolvers.create(
                    version, "ui-top-menu", Set.of("test.capability"), List.copyOf(selectors.values()), loader);
        }

        private Map<String, StaticSelector> baseSelectors() {
            final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
            final String appInternal = appClass.getName().replace('.', '/');
            final String viewInternal = viewClass.getName().replace('.', '/');
            final String docInternal = docClass.getName().replace('.', '/');
            final String srcInternal = modelSourceClass.getName().replace('.', '/');

            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    StaticSelector.staticMethod(
                            VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                            appInternal,
                            "instance",
                            "()L" + appInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_OPEN_MODEL,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.FILE_OPEN_MODEL,
                            appInternal,
                            "openModel",
                            "(Ljava/io/File;Z)V",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                            appInternal,
                            "currentViewContext",
                            "()L" + viewInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                    StaticSelector.classSelector(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW, viewInternal));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                            viewInternal,
                            "document",
                            "()L" + docInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                            docInternal,
                            "modelSource",
                            "()L" + srcInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            return selectors;
        }

        VerifiedTypedEditorCommandOperations operations(final String version) {
            final VerifiedMemberResolver resolver = resolver(version);
            return new VerifiedTypedEditorCommandOperations(
                    resolver, resolver, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
        }

        VerifiedTypedEditorCommandOperations productionSplitOperations(final String version) {
            return new VerifiedTypedEditorCommandOperations(
                    productionFileCommandResolver(version),
                    productionEditorModelResolver(version),
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
        }

        VerifiedTypedEditorCommandOperations editorModelOperationsWithoutGroupUndo(final String version) {
            final VerifiedMemberResolver resolver = editorModelResolver(version, false);
            return new VerifiedTypedEditorCommandOperations(
                    resolver, resolver, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
        }

        VerifiedTypedEditorCommandOperations canvasOnlyOperations(
                final String version, final boolean includeGroupUndo) {
            final VerifiedMemberResolver canvasResolver = canvasOnlyResolver(version, includeGroupUndo);
            return new VerifiedTypedEditorCommandOperations(
                    canvasResolver, null, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
        }

        VerifiedEditorCommandAdapter adapter(final String version) {
            final VerifiedMemberResolver resolver = resolver(version);
            return new VerifiedEditorCommandAdapter(resolver, resolver, resolver);
        }

        void setOnParse(final Runnable hook) throws Exception {
            psdDocClass.getField("onParse").set(null, hook);
        }

        void switchActiveDocument() {
            try {
                final Object otherSource =
                        modelSourceClass.getConstructor(String.class).newInstance("OtherModel");
                final Object otherDoc =
                        docClass.getConstructor(modelSourceClass).newInstance(otherSource);
                final Object otherVc = viewClass.getConstructor(docClass).newInstance(otherDoc);
                appClass.getField("viewContext").set(app, otherVc);
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        }

        void restoreOriginalDocument() throws Exception {
            appClass.getField("viewContext").set(app, originalViewContext);
        }

        boolean parsedOnEdt() throws Exception {
            return psdDocClass.getField("parsedOnEdt").getBoolean(null);
        }

        boolean constructedOnEdt() throws Exception {
            return layeredImageClass.getField("constructedOnEdt").getBoolean(null);
        }

        boolean importOnEdt() throws Exception {
            return importClass.getField("importOnEdt").getBoolean(null);
        }

        boolean beginEditOnEdt() throws Exception {
            return editModeClass.getField("beginEditOnEdt").getBoolean(editMode);
        }

        boolean endEditOnEdt() throws Exception {
            return editModeClass.getField("endEditOnEdt").getBoolean(editMode);
        }

        boolean markDirtyOnEdt() throws Exception {
            return docClass.getField("markDirtyOnEdt").getBoolean(document);
        }

        boolean paletteRefreshOnEdt() throws Exception {
            final Object um = appClass.getMethod("getUpdateManager").invoke(app);
            return um.getClass().getField("updatedOnEdt").getBoolean(um);
        }

        int importCallCount() throws Exception {
            return importClass.getField("callCount").getInt(null);
        }

        int fourArgCallCount() throws Exception {
            return importClass.getField("fourArgCallCount").getInt(null);
        }

        int fiveArgCallCount() throws Exception {
            return importClass.getField("fiveArgCallCount").getInt(null);
        }

        String lastModeName() throws Exception {
            return (String) importClass.getField("lastModeName").get(null);
        }

        int lastPreviewReductionRatio() throws Exception {
            return modelSourceClass.getField("lastPreviewReductionRatio").getInt(null);
        }

        void setLayeredImageDimensions(final int width, final int height) throws Exception {
            layeredImageClass.getField("nextWidth").setInt(null, width);
            layeredImageClass.getField("nextHeight").setInt(null, height);
        }

        int nativeOpenModelCount() throws Exception {
            return appClass.getField("nativeOpenModelCount").getInt(app);
        }

        Object lastImportedModelSource() throws Exception {
            return importClass.getField("lastModelSource").get(null);
        }

        Object lastImportedGroupUndo() throws Exception {
            return importClass.getField("lastGroupUndo").get(null);
        }

        void setFailNextImport(final boolean fail) throws Exception {
            importClass.getField("failNext").setBoolean(null, fail);
        }

        int openModelDocumentCount() throws Exception {
            return appClass.getField("openModelDocumentCount").getInt(app);
        }

        boolean openModelDocumentOnEdt() throws Exception {
            return appClass.getField("openModelDocumentOnEdt").getBoolean(app);
        }

        boolean nativeOpenModelOnEdt() throws Exception {
            return appClass.getField("nativeOpenModelOnEdt").getBoolean(app);
        }

        void clearAppInstance() {
            try {
                appClass.getField("INSTANCE").set(null, null);
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        }

        void setEditing(final boolean editing) throws Exception {
            editModeClass.getField("editing").setBoolean(editMode, editing);
        }

        boolean isEditing() throws Exception {
            return editModeClass.getField("editing").getBoolean(editMode);
        }

        void setLeaveEditingTrueOnEnd(final boolean leaveOpen) throws Exception {
            editModeClass.getField("leaveEditingTrueOnEnd").setBoolean(editMode, leaveOpen);
        }

        void setNextGroupUndoFailure(final Throwable failure) throws Exception {
            groupUndoClass.getField("nextUndoFailure").set(null, failure);
        }

        int beginEditCount() throws Exception {
            return editModeClass.getField("beginCount").getInt(editMode);
        }

        int endEditCount() throws Exception {
            return editModeClass.getField("endCount").getInt(editMode);
        }

        int lastDefaultMask() throws Exception {
            return editModeClass.getField("lastDefaultMask").getInt(editMode);
        }

        boolean lastEndEditCancelled() throws Exception {
            return editModeClass.getField("lastEndCancelled").getBoolean(editMode);
        }

        Object lastGroupUndo() throws Exception {
            return editModeClass.getField("lastGroupUndo").get(editMode);
        }

        int lastGroupUndoCount() throws Exception {
            final Object undo = lastGroupUndo();
            return undo == null ? 0 : groupUndoClass.getField("undoCount").getInt(undo);
        }

        int importedLayerCount() throws Exception {
            return modelSourceClass.getField("importedLayerCount").getInt(modelSource);
        }

        int undoPos() throws Exception {
            final Object undoManager = editModeClass.getField("undoManager").get(editMode);
            return undoManagerClass.getField("pos").getInt(undoManager);
        }

        @SuppressWarnings("unchecked")
        List<String> events() throws Exception {
            return List.copyOf((List<String>) editModeClass.getField("events").get(editMode));
        }

        boolean documentDirty() throws Exception {
            return docClass.getField("dirty").getBoolean(document);
        }

        boolean palettesRefreshed() throws Exception {
            final Object um = appClass.getMethod("getUpdateManager").invoke(app);
            final Class<?> umClass = um.getClass();
            return umClass.getField("projectUpdated").getBoolean(um)
                    && umClass.getField("partUpdated").getBoolean(um)
                    && umClass.getField("deformerUpdated").getBoolean(um);
        }

        boolean completePackRefreshed() throws Exception {
            final Object cp = appClass.getMethod("getCompletePack").invoke(app);
            final Class<?> cpClass = cp.getClass();
            return cpClass.getField("parameterUpdated").getBoolean(cp)
                    && cpClass.getField("partPaletteUpdated").getBoolean(cp)
                    && cpClass.getField("deformerPaletteUpdated").getBoolean(cp)
                    && cpClass.getField("canvasRepainted").getBoolean(cp);
        }

        int updateModelInstancesCount() throws Exception {
            return modelSourceClass.getField("updateModelInstancesCount").getInt(modelSource);
        }

        int lastSyncedLayerCount() throws Exception {
            return modelSourceClass.getField("lastSyncedLayerCount").getInt(modelSource);
        }

        Object newGroupUndo(final String label) throws Exception {
            return groupUndoClass.getConstructor(String.class).newInstance(label);
        }

        void setOnImportHook(final Runnable hook) throws Exception {
            importClass.getField("onImportHook").set(null, hook);
        }

        void setCurrentUndo(final Object groupUndo) {
            try {
                editModeClass.getField("currentUndo").set(editMode, groupUndo);
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        }

        Object currentUndo() throws Exception {
            return editModeClass.getField("currentUndo").get(editMode);
        }

        void setEditingUnchecked(final boolean editing) {
            try {
                setEditing(editing);
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        }

        void setIncrementUndoPosOnCancel(final boolean increment) throws Exception {
            editModeClass.getField("incrementUndoPosOnCancel").setBoolean(editMode, increment);
        }

        void setNextGetCurrentUndoFailure(final Throwable failure) throws Exception {
            editModeClass.getField("nextGetCurrentUndoFailure").set(editMode, failure);
        }

        void setNextEndEditFailure(final Throwable failure) throws Exception {
            editModeClass.getField("nextEndEditFailure").set(editMode, failure);
            editModeClass.getField("clearEndEditFailureAfterThrow").setBoolean(editMode, false);
        }

        void setNextEndEditFailureOnce(final Throwable failure) throws Exception {
            editModeClass.getField("nextEndEditFailure").set(editMode, failure);
            editModeClass.getField("clearEndEditFailureAfterThrow").setBoolean(editMode, true);
        }

        void setFailUndoPosOnCall(final int callNumber, final RuntimeException failure) throws Exception {
            final Object undoManager = editModeClass.getField("undoManager").get(editMode);
            undoManagerClass.getField("getPosCalls").setInt(undoManager, 0);
            undoManagerClass.getField("failGetPosOnCall").setInt(undoManager, callNumber);
            undoManagerClass.getField("failGetPosError").set(undoManager, failure);
        }

        void clearUndoPosFailure() throws Exception {
            final Object undoManager = editModeClass.getField("undoManager").get(editMode);
            undoManagerClass.getField("failGetPosOnCall").setInt(undoManager, 0);
            undoManagerClass.getField("failGetPosError").set(undoManager, null);
        }
    }
}
