package dev.turboism.plugin.modeltemplateworkbench.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.modeltemplateworkbench.ui.TemplateFormDialogs.StaleApplyDecision;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ApplyRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ApplyResult;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ArtMeshMapping;
import dev.turboism.sdk.cubism.template.ModelTemplateService.CreateRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ImportRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.PreviewRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.Scope;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateCatalog;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateEntry;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplatePreview;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies table-as-source-of-truth defaults, active cell edit commit, stale-apply gating, and
 * manual-edit discard confirmation in {@link MappingPreviewPanel} and
 * {@link ModelTemplateWorkbenchDialog}.
 */
final class ModelTemplateWorkbenchDialogGuardrailsTest {

    @Test
    void mappingPreviewPanelDefaultsToReplaceAutoForcesOnClearRebindAndCommitsActiveCellEdit() throws Exception {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                final MappingPreviewPanel panel = new MappingPreviewPanel(k -> k, () -> {});
                final TemplatePreview preview = new TemplatePreview(
                        true,
                        "local-1",
                        List.of("TplEyeL", "TplMouth"),
                        List.of("TargetEyeL", "TargetMouth", "TargetHair"),
                        List.of(new ArtMeshMapping("TplEyeL", "TargetEyeL")),
                        List.of("DeformerHead"),
                        List.of("ParamAngleX"));

                panel.setPreview(preview);

                // Table-as-truth default and terminateEditOnFocusLost must be active.
                assertTrue(panel.isReplaceAutoMappings());
                assertFalse(panel.isReplaceAutoForced());
                final JTable table = panel.mappingTableForTest();
                assertEquals(Boolean.TRUE, table.getClientProperty("terminateEditOnFocusLost"));

                // Before clearing/rebinding auto-mappings, user can toggle replaceAuto off.
                panel.setReplaceAutoMappings(false);
                assertFalse(panel.isReplaceAutoMappings());

                // Clearing an auto-mapping forces replaceAuto back on and locks it.
                panel.reassignMapping("TplEyeL", null);
                assertTrue(panel.isReplaceAutoForced());
                assertTrue(panel.isReplaceAutoMappings());
                panel.setReplaceAutoMappings(false);
                assertTrue(panel.isReplaceAutoMappings());

                // Active cell edit on TplMouth (row 1, col 1) is committed by commitActiveEdit().
                assertTrue(table.editCellAt(1, 1));
                final DefaultCellEditor editor = (DefaultCellEditor) table.getCellEditor();
                assertNotNull(editor);
                final JComboBox<?> combo = (JComboBox<?>) editor.getComponent();
                selectWithoutCommitting(combo, "TargetMouth");
                assertTrue(table.isEditing());

                panel.commitActiveEdit();
                assertFalse(table.isEditing());
                assertEquals(
                        List.of(new ArtMeshMapping("TplMouth", "TargetMouth")),
                        panel.mappingState().orElseThrow().buildExplicitMappings());

                // Resetting to native auto-matches clears forced replaceAuto lock.
                panel.resetToAutoMappings();
                assertFalse(panel.isReplaceAutoForced());
                assertFalse(panel.hasManualEdits());

                // In headless environments, confirmation dialogs fail closed without blocking.
                if (GraphicsEnvironment.isHeadless()) {
                    assertEquals(StaleApplyDecision.CANCEL, TemplateFormDialogs.confirmStaleApply(null, k -> k));
                    assertFalse(TemplateFormDialogs.confirmDiscardManualEdits(null, k -> k));
                }
            } catch (final Throwable t) {
                failure.set(t);
            }
        });
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
    }

    @Test
    void triggerApplyCommitsActiveCellEditUsesTableAsTruthAndGuardsStaleSnapshots() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires Xvfb or desktop display");

        final RecordingTemplateService templateService = new RecordingTemplateService();
        final AtomicReference<ModelTemplateWorkbenchDialog> dialogRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final Optional<ModelTemplateWorkbenchDialog> created = ModelTemplateWorkbenchDialog.create(
                    k -> k,
                    () -> templateService,
                    UserFileAccessService::unavailable,
                    EditorCommandService::unavailable,
                    new FakeDirectUiScheduler(),
                    () -> true,
                    null,
                    null);
            dialogRef.set(created.orElseThrow());
        });

        final ModelTemplateWorkbenchDialog dialog = dialogRef.get();
        assertNotNull(dialog);
        try {
            awaitWorkbenchIdle(dialog);
            final AtomicInteger previewsBeforeRef = new AtomicInteger();
            SwingUtilities.invokeAndWait(() -> {
                // Default replaceAuto is enabled.
                assertTrue(dialog.mappingPreviewPanel().isReplaceAutoMappings());

                // Clear auto-mapping on TplEyeL, then leave TplMouth cell editor active without blur.
                dialog.mappingPreviewPanel().reassignMapping("TplEyeL", null);
                final JTable table = dialog.mappingPreviewPanel().mappingTableForTest();
                assertTrue(table.editCellAt(1, 1));
                final DefaultCellEditor editor = (DefaultCellEditor) table.getCellEditor();
                final JComboBox<?> combo = (JComboBox<?>) editor.getComponent();
                selectWithoutCommitting(combo, "TargetMouth");
                assertTrue(table.isEditing());

                // triggerApply() must commit the active edit and send replaceAutoMappings = true.
                final Optional<ApplyResult> applied = dialog.triggerApply();
                assertTrue(applied.isPresent());
                assertFalse(table.isEditing());
                assertEquals(1, templateService.applyCount.get());
                assertNotNull(templateService.lastApplyRequest);
                assertTrue(templateService.lastApplyRequest.replaceAutoMappings());
                assertEquals(
                        List.of(new ArtMeshMapping("TplMouth", "TargetMouth")),
                        templateService.lastApplyRequest.artMeshMappings());

                // Stale preview: CANCEL blocks apply.
                dialog.markPreviewStale();
                assertTrue(dialog.mappingPreviewPanel().isStale());
                final AtomicInteger stalePrompts = new AtomicInteger();
                dialog.setStaleApplyPromptForTest(() -> {
                    stalePrompts.incrementAndGet();
                    return StaleApplyDecision.CANCEL;
                });
                assertTrue(dialog.triggerApply().isEmpty());
                assertEquals(1, stalePrompts.get());
                assertEquals(1, templateService.applyCount.get());
                assertTrue(dialog.mappingPreviewPanel().isStale());

                // Stale preview: REPREVIEW refreshes preview without applying.
                previewsBeforeRef.set(templateService.previewCount.get());
                dialog.setStaleApplyPromptForTest(() -> StaleApplyDecision.REPREVIEW);
                assertTrue(dialog.triggerApply().isEmpty());
                assertEquals(1, templateService.applyCount.get());
            });

            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(previewsBeforeRef.get() + 1, templateService.previewCount.get());
                assertFalse(dialog.mappingPreviewPanel().isStale());

                // Stale preview: APPLY_ANYWAY proceeds with apply.
                dialog.markPreviewStale();
                dialog.setStaleApplyPromptForTest(() -> StaleApplyDecision.APPLY_ANYWAY);
                assertTrue(dialog.triggerApply().isPresent());
                assertEquals(2, templateService.applyCount.get());
            });
        } finally {
            SwingUtilities.invokeAndWait(dialog::dispose);
        }
    }

    @Test
    void manualEditsArePreservedOnCatalogRefreshAndGuardedOnManualRefreshAndTemplateSwitch() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires Xvfb or desktop display");

        final RecordingTemplateService templateService = new RecordingTemplateService();
        final AtomicReference<ModelTemplateWorkbenchDialog> dialogRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final Optional<ModelTemplateWorkbenchDialog> created = ModelTemplateWorkbenchDialog.create(
                    k -> k,
                    () -> templateService,
                    UserFileAccessService::unavailable,
                    EditorCommandService::unavailable,
                    new FakeDirectUiScheduler(),
                    () -> true,
                    null,
                    null);
            dialogRef.set(created.orElseThrow());
        });

        final ModelTemplateWorkbenchDialog dialog = dialogRef.get();
        assertNotNull(dialog);
        try {
            awaitWorkbenchIdle(dialog);
            final AtomicInteger previewsBeforeRefreshRef = new AtomicInteger();
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(
                        "local-1",
                        dialog.catalogPanel().selectedTemplate().orElseThrow().id());

                // Make unapplied manual edit.
                dialog.mappingPreviewPanel().reassignMapping("TplMouth", "TargetHair");
                assertTrue(dialog.mappingPreviewPanel().hasUnappliedManualEdits());

                // Same-template refreshCatalog() preserves edits and marks stale instead of wiping.
                templateService.entries.add(
                        new TemplateEntry("local-2", "Added Template", Scope.LOCAL, "Ext", "New", false, 0));
                previewsBeforeRefreshRef.set(templateService.previewCount.get());
                dialog.refreshCatalog();
            });

            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(previewsBeforeRefreshRef.get(), templateService.previewCount.get());
                assertTrue(dialog.mappingPreviewPanel().isStale());
                assertEquals(
                        List.of(
                                new ArtMeshMapping("TplEyeL", "TargetEyeL"),
                                new ArtMeshMapping("TplMouth", "TargetHair")),
                        dialog.mappingPreviewPanel()
                                .mappingState()
                                .orElseThrow()
                                .buildExplicitMappings());

                // Manual Refresh Preview prompts; canceling keeps manual edits.
                final AtomicInteger discardPrompts = new AtomicInteger();
                dialog.setDiscardManualEditsPromptForTest(() -> {
                    discardPrompts.incrementAndGet();
                    return false;
                });
                dialog.triggerManualRefreshPreviewForTest();
                assertEquals(1, discardPrompts.get());
                assertEquals(previewsBeforeRefreshRef.get(), templateService.previewCount.get());
                assertTrue(dialog.mappingPreviewPanel().hasUnappliedManualEdits());

                // Switching template prompts; canceling restores previous selection and preserves edits.
                dialog.catalogPanel().selectTemplateById("official-1");
                assertEquals(2, discardPrompts.get());
                assertEquals(
                        "local-1",
                        dialog.catalogPanel().selectedTemplate().orElseThrow().id());
                assertTrue(dialog.mappingPreviewPanel().hasUnappliedManualEdits());

                // Confirming discard allows switching template and loads fresh preview.
                dialog.setDiscardManualEditsPromptForTest(() -> true);
                dialog.catalogPanel().selectTemplateById("official-1");
            });

            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(
                        "official-1",
                        dialog.catalogPanel().selectedTemplate().orElseThrow().id());
                assertFalse(dialog.mappingPreviewPanel().hasUnappliedManualEdits());
                assertFalse(dialog.mappingPreviewPanel().isStale());
            });
        } finally {
            SwingUtilities.invokeAndWait(dialog::dispose);
        }
    }

    private static void awaitWorkbenchIdle(final ModelTemplateWorkbenchDialog dialog) throws Exception {
        for (int pass = 0; pass < 12; pass++) {
            dialog.drainWorkerForTest().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {});
            if (!dialog.hasPendingAsyncWorkForTest()) {
                dialog.drainWorkerForTest().get(5, TimeUnit.SECONDS);
                SwingUtilities.invokeAndWait(() -> {});
                if (!dialog.hasPendingAsyncWorkForTest()) {
                    return;
                }
            }
        }
    }

    private static void selectWithoutCommitting(final JComboBox<?> combo, final Object item) {
        final ActionListener[] listeners = combo.getActionListeners();
        for (final ActionListener listener : listeners) {
            combo.removeActionListener(listener);
        }
        try {
            combo.setSelectedItem(item);
        } finally {
            for (final ActionListener listener : listeners) {
                combo.addActionListener(listener);
            }
        }
    }

    private static final class RecordingTemplateService implements ModelTemplateService {
        private final List<TemplateEntry> entries = new ArrayList<>();
        private final AtomicInteger previewCount = new AtomicInteger();
        private final AtomicInteger applyCount = new AtomicInteger();
        private ApplyRequest lastApplyRequest;

        private RecordingTemplateService() {
            entries.add(new TemplateEntry(
                    "local-1", "Local Base Rig", Scope.LOCAL, "Artist", "Base body template", true, 1));
            entries.add(new TemplateEntry(
                    "official-1", "Official Head Template", Scope.OFFICIAL, "Live2D", "Official rig", true, 0));
        }

        @Override
        public TemplateCatalog list() {
            return new TemplateCatalog(true, List.copyOf(entries));
        }

        @Override
        public TemplateEntry create(final CreateRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TemplateEntry importTemplate(final ImportRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean delete(final String templateId) {
            return false;
        }

        @Override
        public TemplatePreview preview(final PreviewRequest request) {
            previewCount.incrementAndGet();
            return new TemplatePreview(
                    true,
                    request.templateId(),
                    List.of("TplEyeL", "TplMouth"),
                    List.of("TargetEyeL", "TargetMouth", "TargetHair"),
                    List.of(new ArtMeshMapping("TplEyeL", "TargetEyeL")),
                    List.of("DeformerHead"),
                    List.of("ParamAngleX"));
        }

        @Override
        public ApplyResult apply(final ApplyRequest request) {
            applyCount.incrementAndGet();
            this.lastApplyRequest = request;
            return new ApplyResult(
                    request.templateId(),
                    request.idMergeMode(),
                    request.artMeshMappings(),
                    List.of("DeformerHead"),
                    List.of("ParamAngleX"),
                    10,
                    20);
        }
    }
}
