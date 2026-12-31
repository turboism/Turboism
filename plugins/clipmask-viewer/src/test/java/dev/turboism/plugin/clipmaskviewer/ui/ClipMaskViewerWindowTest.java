package dev.turboism.plugin.clipmaskviewer.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskViewerState;
import dev.turboism.sdk.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ClipMaskViewerWindowTest {
    @Test
    void filterRemainsVisibleAndFiltersBothTablesAcrossModeChangesAndRefresh() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            PluginLocalization texts = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            PluginContext context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> m.getName().equals("logger") ? logger : null);
            ClipMaskViewerWindow window = new ClipMaskViewerWindow(texts, context, () -> {}, () -> {});
            try {
                var snapshot = ClipMaskViewerState.analyze(List.of(
                        record("m1", "Mask One"), record("m2", "Mask Two"),
                        record("u1", "Alpha", "m1"), record("u2", "Beta [x]", "m2")));
                window.showSnapshot(snapshot);
                window.setVisible(true);
                JTextField filter = components(window, JTextField.class).get(0);
                List<JTable> tables = components(window, JTable.class);
                filter.setText("beta [x]");
                assertTrue(tables.stream().allMatch(table -> table.getRowCount() == 1));
                for (String mode : List.of("mode.table.mask", "mode.table.user")) {
                    button(window, mode).doClick();
                    assertTrue(filter.isShowing());
                    assertFalse(components(window, JSlider.class).get(0).isShowing());
                    window.showSnapshot(snapshot);
                    assertTrue(tables.stream().allMatch(table -> table.getRowCount() == 1));
                }
                filter.setText("no match");
                assertTrue(tables.stream().allMatch(table -> table.getRowCount() == 0));
                filter.setText("");
                assertTrue(tables.stream().allMatch(table -> table.getRowCount() == 2));
                button(window, "mode.graph").doClick();
                assertTrue(filter.isShowing());
                assertTrue(components(window, JSlider.class).get(0).isShowing());
                assertEquals(
                        0,
                        components(window, AbstractButton.class).stream()
                                .filter(button -> "button.close".equals(button.getText()))
                                .count());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void highlightedRowColorsAndOrderConflictLabelContrastInLightAndDarkModes() {
        final javax.swing.JLabel lightCell = new javax.swing.JLabel();
        ClipMaskViewerWindow.applyHighlightedRowColors(lightCell, dev.turboism.sdk.ui.UiHostColorMode.LIGHT);
        assertFalse(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(lightCell.getBackground()));
        assertTrue(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(lightCell.getForeground()));

        final javax.swing.JLabel darkCell = new javax.swing.JLabel();
        ClipMaskViewerWindow.applyHighlightedRowColors(darkCell, dev.turboism.sdk.ui.UiHostColorMode.DARK);
        assertTrue(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(darkCell.getBackground()));
        assertFalse(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(darkCell.getForeground()));

        final java.awt.Color lightWarning =
                ClipMaskViewerWindow.orderConflictColor(dev.turboism.sdk.ui.UiHostColorMode.LIGHT);
        final java.awt.Color darkWarning =
                ClipMaskViewerWindow.orderConflictColor(dev.turboism.sdk.ui.UiHostColorMode.DARK);
        assertTrue(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(lightWarning));
        assertFalse(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(darkWarning));
    }

    @Test
    void targetKindCheckBoxesFilterTablesOnClick() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            PluginLocalization texts = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            PluginContext context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> m.getName().equals("logger") ? logger : null);
            ClipMaskViewerWindow window = new ClipMaskViewerWindow(texts, context, () -> {}, () -> {});
            try {
                var snapshot = ClipMaskViewerState.analyze(List.of(
                        new ClipMaskRecord(
                                "m1", "ArtMesh_M1", "Mask One", false, List.of(), ClipMaskTargetKind.ART_MESH),
                        new ClipMaskRecord(
                                "u1", "ArtMesh_1", "MeshUser", false, List.of("m1"), ClipMaskTargetKind.ART_MESH),
                        new ClipMaskRecord(
                                "p1", "ArtPath_1", "PathUser", false, List.of("m1"), ClipMaskTargetKind.ART_PATH),
                        new ClipMaskRecord("pt1", "Part_1", "PartUser", false, List.of("m1"), ClipMaskTargetKind.PART),
                        new ClipMaskRecord(
                                "al1", "Alias_1", "AliasUser", false, List.of("m1"), ClipMaskTargetKind.ALIAS)));
                window.showSnapshot(snapshot);
                window.setVisible(true);
                List<JTable> tables = components(window, JTable.class);
                JTable userTable = tables.get(1);
                assertEquals(4, userTable.getRowCount());
                button(window, "target.kind.art_mesh").doClick();
                button(window, "target.kind.art_path").doClick();
                assertEquals(2, userTable.getRowCount());
                button(window, "target.kind.part").doClick();
                assertEquals(1, userTable.getRowCount());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void tableSelectionSyncsToEditorWithoutEchoLoopsAndConflictActionsWork() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final List<ModelObjectReference> singleSelections = new ArrayList<>();
            final List<List<ModelObjectReference>> batchSelections = new ArrayList<>();
            final List<ClipMaskReplacement> replacements = new ArrayList<>();
            final AtomicInteger refreshCount = new AtomicInteger();

            final ModelSelectionService selectionService = new ModelSelectionService() {
                @Override
                public ModelSelectionResult selectObject(
                        final ModelObjectReference target, final boolean focusViewport) {
                    singleSelections.add(target);
                    return ModelSelectionResult.selected();
                }

                @Override
                public ModelSelectionResult selectObjects(
                        final List<ModelObjectReference> targets, final boolean focusViewport) {
                    batchSelections.add(List.copyOf(targets));
                    return ModelSelectionResult.selected();
                }

                @Override
                public ModelSelectionResult selectParameter(final ParameterId parameterId) {
                    return ModelSelectionResult.selected();
                }
            };

            final List<Drawable> drawables = List.of(
                    drawableProxy("m1", "m1", List.of(), false),
                    drawableProxy("m2", "m2", List.of(), false),
                    drawableProxy("u1", "u1", List.of("m1", "m2"), false),
                    drawableProxy("u2", "u2", List.of("m2", "m1"), false));
            final Drawables drawablesApi = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(),
                    new Class<?>[] {Drawables.class},
                    (p, m, a) -> "all".equals(m.getName()) ? drawables : null);
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "drawables" -> drawablesApi;
                        case "replaceArtMeshClipMasks" -> {
                            @SuppressWarnings("unchecked")
                            final List<ClipMaskReplacement> batch = (List<ClipMaskReplacement>) a[0];
                            replacements.addAll(batch);
                            yield null;
                        }
                        default -> null;
                    });
            final CubismModelAccess modelAccess = new CubismModelAccess() {
                @Override
                public boolean isAvailable() {
                    return true;
                }

                @Override
                public CubismModel active() {
                    return model;
                }
            };
            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    final HistorySnapshot before = new HistorySnapshot(
                            HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false);
                    try {
                        final T value = work.run();
                        final HistorySnapshot after = new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE, 1, 2, 0, List.of(), true, false);
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-1", options.label(), before, after, Optional.of("hist-1"));
                        return AuthoringTransactionResult.committed(value, receipt);
                    } catch (Exception failure) {
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-1", options.label(), before, before, Optional.empty());
                        return AuthoringTransactionResult.rolledBack(receipt, "failed");
                    }
                }
            };
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "authoringTransactions" -> txService;
                        case "model" -> modelAccess;
                        default -> null;
                    });
            final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "logger" -> logger;
                        case "cubism" -> cubism;
                        case "services" ->
                            PluginServices.builder()
                                    .install(ModelSelectionService.class, selectionService)
                                    .build();
                        default -> null;
                    });

            final PluginLocalization texts = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final ClipMaskViewerWindow window = new ClipMaskViewerWindow(
                    texts, context, refreshCount::incrementAndGet, () -> {}, (parent, title, message) -> true);
            try {
                final var snapshot = ClipMaskViewerState.analyze(List.of(
                        record("m1", "Mask One"),
                        record("m2", "Mask Two"),
                        record("u1", "Alpha", "m1", "m2"),
                        record("u2", "Beta", "m2", "m1")));
                window.showSnapshot(snapshot);
                window.setVisible(true);

                // External SelectionChangedEvent must not echo back to ModelSelectionService.
                window.applySelection(new SelectionSummary(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of(),
                        List.of(new ArtMeshId("m1")),
                        List.of(),
                        List.of()));
                assertTrue(singleSelections.isEmpty());

                // Selecting a row in user table emits exactly one selectObject call.
                button(window, "mode.table.user").doClick();
                final JTable userTable = components(window, JTable.class).get(1);
                userTable.setRowSelectionInterval(0, 0);
                assertEquals(1, singleSelections.size());
                assertEquals(ModelObjectKind.ART_MESH, singleSelections.get(0).kind());

                // Re-applying the same selection externally does not re-emit.
                window.applySelection(new SelectionSummary(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of(),
                        List.of(new ArtMeshId(singleSelections.get(0).id())),
                        List.of(),
                        List.of()));
                assertEquals(1, singleSelections.size());

                // Conflict buttons are visible and enabled when order conflicts exist.
                final AbstractButton selectConflicts = button(window, "action.select.conflicts");
                final AbstractButton normalizeConflicts = button(window, "action.normalize.conflicts");
                assertTrue(selectConflicts.isVisible() && selectConflicts.isEnabled());
                assertTrue(normalizeConflicts.isVisible() && normalizeConflicts.isEnabled());

                selectConflicts.doClick();
                assertEquals(1, batchSelections.size());
                assertEquals(2, batchSelections.get(0).size());

                normalizeConflicts.doClick();
                assertEquals(1, replacements.size());
                assertEquals(1, refreshCount.get());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void unavailableServicesDegradeWindowToReadOnlyMode() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final PluginLocalization texts = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> "logger".equals(m.getName()) ? logger : null);
            final ClipMaskViewerWindow window = new ClipMaskViewerWindow(texts, context, () -> {}, () -> {});
            try {
                final var snapshot = ClipMaskViewerState.analyze(List.of(
                        record("m1", "Mask One"),
                        record("m2", "Mask Two"),
                        record("u1", "Alpha", "m1", "m2"),
                        record("u2", "Beta", "m2", "m1")));
                window.showSnapshot(snapshot);
                window.setVisible(true);

                assertFalse(button(window, "action.select.conflicts").isEnabled());
                assertFalse(button(window, "action.normalize.conflicts").isEnabled());
                assertFalse(button(window, "action.toggle.invert").isEnabled());
                assertFalse(button(window, "action.clear.masks").isEnabled());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void statusBannerRemainsVisibleAcrossAllViewModesAndHidesAfterSnapshot() throws Exception {
        final JLabel lightLoading = new JLabel();
        ClipMaskViewerWindow.applyStatusBannerColors(lightLoading, false, dev.turboism.sdk.ui.UiHostColorMode.LIGHT);
        assertFalse(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(lightLoading.getBackground()));
        assertTrue(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(lightLoading.getForeground()));

        final JLabel darkUnavailable = new JLabel();
        ClipMaskViewerWindow.applyStatusBannerColors(darkUnavailable, true, dev.turboism.sdk.ui.UiHostColorMode.DARK);
        assertTrue(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(darkUnavailable.getBackground()));
        assertFalse(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(darkUnavailable.getForeground()));

        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final PluginLocalization texts = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> "logger".equals(m.getName()) ? logger : null);
            final ClipMaskViewerWindow window = new ClipMaskViewerWindow(texts, context, () -> {}, () -> {});
            try {
                final var snapshot =
                        ClipMaskViewerState.analyze(List.of(record("m1", "Mask One"), record("u1", "Alpha", "m1")));
                window.setVisible(true);
                final JLabel statusBanner = labelWithText(window, "status.loading");

                for (String mode : List.of("mode.graph", "mode.table.mask", "mode.table.user")) {
                    button(window, mode).doClick();
                    window.showLoading();
                    assertTrue(statusBanner.isShowing(), "loading banner should show in " + mode);
                    assertEquals("status.loading", statusBanner.getText());

                    window.showUnavailable();
                    assertTrue(statusBanner.isShowing(), "unavailable banner should show in " + mode);
                    assertEquals("status.unavailable", statusBanner.getText());

                    window.showSnapshot(snapshot);
                    assertFalse(statusBanner.isVisible(), "banner should hide after snapshot in " + mode);
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void normalizeAndClearActionsRequireConfirmationBeforeCommittingTransaction() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final List<ClipMaskReplacement> replacements = new ArrayList<>();
            final AtomicInteger txCalls = new AtomicInteger();
            final AtomicInteger clearMaskCalls = new AtomicInteger();
            final AtomicInteger refreshCount = new AtomicInteger();
            final AtomicBoolean confirmDecision = new AtomicBoolean(false);
            final List<Component> promptParents = new ArrayList<>();
            final List<String> promptTitles = new ArrayList<>();
            final List<String> promptMessages = new ArrayList<>();

            final List<Drawable> drawables = List.of(
                    drawableProxy("m1", "m1", List.of(), false, clearMaskCalls),
                    drawableProxy("m2", "m2", List.of(), false, clearMaskCalls),
                    drawableProxy("u1", "u1", List.of("m1", "m2"), false, clearMaskCalls),
                    drawableProxy("u2", "u2", List.of("m2", "m1"), false, clearMaskCalls));
            final Drawables drawablesApi = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(),
                    new Class<?>[] {Drawables.class},
                    (p, m, a) -> "all".equals(m.getName()) ? drawables : null);
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "drawables" -> drawablesApi;
                        case "replaceArtMeshClipMasks" -> {
                            @SuppressWarnings("unchecked")
                            final List<ClipMaskReplacement> batch = (List<ClipMaskReplacement>) a[0];
                            replacements.addAll(batch);
                            yield null;
                        }
                        default -> null;
                    });
            final CubismModelAccess modelAccess = new CubismModelAccess() {
                @Override
                public boolean isAvailable() {
                    return true;
                }

                @Override
                public CubismModel active() {
                    return model;
                }
            };
            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    txCalls.incrementAndGet();
                    final HistorySnapshot before = new HistorySnapshot(
                            HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false);
                    try {
                        final T value = work.run();
                        final HistorySnapshot after = new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE, 1, 2, 0, List.of(), true, false);
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-1", options.label(), before, after, Optional.of("hist-1"));
                        return AuthoringTransactionResult.committed(value, receipt);
                    } catch (Exception failure) {
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-1", options.label(), before, before, Optional.empty());
                        return AuthoringTransactionResult.rolledBack(receipt, "failed");
                    }
                }
            };
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "authoringTransactions" -> txService;
                        case "model" -> modelAccess;
                        default -> null;
                    });
            final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "logger" -> logger;
                        case "cubism" -> cubism;
                        default -> null;
                    });

            final PluginLocalization texts = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final ClipMaskViewerWindow window = new ClipMaskViewerWindow(
                    texts, context, refreshCount::incrementAndGet, () -> {}, (parent, title, message) -> {
                        promptParents.add(parent);
                        promptTitles.add(title);
                        promptMessages.add(message);
                        return confirmDecision.get();
                    });
            try {
                final var snapshot = ClipMaskViewerState.analyze(List.of(
                        record("m1", "Mask One"),
                        record("m2", "Mask Two"),
                        record("u1", "Alpha", "m1", "m2"),
                        record("u2", "Beta", "m2", "m1")));
                window.showSnapshot(snapshot);
                window.setVisible(true);

                // Cancel normalization: no transaction or refresh.
                final AbstractButton normalizeButton = button(window, "action.normalize.conflicts");
                confirmDecision.set(false);
                normalizeButton.doClick();
                assertEquals(1, promptTitles.size());
                assertEquals(window, promptParents.get(0));
                assertEquals("confirm.normalize.title", promptTitles.get(0));
                assertEquals("confirm.normalize.message [1, 1, Beta]", promptMessages.get(0));
                assertEquals(0, txCalls.get());
                assertTrue(replacements.isEmpty());
                assertEquals(0, refreshCount.get());

                // Confirm normalization: commits transaction and refreshes.
                confirmDecision.set(true);
                normalizeButton.doClick();
                assertEquals(2, promptTitles.size());
                assertEquals(1, txCalls.get());
                assertEquals(1, replacements.size());
                assertEquals(1, refreshCount.get());

                // Select a user row and test clear-all confirmation cancel then confirm.
                button(window, "mode.table.user").doClick();
                final JTable userTable = components(window, JTable.class).get(1);
                userTable.setRowSelectionInterval(0, 0);
                final AbstractButton clearMasksButton = button(window, "action.clear.masks");
                assertTrue(clearMasksButton.isEnabled());

                confirmDecision.set(false);
                clearMasksButton.doClick();
                assertEquals(3, promptTitles.size());
                assertEquals("confirm.clear.masks.title", promptTitles.get(2));
                assertEquals("confirm.clear.masks.message [Alpha, 2, confirm.value.no]", promptMessages.get(2));
                assertEquals(1, txCalls.get());
                assertEquals(0, clearMaskCalls.get());
                assertEquals(1, refreshCount.get());

                confirmDecision.set(true);
                clearMasksButton.doClick();
                assertEquals(4, promptTitles.size());
                assertEquals(2, txCalls.get());
                assertEquals(1, clearMaskCalls.get());
                assertEquals(2, refreshCount.get());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void statusNotificationsClosePreviousRegistrationAndReleaseFinalHandleOnDispose() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final List<AtomicInteger> closeCounts = new ArrayList<>();
            final List<StatusNotification> notifications = new ArrayList<>();
            final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                    UiHostCapabilityService.class.getClassLoader(),
                    new Class<?>[] {UiHostCapabilityService.class},
                    (p, m, a) -> {
                        if ("notifyStatus".equals(m.getName())) {
                            notifications.add((StatusNotification) a[0]);
                            final AtomicInteger closes = new AtomicInteger();
                            closeCounts.add(closes);
                            return (Registration) closes::incrementAndGet;
                        }
                        return null;
                    });
            final ModelSelectionService selectionService = new ModelSelectionService() {
                @Override
                public ModelSelectionResult selectObject(
                        final ModelObjectReference target, final boolean focusViewport) {
                    return ModelSelectionResult.selected();
                }

                @Override
                public ModelSelectionResult selectObjects(
                        final List<ModelObjectReference> targets, final boolean focusViewport) {
                    return ModelSelectionResult.selected();
                }

                @Override
                public ModelSelectionResult selectParameter(final ParameterId parameterId) {
                    return ModelSelectionResult.selected();
                }
            };
            final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "logger" -> logger;
                        case "services" ->
                            PluginServices.builder()
                                    .install(UiHostCapabilityService.class, uiHost)
                                    .install(ModelSelectionService.class, selectionService)
                                    .build();
                        default -> null;
                    });

            final PluginLocalization texts = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final ClipMaskViewerWindow window = new ClipMaskViewerWindow(texts, context, () -> {}, () -> {});
            try {
                final var snapshot = ClipMaskViewerState.analyze(List.of(
                        record("m1", "Mask One"),
                        record("m2", "Mask Two"),
                        record("u1", "Alpha", "m1", "m2"),
                        record("u2", "Beta", "m2", "m1")));
                window.showSnapshot(snapshot);
                window.setVisible(true);

                final AbstractButton selectConflicts = button(window, "action.select.conflicts");
                selectConflicts.doClick();
                assertEquals(1, notifications.size());
                assertEquals(0, closeCounts.get(0).get());

                selectConflicts.doClick();
                assertEquals(2, notifications.size());
                assertEquals(1, closeCounts.get(0).get(), "previous registration must close immediately");
                assertEquals(0, closeCounts.get(1).get());

                selectConflicts.doClick();
                assertEquals(3, notifications.size());
                assertEquals(1, closeCounts.get(0).get());
                assertEquals(1, closeCounts.get(1).get(), "second registration must close immediately");
                assertEquals(0, closeCounts.get(2).get());
            } finally {
                window.dispose();
            }
            assertEquals(1, closeCounts.get(2).get(), "final registration must close on dispose");
        });
    }

    @Test
    void escapeKeyOnRootPaneDisposesWindowAndTriggersOnClosed() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AtomicInteger onClosedCount = new AtomicInteger();
            final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> "logger".equals(m.getName()) ? logger : null);
            final PluginLocalization texts = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final ClipMaskViewerWindow window =
                    new ClipMaskViewerWindow(texts, context, () -> {}, onClosedCount::incrementAndGet);
            try {
                window.setVisible(true);
                assertTrue(window.isDisplayable());

                final KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
                assertEquals(
                        JComponent.WHEN_IN_FOCUSED_WINDOW, window.getRootPane().getConditionForKeyStroke(escape));
                final ActionListener escapeAction = window.getRootPane().getActionForKeyStroke(escape);
                assertTrue(escapeAction != null, "Escape action should be registered on rootPane");
                escapeAction.actionPerformed(
                        new ActionEvent(window.getRootPane(), ActionEvent.ACTION_PERFORMED, "escape"));

                assertFalse(window.isDisplayable(), "Window should be disposed after Escape action");
                assertTrue(onClosedCount.get() >= 1, "onClosed callback should fire after Escape dispose");
            } finally {
                if (window.isDisplayable()) {
                    window.dispose();
                }
            }
        });
    }

    private static Drawable drawableProxy(
            final String guid, final String id, final List<String> masks, final boolean inverted) {
        return drawableProxy(guid, id, masks, inverted, null);
    }

    private static Drawable drawableProxy(
            final String guid,
            final String id,
            final List<String> masks,
            final boolean inverted,
            final AtomicInteger clearMaskCalls) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (p, m, a) -> switch (m.getName()) {
                    case "guid" -> guid;
                    case "id" -> new ArtMeshId(id);
                    case "maskIds" -> masks.stream().map(ArtMeshId::new).toList();
                    case "invertedMask" -> inverted;
                    case "setClippingMaskIds" -> {
                        if (clearMaskCalls != null && a[0] instanceof List<?> list && list.isEmpty()) {
                            clearMaskCalls.incrementAndGet();
                        }
                        yield null;
                    }
                    default -> null;
                });
    }

    private static JLabel labelWithText(Container root, String text) {
        return components(root, JLabel.class).stream()
                .filter(label -> text.equals(label.getText()))
                .findFirst()
                .orElseThrow();
    }

    private static ClipMaskRecord record(String guid, String name, String... masks) {
        return new ClipMaskRecord(guid, guid, name, false, List.of(masks));
    }

    private static AbstractButton button(Container root, String text) {
        return components(root, AbstractButton.class).stream()
                .filter(button -> text.equals(button.getText()))
                .findFirst()
                .orElseThrow();
    }

    private static <T extends Component> List<T> components(Container root, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)) result.add(type.cast(component));
            if (component instanceof Container container) result.addAll(components(container, type));
        }
        return result;
    }
}
