package dev.turboism.plugin.mirrorrelation;

import dev.turboism.plugin.mirrorrelation.domain.MirrorRelationStore;
import dev.turboism.plugin.mirrorrelation.domain.MirrorRelationParameterSuggestion;
import dev.turboism.plugin.mirrorrelation.ui.MirrorRelationInspectorView;
import dev.turboism.plugin.mirrorrelation.ui.MirrorRelationIcons;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageError;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageWriteResult;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class MirrorRelationStoreTest {

    @Test
    void roundTripsPersistedMirrorRelationsAndIcons() {
        final MirrorRelationDefinition def = new MirrorRelationDefinition(
                "rel-eye-1",
                "model-guid-1",
                "左眼 <-> 右眼",
                MirrorObjectKind.ART_MESH,
                "guid-left",
                "guid-right",
                "ArtMesh_EyeL",
                "ArtMesh_EyeR",
                Optional.of(new PartId("Part_Eye")),
                MirrorAxisSpec.custom(12.5f, -4.0f, Math.toRadians(85.0)).withMirrorPosition(false),
                List.of(1, 0, 3, 2),
                List.of(
                        MirrorParameterRule.existingCounterpart("ParamEyeLOpen", "ParamEyeROpen", false, false),
                        MirrorParameterRule.sameParameter("ParamAngleX", true, false)),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                true,
                new MirrorSyncChannels(true, true, false, true),
                true);

        final String json = MirrorRelationStore.serialize(List.of(def));
        final List<MirrorRelationDefinition> parsed = MirrorRelationStore.parse(json);
        assertEquals(1, parsed.size());
        assertEquals(def, parsed.get(0));

        final MirrorAxisSpec preferredAxis = MirrorAxisSpec.canvasVertical().withMirrorPosition(false);
        assertEquals(
                Optional.of(preferredAxis),
                MirrorRelationStore.parseAxisPreference(MirrorRelationStore.serializeAxisPreference(preferredAxis)));

        assertEquals(
                16,
                MirrorRelationIcons.forStatus(PartsTreeCustomObjectStatus.ACTIVE)
                        .width());
        assertEquals(
                16,
                MirrorRelationIcons.forStatus(PartsTreeCustomObjectStatus.ERROR).height());

        final MirrorBoundParameterInfo eyeL =
                new MirrorBoundParameterInfo("ParamEyeLOpen", "g1", "左眼 开合", 0f, 1f, 1f, false, List.of(0f, 1f));
        final MirrorParameterRule suggested = MirrorRelationParameterSuggestion.suggestInitialRule(
                eyeL, List.of(eyeL), MirrorAxisSpec.canvasVertical(), true);
        assertEquals(MirrorParameterMode.CREATE_COUNTERPART, suggested.mode());
        assertEquals("ParamEyeROpen", suggested.targetParameterId());
        assertEquals("右眼 开合", suggested.newParameterName());
        assertNotNull(MirrorRelationStore.storagePathForModel("model-guid-1"));
        assertTrue(MirrorRelationParameterSuggestion.suggestMirroredObjectName("左眉")
                .contains("右"));

        final PluginLocalization i18n = new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... args) {
                return key;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
        final PanelView inspector =
                MirrorRelationInspectorView.build(def, MirrorRelationHealthStatus.HEALTHY, "", "左眼", "右眼", i18n);
        assertTrue(inspector instanceof PanelView.Column col && col.children().size() == 6);

        final Set<PartId> validParts = Set.of(new PartId("PartArmL"), new PartId("PartArmR"));
        assertEquals(
                Optional.of(new PartId("PartArmL")),
                MirrorRelationPlugin.selectNearestParentPart(
                        Optional.of(new PartId("PartArmL")), Optional.of(new PartId("PartArmR")), validParts));
        assertEquals(
                Optional.of(new PartId("PartArmR")),
                MirrorRelationPlugin.selectNearestParentPart(
                        Optional.empty(), Optional.of(new PartId("PartArmR")), validParts));
        assertEquals(
                Optional.empty(),
                MirrorRelationPlugin.selectNearestParentPart(
                        Optional.of(new PartId("__RootPart__")), Optional.empty(), validParts));
    }

    @Test
    void persistsAndRestoresRelationsAcrossModelCloseAndReopenWithDifferentContentId() {
        final String persistentModelGuid = "550e8400-e29b-41d4-a716-446655440000";
        final Map<StoragePath, String> files = new ConcurrentHashMap<>();
        final AtomicReference<String> activeGuid = new AtomicReference<>(persistentModelGuid);
        final List<MirrorRelationDefinition> activated = new ArrayList<>();
        final AtomicInteger closedRegistrations = new AtomicInteger();
        final List<PartsTreeCustomObject> upsertedNodes = new ArrayList<>();
        final List<String> removedModels = new ArrayList<>();

        final ObjectMirrorRelationService mirrorService =
                proxy(ObjectMirrorRelationService.class, (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "activateRelation" -> {
                        activated.add((MirrorRelationDefinition) args[0]);
                        yield (Registration) closedRegistrations::incrementAndGet;
                    }
                    default -> null;
                });
        final PartsTreeCustomObjectRegistry partsTree =
                proxy(PartsTreeCustomObjectRegistry.class, (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "registerType", "upsertObject" -> {
                        if ("upsertObject".equals(method.getName())) {
                            upsertedNodes.add((PartsTreeCustomObject) args[0]);
                        }
                        yield (Registration) () -> {};
                    }
                    case "removeObject" -> true;
                    case "removeAllForModel" -> {
                        removedModels.add((String) args[0]);
                        yield null;
                    }
                    default -> null;
                });
        final ContextMenuRegistry menus =
                proxy(ContextMenuRegistry.class, (proxy, method, args) -> (Registration) () -> {});
        final PluginServiceDirectory services = proxy(PluginServiceDirectory.class, (proxy, method, args) -> {
            final Class<?> type = (Class<?>) args[0];
            if (type == ObjectMirrorRelationService.class) {
                return mirrorService;
            }
            if (type == PartsTreeCustomObjectRegistry.class) {
                return partsTree;
            }
            if (type == ContextMenuRegistry.class) {
                return menus;
            }
            return null;
        });
        final CubismModelAccess modelAccess = proxy(CubismModelAccess.class, (proxy, method, args) -> {
            if ("active".equals(method.getName())) {
                final String current = activeGuid.get();
                if (current == null) {
                    throw new IllegalStateException("No active model.");
                }
                return proxy(CubismModel.class, (m, mm, ma) -> "id".equals(mm.getName()) ? new ModelId(current) : null);
            }
            return true;
        });
        final CubismFacade cubism = proxy(CubismFacade.class, (proxy, method, args) -> modelAccess);
        final PluginStorage storage = proxy(PluginStorage.class, (proxy, method, args) -> switch (method.getName()) {
            case "writeUtf8Atomic" -> {
                files.put((StoragePath) args[0], (String) args[1]);
                yield CompletableFuture.completedFuture(new StorageWriteResult(true, Optional.empty()));
            }
            case "readUtf8" -> {
                final StoragePath path = (StoragePath) args[0];
                final String content = files.get(path);
                final StorageReadResult<String> result = content != null
                        ? new StorageReadResult<>(Optional.of(content), Optional.empty(), false)
                        : new StorageReadResult<>(
                                Optional.empty(),
                                Optional.of(new StorageError(StorageErrorCode.NOT_FOUND, "missing", path)),
                                false);
                yield CompletableFuture.completedFuture(result);
            }
            default -> null;
        });
        final ActionRegistry actions = proxy(ActionRegistry.class, (proxy, method, args) -> (Registration) () -> {});
        final DisposableScope scope = new DisposableScope();
        final PluginLogger logger = proxy(PluginLogger.class, (proxy, method, args) -> null);
        final UiScheduler uiScheduler = proxy(UiScheduler.class, (proxy, method, args) -> {
            if ("runOnUiThread".equals(method.getName())) {
                ((Runnable) args[0]).run();
            }
            return null;
        });
        final PluginLocalization i18n =
                proxy(PluginLocalization.class, (proxy, method, args) -> switch (method.getName()) {
                    case "locale" -> Locale.ENGLISH;
                    case "contains" -> true;
                    default -> args != null && args.length > 0 ? String.valueOf(args[0]) : "";
                });
        final PluginContext ctx = proxy(PluginContext.class, (proxy, method, args) -> switch (method.getName()) {
            case "services" -> services;
            case "cubism" -> cubism;
            case "storage" -> storage;
            case "actions" -> actions;
            case "disposableScope" -> scope;
            case "logger" -> logger;
            case "uiScheduler" -> uiScheduler;
            case "localization" -> i18n;
            default -> null;
        });

        final MirrorRelationPlugin plugin = new MirrorRelationPlugin();
        plugin.init(ctx);
        plugin.enable();

        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.OPEN,
                true,
                Optional.of("model:1111"),
                Optional.of(DocumentKind.MODEL)));
        plugin.awaitStorageIdleForTest();

        final MirrorRelationDefinition def = new MirrorRelationDefinition(
                "rel-1",
                persistentModelGuid,
                "Eye L <-> Eye R",
                MirrorObjectKind.ART_MESH,
                "guid-left",
                "guid-right",
                "ArtMesh_EyeL",
                "ArtMesh_EyeR",
                Optional.of(new PartId("Part_Eye")),
                MirrorAxisSpec.canvasVertical(),
                List.of(1, 0),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                MirrorSyncChannels.all(),
                true);
        plugin.activateAndStoreForTest(def);
        plugin.awaitStorageIdleForTest();
        assertFalse(
                files.containsKey(MirrorRelationStore.storagePathForModel(persistentModelGuid)),
                "Relations must remain in memory until the model is saved");

        assertTrue(plugin.findConflictingRelationForTest(persistentModelGuid, "guid-right", "guid-left")
                .isPresent());
        assertTrue(plugin.findConflictingRelationForTest(persistentModelGuid, "guid-left", "guid-other")
                .isPresent());
        assertTrue(plugin.findConflictingRelationForTest(persistentModelGuid, "guid-other-a", "guid-other-b")
                .isEmpty());

        // Activating a duplicate relation for the same reversed pair replaces the previous duplicate cleanly.
        final MirrorRelationDefinition duplicateReversed = new MirrorRelationDefinition(
                "rel-dup",
                persistentModelGuid,
                "Eye R <-> Eye L",
                MirrorObjectKind.ART_MESH,
                "guid-right",
                "guid-left",
                "ArtMesh_EyeR",
                "ArtMesh_EyeL",
                Optional.of(new PartId("Part_Eye")),
                MirrorAxisSpec.canvasVertical(),
                List.of(1, 0),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                MirrorSyncChannels.all(),
                true);
        plugin.activateAndStoreForTest(duplicateReversed);
        assertEquals(1, closedRegistrations.get());
        plugin.activateAndStoreForTest(def);
        assertEquals(2, closedRegistrations.get());
        closedRegistrations.set(0);

        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SAVE,
                true,
                Optional.of("model:1111"),
                Optional.of(DocumentKind.MODEL)));
        plugin.awaitStorageIdleForTest();
        assertTrue(files.containsKey(MirrorRelationStore.storagePathForModel(persistentModelGuid)));

        activeGuid.set(null);
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                true,
                Optional.of("model:1111"),
                Optional.of(DocumentKind.MODEL)));
        assertEquals(1, closedRegistrations.get());
        assertTrue(removedModels.contains(persistentModelGuid));

        activated.clear();
        upsertedNodes.clear();
        activeGuid.set(persistentModelGuid);
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.OPEN,
                true,
                Optional.of("model:2222"),
                Optional.of(DocumentKind.MODEL)));
        plugin.awaitStorageIdleForTest();

        assertEquals(1, activated.size());
        assertEquals(def, activated.get(0));
        assertEquals(1, upsertedNodes.size());
        assertEquals("rel-1", upsertedNodes.get(0).objectId());

        plugin.shutdown();

        // Simulate cold restart where document activation arrives via ProjectDocumentLifecycleEvent.
        activated.clear();
        upsertedNodes.clear();
        activeGuid.set(null);
        final MirrorRelationPlugin restarted = new MirrorRelationPlugin();
        restarted.init(ctx);
        restarted.enable();
        restarted.awaitStorageIdleForTest();
        assertTrue(activated.isEmpty());

        activeGuid.set(persistentModelGuid);
        restarted.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                true,
                Optional.of("model:3333"),
                Optional.of(DocumentKind.MODEL)));
        restarted.awaitStorageIdleForTest();
        assertEquals(1, activated.size());
        assertEquals(def, activated.get(0));
        assertEquals(1, upsertedNodes.size());
        restarted.shutdown();
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> iface, final java.lang.reflect.InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, handler);
    }
}
