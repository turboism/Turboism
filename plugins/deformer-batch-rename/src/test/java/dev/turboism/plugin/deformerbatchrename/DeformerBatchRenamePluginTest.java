package dev.turboism.plugin.deformerbatchrename;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.deformerbatchrename.domain.RenamePlanner;
import dev.turboism.plugin.deformerbatchrename.ui.RenameDialog;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.test.action.RecordingActionRegistry;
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
import javax.swing.SwingUtilities;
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

    @Test
    void applyCommitsCrossTypeBatchInsideOneTransactionAndFailsClosedWhenModelDrifted() throws Exception {
        final ModelId modelId = new ModelId("model-1");
        final ModelNamingIndex initialIndex = sampleIndex("Eye_L");
        final AtomicReference<ModelNamingIndex> liveIndex = new AtomicReference<>(initialIndex);
        final List<List<ObjectRename>> appliedBatches = new ArrayList<>();
        final List<StatusNotification> statuses = new ArrayList<>();

        final CubismModel model = proxy(CubismModel.class, (method, args) -> switch (method) {
            case "id" -> modelId;
            case "namingIndex" -> liveIndex.get();
            case "renameObjects" -> {
                @SuppressWarnings("unchecked")
                final List<ObjectRename> batch = (List<ObjectRename>) args[0];
                appliedBatches.add(List.copyOf(batch));
                yield null;
            }
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismModelAccess modelAccess = proxy(CubismModelAccess.class, (method, args) -> switch (method) {
            case "active" -> model;
            default -> throw new UnsupportedOperationException(method);
        });
        final AuthoringTransactionService txService =
                proxy(AuthoringTransactionService.class, (method, args) -> switch (method) {
                    case "execute" -> {
                        final AuthoringTransactionOptions opts = (AuthoringTransactionOptions) args[0];
                        @SuppressWarnings("unchecked")
                        final AuthoringTransactionWork<Object> body = (AuthoringTransactionWork<Object>) args[1];
                        final HistorySnapshot emptyHistory = new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE, 0L, 0L, 0, List.of(), false, false);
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
        assertTrue(plugin.apply(modelId, initialIndex, rows));
        assertEquals(1, appliedBatches.size());
        assertEquals(4, appliedBatches.get(0).size());
        assertEquals("INFO", statuses.get(statuses.size() - 1).severity());

        // Stale snapshot path: model changed externally -> fails closed with zero renameObjects calls.
        liveIndex.set(sampleIndex("Eye_L_Edited"));
        assertFalse(plugin.apply(modelId, initialIndex, rows));
        assertEquals(1, appliedBatches.size());
        assertEquals("ERROR", statuses.get(statuses.size() - 1).severity());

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
                    (accepted, finalReq, chosen) -> {
                        acceptedRef.set(accepted);
                        finalReqRef.set(finalReq);
                        chosenRef.set(chosen);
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
