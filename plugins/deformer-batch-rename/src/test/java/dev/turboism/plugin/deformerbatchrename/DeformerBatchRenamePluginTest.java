package dev.turboism.plugin.deformerbatchrename;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.deformerbatchrename.domain.RenamePlanner;
import dev.turboism.plugin.deformerbatchrename.ui.RenameApplyResult;
import dev.turboism.plugin.deformerbatchrename.ui.RenameDialog;
import dev.turboism.plugin.deformerbatchrename.ui.RenameEmptyStatePanel;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.menu.RecordingMenuRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.GraphicsEnvironment;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import javax.swing.border.CompoundBorder;
import javax.swing.border.LineBorder;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class DeformerBatchRenamePluginTest {
    private static final Map<String, String> CATALOGS = Map.of(
            "messages", "META-INF/turboism/i18n/messages.properties",
            "en", "META-INF/turboism/i18n/messages_en.properties",
            "ja", "META-INF/turboism/i18n/messages_ja.properties",
            "ko", "META-INF/turboism/i18n/messages_ko.properties",
            "zh_Hans", "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "zh_Hant", "META-INF/turboism/i18n/messages_zh_Hant.properties");

    @Test
    void registersLocalizedMenuAndDisposesContributions() throws Exception {
        var actions = new RecordingActionRegistry();
        var menus = new RecordingMenuRegistry();
        var context = FakePluginContext.builder()
                .actions(actions)
                .menus(menus)
                .localization(new PluginLocalization() {
                    @Override
                    public Locale locale() {
                        return Locale.SIMPLIFIED_CHINESE;
                    }

                    @Override
                    public String text(String key) {
                        return "变形器批量重命名";
                    }

                    @Override
                    public String format(String key, Object... args) {
                        return text(key);
                    }

                    @Override
                    public boolean contains(String key) {
                        return true;
                    }
                })
                .build();
        var plugin = new DeformerBatchRenamePlugin();
        plugin.init(context);
        plugin.enable();
        assertEquals(1, actions.actions().size());
        assertEquals(
                "变形器批量重命名", actions.require(DeformerBatchRenamePlugin.ACTION_ID).label());
        assertEquals(1, menus.contributions().size());
        assertEquals("Turboism/变形器批量重命名", menus.contributions().get(0).menuPath());
        assertEquals(
                DeformerBatchRenamePlugin.ACTION_ID,
                menus.contributions().get(0).actionId());
        plugin.disable();
        context.disposableScope().close();
        assertTrue(actions.actions().isEmpty());
        assertTrue(menus.contributions().isEmpty());
    }

    @Test
    void everyLocaleCatalogMatchesBaselineAndHasNonBlankValues() throws IOException {
        Set<String> baseline = readBaselineKeys();
        assertFalse(baseline.isEmpty());
        for (Map.Entry<String, String> entry : CATALOGS.entrySet()) {
            Properties props = readCatalog(entry.getValue());
            assertEquals(baseline, props.stringPropertyNames(), "Key mismatch in " + entry.getKey());
            for (String key : props.stringPropertyNames()) {
                String value = props.getProperty(key);
                assertNotNull(value, "Null value for " + key + " in " + entry.getKey());
                assertFalse(value.isBlank(), "Blank value for " + key + " in " + entry.getKey());
            }
        }
    }

    @Test
    void applyCommitsCrossTypeBatchAndReturnsStructuredOutcomes() throws Exception {
        final ModelId modelId = new ModelId("model-1");
        final ModelNamingIndex initialIndex = sampleIndex("Eye_L");
        final AtomicReference<ModelNamingIndex> liveIndex = new AtomicReference<>(initialIndex);
        final AtomicBoolean modelOpen = new AtomicBoolean(true);
        final AtomicBoolean failRename = new AtomicBoolean(false);
        final List<List<ObjectRename>> appliedBatches = new ArrayList<>();
        final List<StatusNotification> statuses = new ArrayList<>();

        final CubismModel model = proxy(CubismModel.class, (method, args) -> switch (method) {
            case "id" -> modelId;
            case "namingIndex" -> liveIndex.get();
            case "renameObjects" -> {
                if (failRename.get()) {
                    throw new IllegalStateException("host rejected rename");
                }
                @SuppressWarnings("unchecked")
                final List<ObjectRename> batch = (List<ObjectRename>) args[0];
                appliedBatches.add(List.copyOf(batch));
                yield null;
            }
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismModelAccess modelAccess = proxy(CubismModelAccess.class, (method, args) -> switch (method) {
            case "active" -> {
                if (!modelOpen.get()) {
                    throw new IllegalStateException("no active model");
                }
                yield model;
            }
            default -> throw new UnsupportedOperationException(method);
        });
        final AuthoringTransactionService txService = createTxService();
        final CubismFacade facade = proxy(CubismFacade.class, (method, args) -> switch (method) {
            case "model" -> modelAccess;
            case "authoringTransactions" -> txService;
            default -> throw new UnsupportedOperationException(method);
        });
        final UiHostCapabilityService uiHost = proxy(UiHostCapabilityService.class, (method, args) -> switch (method) {
            case "notifyStatus" -> {
                statuses.add((StatusNotification) args[0]);
                yield null;
            }
            default -> null;
        });

        final var context = FakePluginContext.builder()
                .cubism(facade)
                .service(UiHostCapabilityService.class, uiHost)
                .localization(englishLocalization())
                .build();
        final var plugin = new DeformerBatchRenamePlugin();
        plugin.init(context);
        plugin.enable();

        final var rows = RenamePlanner.plan(
                        initialIndex,
                        RenamePlanner.SelectionFilter.empty(),
                        new RenamePlanner.PlanRequest(
                                RenamePlanner.Mode.RULE,
                                RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                                EnumSet.allOf(RenamePlanner.TargetKind.class),
                                RenamePlanner.Scope.ALL,
                                new RenamePlanner.RuleConfig(
                                        "_L", "_R", false, true, "", "", "", "", 0, 0, RenamePlanner.CaseMode.NONE),
                                true))
                .rows();
        assertEquals(4, rows.size());

        // Happy path: commits all 4 object types in one renameObjects batch.
        final var committed = plugin.apply(modelId, initialIndex, rows);
        assertEquals(RenameApplyResult.Status.COMMITTED, committed.status());
        assertEquals(1, appliedBatches.size());
        assertEquals(4, appliedBatches.get(0).size());
        assertEquals(1, statuses.size());
        assertEquals("INFO", statuses.get(0).severity());

        // Stale snapshot path: fails closed with zero renameObjects calls and no generic status.failed toast.
        liveIndex.set(sampleIndex("Eye_L_Edited"));
        final var stale = plugin.apply(modelId, initialIndex, rows);
        assertEquals(RenameApplyResult.Status.STALE, stale.status());
        assertEquals(1, appliedBatches.size());
        assertEquals(1, statuses.size());

        // Missing model path: reports NO_MODEL without calling renameObjects.
        modelOpen.set(false);
        final var noModel = plugin.apply(modelId, initialIndex, rows);
        assertEquals(RenameApplyResult.Status.NO_MODEL, noModel.status());
        assertEquals(1, appliedBatches.size());

        // Execution failure path: reports FAILED with detail.
        modelOpen.set(true);
        liveIndex.set(initialIndex);
        failRename.set(true);
        final var failed = plugin.apply(modelId, initialIndex, rows);
        assertEquals(RenameApplyResult.Status.FAILED, failed.status());
        assertTrue(failed.detail().contains("host rejected rename"));

        plugin.disable();
    }

    @Test
    void workbenchDialogRecomputesLiveValidatesErrorsAndConfirmsSelectedRows() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog UI test requires a display");
        final ModelNamingIndex index = sampleIndex("Eye_L");
        final AtomicBoolean acceptedRef = new AtomicBoolean();
        final AtomicReference<RenamePlanner.PlanRequest> finalReqRef = new AtomicReference<>();
        final AtomicReference<List<RenamePlanner.UnifiedRow>> chosenRef = new AtomicReference<>();

        final PluginLocalization i18n = englishLocalization();
        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new RenameDialog.WorkbenchDialog(
                    i18n,
                    UiResourceService.unavailable(),
                    index,
                    RenamePlanner.SelectionFilter.empty(),
                    RenamePlanner.PlanRequest.defaultRequest(),
                    new RenameDialog.Callback() {
                        @Override
                        public RenameApplyResult onConfirm(
                                final RenamePlanner.PlanRequest finalReq, final List<RenamePlanner.UnifiedRow> chosen) {
                            acceptedRef.set(true);
                            finalReqRef.set(finalReq);
                            chosenRef.set(chosen);
                            return RenameApplyResult.committed();
                        }

                        @Override
                        public void onCancel(final RenamePlanner.PlanRequest finalReq) {}

                        @Override
                        public void onRefreshRequested() {}
                    });
            try {
                // Switch to Rule mode and replace _L -> _R across all 4 types.
                dialog.modeRuleButton().doClick();
                dialog.findField().setText("_L");
                dialog.replaceField().setText("_R");
                assertTrue(dialog.confirmButton().isEnabled());
                assertEquals(4, dialog.selectedRows().size());

                // Invalid regex disables Confirm and shows inline error.
                dialog.regexBox().setSelected(true);
                dialog.findField().setText("[invalid");
                assertFalse(dialog.confirmButton().isEnabled());
                assertFalse(dialog.errorLabel().getText().isBlank());

                // Restore valid literal replacement and confirm.
                dialog.regexBox().setSelected(false);
                dialog.findField().setText("_L");
                assertTrue(dialog.confirmButton().isEnabled());
                dialog.confirmButton().doClick();
                assertTrue(dialog.isClosed());
            } finally {
                dialog.disposeFromLifecycle();
            }
        });

        assertTrue(acceptedRef.get());
        assertEquals(RenamePlanner.Mode.RULE, finalReqRef.get().mode());
        assertEquals("_L", finalReqRef.get().rule().find());
        assertEquals("_R", finalReqRef.get().rule().replace());
        assertEquals(4, chosenRef.get().size());
    }

    @Test
    void commitFailureKeepsDialogAliveAndPreservesRulesAndManualUnchecks() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog UI test requires a display");
        final ModelNamingIndex index = sampleIndex("Eye_L");
        final AtomicReference<RenameApplyResult> nextResult = new AtomicReference<>(RenameApplyResult.stale());
        final PluginLocalization i18n = englishLocalization();

        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new RenameDialog.WorkbenchDialog(
                    i18n,
                    UiResourceService.unavailable(),
                    index,
                    RenamePlanner.SelectionFilter.empty(),
                    RenamePlanner.PlanRequest.defaultRequest(),
                    new RenameDialog.Callback() {
                        @Override
                        public RenameApplyResult onConfirm(
                                final RenamePlanner.PlanRequest finalReq, final List<RenamePlanner.UnifiedRow> chosen) {
                            return nextResult.get();
                        }

                        @Override
                        public void onCancel(final RenamePlanner.PlanRequest finalReq) {}

                        @Override
                        public void onRefreshRequested() {}
                    });
            try {
                dialog.modeRuleButton().doClick();
                dialog.findField().setText("_L");
                dialog.replaceField().setText("_R");
                // Manually uncheck the first row.
                dialog.previewTable().setValueAt(Boolean.FALSE, 0, 3);
                assertEquals(1, dialog.manuallyUncheckedKeys().size());
                assertEquals(3, dialog.selectedRows().size());

                // STALE commit keeps dialog open, shows banner, preserves rule and manual uncheck.
                dialog.confirmButton().doClick();
                assertFalse(dialog.isClosed());
                assertTrue(dialog.staleBanner().isVisible());
                assertEquals(
                        i18n.text("banner.staleOnCommit"),
                        dialog.staleBanner().messageLabel().getText());
                assertEquals("_L", dialog.findField().getText());
                assertEquals("_R", dialog.replaceField().getText());
                assertEquals(1, dialog.manuallyUncheckedKeys().size());

                // FAILED commit keeps dialog open and displays readable error in footer.
                nextResult.set(RenameApplyResult.failed("tx.rollback"));
                dialog.confirmButton().doClick();
                assertFalse(dialog.isClosed());
                assertTrue(dialog.errorLabel().getText().contains("tx.rollback"));
                assertEquals(1, dialog.manuallyUncheckedKeys().size());

                // NO_MODEL commit keeps dialog open and shows no-model banner.
                nextResult.set(RenameApplyResult.noModel());
                dialog.confirmButton().doClick();
                assertFalse(dialog.isClosed());
                assertEquals(
                        i18n.text("banner.noModel"),
                        dialog.staleBanner().messageLabel().getText());

                // COMMITTED closes dialog.
                nextResult.set(RenameApplyResult.committed());
                dialog.confirmButton().doClick();
                assertTrue(dialog.isClosed());
            } finally {
                dialog.disposeFromLifecycle();
            }
        });
    }

    @Test
    void eventBusMarksStaleInPlaceRefreshPreservesUnchecksAndCleansUpSubscriptions() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog UI test requires a display");
        final ModelId modelId = new ModelId("model-1");
        final ModelNamingIndex initialIndex = sampleIndex("Eye_L");
        final AtomicReference<ModelNamingIndex> liveIndex = new AtomicReference<>(initialIndex);
        final List<List<ObjectRename>> appliedBatches = new ArrayList<>();
        final RecordingEventBus eventBus = new RecordingEventBus();

        final CubismModel model = proxy(CubismModel.class, (method, args) -> switch (method) {
            case "id" -> modelId;
            case "namingIndex" -> liveIndex.get();
            case "renameObjects" -> {
                @SuppressWarnings("unchecked")
                final List<ObjectRename> batch = (List<ObjectRename>) args[0];
                appliedBatches.add(List.copyOf(batch));
                // Simulate an event emitted synchronously during our own commit: must be ignored.
                eventBus.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.TRANSACTION, true, 1, 1));
                yield null;
            }
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismModelAccess modelAccess = proxy(CubismModelAccess.class, (method, args) -> switch (method) {
            case "active" -> model;
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismFacade facade = proxy(CubismFacade.class, (method, args) -> switch (method) {
            case "model" -> modelAccess;
            case "authoringTransactions" -> createTxService();
            default -> throw new UnsupportedOperationException(method);
        });
        final UiHostCapabilityService uiHost = proxy(UiHostCapabilityService.class, (method, args) -> null);

        final var context = FakePluginContext.builder()
                .cubism(facade)
                .eventBus(eventBus)
                .uiScheduler(swingUiScheduler())
                .service(UiHostCapabilityService.class, uiHost)
                .localization(englishLocalization())
                .build();
        final var plugin = new DeformerBatchRenamePlugin();
        plugin.init(context);
        plugin.enable();

        try {
            SwingUtilities.invokeAndWait(plugin::openForTest);
            waitFor(() -> plugin.activeDialog() != null, 5000);
            final RenameDialog.WorkbenchDialog dialog = plugin.activeDialog();
            assertEquals(5, plugin.activeSubscriptionCount());

            SwingUtilities.invokeAndWait(() -> {
                dialog.modeRuleButton().doClick();
                dialog.findField().setText("_L");
                dialog.replaceField().setText("_R");
                // Uncheck Part (survives) and Parameter (will be removed in refreshed snapshot).
                for (int r = 0; r < dialog.previewTable().getRowCount(); r++) {
                    final String orig = (String) dialog.previewTable().getValueAt(r, 1);
                    if (orig.startsWith("Part_") || orig.startsWith("Param_")) {
                        dialog.previewTable().setValueAt(Boolean.FALSE, r, 3);
                    }
                }
                assertEquals(2, dialog.manuallyUncheckedKeys().size());
                assertFalse(dialog.staleBanner().isVisible());
            });

            // SAVE and failed events must NOT mark the dialog stale.
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SAVE, true, Optional.of("doc-1"), Optional.empty()));
            eventBus.publish(new ModelObjectLifecycleEvent.After(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    ModelObjectKind.WARP_DEFORMER,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    false,
                    Optional.empty()));
            flushEdt();
            SwingUtilities.invokeAndWait(() -> assertFalse(dialog.staleBanner().isVisible()));

            // External model mutation marks the dialog stale without overwriting table rows.
            final ModelNamingIndex refreshedIndex = new ModelNamingIndex(
                    List.of(), // ParamEyeL removed -> its unchecked key should be pruned on refresh
                    List.of(new ModelNamingIndex.PartEntry(new PartId("PartEyeL"), "Part_Updated_L")),
                    List.of(new ModelNamingIndex.DeformerEntry(
                            new DeformerId("DefEyeL"), "Def_Eye_L", false, Optional.empty(), List.of())),
                    List.of(new ModelNamingIndex.ArtMeshEntry(
                            new ArtMeshId("MeshEyeL"),
                            "Mesh_Eye_L",
                            Optional.of(new DeformerId("DefEyeL")),
                            Optional.of(new PartId("PartEyeL")))));
            liveIndex.set(refreshedIndex);
            eventBus.publish(new ModelObjectLifecycleEvent.After(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    ModelObjectKind.PART,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    true,
                    Optional.empty()));
            waitFor(() -> readOnEdt(() -> dialog.staleBanner().isVisible()), 3000);

            // Table must still show the old 4 rows until user explicitly clicks Refresh.
            assertEquals(4, readOnEdt(() -> dialog.previewTable().getRowCount()));

            // Click Refresh -> loads refreshedIndex in background, hides banner, preserves surviving uncheck.
            SwingUtilities.invokeAndWait(
                    () -> dialog.staleBanner().refreshButton().doClick());
            waitFor(
                    () -> readOnEdt(() -> !dialog.staleBanner().isVisible()
                            && dialog.previewTable().getRowCount() == 3),
                    5000);

            SwingUtilities.invokeAndWait(() -> {
                assertEquals("_L", dialog.findField().getText());
                assertEquals("_R", dialog.replaceField().getText());
                assertEquals(Set.of("PART:PartEyeL"), dialog.manuallyUncheckedKeys());
                // 3 rows match _L -> _R, minus 1 unchecked Part = 2 selected rows.
                assertEquals(2, dialog.selectedRows().size());
                // Confirm succeeds against refreshed snapshot and closes dialog.
                dialog.confirmButton().doClick();
                assertTrue(dialog.isClosed());
            });

            assertEquals(1, appliedBatches.size());
            assertEquals(2, appliedBatches.get(0).size());
            assertEquals(0, plugin.activeSubscriptionCount());
            assertNull(plugin.activeDialog());
        } finally {
            plugin.disable();
        }
    }

    @Test
    void partNameParameterHistoryAndDocumentSwitchEventsMarkStaleAndDisableUnsubscribes() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog UI test requires a display");
        final ModelId modelId = new ModelId("model-1");
        final ModelNamingIndex initialIndex = sampleIndex("Eye_L");
        final RecordingEventBus eventBus = new RecordingEventBus();

        final CubismModel model = proxy(CubismModel.class, (method, args) -> switch (method) {
            case "id" -> modelId;
            case "namingIndex" -> initialIndex;
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismModelAccess modelAccess = proxy(CubismModelAccess.class, (method, args) -> switch (method) {
            case "active" -> model;
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismFacade facade = proxy(CubismFacade.class, (method, args) -> switch (method) {
            case "model" -> modelAccess;
            case "authoringTransactions" -> createTxService();
            default -> throw new UnsupportedOperationException(method);
        });
        final var context = FakePluginContext.builder()
                .cubism(facade)
                .eventBus(eventBus)
                .uiScheduler(swingUiScheduler())
                .service(UiHostCapabilityService.class, proxy(UiHostCapabilityService.class, (m, a) -> null))
                .localization(englishLocalization())
                .build();
        final var plugin = new DeformerBatchRenamePlugin();
        plugin.init(context);
        plugin.enable();

        try {
            SwingUtilities.invokeAndWait(plugin::openForTest);
            waitFor(() -> plugin.activeDialog() != null, 5000);
            final RenameDialog.WorkbenchDialog dialog = plugin.activeDialog();
            assertEquals(5, plugin.activeSubscriptionCount());

            // 1. PartNameEvent.After
            final Part part = proxy(Part.class, (method, args) -> switch (method) {
                case "id" -> new PartId("PartEyeL");
                case "name" -> "Part_Eye_L";
                default -> throw new UnsupportedOperationException(method);
            });
            eventBus.publish(new PartNameEvent.After(part, "Part_New"));
            waitFor(() -> readOnEdt(() -> dialog.staleBanner().isVisible()), 3000);

            // Reset banner and test ParameterStructureLifecycleEvent.After
            SwingUtilities.invokeAndWait(() -> dialog.staleBanner().hideBanner());
            eventBus.publish(new ParameterStructureLifecycleEvent.After(
                    ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                    "model-1",
                    List.of(new ParameterId("ParamNew")),
                    Optional.empty(),
                    Optional.empty(),
                    true));
            waitFor(() -> readOnEdt(() -> dialog.staleBanner().isVisible()), 3000);

            // Reset banner and test HistoryLifecycleEvent.After
            SwingUtilities.invokeAndWait(() -> dialog.staleBanner().hideBanner());
            eventBus.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 2, 1));
            waitFor(() -> readOnEdt(() -> dialog.staleBanner().isVisible()), 3000);

            // Reset banner and test ProjectDocumentLifecycleEvent.After(SWITCH_ACTIVE)
            SwingUtilities.invokeAndWait(() -> dialog.staleBanner().hideBanner());
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.of("doc-2"),
                    Optional.empty()));
            waitFor(() -> readOnEdt(() -> dialog.staleBanner().isVisible()), 3000);
        } finally {
            plugin.disable();
        }
        assertEquals(0, plugin.activeSubscriptionCount());
        assertNull(plugin.activeDialog());
    }

    @Test
    void emptyStateCoversAllFourReasonsAndQuickActionsRestoreTable() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog UI test requires a display");
        final ModelNamingIndex index = sampleIndex("Eye_L");
        final PluginLocalization i18n = englishLocalization();

        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new RenameDialog.WorkbenchDialog(
                    i18n,
                    UiResourceService.unavailable(),
                    index,
                    RenamePlanner.SelectionFilter.empty(),
                    RenamePlanner.PlanRequest.defaultRequest(),
                    noopCallback());
            try {
                // 1. NO_TYPES_SELECTED
                dialog.modeRuleButton().doClick();
                dialog.kindPartBox().doClick();
                dialog.kindDeformerBox().doClick();
                dialog.kindArtMeshBox().doClick();
                dialog.kindParameterBox().doClick();
                assertEquals(
                        RenameEmptyStatePanel.Reason.NO_TYPES_SELECTED,
                        dialog.emptyStatePanel().currentReason());
                assertTrue(dialog.emptyStatePanel().actionButton().isVisible());
                dialog.emptyStatePanel().actionButton().doClick();
                assertEquals(4, dialog.previewTable().getRowCount());

                // 2. NO_SELECTION
                dialog.scopeSelectedButton().doClick();
                assertEquals(
                        RenameEmptyStatePanel.Reason.NO_SELECTION,
                        dialog.emptyStatePanel().currentReason());
                assertTrue(dialog.emptyStatePanel().actionButton().isVisible());
                dialog.emptyStatePanel().actionButton().doClick();
                assertTrue(dialog.scopeAllButton().isSelected());
                assertEquals(4, dialog.previewTable().getRowCount());

                // 3. NO_CHANGES
                dialog.onlyChangedBox().doClick();
                assertEquals(
                        RenameEmptyStatePanel.Reason.NO_CHANGES,
                        dialog.emptyStatePanel().currentReason());
                assertTrue(dialog.emptyStatePanel().actionButton().isVisible());
                dialog.emptyStatePanel().actionButton().doClick();
                assertFalse(dialog.onlyChangedBox().isSelected());
                assertEquals(4, dialog.previewTable().getRowCount());
            } finally {
                dialog.disposeFromLifecycle();
            }

            // 4. NO_MATCHING_OBJECTS (index with no deformers in AUTO_DERIVE mode)
            final ModelNamingIndex noDeformers = new ModelNamingIndex(
                    List.of(new ModelNamingIndex.ParameterEntry(new ParameterId("Param1"), "Param1")),
                    List.of(),
                    List.of(),
                    List.of());
            final var emptyDialog = new RenameDialog.WorkbenchDialog(
                    i18n,
                    UiResourceService.unavailable(),
                    noDeformers,
                    RenamePlanner.SelectionFilter.empty(),
                    RenamePlanner.PlanRequest.defaultRequest(),
                    noopCallback());
            try {
                assertEquals(
                        RenameEmptyStatePanel.Reason.NO_MATCHING_OBJECTS,
                        emptyDialog.emptyStatePanel().currentReason());
                assertFalse(emptyDialog.emptyStatePanel().actionButton().isVisible());
            } finally {
                emptyDialog.disposeFromLifecycle();
            }
        });
    }

    @Test
    void dialogUsesTurboismThemeTokensForErrorBorderAndWarningBanner() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog UI test requires a display");
        final PluginLocalization i18n = englishLocalization();
        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new RenameDialog.WorkbenchDialog(
                    i18n,
                    UiResourceService.unavailable(),
                    sampleIndex("Eye_L"),
                    RenamePlanner.SelectionFilter.empty(),
                    RenamePlanner.PlanRequest.defaultRequest(),
                    noopCallback());
            try {
                assertEquals(
                        TurboismThemeTokens.errorForeground(),
                        dialog.errorLabel().getForeground());
                assertInstanceOf(CompoundBorder.class, dialog.configPanel().getBorder());
                final CompoundBorder border =
                        (CompoundBorder) dialog.configPanel().getBorder();
                assertInstanceOf(LineBorder.class, border.getOutsideBorder());
                assertEquals(
                        TurboismThemeTokens.borderColor(), ((LineBorder) border.getOutsideBorder()).getLineColor());

                final TurboismThemeTokens.BannerColors warning = TurboismThemeTokens.warningBanner();
                dialog.markStale();
                assertEquals(warning.background(), dialog.staleBanner().getBackground());
                assertEquals(
                        warning.foreground(),
                        dialog.staleBanner().messageLabel().getForeground());
            } finally {
                dialog.disposeFromLifecycle();
            }
        });
    }

    private static RenameDialog.Callback noopCallback() {
        return new RenameDialog.Callback() {
            @Override
            public RenameApplyResult onConfirm(
                    final RenamePlanner.PlanRequest finalRequest, final List<RenamePlanner.UnifiedRow> selectedRows) {
                return RenameApplyResult.committed();
            }

            @Override
            public void onCancel(final RenamePlanner.PlanRequest finalRequest) {}

            @Override
            public void onRefreshRequested() {}
        };
    }

    private static AuthoringTransactionService createTxService() {
        return proxy(AuthoringTransactionService.class, (method, args) -> switch (method) {
            case "execute" -> {
                final AuthoringTransactionOptions opts = (AuthoringTransactionOptions) args[0];
                @SuppressWarnings("unchecked")
                final AuthoringTransactionWork<Object> body = (AuthoringTransactionWork<Object>) args[1];
                final HistorySnapshot emptyHistory =
                        new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 0L, 0L, 0, List.of(), false, false);
                try {
                    final Object value = body.run();
                    final var receipt = new AuthoringTransactionReceipt(
                            "tx-1", opts.label(), emptyHistory, emptyHistory, Optional.of("entry-1"));
                    yield AuthoringTransactionResult.committed(value, receipt);
                } catch (Exception ex) {
                    final var receipt = new AuthoringTransactionReceipt(
                            "tx-1", opts.label(), emptyHistory, emptyHistory, Optional.empty());
                    yield AuthoringTransactionResult.rolledBack(receipt, "test.rollback");
                }
            }
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static UiScheduler swingUiScheduler() {
        return new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable action) {
                final AtomicBoolean cancelled = new AtomicBoolean();
                final Runnable guarded = () -> {
                    if (!cancelled.get()) action.run();
                };
                if (SwingUtilities.isEventDispatchThread()) {
                    guarded.run();
                } else {
                    SwingUtilities.invokeLater(guarded);
                }
                return () -> cancelled.set(true);
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable action, final Duration delay) {
                return runOnUiThread(action);
            }
        };
    }

    private static void waitFor(final BooleanSupplier condition, final long timeoutMs) throws Exception {
        final long deadline = System.currentTimeMillis() + timeoutMs;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                fail("Timed out waiting for condition");
            }
            Thread.sleep(20);
        }
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static <T> T readOnEdt(final java.util.function.Supplier<T> supplier) {
        final AtomicReference<T> ref = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> ref.set(supplier.get()));
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
        return ref.get();
    }

    private static Properties readCatalog(String path) throws IOException {
        Properties props = new Properties();
        try (InputStream stream =
                DeformerBatchRenamePluginTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(stream, "Missing resource " + path);
            props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return props;
    }

    private static Set<String> readBaselineKeys() throws IOException {
        Set<String> keys = new HashSet<>();
        try (InputStream stream = DeformerBatchRenamePluginTest.class
                .getClassLoader()
                .getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt")) {
            assertNotNull(stream, "Missing baseline-keys.txt");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                        keys.add(trimmed);
                    }
                }
            }
        }
        return keys;
    }

    private static ModelNamingIndex sampleIndex(final String suffix) {
        return new ModelNamingIndex(
                List.of(new ModelNamingIndex.ParameterEntry(new ParameterId("ParamEyeL"), "Param_" + suffix)),
                List.of(new ModelNamingIndex.PartEntry(new PartId("PartEyeL"), "Part_" + suffix)),
                List.of(new ModelNamingIndex.DeformerEntry(
                        new DeformerId("DefEyeL"), "Def_" + suffix, false, Optional.empty(), List.of())),
                List.of(new ModelNamingIndex.ArtMeshEntry(
                        new ArtMeshId("MeshEyeL"),
                        "Mesh_" + suffix,
                        Optional.of(new DeformerId("DefEyeL")),
                        Optional.of(new PartId("PartEyeL")))));
    }

    private static PluginLocalization englishLocalization() throws IOException {
        final Properties props = readCatalog("META-INF/turboism/i18n/messages.properties");
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return props.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... args) {
                return MessageFormat.format(text(key), args);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }

    private interface Handler {
        Object invoke(String method, Object[] args);
    }

    private static <T> T proxy(final Class<T> type, final Handler handler) {
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, args) -> handler.invoke(m.getName(), args)));
    }
}
