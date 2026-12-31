package dev.turboism.plugin.parameterlock;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.parameterlock.model.ParameterLockData;
import dev.turboism.plugin.parameterlock.storage.ParameterLockStorage;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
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
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.NativeLabelColorState;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.appearance.PaletteEntryState;
import dev.turboism.sdk.ui.appearance.PaletteRowAction;
import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconAvailability;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry.PaletteToolbarContribution;
import dev.turboism.test.concurrent.Await;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ParameterLockPluginTest {

    private FakePluginContext context;
    private ParameterLockPlugin plugin;
    private FakeModel modelA;
    private FakeModel modelB;

    @BeforeEach
    void setUp() throws Exception {
        context = new FakePluginContext();
        modelA = new FakeModel("guid-model-a", List.of("PARAM_ANGLE_X", "PARAM_ANGLE_Y", "PARAM_EYE_L_OPEN"));
        modelB = new FakeModel("guid-model-b", List.of("PARAM_ANGLE_X", "PARAM_BODY_ANGLE_Z"));
        context.activeModel = modelA;

        plugin = new ParameterLockPlugin();
        plugin.init(context);
        plugin.enable();
        Await.condition(plugin::isFullyDecorated);
    }

    @AfterEach
    void tearDown() {
        if (plugin != null) {
            plugin.shutdown();
        }
    }

    @Test
    void pluginJsonDeclaresEveryPermissionTheCodeTouches() throws Exception {
        final String json;
        try (InputStream in = getClass().getResourceAsStream("/META-INF/turboism/plugin.json")) {
            assertNotNull(in, "plugin.json resource must be present");
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        final List<String> requiredPermissions = List.of(
                "turboism.ui.appearance.modify",
                "turboism.cubism.project.read",
                "turboism.cubism.model.read",
                "turboism.cubism.model.observe",
                "turboism.cubism.model.intercept",
                "turboism.event.subscribe",
                "turboism.file.read",
                "turboism.file.write");
        for (final String perm : requiredPermissions) {
            assertTrue(json.contains("\"" + perm + "\""), "plugin.json must declare permission: " + perm);
        }
        assertFalse(
                json.contains("\"turboism.ui.toolbar.palette.contribute\""),
                "plugin.json must not declare unused toolbar permission");
        assertTrue(json.contains("\"dev.turboism.plugin.parameter-lock\""));
        assertTrue(json.contains("\"dev.turboism.plugin.parameterlock.ParameterLockPlugin\""));
    }

    @Test
    void lockingBlocksMutationAndUnlockingAllows() {
        final FakeParameter param = modelA.findParam("PARAM_ANGLE_X");
        param.setValue(10.0f);

        // Before locking, ParameterValueEvent.Before passes through the new value
        assertEquals(20.0f, dispatchBeforeSet(context, param, 20.0f));

        // Lock the parameter
        plugin.lockState().setLocked(modelA.id().value(), "PARAM_ANGLE_X", true);
        assertTrue(plugin.isParameterLocked(modelA.id().value(), "PARAM_ANGLE_X"));

        // When locked, ParameterValueEvent.Before replaces with the existing value (10.0f), suppressing mutation
        assertEquals(10.0f, dispatchBeforeSet(context, param, 20.0f));
        assertEquals(10.0f, dispatchBeforeSet(context, param, -5.0f));

        // Unlock the parameter
        plugin.lockState().setLocked(modelA.id().value(), "PARAM_ANGLE_X", false);
        assertFalse(plugin.isParameterLocked(modelA.id().value(), "PARAM_ANGLE_X"));

        // When unlocked, ParameterValueEvent.Before passes through the new value again
        assertEquals(25.0f, dispatchBeforeSet(context, param, 25.0f));
    }

    @Test
    void crossModelIsolation() throws Exception {
        final FakeParameter paramA = modelA.findParam("PARAM_ANGLE_X");
        paramA.setValue(5.0f);
        final FakeParameter paramB = modelB.findParam("PARAM_ANGLE_X");
        paramB.setValue(50.0f);

        // Lock PARAM_ANGLE_X on Model A only
        plugin.lockState().setLocked(modelA.id().value(), "PARAM_ANGLE_X", true);

        // Model A is active: mutation blocked
        context.activeModel = modelA;
        assertEquals(5.0f, dispatchBeforeSet(context, paramA, 15.0f));

        // Switch to Model B: PARAM_ANGLE_X on Model B is NOT locked, mutation allowed!
        context.activeModel = modelB;
        publishModelFileEvent(context, ProjectFileOperationType.OPEN);
        Await.condition(() -> plugin.lockState().hasLoaded(modelB.id().value())
                && modelB.findParam("PARAM_BODY_ANGLE_Z").paletteEntry.currentAction != null);
        assertEquals(75.0f, dispatchBeforeSet(context, paramB, 75.0f));

        // Verify Model A lock did not leak to Model B
        assertFalse(plugin.isParameterLocked(modelB.id().value(), "PARAM_ANGLE_X"));
        assertTrue(plugin.isParameterLocked(modelA.id().value(), "PARAM_ANGLE_X"));
    }

    @Test
    void disableClearsActiveEnforcementWhilePreservingStorage() throws Exception {
        final FakeParameter param = modelA.findParam("PARAM_ANGLE_X");
        param.setValue(12.0f);

        // Lock and save
        plugin.lockState().setLocked(modelA.id().value(), "PARAM_ANGLE_X", true);
        final ParameterLockData data = ParameterLockData.of(modelA.id().value(), Set.of("PARAM_ANGLE_X"));
        plugin.storage().save(data).toCompletableFuture().get(5, TimeUnit.SECONDS);

        // Mutation blocked while enabled
        assertEquals(12.0f, dispatchBeforeSet(context, param, 99.0f));

        // Disable plugin
        plugin.disable();

        // While disabled, enforcement is cleared, mutation is allowed
        assertEquals(99.0f, dispatchBeforeSet(context, param, 99.0f));

        // Verify file in storage is preserved!
        final StoragePath storagePath =
                ParameterLockStorage.storagePathFor(modelA.id().value());
        assertNotNull(context.storage.content(storagePath));

        // Re-enable plugin
        plugin.enable();

        // Wait for preload/storage load
        Await.condition(() -> plugin.lockState().hasLoaded(modelA.id().value())
                && plugin.isParameterLocked(modelA.id().value(), "PARAM_ANGLE_X"));

        // Active lock restored from storage, mutation blocked again!
        assertEquals(12.0f, dispatchBeforeSet(context, param, 88.0f));
    }

    @Test
    void crossSessionRestoreInNewPluginInstance() throws Exception {
        // Plugin 1 locks parameters and saves
        final String guid = modelA.id().value();
        final ParameterLockData data = ParameterLockData.of(guid, Set.of("PARAM_ANGLE_X", "PARAM_ANGLE_Y"));
        plugin.storage().save(data).toCompletableFuture().get(5, TimeUnit.SECONDS);
        plugin.shutdown();

        // Plugin 2 starts with same storage
        final ParameterLockPlugin plugin2 = new ParameterLockPlugin();
        try {
            plugin2.init(context);
            plugin2.enable();

            // Wait for async load
            Await.condition(() -> plugin2.lockState().hasLoaded(guid)
                    && plugin2.isParameterLocked(guid, "PARAM_ANGLE_X")
                    && plugin2.isParameterLocked(guid, "PARAM_ANGLE_Y"));

            assertTrue(plugin2.isParameterLocked(guid, "PARAM_ANGLE_X"));
            assertTrue(plugin2.isParameterLocked(guid, "PARAM_ANGLE_Y"));
            assertFalse(plugin2.isParameterLocked(guid, "PARAM_EYE_L_OPEN"));

            final FakeParameter paramX = modelA.findParam("PARAM_ANGLE_X");
            paramX.setValue(0.0f);
            assertEquals(0.0f, dispatchBeforeSet(context, paramX, 1.0f));
        } finally {
            plugin2.shutdown();
        }
    }

    @Test
    void unknownOrDeletedParametersSafelyIgnoredOnLoad() throws Exception {
        final String guid = modelA.id().value();
        // Storage contains PARAM_ANGLE_X (valid) and PARAM_NONEXISTENT (deleted/unknown)
        final ParameterLockData data = ParameterLockData.of(guid, Set.of("PARAM_ANGLE_X", "PARAM_NONEXISTENT"));
        plugin.storage().save(data).toCompletableFuture().get(5, TimeUnit.SECONDS);

        // Re-enable to trigger filtered preload
        plugin.disable();
        plugin.enable();
        Await.condition(() -> plugin.lockState().hasLoaded(guid) && plugin.isParameterLocked(guid, "PARAM_ANGLE_X"));

        assertTrue(plugin.isParameterLocked(guid, "PARAM_ANGLE_X"));
        // PARAM_NONEXISTENT was filtered out and safely ignored
        assertFalse(plugin.isParameterLocked(guid, "PARAM_NONEXISTENT"));
    }

    @Test
    void contextMenuAndRowRegistrations() {
        final FakeContextMenuRegistry contextMenuRegistry = context.contextMenuRegistry;
        assertEquals(0, contextMenuRegistry.contributions.size());

        // Toolbar contribution removed per user specification
        final FakePaletteToolbarRegistry toolbarRegistry = context.paletteToolbarRegistry;
        assertEquals(0, toolbarRegistry.contributions.size());

        // Parameter rows have registered leading actions
        assertFalse(plugin.activeRowRegistrations().isEmpty());
    }

    @Test
    void unlockedParametersAreNotFrozenWhileLoadIsInFlight() throws Exception {
        final FakeModel modelC = new FakeModel("guid-model-c", List.of("PARAM_C", "PARAM_LOCKED"));
        final FakeParameter paramC = modelC.findParam("PARAM_C");
        final FakeParameter paramLocked = modelC.findParam("PARAM_LOCKED");
        paramC.setValue(3.14f);
        paramLocked.setValue(1.25f);

        final StoragePath path = ParameterLockStorage.storagePathFor("guid-model-c");
        context.storage.seed(
                path,
                Json.stringify(ParameterLockData.of("guid-model-c", Set.of("PARAM_LOCKED"))
                        .toMap()));
        final CompletableFuture<Void> gate = new CompletableFuture<>();
        context.storage.setReadGate(gate);

        context.activeModel = modelC;
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true);
        // While load is still in flight, unlocked parameters must NOT be frozen.
        assertEquals(9.99f, dispatchBeforeSet(context, paramC, 9.99f));

        // Once the preload finishes, persisted locked parameters are enforced.
        gate.complete(null);
        awaitCondition(() -> plugin.lockState().hasLoaded("guid-model-c"));
        assertEquals(1.25f, dispatchBeforeSet(context, paramLocked, 4.5f));
        assertEquals(9.99f, dispatchBeforeSet(context, paramC, 9.99f));
    }

    @Test
    void preloadOnModelOpenProtectsLockedParameterBeforeReturning() {
        final FakeModel modelD = new FakeModel("guid-model-d", List.of("PARAM_LOCKED", "PARAM_FREE"));
        final FakeParameter locked = modelD.findParam("PARAM_LOCKED");
        final FakeParameter free = modelD.findParam("PARAM_FREE");
        locked.setValue(2.0f);
        free.setValue(0.5f);

        final StoragePath path = ParameterLockStorage.storagePathFor("guid-model-d");
        context.storage.seed(
                path,
                Json.stringify(ParameterLockData.of("guid-model-d", Set.of("PARAM_LOCKED"))
                        .toMap()));

        context.activeModel = modelD;
        publishModelFileEvent(context, ProjectFileOperationType.OPEN);

        // Bounded preload runs before model-open handling returns (off-EDT), so locked parameter is already protected.
        assertTrue(plugin.lockState().hasLoaded("guid-model-d"));
        assertEquals(2.0f, dispatchBeforeSet(context, locked, 8.0f));
        assertEquals(8.0f, dispatchBeforeSet(context, free, 8.0f));
        assertEquals(
                "row.action.unlock_parameter",
                ((FakePaletteEntry) locked.ui().parameterPaletteEntry().orElseThrow()).currentAction.tooltip());
        final java.util.Properties bundle = new java.util.Properties();
        try (var stream =
                ParameterLockPlugin.class.getResourceAsStream("/META-INF/turboism/i18n/messages.properties")) {
            assertNotNull(stream);
            bundle.load(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        assertTrue(
                bundle.getProperty("row.action.unlock_parameter", "")
                        .toLowerCase(java.util.Locale.ROOT)
                        .contains("workspace-local"),
                "locked parameter tooltip in messages.properties must clearly indicate workspace-local scope");
    }

    @Test
    void saveAsCopiesWithSameModelGuidHaveIndependentLockScopes() throws Exception {
        final String sharedGuid = "shared-model-guid";
        final FakeModel model = new FakeModel(sharedGuid, List.of("PARAM_X", "PARAM_Y"));
        final java.nio.file.Path fileA = java.nio.file.Path.of("models/character_v1.cmo3");
        final java.nio.file.Path fileB = java.nio.file.Path.of("models/character_v2.cmo3");
        final DocumentSnapshot docA = new DocumentSnapshot(
                "doc-shared",
                "character_v1.cmo3",
                "character_v1.cmo3",
                Optional.of(fileA),
                Optional.empty(),
                dev.turboism.sdk.cubism.DocumentKind.MODEL,
                Optional.of("content-shared"),
                Optional.empty());
        final DocumentSnapshot docB = new DocumentSnapshot(
                "doc-shared",
                "character_v2.cmo3",
                "character_v2.cmo3",
                Optional.of(fileB),
                Optional.empty(),
                dev.turboism.sdk.cubism.DocumentKind.MODEL,
                Optional.of("content-shared"),
                Optional.empty());

        final String scopeA = ParameterLockStorage.scopeKeyFor(docA, sharedGuid);
        final String scopeB = ParameterLockStorage.scopeKeyFor(docB, sharedGuid);
        assertNotEquals(scopeA, scopeB);

        // Open v1 and lock PARAM_X.
        context.activeModel = model;
        context.activeDocumentSnapshot = docA;
        publishModelFileEvent(context, ProjectFileOperationType.OPEN);
        awaitCondition(() -> plugin.lockState().hasLoaded(scopeA));
        plugin.handleParameterClick(model, "PARAM_X");
        assertTrue(plugin.isParameterLocked(scopeA, "PARAM_X"));

        // Save As to v2 (same modelGuid, different filePath) -> PARAM_X must NOT be locked in v2.
        context.activeDocumentSnapshot = docB;
        plugin.checkActivationOnce();
        awaitCondition(() -> plugin.lockState().hasLoaded(scopeB));
        assertFalse(plugin.isParameterLocked(scopeB, "PARAM_X"));
        assertFalse(((FakePaletteEntry)
                        model.findParam("PARAM_X").ui().parameterPaletteEntry().orElseThrow())
                .currentAction.editingDisabled());

        // Lock PARAM_Y in v2 -> v1's lock set remains untouched.
        plugin.handleParameterClick(model, "PARAM_Y");
        assertTrue(plugin.isParameterLocked(scopeB, "PARAM_Y"));
        assertTrue(plugin.isParameterLocked(scopeA, "PARAM_X"));
        assertFalse(plugin.isParameterLocked(scopeA, "PARAM_Y"));
    }

    @Test
    void diskHasBUserLocksABeforeLoadFinishesThenSavesBothAB() throws Exception {
        final String guid = "model-merge-test";
        final FakeModel modelMerge = new FakeModel(guid, List.of("PARAM_A", "PARAM_B"));
        final StoragePath path = ParameterLockStorage.storagePathFor(guid);

        // Pre-populate disk storage with PARAM_B
        final ParameterLockData diskData = ParameterLockData.of(guid, Set.of("PARAM_B"));
        context.storage.seed(path, Json.stringify(diskData.toMap()));

        // User switches to this model
        context.activeModel = modelMerge;
        // User locks PARAM_A immediately before load finishes
        plugin.lockState().setLocked(guid, "PARAM_A", true);

        // Trigger load
        publishModelFileEvent(context, ProjectFileOperationType.OPEN);
        Await.condition(() -> plugin.lockState().hasLoaded(guid) && plugin.isParameterLocked(guid, "PARAM_B"));

        // Now trigger save
        final ParameterLockData merged =
                ParameterLockData.of(guid, plugin.lockState().getLockedParameters(guid));
        plugin.storage().save(merged).toCompletableFuture().get(5, TimeUnit.SECONDS);

        // Verify in-memory state has BOTH PARAM_A and PARAM_B!
        assertTrue(plugin.isParameterLocked(guid, "PARAM_A"));
        assertTrue(plugin.isParameterLocked(guid, "PARAM_B"));

        // Verify disk storage has BOTH PARAM_A and PARAM_B!
        final ParameterLockData savedDisk =
                plugin.storage().load(guid).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(Set.of("PARAM_A", "PARAM_B"), savedDisk.lockedParameterIds());
    }

    @Test
    void nativeLockIconAvailabilityReportsAvailable() {
        final UiIconAvailability availability = plugin.lockIconAvailability();
        assertEquals(UiIconAvailability.AVAILABLE, availability);
    }

    @Test
    void lockAcceptedBeforeDisableFinishesSavingBeforeReenableLoads() throws Exception {
        final String guid = modelB.id().value();
        context.activeModel = modelB;
        final StoragePath path = ParameterLockStorage.storagePathFor(guid);
        context.storage.seed(
                path,
                Json.stringify(
                        ParameterLockData.of(guid, Set.of("PARAM_ANGLE_X")).toMap()));
        final CompletableFuture<Void> gate = new CompletableFuture<>();
        context.storage.setReadGate(gate);
        context.storage.setReadStarted(new java.util.concurrent.CountDownLatch(1));
        plugin.handleParameterClick(context.activeModel, "PARAM_BODY_ANGLE_Z");
        assertTrue(context.storage.readStarted().await(2, TimeUnit.SECONDS));
        plugin.disable();
        plugin.enable();
        gate.complete(null);
        awaitCondition(() -> plugin.lockState().hasLoaded(guid));
        assertTrue(plugin.isParameterLocked(guid, "PARAM_BODY_ANGLE_Z"));
        assertTrue(plugin.isParameterLocked(guid, "PARAM_ANGLE_X"));
        assertEquals(
                Set.of("PARAM_BODY_ANGLE_Z", "PARAM_ANGLE_X"),
                plugin.storage()
                        .load(guid)
                        .toCompletableFuture()
                        .get(2, TimeUnit.SECONDS)
                        .lockedParameterIds());
    }

    @Test
    void immediateShutdownDrainsAcceptedActionPersistence() throws Exception {
        final String guid = modelB.id().value();
        context.activeModel = modelB;
        plugin.handleParameterClick(context.activeModel, "PARAM_BODY_ANGLE_Z");
        plugin.shutdown();
        final String json = context.storage.content(ParameterLockStorage.storagePathFor(guid));
        assertNotNull(json);
        assertEquals(
                Set.of("PARAM_BODY_ANGLE_Z"),
                ParameterLockData.fromMap(Json.parseObject(json)).lockedParameterIds());
    }

    // ── Meaningful New Tests ──

    @Test
    void parameterRowClickOnlyAffectsItselfAndIgnoresGlobalSelection() {
        final String guid = modelA.id().value();
        final FakeParameter paramX = modelA.findParam("PARAM_ANGLE_X");
        final FakeParameter paramY = modelA.findParam("PARAM_ANGLE_Y");

        // Set global selection pointing to PARAM_ANGLE_Y
        context.selectionSnapshot = new SelectionSnapshot(
                List.of("PARAM_ANGLE_Y"), Optional.of("PARAM_ANGLE_Y"), Optional.empty(), Optional.empty());

        assertNotNull(paramX.paletteEntry.currentAction);
        assertEquals(PaletteRowAction.State.UNLOCKED, paramX.paletteEntry.currentAction.state());
        assertFalse(plugin.isParameterLocked(guid, "PARAM_ANGLE_X"));
        assertFalse(plugin.isParameterLocked(guid, "PARAM_ANGLE_Y"));

        // Click PARAM_ANGLE_X row action
        paramX.paletteEntry.currentAction.onClick().run();

        // Exactly PARAM_ANGLE_X is locked; PARAM_ANGLE_Y remains untouched
        assertTrue(plugin.isParameterLocked(guid, "PARAM_ANGLE_X"));
        assertFalse(plugin.isParameterLocked(guid, "PARAM_ANGLE_Y"));
        assertEquals(PaletteRowAction.State.LOCKED, paramX.paletteEntry.currentAction.state());
        assertTrue(paramX.paletteEntry.currentAction.editingDisabled());
        assertEquals(PaletteRowAction.State.UNLOCKED, paramY.paletteEntry.currentAction.state());
        assertFalse(paramY.paletteEntry.currentAction.editingDisabled());

        // Click PARAM_ANGLE_X row action again to unlock
        paramX.paletteEntry.currentAction.onClick().run();
        assertFalse(plugin.isParameterLocked(guid, "PARAM_ANGLE_X"));
        assertEquals(PaletteRowAction.State.UNLOCKED, paramX.paletteEntry.currentAction.state());
    }

    @Test
    void groupRecursiveAllChildrenAndMixedTransitions() {
        final String guid = "guid-hierarchy-model";
        final FakeParameterGroup childGroup =
                new FakeParameterGroup("group_child", List.of("PARAM_CHILD_1", "PARAM_CHILD_2"), List.of());
        final FakeParameterGroup rootGroup =
                new FakeParameterGroup("group_root", List.of("PARAM_ROOT_1"), List.of("group_child"));

        final FakeModel hierarchyModel = new FakeModel(
                guid, List.of("PARAM_ROOT_1", "PARAM_CHILD_1", "PARAM_CHILD_2"), List.of(rootGroup, childGroup));

        context.activeModel = hierarchyModel;
        plugin.refreshDecorations(hierarchyModel);

        final FakeParameter paramRoot = hierarchyModel.findParam("PARAM_ROOT_1");
        final FakeParameter paramC1 = hierarchyModel.findParam("PARAM_CHILD_1");
        final FakeParameter paramC2 = hierarchyModel.findParam("PARAM_CHILD_2");

        // Initial state: all UNLOCKED
        assertEquals(PaletteRowAction.State.UNLOCKED, rootGroup.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.UNLOCKED, childGroup.paletteEntry.currentAction.state());

        // 1. Lock a single child parameter directly
        paramC1.paletteEntry.currentAction.onClick().run();
        assertTrue(plugin.isParameterLocked(guid, "PARAM_CHILD_1"));
        assertFalse(plugin.isParameterLocked(guid, "PARAM_CHILD_2"));
        assertFalse(plugin.isParameterLocked(guid, "PARAM_ROOT_1"));

        // Both childGroup and rootGroup transition to MIXED
        assertEquals(PaletteRowAction.State.MIXED, childGroup.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.MIXED, rootGroup.paletteEntry.currentAction.state());

        // 2. Click childGroup row action while MIXED -> locks all in childGroup
        childGroup.paletteEntry.currentAction.onClick().run();
        assertTrue(plugin.isParameterLocked(guid, "PARAM_CHILD_1"));
        assertTrue(plugin.isParameterLocked(guid, "PARAM_CHILD_2"));
        assertFalse(plugin.isParameterLocked(guid, "PARAM_ROOT_1"));

        // childGroup is fully LOCKED; rootGroup is still MIXED (2 of 3 locked)
        assertEquals(PaletteRowAction.State.LOCKED, childGroup.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.MIXED, rootGroup.paletteEntry.currentAction.state());

        // 3. Click rootGroup row action while MIXED -> locks ALL descendants
        rootGroup.paletteEntry.currentAction.onClick().run();
        assertTrue(plugin.isParameterLocked(guid, "PARAM_ROOT_1"));
        assertTrue(plugin.isParameterLocked(guid, "PARAM_CHILD_1"));
        assertTrue(plugin.isParameterLocked(guid, "PARAM_CHILD_2"));

        assertEquals(PaletteRowAction.State.LOCKED, rootGroup.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.LOCKED, childGroup.paletteEntry.currentAction.state());

        // 4. Click rootGroup row action while fully LOCKED -> unlocks ALL descendants
        rootGroup.paletteEntry.currentAction.onClick().run();
        assertFalse(plugin.isParameterLocked(guid, "PARAM_ROOT_1"));
        assertFalse(plugin.isParameterLocked(guid, "PARAM_CHILD_1"));
        assertFalse(plugin.isParameterLocked(guid, "PARAM_CHILD_2"));

        assertEquals(PaletteRowAction.State.UNLOCKED, rootGroup.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.UNLOCKED, childGroup.paletteEntry.currentAction.state());
    }

    @Test
    void groupCyclePreventionDoesNotInfiniteLoop() {
        final String guid = "guid-cycle-model";
        // Group A points to Group B; Group B points back to Group A (cycle!)
        final FakeParameterGroup groupA = new FakeParameterGroup("group_a", List.of("PARAM_A"), List.of("group_b"));
        final FakeParameterGroup groupB = new FakeParameterGroup("group_b", List.of("PARAM_B"), List.of("group_a"));

        final FakeModel cycleModel = new FakeModel(guid, List.of("PARAM_A", "PARAM_B"), List.of(groupA, groupB));

        // Descendant collection must safely terminate and collect both without StackOverflowError
        final Set<String> descendantsA =
                ParameterLockPlugin.collectDescendantParameterIds(cycleModel, new ParameterGroupId("group_a"));
        assertEquals(Set.of("PARAM_A", "PARAM_B"), descendantsA);

        context.activeModel = cycleModel;
        plugin.refreshDecorations(cycleModel);

        // Click Group A row action -> locks both
        groupA.paletteEntry.currentAction.onClick().run();
        assertTrue(plugin.isParameterLocked(guid, "PARAM_A"));
        assertTrue(plugin.isParameterLocked(guid, "PARAM_B"));
        assertEquals(PaletteRowAction.State.LOCKED, groupA.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.LOCKED, groupB.paletteEntry.currentAction.state());
    }

    @Test
    void emptyGroupDoesNotFalselyLock() {
        final String guid = "guid-empty-group-model";
        final FakeParameterGroup emptyGroup = new FakeParameterGroup("group_empty", List.of(), List.of());
        final FakeModel emptyGroupModel = new FakeModel(guid, List.of(), List.of(emptyGroup));

        context.activeModel = emptyGroupModel;
        plugin.refreshDecorations(emptyGroupModel);

        assertNotNull(emptyGroup.paletteEntry.currentAction);
        assertEquals(PaletteRowAction.State.UNLOCKED, emptyGroup.paletteEntry.currentAction.state());
        assertEquals("row.action.empty_group", emptyGroup.paletteEntry.currentAction.tooltip());

        // Click empty group row action
        emptyGroup.paletteEntry.currentAction.onClick().run();

        // Nothing locked, state remains UNLOCKED
        assertTrue(plugin.lockState().getLockedParameters(guid).isEmpty());
        assertEquals(PaletteRowAction.State.UNLOCKED, emptyGroup.paletteEntry.currentAction.state());
    }

    @Test
    void childParameterChangeUpdatesParentGroupState() {
        final String guid = "guid-parent-update-model";
        final FakeParameterGroup group = new FakeParameterGroup("group_p", List.of("PARAM_1", "PARAM_2"), List.of());
        final FakeModel model = new FakeModel(guid, List.of("PARAM_1", "PARAM_2"), List.of(group));

        context.activeModel = model;
        plugin.refreshDecorations(model);

        final FakeParameter p1 = model.findParam("PARAM_1");
        final FakeParameter p2 = model.findParam("PARAM_2");

        assertEquals(PaletteRowAction.State.UNLOCKED, group.paletteEntry.currentAction.state());

        // Toggle P1 -> group becomes MIXED
        p1.paletteEntry.currentAction.onClick().run();
        assertEquals(PaletteRowAction.State.MIXED, group.paletteEntry.currentAction.state());

        // Toggle P2 -> group becomes LOCKED
        p2.paletteEntry.currentAction.onClick().run();
        assertEquals(PaletteRowAction.State.LOCKED, group.paletteEntry.currentAction.state());

        // Toggle P1 back -> group becomes MIXED
        p1.paletteEntry.currentAction.onClick().run();
        assertEquals(PaletteRowAction.State.MIXED, group.paletteEntry.currentAction.state());

        // Toggle P2 back -> group becomes UNLOCKED
        p2.paletteEntry.currentAction.onClick().run();
        assertEquals(PaletteRowAction.State.UNLOCKED, group.paletteEntry.currentAction.state());
    }

    @Test
    void persistenceRestoresRowActionStates() throws Exception {
        final String guid = "guid-persist-row-model";
        final FakeParameterGroup group =
                new FakeParameterGroup("group_persisted", List.of("PARAM_P1", "PARAM_P2"), List.of());
        final FakeModel persistModel = new FakeModel(guid, List.of("PARAM_P1", "PARAM_P2"), List.of(group));

        // Pre-populate storage with PARAM_P1 locked
        final ParameterLockData diskData = ParameterLockData.of(guid, Set.of("PARAM_P1"));
        final StoragePath storagePath = ParameterLockStorage.storagePathFor(guid);
        context.storage.seed(storagePath, Json.stringify(diskData.toMap()));

        // Switch to this model and reload
        context.activeModel = persistModel;
        publishModelFileEvent(context, ProjectFileOperationType.OPEN);

        final FakeParameter p1 = persistModel.findParam("PARAM_P1");
        final FakeParameter p2 = persistModel.findParam("PARAM_P2");

        Await.condition(() -> plugin.isParameterLocked(guid, "PARAM_P1")
                && p1.paletteEntry.currentAction != null
                && p1.paletteEntry.currentAction.state() == PaletteRowAction.State.LOCKED
                && p2.paletteEntry.currentAction != null
                && group.paletteEntry.currentAction != null
                && group.paletteEntry.currentAction.state() == PaletteRowAction.State.MIXED);

        assertTrue(plugin.isParameterLocked(guid, "PARAM_P1"));
        assertFalse(plugin.isParameterLocked(guid, "PARAM_P2"));

        assertNotNull(p1.paletteEntry.currentAction);
        assertNotNull(p2.paletteEntry.currentAction);
        assertNotNull(group.paletteEntry.currentAction);

        assertEquals(PaletteRowAction.State.LOCKED, p1.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.UNLOCKED, p2.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.MIXED, group.paletteEntry.currentAction.state());
    }

    @Test
    void disableClearsRowDecorations() throws Exception {
        assertFalse(plugin.activeRowRegistrations().isEmpty());
        final FakeParameter paramX = modelA.findParam("PARAM_ANGLE_X");
        assertNotNull(paramX.paletteEntry.currentAction);
        assertFalse(paramX.paletteEntry.closed);

        // Disable plugin
        plugin.disable();

        // Active registrations cleared and entries closed
        assertTrue(plugin.activeRowRegistrations().isEmpty());
        assertNull(paramX.paletteEntry.currentAction);
        assertTrue(paramX.paletteEntry.closed);

        // Re-enable restores decorations
        plugin.enable();
        Await.condition(() -> paramX.paletteEntry.currentAction != null && !paramX.paletteEntry.closed);
        assertNotNull(paramX.paletteEntry.currentAction);
        assertFalse(paramX.paletteEntry.closed);
    }

    @Test
    void modelTabSwitchingUpdatesRowDecorations() throws Exception {
        // Initially Model A is active
        assertTrue(plugin.isFullyDecorated());
        assertNotNull(modelA.findParam("PARAM_ANGLE_X").paletteEntry.currentAction);

        // Switch tab to Model B
        context.activeModel = modelB;
        plugin.checkActivation();
        Await.condition(() -> modelB.findParam("PARAM_BODY_ANGLE_Z").paletteEntry.currentAction != null
                && modelA.findParam("PARAM_ANGLE_X").paletteEntry.currentAction == null);

        // Model A's old decorations closed
        assertNull(modelA.findParam("PARAM_ANGLE_X").paletteEntry.currentAction);
        // Model B is now decorated
        assertNotNull(modelB.findParam("PARAM_BODY_ANGLE_Z").paletteEntry.currentAction);

        // Switch back to Model A
        context.activeModel = modelA;
        plugin.checkActivation();
        Await.condition(() -> modelA.findParam("PARAM_ANGLE_X").paletteEntry.currentAction != null
                && modelB.findParam("PARAM_BODY_ANGLE_Z").paletteEntry.currentAction == null);

        assertNull(modelB.findParam("PARAM_BODY_ANGLE_Z").paletteEntry.currentAction);
        assertNotNull(modelA.findParam("PARAM_ANGLE_X").paletteEntry.currentAction);
    }

    @Test
    void clonedGuidDifferentDocumentTriggersReactivation() throws Exception {
        final String sharedGuid = "guid-shared-copy";
        final FakeModel copy1 = new FakeModel(sharedGuid, List.of("PARAM_X"));
        final FakeModel copy2 = new FakeModel(sharedGuid, List.of("PARAM_X"));

        context.activeDocumentSnapshot = new DocumentSnapshot(
                "doc-tab-1",
                "ModelCopy1",
                "model1.cmo3",
                Optional.empty(),
                Optional.empty(),
                dev.turboism.sdk.cubism.DocumentKind.MODEL,
                Optional.of("content-1"),
                Optional.empty());
        context.activeModel = copy1;
        plugin.checkActivation();
        Await.condition(() -> copy1.findParam("PARAM_X").paletteEntry.currentAction != null);

        assertNotNull(copy1.findParam("PARAM_X").paletteEntry.currentAction);
        final var key1 = plugin.currentActivationKey();
        assertNotNull(key1);
        assertEquals("doc-tab-1", key1.documentId());

        // Now switch to copy 2 in a different tab/document with the same model GUID
        context.activeDocumentSnapshot = new DocumentSnapshot(
                "doc-tab-2",
                "ModelCopy2",
                "model2.cmo3",
                Optional.empty(),
                Optional.empty(),
                dev.turboism.sdk.cubism.DocumentKind.MODEL,
                Optional.of("content-2"),
                Optional.empty());
        context.activeModel = copy2;
        plugin.checkActivation();
        Await.condition(() -> copy2.findParam("PARAM_X").paletteEntry.currentAction != null
                && copy1.findParam("PARAM_X").paletteEntry.currentAction == null);

        assertNull(copy1.findParam("PARAM_X").paletteEntry.currentAction);
        assertNotNull(copy2.findParam("PARAM_X").paletteEntry.currentAction);
        final var key2 = plugin.currentActivationKey();
        assertNotNull(key2);
        assertEquals("doc-tab-2", key2.documentId());
        assertNotEquals(key1, key2);
    }

    @Test
    void viewScopeNotReadyInitialRetrySucceeds() throws Exception {
        final FakeModel newModel = new FakeModel("guid-scope-retry", List.of("PARAM_S1"));
        final FakeParameter p = newModel.findParam("PARAM_S1");
        p.viewScopeReady = false; // Initially viewscope not ready!

        // Keep the background load's UI continuation on this thread, like the real EDT.
        final java.util.concurrent.BlockingQueue<Runnable> uiWork = new java.util.concurrent.LinkedBlockingQueue<>();
        final UiScheduler scheduler = context.uiScheduler;
        context.uiScheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                uiWork.add(work);
                return () -> uiWork.remove(work);
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final java.time.Duration delay) {
                return scheduler.runOnUiThreadLater(work, delay);
            }
        };
        context.activeModel = newModel;
        plugin.checkActivation();
        final Runnable initialDecoration = uiWork.poll(5, TimeUnit.SECONDS);
        assertNotNull(initialDecoration, "the initial load must dispatch its decoration attempt");
        initialDecoration.run();

        // Not fully decorated because viewscope wasn't ready
        assertFalse(plugin.isFullyDecorated());
        assertNull(p.paletteEntry.currentAction);

        // Now viewscope becomes ready
        p.viewScopeReady = true;
        // Next activation check tick (retry!)
        plugin.checkActivationOnce();

        assertTrue(plugin.isFullyDecorated());
        assertNotNull(p.paletteEntry.currentAction);
        assertEquals(PaletteRowAction.State.UNLOCKED, p.paletteEntry.currentAction.state());
    }

    @Test
    void activeModelInstantiatingNewWrapperEachReadRemainsKeyStable() throws Exception {
        // Simulates DynamicCubismModelAccess / EditorBackedCubismModelAccess returning a new wrapper on every active()
        // call
        final FakeModel underlying = new FakeModel("guid-dynamic-wrapper", List.of("PARAM_DW_1"));
        context.modelAccessOverride = () -> new FakeModelWrapper(underlying);

        plugin.checkActivationOnce();
        awaitCondition(() -> plugin.lockState().hasLoaded("guid-dynamic-wrapper"));
        awaitCondition(() -> plugin.isFullyDecorated());
        final var key1 = plugin.currentActivationKey();
        assertNotNull(key1);

        final int registrationCount = plugin.activeRowRegistrations().size();
        final Registration firstReg = plugin.activeRowRegistrations().get("param:PARAM_DW_1");
        assertNotNull(firstReg);

        // Next call: active() returns a completely different wrapper object instance!
        plugin.checkActivationOnce();
        final var key2 = plugin.currentActivationKey();

        // Key is strictly stable across wrapper instances
        assertEquals(key1, key2);
        // Registration is NOT rebuilt or replaced
        assertSame(firstReg, plugin.activeRowRegistrations().get("param:PARAM_DW_1"));
        assertEquals(registrationCount, plugin.activeRowRegistrations().size());

        // Now switch document ID: this MUST rebuild
        context.activeDocumentSnapshot = new DocumentSnapshot(
                "doc-new",
                "DocNew",
                "new.cmo3",
                Optional.empty(),
                Optional.empty(),
                dev.turboism.sdk.cubism.DocumentKind.MODEL,
                Optional.of("content-new"),
                Optional.empty());

        plugin.checkActivationOnce();
        awaitCondition(() -> "doc-new".equals(plugin.currentActivationKey().documentId()));
        final var key3 = plugin.currentActivationKey();
        assertNotEquals(key1, key3);
        assertEquals("doc-new", key3.documentId());
    }

    @Test
    void enablingNeverSchedulesPeriodicPollingAndDisableDropsQueuedUiWork() {
        // Event-driven activation must never schedule delayed/periodic runOnUiThreadLater polling.
        assertTrue(context.scheduledWork.isEmpty());

        final List<Runnable> queuedUiTasks = new ArrayList<>();
        context.uiScheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                queuedUiTasks.add(work);
                return () -> queuedUiTasks.remove(work);
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final java.time.Duration delay) {
                context.scheduledWork.add(work);
                return () -> context.scheduledWork.remove(work);
            }
        };

        // Queue an event-driven refresh, then disable before the UI thread drains it.
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true);
        assertEquals(1, queuedUiTasks.size());
        assertTrue(context.scheduledWork.isEmpty());

        plugin.disable();
        assertTrue(plugin.activeRowRegistrations().isEmpty());

        for (final Runnable task : new ArrayList<>(queuedUiTasks)) {
            task.run();
        }

        // Epoch/enabled check prevented running: no row decorations were registered and no polling scheduled.
        assertTrue(plugin.activeRowRegistrations().isEmpty());
        assertTrue(context.scheduledWork.isEmpty());
    }

    @Test
    void documentLifecycleEventsDriveTabSwitchSaveAndCloseWithoutPolling() throws Exception {
        assertTrue(plugin.isFullyDecorated());
        assertTrue(context.scheduledWork.isEmpty());
        assertNotNull(modelA.findParam("PARAM_ANGLE_X").paletteEntry.currentAction);

        // SWITCH_ACTIVE to Model B
        context.activeModel = modelB;
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true);
        Await.condition(() -> modelB.findParam("PARAM_BODY_ANGLE_Z").paletteEntry.currentAction != null
                && modelA.findParam("PARAM_ANGLE_X").paletteEntry.currentAction == null);
        assertTrue(context.scheduledWork.isEmpty());

        // CLOSE active document -> clears row decorations
        context.activeModel = null;
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.CLOSE, true);
        assertTrue(plugin.activeRowRegistrations().isEmpty());
        assertNull(plugin.currentActivationKey());
        assertFalse(plugin.isFullyDecorated());
        assertTrue(context.scheduledWork.isEmpty());

        // OPEN Model A again -> restores decorations
        context.activeModel = modelA;
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.OPEN, true);
        Await.condition(() -> modelA.findParam("PARAM_ANGLE_X").paletteEntry.currentAction != null);
        assertTrue(plugin.isFullyDecorated());
        assertTrue(context.scheduledWork.isEmpty());
    }

    @Test
    void parameterStructureAndRollbackEventsRefreshDecorationsWithoutKeyChange() {
        final String guid = "guid-structure-model";
        final FakeParameterGroup group = new FakeParameterGroup("group_main", List.of("PARAM_1"), List.of());
        final FakeModel model = new FakeModel(guid, List.of("PARAM_1"), List.of(group));

        context.activeModel = model;
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.OPEN, true);
        Await.condition(plugin::isFullyDecorated);

        // Add a new parameter to the model and group, then emit ParameterStructureLifecycleEvent.After.
        final FakeParameter added = model.addParam("PARAM_2");
        group.parameterIds.add(new ParameterId("PARAM_2"));
        assertNull(added.paletteEntry.currentAction);

        context.eventBus.publish(new ParameterStructureLifecycleEvent.After(
                ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                guid,
                List.of(new ParameterId("PARAM_2")),
                Optional.of(new ParameterGroupId("group_main")),
                Optional.empty(),
                true));

        assertNotNull(added.paletteEntry.currentAction);
        assertEquals(PaletteRowAction.State.UNLOCKED, added.paletteEntry.currentAction.state());

        // Simulate rollback removing PARAM_2, then emit AuthoringTransactionLifecycleEvent.After (ROLLED_BACK).
        model.removeParam("PARAM_2");
        group.parameterIds.remove(new ParameterId("PARAM_2"));
        context.eventBus.publish(new AuthoringTransactionLifecycleEvent.After(
                AuthoringTransactionLifecycleEvent.Kind.EXECUTE,
                "dev.turboism.test",
                "create-param",
                "tx-1",
                AuthoringTransactionOutcome.ROLLED_BACK,
                false));

        assertFalse(plugin.activeRowRegistrations().containsKey("param:PARAM_2"));
        assertTrue(added.paletteEntry.closed);
        assertTrue(context.scheduledWork.isEmpty());
    }

    @Test
    void lifecycleEventBurstCoalescesIntoSingleUiDispatch() {
        final List<Runnable> queuedUiTasks = new ArrayList<>();
        context.uiScheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                queuedUiTasks.add(work);
                return () -> queuedUiTasks.remove(work);
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final java.time.Duration delay) {
                context.scheduledWork.add(work);
                return () -> context.scheduledWork.remove(work);
            }
        };

        final FakeParameter added = modelA.addParam("PARAM_BURST");
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true);
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.SAVE, true);
        publishModelFileEvent(context, ProjectFileOperationType.OPEN);
        context.eventBus.publish(new ParameterStructureLifecycleEvent.After(
                ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                modelA.id().value(),
                List.of(new ParameterId("PARAM_BURST")),
                Optional.empty(),
                Optional.empty(),
                true));

        // All four events must coalesce into a single UI dispatch.
        assertEquals(1, queuedUiTasks.size());
        assertTrue(context.scheduledWork.isEmpty());

        queuedUiTasks.remove(0).run();
        assertNotNull(added.paletteEntry.currentAction);
        assertTrue(queuedUiTasks.isEmpty());
    }

    @Test
    void refreshDecorationsAndGroupClickBuildGroupIndexInSinglePassWithoutFindCalls() {
        final String guid = "guid-nested-perf";
        final FakeParameterGroup leaf1 = new FakeParameterGroup("g_leaf1", List.of("P1", "P2"), List.of());
        final FakeParameterGroup leaf2 = new FakeParameterGroup("g_leaf2", List.of("P3"), List.of());
        final FakeParameterGroup mid = new FakeParameterGroup("g_mid", List.of("P4"), List.of("g_leaf1", "g_leaf2"));
        final FakeParameterGroup root = new FakeParameterGroup("g_root", List.of("P0"), List.of("g_mid"));
        final FakeModel nestedModel =
                new FakeModel(guid, List.of("P0", "P1", "P2", "P3", "P4"), List.of(root, mid, leaf1, leaf2));

        context.activeModel = nestedModel;
        nestedModel.resetGroupCounters();
        plugin.refreshDecorations(nestedModel);

        // Single groups.all() scan, zero recursive find() calls.
        assertEquals(1, nestedModel.groupAllCalls);
        assertEquals(0, nestedModel.groupFindCalls);

        // Clicking root group locks all 5 descendants using single-pass index without find().
        nestedModel.resetGroupCounters();
        root.paletteEntry.currentAction.onClick().run();

        assertEquals(0, nestedModel.groupFindCalls);
        // 1 call in handleGroupClick + 1 call in follow-up refreshDecorations = 2 (constant O(1), independent of G).
        assertEquals(2, nestedModel.groupAllCalls);
        for (final String p : List.of("P0", "P1", "P2", "P3", "P4")) {
            assertTrue(plugin.isParameterLocked(guid, p), "Expected descendant parameter locked: " + p);
        }
        assertEquals(PaletteRowAction.State.LOCKED, root.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.LOCKED, mid.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.LOCKED, leaf1.paletteEntry.currentAction.state());
        assertEquals(PaletteRowAction.State.LOCKED, leaf2.paletteEntry.currentAction.state());
    }

    @Test
    void missingDocumentDefersActivationUntilDocumentIsReady() throws Exception {
        final FakeModel newModel = new FakeModel("guid-doc-missing", List.of("PARAM_M1"));
        context.activeModel = newModel;
        context.simulateDocumentMissing = true; // Document not ready yet!

        plugin.checkActivationOnce();

        // Must not consider ready or fully decorated
        assertFalse(plugin.isFullyDecorated());
        assertNull(plugin.currentActivationKey());
        assertNull(newModel.findParam("PARAM_M1").paletteEntry.currentAction);

        // Now document becomes ready
        context.simulateDocumentMissing = false;
        plugin.checkActivationOnce();
        awaitCondition(() -> plugin.isFullyDecorated());

        // Now decorated properly
        assertTrue(plugin.isFullyDecorated());
        assertNotNull(plugin.currentActivationKey());
        assertEquals("guid-doc-missing", plugin.currentActivationKey().modelGuid());
        assertNotNull(newModel.findParam("PARAM_M1").paletteEntry.currentAction);
    }

    @Test
    void unmountedSiblingRowDoesNotThrashAlreadyDecoratedRowsOnPollTicks() {
        final String guid = "guid-partial-palette";
        final FakeModel partialModel = new FakeModel(guid, List.of("PARAM_VISIBLE", "PARAM_COLLAPSED"));
        final FakeParameter visibleParam = partialModel.findParam("PARAM_VISIBLE");
        final FakeParameter collapsedParam = partialModel.findParam("PARAM_COLLAPSED");
        collapsedParam.viewScopeReady = false;

        context.activeModel = partialModel;
        plugin.checkActivationOnce();
        awaitCondition(() -> plugin.lockState().hasLoaded(guid) && visibleParam.paletteEntry.currentAction != null);

        assertFalse(plugin.isFullyDecorated());
        assertEquals(1, visibleParam.paletteEntry.overrideCalls);
        assertEquals(0, visibleParam.paletteEntry.closeCalls);
        final Registration firstReg = plugin.activeRowRegistrations().get("param:PARAM_VISIBLE");
        assertNotNull(firstReg);

        plugin.checkActivationOnce();
        plugin.checkActivationOnce();
        plugin.checkActivationOnce();

        assertEquals(1, visibleParam.paletteEntry.overrideCalls);
        assertEquals(0, visibleParam.paletteEntry.closeCalls);
        assertSame(firstReg, plugin.activeRowRegistrations().get("param:PARAM_VISIBLE"));

        collapsedParam.viewScopeReady = true;
        plugin.checkActivationOnce();

        assertTrue(plugin.isFullyDecorated());
        assertEquals(1, collapsedParam.paletteEntry.overrideCalls);
        assertEquals(1, visibleParam.paletteEntry.overrideCalls);
        assertEquals(0, visibleParam.paletteEntry.closeCalls);
        assertSame(firstReg, plugin.activeRowRegistrations().get("param:PARAM_VISIBLE"));
    }

    @Test
    void unexpectedStorageReadFailureDoesNotPermanentlyFreezeUnlockedParameters() {
        final String guid = "guid-storage-read-failure";
        final FakeModel model = new FakeModel(guid, List.of("PARAM_X"));
        final FakeParameter paramX = model.findParam("PARAM_X");
        paramX.setValue(1.0f);

        final FakePluginContext failingContext = new FakePluginContext();
        failingContext.activeModel = model;
        failingContext.storageOverride = new InMemoryPluginStorage() {
            @Override
            public java.util.concurrent.CompletionStage<dev.turboism.sdk.storage.StorageReadResult<String>> readUtf8(
                    final StoragePath path, final int maxBytes) {
                throw new IllegalStateException("simulated synchronous storage failure");
            }
        };

        final ParameterLockPlugin failingPlugin = new ParameterLockPlugin();
        try {
            failingPlugin.init(failingContext);
            failingPlugin.enable();
            awaitCondition(() -> failingPlugin.lockState().hasLoaded(guid));

            assertEquals(5.0f, dispatchBeforeSet(failingContext, paramX, 5.0f));
        } finally {
            failingPlugin.shutdown();
        }
    }

    @Test
    void tabSwitchWithoutPollDoesNotLeakLocksAcrossModels() {
        final FakeParameter paramA = modelA.findParam("PARAM_ANGLE_X");
        paramA.setValue(5.0f);
        final FakeParameter paramB = modelB.findParam("PARAM_ANGLE_X");
        paramB.setValue(50.0f);

        plugin.lockState().mergeLoadedLocks(modelB.id().value(), Set.of());
        plugin.lockState().setLocked(modelA.id().value(), "PARAM_ANGLE_X", true);

        context.activeModel = modelA;
        assertEquals(5.0f, dispatchBeforeSet(context, paramA, 15.0f));

        // Switch active tab to modelB via document lifecycle event without polling.
        context.activeModel = modelB;
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true);
        assertEquals(75.0f, dispatchBeforeSet(context, paramB, 75.0f));
        assertEquals(modelB.id().value(), plugin.lockState().activeModel());

        // Switch back to modelA via document lifecycle event: modelA lock remains enforced immediately.
        context.activeModel = modelA;
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true);
        assertEquals(5.0f, dispatchBeforeSet(context, paramA, 25.0f));
        assertEquals(modelA.id().value(), plugin.lockState().activeModel());
    }

    @Test
    void zeroLockHighFrequencyWritesShortCircuitWithoutHostQueries() {
        final FakeParameter param = modelA.findParam("PARAM_ANGLE_X");
        param.setValue(0.0f);
        assertEquals(modelA.id().value(), plugin.activeScopeKey());
        assertTrue(plugin.lockState().hasLoaded(modelA.id().value()));
        assertFalse(plugin.lockState().hasAnyLocks());

        context.resetHostQueryCounters();
        for (int i = 1; i <= 200; i++) {
            final float candidate = i * 0.1f;
            assertEquals(candidate, dispatchBeforeSet(context, param, candidate));
        }

        assertEquals(0, context.activeModelCalls.get(), "zero-lock fast path must not query activeModel()");
        assertEquals(0, context.activeDocumentCalls.get(), "zero-lock fast path must not query activeDocument()");
    }

    @Test
    void lockingInterceptsImmediatelyAndUnlockingLastRestoresZeroLockFastPath() {
        final FakeParameter paramX = modelA.findParam("PARAM_ANGLE_X");
        final FakeParameter paramY = modelA.findParam("PARAM_ANGLE_Y");
        paramX.setValue(10.0f);
        paramY.setValue(2.0f);

        // Lock PARAM_ANGLE_X: interception takes effect immediately without host queries
        plugin.lockState().setLocked(modelA.id().value(), "PARAM_ANGLE_X", true);
        assertTrue(plugin.lockState().hasAnyLocks());
        assertTrue(plugin.lockState().hasLocks(modelA.id().value()));

        context.resetHostQueryCounters();
        assertEquals(10.0f, dispatchBeforeSet(context, paramX, 20.0f));
        assertEquals(25.0f, dispatchBeforeSet(context, paramY, 25.0f));
        assertEquals(0, context.activeModelCalls.get(), "cached scope path must not query activeModel()");
        assertEquals(0, context.activeDocumentCalls.get(), "cached scope path must not query activeDocument()");

        // Unlock last locked parameter: zero-lock fast path resumes immediately
        plugin.lockState().setLocked(modelA.id().value(), "PARAM_ANGLE_X", false);
        assertFalse(plugin.lockState().hasAnyLocks());
        assertFalse(plugin.lockState().hasLocks(modelA.id().value()));

        context.resetHostQueryCounters();
        assertEquals(30.0f, dispatchBeforeSet(context, paramX, 30.0f));
        assertEquals(0, context.activeModelCalls.get());
        assertEquals(0, context.activeDocumentCalls.get());
    }

    @Test
    void otherModelLocksDoNotPreventZeroLockShortCircuitOnActiveModel() {
        final FakeParameter paramA = modelA.findParam("PARAM_ANGLE_X");
        paramA.setValue(1.0f);
        plugin.lockState().setLocked(modelB.id().value(), "PARAM_ANGLE_X", true);

        assertTrue(plugin.lockState().hasAnyLocks());
        assertFalse(plugin.lockState().hasLocks(modelA.id().value()));

        context.resetHostQueryCounters();
        assertEquals(12.5f, dispatchBeforeSet(context, paramA, 12.5f));
        assertEquals(0, context.activeModelCalls.get());
        assertEquals(0, context.activeDocumentCalls.get());
    }

    @Test
    void documentSwitchAndCloseEventsInvalidateAndRefreshActiveScopeKey() {
        final FakeParameter paramA = modelA.findParam("PARAM_ANGLE_X");
        final FakeParameter paramB = modelB.findParam("PARAM_ANGLE_X");
        paramA.setValue(5.0f);
        paramB.setValue(50.0f);

        plugin.lockState().mergeLoadedLocks(modelB.id().value(), Set.of());
        plugin.lockState().setLocked(modelA.id().value(), "PARAM_ANGLE_X", true);
        assertEquals(modelA.id().value(), plugin.activeScopeKey());

        final List<Runnable> queuedUiTasks = new ArrayList<>();
        context.uiScheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                queuedUiTasks.add(work);
                return () -> queuedUiTasks.remove(work);
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final java.time.Duration delay) {
                context.scheduledWork.add(work);
                return () -> context.scheduledWork.remove(work);
            }
        };

        // SWITCH_ACTIVE invalidates activeScopeKey immediately before UI refresh drains.
        context.activeModel = modelB;
        publishDocumentAfterEvent(context, ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true);
        assertNull(plugin.activeScopeKey());

        // Write arriving before UI refresh falls back safely and does not leak Model A's lock.
        context.resetHostQueryCounters();
        assertEquals(75.0f, dispatchBeforeSet(context, paramB, 75.0f));
        assertTrue(context.activeModelCalls.get() > 0, "fallback path must resolve live active model when uncached");

        // Drain UI task -> activeScopeKey refreshes to Model B, restoring zero-host-query fast path.
        assertEquals(1, queuedUiTasks.size());
        queuedUiTasks.remove(0).run();
        assertEquals(modelB.id().value(), plugin.activeScopeKey());

        context.resetHostQueryCounters();
        assertEquals(80.0f, dispatchBeforeSet(context, paramB, 80.0f));
        assertEquals(0, context.activeModelCalls.get());
        assertEquals(0, context.activeDocumentCalls.get());

        // File CLOSE immediately invalidates activeScopeKey.
        context.activeModel = null;
        publishModelFileEvent(context, ProjectFileOperationType.CLOSE);
        assertNull(plugin.activeScopeKey());
        assertEquals(1, queuedUiTasks.size());
        queuedUiTasks.remove(0).run();
        assertNull(plugin.activeScopeKey());

        // Disable clears activeScopeKey.
        plugin.disable();
        assertNull(plugin.activeScopeKey());
    }

    @Test
    void enableDisableCyclesDoNotAccumulateDisposableScopeRegistrations() throws Exception {
        final FakePluginContext localContext = new FakePluginContext();
        localContext.activeModel = modelA;
        final FakeParameter paramA = modelA.findParam("PARAM_ANGLE_X");
        paramA.setValue(5.0f);
        final ParameterLockPlugin localPlugin = new ParameterLockPlugin();
        try {
            localPlugin.init(localContext);
            // Sealing the scope after init() guarantees subsequent enable()/disable() cycles never
            // append new entries to the plugin-lifetime DisposableScope.
            localContext.disposableScope.seal();

            for (int cycle = 0; cycle < 3; cycle++) {
                localPlugin.enable();
                localPlugin.lockState().mergeLoadedLocks(modelA.id().value(), Set.of("PARAM_ANGLE_X"));
                assertEquals(5.0f, dispatchBeforeSet(localContext, paramA, 15.0f));
                localPlugin.disable();
                assertEquals(15.0f, dispatchBeforeSet(localContext, paramA, 15.0f));
            }

            // Re-enable and verify closing the scope still releases all currently active subscriptions.
            localPlugin.enable();
            localPlugin.lockState().mergeLoadedLocks(modelA.id().value(), Set.of("PARAM_ANGLE_X"));
            assertEquals(5.0f, dispatchBeforeSet(localContext, paramA, 25.0f));
            localContext.disposableScope.close();
            assertEquals(25.0f, dispatchBeforeSet(localContext, paramA, 25.0f));
        } finally {
            localPlugin.shutdown();
        }
    }

    private static float dispatchBeforeSet(
            final FakePluginContext ctx, final Parameter param, final float requestedValue) {
        final ParameterValueEvent.Before event = new ParameterValueEvent.Before(param, requestedValue, requestedValue);
        ctx.eventBus.publish(event);
        return event.value();
    }

    private static void publishModelFileEvent(final FakePluginContext ctx, final ProjectFileOperationType operation) {
        ctx.eventBus.publish(new ProjectFileLifecycleEvent.On(
                new ProjectFileOperation(
                        ProjectContentKind.MODEL, operation, Optional.of("model-1"), "Model", Optional.empty()),
                new ProjectContentSnapshot("model-1", "Model", ProjectContentKind.MODEL, Optional.empty(), List.of())));
    }

    private static void publishDocumentAfterEvent(
            final FakePluginContext ctx,
            final ProjectDocumentLifecycleEvent.Operation operation,
            final boolean succeeded) {
        ctx.eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                operation, succeeded, Optional.of("doc-1"), Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
    }

    private static void awaitCondition(final java.util.function.BooleanSupplier condition) {
        Await.condition(condition);
    }

    static final class FakePluginContext implements PluginContext {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        PluginStorage storageOverride;
        final FakeActionRegistry actionRegistry = new FakeActionRegistry();
        final FakeContextMenuRegistry contextMenuRegistry = new FakeContextMenuRegistry();
        final FakePaletteToolbarRegistry paletteToolbarRegistry = new FakePaletteToolbarRegistry();
        final FakeUiResourceService uiResourceService = new FakeUiResourceService();
        final RecordingEventBus eventBus = new RecordingEventBus();
        final DisposableScope disposableScope = new DisposableScope();
        final PluginLocalization localization =
                dev.turboism.test.plugin.FakePluginContext.passThroughLocalization(Locale.ROOT);
        final PluginLogger logger = NoopPluginLogger.INSTANCE;
        DocumentSnapshot activeDocumentSnapshot;
        boolean simulateDocumentMissing = false;
        java.util.function.Supplier<CubismModel> modelAccessOverride;
        final List<Runnable> scheduledWork = new ArrayList<>();
        final java.util.concurrent.atomic.AtomicInteger activeModelCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger activeDocumentCalls =
                new java.util.concurrent.atomic.AtomicInteger();

        void resetHostQueryCounters() {
            activeModelCalls.set(0);
            activeDocumentCalls.set(0);
        }

        UiScheduler uiScheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                work.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final java.time.Duration delay) {
                scheduledWork.add(work);
                return () -> scheduledWork.remove(work);
            }
        };
        FakeModel activeModel;
        SelectionSnapshot selectionSnapshot =
                new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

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
            return storageOverride != null ? storageOverride : storage;
        }

        @Override
        public List<PluginPermission> permissions() {
            return List.of();
        }

        @Override
        public EventBus eventBus() {
            return eventBus;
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
        public PluginServiceDirectory services() {
            return PluginServices.builder()
                    .supply(ContextMenuRegistry.class, () -> contextMenuRegistry)
                    .supply(PaletteToolbarRegistry.class, () -> paletteToolbarRegistry)
                    .supply(UiResourceService.class, () -> uiResourceService)
                    .fallback(PluginServices.of(this))
                    .build();
        }

        @Override
        public CubismFacade cubism() {
            return new FakeCubismFacade(this);
        }
    }

    static final class FakeCubismFacade implements CubismFacade {
        private final FakePluginContext context;

        FakeCubismFacade(final FakePluginContext context) {
            this.context = context;
        }

        @Override
        public CubismModelAccess model() {
            return new CubismModelAccess() {
                @Override
                public boolean isAvailable() {
                    return context.modelAccessOverride != null || context.activeModel != null;
                }

                @Override
                public CubismModel active() {
                    context.activeModelCalls.incrementAndGet();
                    if (context.modelAccessOverride != null) {
                        return context.modelAccessOverride.get();
                    }
                    if (context.activeModel == null) throw new IllegalStateException("no active model");
                    return context.activeModel;
                }
            };
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            return new CubismRuntimeSnapshot(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    context.selectionSnapshot,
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
            context.activeDocumentCalls.incrementAndGet();
            if (context.simulateDocumentMissing) {
                return Optional.empty();
            }
            if (context.activeDocumentSnapshot != null) {
                return Optional.of(context.activeDocumentSnapshot);
            }
            if (context.activeModel != null) {
                final String id = context.activeModel.id().value();
                return Optional.of(new DocumentSnapshot(
                        "doc-" + id,
                        context.activeModel.name(),
                        "models/" + id + ".cmo3",
                        Optional.empty(),
                        Optional.empty(),
                        dev.turboism.sdk.cubism.DocumentKind.MODEL,
                        Optional.of("content-" + id),
                        Optional.empty()));
            }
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
    }

    static final class FakePaletteEntry implements PaletteEntry {
        PaletteRowAction currentAction;
        boolean closed = false;
        int overrideCalls = 0;
        int closeCalls = 0;

        @Override
        public Registration overrideLeadingAction(final PaletteRowAction action) {
            this.overrideCalls++;
            this.currentAction = action;
            this.closed = false;
            return () -> {
                this.closeCalls++;
                this.closed = true;
                if (this.currentAction == action) {
                    this.currentAction = null;
                }
            };
        }

        @Override
        public Registration overrideFontSize(final float points) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Registration overrideBold(final boolean bold) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Registration overrideItalic(final boolean italic) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Registration overrideTextColor(final UiColor color) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Registration overrideBackgroundColor(final UiColor color) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PaletteEntryState resolved() {
            return PaletteEntryState.empty();
        }

        @Override
        public Optional<PaletteEntryState> actual() {
            return Optional.empty();
        }
    }

    static final class FakeModel implements CubismModel {
        private final String guid;
        private final Map<String, FakeParameter> params = new LinkedHashMap<>();
        private final Map<String, FakeParameterGroup> groups = new LinkedHashMap<>();
        int groupAllCalls = 0;
        int groupFindCalls = 0;

        FakeModel(final String guid, final List<String> parameterIds) {
            this(guid, parameterIds, List.of());
        }

        FakeModel(final String guid, final List<String> parameterIds, final List<FakeParameterGroup> groupList) {
            this.guid = guid;
            for (final String id : parameterIds) {
                params.put(id, new FakeParameter(id));
            }
            if (groupList != null) {
                for (final FakeParameterGroup g : groupList) {
                    groups.put(g.id().value(), g);
                }
            }
        }

        void resetGroupCounters() {
            groupAllCalls = 0;
            groupFindCalls = 0;
        }

        FakeParameter addParam(final String id) {
            final FakeParameter param = new FakeParameter(id);
            params.put(id, param);
            return param;
        }

        void removeParam(final String id) {
            params.remove(id);
        }

        FakeParameter findParam(final String id) {
            return params.get(id);
        }

        FakeParameterGroup findGroup(final String id) {
            return groups.get(id);
        }

        @Override
        public ModelId id() {
            return new ModelId(guid);
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return new ArrayList<>(params.values());
                }

                @Override
                public Parameter find(final ParameterId parameterId) {
                    final FakeParameter p = params.get(parameterId.value());
                    if (p == null) throw new NoSuchElementException(parameterId.value());
                    return p;
                }
            };
        }

        @Override
        public ParameterGroups parameterGroups() {
            return new ParameterGroups() {
                @Override
                public List<ParameterGroup> all() {
                    groupAllCalls++;
                    return new ArrayList<>(groups.values());
                }

                @Override
                public ParameterGroup root() {
                    return groups.isEmpty() ? null : groups.values().iterator().next();
                }

                @Override
                public ParameterGroup find(final ParameterGroupId id) {
                    groupFindCalls++;
                    final FakeParameterGroup g = groups.get(id.value());
                    if (g == null) throw new NoSuchElementException(id.value());
                    return g;
                }
            };
        }

        @Override
        public String name() {
            return "FakeModel";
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

    static final class FakeModelWrapper implements CubismModel {
        private final FakeModel delegate;

        FakeModelWrapper(final FakeModel delegate) {
            this.delegate = delegate;
        }

        @Override
        public ModelId id() {
            return delegate.id();
        }

        @Override
        public Parameters parameters() {
            return delegate.parameters();
        }

        @Override
        public ParameterGroups parameterGroups() {
            return delegate.parameterGroups();
        }

        @Override
        public String name() {
            return delegate.name();
        }

        @Override
        public Parts parts() {
            return delegate.parts();
        }

        @Override
        public Drawables drawables() {
            return delegate.drawables();
        }

        @Override
        public Deformers deformers() {
            return delegate.deformers();
        }

        @Override
        public Glues glues() {
            return delegate.glues();
        }

        @Override
        public void update() {
            delegate.update();
        }
    }

    static final class FakeParameter extends dev.turboism.test.fake.FakeParameter {
        final FakePaletteEntry paletteEntry = new FakePaletteEntry();
        boolean viewScopeReady = true;

        FakeParameter(final String id) {
            super(id, id);
            withRange(-30.0f, 30.0f);
            withUi(() -> viewScopeReady ? Optional.of(paletteEntry) : Optional.empty());
        }
    }

    static final class FakeParameterGroup implements ParameterGroup {
        private final String id;
        private final List<ParameterId> parameterIds = new ArrayList<>();
        private final List<ParameterGroupId> childGroupIds = new ArrayList<>();
        final FakePaletteEntry paletteEntry = new FakePaletteEntry();

        FakeParameterGroup(final String id, final List<String> paramIds, final List<String> childIds) {
            this.id = id;
            if (paramIds != null) {
                for (final String pid : paramIds) {
                    this.parameterIds.add(new ParameterId(pid));
                }
            }
            if (childIds != null) {
                for (final String cid : childIds) {
                    this.childGroupIds.add(new ParameterGroupId(cid));
                }
            }
        }

        @Override
        public ParameterGroupId id() {
            return new ParameterGroupId(id);
        }

        @Override
        public ParameterGroupAppearance ui() {
            return new ParameterGroupAppearance() {
                @Override
                public Optional<PaletteEntry> parameterPaletteEntry() {
                    return Optional.of(paletteEntry);
                }

                @Override
                public Optional<NativeLabelColorState> nativeLabelColor() {
                    return Optional.empty();
                }

                @Override
                public void setNativeLabelColor(final NativeLabelColor color) {}
            };
        }

        @Override
        public Optional<String> name() {
            return Optional.of(id);
        }

        @Override
        public Optional<ParameterGroupId> parentId() {
            return Optional.empty();
        }

        @Override
        public List<ParameterGroupId> childGroupIds() {
            return childGroupIds;
        }

        @Override
        public List<ParameterId> parameterIds() {
            return parameterIds;
        }
    }

    static final class FakeActionRegistry implements ActionRegistry {
        final Map<String, Action> actions = new LinkedHashMap<>();

        @Override
        public Registration register(final String id, final Action action) {
            actions.put(id, action);
            return () -> actions.remove(id);
        }
    }

    static final class FakeContextMenuRegistry implements ContextMenuRegistry {
        final List<ContextMenuContribution> contributions = new ArrayList<>();

        @Override
        public Registration contribute(final ContextMenuContribution contribution) {
            contributions.add(contribution);
            return () -> contributions.remove(contribution);
        }
    }

    static final class FakePaletteToolbarRegistry implements PaletteToolbarRegistry {
        final List<PaletteToolbarContribution> contributions = new ArrayList<>();

        @Override
        public Registration contribute(final PaletteToolbarContribution contribution) {
            contributions.add(contribution);
            return () -> contributions.remove(contribution);
        }
    }

    static final class FakeUiResourceService implements UiResourceService {
        @Override
        public UiIconAvailability availability(final UiIconRef reference) {
            if (reference != null && reference.icon() == CubismIcon.LOCK) {
                return UiIconAvailability.AVAILABLE;
            }
            return UiIconAvailability.SERVICE_UNAVAILABLE;
        }
    }

    static final class FakeActionContext implements ActionRegistry.ActionContext {
        private final ContextMenuSelection selection;

        FakeActionContext(final ContextMenuSelection selection) {
            this.selection = selection;
        }

        @Override
        public Optional<ContextMenuSelection> contextMenuSelection() {
            return Optional.ofNullable(selection);
        }
    }
}
