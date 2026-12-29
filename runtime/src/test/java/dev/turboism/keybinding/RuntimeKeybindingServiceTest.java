package dev.turboism.keybinding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.action.RuntimeActionRegistry;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.ui.action.RuntimeEditorUiActionRouter;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeKeybindingServiceTest {

    private static final String PLUGIN_ID = "dev.example.plugin";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-08T00:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dir;

    private RuntimeScheduler scheduler;
    private RuntimeEditorUiActionRouter router;
    private RuntimeActionRegistry registry;
    private final List<String> diagnostics = new CopyOnWriteArrayList<>();
    private final AtomicReference<List<KeybindingTable.NativeRow>> catalog = new AtomicReference<>(List.of(
            catalogRow("save", "File › Save", "Ctrl+S", 0),
            catalogRow("open", "File › Open", "Ctrl+O", 1),
            catalogRow("undo", "Edit › Undo", "Ctrl+Z", 2)));

    @AfterEach
    void shutdown() {
        if (scheduler != null) scheduler.shutdown();
    }

    private Path file() {
        return dir.resolve("keybindings.properties");
    }

    private static KeybindingTable.NativeRow catalogRow(
            final String id, final String label, final String stroke, final int order) {
        return new KeybindingTable.NativeRow(
                id, label, KeyStrokeCodec.display(stroke), KeybindingTable.State.UNSET, "", false, order);
    }

    private RuntimeKeybindingService service() {
        if (scheduler == null) {
            scheduler = new RuntimeScheduler(
                    new DefaultWorkBudgetPolicy(),
                    new PluginWorkExecutorRegistry(1, 2, ignored -> {}, CLOCK),
                    ignored -> {});
            registry = new RuntimeActionRegistry(scheduler, ignored -> {}, PLUGIN_ID, PermissionChecker.allowAll());
            router = new RuntimeEditorUiActionRouter();
            router.register(PLUGIN_ID, registry);
        }
        return new RuntimeKeybindingService(
                file(), router, id -> id.equals(PLUGIN_ID) ? "Example" : id, diagnostics::add, catalog::get);
    }

    private KeybindingService.Row row(final KeybindingService service, final String rowId) {
        return service.snapshot().stream()
                .filter(candidate -> candidate.id().equals(rowId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing row " + rowId));
    }

    @Test
    void snapshotListsPluginActionsAndCatalogNatives() {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", "Ctrl+T", context -> {}));
        RuntimeKeybindingService service = service();
        service.load();

        List<KeybindingService.Row> rows = service.snapshot();
        KeybindingService.Row plugin = row(service, "plugin:" + PLUGIN_ID + "/example.run");
        assertEquals(KeybindingService.Scope.PLUGIN, plugin.scope());
        assertEquals("Example", plugin.owner());
        assertEquals("Ctrl+T", plugin.declaredStroke());
        assertEquals("Ctrl+T", plugin.effectiveStroke());

        KeybindingService.Row save = row(service, "native:save");
        assertEquals(KeybindingService.Scope.NATIVE, save.scope());
        assertEquals("Ctrl+S", save.nativeStroke());
        assertEquals("Ctrl+S", save.effectiveStroke());
        assertFalse(rows.isEmpty());
    }

    @Test
    void bindingPersistsAcrossServiceInstances() {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", "Ctrl+T", context -> {}));
        RuntimeKeybindingService first = service();
        first.load();
        first.bind("plugin:" + PLUGIN_ID + "/example.run", "F6");
        first.close();

        RuntimeKeybindingService second = service();
        second.load();
        assertEquals("F6", row(second, "plugin:" + PLUGIN_ID + "/example.run").effectiveStroke());
        second.close();
    }

    @Test
    void disableAndResetRoundTrip() {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", "Ctrl+T", context -> {}));
        RuntimeKeybindingService service = service();
        service.load();

        service.disable("plugin:" + PLUGIN_ID + "/example.run");
        KeybindingService.Row disabled = row(service, "plugin:" + PLUGIN_ID + "/example.run");
        assertTrue(disabled.disabled());
        assertEquals("", disabled.effectiveStroke());

        service.reset("plugin:" + PLUGIN_ID + "/example.run");
        assertEquals(
                "Ctrl+T", row(service, "plugin:" + PLUGIN_ID + "/example.run").effectiveStroke());
    }

    @Test
    void nativeRowsBindAndSuppress() {
        RuntimeKeybindingService service = service();
        service.load();
        service.bind("native:save", "F2");
        KeybindingService.Row save = row(service, "native:save");
        assertEquals("F2", save.effectiveStroke());
        assertEquals("Ctrl+S", save.nativeStroke());

        service.reset("native:save");
        assertEquals("Ctrl+S", row(service, "native:save").effectiveStroke());
    }

    @Test
    void customNativeCommandsAddAndRemove() {
        RuntimeKeybindingService service = service();
        service.load();
        String rowId = service.addNativeCommand("My Command", "Ctrl+F9");
        KeybindingService.Row row = row(service, rowId);
        assertEquals(KeybindingService.Scope.NATIVE, row.scope());
        assertEquals("Ctrl+F9", row.nativeStroke());
        assertTrue(row.removable());

        service.bind(rowId, "F10");
        RuntimeKeybindingService second = service();
        second.load();
        assertEquals("F10", row(second, rowId).effectiveStroke());
        assertEquals("Ctrl+F9", row(second, rowId).nativeStroke());

        second.removeRow(rowId);
        assertTrue(
                second.snapshot().stream().noneMatch(candidate -> candidate.id().equals(rowId)));
    }

    @Test
    void builtInNativeRowsAreNotRemovable() {
        RuntimeKeybindingService service = service();
        service.load();
        assertThrows(IllegalStateException.class, () -> service.removeRow("native:save"));
    }

    @Test
    void invalidStrokeTextIsRejected() {
        RuntimeKeybindingService service = service();
        service.load();
        assertThrows(IllegalArgumentException.class, () -> service.bind("native:save", "Ctrl+"));
        assertThrows(IllegalArgumentException.class, () -> service.setNativeStroke("native:save", "nonsense"));
        assertThrows(IllegalArgumentException.class, () -> service.bind("native:missing", "F1"));
        assertThrows(IllegalArgumentException.class, () -> service.setNativeStroke("plugin:x/y", "F1"));
    }

    @Test
    void conflictMarksLosingRow() {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", context -> {}));
        RuntimeKeybindingService service = service();
        service.load();
        service.bind("plugin:" + PLUGIN_ID + "/example.run", "Ctrl+S");
        assertTrue(row(service, "native:save").conflict());
        assertFalse(row(service, "plugin:" + PLUGIN_ID + "/example.run").conflict());
    }

    @Test
    void suspendInterceptionNests() {
        RuntimeKeybindingService service = service();
        var first = service.suspendInterception();
        var second = service.suspendInterception();
        first.close();
        second.close();
        first.close(); // idempotent
    }

    @Test
    void nativeStrokeOverridePersists() {
        RuntimeKeybindingService first = service();
        first.load();
        first.setNativeStroke("native:save", "Ctrl+Alt+S");
        first.close();

        RuntimeKeybindingService second = service();
        second.load();
        assertEquals("Ctrl+Alt+S", row(second, "native:save").nativeStroke());
        assertEquals("Ctrl+Alt+S", row(second, "native:save").effectiveStroke());
        second.close();
    }

    @Test
    void catalogRescanPicksUpLateMenuBars() {
        catalog.set(List.of());
        RuntimeKeybindingService service = service();
        service.load();
        assertTrue(service.snapshot().stream().noneMatch(row -> row.scope() == KeybindingService.Scope.NATIVE));

        catalog.set(List.of(catalogRow("save", "File › Save", "Ctrl+S", 0)));
        assertEquals("Ctrl+S", row(service, "native:save").effectiveStroke());
    }

    @Test
    void catalogRescanPreservesBindingState() {
        RuntimeKeybindingService service = service();
        service.load();
        service.bind("native:save", "F2");

        catalog.set(List.of(catalogRow("save", "File › Save As", "Ctrl+Shift+S", 0)));
        KeybindingService.Row save = row(service, "native:save");
        assertEquals("F2", save.effectiveStroke());
        assertEquals("Ctrl+Shift+S", save.nativeStroke());
        assertEquals("File › Save As", save.label());
    }

    @Test
    void resetAllRestoresCatalogStrokesClearsOverridesAndPersists() {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", "Ctrl+T", context -> {}));
        final RuntimeKeybindingService first = service();
        first.load();
        first.bind("plugin:" + PLUGIN_ID + "/example.run", "F6");
        first.setNativeStroke("native:save", "Ctrl+Alt+S");
        first.bind("native:save", "F2");
        first.disable("native:open");
        final String customId = first.addNativeCommand("Custom", "Ctrl+F9");

        first.resetAll();

        assertEquals(
                "Ctrl+T", row(first, "plugin:" + PLUGIN_ID + "/example.run").effectiveStroke());
        final KeybindingService.Row save = row(first, "native:save");
        assertEquals("Ctrl+S", save.nativeStroke());
        assertEquals("Ctrl+S", save.effectiveStroke());
        assertFalse(row(first, "native:open").disabled());
        assertTrue(
                first.snapshot().stream().noneMatch(candidate -> candidate.id().equals(customId)));
        first.close();

        final RuntimeKeybindingService second = service();
        second.load();
        assertEquals(
                "Ctrl+T", row(second, "plugin:" + PLUGIN_ID + "/example.run").effectiveStroke());
        assertEquals("Ctrl+S", row(second, "native:save").nativeStroke());
        assertEquals("Ctrl+S", row(second, "native:save").effectiveStroke());
        assertTrue(
                second.snapshot().stream().noneMatch(candidate -> candidate.id().equals(customId)));
        second.close();
    }

    @Test
    void jsonProfileRoundTripsBindingsOverridesCustomsAndDormantPlugins() {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", "Ctrl+T", context -> {}));
        final RuntimeKeybindingService source = service();
        source.load();
        source.bind("plugin:" + PLUGIN_ID + "/example.run", "F6");
        source.setNativeStroke("native:save", "Ctrl+Alt+S");
        source.bind("native:save", "F2");
        source.disable("native:open");
        final String customId = source.addNativeCommand("Custom Forward", "Ctrl+F9");
        source.bind(customId, "F10");

        final String exported = source.exportProfileJson();
        assertTrue(exported.contains("\"version\""));
        assertTrue(exported.contains("\"pluginStates\""));
        assertTrue(exported.contains("\"nativeStates\""));
        assertTrue(exported.contains("\"nativeKeyOverrides\""));
        assertTrue(exported.contains("\"customs\""));
        source.close();

        // Import into a fresh service after reset, plus include a dormant plugin action
        final String withDormant = exported.replace(
                "\"pluginStates\" : {",
                "\"pluginStates\" : {\n    \"dev.dormant.plugin/dormant.action\" : \"BOUND:F8\",");
        final RuntimeKeybindingService target = service();
        target.load();
        target.resetAll();
        target.importProfileJson(withDormant);

        assertEquals("F6", row(target, "plugin:" + PLUGIN_ID + "/example.run").effectiveStroke());
        assertEquals("Ctrl+Alt+S", row(target, "native:save").nativeStroke());
        assertEquals("F2", row(target, "native:save").effectiveStroke());
        assertTrue(row(target, "native:open").disabled());
        assertEquals("F10", row(target, customId).effectiveStroke());
        assertEquals("Ctrl+F9", row(target, customId).nativeStroke());

        // Registering the dormant plugin action later activates its imported binding
        final RuntimeActionRegistry dormantRegistry =
                new RuntimeActionRegistry(scheduler, ignored -> {}, "dev.dormant.plugin", PermissionChecker.allowAll());
        dormantRegistry.register(
                "dormant.action", ActionRegistry.Action.of("dormant.action", "Dormant", "Ctrl+D", context -> {}));
        router.register("dev.dormant.plugin", dormantRegistry);
        assertEquals(
                "F8", row(target, "plugin:dev.dormant.plugin/dormant.action").effectiveStroke());
        target.close();
    }

    @Test
    void importProfileJsonRejectsMalformedInvalidStrokeWrongVersionAndOversizedWithoutMutatingState() {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", "Ctrl+T", context -> {}));
        final RuntimeKeybindingService service = service();
        service.load();
        service.bind("plugin:" + PLUGIN_ID + "/example.run", "F6");
        service.bind("native:save", "F2");

        assertThrows(IllegalArgumentException.class, () -> service.importProfileJson(null));
        assertThrows(IllegalArgumentException.class, () -> service.importProfileJson("   "));
        assertThrows(IllegalArgumentException.class, () -> service.importProfileJson("{not-json"));
        assertThrows(IllegalArgumentException.class, () -> service.importProfileJson("{\"version\": 99}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.importProfileJson("{\"version\":1,\"nativeStates\":{\"save\":\"BOUND:NotAKey\"}}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.importProfileJson("{\"version\":1,\"pluginStates\":{\"bad-key\":\"BOUND:F1\"}}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.importProfileJson(
                        "{\"version\":1,\"customs\":[{\"id\":\"save\",\"label\":\"Dup\",\"nativeStroke\":\"F5\",\"order\":0}]}"));

        final String oversized =
                "{\"version\":1,\"pluginStates\":{},\"nativeStates\":{},\"nativeKeyOverrides\":{},\"customs\":[]}"
                        + " ".repeat((int) KeybindingService.MAX_PROFILE_BYTES + 16);
        assertThrows(IllegalArgumentException.class, () -> service.importProfileJson(oversized));

        // Existing bindings remain completely intact
        assertEquals("F6", row(service, "plugin:" + PLUGIN_ID + "/example.run").effectiveStroke());
        assertEquals("F2", row(service, "native:save").effectiveStroke());
        service.close();
    }

    @Test
    void previewImportProfileJsonComputesDiffAndPredictedConflictsWithoutMutatingState() throws Exception {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", "Ctrl+T", context -> {}));
        final RuntimeKeybindingService service = service();
        service.load();
        service.bind("plugin:" + PLUGIN_ID + "/example.run", "F6");
        service.bind("native:save", "F2");
        final String oldCustom = service.addNativeCommand("Old Custom", "Ctrl+F9");
        final String persistedBefore = java.nio.file.Files.readString(file());

        // Previewing current exported profile yields zero changes
        final KeybindingService.ProfileImportPreview identical =
                service.previewImportProfileJson(service.exportProfileJson());
        assertFalse(identical.hasChanges());
        assertEquals(0, identical.totalChanges());
        assertEquals(0, identical.predictedConflicts());

        // Incoming profile:
        // - changes plugin binding from F6 -> Ctrl+S (which collides with native:save default Ctrl+S)
        // - clears native:save binding (F2 -> default Ctrl+S)
        // - disables native:open
        // - removes Old Custom and adds New Custom
        final String incoming = """
                {
                  "version": 1,
                  "pluginStates": {
                    "dev.example.plugin/example.run": "BOUND:Ctrl+S"
                  },
                  "nativeStates": {
                    "open": "DISABLED"
                  },
                  "nativeKeyOverrides": {},
                  "customs": [
                    { "id": "custom.2", "label": "New Custom", "nativeStroke": "Ctrl+F10", "order": 0 }
                  ]
                }
                """;
        final KeybindingService.ProfileImportPreview preview = service.previewImportProfileJson(incoming);
        assertTrue(preview.hasChanges());
        assertEquals(1, preview.pluginChanges().size());
        assertEquals(
                KeybindingService.ChangeKind.MODIFIED,
                preview.pluginChanges().get(0).kind());
        assertEquals("F6", preview.pluginChanges().get(0).currentValue());
        assertEquals("Ctrl+S", preview.pluginChanges().get(0).incomingValue());

        assertEquals(2, preview.nativeChanges().size());
        assertTrue(preview.nativeChanges().stream()
                .anyMatch(c -> c.id().equals("save") && c.kind() == KeybindingService.ChangeKind.REMOVED));
        assertTrue(preview.nativeChanges().stream()
                .anyMatch(c -> c.id().equals("open") && c.kind() == KeybindingService.ChangeKind.ADDED));

        assertEquals(2, preview.customNativeChanges().size());
        assertTrue(preview.customNativeChanges().stream()
                .anyMatch(c -> c.id().equals("custom.1") && c.kind() == KeybindingService.ChangeKind.REMOVED));
        assertTrue(preview.customNativeChanges().stream()
                .anyMatch(c -> c.id().equals("custom.2") && c.kind() == KeybindingService.ChangeKind.ADDED));

        assertEquals(1, preview.predictedConflicts());

        // Verify zero side effects on both in-memory bindings and persisted file
        assertEquals("F6", row(service, "plugin:" + PLUGIN_ID + "/example.run").effectiveStroke());
        assertEquals("F2", row(service, "native:save").effectiveStroke());
        assertFalse(row(service, "native:open").disabled());
        assertTrue(
                service.snapshot().stream().anyMatch(candidate -> candidate.id().equals(oldCustom)));
        assertEquals(persistedBefore, java.nio.file.Files.readString(file()));
        service.close();
    }

    @Test
    void previewAndImportClassifyStructuredProfileValidationErrors() {
        final RuntimeKeybindingService service = service();
        service.load();

        assertValidationError(service, null, KeybindingService.ProfileValidationError.BLANK_CONTENT);
        assertValidationError(service, "   ", KeybindingService.ProfileValidationError.BLANK_CONTENT);
        assertValidationError(
                service,
                "{\"version\":1}" + " ".repeat((int) KeybindingService.MAX_PROFILE_BYTES + 8),
                KeybindingService.ProfileValidationError.TOO_LARGE);
        assertValidationError(service, "{not-valid-json", KeybindingService.ProfileValidationError.INVALID_JSON);
        assertValidationError(service, "null", KeybindingService.ProfileValidationError.INVALID_JSON);
        assertValidationError(service, "{\"version\":2}", KeybindingService.ProfileValidationError.UNSUPPORTED_VERSION);
        assertValidationError(
                service,
                "{\"version\":1,\"nativeStates\":{\"save\":\"BOUND:NotAKey\"}}",
                KeybindingService.ProfileValidationError.INVALID_ENTRY);
        assertValidationError(
                service,
                "{\"version\":1,\"pluginStates\":{\"bad-key\":\"BOUND:F1\"}}",
                KeybindingService.ProfileValidationError.INVALID_ENTRY);
        assertValidationError(
                service,
                "{\"version\":1,\"customs\":[{\"id\":\"save\",\"label\":\"Dup\",\"nativeStroke\":\"F5\",\"order\":0}]}",
                KeybindingService.ProfileValidationError.BUILTIN_ROW_ID_CONFLICT);
        service.close();
    }

    @Test
    void internalWidgetActionsAreExcludedFromKeybindingTableAndShortcutSlots() {
        service();
        registry.register("example.global", ActionRegistry.Action.of("example.global", "Global", "F7", context -> {}));
        registry.register(
                "example.widget",
                ActionRegistry.Action.internalWidget("example.widget", "Panel Slider", context -> {}));
        registry.register(
                "example.widget.shortcut",
                ActionRegistry.Action.of(
                        "example.widget.shortcut",
                        "Panel Shortcut Widget",
                        "F8",
                        ActionScope.INTERNAL_WIDGET,
                        context -> {}));

        final RuntimeKeybindingService service = service();
        service.load();

        assertEquals(
                "F7", row(service, "plugin:" + PLUGIN_ID + "/example.global").effectiveStroke());
        assertFalse(service.snapshot().stream()
                .anyMatch(candidate -> candidate.id().equals("plugin:" + PLUGIN_ID + "/example.widget")));
        assertFalse(service.snapshot().stream()
                .anyMatch(candidate -> candidate.id().equals("plugin:" + PLUGIN_ID + "/example.widget.shortcut")));
        assertFalse(service.snapshot().stream().anyMatch(candidate -> "F8".equals(candidate.effectiveStroke())));
        service.close();
    }

    private static void assertValidationError(
            final RuntimeKeybindingService service,
            final String payload,
            final KeybindingService.ProfileValidationError expected) {
        final KeybindingService.ProfileValidationException previewEx = assertThrows(
                KeybindingService.ProfileValidationException.class, () -> service.previewImportProfileJson(payload));
        assertEquals(expected, previewEx.errorCode());
        final KeybindingService.ProfileValidationException importEx = assertThrows(
                KeybindingService.ProfileValidationException.class, () -> service.importProfileJson(payload));
        assertEquals(expected, importEx.errorCode());
    }

    @Test
    void listenNotifiesOnMutationsIsolatesListenerFailuresAndStopsAfterClose() {
        service();
        registry.register("example.run", ActionRegistry.Action.of("example.run", "Run", "Ctrl+T", context -> {}));
        final RuntimeKeybindingService service = service();
        service.load();
        final java.util.concurrent.atomic.AtomicInteger healthyCalls = new java.util.concurrent.atomic.AtomicInteger();
        final dev.turboism.sdk.plugin.Registration throwingReg = service.listen(() -> {
            throw new IllegalStateException("boom");
        });
        final dev.turboism.sdk.plugin.Registration healthyReg = service.listen(healthyCalls::incrementAndGet);

        final String pluginRow = "plugin:" + PLUGIN_ID + "/example.run";
        service.bind(pluginRow, "Ctrl+Shift+Y");
        assertEquals(1, healthyCalls.get());

        service.disable(pluginRow);
        assertEquals(2, healthyCalls.get());

        service.reset(pluginRow);
        assertEquals(3, healthyCalls.get());

        service.setNativeStroke("native:save", "Ctrl+Alt+S");
        assertEquals(4, healthyCalls.get());

        final String customRow = service.addNativeCommand("Custom Sync", "Ctrl+Shift+U");
        assertEquals(5, healthyCalls.get());

        service.removeRow(customRow);
        assertEquals(6, healthyCalls.get());

        service.resetAll();
        assertEquals(7, healthyCalls.get());

        final String exported = service.exportProfileJson();
        service.importProfileJson(exported);
        assertEquals(8, healthyCalls.get());

        healthyReg.close();
        throwingReg.close();
        service.bind(pluginRow, "Ctrl+Shift+J");
        assertEquals(8, healthyCalls.get(), "closed listener must stop receiving notifications");
        service.close();
    }
}
