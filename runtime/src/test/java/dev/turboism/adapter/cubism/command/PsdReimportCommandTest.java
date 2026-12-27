package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorPsdReimportOptions;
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
            assertEquals(1, host.lastGroupUndoCount(), "failed import must explicitly invoke groupUndo.undo()");
            assertEquals(
                    List.of("groupUndo.undo", "endEdit(true)"),
                    host.eventLog(),
                    "groupUndo.undo() must execute before endEdit(true)");
            assertTrue(host.lastEndEditCancelled(), "failed import must abort GroupUndo");
            assertFalse(host.isEditing(), "edit mode must be closed after rollback");
            assertEquals(0, host.layeredImageCount(), "partial model mutation must be reverted by groupUndo.undo()");
            assertEquals(0, host.undoPosition(), "failed import must not push an entry onto the Undo stack");
            assertFalse(host.documentDirty(), "failed import must not mark document dirty");
        }
    }

    @Test
    void addAsNewLayeredImageCanvasTxCommitsAndRollsBackWithRealMaskSemantics() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-canvas-tx"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("canvas-tx.psd");
            Files.writeString(psd, "8BPS-canvas-tx-data");

            final VerifiedTypedEditorCommandOperations ops = host.operationsCanvasTx("5.3.05");

            // Failure path: must undo groupUndo before CANVAS_END_EDIT_DEFAULT(..., true, null, 2, null)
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
            assertEquals(1, host.lastGroupUndoCount());
            assertEquals(
                    List.of("groupUndo.undo", "endEdit(true)"),
                    host.eventLog(),
                    "canvas tx must invoke groupUndo.undo() before endEdit(true)");
            assertEquals(
                    2,
                    host.lastEndEditDefaultMask(),
                    "CANVAS_END_EDIT_DEFAULT must pass mask 2 so IEditMode$b.a preserves isCancel=true");
            assertTrue(host.lastEndEditCancelled(), "IEditMode$b.a with mask 2 must keep isCancel=true");
            assertFalse(host.isEditing(), "edit mode must be closed after rollback");
            assertEquals(0, host.layeredImageCount(), "partial model mutation must be reverted by groupUndo.undo()");
            assertEquals(0, host.undoPosition(), "failed import must not pollute the native Undo stack");
            assertFalse(host.documentDirty(), "failed import must not mark document dirty");

            // Success path: must commit with mask 2 and isCancel=false
            host.setFailNextImport(false);
            host.clearEventLog();
            final EditorCommandResult successResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));

            assertEquals(EditorCommandResult.Status.EXECUTED, successResult.status());
            assertEquals(2, host.beginEditCount());
            assertEquals(2, host.endEditCount());
            assertEquals(2, host.lastEndEditDefaultMask(), "success path must also pass mask 2");
            assertFalse(host.lastEndEditCancelled(), "success path must commit with isCancel=false");
            assertEquals(List.of("endEdit(false)"), host.eventLog());
            assertFalse(host.isEditing());
            assertEquals(1, host.layeredImageCount());
            assertEquals(1, host.undoPosition(), "committed import must record a single Undo entry");
            assertTrue(host.documentDirty());
        }
    }

    @Test
    void addAsNewLayeredImageReturnsUnavailableWhenGroupUndoAliasMissingOnEitherBranch() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-missing-undo"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("missing-undo.psd");
            Files.writeString(psd, "8BPS-missing-undo");

            final VerifiedTypedEditorCommandOperations missingEditorModelUndo =
                    host.operationsWithoutEditorModelGroupUndo("5.3.05");
            final EditorCommandResult editorModelResult = missingEditorModelUndo.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
            assertEquals(EditorCommandResult.Status.UNAVAILABLE, editorModelResult.status());
            assertEquals(0, host.beginEditCount());
            assertEquals(0, host.importCallCount());

            final VerifiedTypedEditorCommandOperations missingCanvasUndo =
                    host.operationsWithoutCanvasGroupUndo("5.3.05");
            final EditorCommandResult canvasResult = missingCanvasUndo.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.REIMPORT_PSD,
                    psd,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage())));
            assertEquals(EditorCommandResult.Status.UNAVAILABLE, canvasResult.status());
            assertEquals(0, host.beginEditCount());
            assertEquals(0, host.importCallCount());
        }
    }

    @Test
    void addAsNewLayeredImageRollbackConvergesCleanupFailuresAndPrioritizesFatalErrors() throws Exception {
        final SyntheticCubismHost host = compileSyntheticHost(tempDir.resolve("host-classes-cleanup-fail"));
        try (URLClassLoader ignored = host.loader) {
            final Path psd = tempDir.resolve("cleanup-fail.psd");
            Files.writeString(psd, "8BPS-cleanup-fail");

            final VerifiedTypedEditorCommandOperations ops = host.operationsCanvasTx("5.3.05");

            // Case 1: non-fatal RuntimeException in groupUndo.undo() must still attempt endEdit(true) and not swallow
            host.setFailNextImport(true);
            host.setNextUndoFailure(new IllegalStateException("simulated groupUndo failure"));
            final VerifiedTypedEditorCommandOperations.RollbackFailed rollbackFailed = assertThrows(
                    VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertNotNull(rollbackFailed.getCause());
            assertEquals(
                    List.of("groupUndo.undo", "endEdit(true)"),
                    host.eventLog(),
                    "endEdit(true) must still run after a non-fatal groupUndo.undo() failure");
            assertFalse(host.isEditing(), "edit mode must still be closed");
            assertEquals(0, host.undoPosition());

            // Case 2: fatal VirtualMachineError in groupUndo.undo() must propagate prioritized via FatalErrors
            host.clearEventLog();
            host.setNextUndoFailure(new OutOfMemoryError("simulated fatal undo error"));
            final OutOfMemoryError fatalError = assertThrows(
                    OutOfMemoryError.class,
                    () -> ops.execute(new ResolvedEditorFileCommand(
                            EditorFileCommand.REIMPORT_PSD,
                            psd,
                            EditorOverwritePolicy.REJECT_EXISTING,
                            false,
                            Optional.of(EditorPsdReimportOptions.addAsNewLayeredImage()))));
            assertEquals("simulated fatal undo error", fatalError.getMessage());
            assertEquals(
                    List.of("groupUndo.undo", "endEdit(true)"),
                    host.eventLog(),
                    "endEdit(true) must still be attempted before rethrowing fatal Error");
            assertFalse(host.isEditing());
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
        final Path srcDir = outDir.resolve("src");
        Files.createDirectories(srcDir);
        final Map<String, String> sources = new LinkedHashMap<>();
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
                    public final File file;
                    public final String name;
                    public CLayeredImage(CPsdDocument doc, File file, String name) {
                        constructedOnEdt = SwingUtilities.isEventDispatchThread();
                        this.file = file;
                        this.name = name;
                    }
                    public int getWidth() { return 1024; }
                    public int getHeight() { return 1024; }
                }
                """);
        sources.put("com/live2d/cubism/doc/model/CModelSource.java", """
                package com.live2d.cubism.doc.model;
                public class CModelSource {
                    public final String name;
                    public int layeredImageCount;
                    public CModelSource(String name) { this.name = name; }
                }
                """);
        sources.put("com/live2d/undo/GroupUndo.java", """
                package com.live2d.undo;
                import java.util.ArrayList;
                import java.util.List;
                import javax.swing.SwingUtilities;
                public class GroupUndo {
                    public final String label;
                    public int undoCount;
                    public boolean undoOnEdt;
                    public final List<Runnable> rollbackActions = new ArrayList<>();
                    public List<String> eventLog;
                    public Throwable failOnUndo;
                    public GroupUndo() { this(""); }
                    public GroupUndo(String label) { this.label = label; }
                    public void addRollbackAction(Runnable action) { rollbackActions.add(action); }
                    public void undo() {
                        undoCount++;
                        undoOnEdt = SwingUtilities.isEventDispatchThread();
                        if (eventLog != null) {
                            eventLog.add("groupUndo.undo");
                        }
                        if (failOnUndo instanceof RuntimeException re) {
                            throw re;
                        }
                        if (failOnUndo instanceof Error err) {
                            throw err;
                        }
                        for (int i = rollbackActions.size() - 1; i >= 0; i--) {
                            rollbackActions.get(i).run();
                        }
                        rollbackActions.clear();
                    }
                }
                """);
        sources.put("com/live2d/cubism/process/psd/CEPsdImport_Import.java", """
                package com.live2d.cubism.process.psd;
                import com.live2d.cubism.doc.model.CModelSource;
                import com.live2d.cubism.doc.resources.CLayeredImage;
                import com.live2d.undo.GroupUndo;
                import java.io.File;
                import javax.swing.SwingUtilities;
                public class CEPsdImport_Import {
                    public static final CEPsdImport_Import a = new CEPsdImport_Import();
                    public static int callCount;
                    public static Object lastModelSource;
                    public static Object lastGroupUndo;
                    public static boolean failNext;
                    public static boolean importOnEdt;
                    public void a(CModelSource src, File f, CLayeredImage img, GroupUndo undo) {
                        callCount++;
                        importOnEdt = SwingUtilities.isEventDispatchThread();
                        lastModelSource = src;
                        lastGroupUndo = undo;
                        // Simulate native partial mutation admitted into GroupUndo before a mid-import failure.
                        src.layeredImageCount++;
                        undo.addRollbackAction(() -> src.layeredImageCount--);
                        if (failNext) {
                            throw new RuntimeException("simulated psd import failure");
                        }
                    }
                }
                """);
        sources.put("com/live2d/cubism/appCtrl/SyntheticHostApp.java", """
                package com.live2d.cubism.appCtrl;
                import com.live2d.cubism.doc.model.CModelSource;
                import com.live2d.undo.GroupUndo;
                import java.io.File;
                import java.util.ArrayList;
                import java.util.List;
                import javax.swing.SwingUtilities;
                public class SyntheticHostApp {
                    public static SyntheticHostApp INSTANCE;
                    public volatile SyntheticViewContext viewContext;
                    public final SyntheticUpdateManager updateManager = new SyntheticUpdateManager();
                    public int openModelDocumentCount;
                    public SyntheticHostApp(SyntheticViewContext vc) { this.viewContext = vc; }
                    public static SyntheticHostApp instance() { return INSTANCE; }
                    public SyntheticViewContext currentViewContext() { return viewContext; }
                    public SyntheticUpdateManager getUpdateManager() { return updateManager; }
                    public void openModelDocument(String n, CModelSource s, File f, boolean b, Object p) {
                        openModelDocumentCount++;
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
                        public SyntheticDocument(CModelSource s) { this.modelSource = s; }
                        public CModelSource modelSource() { return modelSource; }
                        public SyntheticEditMode editMode() { return editMode; }
                        public void markDirty() {
                            dirty = true;
                            markDirtyOnEdt = SwingUtilities.isEventDispatchThread();
                        }
                    }
                    public static class SyntheticUndoManager {
                        public int position;
                        public int currentPosition() { return position; }
                    }
                    public static class SyntheticEditMode {
                        public volatile boolean editing;
                        public int beginCount;
                        public int endCount;
                        public boolean lastEndCancelled;
                        public int lastEndEditDefaultMask = -1;
                        public GroupUndo lastGroupUndo;
                        public boolean beginEditOnEdt;
                        public boolean endEditOnEdt;
                        public final SyntheticUndoManager undoManager = new SyntheticUndoManager();
                        public final List<String> eventLog = new ArrayList<>();
                        public Throwable nextUndoFailure;
                        public boolean isEditing() { return editing; }
                        public SyntheticUndoManager undoManager() { return undoManager; }
                        public GroupUndo beginEdit(String label) {
                            beginCount++;
                            beginEditOnEdt = SwingUtilities.isEventDispatchThread();
                            editing = true;
                            lastGroupUndo = new GroupUndo(label);
                            lastGroupUndo.eventLog = eventLog;
                            lastGroupUndo.failOnUndo = nextUndoFailure;
                            nextUndoFailure = null;
                            return lastGroupUndo;
                        }
                        // Mirrors real ACEditMode.endEdit: cancel=true closes the bracket without calling
                        // groupUndo.undo() and without pushing to undoManager; cancel=false commits to undoManager.
                        public void endEdit(boolean cancel, Object unused) {
                            endCount++;
                            endEditOnEdt = SwingUtilities.isEventDispatchThread();
                            eventLog.add("endEdit(" + cancel + ")");
                            lastEndCancelled = cancel;
                            editing = false;
                            if (!cancel) {
                                undoManager.position++;
                            }
                        }
                        // Mirrors real Kotlin IEditMode$b.a $default bridge:
                        // bit 0 (1) overwrites isCancel to false; bit 1 (2) overwrites callback to null.
                        public static boolean endEditDefault(
                                SyntheticEditMode self,
                                boolean isCancel,
                                Object callback,
                                int mask,
                                Object marker) {
                            self.lastEndEditDefaultMask = mask;
                            boolean effectiveCancel = (mask & 1) != 0 ? false : isCancel;
                            Object effectiveCallback = (mask & 2) != 0 ? null : callback;
                            self.endEdit(effectiveCancel, effectiveCallback);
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
        final Class<?> viewClass;
        final Class<?> docClass;
        final Class<?> editModeClass;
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
            this.viewClass = loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticViewContext");
            this.docClass = loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticDocument");
            this.editModeClass = loader.loadClass("com.live2d.cubism.appCtrl.SyntheticHostApp$SyntheticEditMode");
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
            return editorModelTxResolver(version, true);
        }

        private Map<String, StaticSelector> baseContextSelectors() {
            final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
            final String appInternal = appClass.getName().replace('.', '/');
            final String viewInternal = viewClass.getName().replace('.', '/');
            final String docInternal = docClass.getName().replace('.', '/');
            final String editInternal = editModeClass.getName().replace('.', '/');
            final String undoMgrInternal = undoManagerClass.getName().replace('.', '/');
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
                            "undoManager",
                            "()L" + undoMgrInternal + ";",
                            StaticSelector.ACCESS_PUBLIC));
            selectors.put(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_POS,
                    StaticSelector.method(
                            VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_POS,
                            undoMgrInternal,
                            "currentPosition",
                            "()I",
                            StaticSelector.ACCESS_PUBLIC));
            return selectors;
        }

        VerifiedMemberResolver editorModelTxResolver(final String version, final boolean includeGroupUndo) {
            final Map<String, StaticSelector> selectors = baseContextSelectors();
            final String docInternal = docClass.getName().replace('.', '/');
            final String editInternal = editModeClass.getName().replace('.', '/');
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

            return TestVerifiedResolvers.create(
                    version,
                    "editor-file-commands",
                    Set.of("test.capability"),
                    List.copyOf(selectors.values()),
                    loader);
        }

        VerifiedMemberResolver canvasTxResolver(final String version, final boolean includeGroupUndo) {
            final Map<String, StaticSelector> selectors = baseContextSelectors();
            final String docInternal = docClass.getName().replace('.', '/');
            final String editInternal = editModeClass.getName().replace('.', '/');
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
                            editInternal,
                            "endEditDefault",
                            "(L" + editInternal + ";ZLjava/lang/Object;ILjava/lang/Object;)Z",
                            StaticSelector.ACCESS_PUBLIC));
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

        VerifiedTypedEditorCommandOperations operations(final String version) {
            final VerifiedMemberResolver resolver = resolver(version);
            return new VerifiedTypedEditorCommandOperations(
                    resolver, resolver, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
        }

        VerifiedTypedEditorCommandOperations operationsCanvasTx(final String version) {
            final VerifiedMemberResolver resolver = canvasTxResolver(version, true);
            return new VerifiedTypedEditorCommandOperations(
                    resolver, null, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
        }

        VerifiedTypedEditorCommandOperations operationsWithoutEditorModelGroupUndo(final String version) {
            final VerifiedMemberResolver resolver = editorModelTxResolver(version, false);
            return new VerifiedTypedEditorCommandOperations(
                    resolver, resolver, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
        }

        VerifiedTypedEditorCommandOperations operationsWithoutCanvasGroupUndo(final String version) {
            final VerifiedMemberResolver resolver = canvasTxResolver(version, false);
            return new VerifiedTypedEditorCommandOperations(
                    resolver, null, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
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

        void setEditing(final boolean editing) throws Exception {
            editModeClass.getField("editing").setBoolean(editMode, editing);
        }

        boolean isEditing() throws Exception {
            return editModeClass.getField("editing").getBoolean(editMode);
        }

        int beginEditCount() throws Exception {
            return editModeClass.getField("beginCount").getInt(editMode);
        }

        int endEditCount() throws Exception {
            return editModeClass.getField("endCount").getInt(editMode);
        }

        boolean lastEndEditCancelled() throws Exception {
            return editModeClass.getField("lastEndCancelled").getBoolean(editMode);
        }

        int lastEndEditDefaultMask() throws Exception {
            return editModeClass.getField("lastEndEditDefaultMask").getInt(editMode);
        }

        Object lastGroupUndo() throws Exception {
            return editModeClass.getField("lastGroupUndo").get(editMode);
        }

        int lastGroupUndoCount() throws Exception {
            final Object groupUndo = lastGroupUndo();
            return groupUndo == null ? 0 : groupUndoClass.getField("undoCount").getInt(groupUndo);
        }

        int layeredImageCount() throws Exception {
            return modelSourceClass.getField("layeredImageCount").getInt(modelSource);
        }

        int undoPosition() throws Exception {
            final Object undoManager = editModeClass.getField("undoManager").get(editMode);
            return undoManagerClass.getField("position").getInt(undoManager);
        }

        @SuppressWarnings("unchecked")
        List<String> eventLog() throws Exception {
            return List.copyOf((List<String>) editModeClass.getField("eventLog").get(editMode));
        }

        @SuppressWarnings("unchecked")
        void clearEventLog() throws Exception {
            ((List<String>) editModeClass.getField("eventLog").get(editMode)).clear();
        }

        void setNextUndoFailure(final Throwable failure) throws Exception {
            editModeClass.getField("nextUndoFailure").set(editMode, failure);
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
    }
}
