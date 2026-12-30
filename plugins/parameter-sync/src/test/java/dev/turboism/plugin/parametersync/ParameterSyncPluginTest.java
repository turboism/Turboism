package dev.turboism.plugin.parametersync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parametersync.domain.ParameterSyncData;
import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.plugin.parametersync.ui.ParameterSyncDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import dev.turboism.test.ui.RecordingUiHost;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ParameterSyncPluginTest {

    private ParameterSyncPlugin plugin;
    private TestPluginContext context;
    private TestModel model;
    private TestParameter paramA;
    private TestParameter paramB;
    private TestParameter paramC;

    @BeforeEach
    void setUp() {
        plugin = new ParameterSyncPlugin();
        context = new TestPluginContext();
        model = new TestModel("model-guid-1");
        paramA = new TestParameter("ParamA", 0.0f, 1.0f, 0.0f);
        paramB = new TestParameter("ParamB", 0.0f, 1.0f, 0.0f);
        paramC = new TestParameter("ParamC", -10.0f, 10.0f, 0.0f);
        model.addParameter(paramA);
        model.addParameter(paramB);
        model.addParameter(paramC);
        context.setActiveModel(model);
        context.setActiveParameterId("ParamA");

        plugin.init(context);
        plugin.enable();
    }

    @Test
    void enableRegistersActionsAndContextMenus() {
        assertTrue(context.actionRegistry.actions.containsKey(ParameterSyncPlugin.ACTION_OPEN_SYNC));
        assertTrue(context.actionRegistry.actions.containsKey(ParameterSyncPlugin.ACTION_TOGGLE_GLOBAL));

        final List<String> menuIds = context.contextMenuRegistry.contributions.stream()
                .map(ContextMenuRegistry.ContextMenuContribution::id)
                .toList();
        assertTrue(menuIds.contains(ParameterSyncPlugin.CONTEXT_MENU_SYNC_ID));
        assertFalse(menuIds.contains("parameter-sync.menu.toggle"));
    }

    @Test
    void disableUnregistersAll() {
        plugin.disable();
        assertTrue(context.actionRegistry.actions.isEmpty());
    }

    @Test
    void flushPendingSyncGroupsWritesInSingleAuthoringTransaction() {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);
        ruleSet.setSynchronized("ParamC", true);
        context.transactionLabels.clear();

        paramA.setValue(0.5f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.5f));

        assertEquals(0.5f, paramB.getValue(), 0.001f);
        assertEquals(0.0f, paramC.getValue(), 0.001f);
        assertEquals(1, context.transactionLabels.size(), "all synced writes must share one authoring transaction");
        assertEquals("Turboism: Parameter Sync", context.transactionLabels.get(0));
    }

    @Test
    void flushPendingSyncFallsBackWhenAuthoringTransactionsAreUnavailable() {
        context.transactionService = AuthoringTransactionService.unavailable();
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        paramA.setValue(0.75f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.75f));

        assertEquals(
                0.75f,
                paramB.getValue(),
                0.001f,
                "sync should fall back to direct writes when authoring transactions are unavailable");
    }

    @Test
    void flushPendingSyncFailsClosedWhenAuthoringTransactionIsRejected() {
        context.transactionService = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                return AuthoringTransactionResult.rejectedStale(Optional.empty(), "test-stale");
            }
        };
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        paramA.setValue(0.75f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.75f));

        assertEquals(
                0.0f,
                paramB.getValue(),
                0.001f,
                "sync must fail closed without writing parameters when a transaction is rejected");
        assertFalse(plugin.engine().suppressionGuard().shouldSuppress("ParamB", 0.75f));
    }

    @Test
    void onParameterValueChangedSyncsCheckedParameters() {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);
        ruleSet.setSynchronized("ParamC", true);

        // Move ParamA to 0.75 (75%)
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.75f));

        assertEquals(0.75f, paramB.getValue(), 1e-4f);
        // ParamC 75% in [-10, 10] is 5.0
        assertEquals(5.0f, paramC.getValue(), 1e-4f);
    }

    @Test
    void syncSuppressesSecondaryCascades() {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        // User drags ParamA to 0.85
        paramA.setValue(0.85f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.85f));
        assertEquals(0.85f, paramB.getValue(), 1e-4f);

        // Host emits secondary callback for ParamB
        plugin.onParameterChanged(new ParameterValueEvent.On(paramB, 0.0f, 0.85f));

        // ParamA was NOT bounced or corrupted by the secondary callback
        assertEquals(0.85f, paramA.getValue(), 1e-4f);
    }

    @Test
    void syncWorksWhenPartnerDraggedAndSourceReturnsToPreviousValue() {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        // 1. User drags ParamA to 0.5 -> ParamB becomes 0.5
        paramA.setValue(0.5f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.5f));
        assertEquals(0.5f, paramB.getValue(), 1e-4f);
        // Consume secondary callback from ParamB
        plugin.onParameterChanged(new ParameterValueEvent.On(paramB, 0.0f, 0.5f));

        // 2. User manually drags ParamB to 0.8 -> ParamA becomes 0.8
        paramB.setValue(0.8f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramB, 0.5f, 0.8f));
        assertEquals(0.8f, paramA.getValue(), 1e-4f);
        // Consume secondary callback from ParamA
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.5f, 0.8f));

        // 3. User drags ParamA back to 0.5 -> ParamB must sync back to 0.5
        paramA.setValue(0.5f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.8f, 0.5f));
        assertEquals(0.5f, paramB.getValue(), 1e-4f);
    }

    @Test
    void switchingActiveModelUpdatesCacheAndSyncsNewModelParameters() {
        final TestModel model2 = new TestModel("model-guid-2");
        final TestParameter m2ParamA = new TestParameter("ParamA", 0.0f, 1.0f, 0.0f);
        final TestParameter m2ParamB = new TestParameter("ParamB", 0.0f, 100.0f, 0.0f);
        model2.addParameter(m2ParamA);
        model2.addParameter(m2ParamB);

        final SyncRuleSet ruleSet2 = plugin.getRuleSet("model-guid-2");
        ruleSet2.setSynchronized("ParamA", true);
        ruleSet2.setSynchronized("ParamB", true);

        context.setActiveModel(model2);
        m2ParamA.setValue(0.4f);
        plugin.onParameterChanged(new ParameterValueEvent.On(m2ParamA, 0.0f, 0.4f));

        assertEquals(40.0f, m2ParamB.getValue(), 1e-4f);
        assertEquals(0.0f, paramB.getValue(), 1e-4f);
    }

    @Test
    void toggleGlobalActionChangesGlobalState() throws Exception {
        final SyncRuleSet ruleSet = plugin.ensureLoaded("model-guid-1").get(5, TimeUnit.SECONDS);
        assertTrue(ruleSet.isGlobalEnabled());

        final ActionRegistry.Action toggleAction =
                context.actionRegistry.actions.get(ParameterSyncPlugin.ACTION_TOGGLE_GLOBAL);
        assertNotNull(toggleAction);

        toggleAction.handler().accept(new FakeActionContext(null));

        assertFalse(ruleSet.isGlobalEnabled());
    }

    @Test
    void saveAndLoadRulesCrossSession() throws Exception {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        final Boolean saved = plugin.saveRules("model-guid-1").get();
        assertTrue(saved);

        final ParameterSyncPlugin freshPlugin = new ParameterSyncPlugin();
        freshPlugin.init(context);
        freshPlugin.enable();

        final SyncRuleSet loaded = freshPlugin.ensureLoaded("model-guid-1").get();
        assertEquals(2, loaded.synchronizedCount());
        assertTrue(loaded.isSynchronized("ParamA"));
        assertTrue(loaded.isSynchronized("ParamB"));
    }

    @Test
    void clearedSelectionAndPausedStateSurviveRestart() throws Exception {
        // The operator clears every checkbox and pauses synchronization; the dialog has no save
        // button, so this state is only ever written by the immediate-save path.
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setGlobalEnabled(false);
        ruleSet.clear();
        assertTrue(plugin.saveRules("model-guid-1").get());

        final ParameterSyncPlugin freshPlugin = new ParameterSyncPlugin();
        freshPlugin.init(context);
        freshPlugin.enable();

        final SyncRuleSet loaded = freshPlugin.ensureLoaded("model-guid-1").get();
        assertEquals(0, loaded.synchronizedCount());
        assertFalse(loaded.isGlobalEnabled(), "a paused model must stay paused after a restart");
    }

    @Test
    void dialogPersistsEveryChangeWithoutAFooterButton() throws Exception {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, plugin::saveRules, context.localization);
        try {
            assertNull(findButton(dialog, "dialog.btn.save"), "the save button must be gone");
            assertNull(findButton(dialog, "dialog.btn.close"), "the close button must be gone");

            dialog.table().setValueAt(true, 0, 0);
            assertTrue(
                    awaitStored(data -> data.synchronizedParameterIds().contains("ParamA")),
                    "checking a parameter must persist immediately");

            dialog.globalEnabledCheck().doClick();
            assertTrue(awaitStored(data -> !data.globalEnabled()), "pausing must persist immediately");
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void focusedParameterAutoSelectionIsPersistedOnOpen() throws Exception {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        assertTrue(ruleSet.isEmpty());

        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, "ParamB", ruleSet, plugin::saveRules, context.localization);
        try {
            assertTrue(storedIds().contains("ParamB"), "the auto-selected parameter must be persisted");
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void distinctUserEditIsNotSwallowedByPendingProgrammaticSuppression() {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        paramA.setValue(0.75f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.75f));
        assertEquals(0.75f, paramB.getValue(), 1e-4f);

        // User immediately edits ParamB to a distinct value before the programmatic echo arrives.
        paramB.setValue(0.20f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramB, 0.75f, 0.20f));

        assertEquals(0.20f, paramA.getValue(), 1e-4f);
        assertFalse(plugin.engine().suppressionGuard().shouldSuppress("ParamB", 0.75f));
    }

    @Test
    void rejectedSyncWriteClearsSuppressionStateImmediately() {
        final TestParameter lockedParamB = new TestParameter("ParamB", 0.0f, 1.0f, 0.0f) {
            @Override
            public void setValue(final float value) {
                // Simulate ParameterLockPlugin rejecting the write by keeping the current value.
            }
        };
        model.addParameter(lockedParamB);
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        paramA.setValue(0.60f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.60f));

        assertEquals(0.0f, lockedParamB.getValue(), 1e-4f);
        assertFalse(plugin.engine().suppressionGuard().shouldSuppress("ParamB", 0.60f));
    }

    @Test
    void sameGuidModelReloadEvictsStaleCachedParameterHandles() {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        paramA.setValue(0.50f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.50f));
        assertEquals(0.50f, paramB.getValue(), 1e-4f);

        // Invalidate old handles while reloading a model with the exact same GUID.
        paramA.markStale();
        paramB.markStale();
        final TestModel reloaded = new TestModel("model-guid-1");
        final TestParameter freshA = new TestParameter("ParamA", 0.0f, 1.0f, 0.0f);
        final TestParameter freshB = new TestParameter("ParamB", 0.0f, 1.0f, 0.0f);
        reloaded.addParameter(freshA);
        reloaded.addParameter(freshB);
        context.setActiveModel(reloaded);

        freshA.setValue(0.80f);
        plugin.onParameterChanged(new ParameterValueEvent.On(freshA, 0.0f, 0.80f));

        assertEquals(0.80f, freshB.getValue(), 1e-4f);
    }

    @Test
    void shutdownAwaitsInFlightRuleSavesBeforeStoppingWorker() throws Exception {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        final var pendingSave = plugin.saveRules("model-guid-1");
        plugin.shutdown();

        assertTrue(pendingSave.isDone());
        assertTrue(pendingSave.get(1, TimeUnit.SECONDS));
        assertTrue(storedIds().containsAll(Set.of("ParamA", "ParamB")));
    }

    @Test
    void multiGroupRulesAndMemberModesSurvivePluginRestart() throws Exception {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        final var hands = ruleSet.createRule("Hands Mirror");
        ruleSet.upsertRuleMember(
                hands.id(),
                dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                        "ParamA", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_RANGE));
        ruleSet.upsertRuleMember(
                hands.id(),
                dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                        "ParamB", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED));

        final var headBody = ruleSet.createRule("Head Body");
        ruleSet.upsertRuleMember(
                headBody.id(),
                dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                        "ParamA", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_RANGE));
        ruleSet.upsertRuleMember(
                headBody.id(),
                new dev.turboism.plugin.parametersync.domain.SyncGroupMember(
                        "ParamC", dev.turboism.plugin.parametersync.domain.SyncMode.RATIO, 10.0f, -2.0f));
        ruleSet.setRuleEnabled(headBody.id(), false);

        assertTrue(plugin.saveRules("model-guid-1").get(5, TimeUnit.SECONDS));

        final ParameterSyncPlugin restarted = new ParameterSyncPlugin();
        restarted.init(context);
        restarted.enable();

        final SyncRuleSet loaded = restarted.ensureLoaded("model-guid-1").get(5, TimeUnit.SECONDS);
        assertEquals(2, loaded.ruleCount());
        assertEquals("Hands Mirror", loaded.allRules().get(0).name());
        assertTrue(loaded.allRules().get(0).enabled());
        assertEquals(
                dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED,
                loaded.allRules().get(0).member("ParamB").orElseThrow().mode());

        assertEquals("Head Body", loaded.allRules().get(1).name());
        assertFalse(loaded.allRules().get(1).enabled());
        final var loadedC = loaded.allRules().get(1).member("ParamC").orElseThrow();
        assertEquals(dev.turboism.plugin.parametersync.domain.SyncMode.RATIO, loadedC.mode());
        assertEquals(10.0f, loadedC.ratio(), 1e-4f);
        assertEquals(-2.0f, loadedC.offset(), 1e-4f);
    }

    @Test
    void sharedParameterAcrossEnabledGroupsCommitsInSingleTransactionWithoutLoop() {
        final SyncRuleSet ruleSet = plugin.getRuleSet("model-guid-1");
        final var mirror = ruleSet.createRule("Mirror");
        ruleSet.upsertRuleMember(mirror.id(), dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamA"));
        ruleSet.upsertRuleMember(
                mirror.id(),
                dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                        "ParamB", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED));

        final var ratio = ruleSet.createRule("Ratio");
        ruleSet.upsertRuleMember(ratio.id(), dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamA"));
        ruleSet.upsertRuleMember(
                ratio.id(),
                new dev.turboism.plugin.parametersync.domain.SyncGroupMember(
                        "ParamC", dev.turboism.plugin.parametersync.domain.SyncMode.RATIO, 10.0f, 0.0f));
        context.transactionLabels.clear();

        paramA.setValue(0.8f);
        plugin.onParameterChanged(new ParameterValueEvent.On(paramA, 0.0f, 0.8f));

        assertEquals(0.2f, paramB.getValue(), 1e-4f);
        assertEquals(8.0f, paramC.getValue(), 1e-4f);
        assertEquals(1, context.transactionLabels.size(), "cross-group targets must commit in one transaction");

        // Secondary host echoes must be suppressed without bouncing ParamA
        plugin.onParameterChanged(new ParameterValueEvent.On(paramB, 0.0f, 0.2f));
        plugin.onParameterChanged(new ParameterValueEvent.On(paramC, 0.0f, 8.0f));
        assertEquals(0.8f, paramA.getValue(), 1e-4f);
        assertEquals(1, context.transactionLabels.size());
    }

    private Set<String> storedIds() throws Exception {
        final ParameterSyncData data = readStored();
        return data == null ? Set.of() : data.synchronizedParameterIds();
    }

    /** Waits for the asynchronous save the dialog schedules on every change. */
    private boolean awaitStored(final java.util.function.Predicate<ParameterSyncData> condition) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            final ParameterSyncData data = readStored();
            if (data != null && condition.test(data)) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    private ParameterSyncData readStored() throws Exception {
        final String json = context.storage.content(
                new StoragePath(StorageRoot.STATE, "parameter-sync/" + sha256Hex("model-guid-1") + ".json"));
        return json == null ? null : ParameterSyncData.fromMap(Json.parseObject(json));
    }

    private static String sha256Hex(final String value) throws Exception {
        final byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(hash);
    }

    private static JButton findButton(final Container root, final String label) {
        for (final Component child : root.getComponents()) {
            if (child instanceof JButton button && label.equals(button.getText())) {
                return button;
            }
            if (child instanceof Container nested) {
                final JButton found = findButton(nested, label);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    // ── Test Support Stubs ──

    private static final class TestPluginContext implements PluginContext {
        final FakeActionRegistry actionRegistry = new FakeActionRegistry();
        final FakeContextMenuRegistry contextMenuRegistry = new FakeContextMenuRegistry();
        final RecordingUiHost uiHost = new RecordingUiHost();
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final DisposableScope disposableScope = new DisposableScope();
        final PluginLogger logger = NoopPluginLogger.INSTANCE;
        private CubismModel activeModel;
        private String activeParamId = "ParamA";

        final UiScheduler uiScheduler = FakeDirectUiScheduler.direct();

        final PluginLocalization localization = FakePluginContext.passThroughLocalization(Locale.ROOT);

        void setActiveModel(final CubismModel model) {
            this.activeModel = model;
        }

        void setActiveParameterId(final String id) {
            this.activeParamId = id;
        }

        @Override
        public PluginDescriptor descriptor() {
            return null;
        }

        @Override
        public PluginLogger logger() {
            return logger;
        }

        @Override
        public PluginPaths paths() {
            return null;
        }

        @Override
        public PluginLocalization localization() {
            return localization;
        }

        @Override
        public PluginStorage storage() {
            return storage;
        }

        @Override
        public List<PluginPermission> permissions() {
            return List.of();
        }

        @Override
        public EventBus eventBus() {
            return null;
        }

        @Override
        public ActionRegistry actions() {
            return actionRegistry;
        }

        @Override
        public MenuRegistry menus() {
            return null;
        }

        @Override
        public UiScheduler uiScheduler() {
            return uiScheduler;
        }

        @Override
        public DiagnosticReport diagnostics() {
            return null;
        }

        @Override
        public DisposableScope disposableScope() {
            return disposableScope;
        }

        @Override
        public CubismFacade cubism() {
            return new CubismFacade() {
                @Override
                public CubismRuntimeSnapshot runtime() {
                    return new CubismRuntimeSnapshot(
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            new SelectionSnapshot(
                                    activeParamId != null ? List.of(activeParamId) : List.of(),
                                    Optional.ofNullable(activeParamId),
                                    Optional.empty(),
                                    Optional.empty()),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of());
                }

                @Override
                public Optional<ProjectSnapshot> activeProject() {
                    return Optional.empty();
                }

                @Override
                public Optional<DocumentSnapshot> activeDocument() {
                    return Optional.empty();
                }

                @Override
                public Optional<ModelSnapshot> activeModel() {
                    return Optional.empty();
                }

                @Override
                public boolean isHostPresent() {
                    return true;
                }

                @Override
                public CubismModelAccess model() {
                    return new CubismModelAccess() {
                        @Override
                        public CubismModel active() {
                            if (activeModel == null) {
                                throw new IllegalStateException("no active model");
                            }
                            return activeModel;
                        }
                    };
                }

                @Override
                public AuthoringTransactionService authoringTransactions() {
                    return transactionService;
                }
            };
        }

        final List<String> transactionLabels = new ArrayList<>();
        AuthoringTransactionService transactionService = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                transactionLabels.add(options.label());
                try {
                    final T value = work.run();
                    return AuthoringTransactionResult.committed(
                            value,
                            new AuthoringTransactionReceipt(
                                    "tx-" + transactionLabels.size(),
                                    options.label(),
                                    dev.turboism.sdk.cubism.history.HistorySnapshot.unavailable(),
                                    dev.turboism.sdk.cubism.history.HistorySnapshot.unavailable(),
                                    Optional.of("hist-" + transactionLabels.size())));
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
            }
        };

        @Override
        public PluginServiceDirectory services() {
            return PluginServices.builder()
                    .supply(ContextMenuRegistry.class, () -> contextMenuRegistry)
                    .supply(UiHostCapabilityService.class, () -> uiHost)
                    .build();
        }
    }

    private static final class FakeActionRegistry implements ActionRegistry {
        final Map<String, Action> actions = new HashMap<>();

        @Override
        public Registration register(final String id, final Action action) {
            actions.put(id, action);
            return () -> actions.remove(id);
        }
    }

    private static final class FakeContextMenuRegistry implements ContextMenuRegistry {
        final List<ContextMenuContribution> contributions = new ArrayList<>();

        @Override
        public Registration contribute(final ContextMenuContribution contribution) {
            contributions.add(contribution);
            return () -> contributions.remove(contribution);
        }
    }

    private static final class FakeActionContext implements ActionRegistry.ActionContext {
        private final ContextMenuSelection selection;

        FakeActionContext(final ContextMenuSelection selection) {
            this.selection = selection;
        }

        @Override
        public Optional<ContextMenuSelection> contextMenuSelection() {
            return Optional.ofNullable(selection);
        }
    }

    private static final class TestModel implements CubismModel {
        private final String guid;
        private final Map<String, Parameter> params = new LinkedHashMap<>();

        TestModel(final String guid) {
            this.guid = guid;
        }

        void addParameter(final Parameter p) {
            params.put(p.id().value(), p);
        }

        @Override
        public ModelId id() {
            return new ModelId(guid);
        }

        @Override
        public String name() {
            return "TestModel";
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return new ArrayList<>(params.values());
                }

                @Override
                public Parameter find(final ParameterId id) {
                    final Parameter p = params.get(id.value());
                    if (p == null) throw new NoSuchElementException(id.value());
                    return p;
                }

                @Override
                public Optional<Parameter> findById(final ParameterId id) {
                    return Optional.ofNullable(params.get(id.value()));
                }

                @Override
                public Optional<Parameter> findById(final String id) {
                    return Optional.ofNullable(params.get(id));
                }
            };
        }

        @Override
        public Parts parts() {
            return null;
        }

        @Override
        public Drawables drawables() {
            return null;
        }

        @Override
        public Deformers deformers() {
            return null;
        }

        @Override
        public Glues glues() {
            return null;
        }

        @Override
        public void update() {}
    }

    private static class TestParameter implements Parameter {
        private final String id;
        private final float min;
        private final float max;
        private float value;
        private boolean stale;

        TestParameter(final String id, final float min, final float max, final float initial) {
            this.id = id;
            this.min = min;
            this.max = max;
            this.value = initial;
        }

        void markStale() {
            this.stale = true;
        }

        @Override
        public ParameterId id() {
            return new ParameterId(id);
        }

        @Override
        public float getValue() {
            if (stale) {
                throw new IllegalStateException("Stale parameter handle: " + id);
            }
            return value;
        }

        @Override
        public void setValue(final float value) {
            if (stale) {
                throw new IllegalStateException("Stale parameter handle: " + id);
            }
            this.value = value;
        }

        @Override
        public float getMinimumValue() {
            return min;
        }

        @Override
        public float getMaximumValue() {
            return max;
        }

        @Override
        public float getDefaultValue() {
            return min;
        }
    }
}
