package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.constraint.VerifiedMorphTargetConstraintSupport;
import dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterDefinitionWriteSelectorContract;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorDeformerValidationResult;
import dev.turboism.sdk.cubism.command.EditorDisplayMultiPasteShapeDialogRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorParameterBookmarkSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterDetailedSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult;
import dev.turboism.sdk.cubism.command.EditorParameterSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.DeformerValidationReport;
import dev.turboism.sdk.cubism.model.ModelStatistics;
import dev.turboism.sdk.cubism.model.ParameterMappingReport;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

final class VerifiedExtendedEditorCommandsTest {

    @Test
    void sliceIsolationFailsClosedForAllFourteenExtendedCommandsWhenExtendedResolverIsAbsent() {
        final VerifiedTypedEditorCommandAdapterTest.FakeHost base =
                new VerifiedTypedEditorCommandAdapterTest.FakeHost();
        final VerifiedMemberResolver topMenu = base.resolver("5.3.05");
        final VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(topMenu, topMenu, topMenu, null, null, null, null, null, null);

        final List<EditorParameterizedRequest> extendedRequests = List.of(
                new EditorCreateYureRequest(true, "TOP", false),
                new EditorBlendShapeRequest(),
                new EditorTextureAtlasRequest(2048, 2048, "Atlas0"),
                new EditorDisplayMultiPasteShapeDialogRequest(true),
                new EditorPasteBlendSettingRequest(true, 0.5f),
                new EditorParameterBookmarkSettingRequest(true, false, true, 80, 90, 100, false),
                new EditorParameterGroupSettingRequest("ParamGroup1", "Eyes", "Eye parameters"),
                new EditorParameterSettingRequest("ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, false),
                new EditorMorphTargetConstraintEditRequest(
                        EditorMorphTargetConstraintEditRequest.Action.CLEAR, null, null, 0.0f, 0.5f),
                new EditorShowViewerRequest(true),
                new EditorValidateDeformerDialogRequest(),
                new EditorValidateParameterMappingDialogRequest(),
                new EditorConvertIdModelRequest(),
                new EditorModelingStatisticsRequest(true));

        for (EditorParameterizedRequest request : extendedRequests) {
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    adapter.execute(request).status(),
                    "Expected UNAVAILABLE without extended slice for " + request.commandId());
        }

        // Base typed commands still execute cleanly when extended slice is absent.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorCanvasSettingsRequest(1200, 1000)).status());
    }

    @Test
    void parameterizedCommandsNotifySemanticOperationLifecycleCoordinator() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final SemanticOperationLifecycleCoordinator coordinator = new SemanticOperationLifecycleCoordinator();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("command.parameterized.lifecycle");
            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<CubismOperationEvent> payloads = new CopyOnWriteArrayList<>();
            final CountDownLatch delivered = new CountDownLatch(3);
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, event -> {
                payloads.add(event.operation());
                if (event instanceof CubismOperationLifecycleEvent.Before) {
                    phases.add("BEFORE");
                } else if (event instanceof CubismOperationLifecycleEvent.On) {
                    phases.add("ON");
                } else if (event instanceof CubismOperationLifecycleEvent.After) {
                    phases.add("AFTER");
                }
                delivered.countDown();
            });
            owner.activate();

            final EditorCommandAdapter stubAdapter = new EditorCommandAdapter() {
                @Override
                public Set<EditorCommand> available() {
                    return Set.of();
                }

                @Override
                public EditorCommandResult execute(final EditorCommand command) {
                    return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
                }

                @Override
                public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                    return new EditorCommandResult(
                            EditorCommandResult.Status.UNAVAILABLE,
                            command.command().id());
                }

                @Override
                public EditorCommandResult execute(final EditorParameterizedRequest request) {
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                }
            };

            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.extended",
                    List.of(
                            Stubs.permission(RuntimeEditorCommandService.READ_PERMISSION, "plugin", "read"),
                            Stubs.permission(RuntimeEditorCommandService.WRITE_PERMISSION, "plugin", "write")),
                    ignored -> {},
                    Clock.systemUTC());
            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    stubAdapter, gate, EditorFileCommandResolver.unavailable(), () -> true, coordinator);

            final EditorCommandResult result = service.execute(new EditorTextureAtlasRequest(2048, 2048, "Atlas0"));
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertTrue(delivered.await(5, TimeUnit.SECONDS), "Expected BEFORE, ON, and AFTER lifecycle events");
            assertEquals(List.of("BEFORE", "ON", "AFTER"), phases);
            assertTrue(payloads.stream().allMatch(op -> op.origin() == CubismOperationOrigin.TURBOISM_API));
            assertTrue(payloads.stream()
                    .allMatch(op -> "texture.atlas".equals(op.subjectId().orElse(""))));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void extendedSelectorsRecordPinsTheHostContractsTheFiveCommandsResolve() throws Exception {
        final Path family = Path.of("../compatibility/cubism/verification-src/editor-command-extended.json");
        assertTrue(Files.isRegularFile(family), "missing extended family source at " + family.toAbsolutePath());
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(family));
        final Map<String, JsonNode> selectors = new LinkedHashMap<>();
        for (final JsonNode selector : root.path("selectors")) {
            selectors.put(selector.path("base").path("alias").asText(), selector.path("base"));
        }
        final Map<String, String[]> expected = Map.ofEntries(
                Map.entry(
                        Aliases.EXTENDED_ID_GET_ID_STRING,
                        new String[] {"method", "com/live2d/core/id/Id", "getIdString", "()Ljava/lang/String;"}),
                Map.entry(Aliases.EXTENDED_MODEL_SOURCE_GET_PARAMETER_GROUP_SET, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/CModelSource",
                    "getParameterGroupSet",
                    "()Lcom/live2d/cubism/doc/model/param/group/CParameterGroupSet;"
                }),
                Map.entry(Aliases.EXTENDED_PARAMETER_GROUP_SET_GET_GROUPS, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/param/group/CParameterGroupSet",
                    "getGroups",
                    "()Ljava/util/List;"
                }),
                Map.entry(Aliases.EXTENDED_PARAMETER_GROUP_GET_ID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/param/group/CParameterGroup",
                    "getId",
                    "()Lcom/live2d/cubism/doc/model/id/CParameterGroupId;"
                }),
                Map.entry(Aliases.EXTENDED_PARAMETER_GET_ID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/param/CParameterSource",
                    "getId",
                    "()Lcom/live2d/cubism/doc/model/id/CParameterId;"
                }),
                Map.entry(Aliases.EXTENDED_PARAMETER_GET_GUID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/param/CParameterSource",
                    "getGuid",
                    "()Lcom/live2d/type/CParameterGuid;"
                }),
                Map.entry(
                        Aliases.EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
                        new String[] {"class", "com/live2d/cubism/doc/model/ACParameterControllableSource"}),
                Map.entry(Aliases.EXTENDED_PARAMETER_CONTROLLABLE_GET_MORPH_TARGET_SET, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "getKeyformMorphTargetSet",
                    "()Lcom/live2d/cubism/doc/model/morphTarget/KeyFormMorphTargetSet;"
                }),
                Map.entry(Aliases.EXTENDED_MORPH_TARGET_SET_GET_CONSTRAINT_SET, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/morphTarget/KeyFormMorphTargetSet",
                    "getBlendWeightConstraintSet",
                    "()Lcom/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraintSet;"
                }),
                Map.entry(Aliases.EXTENDED_MORPH_CONSTRAINT_TRY_ADD, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraintSet",
                    "tryAdd",
                    "(Lcom/live2d/type/CParameterGuid;Lcom/live2d/type/CParameterGuid;FF)Z"
                }),
                Map.entry(Aliases.EXTENDED_MORPH_CONSTRAINT_FIND, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraintSet",
                    "getConstraintsByMorphTargetAndConstraint",
                    "(Lcom/live2d/type/CParameterGuid;Lcom/live2d/type/CParameterGuid;)Ljava/util/List;"
                }),
                Map.entry(Aliases.EXTENDED_MORPH_CONSTRAINT_REMOVE, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraintSet",
                    "remove",
                    "(Ljava/lang/Iterable;)V"
                }),
                Map.entry(VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_REMOVE_ENTRY, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraintSet",
                    "remove",
                    "(Lcom/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraint;)V"
                }),
                Map.entry(
                        VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_GET_PARAMETER_VALUE,
                        new String[] {
                            "method",
                            "com/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraint",
                            "getConstraintParameterValue",
                            "()F"
                        }),
                Map.entry(
                        VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_GET_BLEND_WEIGHT, new String[] {
                            "method",
                            "com/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraint",
                            "getBlendWeight",
                            "()F"
                        }),
                Map.entry(Aliases.EXTENDED_MODEL_SOURCE_GET_TEXTURE_MANAGER, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/CModelSource",
                    "getTextureManager",
                    "()Lcom/live2d/cubism/doc/model/texture/CTextureManager;"
                }),
                Map.entry(Aliases.EXTENDED_TEXTURE_MANAGER_GET_TEXTURE_ATLASES, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/texture/CTextureManager",
                    "getTextureAtlases",
                    "()Ljava/util/List;"
                }),
                Map.entry(
                        Aliases.EXTENDED_TEXTURE_ATLAS_CLASS,
                        new String[] {"class", "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas"}),
                Map.entry(VerifiedWave2ModelingCommandExecutor.ATLAS_GET_LOCK, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas",
                    "getLockCachedAtlasImage",
                    "()Z"
                }),
                Map.entry(VerifiedWave2ModelingCommandExecutor.ATLAS_SET_LOCK, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas",
                    "setLockCachedAtlasImage",
                    "(Z)V"
                }),
                Map.entry(VerifiedWave2ModelingCommandExecutor.ATLAS_SET_DIRTY, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas",
                    "setDirty_cachedAtlasImage",
                    "(Z)V"
                }),
                Map.entry(VerifiedWave2ModelingCommandExecutor.ATLAS_UPDATE_TEXTURE, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas",
                    "updateTexture",
                    "(ZZLcom/live2d/util/a/a;)V"
                }),
                Map.entry(VerifiedWave2ModelingCommandExecutor.ATLAS_SETUP_CACHE, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas",
                    "setupCacheImage$cubism",
                    "(ZLcom/live2d/util/a/a;)V"
                }),
                Map.entry(VerifiedWave2ModelingCommandExecutor.TEX_MGR_TO_ATLAS, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/texture/CTextureManager",
                    "changeModelTextureInput_toAtlas",
                    "()V"
                }),
                Map.entry(VerifiedWave2ModelingCommandExecutor.TEX_MGR_TO_MODEL_IMAGE, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/texture/CTextureManager",
                    "changeModelTextureInput_toModelImage",
                    "()V"
                }),
                Map.entry(VerifiedWave2ModelingCommandExecutor.TEX_MGR_REINIT_INPUT, new String[] {
                    "method", "com/live2d/cubism/doc/model/texture/CTextureManager", "reinitModelTextureInput", "()V"
                }),
                Map.entry(VerifiedWave2ModelingCommandExecutor.TEX_MGR_REMOVE_ALL, new String[] {
                    "method", "com/live2d/cubism/doc/model/texture/CTextureManager", "removeAllTextureAtlas", "()V"
                }),
                Map.entry(
                        Aliases.EXTENDED_WARP_DEFORMER_CLASS,
                        new String[] {"class", "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerSource"}),
                Map.entry(Aliases.EXTENDED_AUTO_YURE_EXTENSION_CLASS, new String[] {
                    "class", "com/live2d/cubism/doc/model/extension/autoYure/CAutoYureConfigExtension"
                }),
                Map.entry(Aliases.EXTENDED_YURE_ROOT_DIRECTION_VALUE_OF, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/deformer/autoYure/YureRootDirection",
                    "valueOf",
                    "(Ljava/lang/String;)Lcom/live2d/cubism/doc/model/deformer/autoYure/YureRootDirection;"
                }),
                Map.entry(Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES, new String[] {
                    "method", "com/live2d/cubism/doc/model/CModelSource", "updateModelInstances", "()V"
                }),
                Map.entry(Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_21, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/io/IdConverter/d",
                    "a",
                    "(Ljava/lang/String;Z)Ljava/lang/String;"
                }),
                Map.entry(Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_30, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/io/IdConverter/d",
                    "b",
                    "(Ljava/lang/String;Z)Ljava/lang/String;"
                }),
                Map.entry(Aliases.EXTENDED_MODEL_SOURCE_GET_HANDLER, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/CModelSource",
                    "getHandler",
                    "()Lcom/live2d/cubism/doc/model/ModelHandler;"
                }),
                Map.entry(Aliases.EXTENDED_MODEL_HANDLER_CREATE_UNIQUE_ID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/ModelHandler",
                    "a",
                    "(Lcom/live2d/core/id/Id;Lcom/live2d/core/id/a;)Lcom/live2d/core/id/Id;"
                }),
                Map.entry(
                        Aliases.EXTENDED_ID_MAP_CTOR,
                        new String[] {"constructor", "com/live2d/core/id/f", "<init>", "()V"}),
                Map.entry(
                        Aliases.EXTENDED_ID_MAP_REGISTER,
                        new String[] {"method", "com/live2d/core/id/a", "a", "(Lcom/live2d/core/id/Id;)V"}),
                Map.entry(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_DEFORMERS, new String[] {
                    "method", "com/live2d/cubism/doc/model/CModelSource", "getAllDeformers", "()Ljava/util/List;"
                }),
                Map.entry(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_ART_MESHES, new String[] {
                    "method", "com/live2d/cubism/doc/model/CModelSource", "getAllArtMeshes", "()Ljava/util/List;"
                }),
                Map.entry(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_ART_PATHS, new String[] {
                    "method", "com/live2d/cubism/doc/model/CModelSource", "getAllArtPaths", "()Ljava/util/List;"
                }),
                Map.entry(Aliases.EXTENDED_DEFORMER_GET_ID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/deformer/ACDeformerSource",
                    "getId",
                    "()Lcom/live2d/cubism/doc/model/id/CDeformerId;"
                }),
                Map.entry(Aliases.EXTENDED_DEFORMER_SET_ID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/deformer/ACDeformerSource",
                    "setId",
                    "(Lcom/live2d/cubism/doc/model/id/CDeformerId;)V"
                }),
                Map.entry(Aliases.EXTENDED_DEFORMER_ID_CTOR, new String[] {
                    "constructor", "com/live2d/cubism/doc/model/id/CDeformerId", "<init>", "(Ljava/lang/String;)V"
                }),
                Map.entry(Aliases.EXTENDED_DRAWABLE_GET_ID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/drawable/ACDrawableSource",
                    "getId",
                    "()Lcom/live2d/cubism/doc/model/id/CDrawableId;"
                }),
                Map.entry(Aliases.EXTENDED_DRAWABLE_SET_ID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/drawable/ACDrawableSource",
                    "setId",
                    "(Lcom/live2d/cubism/doc/model/id/CDrawableId;)V"
                }),
                Map.entry(Aliases.EXTENDED_DRAWABLE_ID_CTOR, new String[] {
                    "constructor", "com/live2d/cubism/doc/model/id/CDrawableId", "<init>", "(Ljava/lang/String;)V"
                }),
                Map.entry(Aliases.EXTENDED_PARAMETER_GROUP_SET_ID, new String[] {
                    "method",
                    "com/live2d/cubism/doc/model/param/group/CParameterGroup",
                    "setId",
                    "(Lcom/live2d/cubism/doc/model/id/CParameterGroupId;)V"
                }),
                Map.entry(Aliases.EXTENDED_PARAMETER_GROUP_ID_CTOR, new String[] {
                    "constructor", "com/live2d/cubism/doc/model/id/CParameterGroupId", "<init>", "(Ljava/lang/String;)V"
                }),
                Map.entry(Aliases.EXTENDED_VIEW_CONTEXT_GET_COMPLETE_PACK, new String[] {
                    "method",
                    "com/live2d/cubism/view/context/CEViewContext",
                    "getCompletePack",
                    "()Lcom/live2d/cubism/pack/CECompletePack;"
                }),
                Map.entry(Aliases.EXTENDED_COMPLETE_PACK_GET_UPDATE_MANAGER, new String[] {
                    "method",
                    "com/live2d/cubism/pack/CECompletePack",
                    "getUpdateManager",
                    "()Lcom/live2d/cubism/CEUpdateManager;"
                }),
                Map.entry(
                        Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PART,
                        new String[] {"method", "com/live2d/cubism/CEUpdateManager", "updatePart", "(Z)V"}),
                Map.entry(
                        Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_DEFORMER,
                        new String[] {"method", "com/live2d/cubism/CEUpdateManager", "updateDeformer", "(Z)V"}),
                Map.entry(
                        Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PARAMETER,
                        new String[] {"method", "com/live2d/cubism/CEUpdateManager", "updateParameter", "(Z)V"}));
        for (final Map.Entry<String, String[]> entry : expected.entrySet()) {
            final JsonNode selector = selectors.get(entry.getKey());
            assertNotNull(selector, "extended family source is missing " + entry.getKey());
            final String[] contract = entry.getValue();
            assertEquals(contract[0], selector.path("kind").asText(), "kind drifted for " + entry.getKey());
            assertEquals(
                    contract[1], selector.path("ownerInternalName").asText(), "owner drifted for " + entry.getKey());
            if (contract.length > 2) {
                assertEquals(contract[2], selector.path("memberName").asText(), "member drifted for " + entry.getKey());
                assertEquals(
                        contract[3], selector.path("descriptor").asText(), "descriptor drifted for " + entry.getKey());
            }
        }
        // The ID-conversion singleton is only admissible as a public static host field of the converter.
        final JsonNode converter = selectors.get(Aliases.EXTENDED_CONVERT_ID_MODEL_INSTANCE);
        assertNotNull(converter, "extended family source is missing the ID-converter singleton");
        assertEquals("field", converter.path("kind").asText());
        assertEquals(
                "com/live2d/cubism/doc/model/io/IdConverter/CubismIdConverter",
                converter.path("ownerInternalName").asText());
        assertEquals("a", converter.path("memberName").asText());
        assertEquals(
                "Lcom/live2d/cubism/doc/model/io/IdConverter/CubismIdConverter;",
                converter.path("descriptor").asText());
        assertEquals(25, converter.path("requiredAccessFlags").asInt());
    }

    @Test
    void parameterSettingTargetsTheRequestedParameterAndRollsBackOnFailure() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        final EditorCommandResult applied = execute(
                executor, new EditorParameterSettingRequest("ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, true));
        assertEquals(EditorCommandResult.Status.EXECUTED, applied.status());
        assertEquals("Angle X", host.parameters.get(1).name(), "the mutation must hit the requested parameter");
        assertEquals(-30.0f, host.parameters.get(1).minValue());
        assertTrue(host.parameters.get(1).repeat());
        assertEquals("ParamAngleZ", host.parameters.get(0).name(), "index 0 must never be rewritten");
        assertFalse(host.editing, "a successful write must close the edit transaction");
        assertEquals(1, host.parameterPropertyEditorUpdateCalls, "must route through native property editor update");
        assertEquals(1, host.parameterPropertyEditorRebuildCalls, "must rebuild CParameterSet keeping current values");
        assertEquals(1, host.parameterPaletteRefreshes, "must refresh Parameter Palette UI");
        assertEquals(1, host.undoPosition, "must commit exactly one Undo transaction");
        assertTrue(
                host.lastAdmittedUndoTargets().contains(host.parameters.get(1)),
                "OPEN_PARAMETER_SETTING must admit native SimpleUndo for CParameterSource");

        // Explicit Undo/Redo verifies native GroupUndo restores CParameterSource and fires rebuild/refresh listener.
        host.undo();
        assertEquals("ParamAngleX", host.parameters.get(1).name());
        assertFalse(host.parameters.get(1).repeat());
        assertEquals(1, host.parameterUndoRedoRebuilds);
        assertEquals(2, host.parameterPaletteRefreshes);

        host.redo();
        assertEquals("Angle X", host.parameters.get(1).name());
        assertTrue(host.parameters.get(1).repeat());
        assertEquals(2, host.parameterUndoRedoRebuilds);
        assertEquals(3, host.parameterPaletteRefreshes);

        final EditorCommandResult unknown = execute(
                executor, new EditorParameterSettingRequest("ParamUnknown", "Angle Y", -10.0f, 0.0f, 10.0f, false));
        assertEquals(EditorCommandResult.Status.INVALID_STATE, unknown.status());
        assertEquals("ParamAngleZ", host.parameters.get(0).name(), "an unknown id must not fall back to index 0");
        assertEquals(-10.0f, host.parameters.get(0).minValue(), "an unknown id must leave index 0 untouched");

        host.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(
                                executor,
                                new EditorParameterSettingRequest("ParamAngleX", "Blocked", -20.0f, 0.0f, 20.0f, false))
                        .status(),
                "must fail closed when canvas edit mode is already active");
        host.editing = false;

        host.failOnParameterNameWrite = true;
        assertThrows(
                RuntimeException.class,
                () -> execute(
                        executor,
                        new EditorParameterSettingRequest("ParamAngleX", "Angle X 2", -20.0f, 0.0f, 20.0f, false)),
                "a refused host write must never be reported as EXECUTED");
        host.failOnParameterNameWrite = false;
        assertEquals("Angle X", host.parameters.get(1).name(), "the rollback must restore the overwritten name");
        assertEquals(-30.0f, host.parameters.get(1).minValue(), "rollback must restore the edited range");
        assertFalse(host.editing, "rollback must close the edit transaction");
    }

    @Test
    void parameterDetailedSettingUpdatesPrecisionAndDescriptionWithUndoAndRollback() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        final EditorCommandResult applied = execute(
                executor,
                new EditorParameterDetailedSettingRequest(
                        "ParamAngleX", "Angle X Fine", -30.0f, 0.0f, 30.0f, true, 4, "Fine head yaw"));
        assertEquals(EditorCommandResult.Status.EXECUTED, applied.status());
        assertEquals("Angle X Fine", host.parameters.get(1).name());
        assertEquals(-30.0f, host.parameters.get(1).minValue());
        assertEquals(0.0f, host.parameters.get(1).defaultValue());
        assertEquals(30.0f, host.parameters.get(1).maxValue());
        assertTrue(host.parameters.get(1).repeat());
        assertEquals(4, host.parameters.get(1).decimalPlaces());
        assertEquals((float) Math.pow(0.1, 4), host.parameters.get(1).getSnapEpsilon());
        assertEquals("Fine head yaw", host.parameters.get(1).description());
        assertFalse(host.editing);
        assertEquals(1, host.undoHistory.size(), "detailed setting must commit a single Undo entry");
        assertEquals(1, host.undoPosition);
        assertEquals(1, host.parameterPropertyEditorUpdateCalls);
        assertEquals(1, host.parameterPropertyEditorRebuildCalls);
        assertEquals(1, host.parameterPaletteRefreshes);
        assertTrue(host.lastAdmittedUndoTargets().contains(host.parameters.get(1)));

        // Single Undo restores core definition + metadata + snapEpsilon atomically.
        host.undo();
        assertEquals("ParamAngleX", host.parameters.get(1).name());
        assertFalse(host.parameters.get(1).repeat());
        assertEquals(1, host.parameters.get(1).decimalPlaces());
        assertEquals(0.1f, host.parameters.get(1).getSnapEpsilon());
        assertEquals("", host.parameters.get(1).description());
        assertEquals(1, host.parameterUndoRedoRebuilds);

        // Single Redo reapplies core definition + metadata + snapEpsilon atomically.
        host.redo();
        assertEquals("Angle X Fine", host.parameters.get(1).name());
        assertTrue(host.parameters.get(1).repeat());
        assertEquals(4, host.parameters.get(1).decimalPlaces());
        assertEquals((float) Math.pow(0.1, 4), host.parameters.get(1).getSnapEpsilon());
        assertEquals("Fine head yaw", host.parameters.get(1).description());
        assertEquals(2, host.parameterUndoRedoRebuilds);

        // Metadata-only update (core definition unchanged) also commits in a single Undo entry.
        final EditorCommandResult metadataOnly = execute(
                executor,
                new EditorParameterDetailedSettingRequest(
                        "ParamAngleX", "Angle X Fine", -30.0f, 0.0f, 30.0f, true, 2, "Metadata only"));
        assertEquals(EditorCommandResult.Status.EXECUTED, metadataOnly.status());
        assertEquals(2, host.parameters.get(1).decimalPlaces());
        assertEquals((float) Math.pow(0.1, 2), host.parameters.get(1).getSnapEpsilon());
        assertEquals("Metadata only", host.parameters.get(1).description());
        assertEquals(2, host.undoPosition);

        final EditorCommandResult unknown = execute(
                executor,
                new EditorParameterDetailedSettingRequest(
                        "ParamUnknown", "Angle Y", -10.0f, 0.0f, 10.0f, false, 2, "desc"));
        assertEquals(EditorCommandResult.Status.INVALID_STATE, unknown.status());

        // Readback mismatch after definition update compensates both core definition and metadata.
        host.ignoreParameterDescriptionWrite = true;
        assertThrows(
                IllegalStateException.class,
                () -> execute(
                        executor,
                        new EditorParameterDetailedSettingRequest(
                                "ParamAngleX", "Angle X Broken", -20.0f, 0.0f, 20.0f, false, 5, "Broken")));
        host.ignoreParameterDescriptionWrite = false;
        assertEquals("Angle X Fine", host.parameters.get(1).name());
        assertEquals(-30.0f, host.parameters.get(1).minValue());
        assertEquals(20.0f != host.parameters.get(1).maxValue(), true);
        assertEquals(2, host.parameters.get(1).decimalPlaces());
        assertEquals((float) Math.pow(0.1, 2), host.parameters.get(1).getSnapEpsilon());
        assertEquals("Metadata only", host.parameters.get(1).description());
        assertFalse(host.editing);
    }

    @Test
    void parameterSettingEnforcesNativeValidatorsPreservesBlendShapeTypeAndFailsClosedWithoutWriteContract() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        // 1. keysOutsideRange validator rejection -> INVALID_STATE, 0 side effects.
        host.validatorKeysOutsideRange = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorParameterSettingRequest("ParamAngleX", "Narrow", -5.0f, 0.0f, 5.0f, false))
                        .status());
        host.validatorKeysOutsideRange = false;
        assertEquals(0, host.parameterPropertyEditorUpdateCalls);
        assertEquals(0, host.undoHistory.size());
        assertEquals("ParamAngleX", host.parameters.get(1).name());

        // 2. allowRepeat rejection on BlendShape parameter -> INVALID_STATE, 0 side effects.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorParameterSettingRequest("ParamMorph", "Morph", 0.0f, 0.0f, 1.0f, true))
                        .status());
        assertEquals(0, host.parameterPropertyEditorUpdateCalls);
        assertEquals(0, host.undoHistory.size());
        assertTrue(host.parameters.get(2).isMorphTarget());

        // 3. Valid update on BlendShape parameter preserves ParameterType.BLEND_SHAPE.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorParameterSettingRequest("ParamMorph", "Morph Smile", 0.0f, 0.0f, 1.0f, false))
                        .status());
        assertEquals("Morph Smile", host.parameters.get(2).name());
        assertTrue(host.parameters.get(2).isMorphTarget(), "BlendShape type must be preserved");
        assertEquals(1, host.parameterPropertyEditorUpdateCalls);

        // 4. defaultChangeAffectsMorphTarget validator rejection -> INVALID_STATE, 0 side effects.
        host.validatorDefaultChangeAffectsMorphTarget = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(
                                executor,
                                new EditorParameterSettingRequest("ParamMorph", "Morph Shift", 0.0f, 0.5f, 1.0f, false))
                        .status());
        host.validatorDefaultChangeAffectsMorphTarget = false;
        assertEquals(1, host.parameterPropertyEditorUpdateCalls);
        assertEquals(0.0f, host.parameters.get(2).defaultValue());

        // 5. Missing/unauthorized EditorParameterDefinitionWriteSelectorContract -> UNAVAILABLE, no raw-setter
        // fallback.
        final VerifiedParameterSettingsCommandExecutor unauthorizedExecutor =
                host.parameterSettingsExecutor(false, true);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(
                                unauthorizedExecutor,
                                new EditorParameterSettingRequest(
                                        "ParamAngleX", "No Fallback", -10.0f, 0.0f, 10.0f, false))
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(
                                unauthorizedExecutor,
                                new EditorParameterDetailedSettingRequest(
                                        "ParamAngleX", "No Fallback", -10.0f, 0.0f, 10.0f, false, 3, "No Fallback"))
                        .status());
        assertEquals("ParamAngleX", host.parameters.get(1).name(), "must never fall back to raw setters");
        assertEquals(1, host.parameters.get(1).decimalPlaces());

        // 6. Missing METADATA_ALIASES -> normal request succeeds, detailed request fails closed with UNAVAILABLE.
        final VerifiedParameterSettingsCommandExecutor noMetadataExecutor = host.parameterSettingsExecutor(true, false);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(
                                noMetadataExecutor,
                                new EditorParameterDetailedSettingRequest(
                                        "ParamAngleX", "No Metadata", -10.0f, 0.0f, 10.0f, false, 3, "desc"))
                        .status());
        assertEquals("ParamAngleX", host.parameters.get(1).name());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                noMetadataExecutor,
                                new EditorParameterSettingRequest(
                                        "ParamAngleX", "Normal OK", -25.0f, 0.0f, 25.0f, false))
                        .status());
        assertEquals("Normal OK", host.parameters.get(1).name());
    }

    @Test
    void parameterGroupSettingTargetsTheRequestedGroupAndFailsClosedForUnknownGroup() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        final EditorCommandResult applied =
                execute(executor, new EditorParameterGroupSettingRequest("ParamGroup2", "Brows", "Brow parameters"));
        assertEquals(EditorCommandResult.Status.EXECUTED, applied.status());
        assertEquals("Brows", host.groups.get(1).name());
        assertEquals("Brow parameters", host.groups.get(1).description());
        assertEquals("Eyes", host.groups.get(0).name(), "index 0 must never be rewritten");
        assertTrue(
                host.lastAdmittedUndoTargets().contains(host.groups.get(1)),
                "OPEN_PARAMETER_GROUP_SETTING must admit native SimpleUndo for CParameterGroup");

        // Explicit Undo verifies native SimpleUndo restores CParameterGroup.
        final EditorCommandResult renamed = execute(
                executor, new EditorParameterGroupSettingRequest("ParamGroup2", "BrowsRenamed", "Updated desc"));
        assertEquals(EditorCommandResult.Status.EXECUTED, renamed.status());
        assertEquals("BrowsRenamed", host.groups.get(1).name());
        host.undo();
        assertEquals("Brows", host.groups.get(1).name());
        assertEquals("Brow parameters", host.groups.get(1).description());

        final EditorCommandResult unknown =
                execute(executor, new EditorParameterGroupSettingRequest("ParamGroup9", "Ears", ""));
        assertEquals(EditorCommandResult.Status.INVALID_STATE, unknown.status());
        assertEquals("Eyes", host.groups.get(0).name());
        assertEquals("Eye parameters", host.groups.get(0).description());

        host.failOnGroupDescriptionWrite = true;
        assertThrows(
                RuntimeException.class,
                () -> execute(
                        executor,
                        new EditorParameterGroupSettingRequest("ParamGroup2", "Brows 2", "Brow parameters 2")),
                "a refused host write must never be reported as EXECUTED");
        host.failOnGroupDescriptionWrite = false;
        assertEquals("Brows", host.groups.get(1).name(), "readback must prove the rollback restored the group");
        assertEquals("Brow parameters", host.groups.get(1).description());
    }

    @Test
    void parameterGroupSettingValidatesRenamesSyncsAndRollsBackIdChanges() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        // Duplicate ID is rejected by native ModelHandler before any mutation or undo admission.
        final int undoPosBeforeDuplicate = host.undoPosition;
        final EditorCommandResult duplicate = execute(
                executor,
                new EditorParameterGroupSettingRequest("ParamGroup2", "Brows", "Brow parameters", "ParamGroup1"));
        assertEquals(EditorCommandResult.Status.INVALID_STATE, duplicate.status());
        assertEquals("ParamGroup2", host.groups.get(1).getId().getIdString());
        assertEquals(undoPosBeforeDuplicate, host.undoPosition);
        assertEquals(0, host.paramInstanceUpdated);
        assertEquals(0, host.updateParameterCalls);

        // Invalid ID format is rejected by native ModelHandler.
        final EditorCommandResult invalid = execute(
                executor,
                new EditorParameterGroupSettingRequest("ParamGroup2", "Brows", "Brow parameters", "Bad Group!Id"));
        assertEquals(EditorCommandResult.Status.INVALID_STATE, invalid.status());
        assertEquals("ParamGroup2", host.groups.get(1).getId().getIdString());
        assertEquals(undoPosBeforeDuplicate, host.undoPosition);

        // Valid rename updates ID, name, description, and syncs param instance + Parameter panel.
        final EditorCommandResult renamed = execute(
                executor,
                new EditorParameterGroupSettingRequest("ParamGroup2", "Brows New", "Updated brows", "ParamGroupBrows"));
        assertEquals(EditorCommandResult.Status.EXECUTED, renamed.status());
        assertEquals("ParamGroupBrows", host.groups.get(1).getId().getIdString());
        assertEquals("Brows New", host.groups.get(1).name());
        assertEquals("Updated brows", host.groups.get(1).description());
        assertEquals(1, host.paramInstanceUpdated);
        assertTrue(host.lastUpdateParamInstanceFlag);
        assertEquals(1, host.updateParameterCalls);

        // Undo triggers GroupUndo listener to resync param instance + Parameter panel and restores old ID.
        host.undo();
        assertEquals("ParamGroup2", host.groups.get(1).getId().getIdString());
        assertEquals("Brows", host.groups.get(1).name());
        assertEquals("Brow parameters", host.groups.get(1).description());
        assertEquals(2, host.paramInstanceUpdated);
        assertEquals(2, host.updateParameterCalls);

        // Redo triggers GroupUndo listener again and reapplies renamed ID.
        host.redo();
        assertEquals("ParamGroupBrows", host.groups.get(1).getId().getIdString());
        assertEquals("Brows New", host.groups.get(1).name());
        assertEquals(3, host.paramInstanceUpdated);
        assertEquals(3, host.updateParameterCalls);

        // Failure mid-transaction rolls back ID, name, description, and resyncs instances.
        host.failOnGroupDescriptionWrite = true;
        final int paramUpdatesBeforeFailure = host.paramInstanceUpdated;
        final int panelUpdatesBeforeFailure = host.updateParameterCalls;
        assertThrows(
                RuntimeException.class,
                () -> execute(
                        executor,
                        new EditorParameterGroupSettingRequest(
                                "ParamGroupBrows", "Broken", "Will fail", "ParamGroupBroken")));
        host.failOnGroupDescriptionWrite = false;
        assertEquals("ParamGroupBrows", host.groups.get(1).getId().getIdString());
        assertEquals("Brows New", host.groups.get(1).name());
        assertEquals("Updated brows", host.groups.get(1).description());
        assertTrue(host.paramInstanceUpdated > paramUpdatesBeforeFailure);
        assertTrue(host.updateParameterCalls > panelUpdatesBeforeFailure);
    }

    @Test
    void parameterGroupSettingRenamesPublishLifecycleEventsAndHonorBeforeVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ParameterStructureLifecycleEvents lifecycleEvents = new ParameterStructureLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<ParameterStructureLifecycleEvent> observed = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            final CountDownLatch[] settled = {new CountDownLatch(1)};

            final RuntimeEventBroker.Owner vetoOwner = broker.admit("param-group.veto");
            broker.subscribe(vetoOwner.key(), ParameterStructureLifecycleEvent.BeforeVeto.class, event -> {
                observed.add(event);
                phases.add("BEFORE_VETO:"
                        + event.groupId().map(ParameterGroupId::value).orElse(""));
                if (shouldVeto.get()) {
                    event.cancel("group rename blocked");
                }
            });
            vetoOwner.activate();

            final RuntimeEventBroker.Owner obsOwner = broker.admit("param-group.obs");
            broker.subscribe(obsOwner.key(), ParameterStructureLifecycleEvent.Before.class, event -> {
                observed.add(event);
                phases.add(
                        "BEFORE:" + event.groupId().map(ParameterGroupId::value).orElse(""));
            });
            broker.subscribe(obsOwner.key(), ParameterStructureLifecycleEvent.On.class, event -> {
                observed.add(event);
                phases.add("ON:" + event.groupId().map(ParameterGroupId::value).orElse(""));
            });
            broker.subscribe(obsOwner.key(), ParameterStructureLifecycleEvent.After.class, event -> {
                observed.add(event);
                phases.add(
                        "AFTER:" + event.groupId().map(ParameterGroupId::value).orElse("") + ":" + event.succeeded());
                settled[0].countDown();
            });
            obsOwner.activate();

            final FakeHost host = new FakeHost();
            final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();
            executor.bindParameterStructureLifecycleEvents(lifecycleEvents, () -> "model-canonical-1");

            // 1. Vetoed rename: REJECTED, zero host mutations, zero undo entries, zero Before/On/After.
            final int undoPosBeforeVeto = host.undoPosition;
            final EditorCommandResult vetoed = execute(
                    executor,
                    new EditorParameterGroupSettingRequest(
                            "ParamGroup2", "Brows Blocked", "Blocked desc", "ParamGroupBlocked"));
            assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status());
            assertEquals("ParamGroup2", host.groups.get(1).getId().getIdString());
            assertEquals("Brows", host.groups.get(1).name());
            assertEquals("Brow parameters", host.groups.get(1).description());
            assertEquals(undoPosBeforeVeto, host.undoPosition, "vetoed rename must not record undo entries");
            assertEquals(List.of("BEFORE_VETO:ParamGroup2"), List.copyOf(phases));
            assertEquals(
                    ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                    observed.get(0).operation());
            assertEquals("model-canonical-1", observed.get(0).modelIdentity());
            assertEquals(Optional.of("Brows Blocked"), observed.get(0).groupName());

            // 2. Admitted rename of both ID and name: BeforeVeto & Before report old ID, On & After report new ID.
            phases.clear();
            observed.clear();
            shouldVeto.set(false);
            settled[0] = new CountDownLatch(1);
            final EditorCommandResult renamed = execute(
                    executor,
                    new EditorParameterGroupSettingRequest(
                            "ParamGroup2", "Brows Renamed", "Updated desc", "ParamGroupBrows"));
            assertEquals(EditorCommandResult.Status.EXECUTED, renamed.status());
            assertTrue(settled[0].await(5, TimeUnit.SECONDS), "expected ParameterStructureLifecycleEvent.After");
            assertEquals(
                    List.of(
                            "BEFORE_VETO:ParamGroup2",
                            "BEFORE:ParamGroup2",
                            "ON:ParamGroupBrows",
                            "AFTER:ParamGroupBrows:true"),
                    List.copyOf(phases));
            assertTrue(observed.stream()
                    .allMatch(e -> e.operation() == ParameterStructureLifecycleEvent.Operation.RENAME_GROUP));
            assertTrue(observed.stream().allMatch(e -> "model-canonical-1".equals(e.modelIdentity())));
            assertTrue(
                    observed.stream().allMatch(e -> Optional.of("Brows Renamed").equals(e.groupName())));

            // 3. Description-only edit: vetoed -> REJECTED with zero host mutation; admitted -> SET_GROUP_DESCRIPTION
            // 4-phase lifecycle.
            phases.clear();
            observed.clear();
            shouldVeto.set(true);
            final EditorCommandResult descVetoed = execute(
                    executor,
                    new EditorParameterGroupSettingRequest("ParamGroupBrows", "Brows Renamed", "Vetoed description"));
            assertEquals(EditorCommandResult.Status.REJECTED, descVetoed.status());
            assertEquals("Updated desc", host.groups.get(1).description());
            assertEquals(List.of("BEFORE_VETO:ParamGroupBrows"), List.copyOf(phases));

            phases.clear();
            observed.clear();
            shouldVeto.set(false);
            settled[0] = new CountDownLatch(1);
            final EditorCommandResult descOnly = execute(
                    executor,
                    new EditorParameterGroupSettingRequest(
                            "ParamGroupBrows", "Brows Renamed", "Description only update"));
            assertEquals(EditorCommandResult.Status.EXECUTED, descOnly.status());
            assertEquals("Description only update", host.groups.get(1).description());
            assertTrue(settled[0].await(5, TimeUnit.SECONDS), "expected SET_GROUP_DESCRIPTION After event");
            assertEquals(
                    List.of(
                            "BEFORE_VETO:ParamGroupBrows",
                            "BEFORE:ParamGroupBrows",
                            "ON:ParamGroupBrows",
                            "AFTER:ParamGroupBrows:true"),
                    List.copyOf(phases));
            assertTrue(observed.stream()
                    .allMatch(e -> e.operation() == ParameterStructureLifecycleEvent.Operation.SET_GROUP_DESCRIPTION));
            assertTrue(observed.stream().allMatch(e -> "model-canonical-1".equals(e.modelIdentity())));
            assertTrue(
                    observed.stream().allMatch(e -> Optional.of("Brows Renamed").equals(e.groupName())));

            // 4. Failed rename rolls back and publishes After(succeeded=false) with old ID.
            phases.clear();
            observed.clear();
            settled[0] = new CountDownLatch(1);
            host.failOnGroupDescriptionWrite = true;
            assertThrows(
                    RuntimeException.class,
                    () -> execute(
                            executor,
                            new EditorParameterGroupSettingRequest(
                                    "ParamGroupBrows", "Will Rollback", "Failing desc", "ParamGroupFail")));
            host.failOnGroupDescriptionWrite = false;
            assertTrue(settled[0].await(5, TimeUnit.SECONDS), "expected failed After event");
            assertEquals(
                    List.of("BEFORE_VETO:ParamGroupBrows", "BEFORE:ParamGroupBrows", "AFTER:ParamGroupBrows:false"),
                    List.copyOf(phases));
            assertEquals("ParamGroupBrows", host.groups.get(1).getId().getIdString());
            assertEquals("Brows Renamed", host.groups.get(1).name());

            // 5. Throwing modelIdentitySupplier falls back to a non-blank safe identity.
            phases.clear();
            observed.clear();
            settled[0] = new CountDownLatch(1);
            executor.bindParameterStructureLifecycleEvents(lifecycleEvents, () -> {
                throw new IllegalStateException("no canonical model identity");
            });
            final EditorCommandResult fallbackRename = execute(
                    executor,
                    new EditorParameterGroupSettingRequest("ParamGroupBrows", "Brows Fallback", "Fallback desc"));
            assertEquals(EditorCommandResult.Status.EXECUTED, fallbackRename.status());
            assertTrue(settled[0].await(5, TimeUnit.SECONDS), "expected fallback rename After event");
            assertFalse(observed.isEmpty());
            assertTrue(observed.stream().allMatch(e -> !e.modelIdentity().isBlank()));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void morphTargetConstraintEditFiltersMultiSelectionBatchesUndoAndSyncsInstancesAndInspector() {
        final FakeHost host = new FakeHost();
        final FakeParameterControllableSource eligibleA =
                FakeParameterControllableSource.isolated("ArtMeshA", "guid-a", true, Set.of("ParamMorph"));
        final FakeParameterControllableSource unsupported =
                FakeParameterControllableSource.isolated("ArtMeshUnsupported", "guid-u", false, Set.of("ParamMorph"));
        final FakeParameterControllableSource unbound =
                FakeParameterControllableSource.isolated("ArtMeshUnbound", "guid-ub", true, Set.of("ParamOther"));
        final FakeParameterControllableSource eligibleB =
                FakeParameterControllableSource.isolated("ArtMeshB", "guid-b", true, Set.of("ParamMorph"));
        host.selected.clear();
        host.selected.add(new FakeImageCanvas()); // non-controllable
        host.selected.add(unsupported);
        host.selected.add(unbound);
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        // When no selected objects are eligible, fail closed without opening an undo transaction.
        final int undoPosBefore = host.undoPosition;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.25f))
                        .status());
        assertEquals(undoPosBefore, host.undoPosition);
        assertEquals(0, host.modelInstancesUpdated);
        assertEquals(0, host.inspectorRefreshes);

        // Mixed selection: ADD applies only to eligibleA and eligibleB inside a single GroupUndo.
        host.selected.add(eligibleA);
        host.selected.add(eligibleB);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.25f))
                        .status());
        assertEquals(undoPosBefore + 1, host.undoPosition, "multi-object ADD must merge into a single GroupUndo");
        assertEquals(1, eligibleA.constraints().size());
        assertEquals(1, eligibleB.constraints().size());
        assertTrue(unsupported.constraints().isEmpty(), "unsupported BlendShape object must not receive constraints");
        assertTrue(unbound.constraints().isEmpty(), "unbound morph target object must not receive constraints");
        assertEquals(1, host.modelInstancesUpdated);
        assertEquals(1, host.inspectorRefreshes);

        // Undo reverts both eligible objects in one step and fires GroupUndo listener to sync model + inspector.
        host.undo();
        assertTrue(eligibleA.constraints().isEmpty());
        assertTrue(eligibleB.constraints().isEmpty());
        assertEquals(2, host.modelInstancesUpdated);
        assertEquals(2, host.inspectorRefreshes);

        // Redo restores both eligible objects and fires GroupUndo listener again.
        host.redo();
        assertEquals(1, eligibleA.constraints().size());
        assertEquals(1, eligibleB.constraints().size());
        assertEquals(3, host.modelInstancesUpdated);
        assertEquals(3, host.inspectorRefreshes);

        // CLEAR applies to all BlendShape-supported objects (including unbound, excluding unsupported).
        unbound.constraints().add(new FakeConstraint("ParamOther", "ParamAngleX", 0.2f, 0.5f));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.CLEAR, null, null, 0.0f, 0.0f))
                        .status());
        assertTrue(eligibleA.constraints().isEmpty());
        assertTrue(eligibleB.constraints().isEmpty());
        assertTrue(unbound.constraints().isEmpty());
        assertEquals(4, host.modelInstancesUpdated);
        assertEquals(4, host.inspectorRefreshes);
    }

    @Test
    void morphTargetConstraintEditsTargetTheSelectedConstraintSet() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.25f))
                        .status());
        assertEquals(1, host.constraints.size(), "ADD must add exactly one constraint to the selected set");
        assertEquals("ParamMorph", host.constraints.get(0).morphTargetId());
        assertEquals("ParamAngleX", host.constraints.get(0).constraintId());
        assertEquals(0.5f, host.constraints.get(0).key());
        assertTrue(
                host.lastAdmittedUndoTargets().stream().anyMatch(FakeConstraintSet.class::isInstance),
                "SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG must admit native SimpleUndo for constraint set");

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.REMOVE,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.25f))
                        .status());
        assertTrue(host.constraints.isEmpty(), "REMOVE must drop the matched constraint");

        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.REMOVE,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.25f))
                        .status(),
                "REMOVE without a matching constraint must fail closed");
        assertFalse(host.editing, "a refused REMOVE must not leave an open edit transaction");

        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamUnknown",
                                        0.5f,
                                        0.25f))
                        .status(),
                "an unresolved constraint parameter must fail closed");
        assertTrue(host.constraints.isEmpty(), "a refused ADD must not add anything");

        execute(
                executor,
                new EditorMorphTargetConstraintEditRequest(
                        EditorMorphTargetConstraintEditRequest.Action.ADD, "ParamMorph", "ParamAngleX", 0.5f, 0.25f));
        execute(
                executor,
                new EditorMorphTargetConstraintEditRequest(
                        EditorMorphTargetConstraintEditRequest.Action.ADD, "ParamMorph", "ParamAngleZ", 0.6f, 0.75f));
        assertEquals(2, host.constraints.size());

        host.failOnConstraintRemove = true;
        assertThrows(
                RuntimeException.class,
                () -> execute(
                        executor,
                        new EditorMorphTargetConstraintEditRequest(
                                EditorMorphTargetConstraintEditRequest.Action.REMOVE,
                                "ParamMorph",
                                "ParamAngleX",
                                0.5f,
                                0.25f)),
                "a silent host remove no-op must fail readback and roll back");
        host.failOnConstraintRemove = false;
        assertEquals(2, host.constraints.size());
        assertFalse(host.editing, "rollback after a remove readback mismatch must close the edit transaction");

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.CLEAR, null, null, 0.0f, 0.5f))
                        .status());
        assertTrue(host.constraints.isEmpty(), "CLEAR must empty the real constraint set");

        host.selected.clear();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.CLEAR, null, null, 0.0f, 0.5f))
                        .status(),
                "no selected parameter-controllable source must fail closed");
    }

    @Test
    void morphTargetConstraintRemoveIsKeyScopedAndPreservesSiblings() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        -1.0f,
                                        0.2f))
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.0f,
                                        0.5f))
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        1.0f,
                                        0.9f))
                        .status());
        assertEquals(3, host.constraints.size());

        // Removing 0.0f must only remove the 0.0f key and preserve -1.0f and 1.0f intact.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.REMOVE,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.0f,
                                        0.0f))
                        .status());
        assertEquals(2, host.constraints.size());
        assertEquals(-1.0f, host.constraints.get(0).key());
        assertEquals(0.2f, host.constraints.get(0).blendWeight());
        assertEquals(1.0f, host.constraints.get(1).key());
        assertEquals(0.9f, host.constraints.get(1).blendWeight());

        // Removing a non-existent key on the same parameter pair must return INVALID_STATE and close the transaction.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.REMOVE,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.0f))
                        .status());
        assertFalse(host.editing, "a refused key-scoped REMOVE must not leave an open edit transaction");
        assertEquals(2, host.constraints.size());
    }

    @Test
    void morphTargetConstraintAddUpsertsExistingKeyWithUndoRedoAndRollbackOnFailure() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        -1.0f,
                                        0.9f))
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.25f))
                        .status());
        assertEquals(2, host.constraints.size());

        // Updating existing key 0.5f from 0.25f -> 0.75f succeeds and preserves sibling -1.0f.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.75f))
                        .status());
        assertEquals(2, host.constraints.size());
        assertEquals(-1.0f, host.constraints.get(0).key());
        assertEquals(0.9f, host.constraints.get(0).blendWeight());
        assertEquals(0.5f, host.constraints.get(1).key());
        assertEquals(0.75f, host.constraints.get(1).blendWeight());

        // Undo restores 0.5f back to 0.25f; redo reapplies 0.75f.
        host.undo();
        assertEquals(2, host.constraints.size());
        assertEquals(0.5f, host.constraints.get(1).key());
        assertEquals(0.25f, host.constraints.get(1).blendWeight());

        host.redo();
        assertEquals(2, host.constraints.size());
        assertEquals(0.5f, host.constraints.get(1).key());
        assertEquals(0.75f, host.constraints.get(1).blendWeight());

        // If tryAdd returns false after pre-removing the conflicting key, rollback restores the original key intact.
        host.failOnConstraintTryAdd = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(
                                executor,
                                new EditorMorphTargetConstraintEditRequest(
                                        EditorMorphTargetConstraintEditRequest.Action.ADD,
                                        "ParamMorph",
                                        "ParamAngleX",
                                        0.5f,
                                        0.1f))
                        .status());
        host.failOnConstraintTryAdd = false;
        assertFalse(host.editing, "rollback after tryAdd failure must close the edit transaction");
        assertEquals(2, host.constraints.size());
        assertEquals(-1.0f, host.constraints.get(0).key());
        assertEquals(0.9f, host.constraints.get(0).blendWeight());
        assertEquals(0.5f, host.constraints.get(1).key());
        assertEquals(0.75f, host.constraints.get(1).blendWeight());
    }

    @Test
    void morphTargetConstraintReadbackDetectsSilentSingleKeyRemoveOrWeightMismatchWithSiblings() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.parameterSettingsExecutor();

        execute(
                executor,
                new EditorMorphTargetConstraintEditRequest(
                        EditorMorphTargetConstraintEditRequest.Action.ADD, "ParamMorph", "ParamAngleX", -1.0f, 0.4f));
        execute(
                executor,
                new EditorMorphTargetConstraintEditRequest(
                        EditorMorphTargetConstraintEditRequest.Action.ADD, "ParamMorph", "ParamAngleX", 0.5f, 0.25f));
        assertEquals(2, host.constraints.size());

        // Silent host no-op on single-key REMOVE with sibling key present must fail readback and roll back.
        host.failOnConstraintRemove = true;
        assertThrows(
                RuntimeException.class,
                () -> execute(
                        executor,
                        new EditorMorphTargetConstraintEditRequest(
                                EditorMorphTargetConstraintEditRequest.Action.REMOVE,
                                "ParamMorph",
                                "ParamAngleX",
                                0.5f,
                                0.0f)));
        host.failOnConstraintRemove = false;
        assertFalse(host.editing);
        assertEquals(2, host.constraints.size());

        // Silent wrong-weight write on ADD with sibling key present must fail readback and roll back to 0.25f.
        host.corruptConstraintBlendWeight = true;
        assertThrows(
                RuntimeException.class,
                () -> execute(
                        executor,
                        new EditorMorphTargetConstraintEditRequest(
                                EditorMorphTargetConstraintEditRequest.Action.ADD,
                                "ParamMorph",
                                "ParamAngleX",
                                0.5f,
                                0.8f)));
        host.corruptConstraintBlendWeight = false;
        assertFalse(host.editing);
        assertEquals(2, host.constraints.size());
        assertEquals(-1.0f, host.constraints.get(0).key());
        assertEquals(0.4f, host.constraints.get(0).blendWeight());
        assertEquals(0.5f, host.constraints.get(1).key());
        assertEquals(0.25f, host.constraints.get(1).blendWeight());
    }

    @Test
    void convertIdModelConvertsAllSixScopesAlongRequestedDirectionWithUndoDeduplicationAndRefresh() {
        final FakeHost host = new FakeHost();
        final VerifiedValidationAndToolsCommandExecutor executor = host.validationAndToolsExecutor();

        // Start with Cubism 3.0 IDs across all 6 scopes (plus __RootPart__ sentinel) and convert TO_21.
        host.idConvertEvents.clear();
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_21))
                        .status());
        assertEquals(0, host.to30Calls, "TO_21 must never invoke convert-to-30 (d.b)");
        assertTrue(host.to21Calls > 0, "TO_21 must invoke convert-to-21 (d.a)");
        assertEquals("PARAM_ANGLE_Z", host.parameters.get(0).getId().getIdString());
        assertEquals("PARAM_ANGLE_X", host.parameters.get(1).getId().getIdString());
        assertEquals("PARAM_MORPH", host.parameters.get(2).getId().getIdString());
        assertEquals("__RootPart__", host.parts.get(0).getId().getIdString(), "root part sentinel must stay unchanged");
        assertEquals("PART_BODY", host.parts.get(1).getId().getIdString());
        assertEquals("DEFORMER_HEAD", host.deformers.get(0).getId().getIdString());
        assertEquals("ARTMESH_EYE", host.artMeshes.get(0).getId().getIdString());
        assertEquals("ARTPATH_HAIR", host.artPaths.get(0).getId().getIdString());
        assertEquals("PARAM_GROUP_1", host.groups.get(0).getId().getIdString());
        assertEquals("PARAM_GROUP_2", host.groups.get(1).getId().getIdString());
        assertEquals(1, host.undoPosition);
        assertEquals(9, host.lastAdmittedUndoTargets().size(), "every mutated object must admit a SimpleUndo snapshot");
        assertEquals(1, host.lastModified);
        assertEquals(1, host.modelInstancesUpdated);
        assertEquals(1, host.updatePartCalls);
        assertEquals(1, host.updateDeformerCalls);
        assertEquals(1, host.updateParameterCalls);
        assertFalse(host.editing);
        final int updateInstancesIdx = host.idConvertEvents.indexOf("updateModelInstances");
        final int updatePartIdx = host.idConvertEvents.indexOf("updatePart");
        final int updateDeformerIdx = host.idConvertEvents.indexOf("updateDeformer");
        final int updateParameterIdx = host.idConvertEvents.indexOf("updateParameter");
        final int endEditIdx = host.idConvertEvents.indexOf("endEdit");
        assertTrue(updateInstancesIdx >= 0 && updateInstancesIdx < updatePartIdx, "updateModelInstances before panels");
        assertTrue(updatePartIdx < endEditIdx && updateDeformerIdx < endEditIdx && updateParameterIdx < endEditIdx);

        // Single Ctrl+Z undo atomically restores all 6 object types via SimpleUndo snapshots.
        host.undo();
        assertEquals("ParamAngleZ", host.parameters.get(0).getId().getIdString());
        assertEquals("PartBody", host.parts.get(1).getId().getIdString());
        assertEquals("DeformerHead", host.deformers.get(0).getId().getIdString());
        assertEquals("ArtmeshEye", host.artMeshes.get(0).getId().getIdString());
        assertEquals("ArtpathHair", host.artPaths.get(0).getId().getIdString());
        assertEquals("ParamGroup1", host.groups.get(0).getId().getIdString());
        assertEquals(0, host.undoPosition);

        // Re-apply TO_21, then convert TO_30 and verify only convert-to-30 (d.b) is called.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_21))
                        .status());
        host.to21Calls = 0;
        host.to30Calls = 0;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_30))
                        .status());
        assertEquals(0, host.to21Calls, "TO_30 must never invoke convert-to-21 (d.a)");
        assertTrue(host.to30Calls > 0, "TO_30 must invoke convert-to-30 (d.b)");
        assertEquals("ParamAngleZ", host.parameters.get(0).getId().getIdString());
        assertEquals("PartBody", host.parts.get(1).getId().getIdString());
        assertEquals("DeformerHead", host.deformers.get(0).getId().getIdString());
        assertEquals("ArtmeshEye", host.artMeshes.get(0).getId().getIdString());
        assertEquals("ArtpathHair", host.artPaths.get(0).getId().getIdString());
        assertEquals("ParamGroup1", host.groups.get(0).getId().getIdString());

        // No-op conversion (all IDs already in 3.0 format) must not open or commit an empty GroupUndo.
        final int undoPosBeforeNoOp = host.undoPosition;
        final int lastModBeforeNoOp = host.lastModified;
        final int instancesBeforeNoOp = host.modelInstancesUpdated;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_30))
                        .status());
        assertEquals(undoPosBeforeNoOp, host.undoPosition, "no-op must not commit an empty undo group");
        assertEquals(lastModBeforeNoOp, host.lastModified, "no-op must not mark document dirty");
        assertEquals(instancesBeforeNoOp, host.modelInstancesUpdated, "no-op must not refresh model instances");

        // Mid-edit failure restores original IDs and rolls back the Undo group.
        host.failOnPartIdWrite = true;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(
                        new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_21), null));
        host.failOnPartIdWrite = false;
        assertEquals("ParamAngleZ", host.parameters.get(0).getId().getIdString());
        assertEquals("PartBody", host.parts.get(1).getId().getIdString());
        assertEquals(undoPosBeforeNoOp, host.undoPosition);
        assertFalse(host.editing);

        FakeIdConverterEngine.INSTANCE = null;
        try {
            assertEquals(
                    EditorCommandResult.Status.INVALID_STATE,
                    execute(executor, new EditorConvertIdModelRequest()).status(),
                    "a missing host ID converter singleton must fail closed");
        } finally {
            FakeIdConverterEngine.INSTANCE = new FakeIdConverterEngine();
        }
    }

    @Test
    void convertIdModelHonorsExplicitScopesAndDeduplicatesCollidingIds() {
        final FakeHost host = new FakeHost();
        // Add a second parameter whose TO_21 conversion collides with the first parameter.
        host.parameters.add(new FakeParameter(
                new FakeParameterId("Param_AngleZ"),
                new FakeParameterGuid("guid-angle-z-dup"),
                "Param_AngleZ",
                -10.0f,
                10.0f,
                0.0f,
                false));
        final VerifiedValidationAndToolsCommandExecutor executor = host.validationAndToolsExecutor();

        final EditorConvertIdModelRequest scopedRequest = new EditorConvertIdModelRequest(
                EditorConvertIdModelRequest.Direction.TO_21,
                Set.of(
                        EditorConvertIdModelRequest.TargetScope.PARAMETER,
                        EditorConvertIdModelRequest.TargetScope.PART));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, scopedRequest).status());

        // Scoped objects converted with collision deduplication; unscoped objects untouched.
        assertEquals("PARAM_ANGLE_Z", host.parameters.get(0).getId().getIdString());
        assertEquals("PARAM_ANGLE_Z2", host.parameters.get(3).getId().getIdString());
        assertEquals("PART_BODY", host.parts.get(1).getId().getIdString());
        assertEquals("DeformerHead", host.deformers.get(0).getId().getIdString());
        assertEquals("ArtmeshEye", host.artMeshes.get(0).getId().getIdString());
        assertEquals("ArtpathHair", host.artPaths.get(0).getId().getIdString());
        assertEquals("ParamGroup1", host.groups.get(0).getId().getIdString());
        assertEquals(
                5, host.lastAdmittedUndoTargets().size(), "only 4 parameters + 1 non-root part should register undo");
        assertEquals(1, host.modelInstancesUpdated);
        assertEquals(1, host.updatePartCalls);
        assertEquals(
                0, host.updateDeformerCalls, "deformer panel should not refresh when only PARAMETER and PART changed");
        assertEquals(1, host.updateParameterCalls);
    }

    @Test
    void convertIdModelResynchronizesModelInstancesOnPostMutationRollbackAndRegistersUnchangedIds() {
        final FakeHost host = new FakeHost();
        final VerifiedValidationAndToolsCommandExecutor executor = host.validationAndToolsExecutor();

        // 1. Failure during panel refresh after updateModelInstances must restore IDs, resync model instances,
        // and roll back the Undo group so derived host model instances are never left stale.
        final int undoPosBefore = host.undoPosition;
        host.failOnceOnUpdateDeformer = true;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(
                        new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_21), null));
        assertEquals("ParamAngleZ", host.parameters.get(0).getId().getIdString());
        assertEquals("PartBody", host.parts.get(1).getId().getIdString());
        assertEquals("DeformerHead", host.deformers.get(0).getId().getIdString());
        assertEquals(
                2,
                host.modelInstancesUpdated,
                "rollback after panel refresh failure must re-run updateModelInstances to resync derived state");
        assertEquals(
                List.of("ParamAngleZ", "ParamAngleX", "ParamMorph"),
                host.lastSyncedParameterIds,
                "final updateModelInstances call must observe the restored IDs");
        assertEquals(undoPosBefore, host.undoPosition);
        assertFalse(host.editing);

        // 2. Failure during updateModelInstances itself must also restore IDs, attempt resync, and roll back Undo.
        host.modelInstancesUpdated = 0;
        host.lastSyncedParameterIds = List.of();
        host.failOnceOnUpdateModelInstances = true;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(
                        new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_21), null));
        assertEquals("ParamAngleZ", host.parameters.get(0).getId().getIdString());
        assertEquals(
                1,
                host.modelInstancesUpdated,
                "rollback after updateModelInstances failure must resynchronize restored IDs");
        assertEquals(List.of("ParamAngleZ", "ParamAngleX", "ParamMorph"), host.lastSyncedParameterIds);
        assertEquals(undoPosBefore, host.undoPosition);
        assertFalse(host.editing);

        // 3. Deduplication edge: if createUniqueId returns null for an item, its unchanged oldId must be
        // registered in idMap so a later item converting to that ID cannot collide with it.
        final FakeHost dedupHost = new FakeHost();
        dedupHost.parameters.clear();
        dedupHost.parameters.add(new FakeParameter(
                new FakeParameterId("PARAM_KEEP"),
                new FakeParameterGuid("guid-keep"),
                "PARAM_KEEP",
                -1.0f,
                1.0f,
                0.0f,
                false));
        dedupHost.returnNullOnCreateUniqueIdCandidate = "ParamKeep";
        final VerifiedValidationAndToolsCommandExecutor dedupExecutor = dedupHost.validationAndToolsExecutor();
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                dedupExecutor,
                                new EditorConvertIdModelRequest(
                                        EditorConvertIdModelRequest.Direction.TO_30,
                                        Set.of(EditorConvertIdModelRequest.TargetScope.PARAMETER)))
                        .status());
        assertEquals("PARAM_KEEP", dedupHost.parameters.get(0).getId().getIdString());
        assertTrue(
                dedupHost.registeredIdMapEntries.contains("PARAM_KEEP"),
                "unchanged oldIdObj must be registered in idMap when createUniqueId returns null");
    }

    @Test
    void modelingStatisticsComputesStructuredStatisticsHeadlesslyWithoutOpeningPalette() {
        final FakeHost host = new FakeHost();
        final VerifiedValidationAndToolsCommandExecutor executor = host.validationAndToolsExecutor();

        final EditorModelingStatisticsResult result =
                executor.executeModelingStatistics(new EditorModelingStatisticsRequest(true));
        assertEquals(EditorCommandResult.Status.EXECUTED, result.commandResult().status());
        assertTrue(result.statistics().isPresent());
        assertEquals(3, result.statistics().get().parameterCount());
        assertEquals(1, result.statistics().get().partCount());
        assertEquals(0, host.statisticsWrites, "must compute statistics headlessly without mutating palette UI");

        host.activeModel = null;
        final EditorModelingStatisticsResult noModel =
                executor.executeModelingStatistics(new EditorModelingStatisticsRequest(true));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                noModel.commandResult().status());
        assertTrue(noModel.statistics().isEmpty());
    }

    @Test
    void validateDeformerAndParameterMappingDialogsReturnStructuredReportsHeadlessly() {
        final FakeHost host = new FakeHost();
        final VerifiedValidationAndToolsCommandExecutor executor = host.validationAndToolsExecutor();

        final EditorDeformerValidationResult deformerResult =
                executor.executeDeformerValidation(new EditorValidateDeformerDialogRequest());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                deformerResult.commandResult().status());
        assertTrue(deformerResult.report().isPresent());
        assertTrue(deformerResult.report().get().isValid());

        final EditorParameterMappingValidationResult mappingResult =
                executor.executeParameterMappingValidation(new EditorValidateParameterMappingDialogRequest());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                mappingResult.commandResult().status());
        assertTrue(mappingResult.report().isPresent());
        assertTrue(mappingResult.report().get().isValid());

        host.activeModel = null;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                executor.executeDeformerValidation(new EditorValidateDeformerDialogRequest())
                        .commandResult()
                        .status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                executor.executeParameterMappingValidation(new EditorValidateParameterMappingDialogRequest())
                        .commandResult()
                        .status());
    }

    @Test
    void showViewerReorganizesTrackCursorSettingsHeadlesslyAndGuardsViewerLaunch() {
        final FakeHost host = new FakeHost();
        host.headless = true;
        final VerifiedValidationAndToolsCommandExecutor executor = host.validationAndToolsExecutor();

        final List<String> initialSettings = List.copyOf(host.viewerSetting.trackCursorSettings());
        assertEquals(List.of("StaleParam", "ParamAngleZ"), initialSettings);

        // Active edit state must fail closed with INVALID_STATE before mutating viewer settings.
        host.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorShowViewerRequest(true)).status());
        host.editing = false;
        assertEquals(0, host.reorganizeCalls);
        assertEquals(0, host.lastModified);
        assertEquals(0, host.undoPosition);
        assertEquals(initialSettings, host.viewerSetting.trackCursorSettings());

        // Explicit reorganizeTrackCursorSettings=true works headlessly in a SimpleUndo transaction.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorShowViewerRequest(true)).status());
        assertEquals(1, host.reorganizeCalls);
        assertEquals(0, host.showViewerLaunches);
        assertEquals(1, host.undoPosition);
        assertEquals(1, host.lastModified, "reorganizing track cursor settings must mark the document dirty");
        assertFalse(host.editing, "reorganize transaction must close the edit state");
        assertEquals(List.of("ParamAngleZ", "ParamAngleX", "ParamMorph"), host.viewerSetting.trackCursorSettings());
        assertTrue(
                host.lastAdmittedUndoTargets().contains(host.viewerSetting),
                "SHOW_VIEWER reorganize must admit native SimpleUndo for ModelViewerSetting");

        // Single Undo restores the exact pre-reorganize track cursor settings list.
        host.undo();
        assertEquals(0, host.undoPosition);
        assertEquals(initialSettings, host.viewerSetting.trackCursorSettings());

        // Mid-reorganize failure rolls back the mutated ModelViewerSetting via SimpleUndo.
        host.failOnViewerSettingReorganize = true;
        assertThrows(VerifiedAccessException.class, () -> executor.execute(new EditorShowViewerRequest(true), null));
        host.failOnViewerSettingReorganize = false;
        assertEquals(initialSettings, host.viewerSetting.trackCursorSettings());
        assertEquals(0, host.undoPosition);
        assertEquals(1, host.lastModified, "failed reorganize must not mark the document dirty");
        assertFalse(host.editing, "failed reorganize must close the edit state");

        // Unverified rollback (when SimpleUndo fails to restore ModelViewerSetting) must fail closed with
        // RollbackFailed.
        host.failOnViewerSettingReorganize = true;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> executor.execute(new EditorShowViewerRequest(true), null),
                "showViewer reorganize rollback readback must fail closed when settings are not restored");
        host.suppressUndo = false;
        host.failOnViewerSettingReorganize = false;
        host.viewerSetting.restore(List.of(
                new FakeTrackCursorSetting(new FakeParameterGuid("guid-angle-z"), "X", 1.0f),
                new FakeTrackCursorSetting(new FakeParameterGuid("guid-angle-x"), "Y", 1.0f),
                new FakeTrackCursorSetting(new FakeParameterGuid("guid-morph"), "NONE", 1.0f)));

        // Already-matching track cursor settings must short-circuit as a no-op without Undo or dirty mark.
        final int reorganizeBeforeNoOp = host.reorganizeCalls;
        final int undoBeforeNoOp = host.undoPosition;
        final int dirtyBeforeNoOp = host.lastModified;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorShowViewerRequest(true)).status());
        assertEquals(reorganizeBeforeNoOp, host.reorganizeCalls, "already-sorted settings must not reorganize");
        assertEquals(undoBeforeNoOp, host.undoPosition, "no-op reorganize must not create an Undo entry");
        assertEquals(dirtyBeforeNoOp, host.lastModified, "no-op reorganize must not mark the document dirty");
        assertFalse(host.editing);

        // Empty parameter list with empty viewer settings must also short-circuit as a no-op.
        host.parameters.clear();
        host.viewerSetting.restore(List.of());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorShowViewerRequest(true)).status());
        assertEquals(reorganizeBeforeNoOp, host.reorganizeCalls, "empty settings and empty parameters must be a no-op");
        assertEquals(undoBeforeNoOp, host.undoPosition, "empty no-op reorganize must not create an Undo entry");
        assertEquals(dirtyBeforeNoOp, host.lastModified, "empty no-op reorganize must not mark the document dirty");
        assertFalse(host.editing);

        // Explicit reorganizeTrackCursorSettings=false fails closed in headless mode.
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(executor, new EditorShowViewerRequest(false)).status());
        assertEquals(0, host.showViewerLaunches);

        // In non-headless mode, reorganizeTrackCursorSettings=false invokes CEAppCtrl.command_showViewer().
        host.headless = false;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorShowViewerRequest(false)).status());
        assertEquals(1, host.showViewerLaunches);
    }

    @Test
    void blendShapeInterpolatesSelectedFormsRejectsFormAnimationViewAndRollsBackOnFailure() {
        final FakeHost host = new FakeHost();
        final FakeParameterControllableSource first = new FakeParameterControllableSource("ArtMesh0", "guid-mesh-0");
        final FakeParameterControllableSource second = new FakeParameterControllableSource("ArtMesh1", "guid-mesh-1");
        final FakeForm firstKeyform = new FakeForm(new float[] {1.0f, 2.0f});
        final FakeForm firstCalculated = new FakeForm(new float[] {10.0f, 20.0f});
        final FakeForm secondKeyform = new FakeForm(new float[] {3.0f, 4.0f});
        final FakeForm secondCalculated = new FakeForm(new float[] {30.0f, 40.0f});
        host.registerBlendTarget("guid-mesh-0", firstKeyform, firstCalculated);
        host.registerBlendTarget("guid-mesh-1", secondKeyform, secondCalculated);
        host.selected.clear();
        host.selected.add(first);
        host.selected.add(second);

        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor();

        // Multi-select blend interpolates all keyforms, admits SimpleUndo for each, updates instances, and refreshes
        // inspector.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorBlendShapeRequest()).status());
        assertEquals(2, host.blendInterpolations);
        assertEquals(1.0f, host.lastBlendWeight);
        assertArrayEquals(new float[] {10.0f, 20.0f}, firstKeyform.values());
        assertArrayEquals(new float[] {30.0f, 40.0f}, secondKeyform.values());
        assertEquals(1, host.modelInstancesUpdated, "BLEND_SHAPE must synchronously call updateModelInstances");
        assertEquals(1, host.inspectorRefreshes, "BLEND_SHAPE must synchronously refresh the modeling inspector");
        assertEquals(1, host.undoPosition);
        assertEquals(1, host.lastModified);
        assertFalse(host.editing);
        assertEquals(
                List.of(firstKeyform, secondKeyform),
                host.lastAdmittedUndoTargets(),
                "BLEND_SHAPE must admit native SimpleUndo for every target ACForm");

        // Single Undo restores all multi-selected ACForm keyforms to their exact pre-blend values.
        host.undo();
        assertEquals(0, host.undoPosition);
        assertArrayEquals(new float[] {1.0f, 2.0f}, firstKeyform.values());
        assertArrayEquals(new float[] {3.0f, 4.0f}, secondKeyform.values());

        // Active edit state is rejected with INVALID_STATE before mutating any form.
        host.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorBlendShapeRequest()).status());
        host.editing = false;
        assertArrayEquals(new float[] {1.0f, 2.0f}, firstKeyform.values());
        assertArrayEquals(new float[] {3.0f, 4.0f}, secondKeyform.values());

        // FormAnimationView view context is rejected with INVALID_STATE before opening Undo.
        host.formAnimationViewActive = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorBlendShapeRequest()).status());
        host.formAnimationViewActive = false;
        assertEquals(0, host.undoPosition);

        // Empty selection is rejected with INVALID_STATE.
        host.selected.clear();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorBlendShapeRequest()).status());

        // Mid-multi-select failure on the 2nd target rolls back the 1st target's in-place mutation via SimpleUndo.
        host.selected.add(first);
        host.selected.add(second);
        host.failOnBlendInterpolateCall = host.blendInterpolations + 2;
        assertThrows(VerifiedAccessException.class, () -> executor.execute(new EditorBlendShapeRequest(), null));
        host.failOnBlendInterpolateCall = -1;
        assertArrayEquals(
                new float[] {1.0f, 2.0f},
                firstKeyform.values(),
                "rollback must restore already-mutated target 1 when target 2 fails");
        assertArrayEquals(new float[] {3.0f, 4.0f}, secondKeyform.values());
        assertEquals(0, host.undoPosition);
        assertEquals(1, host.lastModified, "failed blendShape must not mark the document dirty");
        assertEquals(
                2, host.modelInstancesUpdated, "rollback must re-synchronize updateModelInstances before readback");
        assertEquals(1, host.inspectorRefreshes, "failed blendShape must not refresh inspector");
        assertFalse(host.editing);

        // Failure inside updateModelInstances rolls back ACForm snapshots and re-synchronizes updateModelInstances.
        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        assertThrows(VerifiedAccessException.class, () -> executor.execute(new EditorBlendShapeRequest(), null));
        host.failOnUpdateModelInstancesCall = -1;
        assertArrayEquals(new float[] {1.0f, 2.0f}, firstKeyform.values());
        assertArrayEquals(new float[] {3.0f, 4.0f}, secondKeyform.values());
        assertEquals(
                3,
                host.modelInstancesUpdated,
                "rollback after updateModelInstances failure must re-run updateModelInstances");
        assertEquals(0, host.undoPosition);
        assertEquals(1, host.lastModified);
        assertFalse(host.editing);

        // Unverified rollback (when SimpleUndo fails to restore ACForm) must fail closed with RollbackFailed.
        host.failOnBlendInterpolateCall = host.blendInterpolations + 2;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> executor.execute(new EditorBlendShapeRequest(), null),
                "blendShape rollback readback must fail closed when keyform values are not restored");
        host.suppressUndo = false;
        host.failOnBlendInterpolateCall = -1;
        firstKeyform.restore(new float[] {1.0f, 2.0f});
        secondKeyform.restore(new float[] {3.0f, 4.0f});

        // Duplicate selected targets referencing the same keyform are deduplicated so the original snapshot is
        // preserved.
        host.selected.clear();
        host.selected.add(first);
        host.selected.add(first);
        final int blendsBeforeDup = host.blendInterpolations;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorBlendShapeRequest()).status());
        assertEquals(blendsBeforeDup + 1, host.blendInterpolations, "duplicate targets must interpolate only once");
        assertEquals(
                List.of(firstKeyform),
                host.lastAdmittedUndoTargets(),
                "duplicate selected targets must admit only one SimpleUndo snapshot per keyform");
        assertArrayEquals(new float[] {10.0f, 20.0f}, firstKeyform.values());
        host.undo();
        assertArrayEquals(new float[] {1.0f, 2.0f}, firstKeyform.values());

        // No-op blend (calculatedForm already equals currentKeyform) must not create Undo, dirty mark, or refreshes.
        final FakeForm alreadyMatched = new FakeForm(new float[] {10.0f, 20.0f});
        host.registerBlendTarget("guid-mesh-noop", alreadyMatched, new FakeForm(new float[] {10.0f, 20.0f}));
        host.selected.clear();
        host.selected.add(new FakeParameterControllableSource("ArtMeshNoOp", "guid-mesh-noop"));
        final int blendsBeforeNoOp = host.blendInterpolations;
        final int undoBeforeNoOp = host.undoPosition;
        final int dirtyBeforeNoOp = host.lastModified;
        final int instancesBeforeNoOp = host.modelInstancesUpdated;
        final int refreshesBeforeNoOp = host.inspectorRefreshes;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorBlendShapeRequest()).status());
        assertEquals(blendsBeforeNoOp, host.blendInterpolations, "no-op blendShape must not interpolate");
        assertEquals(undoBeforeNoOp, host.undoPosition, "no-op blendShape must not create an Undo entry");
        assertEquals(dirtyBeforeNoOp, host.lastModified, "no-op blendShape must not mark the document dirty");
        assertEquals(instancesBeforeNoOp, host.modelInstancesUpdated, "no-op blendShape must not update instances");
        assertEquals(refreshesBeforeNoOp, host.inspectorRefreshes, "no-op blendShape must not refresh inspector");
        assertFalse(host.editing);
    }

    @Test
    void blendShapeRequestValidationAndFactoryDefaults() {
        final EditorBlendShapeRequest defaultReq = new EditorBlendShapeRequest();
        assertEquals(EditorBlendShapeRequest.SourceMode.CALCULATED_FORM, defaultReq.sourceMode());
        assertEquals(1.0f, defaultReq.blendWeight());
        assertTrue(defaultReq.properties().isEmpty());

        final EditorBlendShapeRequest clipReq = EditorBlendShapeRequest.clipboard(0.5f);
        assertEquals(EditorBlendShapeRequest.SourceMode.CLIPBOARD, clipReq.sourceMode());
        assertEquals(0.5f, clipReq.blendWeight());
        assertTrue(clipReq.properties().isEmpty());

        final EditorBlendShapeRequest clipFiltered =
                EditorBlendShapeRequest.clipboard(0.25f, Set.of(EditorBlendShapeRequest.Property.ANGLE));
        assertEquals(EditorBlendShapeRequest.SourceMode.CLIPBOARD, clipFiltered.sourceMode());
        assertEquals(0.25f, clipFiltered.blendWeight());
        assertEquals(Set.of(EditorBlendShapeRequest.Property.ANGLE), clipFiltered.properties());

        final EditorBlendShapeRequest calcFiltered =
                EditorBlendShapeRequest.calculatedForm(0.75f, Set.of(EditorBlendShapeRequest.Property.OPACITY));
        assertEquals(EditorBlendShapeRequest.SourceMode.CALCULATED_FORM, calcFiltered.sourceMode());
        assertEquals(0.75f, calcFiltered.blendWeight());
        assertEquals(Set.of(EditorBlendShapeRequest.Property.OPACITY), calcFiltered.properties());

        assertThrows(NullPointerException.class, () -> new EditorBlendShapeRequest(null, 1.0f, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> EditorBlendShapeRequest.clipboard(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> EditorBlendShapeRequest.clipboard(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> EditorBlendShapeRequest.clipboard(Float.NEGATIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> EditorBlendShapeRequest.clipboard(-0.01f));
        assertThrows(IllegalArgumentException.class, () -> EditorBlendShapeRequest.clipboard(1.01f));
        assertThrows(
                UnsupportedOperationException.class,
                () -> clipFiltered.properties().add(EditorBlendShapeRequest.Property.SCALE));
    }

    @Test
    void blendShapeClipboardDispatchesV50AndV52SignaturesWithWeightsPropertyFiltersAndGuardrails() {
        // --- Cubism 5.0.00 branch (legacy AShapeCopyData dstShape_cache/dstShape_backup) ---
        final FakeHost hostV50 = new FakeHost();
        final FakeParameterControllableSource meshSource =
                new FakeParameterControllableSource("ArtMesh0", "guid-mesh-0");
        final FakeForm keyformV50 = new FakeForm(new float[] {2.0f, 4.0f});
        final FakeForm calcV50 = new FakeForm(new float[] {2.0f, 4.0f});
        hostV50.registerBlendTarget("guid-mesh-0", keyformV50, calcV50);
        hostV50.selected.clear();
        hostV50.selected.add(meshSource);
        final VerifiedWave2ModelingCommandExecutor execV50 = hostV50.wave2ModelingExecutor("5.0.00");

        // Missing clipboard content returns INVALID_STATE before opening Undo.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(execV50, EditorBlendShapeRequest.clipboard(0.5f)).status());
        assertEquals(0, hostV50.undoPosition);
        assertEquals(0, hostV50.lastModified);
        assertFalse(hostV50.editing);

        // Non-blend-shape clipboard content returns INVALID_STATE before opening Undo.
        hostV50.clipboard.setContents(new StringSelection("not-a-blend-shape"), null);
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(execV50, EditorBlendShapeRequest.clipboard(0.5f)).status());
        assertEquals(0, hostV50.undoPosition);

        // Install valid CClipboardData_BlendShape on the clipboard.
        final FakeForm clipTargetV50 = new FakeForm(new float[] {12.0f, 24.0f});
        final FakeShapeCopyData copyDataV50 =
                new FakeShapeCopyData(new FakeParameterGuid("guid-mesh-0"), clipTargetV50);
        hostV50.setBlendShapeClipboard(List.of(copyDataV50));

        // FormAnimationView and active editing are rejected before opening Undo.
        hostV50.formAnimationViewActive = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(execV50, EditorBlendShapeRequest.clipboard(0.5f)).status());
        hostV50.formAnimationViewActive = false;
        hostV50.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(execV50, EditorBlendShapeRequest.clipboard(0.5f)).status());
        hostV50.editing = false;
        assertEquals(0, hostV50.undoPosition);

        // Zero weight is a clean no-op without Undo or clipboard paste call.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(execV50, EditorBlendShapeRequest.clipboard(0.0f)).status());
        assertEquals(0, hostV50.clipboardBlendCalls);
        assertEquals(0, hostV50.undoPosition);
        assertArrayEquals(new float[] {2.0f, 4.0f}, keyformV50.values());

        // Weight 0.5f dispatches to the 5.0.00-5.1.03 ModelingUtil_CopyAndPaste signature and clears caches in finally.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(execV50, EditorBlendShapeRequest.clipboard(0.5f)).status());
        assertTrue(hostV50.clipboardCopyPasteV50Called, "5.0.00 must dispatch via v50 blend-paste signature");
        assertFalse(hostV50.clipboardCopyPasteV52Called);
        assertEquals(0.5f, hostV50.lastClipboardWeight);
        assertArrayEquals(new float[] {7.0f, 14.0f}, keyformV50.values());
        assertNull(copyDataV50.dstShapeCache, "dstShape_cache must be cleared in finally");
        assertNull(copyDataV50.dstShapeBackup, "dstShape_backup must be cleared in finally");
        assertEquals(1, hostV50.undoPosition);
        assertEquals(1, hostV50.inspectorRefreshes);

        // Single Undo restores pre-blend state.
        hostV50.undo();
        assertArrayEquals(new float[] {2.0f, 4.0f}, keyformV50.values());

        // Failure during v50 clipboard blend rolls back AND still clears dstShape_cache/dstShape_backup.
        hostV50.failOnClipboardBlendCall = hostV50.clipboardBlendCalls + 1;
        assertThrows(
                VerifiedAccessException.class, () -> execV50.execute(EditorBlendShapeRequest.clipboard(0.5f), null));
        hostV50.failOnClipboardBlendCall = -1;
        assertNull(copyDataV50.dstShapeCache, "dstShape_cache must be cleared even when v50 blend fails");
        assertNull(copyDataV50.dstShapeBackup, "dstShape_backup must be cleared even when v50 blend fails");
        assertArrayEquals(new float[] {2.0f, 4.0f}, keyformV50.values());
        assertEquals(0, hostV50.undoPosition);

        // Unverified rollback (suppressUndo) throws RollbackFailed on v50 clipboard blend.
        hostV50.failOnUpdateModelInstancesCall = hostV50.modelInstancesUpdateAttempts + 1;
        hostV50.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> execV50.execute(EditorBlendShapeRequest.clipboard(0.5f), null));
        hostV50.suppressUndo = false;
        hostV50.failOnUpdateModelInstancesCall = -1;

        // --- Cubism 5.3.05 branch (5.2.00-5.3.05 Map + ModelingUtil_CopyAndPaste$a cache entry) ---
        final FakeHost hostV52 = new FakeHost();
        final FakeParameterControllableSource rotSource = new FakeParameterControllableSource("Rot0", "guid-rot-0");
        final FakeRotationDeformerForm rotKeyform = new FakeRotationDeformerForm(
                new float[] {10.0f},
                10.0f,
                20.0f,
                0.0f,
                1.0f,
                false,
                false,
                1.0f,
                new FakeFloatColor(1f, 1f, 1f, 1f),
                new FakeFloatColor(0f, 0f, 0f, 1f));
        final FakeRotationDeformerForm rotClipForm = new FakeRotationDeformerForm(
                new float[] {50.0f},
                50.0f,
                60.0f,
                90.0f,
                2.0f,
                true,
                true,
                0.4f,
                new FakeFloatColor(0.2f, 0.3f, 0.4f, 1f),
                new FakeFloatColor(0.5f, 0.6f, 0.7f, 1f));
        hostV52.registerBlendTarget("guid-rot-0", rotKeyform, rotKeyform.deepCopy());
        hostV52.selected.clear();
        hostV52.selected.add(rotSource);
        hostV52.setBlendShapeClipboard(
                List.of(new FakeShapeCopyData(new FakeParameterGuid("guid-rot-0"), rotClipForm)));
        final VerifiedWave2ModelingCommandExecutor execV52 = hostV52.wave2ModelingExecutor("5.3.05");

        // Property filter restricts clipboard blend to ANGLE and OPACITY only.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV52,
                                EditorBlendShapeRequest.clipboard(
                                        0.5f,
                                        Set.of(
                                                EditorBlendShapeRequest.Property.ANGLE,
                                                EditorBlendShapeRequest.Property.OPACITY)))
                        .status());
        assertTrue(hostV52.clipboardCopyPasteV52Called, "5.3.05 must dispatch via v52 Map signature");
        assertFalse(hostV52.clipboardCopyPasteV50Called);
        assertEquals(45.0f, rotKeyform.getAngle(), 1e-4f);
        assertEquals(0.7f, rotKeyform.getOpacity(), 1e-4f);
        // Excluded properties must remain restored to their exact pre-blend values.
        assertArrayEquals(new float[] {10.0f}, rotKeyform.values());
        assertEquals(10.0f, rotKeyform.getOriginX());
        assertEquals(20.0f, rotKeyform.getOriginY());
        assertEquals(1.0f, rotKeyform.getScale());
        assertFalse(rotKeyform.isReflectX());
        assertFalse(rotKeyform.isReflectY());
        assertEquals(1.0f, rotKeyform.getMultiplyColor().getR());
        assertEquals(0.0f, rotKeyform.getScreenColor().getR());

        hostV52.undo();
        assertEquals(0.0f, rotKeyform.getAngle());
        assertEquals(1.0f, rotKeyform.getOpacity());

        // Unverified rollback (suppressUndo) throws RollbackFailed on v52 clipboard blend.
        hostV52.failOnUpdateModelInstancesCall = hostV52.modelInstancesUpdateAttempts + 1;
        hostV52.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> execV52.execute(EditorBlendShapeRequest.clipboard(0.5f), null));
        hostV52.suppressUndo = false;
        hostV52.failOnUpdateModelInstancesCall = -1;
    }

    @Test
    void blendShapeRotationDeformerNonOriginPropertiesAreNotSkippedAndVerifyRollback() {
        final FakeHost host = new FakeHost();
        final FakeParameterControllableSource source = new FakeParameterControllableSource("RotDeformer", "guid-rot");
        // Identical vertex coordinates & origin, but angle/scale/reflectX/reflectY differ.
        final FakeRotationDeformerForm keyform = new FakeRotationDeformerForm(
                new float[] {5.0f},
                10.0f,
                20.0f,
                0.0f,
                1.0f,
                false,
                false,
                1.0f,
                new FakeFloatColor(1f, 1f, 1f, 1f),
                new FakeFloatColor(0f, 0f, 0f, 1f));
        final FakeRotationDeformerForm calculated = new FakeRotationDeformerForm(
                new float[] {5.0f},
                10.0f,
                20.0f,
                60.0f,
                2.0f,
                true,
                true,
                1.0f,
                new FakeFloatColor(1f, 1f, 1f, 1f),
                new FakeFloatColor(0f, 0f, 0f, 1f));
        host.registerBlendTarget("guid-rot", keyform, calculated);
        host.selected.clear();
        host.selected.add(source);
        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor();

        // Filtered blend (ANGLE + SCALE only) must NOT skip as no-op and must preserve reflect flags.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                EditorBlendShapeRequest.calculatedForm(
                                        0.5f,
                                        Set.of(
                                                EditorBlendShapeRequest.Property.ANGLE,
                                                EditorBlendShapeRequest.Property.SCALE)))
                        .status());
        assertEquals(30.0f, keyform.getAngle(), 1e-4f);
        assertEquals(1.5f, keyform.getScale(), 1e-4f);
        assertFalse(keyform.isReflectX(), "excluded REFLECT_X must not change");
        assertFalse(keyform.isReflectY(), "excluded REFLECT_Y must not change");
        assertEquals(1, host.undoPosition);

        host.undo();
        assertEquals(0.0f, keyform.getAngle());
        assertEquals(1.0f, keyform.getScale());

        // Rollback readback failure on non-vertex rotation properties must throw RollbackFailed.
        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> executor.execute(EditorBlendShapeRequest.calculatedForm(1.0f), null),
                "rotation deformer rollback readback must fail closed even when vertex coordinates are unchanged");
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;
    }

    @Test
    void blendShapeDrawableAndDeformerColorsOpacityDrawOrderAndGlueIntensity() {
        final FakeHost host = new FakeHost();
        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor();

        // 1. ACDrawableForm: identical vertices, differing drawOrder/opacity/multiplyColor/screenColor.
        final FakeParameterControllableSource drawableSrc =
                new FakeParameterControllableSource("Drawable0", "guid-draw");
        final FakeDrawableForm drawableKey = new FakeDrawableForm(
                new float[] {1.0f, 2.0f},
                500,
                1.0f,
                new FakeFloatColor(1f, 1f, 1f, 1f),
                new FakeFloatColor(0f, 0f, 0f, 1f));
        final FakeDrawableForm drawableCalc = new FakeDrawableForm(
                new float[] {1.0f, 2.0f},
                700,
                0.2f,
                new FakeFloatColor(0.2f, 0.4f, 0.6f, 1f),
                new FakeFloatColor(0.8f, 0.6f, 0.4f, 1f));
        host.registerBlendTarget("guid-draw", drawableKey, drawableCalc);
        host.selected.clear();
        host.selected.add(drawableSrc);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f,
                                        Set.of(
                                                EditorBlendShapeRequest.Property.DRAW_ORDER,
                                                EditorBlendShapeRequest.Property.MULTIPLY_COLOR)))
                        .status());
        assertEquals(700, drawableKey.getDrawOrder());
        assertEquals(0.2f, drawableKey.getMultiplyColor().getR(), 1e-4f);
        assertEquals(1.0f, drawableKey.getOpacity(), "excluded OPACITY must remain unchanged");
        assertEquals(0.0f, drawableKey.getScreenColor().getR(), "excluded SCREEN_COLOR must remain unchanged");
        host.undo();
        assertEquals(500, drawableKey.getDrawOrder());
        assertEquals(1.0f, drawableKey.getMultiplyColor().getR());

        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> executor.execute(EditorBlendShapeRequest.calculatedForm(1.0f), null));
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;

        // 2. ACDeformerForm: identical vertices, differing opacity/multiplyColor/screenColor.
        final FakeParameterControllableSource deformerSrc =
                new FakeParameterControllableSource("Deformer0", "guid-def");
        final FakeDeformerForm deformerKey = new FakeDeformerForm(
                new float[] {3.0f, 4.0f}, 1.0f, new FakeFloatColor(1f, 1f, 1f, 1f), new FakeFloatColor(0f, 0f, 0f, 1f));
        final FakeDeformerForm deformerCalc = new FakeDeformerForm(
                new float[] {3.0f, 4.0f},
                0.4f,
                new FakeFloatColor(0.5f, 0.5f, 0.5f, 1f),
                new FakeFloatColor(0.3f, 0.6f, 0.9f, 1f));
        host.registerBlendTarget("guid-def", deformerKey, deformerCalc);
        host.selected.clear();
        host.selected.add(deformerSrc);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.SCREEN_COLOR)))
                        .status());
        assertEquals(0.3f, deformerKey.getScreenColor().getR(), 1e-4f);
        assertEquals(1.0f, deformerKey.getOpacity(), "excluded deformer OPACITY must remain unchanged");
        assertEquals(1.0f, deformerKey.getMultiplyColor().getR(), "excluded MULTIPLY_COLOR must remain unchanged");
        host.undo();
        assertEquals(0.0f, deformerKey.getScreenColor().getR());

        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> executor.execute(EditorBlendShapeRequest.calculatedForm(1.0f), null));
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;

        // 3. CGlueForm: EMPTY getAllPointRef() list, differing intensity (regression for List.of().equals(List.of())).
        final FakeParameterControllableSource glueSrc = new FakeParameterControllableSource("Glue0", "guid-glue");
        final FakeGlueForm glueKey = new FakeGlueForm(0.2f);
        final FakeGlueForm glueCalc = new FakeGlueForm(0.8f);
        assertTrue(glueKey.getAllPointRef().isEmpty(), "CGlueForm must have empty point list");
        host.registerBlendTarget("guid-glue", glueKey, glueCalc);
        host.selected.clear();
        host.selected.add(glueSrc);

        // Excluding GLUE_INTENSITY must detect a no-op and avoid creating an Undo entry.
        final int undoBeforeGlueNoOp = host.undoPosition;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                executor,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.POSITION)))
                        .status());
        assertEquals(undoBeforeGlueNoOp, host.undoPosition, "filtered-out CGlueForm must be treated as no-op");
        assertEquals(0.2f, glueKey.getIntensity());

        // Blending CGlueForm at 0.5f must NOT skip as no-op despite empty point list.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, EditorBlendShapeRequest.calculatedForm(0.5f)).status());
        assertEquals(0.5f, glueKey.getIntensity(), 1e-4f);
        assertEquals(undoBeforeGlueNoOp + 1, host.undoPosition);
        host.undo();
        assertEquals(0.2f, glueKey.getIntensity(), 1e-4f);

        // Rollback readback on CGlueForm must fail closed with RollbackFailed when undo does not restore intensity.
        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> executor.execute(EditorBlendShapeRequest.calculatedForm(1.0f), null),
                "CGlueForm rollback readback must fail closed when intensity is not restored");
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;
    }

    @Test
    void blendShapePartFormLegacyDrawOrderOnlyModeAndRollback() {
        final FakeHost host = new FakeHost();
        final VerifiedWave2ModelingCommandExecutor execV52 = host.wave2ModelingExecutor("5.2.03");

        final FakeParameterControllableSource partSrc = new FakeParameterControllableSource("Part0", "guid-part-v52");
        final FakePartForm partKey =
                new FakePartForm(100, 1.0f, new FakeFloatColor(1f, 1f, 1f, 1f), new FakeFloatColor(0f, 0f, 0f, 1f));
        final FakePartForm partCalc = new FakePartForm(
                300, 0.3f, new FakeFloatColor(0.2f, 0.4f, 0.6f, 1f), new FakeFloatColor(0.7f, 0.5f, 0.3f, 1f));
        assertTrue(partKey.getAllPointRef().isEmpty(), "CPartForm must have empty point list");
        host.registerBlendTarget("guid-part-v52", partKey, partCalc);
        host.selected.clear();
        host.selected.add(partSrc);

        // On 5.0.00-5.2.03, excluding DRAW_ORDER (e.g. filtering to OPACITY) must treat CPartForm as no-op
        // without triggering strictAccessor failures for absent 5.3.00+ offscreen selectors.
        final int undoBeforeNoOp = host.undoPosition;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV52,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.OPACITY)))
                        .status());
        assertEquals(undoBeforeNoOp, host.undoPosition, "filtered-out legacy CPartForm must skip Undo entry");
        assertEquals(100, partKey.getDrawOrder());

        // Blending DRAW_ORDER on 5.2.03 must update drawOrder and undo cleanly.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV52,
                                EditorBlendShapeRequest.calculatedForm(
                                        0.5f, Set.of(EditorBlendShapeRequest.Property.DRAW_ORDER)))
                        .status());
        assertEquals(200, partKey.getDrawOrder());
        assertEquals(undoBeforeNoOp + 1, host.undoPosition);
        host.undo();
        assertEquals(100, partKey.getDrawOrder());

        // Calculated-form rollback readback on legacy CPartForm must fail closed with RollbackFailed.
        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> execV52.execute(EditorBlendShapeRequest.calculatedForm(1.0f), null),
                "legacy CPartForm calculated-form rollback readback must throw RollbackFailed");
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;
        partKey.setDrawOrder(100);

        // Clipboard blend with excluded DRAW_ORDER must restore drawOrder, and unverified rollback throws
        // RollbackFailed.
        final FakePartForm partClip = new FakePartForm(
                400, 0.2f, new FakeFloatColor(0.5f, 0.5f, 0.5f, 1f), new FakeFloatColor(0.5f, 0.5f, 0.5f, 1f));
        host.setBlendShapeClipboard(List.of(new FakeShapeCopyData(new FakeParameterGuid("guid-part-v52"), partClip)));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV52,
                                EditorBlendShapeRequest.clipboard(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.POSITION)))
                        .status());
        assertEquals(100, partKey.getDrawOrder(), "excluded DRAW_ORDER must be restored on legacy CPartForm");

        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> execV52.execute(EditorBlendShapeRequest.clipboard(1.0f), null),
                "legacy CPartForm clipboard rollback readback must throw RollbackFailed");
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;
    }

    @Test
    void blendShapePartFormV53OffscreenAndAliasFormPropertiesFilterNoOpAndRollback() {
        final FakeHost host = new FakeHost();
        final VerifiedWave2ModelingCommandExecutor execV53 = host.wave2ModelingExecutor("5.3.05");

        // 1. CPartForm on 5.3.05: all 4 properties (drawOrder, opacity, multiplyColor, screenColor).
        final FakeParameterControllableSource partSrc = new FakeParameterControllableSource("Part0", "guid-part-v53");
        final FakePartForm partKey =
                new FakePartForm(500, 1.0f, new FakeFloatColor(1f, 1f, 1f, 1f), new FakeFloatColor(0f, 0f, 0f, 1f));
        final FakePartForm partCalc = new FakePartForm(
                700, 0.2f, new FakeFloatColor(0.2f, 0.4f, 0.6f, 1f), new FakeFloatColor(0.8f, 0.6f, 0.4f, 1f));
        host.registerBlendTarget("guid-part-v53", partKey, partCalc);
        host.selected.clear();
        host.selected.add(partSrc);

        // Filtered blend (DRAW_ORDER + MULTIPLY_COLOR) restores excluded OPACITY and SCREEN_COLOR.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV53,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f,
                                        Set.of(
                                                EditorBlendShapeRequest.Property.DRAW_ORDER,
                                                EditorBlendShapeRequest.Property.MULTIPLY_COLOR)))
                        .status());
        assertEquals(700, partKey.getDrawOrder());
        assertEquals(0.2f, partKey.getMultiplyColor().getR(), 1e-4f);
        assertEquals(1.0f, partKey.getOpacity(), "excluded CPartForm OPACITY must be restored");
        assertEquals(0.0f, partKey.getScreenColor().getR(), "excluded CPartForm SCREEN_COLOR must be restored");
        host.undo();
        assertEquals(500, partKey.getDrawOrder());
        assertEquals(1.0f, partKey.getMultiplyColor().getR());

        // No-op when filtered property (POSITION) does not apply to CPartForm.
        final int undoBeforePartNoOp = host.undoPosition;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV53,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.POSITION)))
                        .status());
        assertEquals(undoBeforePartNoOp, host.undoPosition, "no-op CPartForm blend must skip Undo entry");

        // Calculated-form rollback readback failure throws RollbackFailed.
        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> execV53.execute(EditorBlendShapeRequest.calculatedForm(1.0f), null));
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;
        partKey.restoreFrom(
                new FakePartForm(500, 1.0f, new FakeFloatColor(1f, 1f, 1f, 1f), new FakeFloatColor(0f, 0f, 0f, 1f)));

        // Clipboard blend on CPartForm restores excluded properties and verifies rollback readback.
        host.setBlendShapeClipboard(
                List.of(new FakeShapeCopyData(new FakeParameterGuid("guid-part-v53"), partCalc.deepCopy())));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV53,
                                EditorBlendShapeRequest.clipboard(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.OPACITY)))
                        .status());
        assertEquals(0.2f, partKey.getOpacity(), 1e-4f);
        assertEquals(500, partKey.getDrawOrder(), "excluded CPartForm DRAW_ORDER must be restored on clipboard blend");
        assertEquals(1.0f, partKey.getMultiplyColor().getR(), 1e-4f);
        assertEquals(0.0f, partKey.getScreenColor().getR(), 1e-4f);
        host.undo();

        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> execV53.execute(EditorBlendShapeRequest.clipboard(1.0f), null));
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;

        // Null-safe color handling on CPartForm when getMultiplyColor()/getScreenColor() return null.
        final FakeParameterControllableSource nullColorPartSrc =
                new FakeParameterControllableSource("PartNullColor", "guid-part-null");
        final FakePartForm nullColorKey = new FakePartForm(10, 1.0f, null, null);
        final FakePartForm nullColorCalc = new FakePartForm(20, 0.5f, null, null);
        host.registerBlendTarget("guid-part-null", nullColorKey, nullColorCalc);
        host.selected.clear();
        host.selected.add(nullColorPartSrc);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV53,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.DRAW_ORDER)))
                        .status());
        assertEquals(20, nullColorKey.getDrawOrder());
        assertEquals(1.0f, nullColorKey.getOpacity(), "excluded OPACITY must be restored even with null colors");

        // 2. CAliasForm on 5.3.05: empty point list, all 4 properties.
        final FakeParameterControllableSource aliasSrc =
                new FakeParameterControllableSource("Alias0", "guid-alias-v53");
        final FakeAliasForm aliasKey =
                new FakeAliasForm(100, 1.0f, new FakeFloatColor(1f, 1f, 1f, 1f), new FakeFloatColor(0f, 0f, 0f, 1f));
        final FakeAliasForm aliasCalc = new FakeAliasForm(
                250, 0.4f, new FakeFloatColor(0.3f, 0.5f, 0.7f, 1f), new FakeFloatColor(0.9f, 0.7f, 0.5f, 1f));
        assertTrue(aliasKey.getAllPointRef().isEmpty(), "CAliasForm must have empty point list");
        host.registerBlendTarget("guid-alias-v53", aliasKey, aliasCalc);
        host.selected.clear();
        host.selected.add(aliasSrc);

        // No-op when filtered property does not apply to CAliasForm.
        final int undoBeforeAliasNoOp = host.undoPosition;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV53,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.GLUE_INTENSITY)))
                        .status());
        assertEquals(undoBeforeAliasNoOp, host.undoPosition, "no-op CAliasForm blend must skip Undo entry");

        // Filtered blend (OPACITY + SCREEN_COLOR) updates allowed and restores excluded DRAW_ORDER + MULTIPLY_COLOR.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV53,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f,
                                        Set.of(
                                                EditorBlendShapeRequest.Property.OPACITY,
                                                EditorBlendShapeRequest.Property.SCREEN_COLOR)))
                        .status());
        assertEquals(0.4f, aliasKey.getOpacity(), 1e-4f);
        assertEquals(0.9f, aliasKey.getScreenColor().getR(), 1e-4f);
        assertEquals(100, aliasKey.getDrawOrder(), "excluded CAliasForm DRAW_ORDER must be restored");
        assertEquals(1.0f, aliasKey.getMultiplyColor().getR(), "excluded CAliasForm MULTIPLY_COLOR must be restored");
        host.undo();
        assertEquals(1.0f, aliasKey.getOpacity());
        assertEquals(0.0f, aliasKey.getScreenColor().getR());

        // Calculated-form rollback readback on CAliasForm throws RollbackFailed.
        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> execV53.execute(EditorBlendShapeRequest.calculatedForm(1.0f), null),
                "CAliasForm calculated-form rollback readback must throw RollbackFailed");
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;
        aliasKey.restoreFrom(
                new FakeAliasForm(100, 1.0f, new FakeFloatColor(1f, 1f, 1f, 1f), new FakeFloatColor(0f, 0f, 0f, 1f)));

        // Clipboard blend on CAliasForm restores excluded properties and verifies rollback readback.
        host.setBlendShapeClipboard(
                List.of(new FakeShapeCopyData(new FakeParameterGuid("guid-alias-v53"), aliasCalc.deepCopy())));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(
                                execV53,
                                EditorBlendShapeRequest.clipboard(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.DRAW_ORDER)))
                        .status());
        assertEquals(250, aliasKey.getDrawOrder());
        assertEquals(1.0f, aliasKey.getOpacity(), "excluded CAliasForm OPACITY must be restored on clipboard blend");
        assertEquals(1.0f, aliasKey.getMultiplyColor().getR(), 1e-4f);
        assertEquals(0.0f, aliasKey.getScreenColor().getR(), 1e-4f);
        host.undo();

        host.failOnUpdateModelInstancesCall = host.modelInstancesUpdateAttempts + 1;
        host.suppressUndo = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.RollbackFailed.class,
                () -> execV53.execute(EditorBlendShapeRequest.clipboard(1.0f), null),
                "CAliasForm clipboard rollback readback must throw RollbackFailed");
        host.suppressUndo = false;
        host.failOnUpdateModelInstancesCall = -1;

        // 3. Fail-closed UNAVAILABLE on 5.3.05 when any 5.3.00+ snapshot or restore alias is missing.
        final VerifiedWave2ModelingCommandExecutor missingAliasExec =
                host.wave2ModelingExecutorWithoutAliases(Set.of(FormPropertySnapshot.EXTENDED_ALIAS_FORM_CLASS));
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(missingAliasExec, EditorBlendShapeRequest.calculatedForm(1.0f))
                        .status());
        final VerifiedWave2ModelingCommandExecutor missingPartOpacitySetExec =
                host.wave2ModelingExecutorWithoutAliases(Set.of(FormPropertySnapshot.EXTENDED_PART_FORM_SET_OPACITY));
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(
                                missingPartOpacitySetExec,
                                EditorBlendShapeRequest.calculatedForm(
                                        1.0f, Set.of(EditorBlendShapeRequest.Property.DRAW_ORDER)))
                        .status());
    }

    @Test
    void executorsContainZeroTimersPollingOrHardcodedObfuscatedHostNames() throws Exception {
        final List<Path> sources = List.of(
                Path.of(
                        "src/main/java/dev/turboism/adapter/cubism/command/VerifiedValidationAndToolsCommandExecutor.java"),
                Path.of("src/main/java/dev/turboism/adapter/cubism/command/VerifiedWave2ModelingCommandExecutor.java"),
                Path.of("src/main/java/dev/turboism/adapter/cubism/command/FormPropertySnapshot.java"),
                Path.of("src/main/java/dev/turboism/adapter/cubism/command/VerifiedTypedEditorCommandOperations.java"));
        for (final Path source : sources) {
            final String content = Files.readString(source);
            assertFalse(content.contains("javax.swing.Timer"), "forbidden Swing Timer in " + source);
            assertFalse(content.contains("java.util.Timer"), "forbidden java.util.Timer in " + source);
            assertFalse(
                    content.contains("ScheduledExecutorService"), "forbidden ScheduledExecutorService in " + source);
            assertFalse(content.contains("Thread.sleep"), "forbidden Thread.sleep in " + source);
            assertFalse(content.contains("\"com.live2d."), "forbidden hardcoded com.live2d string in " + source);
            assertFalse(content.contains("\"com/live2d/"), "forbidden hardcoded com/live2d string in " + source);
        }
    }

    /**
     * Mirrors the adapter's sanitised mapping: an executor refusal that happens after a completed
     * rollback throws {@code InvalidState}, which the adapter surfaces as {@code INVALID_STATE}.
     */
    @Test
    void textureAtlasUpdatesRealAtlasInSingleUndoAndRejectsCanvasReceiver() {
        final FakeHost host = new FakeHost();
        final FakeTextureAtlas secondAtlas = new FakeTextureAtlas("Texture_01", 512, 512);
        host.textureAtlases.add(secondAtlas);
        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor();

        // Default (no target specified) updates index 0, rebuilds cache, refreshes instances & canvas,
        // and admits native SimpleUndo.
        final EditorCommandResult result = execute(executor, new EditorTextureAtlasRequest(2048, 1024, "MainAtlas"));
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals("MainAtlas", host.defaultAtlas.getName());
        assertEquals(2048, host.defaultAtlas.getWidth());
        assertEquals(1024, host.defaultAtlas.getHeight());
        assertEquals(1, host.defaultAtlas.dirtyCacheCalls);
        assertEquals(1, host.defaultAtlas.setupCacheCalls);
        assertEquals(1, host.defaultAtlas.updateTextureCalls);
        assertEquals(1, host.modelInstancesUpdated);
        assertEquals(1, host.canvasRepaints);
        assertEquals("Texture_01", secondAtlas.getName(), "untouched second atlas must not change");
        assertEquals(1, host.undoPosition);
        assertEquals(1, host.lastModified);
        assertFalse(host.editing);
        assertTrue(
                host.lastAdmittedUndoTargets().contains(host.defaultAtlas),
                "TEXTURE_ATLAS must admit native SimpleUndo for CTextureAtlas");

        // Target second atlas by name without touching index 0.
        final EditorCommandResult byNameResult =
                execute(executor, EditorTextureAtlasRequest.byName("Texture_01", 4096, 2048, "HairAtlas"));
        assertEquals(EditorCommandResult.Status.EXECUTED, byNameResult.status());
        assertEquals("MainAtlas", host.defaultAtlas.getName());
        assertEquals("HairAtlas", secondAtlas.getName());
        assertEquals(4096, secondAtlas.getWidth());
        assertEquals(2048, secondAtlas.getHeight());
        assertEquals(1, secondAtlas.setupCacheCalls);
        assertEquals(1, secondAtlas.updateTextureCalls);
        assertEquals(2, host.modelInstancesUpdated);
        assertEquals(2, host.canvasRepaints);
        assertTrue(host.lastAdmittedUndoTargets().contains(secondAtlas));

        // Explicit Undo restores second atlas via admitted SimpleUndo and fires UndoRedoListener cache sync.
        final int setupBeforeUndo = secondAtlas.setupCacheCalls;
        final int instancesBeforeUndo = host.modelInstancesUpdated;
        final int repaintsBeforeUndo = host.canvasRepaints;
        host.undo();
        assertEquals("Texture_01", secondAtlas.getName());
        assertEquals(512, secondAtlas.getWidth());
        assertEquals(512, secondAtlas.getHeight());
        assertEquals(1, host.undoPosition);
        assertEquals(setupBeforeUndo + 1, secondAtlas.setupCacheCalls, "Undo listener must rebuild atlas cache");
        assertEquals(instancesBeforeUndo + 1, host.modelInstancesUpdated, "Undo listener must update model instances");
        assertEquals(repaintsBeforeUndo + 1, host.canvasRepaints, "Undo listener must repaint canvas");

        // Explicit Redo restores updated dimensions and fires UndoRedoListener cache sync.
        host.redo();
        assertEquals("HairAtlas", secondAtlas.getName());
        assertEquals(4096, secondAtlas.getWidth());
        assertEquals(2048, secondAtlas.getHeight());
        assertEquals(setupBeforeUndo + 2, secondAtlas.setupCacheCalls, "Redo listener must rebuild atlas cache");
        assertEquals(instancesBeforeUndo + 2, host.modelInstancesUpdated, "Redo listener must update model instances");
        assertEquals(repaintsBeforeUndo + 2, host.canvasRepaints, "Redo listener must repaint canvas");
        host.undo();

        // Target second atlas by index.
        final EditorCommandResult byIndexResult =
                execute(executor, EditorTextureAtlasRequest.byIndex(1, 1024, 2048, "FaceAtlas"));
        assertEquals(EditorCommandResult.Status.EXECUTED, byIndexResult.status());
        assertEquals("FaceAtlas", secondAtlas.getName());
        assertEquals(1024, secondAtlas.getWidth());
        assertEquals(2048, secondAtlas.getHeight());

        // Unknown targetAtlasName or out-of-range targetAtlasIndex fails closed without opening Undo.
        int undoBeforeInvalid = host.undoPosition;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, EditorTextureAtlasRequest.byName("NoSuchAtlas", 512, 512, "X"))
                        .status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, EditorTextureAtlasRequest.byIndex(5, 512, 512, "X"))
                        .status());
        assertEquals(undoBeforeInvalid, host.undoPosition);

        // Regression guard: a non-CTextureAtlas object (e.g., CImageCanvas) must fail closed.
        host.textureAtlases.clear();
        host.textureAtlases.add(new FakeImageCanvas());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorTextureAtlasRequest(512, 512, "WrongReceiver"))
                        .status());
        assertEquals(undoBeforeInvalid, host.undoPosition);

        // Mid-edit failure restores previous atlas fields solely via native SimpleUndo rollback.
        host.textureAtlases.clear();
        host.textureAtlases.add(host.defaultAtlas);
        host.failOnTextureAtlasHeightWrite = true;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(new EditorTextureAtlasRequest(4096, 4096, "BrokenAtlas"), null));
        assertEquals("MainAtlas", host.defaultAtlas.getName());
        assertEquals(2048, host.defaultAtlas.getWidth());
        assertEquals(1024, host.defaultAtlas.getHeight());
        assertEquals(undoBeforeInvalid, host.undoPosition);
        assertFalse(host.editing);
    }

    @Test
    void textureAtlasHandlesLockedCachedAtlasImageWithControlledUnlockRelockAndRollback() {
        final FakeHost host = new FakeHost();
        host.defaultAtlas.setLockCachedAtlasImage(true);
        host.atlasEvents.clear();
        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor();

        // Resizing a locked atlas unlocks before mutation/cache rebuild and relocks afterward.
        final EditorCommandResult resized = execute(executor, new EditorTextureAtlasRequest(2048, 2048, "LockedAtlas"));
        assertEquals(EditorCommandResult.Status.EXECUTED, resized.status());
        assertEquals("LockedAtlas", host.defaultAtlas.getName());
        assertEquals(2048, host.defaultAtlas.getWidth());
        assertEquals(2048, host.defaultAtlas.getHeight());
        assertTrue(host.defaultAtlas.getLockCachedAtlasImage(), "lockCachedAtlasImage must be restored to true");
        final int unlockIdx = host.atlasEvents.indexOf("setLock:false");
        final int dirtyIdx = host.atlasEvents.indexOf("setDirty:true");
        final int setupIdx = host.atlasEvents.indexOf("setupCache:true");
        final int updateIdx = host.atlasEvents.indexOf("updateTexture:false:true");
        final int relockIdx = host.atlasEvents.lastIndexOf("setLock:true");
        assertTrue(unlockIdx >= 0 && unlockIdx < dirtyIdx, "must unlock before marking cache dirty");
        assertTrue(dirtyIdx < setupIdx && setupIdx < updateIdx, "must dirty -> setupCache -> updateTexture");
        assertTrue(updateIdx < relockIdx, "must relock after cache rebuild completes");
        assertEquals(1, host.modelInstancesUpdated);
        assertEquals(1, host.canvasRepaints);

        // Undo restores old dimensions and lockCachedAtlasImage == true, rebuilding cache while preserving lock.
        host.atlasEvents.clear();
        host.undo();
        assertEquals("Texture_00", host.defaultAtlas.getName());
        assertEquals(1024, host.defaultAtlas.getWidth());
        assertEquals(1024, host.defaultAtlas.getHeight());
        assertTrue(host.defaultAtlas.getLockCachedAtlasImage(), "Undo must preserve lockCachedAtlasImage=true");
        assertTrue(host.atlasEvents.contains("setupCache:true"), "Undo listener must rebuild cache");
        assertEquals(2, host.modelInstancesUpdated);
        assertEquals(2, host.canvasRepaints);

        // Mid-edit failure while locked rolls back dimensions AND restores lockCachedAtlasImage == true.
        host.failOnAtlasCacheSetup = true;
        final int undoPosBeforeFail = host.undoPosition;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(new EditorTextureAtlasRequest(4096, 4096, "FailLocked"), null));
        assertEquals("Texture_00", host.defaultAtlas.getName());
        assertEquals(1024, host.defaultAtlas.getWidth());
        assertEquals(1024, host.defaultAtlas.getHeight());
        assertTrue(
                host.defaultAtlas.getLockCachedAtlasImage(),
                "Rollback must restore lockCachedAtlasImage=true after mid-edit failure");
        assertEquals(undoPosBeforeFail, host.undoPosition);
        assertFalse(host.editing);
    }

    @Test
    void textureAtlasCreatesFirstAtlasWithAutoLayoutAndSupportsUndoRedoAndRollback() {
        final FakeHost host = new FakeHost();
        host.textureAtlases.clear();
        host.textureInputMode = "MODEL_IMAGE";
        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor();

        // Empty-atlas model rejects targetAtlasName or non-zero targetAtlasIndex without opening Undo.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, EditorTextureAtlasRequest.byName("Texture_00", 2048, 2048, "Atlas0"))
                        .status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, EditorTextureAtlasRequest.byIndex(1, 2048, 2048, "Atlas0"))
                        .status());
        assertEquals(0, host.undoPosition);
        assertTrue(host.textureAtlases.isEmpty());

        // Missing creation selector fails closed with UNAVAILABLE.
        final VerifiedWave2ModelingCommandExecutor noCreateExecutor = host.wave2ModelingExecutorWithoutAliases(
                Set.of(VerifiedWave2ModelingCommandExecutor.EDITOR_TEX_CREATE_ATLAS));
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(noCreateExecutor, new EditorTextureAtlasRequest(2048, 1024, "FirstAtlas"))
                        .status());
        assertTrue(host.textureAtlases.isEmpty());
        assertEquals(0, host.undoPosition);

        // First-time creation creates atlas with auto-layout, rebuilds cache, switches input to atlas,
        // updates instances, repaints canvas, and marks document dirty in a single Undo step.
        final EditorCommandResult created = execute(executor, new EditorTextureAtlasRequest(2048, 1024, "FirstAtlas"));
        assertEquals(EditorCommandResult.Status.EXECUTED, created.status());
        assertEquals(1, host.textureAtlases.size());
        final FakeTextureAtlas atlas = (FakeTextureAtlas) host.textureAtlases.get(0);
        assertEquals("FirstAtlas", atlas.getName());
        assertEquals(2048, atlas.getWidth());
        assertEquals(1024, atlas.getHeight());
        assertEquals(FakeAutoInsertType.VISIBLE, host.lastAutoInsertType);
        assertEquals(1, host.layoutSettingGetAutoLayoutCalls, "must query native LayoutSetting.getAutoLayout()");
        assertEquals(1, host.autoLayoutExecuteCalls, "must invoke native atlasEditor.a.c.a(c$c)");
        assertEquals(2, atlas.getModelImages().size(), "VISIBLE mode inserts visible model images");
        assertEquals(2, host.committedEntryTransforms, "must commit packed transforms back to ModelImageEntry");
        assertTrue(
                atlas.getModelImages().stream()
                        .allMatch(e -> e.committedTransform != null && e.committedTransform.getTranslateX() > 0.0),
                "entries must be updated from naive grid to packed coordinates");
        assertEquals("ATLAS", host.textureInputMode, "must switch texture manager input to atlas");
        assertEquals(1, host.reinitTextureInputCalls, "must reinitialize model texture input");
        assertEquals(1, atlas.dirtyCacheCalls);
        assertEquals(1, atlas.setupCacheCalls);
        assertEquals(1, atlas.updateTextureCalls);
        assertEquals(1, host.modelInstancesUpdated);
        assertEquals(1, host.canvasRepaints);
        assertEquals(1, host.undoPosition);
        assertEquals(1, host.lastModified);
        assertFalse(host.editing);

        // Explicit Undo removes the newly created atlas and switches texture input back to MODEL_IMAGE.
        host.undo();
        assertTrue(host.textureAtlases.isEmpty(), "Undo must restore empty atlas list");
        assertEquals("MODEL_IMAGE", host.textureInputMode, "Undo listener must switch input back to MODEL_IMAGE");
        assertEquals(2, host.reinitTextureInputCalls);
        assertEquals(2, host.modelInstancesUpdated);
        assertEquals(2, host.canvasRepaints);

        // Explicit Redo restores the created atlas, rebuilds cache, and switches input back to ATLAS.
        host.redo();
        assertEquals(1, host.textureAtlases.size(), "Redo must restore created atlas");
        assertEquals("ATLAS", host.textureInputMode, "Redo listener must switch input back to ATLAS");
        assertEquals(2, atlas.setupCacheCalls, "Redo listener must rebuild atlas cache");
        assertEquals(3, host.reinitTextureInputCalls);
        assertEquals(3, host.modelInstancesUpdated);
        assertEquals(3, host.canvasRepaints);

        // Mid-creation failure before Undo admission cleans up atlas list and restores MODEL_IMAGE input.
        host.textureAtlases.clear();
        host.textureInputMode = "MODEL_IMAGE";
        host.failOnAtlasCacheSetup = true;
        final int undoBeforeFail = host.undoPosition;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(new EditorTextureAtlasRequest(1024, 1024, "BrokenFirst"), null));
        assertTrue(host.textureAtlases.isEmpty(), "Rollback must clear partially created atlas");
        assertEquals("MODEL_IMAGE", host.textureInputMode, "Rollback must keep MODEL_IMAGE input");
        assertEquals(undoBeforeFail, host.undoPosition);
        assertFalse(host.editing);
    }

    @Test
    void textureAtlasFirstCreationSupportsAllNoneAutoLayoutOverridesAndRollbackOnLayoutFailure() {
        final FakeHost host = new FakeHost();
        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor();

        // 1. ALL insert mode with explicit auto-layout overrides invokes setters and native engine.
        host.textureAtlases.clear();
        host.textureInputMode = "MODEL_IMAGE";
        final EditorTextureAtlasRequest allRequest = EditorTextureAtlasRequest.forCreation(
                4096,
                2048,
                "AllAtlas",
                EditorTextureAtlasRequest.AutoInsertType.ALL,
                EditorTextureAtlasRequest.AutoLayoutConfig.of(6, Boolean.FALSE, Boolean.TRUE, 0.5));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, allRequest).status());
        assertEquals(FakeAutoInsertType.ALL, host.lastAutoInsertType);
        assertEquals(1, host.autoLayoutExecuteCalls);
        assertEquals(6, host.lastAutoLayoutSetting.margin);
        assertEquals(false, host.lastAutoLayoutSetting.allowRotation);
        assertEquals(true, host.lastAutoLayoutSetting.useModelImageBounds);
        assertEquals(0.5, host.lastAutoLayoutSetting.scale);
        assertEquals(
                3,
                ((FakeTextureAtlas) host.textureAtlases.get(0)).getModelImages().size());
        assertEquals(3, host.committedEntryTransforms);
        assertEquals(1, host.undoPosition);

        // Single-step Undo/Redo symmetry.
        host.undo();
        assertTrue(host.textureAtlases.isEmpty());
        assertEquals("MODEL_IMAGE", host.textureInputMode);
        host.redo();
        assertEquals(1, host.textureAtlases.size());
        assertEquals("ATLAS", host.textureInputMode);

        // 2. NONE insert mode skips auto-layout completely and creates an empty atlas.
        host.textureAtlases.clear();
        host.textureInputMode = "MODEL_IMAGE";
        final int layoutCallsBeforeNone = host.autoLayoutExecuteCalls;
        final int getAutoLayoutBeforeNone = host.layoutSettingGetAutoLayoutCalls;
        final EditorTextureAtlasRequest noneRequest = EditorTextureAtlasRequest.forCreation(
                1024, 1024, "EmptyAtlas", EditorTextureAtlasRequest.AutoInsertType.NONE, null);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, noneRequest).status());
        assertEquals(FakeAutoInsertType.NONE, host.lastAutoInsertType);
        assertEquals(layoutCallsBeforeNone, host.autoLayoutExecuteCalls, "NONE must skip native auto-layout");
        assertEquals(
                getAutoLayoutBeforeNone, host.layoutSettingGetAutoLayoutCalls, "NONE must not query LayoutSetting");
        assertTrue(
                ((FakeTextureAtlas) host.textureAtlases.get(0)).getModelImages().isEmpty());

        // 3. Disabled auto-layout skips native engine while still inserting items.
        host.textureAtlases.clear();
        host.textureInputMode = "MODEL_IMAGE";
        final EditorTextureAtlasRequest disabledLayoutRequest = EditorTextureAtlasRequest.forCreation(
                1024,
                1024,
                "NoLayoutAtlas",
                EditorTextureAtlasRequest.AutoInsertType.VISIBLE,
                EditorTextureAtlasRequest.AutoLayoutConfig.disabled());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, disabledLayoutRequest).status());
        assertEquals(layoutCallsBeforeNone, host.autoLayoutExecuteCalls, "disabled autoLayout must skip engine");
        assertEquals(
                2,
                ((FakeTextureAtlas) host.textureAtlases.get(0)).getModelImages().size());

        // 4. Missing auto-layout alias fails closed with UNAVAILABLE before opening Undo.
        host.textureAtlases.clear();
        host.textureInputMode = "MODEL_IMAGE";
        final int undoBeforeUnavail = host.undoPosition;
        final VerifiedWave2ModelingCommandExecutor noAutoLayoutExecutor = host.wave2ModelingExecutorWithoutAliases(
                Set.of(VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_ENGINE_EXECUTE));
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(noAutoLayoutExecutor, new EditorTextureAtlasRequest(1024, 1024, "Blocked"))
                        .status());
        assertTrue(host.textureAtlases.isEmpty());
        assertEquals(undoBeforeUnavail, host.undoPosition);

        // 5. Auto-layout returning false rolls back atlas creation and restores MODEL_IMAGE.
        host.autoLayoutReturnFalse = true;
        final int undoBeforeFalse = host.undoPosition;
        assertThrows(
                IllegalStateException.class,
                () -> executor.execute(new EditorTextureAtlasRequest(1024, 1024, "FailedPack"), null));
        assertTrue(host.textureAtlases.isEmpty(), "Rollback must clear atlas when auto-layout returns false");
        assertEquals("MODEL_IMAGE", host.textureInputMode);
        assertEquals(undoBeforeFalse, host.undoPosition);
        assertFalse(host.editing);

        // 6. Auto-layout throwing an exception rolls back atlas creation and restores MODEL_IMAGE.
        host.autoLayoutThrowException = true;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(new EditorTextureAtlasRequest(1024, 1024, "CrashPack"), null));
        assertTrue(host.textureAtlases.isEmpty(), "Rollback must clear atlas when auto-layout throws");
        assertEquals("MODEL_IMAGE", host.textureInputMode);
        assertEquals(undoBeforeFalse, host.undoPosition);
        assertFalse(host.editing);
    }

    @Test
    void textureAtlasFailsClosedWhenCacheOrRefreshSelectorsAreUnauthorized() {
        final FakeHost host = new FakeHost();
        final VerifiedWave2ModelingCommandExecutor noCacheExecutor = host.wave2ModelingExecutorWithoutAliases(
                Set.of(VerifiedWave2ModelingCommandExecutor.ATLAS_UPDATE_TEXTURE));
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(noCacheExecutor, new EditorTextureAtlasRequest(2048, 2048, "Blocked"))
                        .status());
        assertEquals("Texture_00", host.defaultAtlas.getName());
        assertEquals(1024, host.defaultAtlas.getWidth());
        assertEquals(0, host.undoPosition);
    }

    @Test
    void textureAtlasLifecycleEventsGuardCreateUpdateRenameRollbackAndPreconditions() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final TextureAtlasLifecycleEvents atlasEvents = new TextureAtlasLifecycleEvents();
        atlasEvents.attachEventBroker(broker);

        final List<String> phases = new CopyOnWriteArrayList<>();
        final AtomicBoolean shouldVeto = new AtomicBoolean(true);

        final RuntimeEventBroker.Owner vetoOwner = broker.admit("cmd.atlas.veto");
        broker.subscribe(vetoOwner.key(), TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
            phases.add("BEFORE_VETO:" + event.operation());
            if (shouldVeto.get()) {
                event.cancel("policy");
            }
        });
        vetoOwner.activate();

        final RuntimeEventBroker.Owner obsOwner = broker.admit("cmd.atlas.obs");
        broker.subscribe(
                obsOwner.key(), TextureAtlasLifecycleEvent.Before.class, e -> phases.add("BEFORE:" + e.operation()));
        broker.subscribe(obsOwner.key(), TextureAtlasLifecycleEvent.On.class, e -> phases.add("ON:" + e.operation()));
        broker.subscribe(
                obsOwner.key(),
                TextureAtlasLifecycleEvent.After.class,
                e -> phases.add("AFTER:" + e.operation() + ":" + e.succeeded()));
        obsOwner.activate();

        final FakeHost host = new FakeHost();
        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor();
        executor.bindTextureAtlasLifecycleEvents(atlasEvents);

        // 1. Precondition failure (missing targetAtlasName) must not trigger BeforeVeto.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, EditorTextureAtlasRequest.byName("MissingAtlas", 2048, 2048, "Renamed"))
                        .status());
        assertTrue(phases.isEmpty(), "Missing target atlas must not trigger BeforeVeto");

        // 2. Precondition failure (canvas editing) must not trigger BeforeVeto.
        host.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorTextureAtlasRequest(2048, 2048, "Blocked"))
                        .status());
        assertTrue(phases.isEmpty(), "Canvas editing state must not trigger BeforeVeto");
        host.editing = false;

        // 3. First-time creation vetoed -> REJECTED, no Undo, no atlas created, zero Before/On/After.
        host.textureAtlases.clear();
        host.textureInputMode = "MODEL_IMAGE";
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                execute(executor, new EditorTextureAtlasRequest(2048, 1024, "BlockedFirst"))
                        .status());
        assertEquals(List.of("BEFORE_VETO:ADD_TEXTURE_ATLAS"), List.copyOf(phases));
        assertTrue(host.textureAtlases.isEmpty());
        assertEquals(0, host.undoPosition);

        // 4. First-time creation admitted -> BeforeVeto, Before, On, After(true).
        phases.clear();
        shouldVeto.set(false);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorTextureAtlasRequest(2048, 1024, "CreatedAtlas"))
                        .status());
        assertEquals(
                List.of(
                        "BEFORE_VETO:ADD_TEXTURE_ATLAS",
                        "BEFORE:ADD_TEXTURE_ATLAS",
                        "ON:ADD_TEXTURE_ATLAS",
                        "AFTER:ADD_TEXTURE_ATLAS:true"),
                List.copyOf(phases));
        assertEquals(1, host.textureAtlases.size());

        // 5. First-time creation failure -> rollback + Before, no On, After(false).
        phases.clear();
        host.textureAtlases.clear();
        host.textureInputMode = "MODEL_IMAGE";
        host.failOnAtlasCacheSetup = true;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(new EditorTextureAtlasRequest(1024, 1024, "BrokenFirst"), null));
        assertEquals(
                List.of("BEFORE_VETO:ADD_TEXTURE_ATLAS", "BEFORE:ADD_TEXTURE_ATLAS", "AFTER:ADD_TEXTURE_ATLAS:false"),
                List.copyOf(phases));
        assertTrue(host.textureAtlases.isEmpty());
        host.failOnAtlasCacheSetup = false;

        // 6. Existing atlas resize vetoed (while locked) -> REJECTED, lock/size/name/undo unchanged.
        host.textureAtlases.add(host.defaultAtlas);
        host.defaultAtlas.setLockCachedAtlasImage(true);
        final int undoBeforeVetoUpdate = host.undoPosition;
        phases.clear();
        shouldVeto.set(true);
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                execute(executor, new EditorTextureAtlasRequest(2048, 2048, "BlockedResize"))
                        .status());
        assertEquals(List.of("BEFORE_VETO:RESIZE_TEXTURE_ATLAS"), List.copyOf(phases));
        assertEquals("Texture_00", host.defaultAtlas.getName());
        assertEquals(1024, host.defaultAtlas.getWidth());
        assertEquals(1024, host.defaultAtlas.getHeight());
        assertTrue(host.defaultAtlas.getLockCachedAtlasImage());
        assertEquals(undoBeforeVetoUpdate, host.undoPosition);

        // 7. Existing atlas rename-only vetoed -> REJECTED, name/undo unchanged.
        phases.clear();
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                execute(executor, new EditorTextureAtlasRequest(1024, 1024, "BlockedRename"))
                        .status());
        assertEquals(List.of("BEFORE_VETO:RESIZE_TEXTURE_ATLAS"), List.copyOf(phases));
        assertEquals("Texture_00", host.defaultAtlas.getName());
        assertEquals(undoBeforeVetoUpdate, host.undoPosition);

        // 8. Existing atlas rename-only admitted -> RESIZE_TEXTURE_ATLAS full lifecycle.
        phases.clear();
        shouldVeto.set(false);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorTextureAtlasRequest(1024, 1024, "RenamedOnly"))
                        .status());
        assertEquals(
                List.of(
                        "BEFORE_VETO:RESIZE_TEXTURE_ATLAS",
                        "BEFORE:RESIZE_TEXTURE_ATLAS",
                        "ON:RESIZE_TEXTURE_ATLAS",
                        "AFTER:RESIZE_TEXTURE_ATLAS:true"),
                List.copyOf(phases));
        assertEquals("RenamedOnly", host.defaultAtlas.getName());
        assertEquals(1024, host.defaultAtlas.getWidth());
        assertEquals(1024, host.defaultAtlas.getHeight());
        assertTrue(host.defaultAtlas.getLockCachedAtlasImage());

        // 9. Existing atlas resize admitted -> RESIZE_TEXTURE_ATLAS full lifecycle.
        phases.clear();
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                execute(executor, new EditorTextureAtlasRequest(2048, 2048, "ResizedAtlas"))
                        .status());
        assertEquals(
                List.of(
                        "BEFORE_VETO:RESIZE_TEXTURE_ATLAS",
                        "BEFORE:RESIZE_TEXTURE_ATLAS",
                        "ON:RESIZE_TEXTURE_ATLAS",
                        "AFTER:RESIZE_TEXTURE_ATLAS:true"),
                List.copyOf(phases));
        assertEquals("ResizedAtlas", host.defaultAtlas.getName());
        assertEquals(2048, host.defaultAtlas.getWidth());
        assertEquals(2048, host.defaultAtlas.getHeight());
        assertTrue(host.defaultAtlas.getLockCachedAtlasImage());

        // 10. Existing atlas mid-edit failure -> rollback + Before, no On, After(false).
        phases.clear();
        host.failOnAtlasCacheSetup = true;
        assertThrows(
                VerifiedAccessException.class,
                () -> executor.execute(new EditorTextureAtlasRequest(4096, 4096, "FailResize"), null));
        assertEquals(
                List.of(
                        "BEFORE_VETO:RESIZE_TEXTURE_ATLAS",
                        "BEFORE:RESIZE_TEXTURE_ATLAS",
                        "AFTER:RESIZE_TEXTURE_ATLAS:false"),
                List.copyOf(phases));
        assertEquals("ResizedAtlas", host.defaultAtlas.getName());
        assertEquals(2048, host.defaultAtlas.getWidth());
        assertEquals(2048, host.defaultAtlas.getHeight());
        assertTrue(host.defaultAtlas.getLockCachedAtlasImage());
    }

    @Test
    void textureAtlasLifecycleEventsBindLazilyBeforeOrAfterInitializationAndClearOnClose() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final TextureAtlasLifecycleEvents atlasEvents = new TextureAtlasLifecycleEvents();
        atlasEvents.attachEventBroker(broker);

        final List<TextureAtlasLifecycleEvent.Operation> vetoedOperations = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker.Owner vetoOwner = broker.admit("cmd.atlas.lazy.veto");
        broker.subscribe(vetoOwner.key(), TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
            vetoedOperations.add(event.operation());
            event.cancel("policy");
        });
        vetoOwner.activate();

        // Bind BEFORE lazy executor initialization.
        final FakeHost hostBefore = new FakeHost();
        try (VerifiedEditorCommandAdapter adapterBefore = hostBefore.commandAdapter()) {
            adapterBefore.bindTextureAtlasLifecycleEvents(atlasEvents);
            final EditorCommandResult result =
                    adapterBefore.execute(new EditorTextureAtlasRequest(2048, 2048, "Blocked"), null);
            assertEquals(EditorCommandResult.Status.REJECTED, result.status());
            assertEquals(List.of(TextureAtlasLifecycleEvent.Operation.RESIZE_TEXTURE_ATLAS), vetoedOperations);
        }

        // Bind AFTER lazy executor initialization, then verify close() clears state.
        vetoedOperations.clear();
        final FakeHost hostAfter = new FakeHost();
        final VerifiedEditorCommandAdapter adapterAfter = hostAfter.commandAdapter();
        try {
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    adapterAfter
                            .execute(new EditorTextureAtlasRequest(2048, 2048, "First"), null)
                            .status());
            assertTrue(vetoedOperations.isEmpty());

            adapterAfter.bindTextureAtlasLifecycleEvents(atlasEvents);
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    adapterAfter
                            .execute(new EditorTextureAtlasRequest(4096, 4096, "BlockedAfterBind"), null)
                            .status());
            assertEquals(List.of(TextureAtlasLifecycleEvent.Operation.RESIZE_TEXTURE_ATLAS), vetoedOperations);
        } finally {
            adapterAfter.close();
        }
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapterAfter
                        .execute(new EditorTextureAtlasRequest(2048, 2048, "AfterClose"), null)
                        .status());
    }

    @Test
    void createYureEnforcesVersionGateDelegatesToAutoYureBridgeAndValidatesInputs() {
        final FakeHost host = new FakeHost();
        // Cubism 5.0.06 does not support CREATE_YURE (minimum 5.1.00).
        final VerifiedWave2ModelingCommandExecutor legacyExecutor = host.wave2ModelingExecutor("5.0.06");
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                execute(legacyExecutor, new EditorCreateYureRequest(true, "TOP", false))
                        .status());

        // Without native AutoYure bridge delegate, CREATE_YURE fails closed with UNAVAILABLE.
        final VerifiedWave2ModelingCommandExecutor noBridgeExecutor =
                host.wave2ModelingExecutorWithoutAutoYureBridge("5.3.05");
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                execute(noBridgeExecutor, new EditorCreateYureRequest(true, "TOP", false))
                        .status());

        final VerifiedWave2ModelingCommandExecutor executor = host.wave2ModelingExecutor("5.3.05");
        // Selection containing only a generic controllable (not CWarpDeformerSource) fails closed.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorCreateYureRequest(true, "TOP", false))
                        .status());

        // Select a real CWarpDeformerSource.
        final FakeWarpDeformer warpDeformer = new FakeWarpDeformer("D_HAIR_FRONT");
        host.selected.clear();
        host.selected.add(warpDeformer);

        // Invalid root direction fails closed before invoking the bridge.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorCreateYureRequest(true, "DIAGONAL", false))
                        .status());
        assertEquals(0, host.autoYureBindings.size());

        // Unknown explicit parameterId fails closed before invoking the bridge.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                execute(executor, new EditorCreateYureRequest(true, "TOP", false, "ParamDoesNotExist"))
                        .status());
        assertEquals(0, host.autoYureBindings.size());

        // Explicit parameterId + explicit left/right configs delegate directly to NativeAutoYureBridge.applyBinding.
        final YureDeformConfig.Spec leftSpec = new YureDeformConfig.Spec(15.0f, 35.0f, 0.25f, 0.5);
        final YureDeformConfig.Spec rightSpec = new YureDeformConfig.Spec(20.0f, 40.0f, 0.30f, 0.6);
        final EditorCommandResult explicitResult =
                execute(executor, new EditorCreateYureRequest(false, "LEFT", true, "ParamAngleX", leftSpec, rightSpec));
        assertEquals(EditorCommandResult.Status.EXECUTED, explicitResult.status());
        assertEquals(1, host.autoYureBindings.size());
        final AutoYure.BindingSpec explicitBinding = host.autoYureBindings.get(0);
        assertEquals(new DeformerId("D_HAIR_FRONT"), explicitBinding.deformerId());
        assertEquals(new ParameterId("ParamAngleX"), explicitBinding.parameterId());
        assertEquals(YureRootDirection.LEFT, explicitBinding.config().rootDirection());
        assertFalse(explicitBinding.config().syncLeftRight());
        assertTrue(explicitBinding.config().isFlip());
        assertEquals(leftSpec, explicitBinding.config().left());
        assertEquals(rightSpec, explicitBinding.config().right());

        // Legacy 3-arg request falls back to first parameter and default YureDeformConfig.Spec.
        final EditorCommandResult legacyResult = execute(executor, new EditorCreateYureRequest(true, "BOTTOM", false));
        assertEquals(EditorCommandResult.Status.EXECUTED, legacyResult.status());
        assertEquals(2, host.autoYureBindings.size());
        final AutoYure.BindingSpec legacyBinding = host.autoYureBindings.get(1);
        assertEquals(new DeformerId("D_HAIR_FRONT"), legacyBinding.deformerId());
        assertEquals(new ParameterId("ParamAngleZ"), legacyBinding.parameterId());
        assertEquals(YureRootDirection.BOTTOM, legacyBinding.config().rootDirection());
        assertTrue(legacyBinding.config().syncLeftRight());
        assertFalse(legacyBinding.config().isFlip());
        assertNotNull(legacyBinding.config().left());
        assertNotNull(legacyBinding.config().right());

        // Bridge failure propagates instead of claiming EXECUTED.
        host.failOnAutoYureBridge = true;
        assertThrows(
                IllegalStateException.class,
                () -> executor.execute(new EditorCreateYureRequest(false, "BOTTOM", false), null));
        host.failOnAutoYureBridge = false;
    }

    private static EditorCommandResult execute(
            final VerifiedParameterizedCommandExecutor executor, final EditorParameterizedRequest request) {
        try {
            return executor.execute(request, null);
        } catch (final VerifiedTypedEditorCommandOperations.InvalidState invalidState) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
    }

    private static final int PUBLIC = StaticSelector.ACCESS_PUBLIC;
    private static final int STATIC = StaticSelector.ACCESS_STATIC;
    private static final String APP_INSTANCE_ALIAS = "cubism.ui-top-menu.app-controller.instance";
    private static final String FAKE_VERSION = "5.3.05";

    /**
     * Fake exact-version host mirroring every selector the five extended commands resolve, wired to
     * an undo manager that restores a real snapshot so rollback readback is observable.
     */
    static final class FakeHost {

        private final List<FakeParameterGroup> groups = new ArrayList<>();
        private final List<FakeParameter> parameters = new ArrayList<>();
        private final List<FakePart> parts = new ArrayList<>();
        private final List<FakeDeformer> deformers = new ArrayList<>();
        private final List<FakeDrawable> artMeshes = new ArrayList<>();
        private final List<FakeDrawable> artPaths = new ArrayList<>();
        private final List<FakeConstraint> constraints = new ArrayList<>();
        private final List<Object> selected = new ArrayList<>();
        private final List<Object> textureAtlases = new ArrayList<>();
        private final Map<String, String> idByGuid = new LinkedHashMap<>();
        private final Map<String, FakeControllableInstance> blendInstancesByGuid = new LinkedHashMap<>();
        private final FakeTextureAtlas defaultAtlas = new FakeTextureAtlas("Texture_00", 1024, 1024);
        final FakeViewerSetting viewerSetting = new FakeViewerSetting(List.of(
                new FakeTrackCursorSetting(new FakeParameterGuid("guid-stale"), "X", 1.0f),
                new FakeTrackCursorSetting(new FakeParameterGuid("guid-angle-z"), "Y", 1.0f)));

        private final List<FakeGroupUndo> undoHistory = new ArrayList<>();
        final List<AutoYure.BindingSpec> autoYureBindings = new ArrayList<>();
        final List<String> idConvertEvents = new ArrayList<>();

        int undoPosition;
        int lastModified;
        int conversions;
        int to21Calls;
        int to30Calls;
        int statisticsWrites;
        int modelInstancesUpdated;
        int paramInstanceUpdated;
        boolean lastUpdateParamInstanceFlag;
        int canvasRepaints;
        String textureInputMode = "ATLAS";
        int reinitTextureInputCalls;
        int removeAllAtlasesCalls;
        int layoutSettingGetAutoLayoutCalls;
        int autoLayoutExecuteCalls;
        int committedEntryTransforms;
        FakeAutoInsertType lastAutoInsertType;
        FakeAutoLayoutSetting lastAutoLayoutSetting;
        boolean autoLayoutReturnFalse;
        boolean autoLayoutThrowException;
        final List<String> atlasEvents = new ArrayList<>();
        boolean failOnAtlasCacheSetup;
        int updatePartCalls;
        int updateDeformerCalls;
        int updateParameterCalls;
        int modelInstancesUpdateAttempts;
        int inspectorRefreshes;
        int reorganizeCalls;
        int showViewerLaunches;
        int blendInterpolations;
        float lastBlendWeight;
        int clipboardBlendCalls;
        float lastClipboardWeight;
        int parameterPropertyEditorUpdateCalls;
        int parameterPropertyEditorRebuildCalls;
        int parameterPaletteRefreshes;
        int parameterUndoRedoRebuilds;
        boolean validatorKeysOutsideRange;
        boolean validatorRejectRepeat;
        boolean validatorDefaultChangeAffectsMorphTarget;
        boolean ignoreParameterDescriptionWrite;
        FakeParameterSet parameterSet;
        final FakeModel runtimeModel = new FakeModel();
        final FakeDocument document = new FakeDocument();
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeUndoManager undoManager = new FakeUndoManager();
        boolean clipboardCopyPasteV50Called;
        boolean clipboardCopyPasteV52Called;
        int failOnClipboardBlendCall = -1;
        final Clipboard clipboard = new Clipboard("fake-cubism-clipboard");
        boolean editing;
        boolean headless = true;
        boolean formAnimationViewActive;
        boolean failOnBeginCanvasEditAfterPartialOpen;
        boolean failOnParameterNameWrite;
        boolean failOnGroupDescriptionWrite;
        boolean failOnConstraintRemove;
        boolean failOnConstraintTryAdd;
        boolean corruptConstraintBlendWeight;
        boolean failOnTextureAtlasHeightWrite;
        boolean failOnAutoYureAddConfig;
        boolean failOnAutoYureBridge;
        boolean failOnPartIdWrite;
        boolean failOnceOnUpdateModelInstances;
        boolean failOnceOnUpdateDeformer;
        String returnNullOnCreateUniqueIdCandidate;
        List<String> lastSyncedParameterIds = List.of();
        final List<String> registeredIdMapEntries = new ArrayList<>();
        boolean failOnBlendInterpolate;
        int failOnBlendInterpolateCall = -1;
        int failOnUpdateModelInstancesCall = -1;
        boolean failOnViewerSettingReorganize;
        boolean suppressUndo;
        CubismModel activeModel = fakeCubismModel();

        FakeHost() {
            groups.add(new FakeParameterGroup(new FakeParameterGroupId("ParamGroup1"), "Eyes", "Eye parameters"));
            groups.add(new FakeParameterGroup(new FakeParameterGroupId("ParamGroup2"), "Brows", "Brow parameters"));
            parameters.add(new FakeParameter(
                    new FakeParameterId("ParamAngleZ"),
                    parameterGuid("guid-angle-z", "ParamAngleZ"),
                    "ParamAngleZ",
                    -10.0f,
                    10.0f,
                    0.0f,
                    false));
            parameters.add(new FakeParameter(
                    new FakeParameterId("ParamAngleX"),
                    parameterGuid("guid-angle-x", "ParamAngleX"),
                    "ParamAngleX",
                    -30.0f,
                    30.0f,
                    0.0f,
                    false));
            parameters.add(new FakeParameter(
                    new FakeParameterId("ParamMorph"),
                    parameterGuid("guid-morph", "ParamMorph"),
                    "ParamMorph",
                    0.0f,
                    1.0f,
                    0.0f,
                    false,
                    true));
            parameterSet = new FakeParameterSet(parameters);
            idByGuid.put("guid-stale", "StaleParam");
            parts.add(new FakePart(new FakePartId("__RootPart__")));
            parts.add(new FakePart(new FakePartId("PartBody")));
            deformers.add(new FakeDeformer(new FakeDeformerId("DeformerHead")));
            artMeshes.add(new FakeDrawable(new FakeDrawableId("ArtmeshEye")));
            artPaths.add(new FakeDrawable(new FakeDrawableId("ArtpathHair")));
            selected.add(new FakeParameterControllableSource());
            blendInstancesByGuid.put(
                    "guid-controllable-1",
                    new FakeControllableInstance(
                            new FakeForm(new float[] {0.0f, 0.0f}), new FakeForm(new float[] {1.0f, 1.0f})));
            textureAtlases.add(defaultAtlas);
            FakeIdConverter.a = new FakeIdConverter();
            FakeIdConverterEngine.INSTANCE = new FakeIdConverterEngine();
            FakeCopyPasteUtil.INSTANCE = new FakeCopyPasteUtil();
            current = this;
        }

        void setBlendShapeClipboard(final List<FakeShapeCopyData> entries) {
            final FakeClipboardBlendShape data = new FakeClipboardBlendShape(entries);
            final FakeClipboardTransferable transferable = new FakeClipboardTransferable(data);
            clipboard.setContents(transferable, null);
        }

        private static CubismModel fakeCubismModel() {
            final ModelStatistics stats = new ModelStatistics(
                    3, 1, 2, 2, 1, 8, 4, 1, 0, 0, java.util.OptionalInt.empty(), java.util.OptionalInt.empty());
            final DeformerValidationReport deformerReport = new DeformerValidationReport(1, List.of(), List.of());
            final ParameterMappingReport mappingReport = new ParameterMappingReport(3, 2, List.of());
            return (CubismModel) java.lang.reflect.Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "statistics" -> stats;
                        case "validateDeformers" -> deformerReport;
                        case "validateParameterMappings" -> mappingReport;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        static FakeHost current;

        VerifiedCommandSupport commandSupport() {
            return new VerifiedCommandSupport(baseResolver(), APP_INSTANCE_ALIAS);
        }

        void registerBlendTarget(final String guid, final FakeForm currentKeyform, final FakeForm calculatedForm) {
            blendInstancesByGuid.put(guid, new FakeControllableInstance(currentKeyform, calculatedForm));
        }

        FakeControllableInstance blendInstance(final FakeParameterGuid guid) {
            return blendInstancesByGuid.computeIfAbsent(
                    guid.value(),
                    ignored -> new FakeControllableInstance(
                            new FakeForm(new float[] {0.0f, 0.0f}), new FakeForm(new float[] {1.0f, 1.0f})));
        }

        VerifiedParameterSettingsCommandExecutor parameterSettingsExecutor() {
            return parameterSettingsExecutor(true, true);
        }

        VerifiedEditorCommandAdapter commandAdapter() {
            return new VerifiedEditorCommandAdapter(
                    baseResolver(), null, null, null, modelingResolver(), null, null, extendedResolver(), null, null);
        }

        VerifiedParameterSettingsCommandExecutor parameterSettingsExecutor(
                final boolean definitionWriteAuthorized, final boolean metadataSelectorsPresent) {
            final VerifiedMemberResolver modelResolver =
                    editorModelResolver(definitionWriteAuthorized, metadataSelectorsPresent);
            final EditorBackedCubismModelAccess modelAccess =
                    new EditorBackedCubismModelAccess(modelResolver, "test-session");
            return new VerifiedParameterSettingsCommandExecutor(
                    new VerifiedCommandSupport(baseResolver(), APP_INSTANCE_ALIAS),
                    extendedResolver(),
                    modelingResolver(),
                    modelResolver,
                    modelAccess::active);
        }

        VerifiedValidationAndToolsCommandExecutor validationAndToolsExecutor() {
            return new VerifiedValidationAndToolsCommandExecutor(
                    new VerifiedCommandSupport(baseResolver(), APP_INSTANCE_ALIAS),
                    extendedResolver(),
                    () -> activeModel,
                    () -> headless);
        }

        VerifiedWave2ModelingCommandExecutor wave2ModelingExecutor() {
            return wave2ModelingExecutor(FAKE_VERSION);
        }

        VerifiedWave2ModelingCommandExecutor wave2ModelingExecutor(final String version) {
            return new VerifiedWave2ModelingCommandExecutor(
                    new VerifiedCommandSupport(baseResolver(), APP_INSTANCE_ALIAS),
                    extendedResolver(version),
                    modelingResolver(),
                    binding -> {
                        if (failOnAutoYureBridge) {
                            throw new IllegalStateException("fake AutoYure bridge refused binding");
                        }
                        autoYureBindings.add(binding);
                    });
        }

        VerifiedWave2ModelingCommandExecutor wave2ModelingExecutorWithoutAutoYureBridge(final String version) {
            return new VerifiedWave2ModelingCommandExecutor(
                    new VerifiedCommandSupport(baseResolver(), APP_INSTANCE_ALIAS),
                    extendedResolver(version),
                    modelingResolver());
        }

        VerifiedWave2ModelingCommandExecutor wave2ModelingExecutorWithoutAliases(final Set<String> excludedAliases) {
            return new VerifiedWave2ModelingCommandExecutor(
                    new VerifiedCommandSupport(baseResolver(), APP_INSTANCE_ALIAS),
                    extendedResolver(FAKE_VERSION, excludedAliases),
                    modelingResolver());
        }

        List<Object> lastAdmittedUndoTargets() {
            if (undoPosition <= 0 || undoPosition > undoHistory.size()) {
                return List.of();
            }
            return undoHistory.get(undoPosition - 1).edits.stream()
                    .map(edit -> edit instanceof FakeSimpleUndo simple ? simple.target : edit)
                    .toList();
        }

        String parameterId(final FakeParameterGuid guid) {
            final String id = idByGuid.get(guid.value());
            if (id == null) {
                throw new IllegalArgumentException("unregistered fake parameter guid: " + guid.value());
            }
            return id;
        }

        private FakeParameterGuid parameterGuid(final String guid, final String parameterId) {
            idByGuid.put(guid, parameterId);
            return new FakeParameterGuid(guid);
        }

        FakeGroupUndo beginEdit(final String label) {
            editing = true;
            while (undoHistory.size() > undoPosition) {
                undoHistory.remove(undoHistory.size() - 1);
            }
            final FakeGroupUndo group = new FakeGroupUndo(label);
            undoHistory.add(group);
            undoPosition = undoHistory.size();
            if (failOnBeginCanvasEditAfterPartialOpen) {
                throw new IllegalStateException("fake host failed after partially opening canvas edit");
            }
            return group;
        }

        void endEdit() {
            editing = false;
            idConvertEvents.add("endEdit");
        }

        void undo() {
            if (suppressUndo) {
                undoPosition = Math.max(0, undoPosition - 1);
                return;
            }
            if (undoPosition > 0) {
                undoPosition--;
                undoHistory.get(undoPosition).undo();
            }
        }

        void redo() {
            if (undoPosition < undoHistory.size()) {
                undoHistory.get(undoPosition).redo();
                undoPosition++;
            }
        }

        private VerifiedMemberResolver editorModelResolver(
                final boolean definitionWriteAuthorized, final boolean metadataSelectorsPresent) {
            final String app = internal(FakeApp.class);
            final String doc = internal(FakeDocument.class);
            final String view = internal(FakeViewContext.class);
            final String mode = internal(FakeEditMode.class);
            final String groupUndo = internal(FakeGroupUndo.class);
            final String simpleUndo = internal(FakeSimpleUndo.class);
            final String modelSource = internal(FakeModelSource.class);
            final String model = internal(FakeModel.class);
            final String paramSet = internal(FakeParameterSet.class);
            final String paramInst = internal(FakeParameterInstance.class);
            final String paramSrc = internal(FakeParameter.class);
            final String id = internal(FakeId.class);
            final String guid = internal(FakeParameterGuid.class);
            final String mainFrame = internal(FakeMainFrame.class);
            final String palette = internal(FakeParameterPalette.class);
            final String paletteView = internal(FakeParameterPaletteView.class);
            final String operation = internal(FakeParameterOperation.class);
            final String propertyEditor = internal(FakeParameterPropertyEditor.class);
            final String validator = internal(FakeParameterValidator.class);
            final String helperOwner = internal(FakeParameterHelperOwner.class);
            final String helper = internal(FakeParameterHelper.class);
            final String callback = internal(FakeHostFunction0.class);
            final String controllable = internal(FakeBindingControllable.class);
            final String keyformGrid = internal(FakeBindingKeyformGrid.class);
            final String morphTargetSet = internal(FakeBindingMorphTargetSet.class);
            final String undoMgr = internal(FakeUndoManager.class);
            final String completePack = internal(FakeCompletePack.class);
            final List<StaticSelector> selectors = new ArrayList<>(List.of(
                    StaticSelector.classSelector("cubism.editor-model.app-controller.class", app),
                    StaticSelector.staticMethod(
                            "cubism.editor-model.app-controller.instance",
                            app,
                            "instance",
                            "()L" + app + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            "cubism.editor-model.app-controller.current-document",
                            app,
                            "currentDocument",
                            "()L" + doc + ";",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.app-controller.main-frame",
                            app,
                            "mainFrame",
                            "()L" + mainFrame + ";",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.app-controller.complete-pack",
                            app,
                            "completePack",
                            "()L" + completePack + ";",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.complete-pack.update-parameter",
                            completePack,
                            "updateParameter",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.complete-pack.repaint-canvas",
                            completePack,
                            "repaintCanvas",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.modeling-document.mark-dirty",
                            doc,
                            "updateLastModifiedTime",
                            "()V",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.modeling-document.class", doc),
                    StaticSelector.method(
                            "cubism.editor-model.modeling-document.model-source",
                            doc,
                            "modelSource",
                            "()L" + modelSource + ";",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.modeling-document.edit-mode",
                            doc,
                            "editMode",
                            "()L" + mode + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.modeling-view.class", view),
                    StaticSelector.classSelector("cubism.editor-model.edit-mode.class", mode),
                    StaticSelector.method(
                            "cubism.editor-model.edit-mode.begin",
                            mode,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + groupUndo + ";",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.edit-mode.end", mode, "endEdit", "(ZLjava/lang/Object;)Z", PUBLIC),
                    StaticSelector.method("cubism.editor-model.undo.group-undo", groupUndo, "undo", "()V", PUBLIC),
                    StaticSelector.constructor(
                            "cubism.editor-model.simple-undo.create",
                            simpleUndo,
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.undo.add", groupUndo, "add", "(L" + simpleUndo + ";Z)Z", PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.model-source.class", modelSource),
                    StaticSelector.method(
                            "cubism.editor-model.model-source.guid", modelSource, "guid", "()L" + guid + ";", PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.model-source.current-instance",
                            modelSource,
                            "currentInstance",
                            "()L" + model + ";",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.model-source.all-objects",
                            modelSource,
                            "allObjects",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.model.class", model),
                    StaticSelector.method(
                            "cubism.editor-model.model.parameter-set",
                            model,
                            "parameterSet",
                            "()L" + paramSet + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-set.class", paramSet),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-set.parameters",
                            paramSet,
                            "parameters",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter.class", paramInst),
                    StaticSelector.method(
                            "cubism.editor-model.parameter.id", paramInst, "id", "()L" + id + ";", PUBLIC),
                    StaticSelector.method("cubism.editor-model.parameter.value", paramInst, "value", "()F", PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter.source",
                            paramInst,
                            "source",
                            "()L" + paramSrc + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-source.class", paramSrc),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.minimum", paramSrc, "getMinValue", "()F", PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.maximum", paramSrc, "getMaxValue", "()F", PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.default", paramSrc, "getDefaultValue", "()F", PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.name",
                            paramSrc,
                            "getName",
                            "()Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.repeat", paramSrc, "isRepeat", "()Z", PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.morph-target",
                            paramSrc,
                            "isMorphTarget",
                            "()Z",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.combined", paramSrc, "isCombined", "()Z", PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.guid",
                            paramSrc,
                            "getGuid",
                            "()L" + guid + ";",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-source.model-source",
                            paramSrc,
                            "modelSource",
                            "()L" + modelSource + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.id.class", id),
                    StaticSelector.method(
                            "cubism.editor-model.id.value", id, "getIdString", "()Ljava/lang/String;", PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.guid.class", guid),
                    StaticSelector.method(
                            "cubism.editor-model.guid.value", guid, "value", "()Ljava/lang/String;", PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.main-frame.class", mainFrame),
                    StaticSelector.method(
                            "cubism.editor-model.main-frame.parameter-palette",
                            mainFrame,
                            "parameterPalette",
                            "()L" + palette + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-palette.class", palette),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-palette.view",
                            palette,
                            "view",
                            "()L" + paletteView + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-palette-view.class", paletteView),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-palette-view.operation",
                            paletteView,
                            "operation",
                            "()L" + operation + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-operation.class", operation),
                    StaticSelector.staticMethod(
                            "cubism.editor-model.parameter-operation.property-editor",
                            operation,
                            "propertyEditor",
                            "(L" + operation + ";)L" + propertyEditor + ";",
                            PUBLIC | STATIC),
                    StaticSelector.staticMethod(
                            "cubism.editor-model.parameter-operation.validator",
                            operation,
                            "validator",
                            "(L" + operation + ";)L" + validator + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-operation.refresh", operation, "refresh", "(Z)V", PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-property-editor.class", propertyEditor),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-property-editor.update-definition",
                            propertyEditor,
                            "updateDefinition",
                            "(L" + paramSrc + ";Ljava/lang/String;FFFLjava/lang/String;ZZZL" + callback + ";)Z",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-property-editor.rebuild-keep-value",
                            propertyEditor,
                            "rebuildKeepValue",
                            "()V",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-validator.class", validator),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-validator.valid-id",
                            validator,
                            "validId",
                            "(Ljava/lang/String;)Z",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-validator.supports-type",
                            validator,
                            "supportsType",
                            "(Z)Z",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-validator.reject-type-change",
                            validator,
                            "rejectTypeChange",
                            "(L" + paramSrc + ";ZZ)Z",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-validator.allow-repeat",
                            validator,
                            "allowRepeat",
                            "(L" + paramSrc + ";Z)Z",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-validator.keys-outside-range",
                            validator,
                            "keysOutsideRange",
                            "(L" + guid + ";FF)Z",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-validator.default-change-affects-morph-target",
                            validator,
                            "defaultChangeAffectsMorphTarget",
                            "(L" + paramSrc + ";F)Z",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-helper-owner.class", helperOwner),
                    StaticSelector.classSelector("cubism.editor-model.parameter-helper.class", helper),
                    StaticSelector.field(
                            "cubism.editor-model.parameter-helper.instance",
                            helperOwner,
                            "INSTANCE",
                            "L" + helper + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-helper.morph-target-eligible",
                            helper,
                            "morphTargetEligible",
                            "(L" + paramSrc + ";)Z",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.parameter-controllable.class", controllable),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-controllable.keyform-grid",
                            controllable,
                            "keyformGrid",
                            "()L" + keyformGrid + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.keyform-grid.class", keyformGrid),
                    StaticSelector.method(
                            "cubism.editor-model.keyform-grid.contains-parameter",
                            keyformGrid,
                            "contains",
                            "(L" + guid + ";)Z",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-model.parameter-controllable.morph-target-set",
                            controllable,
                            "morphTargetSet",
                            "()L" + morphTargetSet + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-model.morph-target-set.class", morphTargetSet),
                    StaticSelector.method(
                            "cubism.editor-model.morph-target-set.contains-parameter",
                            morphTargetSet,
                            "contains",
                            "(L" + guid + ";)Z",
                            PUBLIC),
                    StaticSelector.constructor(
                            "cubism.editor-model.parameter-refresh-callback.create",
                            internal(FakeRefreshCallback.class),
                            "(L" + operation + ";)V",
                            0),
                    StaticSelector.method(
                            "cubism.editor-history.document.undo-manager",
                            doc,
                            "undoManager",
                            "()L" + undoMgr + ";",
                            PUBLIC),
                    StaticSelector.classSelector("cubism.editor-history.manager.class", undoMgr),
                    StaticSelector.method(
                            "cubism.editor-history.manager.entries", undoMgr, "entries", "()Ljava/util/List;", PUBLIC),
                    StaticSelector.method("cubism.editor-history.manager.position", undoMgr, "position", "()I", PUBLIC),
                    StaticSelector.method("cubism.editor-history.manager.can-undo", undoMgr, "canUndo", "()Z", PUBLIC),
                    StaticSelector.method("cubism.editor-history.manager.can-redo", undoMgr, "canRedo", "()Z", PUBLIC),
                    StaticSelector.classSelector("cubism.editor-history.entry.class", groupUndo),
                    StaticSelector.method(
                            "cubism.editor-history.entry.presentation-name",
                            groupUndo,
                            "presentationName",
                            "()Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-history.entry.significant", groupUndo, "significant", "()Z", PUBLIC)));
            if (metadataSelectorsPresent) {
                selectors.addAll(List.of(
                        StaticSelector.method(
                                "cubism.editor-model.parameter-source.decimal-places",
                                paramSrc,
                                "getDecimalPlaces",
                                "()I",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.parameter-source.snap-epsilon",
                                paramSrc,
                                "getSnapEpsilon",
                                "()F",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.parameter-source.interpolation-epsilon",
                                paramSrc,
                                "getInterpolationEpsilon",
                                "()F",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.parameter-source.description",
                                paramSrc,
                                "getDescription",
                                "()Ljava/lang/String;",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.parameter-source.set-decimal-places",
                                paramSrc,
                                "setDecimalPlaces",
                                "(I)V",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.parameter-source.set-description",
                                paramSrc,
                                "setDescription",
                                "(Ljava/lang/String;)V",
                                PUBLIC)));
            }
            return TestVerifiedResolvers.create(
                    FAKE_VERSION,
                    EditorParameterDefinitionWriteSelectorContract.ADAPTER_SLICE_ID,
                    definitionWriteAuthorized
                            ? Set.of(
                                    "cubism.editor-model.read",
                                    "cubism.editor-model.write",
                                    "cubism.editor-history.read",
                                    EditorParameterDefinitionWriteSelectorContract.CAPABILITY_ID)
                            : Set.of(
                                    "cubism.editor-model.read",
                                    "cubism.editor-model.write",
                                    "cubism.editor-history.read"),
                    selectors,
                    loader());
        }

        private VerifiedMemberResolver baseResolver() {
            final String app = internal(FakeApp.class);
            final String view = internal(FakeViewContext.class);
            final String doc = internal(FakeDocument.class);
            final String mode = internal(FakeEditMode.class);
            final String undo = internal(FakeUndoManager.class);
            final String source = internal(FakeModelSource.class);
            final String groupUndo = internal(FakeGroupUndo.class);
            final String simpleUndo = internal(FakeSimpleUndo.class);
            final String undoable = internal(FakeUndoable.class);
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.staticMethod(
                            APP_INSTANCE_ALIAS, app, "instance", "()L" + app + ";", PUBLIC | STATIC),
                    StaticSelector.method(
                            Aliases.CANVAS_COMPLETE_PACK,
                            app,
                            "completePack",
                            "()L" + internal(FakeCompletePack.class) + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app, "currentViewContext", "()L" + view + ";", PUBLIC),
                    StaticSelector.classSelector(Aliases.CANVAS_MODELING_VIEW, view),
                    StaticSelector.classSelector(
                            Aliases.CANVAS_FORM_ANIMATION_VIEW, internal(FakeFormAnimationViewContext.class)),
                    StaticSelector.method(Aliases.CANVAS_MODELING_DOC, view, "modelingDoc", "()L" + doc + ";", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_EDIT_MODE, doc, "editMode", "()L" + mode + ";", PUBLIC),
                    StaticSelector.classSelector(Aliases.CANVAS_EDIT_MODE_MAIN, mode),
                    StaticSelector.method(
                            Aliases.CANVAS_MODEL_SOURCE, doc, "modelSource", "()L" + source + ";", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_CANVAS, source, "canvas", "()Ljava/lang/Object;", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_MODEL, view, "model", "()Ljava/lang/Object;", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_IS_EDITING, mode, "isEditing", "()Z", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_UNDO_MANAGER, mode, "undoManager", "()L" + undo + ";", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_UNDO_POS, undo, "getCurrentPos", "()I", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_UNDO, undo, "undo", "()V", PUBLIC),
                    StaticSelector.constructor(
                            Aliases.CANVAS_SIMPLE_UNDO,
                            simpleUndo,
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.CANVAS_GROUP_ADD, groupUndo, "plusAssign", "(L" + undoable + ";)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.CANVAS_BEGIN_EDIT,
                            mode,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + groupUndo + ";",
                            PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.CANVAS_END_EDIT_DEFAULT,
                            internal(FakeEditModeStatics.class),
                            "endEditDefault",
                            "(L" + mode + ";ZLjava/lang/Object;ILjava/lang/Object;)Z",
                            PUBLIC | STATIC),
                    StaticSelector.method(Aliases.CANVAS_MARK_DIRTY, doc, "updateLastModifiedTime", "()V", PUBLIC));
            return TestVerifiedResolvers.create(
                    FAKE_VERSION, "adapter.ui.top-menu", Set.of("cubism.ui-top-menu"), selectors, loader());
        }

        private VerifiedMemberResolver modelingResolver() {
            final String app = internal(FakeApp.class);
            final String mode = internal(FakeEditMode.class);
            final String selector = internal(FakeSelector.class);
            final String updateManager = internal(FakeUpdateManager.class);
            final String updateManagerStatics = internal(FakeUpdateManagerStatics.class);
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.method(Aliases.MODELING_SELECTOR, mode, "selector", "()L" + selector + ";", PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_SELECTED_OBJECTS, selector, "selected", "()Ljava/util/List;", PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_UPDATE_MANAGER, app, "updateManager", "()L" + updateManager + ";", PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.MODELING_UPDATE_INSPECTOR,
                            updateManagerStatics,
                            "updateInspector",
                            "(L" + updateManager + ";IILjava/lang/Object;)V",
                            PUBLIC | STATIC));
            return TestVerifiedResolvers.create(
                    FAKE_VERSION,
                    "adapter.editor-command.modeling",
                    Set.of("cubism.editor-command.modeling"),
                    selectors,
                    loader());
        }

        private VerifiedMemberResolver extendedResolver() {
            return extendedResolver(FAKE_VERSION, Set.of());
        }

        private VerifiedMemberResolver extendedResolver(final String version) {
            return extendedResolver(version, Set.of());
        }

        private VerifiedMemberResolver extendedResolver(final String version, final Set<String> excludedAliases) {
            final String source = internal(FakeModelSource.class);
            final String groupSet = internal(FakeParameterGroupSet.class);
            final String group = internal(FakeParameterGroup.class);
            final String groupId = internal(FakeParameterGroupId.class);
            final String id = internal(FakeId.class);
            final String parameter = internal(FakeParameter.class);
            final String parameterId = internal(FakeParameterId.class);
            final String guid = internal(FakeParameterGuid.class);
            final String controllable = internal(FakeParameterControllableSource.class);
            final String warpDeformer = internal(FakeWarpDeformer.class);
            final String morphSet = internal(FakeMorphTargetSet.class);
            final String constraintSet = internal(FakeConstraintSet.class);
            final String converter = internal(FakeIdConverter.class);
            final String view = internal(FakeViewContext.class);
            final String statistics = internal(FakeStatisticsController.class);
            final String textureManager = internal(FakeTextureManager.class);
            final String textureAtlas = internal(FakeTextureAtlas.class);
            final String editorTexture = internal(FakeEditorTexture.class);
            final String editorTextureCompanion = internal(FakeEditorTextureCompanion.class);
            final String autoInsertType = internal(FakeAutoInsertType.class);
            final String layoutSetting = internal(FakeLayoutSetting.class);
            final String autoLayoutSetting = internal(FakeAutoLayoutSetting.class);
            final String atlasUndoManager = internal(FakeAtlasUndoManager.class);
            final String atlasPageState = internal(FakeAtlasPageState.class);
            final String atlasContainerLayer = internal(FakeAtlasContainerLayer.class);
            final String atlasLayerRef = internal(FakeAtlasLayerRef.class);
            final String atlasLayoutTarget = internal(FakeAtlasLayoutTarget.class);
            final String atlasLayoutItem = internal(FakeAtlasLayoutItem.class);
            final String atlasLayoutEngine = internal(FakeAtlasLayoutEngine.class);
            final String atlasLayoutCancelFlag = internal(FakeAtlasLayoutCancelFlag.class);
            final String modelImageEntry = internal(FakeModelImageEntry.class);
            final String editLayerModelImage = internal(FakeEditLayerModelImage.class);
            final String fakeCAffine = internal(FakeCAffine.class);
            final String undoable = internal(FakeUndoable.class);
            final String undoListener = internal(FakeUndoListener.class);
            final String atlasUpdateUndo = internal(FakeAtlasUpdateUndo.class);
            final String yureDeformConfig = internal(FakeYureDeformConfig.class);
            final String yureRootDirection = internal(FakeYureRootDirection.class);
            final String autoYureConfig = internal(FakeAutoYureConfig.class);
            final String autoYureExtension = internal(FakeAutoYureConfigExtension.class);
            final String app = internal(FakeApp.class);
            final String mainFrameViewCtrl = internal(FakeMainFrameViewCtrl.class);
            final String idConverterEngine = internal(FakeIdConverterEngine.class);
            final String modelHandler = internal(FakeModelHandler.class);
            final String idMap = internal(FakeIdMap.class);
            final String deformer = internal(FakeDeformer.class);
            final String deformerId = internal(FakeDeformerId.class);
            final String drawable = internal(FakeDrawable.class);
            final String drawableId = internal(FakeDrawableId.class);
            final String completePack = internal(FakeCompletePack.class);
            final String updateManager = internal(FakeUpdateManager.class);
            final String part = internal(FakePart.class);
            final String partId = internal(FakePartId.class);
            final String viewerSetting = internal(FakeViewerSetting.class);
            final String trackCursorSetting = internal(FakeTrackCursorSetting.class);
            final String formAnimView = internal(FakeFormAnimationViewContext.class);
            final String model = internal(FakeModel.class);
            final String controllableInstance = internal(FakeControllableInstance.class);
            final String form = internal(FakeForm.class);
            final String rotForm = internal(FakeRotationDeformerForm.class);
            final String drawableForm = internal(FakeDrawableForm.class);
            final String deformerForm = internal(FakeDeformerForm.class);
            final String glueForm = internal(FakeGlueForm.class);
            final String partForm = internal(FakePartForm.class);
            final String aliasForm = internal(FakeAliasForm.class);
            final String floatColor = internal(FakeFloatColor.class);
            final String pointRef = internal(FakePointRef.class);
            final String vector2 = internal(FakeVector2.class);
            final String clipTransferable = internal(FakeClipboardTransferable.class);
            final String clipBlendShape = internal(FakeClipboardBlendShape.class);
            final String shapeCopyData = internal(FakeShapeCopyData.class);
            final String copyableDefaultImpls = internal(FakeCopyableDefaultImpls.class);
            final String copyPasteUtil = internal(FakeCopyPasteUtil.class);
            final String copyPasteCacheEntry = internal(FakeCopyPasteCacheEntry.class);
            final List<StaticSelector> selectors = new ArrayList<>(List.of(
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_PARAMETER_GROUP_SET,
                            source,
                            "getParameterGroupSet",
                            "()L" + groupSet + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GROUP_SET_GET_GROUPS,
                            groupSet,
                            "getGroups",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GROUP_GET_ID, group, "getId", "()L" + groupId + ";", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ID_GET_ID_STRING, id, "getIdString", "()Ljava/lang/String;", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
                            source,
                            "getAllParameters",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GET_ID, parameter, "getId", "()L" + parameterId + ";", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GET_GUID, parameter, "getGuid", "()L" + guid + ";", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GET_NAME, parameter, "getName", "()Ljava/lang/String;", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_SET_NAME, parameter, "setName", "(Ljava/lang/String;)V", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_PARAMETER_GET_MIN, parameter, "getMinValue", "()F", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_PARAMETER_SET_MIN, parameter, "setMinValue", "(F)V", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_PARAMETER_GET_MAX, parameter, "getMaxValue", "()F", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_PARAMETER_SET_MAX, parameter, "setMaxValue", "(F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GET_DEFAULT, parameter, "getDefaultValue", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_SET_DEFAULT, parameter, "setDefaultValue", "(F)V", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_PARAMETER_IS_REPEAT, parameter, "isRepeat", "()Z", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_SET_REPEAT, parameter, "setRepeat", "(Z)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GET_DECIMAL_PLACES,
                            parameter,
                            "getDecimalPlaces",
                            "()I",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_SET_DECIMAL_PLACES,
                            parameter,
                            "setDecimalPlaces",
                            "(I)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GET_DESCRIPTION,
                            parameter,
                            "getDescription",
                            "()Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_SET_DESCRIPTION,
                            parameter,
                            "setDescription",
                            "(Ljava/lang/String;)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GROUP_GET_NAME,
                            group,
                            "getName",
                            "()Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GROUP_SET_NAME,
                            group,
                            "setName",
                            "(Ljava/lang/String;)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION,
                            group,
                            "getDescription",
                            "()Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GROUP_SET_DESCRIPTION,
                            group,
                            "setDescription",
                            "(Ljava/lang/String;)V",
                            PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS, controllable),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_CONTROLLABLE_GET_MORPH_TARGET_SET,
                            controllable,
                            "getKeyformMorphTargetSet",
                            "()L" + morphSet + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MORPH_TARGET_SET_GET_CONSTRAINT_SET,
                            morphSet,
                            "getBlendWeightConstraintSet",
                            "()L" + constraintSet + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MORPH_CONSTRAINT_CLEAR, constraintSet, "clear", "()V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MORPH_CONSTRAINT_TRY_ADD,
                            constraintSet,
                            "tryAdd",
                            "(L" + guid + ";L" + guid + ";FF)Z",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MORPH_CONSTRAINT_FIND,
                            constraintSet,
                            "getConstraintsByMorphTargetAndConstraint",
                            "(L" + guid + ";L" + guid + ";)Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MORPH_CONSTRAINT_REMOVE,
                            constraintSet,
                            "remove",
                            "(Ljava/lang/Iterable;)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_REMOVE_ENTRY,
                            constraintSet,
                            "remove",
                            "(L" + internal(FakeConstraint.class) + ";)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_GET_PARAMETER_VALUE,
                            internal(FakeConstraint.class),
                            "getConstraintParameterValue",
                            "()F",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_GET_BLEND_WEIGHT,
                            internal(FakeConstraint.class),
                            "getBlendWeight",
                            "()F",
                            PUBLIC),
                    StaticSelector.field(
                            Aliases.EXTENDED_CONVERT_ID_MODEL_INSTANCE,
                            converter,
                            "a",
                            "L" + converter + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_CONVERT_ID_MODEL, converter, "a", "(L" + view + ";)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODELING_STATISTICS_SET_AUTO_UPDATE, statistics, "a", "(Z)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_TEXTURE_MANAGER,
                            source,
                            "getTextureManager",
                            "()L" + textureManager + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TEXTURE_MANAGER_GET_TEXTURE_ATLASES,
                            textureManager,
                            "getTextureAtlases",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_TEXTURE_ATLAS_CLASS, textureAtlas),
                    StaticSelector.method(
                            Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME,
                            textureAtlas,
                            "getName",
                            "()Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME,
                            textureAtlas,
                            "setName",
                            "(Ljava/lang/String;)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH, textureAtlas, "getWidth", "()I", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH, textureAtlas, "setWidth", "(I)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT, textureAtlas, "getHeight", "()I", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT, textureAtlas, "setHeight", "(I)V", PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.ATLAS_GET_LOCK,
                            textureAtlas,
                            "getLockCachedAtlasImage",
                            "()Z",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.ATLAS_SET_LOCK,
                            textureAtlas,
                            "setLockCachedAtlasImage",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.ATLAS_SET_DIRTY,
                            textureAtlas,
                            "setDirty_cachedAtlasImage",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.ATLAS_UPDATE_TEXTURE,
                            textureAtlas,
                            "updateTexture",
                            "(ZZLjava/lang/Object;)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.ATLAS_SETUP_CACHE,
                            textureAtlas,
                            "setupCacheImage$cubism",
                            "(ZLjava/lang/Object;)V",
                            PUBLIC),
                    StaticSelector.field(
                            VerifiedWave2ModelingCommandExecutor.EDITOR_TEX_COMPANION,
                            editorTexture,
                            "a",
                            "L" + editorTextureCompanion + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.EDITOR_TEX_CREATE_ATLAS,
                            editorTextureCompanion,
                            "createAtlas",
                            "(L" + source + ";Ljava/lang/String;IIL" + autoInsertType + ";)L" + textureAtlas + ";",
                            PUBLIC),
                    StaticSelector.field(
                            VerifiedWave2ModelingCommandExecutor.EDITOR_TEX_INSERT_VISIBLE,
                            autoInsertType,
                            "VISIBLE",
                            "L" + autoInsertType + ";",
                            PUBLIC | STATIC),
                    StaticSelector.field(
                            VerifiedWave2ModelingCommandExecutor.EDITOR_TEX_INSERT_ALL,
                            autoInsertType,
                            "ALL",
                            "L" + autoInsertType + ";",
                            PUBLIC | STATIC),
                    StaticSelector.field(
                            VerifiedWave2ModelingCommandExecutor.EDITOR_TEX_INSERT_NONE,
                            autoInsertType,
                            "NONE",
                            "L" + autoInsertType + ";",
                            PUBLIC | STATIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.EDITOR_TEX_LAYOUT_CTOR, layoutSetting, "()V", PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.EDITOR_TEX_AUTO_LAYOUT,
                            layoutSetting,
                            "getAutoLayout",
                            "()L" + autoLayoutSetting + ";",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_SET_MARGIN,
                            autoLayoutSetting,
                            "setMargin",
                            "(I)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_SET_ALLOW_ROTATION,
                            autoLayoutSetting,
                            "setAllowRotation",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_SET_USE_MODEL_IMAGE_BOUNDS,
                            autoLayoutSetting,
                            "setUseModelImageBounds",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_SET_SCALE,
                            autoLayoutSetting,
                            "setScale",
                            "(D)V",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_UNDO_MANAGER_CTOR,
                            atlasUndoManager,
                            "()V",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_PAGE_STATE_CTOR,
                            atlasPageState,
                            "(L" + textureAtlas + ";ILjava/lang/String;IIL" + atlasUndoManager + ";)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_PAGE_STATE_GET_CONTAINER,
                            atlasPageState,
                            "getContainer",
                            "()L" + atlasContainerLayer + ";",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_TARGET_CTOR,
                            atlasLayoutTarget,
                            "(L" + atlasPageState + ";)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_TARGET_GET_ITEMS,
                            atlasLayoutTarget,
                            "getItems",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_ITEM_CTOR,
                            atlasLayoutItem,
                            "(L" + editLayerModelImage + ";)V",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_ENGINE_CTOR,
                            atlasLayoutEngine,
                            "(L" + autoLayoutSetting + ";L" + atlasLayoutTarget + ";Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_ENGINE_EXECUTE,
                            atlasLayoutEngine,
                            "execute",
                            "(L" + atlasLayoutCancelFlag + ";)Z",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.AUTO_LAYOUT_CANCEL_FLAG_CTOR,
                            atlasLayoutCancelFlag,
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.ATLAS_GET_MODEL_IMAGES,
                            textureAtlas,
                            "getModelImages",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.MODEL_IMAGE_ENTRY_GET_MODEL_IMAGE,
                            modelImageEntry,
                            "getModelImage",
                            "()Ljava/lang/Object;",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.MODEL_IMAGE_ENTRY_SETUP_TRANSFORM,
                            modelImageEntry,
                            "setupWithModelImageLocalToAtlasTransform",
                            "(L" + fakeCAffine + ";)V",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.EDIT_LAYER_MODEL_IMAGE_CTOR,
                            editLayerModelImage,
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.EDIT_LAYER_MODEL_IMAGE_SET_ATLAS,
                            editLayerModelImage,
                            "setAtlas",
                            "(L" + textureAtlas + ";)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.EDIT_LAYER_MODEL_IMAGE_SET_ENTRY,
                            editLayerModelImage,
                            "setModelImageEntry",
                            "(L" + modelImageEntry + ";)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.EDIT_LAYER_MODEL_IMAGE_SET_MODEL_IMAGE,
                            editLayerModelImage,
                            "setModelImage",
                            "(Ljava/lang/Object;)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.CONTAINER_LAYER_ADD_CHILD,
                            atlasContainerLayer,
                            "addChild",
                            "(L" + editLayerModelImage + ";)L" + atlasLayerRef + ";",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.LAYER_REF_GET_TRANSFORM,
                            atlasLayerRef,
                            "getTransformToParent",
                            "()Ljava/awt/geom/AffineTransform;",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.CAFFINE_CTOR_AWT,
                            fakeCAffine,
                            "(Ljava/awt/geom/AffineTransform;)V",
                            PUBLIC),
                    StaticSelector.constructor(
                            VerifiedWave2ModelingCommandExecutor.ATLAS_UNDO_CREATE,
                            atlasUpdateUndo,
                            "(Ljava/lang/String;L" + source + ";Ljava/util/List;Ljava/util/List;)V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.SIMPLE_UNDO_FORCE_REDO,
                            undoable,
                            "forceRedo",
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.UNDOABLE_ADD_LISTENER,
                            undoable,
                            "addUndoRedoListener",
                            "(L" + undoListener + ";)Z",
                            PUBLIC),
                    StaticSelector.classSelector(
                            VerifiedWave2ModelingCommandExecutor.UNDO_LISTENER_CLASS, undoListener),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.TEX_MGR_TO_ATLAS,
                            textureManager,
                            "changeModelTextureInput_toAtlas",
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.TEX_MGR_TO_MODEL_IMAGE,
                            textureManager,
                            "changeModelTextureInput_toModelImage",
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.TEX_MGR_REINIT_INPUT,
                            textureManager,
                            "reinitModelTextureInput",
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.TEX_MGR_REMOVE_ALL,
                            textureManager,
                            "removeAllTextureAtlas",
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedWave2ModelingCommandExecutor.COMPLETE_PACK_REPAINT,
                            completePack,
                            "repaintCanvas",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-command.extended.model-handler.validate-id",
                            modelHandler,
                            "validateId",
                            "(Ljava/lang/String;ZL" + idMap + ";)L" + internal(FakeIdCheckResult.class) + ";",
                            PUBLIC),
                    StaticSelector.method(
                            "cubism.editor-command.extended.model-handler.get-id-map",
                            modelHandler,
                            "getIdMap",
                            "()L" + idMap + ";",
                            PUBLIC),
                    StaticSelector.field(
                            "cubism.editor-command.extended.model-handler.id-check-ok",
                            internal(FakeIdCheckResult.class),
                            "OK",
                            "L" + internal(FakeIdCheckResult.class) + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            "cubism.editor-command.extended.model-source.update-param-instance",
                            source,
                            "updateParamInstance",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.field(
                            "cubism.editor-command.extended.morph-target-utils.instance",
                            internal(FakeMorphTargetUtils.class),
                            "INSTANCE",
                            "L" + internal(FakeMorphTargetUtils.class) + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            "cubism.editor-command.extended.morph-target-utils.is-supported",
                            internal(FakeMorphTargetUtils.class),
                            "isSupported",
                            "(L" + controllable + ";)Z",
                            PUBLIC),
                    StaticSelector.field(
                            "cubism.editor-command.extended.morph-target-parameter-utils.instance",
                            internal(FakeMorphTargetParameterUtils.class),
                            "INSTANCE",
                            "L" + internal(FakeMorphTargetParameterUtils.class) + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            "cubism.editor-command.extended.morph-target-parameter-utils.has-morph-target",
                            internal(FakeMorphTargetParameterUtils.class),
                            "hasMorphTarget",
                            "(L" + controllable + ";L" + internal(FakeParameterGuid.class) + ";)Z",
                            PUBLIC),
                    StaticSelector.staticMethod(
                            "cubism.editor-command.extended.morph-constraint-set.create-undo-default",
                            constraintSet,
                            "createUndoDefault",
                            "(L" + constraintSet + ";Ljava/lang/String;ILjava/lang/Object;)L"
                                    + internal(FakeSimpleUndo.class) + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_CONTROLLABLE_GET_ID, controllable, "getId", "()L" + id + ";", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MAIN_FRAME_VIEW_CTRL,
                            app,
                            "mainFrameViewCtrl",
                            "()L" + mainFrameViewCtrl + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_VALIDATE_DEFORMER_DIALOG,
                            mainFrameViewCtrl,
                            "validateDeformerDialog",
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_VALIDATE_PARAMETER_MAPPING_DIALOG,
                            mainFrameViewCtrl,
                            "validateParameterMappingDialog",
                            "()V",
                            PUBLIC),
                    StaticSelector.field(
                            Aliases.EXTENDED_ID_CONVERTER_ENGINE_INSTANCE,
                            idConverterEngine,
                            "INSTANCE",
                            "L" + idConverterEngine + ";",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_21,
                            idConverterEngine,
                            "convertTo21",
                            "(Ljava/lang/String;Z)Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_30,
                            idConverterEngine,
                            "convertTo30",
                            "(Ljava/lang/String;Z)Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_HANDLER,
                            source,
                            "getHandler",
                            "()L" + modelHandler + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES,
                            source,
                            "updateModelInstances",
                            "()V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_HANDLER_CREATE_UNIQUE_ID,
                            modelHandler,
                            "createUniqueId",
                            "(L" + id + ";L" + idMap + ";)L" + id + ";",
                            PUBLIC),
                    StaticSelector.constructor(Aliases.EXTENDED_ID_MAP_CTOR, idMap, "()V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ID_MAP_REGISTER, idMap, "register", "(L" + id + ";)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARTS,
                            source,
                            "getAllParts",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_DEFORMERS,
                            source,
                            "getAllDeformers",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_ART_MESHES,
                            source,
                            "getAllArtMeshes",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_ART_PATHS,
                            source,
                            "getAllArtPaths",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_SET_ID, parameter, "setId", "(L" + parameterId + ";)V", PUBLIC),
                    StaticSelector.constructor(
                            Aliases.EXTENDED_PARAMETER_ID_CTOR, parameterId, "(Ljava/lang/String;)V", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_PART_GET_ID, part, "getId", "()L" + partId + ";", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_PART_SET_ID, part, "setId", "(L" + partId + ";)V", PUBLIC),
                    StaticSelector.constructor(Aliases.EXTENDED_PART_ID_CTOR, partId, "(Ljava/lang/String;)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DEFORMER_GET_ID, deformer, "getId", "()L" + deformerId + ";", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DEFORMER_SET_ID, deformer, "setId", "(L" + deformerId + ";)V", PUBLIC),
                    StaticSelector.constructor(
                            Aliases.EXTENDED_DEFORMER_ID_CTOR, deformerId, "(Ljava/lang/String;)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DRAWABLE_GET_ID, drawable, "getId", "()L" + drawableId + ";", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DRAWABLE_SET_ID, drawable, "setId", "(L" + drawableId + ";)V", PUBLIC),
                    StaticSelector.constructor(
                            Aliases.EXTENDED_DRAWABLE_ID_CTOR, drawableId, "(Ljava/lang/String;)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PARAMETER_GROUP_SET_ID, group, "setId", "(L" + groupId + ";)V", PUBLIC),
                    StaticSelector.constructor(
                            Aliases.EXTENDED_PARAMETER_GROUP_ID_CTOR, groupId, "(Ljava/lang/String;)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_VIEW_CONTEXT_GET_COMPLETE_PACK,
                            view,
                            "getCompletePack",
                            "()L" + completePack + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_COMPLETE_PACK_GET_UPDATE_MANAGER,
                            completePack,
                            "getUpdateManager",
                            "()L" + updateManager + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PART, updateManager, "updatePart", "(Z)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_DEFORMER,
                            updateManager,
                            "updateDeformer",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PARAMETER,
                            updateManager,
                            "updateParameter",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_SOURCE_GET_VIEWER_SETTING,
                            source,
                            "getViewerSetting",
                            "()L" + viewerSetting + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_VIEWER_SETTING_REORGANIZE,
                            viewerSetting,
                            "reorganizeTrackCursorSettings",
                            "(Ljava/util/List;)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_VIEWER_SETTING_GET_TRACK_CURSOR_SETTINGS,
                            viewerSetting,
                            "getTrackCursorSettingList",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_GUID,
                            trackCursorSetting,
                            "getGuid",
                            "()L" + guid + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_VALUE,
                            trackCursorSetting,
                            "getValue",
                            "()Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_WEIGHT,
                            trackCursorSetting,
                            "getWeight",
                            "()F",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_APP_CTRL_SHOW_VIEWER, app, "command_showViewer", "()V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_CONTROLLABLE_GET_GUID,
                            controllable,
                            "getGuid",
                            "()L" + guid + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_MODEL_GET_OBJECT,
                            model,
                            "getObject",
                            "(L" + guid + ";)L" + controllableInstance + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_CURRENT_KEYFORM,
                            controllableInstance,
                            "getCurrentKeyform",
                            "()L" + form + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_CALCULATED_FORM,
                            controllableInstance,
                            "getCalculatedForm",
                            "()L" + form + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_INTERPOLATED_FORM,
                            controllableInstance,
                            "getInterpolatedForm",
                            "()L" + form + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_FORM_INTERPOLATE, form, "interpolate", "(L" + form + ";F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_FORM_GET_ALL_POINT_REF,
                            form,
                            "getAllPointRef",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_POINT_REF_GET_POS, pointRef, "getPos", "()L" + vector2 + ";", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_POINT_REF_MOVE_TO_ON_LOCAL,
                            pointRef,
                            "moveToOnLocal",
                            "(L" + vector2 + ";F)V",
                            PUBLIC),
                    StaticSelector.constructor(Aliases.EXTENDED_VECTOR2_CTOR, vector2, "(FF)V", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_VECTOR2_GET_X, vector2, "getX", "()F", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_VECTOR2_GET_Y, vector2, "getY", "()F", PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_CLASS, rotForm),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ORIGIN_X, rotForm, "getOriginX", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ORIGIN_X,
                            rotForm,
                            "setOriginX",
                            "(F)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ORIGIN_Y, rotForm, "getOriginY", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ORIGIN_Y,
                            rotForm,
                            "setOriginY",
                            "(F)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ANGLE, rotForm, "getAngle", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ANGLE, rotForm, "setAngle", "(F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_SCALE, rotForm, "getScale", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_SCALE, rotForm, "setScale", "(F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_IS_REFLECT_X, rotForm, "isReflectX", "()Z", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_REFLECT_X,
                            rotForm,
                            "setReflectX",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_IS_REFLECT_Y, rotForm, "isReflectY", "()Z", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_REFLECT_Y,
                            rotForm,
                            "setReflectY",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_DRAWABLE_FORM_CLASS, drawableForm),
                    StaticSelector.method(
                            Aliases.EXTENDED_DRAWABLE_FORM_GET_DRAW_ORDER, drawableForm, "getDrawOrder", "()I", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DRAWABLE_FORM_SET_DRAW_ORDER,
                            drawableForm,
                            "setDrawOrder",
                            "(I)V",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DRAWABLE_FORM_GET_OPACITY, drawableForm, "getOpacity", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DRAWABLE_FORM_SET_OPACITY, drawableForm, "setOpacity", "(F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DRAWABLE_FORM_GET_MULTIPLY_COLOR,
                            drawableForm,
                            "getMultiplyColor",
                            "()L" + floatColor + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DRAWABLE_FORM_GET_SCREEN_COLOR,
                            drawableForm,
                            "getScreenColor",
                            "()L" + floatColor + ";",
                            PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_DEFORMER_FORM_CLASS, deformerForm),
                    StaticSelector.method(
                            Aliases.EXTENDED_DEFORMER_FORM_GET_OPACITY, deformerForm, "getOpacity", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DEFORMER_FORM_SET_OPACITY, deformerForm, "setOpacity", "(F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DEFORMER_FORM_GET_MULTIPLY_COLOR,
                            deformerForm,
                            "getMultiplyColor",
                            "()L" + floatColor + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_DEFORMER_FORM_GET_SCREEN_COLOR,
                            deformerForm,
                            "getScreenColor",
                            "()L" + floatColor + ";",
                            PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_GLUE_FORM_CLASS, glueForm),
                    StaticSelector.method(
                            Aliases.EXTENDED_GLUE_FORM_GET_INTENSITY, glueForm, "getIntensity", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_GLUE_FORM_SET_INTENSITY, glueForm, "setIntensity", "(F)V", PUBLIC),
                    StaticSelector.classSelector(FormPropertySnapshot.EXTENDED_PART_FORM_CLASS, partForm),
                    StaticSelector.method(
                            FormPropertySnapshot.EXTENDED_PART_FORM_GET_DRAW_ORDER,
                            partForm,
                            "getDrawOrder",
                            "()I",
                            PUBLIC),
                    StaticSelector.method(
                            FormPropertySnapshot.EXTENDED_PART_FORM_SET_DRAW_ORDER,
                            partForm,
                            "setDrawOrder",
                            "(I)V",
                            PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_FLOAT_COLOR_GET_R, floatColor, "getR", "()F", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_FLOAT_COLOR_GET_G, floatColor, "getG", "()F", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_FLOAT_COLOR_GET_B, floatColor, "getB", "()F", PUBLIC),
                    StaticSelector.method(Aliases.EXTENDED_FLOAT_COLOR_GET_A, floatColor, "getA", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_FLOAT_COLOR_SET_RGBA, floatColor, "setRgba", "(FFFF)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_COMPLETE_PACK_GET_CLIPBOARD,
                            completePack,
                            "getClipboard",
                            "()Ljava/awt/datatransfer/Clipboard;",
                            PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_CLIPBOARD_TRANSFERABLE_CLASS, clipTransferable),
                    StaticSelector.staticMethod(
                            Aliases.EXTENDED_CLIPBOARD_TRANSFERABLE_GET_FLAVOR,
                            clipTransferable,
                            "getFlavor",
                            "()Ljava/awt/datatransfer/DataFlavor;",
                            PUBLIC | STATIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_CLIPBOARD_TRANSFERABLE_GET_DATA,
                            clipTransferable,
                            "getData",
                            "()Ljava/lang/Object;",
                            PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_CLIPBOARD_BLEND_SHAPE_CLASS, clipBlendShape),
                    StaticSelector.method(
                            Aliases.EXTENDED_CLIPBOARD_BLEND_SHAPE_GET_COPY_DATA_LIST,
                            clipBlendShape,
                            "getDataList",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.classSelector(Aliases.EXTENDED_SHAPE_COPY_DATA_CLASS, shapeCopyData),
                    StaticSelector.method(
                            Aliases.EXTENDED_SHAPE_COPY_DATA_GET_GUID,
                            shapeCopyData,
                            "getTargetGuid",
                            "()L" + guid + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_SHAPE_COPY_DATA_IS_COMPATIBLE,
                            shapeCopyData,
                            "isCompatible",
                            "(L" + controllableInstance + ";)Z",
                            PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.EXTENDED_COPYABLE_COPY_DEFAULT,
                            copyableDefaultImpls,
                            "copyDefault",
                            "(L" + form + ";Ljava/lang/Object;ILjava/lang/Object;)Ljava/lang/Object;",
                            PUBLIC | STATIC),
                    StaticSelector.field(
                            Aliases.EXTENDED_COPY_PASTE_UTIL_INSTANCE,
                            copyPasteUtil,
                            "INSTANCE",
                            "L" + copyPasteUtil + ";",
                            PUBLIC | STATIC)));
            if (version.compareTo("5.2.00") < 0) {
                selectors.addAll(List.of(
                        StaticSelector.method(
                                Aliases.EXTENDED_COPY_PASTE_V50_BLEND_SHAPE_ENTRY,
                                copyPasteUtil,
                                "blendShapeEntryV50",
                                "()V",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_SHAPE_COPY_DATA_V50_SET_DST_CACHE,
                                shapeCopyData,
                                "setDstShapeCache",
                                "(L" + form + ";)V",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_SHAPE_COPY_DATA_V50_SET_DST_BACKUP,
                                shapeCopyData,
                                "setDstShapeBackup",
                                "(L" + form + ";)V",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_COPY_PASTE_V50_BLEND_PASTE,
                                copyPasteUtil,
                                "applyBlendShapeV50",
                                "(Ljava/util/List;FLjava/util/List;Ljava/util/List;)V",
                                PUBLIC)));
            } else {
                selectors.addAll(List.of(
                        StaticSelector.method(
                                Aliases.EXTENDED_COPY_PASTE_V52_BLEND_SHAPE_ENTRY,
                                copyPasteUtil,
                                "blendShapeEntryV52",
                                "()V",
                                PUBLIC),
                        StaticSelector.constructor(
                                Aliases.EXTENDED_COPY_PASTE_V52_CACHE_ENTRY_CTOR,
                                copyPasteCacheEntry,
                                "(L" + guid + ";L" + form + ";L" + form + ";L" + form + ";)V",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_COPY_PASTE_V52_APPLY_MAP,
                                copyPasteUtil,
                                "applyBlendShapeV52",
                                "(Ljava/util/Map;FLjava/util/List;Z)V",
                                PUBLIC)));
            }
            if (version.compareTo("5.3.00") >= 0) {
                selectors.addAll(List.of(
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_PART_FORM_GET_OPACITY,
                                partForm,
                                "getOpacity",
                                "()F",
                                PUBLIC),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_PART_FORM_SET_OPACITY,
                                partForm,
                                "setOpacity",
                                "(F)V",
                                PUBLIC),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_PART_FORM_GET_MULTIPLY_COLOR,
                                partForm,
                                "getMultiplyColor",
                                "()L" + floatColor + ";",
                                PUBLIC),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_PART_FORM_GET_SCREEN_COLOR,
                                partForm,
                                "getScreenColor",
                                "()L" + floatColor + ";",
                                PUBLIC),
                        StaticSelector.classSelector(FormPropertySnapshot.EXTENDED_ALIAS_FORM_CLASS, aliasForm),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_ALIAS_FORM_GET_DRAW_ORDER,
                                aliasForm,
                                "getDrawOrder",
                                "()I",
                                PUBLIC),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_ALIAS_FORM_SET_DRAW_ORDER,
                                aliasForm,
                                "setDrawOrder",
                                "(I)V",
                                PUBLIC),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_ALIAS_FORM_GET_OPACITY,
                                aliasForm,
                                "getOpacity",
                                "()F",
                                PUBLIC),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_ALIAS_FORM_SET_OPACITY,
                                aliasForm,
                                "setOpacity",
                                "(F)V",
                                PUBLIC),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_ALIAS_FORM_GET_MULTIPLY_COLOR,
                                aliasForm,
                                "getMultiplyColor",
                                "()L" + floatColor + ";",
                                PUBLIC),
                        StaticSelector.method(
                                FormPropertySnapshot.EXTENDED_ALIAS_FORM_GET_SCREEN_COLOR,
                                aliasForm,
                                "getScreenColor",
                                "()L" + floatColor + ";",
                                PUBLIC)));
            }
            if (version.compareTo("5.1.00") >= 0) {
                selectors.addAll(List.of(
                        StaticSelector.classSelector(Aliases.EXTENDED_AUTO_YURE_CONFIG, autoYureConfig),
                        StaticSelector.classSelector(Aliases.EXTENDED_WARP_DEFORMER_CLASS, warpDeformer),
                        StaticSelector.constructor(
                                Aliases.EXTENDED_YURE_DEFORM_CONFIG_CTOR, yureDeformConfig, "()V", PUBLIC),
                        StaticSelector.staticMethod(
                                Aliases.EXTENDED_YURE_ROOT_DIRECTION_VALUE_OF,
                                yureRootDirection,
                                "valueOf",
                                "(Ljava/lang/String;)L" + yureRootDirection + ";",
                                PUBLIC | STATIC),
                        StaticSelector.constructor(
                                Aliases.EXTENDED_AUTO_YURE_CONFIG_CTOR,
                                autoYureConfig,
                                "(L" + yureDeformConfig + ";L" + yureDeformConfig + ";ZL" + yureRootDirection + ";Z)V",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_AUTO_YURE_CONFIG_IS_SYNC_LEFT_RIGHT,
                                autoYureConfig,
                                "c",
                                "()Z",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_AUTO_YURE_CONFIG_GET_ROOT_DIRECTION,
                                autoYureConfig,
                                "d",
                                "()L" + yureRootDirection + ";",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_AUTO_YURE_CONFIG_IS_FLIP, autoYureConfig, "e", "()Z", PUBLIC),
                        StaticSelector.classSelector(Aliases.EXTENDED_AUTO_YURE_EXTENSION_CLASS, autoYureExtension),
                        StaticSelector.constructor(
                                Aliases.EXTENDED_AUTO_YURE_EXTENSION_CTOR,
                                autoYureExtension,
                                "(L" + warpDeformer + ";)V",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_AUTO_YURE_EXTENSION_ADD_CONFIG,
                                autoYureExtension,
                                "addConfig",
                                "(L" + guid + ";L" + autoYureConfig + ";)V",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_AUTO_YURE_EXTENSION_GET_CONFIG,
                                autoYureExtension,
                                "getConfig",
                                "(L" + guid + ";)L" + autoYureConfig + ";",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_CONTROLLABLE_GET_EXTENSIONS,
                                controllable,
                                "getExtensions",
                                "()Ljava/util/List;",
                                PUBLIC),
                        StaticSelector.method(
                                Aliases.EXTENDED_CONTROLLABLE_ADD_EXTENSION,
                                controllable,
                                "addExtension",
                                "(Ljava/lang/Object;I)V",
                                PUBLIC)));
            }
            if (!excludedAliases.isEmpty()) {
                selectors.removeIf(selector -> excludedAliases.contains(selector.alias()));
            }
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandExtendedVerificationManifest.CAPABILITY_ID),
                    selectors,
                    loader());
        }

        private static ClassLoader loader() {
            return FakeHost.class.getClassLoader();
        }

        private static String internal(final Class<?> type) {
            return type.getName().replace('.', '/');
        }
    }

    /** Fake application controller exposing the shared app instance. */
    static final class FakeApp {
        static final FakeApp HOST = new FakeApp();

        public static FakeApp instance() {
            return HOST;
        }

        public FakeViewContext currentViewContext() {
            return FakeHost.current.formAnimationViewActive
                    ? new FakeFormAnimationViewContext()
                    : new FakeViewContext();
        }

        public FakeMainFrameViewCtrl mainFrameViewCtrl() {
            return new FakeMainFrameViewCtrl();
        }

        public FakeDocument currentDocument() {
            return FakeHost.current.document;
        }

        public FakeMainFrame mainFrame() {
            return new FakeMainFrame();
        }

        public void command_showViewer() {
            FakeHost.current.showViewerLaunches++;
        }

        public FakeUpdateManager updateManager() {
            return new FakeUpdateManager();
        }

        public FakeCompletePack completePack() {
            return new FakeCompletePack();
        }
    }

    /** Static host helper mirroring {@code CUpdateManager.updateInspector$default}. */
    static final class FakeUpdateManagerStatics {
        public static void updateInspector(
                final FakeUpdateManager manager, final int flags, final int mask, final Object marker) {
            FakeHost.current.inspectorRefreshes++;
        }
    }

    /** Fake main frame view controller. */
    static final class FakeMainFrameViewCtrl {
        public void validateDeformerDialog() {}

        public void validateParameterMappingDialog() {}
    }

    /** Fake modeling view context. */
    static class FakeViewContext {
        public FakeDocument modelingDoc() {
            return new FakeDocument();
        }

        public Object model() {
            return new FakeModel();
        }

        public FakeCompletePack getCompletePack() {
            return new FakeCompletePack();
        }
    }

    /** Fake complete pack exposing the editor update manager and clipboard. */
    static final class FakeCompletePack {
        public FakeUpdateManager getUpdateManager() {
            return new FakeUpdateManager();
        }

        public Clipboard getClipboard() {
            return FakeHost.current.clipboard;
        }

        public void updateParameter(final boolean structureChanged) {
            FakeHost.current.parameterPaletteRefreshes++;
        }

        public void repaintCanvas(final boolean immediate) {
            FakeHost.current.canvasRepaints++;
            FakeHost.current.atlasEvents.add("repaintCanvas:" + immediate);
        }
    }

    /** Fake CEUpdateManager recording panel refresh calls. */
    static final class FakeUpdateManager {
        public void updatePart(final boolean immediate) {
            FakeHost.current.updatePartCalls++;
            FakeHost.current.idConvertEvents.add("updatePart");
        }

        public void updateDeformer(final boolean immediate) {
            if (FakeHost.current.failOnceOnUpdateDeformer) {
                FakeHost.current.failOnceOnUpdateDeformer = false;
                throw new IllegalStateException("simulated updateDeformer failure");
            }
            FakeHost.current.updateDeformerCalls++;
            FakeHost.current.idConvertEvents.add("updateDeformer");
        }

        public void updateParameter(final boolean immediate) {
            FakeHost.current.updateParameterCalls++;
            FakeHost.current.idConvertEvents.add("updateParameter");
        }
    }

    /** Fake FormAnimationView view context rejected by BLEND_SHAPE. */
    static final class FakeFormAnimationViewContext extends FakeViewContext {}

    /** Fake runtime CModel exposing getObject(guid) and parameterSet(). */
    static final class FakeModel {
        public FakeControllableInstance getObject(final FakeParameterGuid guid) {
            return FakeHost.current.blendInstance(guid);
        }

        public FakeParameterSet parameterSet() {
            return FakeHost.current.parameterSet;
        }
    }

    /** Fake CParameterSet holding runtime parameter instances rebuilt on definition updates. */
    static final class FakeParameterSet {
        private final List<FakeParameter> sources;
        private List<FakeParameterInstance> instances;

        FakeParameterSet(final List<FakeParameter> sources) {
            this.sources = sources;
            rebuild(false);
        }

        public List<FakeParameterInstance> parameters() {
            return instances;
        }

        void rebuild(final boolean keepValue) {
            final List<FakeParameterInstance> next = new ArrayList<>(sources.size());
            for (int i = 0; i < sources.size(); i++) {
                final FakeParameter src = sources.get(i);
                final float value = keepValue && instances != null && i < instances.size()
                        ? instances.get(i).value()
                        : src.getDefaultValue();
                next.add(new FakeParameterInstance(src, value));
            }
            instances = List.copyOf(next);
        }
    }

    /** Fake runtime CParameter instance backed by a FakeParameter source. */
    static final class FakeParameterInstance {
        private final FakeParameter source;
        private final float value;

        FakeParameterInstance(final FakeParameter source, final float value) {
            this.source = source;
            this.value = value;
        }

        public FakeId id() {
            return source.getId();
        }

        public float value() {
            return value;
        }

        public FakeParameter source() {
            return source;
        }
    }

    /** Fake host callback interface mirroring Kotlin Function0. */
    public interface FakeHostFunction0 {
        Object invoke();
    }

    /** Fake parameter refresh callback mirroring native parameter-palette refresh closure. */
    public static final class FakeRefreshCallback implements FakeHostFunction0 {
        private final FakeParameterOperation operation;

        FakeRefreshCallback(final FakeParameterOperation operation) {
            this.operation = operation;
        }

        @Override
        public Object invoke() {
            operation.refresh(true);
            return null;
        }
    }

    /** Fake main frame exposing the parameter palette. */
    static final class FakeMainFrame {
        public FakeParameterPalette parameterPalette() {
            return new FakeParameterPalette();
        }
    }

    /** Fake parameter palette exposing its view. */
    static final class FakeParameterPalette {
        public FakeParameterPaletteView view() {
            return new FakeParameterPaletteView();
        }
    }

    /** Fake parameter palette view exposing its operation controller. */
    static final class FakeParameterPaletteView {
        public FakeParameterOperation operation() {
            return new FakeParameterOperation();
        }
    }

    /** Fake parameter operation controller exposing property editor, validator, and refresh. */
    static final class FakeParameterOperation {
        public static FakeParameterPropertyEditor propertyEditor(final FakeParameterOperation operation) {
            return new FakeParameterPropertyEditor();
        }

        public static FakeParameterValidator validator(final FakeParameterOperation operation) {
            return new FakeParameterValidator();
        }

        public void refresh(final boolean immediate) {
            FakeHost.current.parameterPaletteRefreshes++;
        }
    }

    /** Fake native parameter property editor updating definition inside a single GroupUndo. */
    static final class FakeParameterPropertyEditor {
        public boolean updateDefinition(
                final FakeParameter source,
                final String name,
                final float minimum,
                final float maximum,
                final float defaultValue,
                final String id,
                final boolean repeat,
                final boolean updateType,
                final boolean morphTarget,
                final FakeHostFunction0 refresh) {
            FakeHost.current.parameterPropertyEditorUpdateCalls++;
            final FakeGroupUndo group = FakeHost.current.beginEdit("Parameter");
            group.add(new FakeSimpleUndo("Parameter", source, null), true);
            try {
                source.setName(name);
                source.setMinValue(minimum);
                source.setMaxValue(maximum);
                source.setDefaultValue(defaultValue);
                source.setId(new FakeParameterId(id));
                source.setRepeat(repeat);
                if (updateType) {
                    source.setMorphTarget(morphTarget);
                }
            } catch (final RuntimeException ex) {
                group.undo();
                FakeHost.current.undoHistory.remove(FakeHost.current.undoHistory.size() - 1);
                FakeHost.current.undoPosition = FakeHost.current.undoHistory.size();
                FakeHost.current.endEdit();
                throw ex;
            }
            group.listeners.add(() -> {
                FakeHost.current.parameterUndoRedoRebuilds++;
                FakeHost.current.parameterSet.rebuild(false);
                refresh.invoke();
            });
            FakeHost.current.endEdit();
            return true;
        }

        public void rebuildKeepValue() {
            FakeHost.current.parameterPropertyEditorRebuildCalls++;
            FakeHost.current.parameterSet.rebuild(true);
        }
    }

    /** Fake native parameter validator mirroring Cubism parameter-palette validators. */
    static final class FakeParameterValidator {
        public boolean validId(final String id) {
            return id != null && !id.isBlank();
        }

        public boolean supportsType(final boolean desiredMorphTarget) {
            return true;
        }

        public boolean rejectTypeChange(
                final FakeParameter source, final boolean desiredMorphTarget, final boolean creating) {
            return false;
        }

        public boolean allowRepeat(final FakeParameter source, final boolean desired) {
            if (FakeHost.current.validatorRejectRepeat) {
                return false;
            }
            return !(desired && source.isMorphTarget());
        }

        public boolean keysOutsideRange(final FakeParameterGuid guid, final float minimum, final float maximum) {
            return FakeHost.current.validatorKeysOutsideRange;
        }

        public boolean defaultChangeAffectsMorphTarget(final FakeParameter source, final float defaultValue) {
            return FakeHost.current.validatorDefaultChangeAffectsMorphTarget;
        }
    }

    /** Fake parameter helper singleton holder. */
    public static final class FakeParameterHelperOwner {
        public static final FakeParameterHelper INSTANCE = new FakeParameterHelper();
    }

    /** Fake parameter helper checking morph target eligibility. */
    public static final class FakeParameterHelper {
        public boolean morphTargetEligible(final FakeParameter source) {
            return true;
        }
    }

    /** Fake controllable model object for parameter binding inspection. */
    static final class FakeBindingControllable {
        public FakeBindingKeyformGrid keyformGrid() {
            return new FakeBindingKeyformGrid();
        }

        public FakeBindingMorphTargetSet morphTargetSet() {
            return new FakeBindingMorphTargetSet();
        }
    }

    /** Fake keyform grid for parameter binding inspection. */
    static final class FakeBindingKeyformGrid {
        public boolean contains(final FakeParameterGuid guid) {
            return false;
        }
    }

    /** Fake morph target set for parameter binding inspection. */
    static final class FakeBindingMorphTargetSet {
        public boolean contains(final FakeParameterGuid guid) {
            return false;
        }
    }

    /** Fake ACParameterControllable runtime instance exposing current and calculated forms. */
    static final class FakeControllableInstance {
        private final FakeForm currentKeyform;
        private final FakeForm calculatedForm;

        FakeControllableInstance(final FakeForm currentKeyform, final FakeForm calculatedForm) {
            this.currentKeyform = currentKeyform;
            this.calculatedForm = calculatedForm;
        }

        public FakeForm getCurrentKeyform() {
            return currentKeyform;
        }

        public FakeForm getCalculatedForm() {
            return calculatedForm;
        }

        public FakeForm getInterpolatedForm() {
            return calculatedForm;
        }
    }

    /** Fake GVector2 exposing getX() and getY(). */
    public static final class FakeVector2 {
        private final float x;
        private final float y;

        public FakeVector2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    /** Fake IPointRef exposing getPos() and moveToOnLocal(GVector2). */
    static final class FakePointRef {
        private final FakeForm owner;
        private final int index;

        FakePointRef(final FakeForm owner, final int index) {
            this.owner = owner;
            this.index = index;
        }

        public FakeVector2 getPos() {
            return new FakeVector2(owner.values[index], owner.yValues[index]);
        }

        public void moveToOnLocal(final FakeVector2 pos, final float weight) {
            owner.values[index] = pos.getX();
            owner.yValues[index] = pos.getY();
        }
    }

    /** Fake mutable float RGBA color mirroring Cubism {@code GFloatColor}. */
    static final class FakeFloatColor {
        private float r;
        private float g;
        private float b;
        private float a;

        FakeFloatColor(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        public float getR() {
            return r;
        }

        public float getG() {
            return g;
        }

        public float getB() {
            return b;
        }

        public float getA() {
            return a;
        }

        public void setRgba(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        FakeFloatColor copy() {
            return new FakeFloatColor(r, g, b, a);
        }

        void interpolateFrom(final FakeFloatColor base, final FakeFloatColor target, final float weight) {
            this.r = base.r + (target.r - base.r) * weight;
            this.g = base.g + (target.g - base.g) * weight;
            this.b = base.b + (target.b - base.b) * weight;
            this.a = base.a + (target.a - base.a) * weight;
        }
    }

    /** Fake ACForm exposing interpolate(ACForm, float) and getAllPointRef() with mutable keyform values. */
    static class FakeForm {
        final float[] values;
        final float[] yValues;

        FakeForm(final float[] initialValues) {
            this.values = initialValues.clone();
            this.yValues = new float[initialValues.length];
        }

        public List<FakePointRef> getAllPointRef() {
            final List<FakePointRef> refs = new ArrayList<>(values.length);
            for (int i = 0; i < values.length; i++) {
                refs.add(new FakePointRef(this, i));
            }
            return refs;
        }

        public void interpolate(final FakeForm other, final float weight) {
            final int callNumber = FakeHost.current.blendInterpolations + 1;
            if (FakeHost.current.failOnBlendInterpolate || FakeHost.current.failOnBlendInterpolateCall == callNumber) {
                throw new IllegalStateException("fake host refused blend interpolate");
            }
            interpolateFrom(this.deepCopy(), other, weight);
            FakeHost.current.blendInterpolations++;
            FakeHost.current.lastBlendWeight = weight;
        }

        void interpolateFrom(final FakeForm base, final FakeForm target, final float weight) {
            for (int i = 0; i < Math.min(values.length, Math.min(base.values.length, target.values.length)); i++) {
                values[i] = base.values[i] + (target.values[i] - base.values[i]) * weight;
                yValues[i] = base.yValues[i] + (target.yValues[i] - base.yValues[i]) * weight;
            }
        }

        float[] values() {
            return values.clone();
        }

        void restore(final float[] snapshot) {
            System.arraycopy(snapshot, 0, values, 0, Math.min(values.length, snapshot.length));
        }

        FakeForm deepCopy() {
            final FakeForm copy = new FakeForm(values);
            System.arraycopy(yValues, 0, copy.yValues, 0, yValues.length);
            return copy;
        }

        void restoreFrom(final FakeForm snapshot) {
            System.arraycopy(snapshot.values, 0, values, 0, Math.min(values.length, snapshot.values.length));
            System.arraycopy(snapshot.yValues, 0, yValues, 0, Math.min(yValues.length, snapshot.yValues.length));
        }
    }

    /** Fake ACDeformerForm exposing opacity, multiplyColor, and screenColor. */
    static class FakeDeformerForm extends FakeForm {
        private float opacity;
        private final FakeFloatColor multiplyColor;
        private final FakeFloatColor screenColor;

        FakeDeformerForm(
                final float[] initialValues,
                final float opacity,
                final FakeFloatColor multiplyColor,
                final FakeFloatColor screenColor) {
            super(initialValues);
            this.opacity = opacity;
            this.multiplyColor = multiplyColor.copy();
            this.screenColor = screenColor.copy();
        }

        public float getOpacity() {
            return opacity;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public FakeFloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FakeFloatColor getScreenColor() {
            return screenColor;
        }

        @Override
        void interpolateFrom(final FakeForm base, final FakeForm target, final float weight) {
            super.interpolateFrom(base, target, weight);
            if (base instanceof FakeDeformerForm b && target instanceof FakeDeformerForm t) {
                this.opacity = b.opacity + (t.opacity - b.opacity) * weight;
                this.multiplyColor.interpolateFrom(b.multiplyColor, t.multiplyColor, weight);
                this.screenColor.interpolateFrom(b.screenColor, t.screenColor, weight);
            }
        }

        @Override
        FakeDeformerForm deepCopy() {
            final FakeDeformerForm copy = new FakeDeformerForm(values, opacity, multiplyColor, screenColor);
            System.arraycopy(yValues, 0, copy.yValues, 0, yValues.length);
            return copy;
        }

        @Override
        void restoreFrom(final FakeForm snapshot) {
            super.restoreFrom(snapshot);
            if (snapshot instanceof FakeDeformerForm s) {
                this.opacity = s.opacity;
                this.multiplyColor.setRgba(
                        s.multiplyColor.getR(), s.multiplyColor.getG(), s.multiplyColor.getB(), s.multiplyColor.getA());
                this.screenColor.setRgba(
                        s.screenColor.getR(), s.screenColor.getG(), s.screenColor.getB(), s.screenColor.getA());
            }
        }
    }

    /** Fake CRotationDeformerForm extending ACDeformerForm with origin, angle, scale, and reflect flags. */
    static final class FakeRotationDeformerForm extends FakeDeformerForm {
        private float originX;
        private float originY;
        private float angle;
        private float scale;
        private boolean reflectX;
        private boolean reflectY;

        FakeRotationDeformerForm(
                final float[] initialValues,
                final float originX,
                final float originY,
                final float angle,
                final float scale,
                final boolean reflectX,
                final boolean reflectY,
                final float opacity,
                final FakeFloatColor multiplyColor,
                final FakeFloatColor screenColor) {
            super(initialValues, opacity, multiplyColor, screenColor);
            this.originX = originX;
            this.originY = originY;
            this.angle = angle;
            this.scale = scale;
            this.reflectX = reflectX;
            this.reflectY = reflectY;
        }

        public float getOriginX() {
            return originX;
        }

        public void setOriginX(final float originX) {
            this.originX = originX;
            if (values.length > 0) {
                values[0] = originX;
            }
        }

        public float getOriginY() {
            return originY;
        }

        public void setOriginY(final float originY) {
            this.originY = originY;
            if (yValues.length > 0) {
                yValues[0] = originY;
            }
        }

        public float getAngle() {
            return angle;
        }

        public void setAngle(final float angle) {
            this.angle = angle;
        }

        public float getScale() {
            return scale;
        }

        public void setScale(final float scale) {
            this.scale = scale;
        }

        public boolean isReflectX() {
            return reflectX;
        }

        public void setReflectX(final boolean reflectX) {
            this.reflectX = reflectX;
        }

        public boolean isReflectY() {
            return reflectY;
        }

        public void setReflectY(final boolean reflectY) {
            this.reflectY = reflectY;
        }

        @Override
        void interpolateFrom(final FakeForm base, final FakeForm target, final float weight) {
            super.interpolateFrom(base, target, weight);
            if (base instanceof FakeRotationDeformerForm b && target instanceof FakeRotationDeformerForm t) {
                this.originX = b.originX + (t.originX - b.originX) * weight;
                this.originY = b.originY + (t.originY - b.originY) * weight;
                this.angle = b.angle + (t.angle - b.angle) * weight;
                this.scale = b.scale + (t.scale - b.scale) * weight;
                this.reflectX = weight >= 0.5f ? t.reflectX : b.reflectX;
                this.reflectY = weight >= 0.5f ? t.reflectY : b.reflectY;
            }
        }

        @Override
        FakeRotationDeformerForm deepCopy() {
            final FakeRotationDeformerForm copy = new FakeRotationDeformerForm(
                    values,
                    originX,
                    originY,
                    angle,
                    scale,
                    reflectX,
                    reflectY,
                    getOpacity(),
                    getMultiplyColor(),
                    getScreenColor());
            System.arraycopy(yValues, 0, copy.yValues, 0, yValues.length);
            return copy;
        }

        @Override
        void restoreFrom(final FakeForm snapshot) {
            super.restoreFrom(snapshot);
            if (snapshot instanceof FakeRotationDeformerForm s) {
                this.originX = s.originX;
                this.originY = s.originY;
                this.angle = s.angle;
                this.scale = s.scale;
                this.reflectX = s.reflectX;
                this.reflectY = s.reflectY;
            }
        }
    }

    /** Fake ACDrawableForm exposing drawOrder, opacity, multiplyColor, and screenColor. */
    static final class FakeDrawableForm extends FakeForm {
        private int drawOrder;
        private float opacity;
        private final FakeFloatColor multiplyColor;
        private final FakeFloatColor screenColor;

        FakeDrawableForm(
                final float[] initialValues,
                final int drawOrder,
                final float opacity,
                final FakeFloatColor multiplyColor,
                final FakeFloatColor screenColor) {
            super(initialValues);
            this.drawOrder = drawOrder;
            this.opacity = opacity;
            this.multiplyColor = multiplyColor.copy();
            this.screenColor = screenColor.copy();
        }

        public int getDrawOrder() {
            return drawOrder;
        }

        public void setDrawOrder(final int drawOrder) {
            this.drawOrder = drawOrder;
        }

        public float getOpacity() {
            return opacity;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public FakeFloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FakeFloatColor getScreenColor() {
            return screenColor;
        }

        @Override
        void interpolateFrom(final FakeForm base, final FakeForm target, final float weight) {
            super.interpolateFrom(base, target, weight);
            if (base instanceof FakeDrawableForm b && target instanceof FakeDrawableForm t) {
                this.drawOrder = Math.round(b.drawOrder + (t.drawOrder - b.drawOrder) * weight);
                this.opacity = b.opacity + (t.opacity - b.opacity) * weight;
                this.multiplyColor.interpolateFrom(b.multiplyColor, t.multiplyColor, weight);
                this.screenColor.interpolateFrom(b.screenColor, t.screenColor, weight);
            }
        }

        @Override
        FakeDrawableForm deepCopy() {
            final FakeDrawableForm copy = new FakeDrawableForm(values, drawOrder, opacity, multiplyColor, screenColor);
            System.arraycopy(yValues, 0, copy.yValues, 0, yValues.length);
            return copy;
        }

        @Override
        void restoreFrom(final FakeForm snapshot) {
            super.restoreFrom(snapshot);
            if (snapshot instanceof FakeDrawableForm s) {
                this.drawOrder = s.drawOrder;
                this.opacity = s.opacity;
                this.multiplyColor.setRgba(
                        s.multiplyColor.getR(), s.multiplyColor.getG(), s.multiplyColor.getB(), s.multiplyColor.getA());
                this.screenColor.setRgba(
                        s.screenColor.getR(), s.screenColor.getG(), s.screenColor.getB(), s.screenColor.getA());
            }
        }
    }

    /** Fake CGlueForm with an empty vertex list and mutable glue intensity. */
    static final class FakeGlueForm extends FakeForm {
        private float intensity;

        FakeGlueForm(final float intensity) {
            super(new float[0]);
            this.intensity = intensity;
        }

        public float getIntensity() {
            return intensity;
        }

        public void setIntensity(final float intensity) {
            this.intensity = intensity;
        }

        @Override
        void interpolateFrom(final FakeForm base, final FakeForm target, final float weight) {
            if (base instanceof FakeGlueForm b && target instanceof FakeGlueForm t) {
                this.intensity = b.intensity + (t.intensity - b.intensity) * weight;
            }
        }

        @Override
        FakeGlueForm deepCopy() {
            return new FakeGlueForm(intensity);
        }

        @Override
        void restoreFrom(final FakeForm snapshot) {
            if (snapshot instanceof FakeGlueForm s) {
                this.intensity = s.intensity;
            }
        }
    }

    /** Fake CPartForm with an empty vertex list, drawOrder (all versions), and offscreen opacity/color (5.3.00+). */
    static final class FakePartForm extends FakeForm {
        private int drawOrder;
        private float opacity;
        private final FakeFloatColor multiplyColor;
        private final FakeFloatColor screenColor;

        FakePartForm(
                final int drawOrder,
                final float opacity,
                final FakeFloatColor multiplyColor,
                final FakeFloatColor screenColor) {
            super(new float[0]);
            this.drawOrder = drawOrder;
            this.opacity = opacity;
            this.multiplyColor = multiplyColor == null ? null : multiplyColor.copy();
            this.screenColor = screenColor == null ? null : screenColor.copy();
        }

        public int getDrawOrder() {
            return drawOrder;
        }

        public void setDrawOrder(final int drawOrder) {
            this.drawOrder = drawOrder;
        }

        public float getOpacity() {
            return opacity;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public FakeFloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FakeFloatColor getScreenColor() {
            return screenColor;
        }

        @Override
        void interpolateFrom(final FakeForm base, final FakeForm target, final float weight) {
            if (base instanceof FakePartForm b && target instanceof FakePartForm t) {
                this.drawOrder = Math.round(b.drawOrder + (t.drawOrder - b.drawOrder) * weight);
                this.opacity = b.opacity + (t.opacity - b.opacity) * weight;
                if (this.multiplyColor != null && b.multiplyColor != null && t.multiplyColor != null) {
                    this.multiplyColor.interpolateFrom(b.multiplyColor, t.multiplyColor, weight);
                }
                if (this.screenColor != null && b.screenColor != null && t.screenColor != null) {
                    this.screenColor.interpolateFrom(b.screenColor, t.screenColor, weight);
                }
            }
        }

        @Override
        FakePartForm deepCopy() {
            return new FakePartForm(drawOrder, opacity, multiplyColor, screenColor);
        }

        @Override
        void restoreFrom(final FakeForm snapshot) {
            if (snapshot instanceof FakePartForm s) {
                this.drawOrder = s.drawOrder;
                this.opacity = s.opacity;
                if (this.multiplyColor != null && s.multiplyColor != null) {
                    this.multiplyColor.setRgba(
                            s.multiplyColor.getR(),
                            s.multiplyColor.getG(),
                            s.multiplyColor.getB(),
                            s.multiplyColor.getA());
                }
                if (this.screenColor != null && s.screenColor != null) {
                    this.screenColor.setRgba(
                            s.screenColor.getR(), s.screenColor.getG(), s.screenColor.getB(), s.screenColor.getA());
                }
            }
        }
    }

    /** Fake CAliasForm (Cubism 5.3.00+) with an empty vertex list and drawOrder/opacity/multiplyColor/screenColor. */
    static final class FakeAliasForm extends FakeForm {
        private int drawOrder;
        private float opacity;
        private final FakeFloatColor multiplyColor;
        private final FakeFloatColor screenColor;

        FakeAliasForm(
                final int drawOrder,
                final float opacity,
                final FakeFloatColor multiplyColor,
                final FakeFloatColor screenColor) {
            super(new float[0]);
            this.drawOrder = drawOrder;
            this.opacity = opacity;
            this.multiplyColor = multiplyColor == null ? null : multiplyColor.copy();
            this.screenColor = screenColor == null ? null : screenColor.copy();
        }

        public int getDrawOrder() {
            return drawOrder;
        }

        public void setDrawOrder(final int drawOrder) {
            this.drawOrder = drawOrder;
        }

        public float getOpacity() {
            return opacity;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public FakeFloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FakeFloatColor getScreenColor() {
            return screenColor;
        }

        @Override
        void interpolateFrom(final FakeForm base, final FakeForm target, final float weight) {
            if (base instanceof FakeAliasForm b && target instanceof FakeAliasForm t) {
                this.drawOrder = Math.round(b.drawOrder + (t.drawOrder - b.drawOrder) * weight);
                this.opacity = b.opacity + (t.opacity - b.opacity) * weight;
                if (this.multiplyColor != null && b.multiplyColor != null && t.multiplyColor != null) {
                    this.multiplyColor.interpolateFrom(b.multiplyColor, t.multiplyColor, weight);
                }
                if (this.screenColor != null && b.screenColor != null && t.screenColor != null) {
                    this.screenColor.interpolateFrom(b.screenColor, t.screenColor, weight);
                }
            }
        }

        @Override
        FakeAliasForm deepCopy() {
            return new FakeAliasForm(drawOrder, opacity, multiplyColor, screenColor);
        }

        @Override
        void restoreFrom(final FakeForm snapshot) {
            if (snapshot instanceof FakeAliasForm s) {
                this.drawOrder = s.drawOrder;
                this.opacity = s.opacity;
                if (this.multiplyColor != null && s.multiplyColor != null) {
                    this.multiplyColor.setRgba(
                            s.multiplyColor.getR(),
                            s.multiplyColor.getG(),
                            s.multiplyColor.getB(),
                            s.multiplyColor.getA());
                }
                if (this.screenColor != null && s.screenColor != null) {
                    this.screenColor.setRgba(
                            s.screenColor.getR(), s.screenColor.getG(), s.screenColor.getB(), s.screenColor.getA());
                }
            }
        }
    }

    /** Fake CClipboardTransferable wrapping Cubism clipboard payloads. */
    static final class FakeClipboardTransferable implements Transferable {
        static final DataFlavor FLAVOR = new DataFlavor(FakeClipboardTransferable.class, "FakeCubismClipboard");
        private final Object data;

        FakeClipboardTransferable(final Object data) {
            this.data = data;
        }

        public static DataFlavor getFlavor() {
            return FLAVOR;
        }

        public Object getData() {
            return data;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] {FLAVOR};
        }

        @Override
        public boolean isDataFlavorSupported(final DataFlavor flavor) {
            return FLAVOR.equals(flavor);
        }

        @Override
        public Object getTransferData(final DataFlavor flavor) throws UnsupportedFlavorException {
            if (!FLAVOR.equals(flavor)) {
                throw new UnsupportedFlavorException(flavor);
            }
            return this;
        }
    }

    /** Fake CClipboardData_BlendShape holding shape copy data entries. */
    static final class FakeClipboardBlendShape {
        private final List<FakeShapeCopyData> dataList;

        FakeClipboardBlendShape(final List<FakeShapeCopyData> dataList) {
            this.dataList = List.copyOf(dataList);
        }

        public List<FakeShapeCopyData> getDataList() {
            return dataList;
        }
    }

    /** Fake AShapeCopyData carrying copied form data and legacy 5.0-5.1 cache slots. */
    static final class FakeShapeCopyData {
        private final FakeParameterGuid targetGuid;
        final FakeForm copiedForm;
        FakeForm dstShapeCache;
        FakeForm dstShapeBackup;

        FakeShapeCopyData(final FakeParameterGuid targetGuid, final FakeForm copiedForm) {
            this.targetGuid = targetGuid;
            this.copiedForm = copiedForm;
        }

        public FakeParameterGuid getTargetGuid() {
            return targetGuid;
        }

        public boolean isCompatible(final FakeControllableInstance instance) {
            return instance != null && instance.getCurrentKeyform().getClass() == copiedForm.getClass();
        }

        public void setDstShapeCache(final FakeForm cache) {
            this.dstShapeCache = cache;
        }

        public void setDstShapeBackup(final FakeForm backup) {
            this.dstShapeBackup = backup;
        }
    }

    /** Fake ICopyable$b default clone helper. */
    static final class FakeCopyableDefaultImpls {
        public static Object copyDefault(
                final FakeForm form, final Object copyOption, final int flags, final Object extra) {
            return form.deepCopy();
        }
    }

    /** Fake ModelingUtil_CopyAndPaste$a cache entry for Cubism 5.2.00-5.3.05. */
    public static final class FakeCopyPasteCacheEntry {
        final FakeParameterGuid guid;
        final FakeForm currentKeyform;
        final FakeForm currentClone;
        final FakeForm interpolatedClone;

        public FakeCopyPasteCacheEntry(
                final FakeParameterGuid guid,
                final FakeForm currentKeyform,
                final FakeForm currentClone,
                final FakeForm interpolatedClone) {
            this.guid = guid;
            this.currentKeyform = currentKeyform;
            this.currentClone = currentClone;
            this.interpolatedClone = interpolatedClone;
        }
    }

    /** Fake ModelingUtil_CopyAndPaste singleton implementing both 5.0-5.1 and 5.2-5.3 blend-paste branches. */
    public static final class FakeCopyPasteUtil {
        public static FakeCopyPasteUtil INSTANCE = new FakeCopyPasteUtil();

        public void blendShapeEntryV50() {}

        public void blendShapeEntryV52() {}

        public void applyBlendShapeV50(
                final List<?> copyDataList,
                final float weight,
                final List<?> targetInstances,
                final List<?> baseForms) {
            final int callNumber = FakeHost.current.clipboardBlendCalls + 1;
            if (FakeHost.current.failOnClipboardBlendCall == callNumber) {
                throw new IllegalStateException("fake host refused v50 clipboard blend");
            }
            FakeHost.current.clipboardCopyPasteV50Called = true;
            FakeHost.current.clipboardBlendCalls++;
            FakeHost.current.lastClipboardWeight = weight;
            for (Object raw : copyDataList) {
                final FakeShapeCopyData entry = (FakeShapeCopyData) raw;
                if (entry.dstShapeCache == null || entry.dstShapeBackup == null) {
                    throw new IllegalStateException(
                            "v50 blend paste requires populated dstShapeCache and dstShapeBackup");
                }
                entry.dstShapeCache.interpolateFrom(entry.dstShapeBackup, entry.copiedForm, weight);
            }
        }

        public void applyBlendShapeV52(
                final Map<?, ?> blendMap, final float weight, final List<?> cacheEntries, final boolean dryRun) {
            final int callNumber = FakeHost.current.clipboardBlendCalls + 1;
            if (FakeHost.current.failOnClipboardBlendCall == callNumber) {
                throw new IllegalStateException("fake host refused v52 clipboard blend");
            }
            FakeHost.current.clipboardCopyPasteV52Called = true;
            FakeHost.current.clipboardBlendCalls++;
            FakeHost.current.lastClipboardWeight = weight;
            int idx = 0;
            for (Map.Entry<?, ?> pair : blendMap.entrySet()) {
                final FakeShapeCopyData copyData = (FakeShapeCopyData) pair.getValue();
                final FakeCopyPasteCacheEntry cacheEntry = (FakeCopyPasteCacheEntry) cacheEntries.get(idx++);
                cacheEntry.currentKeyform.interpolateFrom(cacheEntry.currentClone, copyData.copiedForm, weight);
            }
        }
    }

    /** Fake modeling document exposing the model source, the edit mode, and dirty marking. */
    static final class FakeDocument {
        public FakeEditMode editMode() {
            return new FakeEditMode();
        }

        public FakeUndoManager undoManager() {
            return FakeHost.current.undoManager;
        }

        public FakeModelSource modelSource() {
            return FakeHost.current.modelSource;
        }

        public Object canvas() {
            return this;
        }

        public void updateLastModifiedTime() {
            FakeHost.current.lastModified++;
        }
    }

    /** Fake modeling edit mode owning the undo transaction. */
    static final class FakeEditMode {
        public boolean isEditing() {
            return FakeHost.current.editing;
        }

        public FakeUndoManager undoManager() {
            return new FakeUndoManager();
        }

        public FakeGroupUndo beginEdit(final String label) {
            return FakeHost.current.beginEdit(label);
        }

        public FakeSelector selector() {
            return new FakeSelector();
        }

        public void endEdit() {
            FakeHost.current.endEdit();
        }

        public boolean endEdit(final boolean cancelled, final Object callback) {
            if (cancelled && !FakeHost.current.undoHistory.isEmpty()) {
                FakeHost.current.undoHistory.remove(FakeHost.current.undoHistory.size() - 1);
                FakeHost.current.undoPosition = FakeHost.current.undoHistory.size();
            }
            FakeHost.current.endEdit();
            return !cancelled;
        }
    }

    /** Static host helper mirroring the {@code IEditMode$b} edit-closing entry point. */
    static final class FakeEditModeStatics {
        public static boolean endEditDefault(
                final FakeEditMode editMode,
                final boolean commit,
                final Object selection,
                final int mode,
                final Object owner) {
            editMode.endEdit();
            return true;
        }
    }

    /** Fake undo manager holding the transaction position. */
    static final class FakeUndoManager {
        public int getCurrentPos() {
            return FakeHost.current.undoPosition;
        }

        public void undo() {
            FakeHost.current.undo();
        }

        public List<FakeGroupUndo> entries() {
            return FakeHost.current.undoHistory;
        }

        public int position() {
            return FakeHost.current.undoPosition;
        }

        public boolean canUndo() {
            return FakeHost.current.undoPosition > 0;
        }

        public boolean canRedo() {
            return FakeHost.current.undoPosition < FakeHost.current.undoHistory.size();
        }
    }

    /** Fake modeling selection exposing the selected objects. */
    static final class FakeSelector {
        public List<Object> selected() {
            return FakeHost.current.selected;
        }
    }

    /** Functional listener interface mirroring {@code jp.noids.ui.l.p}. */
    @FunctionalInterface
    public interface FakeUndoListener {
        void onUndoRedo(Object event);
    }

    /** Base class mirroring {@code ACUndoable} for both {@link FakeSimpleUndo} and {@link FakeAtlasUpdateUndo}. */
    public abstract static class FakeUndoable {
        private final List<FakeUndoListener> listeners = new ArrayList<>();

        public boolean addUndoRedoListener(final FakeUndoListener listener) {
            return listeners.add(listener);
        }

        public void forceRedo() {}

        final void notifyListeners() {
            for (final FakeUndoListener listener : listeners) {
                listener.onUndoRedo(this);
            }
        }

        abstract void undo();

        abstract void redo();
    }

    /** Fake native {@code SimpleUndo} snapshotting the admitted target object before mutation. */
    public static final class FakeSimpleUndo extends FakeUndoable {
        final String label;
        final Object target;
        private final Runnable restoreAction;
        private Runnable redoAction = () -> {};

        public FakeSimpleUndo(final String label, final Object target, final Object extra) {
            this.label = label;
            this.target = target;
            if (target instanceof FakeTextureAtlas atlas) {
                final String prevName = atlas.getName();
                final int prevWidth = atlas.getWidth();
                final int prevHeight = atlas.getHeight();
                final boolean prevLocked = atlas.getLockCachedAtlasImage();
                this.restoreAction = () -> {
                    final String currName = atlas.getName();
                    final int currWidth = atlas.getWidth();
                    final int currHeight = atlas.getHeight();
                    final boolean currLocked = atlas.getLockCachedAtlasImage();
                    this.redoAction = () -> atlas.restore(currName, currWidth, currHeight, currLocked);
                    atlas.restore(prevName, prevWidth, prevHeight, prevLocked);
                };
            } else if (target instanceof FakeParameter parameter) {
                final FakeParameterId prevId = parameter.getId();
                final String prevName = parameter.name();
                final float prevMin = parameter.minValue();
                final float prevMax = parameter.maxValue();
                final float prevDefault = parameter.defaultValue();
                final boolean prevRepeat = parameter.repeat();
                final int prevDecimalPlaces = parameter.decimalPlaces();
                final float prevSnapEpsilon = parameter.getSnapEpsilon();
                final String prevDescription = parameter.description();
                this.restoreAction = () -> {
                    final FakeParameterId curId = parameter.getId();
                    final String curName = parameter.name();
                    final float curMin = parameter.minValue();
                    final float curMax = parameter.maxValue();
                    final float curDefault = parameter.defaultValue();
                    final boolean curRepeat = parameter.repeat();
                    final int curDecimalPlaces = parameter.decimalPlaces();
                    final float curSnapEpsilon = parameter.getSnapEpsilon();
                    final String curDescription = parameter.description();
                    this.redoAction = () -> {
                        parameter.setId(curId);
                        parameter.restore(
                                curName,
                                curMin,
                                curMax,
                                curDefault,
                                curRepeat,
                                curDecimalPlaces,
                                curSnapEpsilon,
                                curDescription);
                    };
                    parameter.setId(prevId);
                    parameter.restore(
                            prevName,
                            prevMin,
                            prevMax,
                            prevDefault,
                            prevRepeat,
                            prevDecimalPlaces,
                            prevSnapEpsilon,
                            prevDescription);
                };
            } else if (target instanceof FakeParameterGroup group) {
                final FakeParameterGroupId prevId = group.getId();
                final String prevName = group.name();
                final String prevDesc = group.description();
                this.restoreAction = () -> {
                    final FakeParameterGroupId curId = group.getId();
                    final String curName = group.name();
                    final String curDesc = group.description();
                    this.redoAction = () -> {
                        group.setId(curId);
                        group.restore(curName, curDesc);
                    };
                    group.setId(prevId);
                    group.restore(prevName, prevDesc);
                };
            } else if (target instanceof FakePart part) {
                final FakePartId prevId = part.getId();
                this.restoreAction = () -> part.setId(prevId);
            } else if (target instanceof FakeDeformer deformer) {
                final FakeDeformerId prevId = deformer.getId();
                this.restoreAction = () -> deformer.setId(prevId);
            } else if (target instanceof FakeDrawable drawable) {
                final FakeDrawableId prevId = drawable.getId();
                this.restoreAction = () -> drawable.setId(prevId);
            } else if (target instanceof FakeConstraintSet set) {
                final List<FakeConstraint> prevConstraints = List.copyOf(set.backingList());
                this.restoreAction = () -> {
                    final List<FakeConstraint> curConstraints = List.copyOf(set.backingList());
                    this.redoAction = () -> {
                        set.backingList().clear();
                        set.backingList().addAll(curConstraints);
                    };
                    set.backingList().clear();
                    set.backingList().addAll(prevConstraints);
                };
            } else if (target instanceof FakeForm form) {
                final FakeForm snapshot = form.deepCopy();
                this.restoreAction = () -> form.restoreFrom(snapshot);
            } else if (target instanceof FakeViewerSetting setting) {
                final List<FakeTrackCursorSetting> prevSettings = setting.copySettings();
                this.restoreAction = () -> setting.restore(prevSettings);
            } else {
                this.restoreAction = () -> {};
            }
        }

        @Override
        void undo() {
            restoreAction.run();
            notifyListeners();
        }

        @Override
        void redo() {
            if (redoAction != null) {
                redoAction.run();
            }
            notifyListeners();
        }
    }

    /** Fake {@code TAE_DataModel$Undo_atlasUpdate} restoring before/after texture atlas lists. */
    public static final class FakeAtlasUpdateUndo extends FakeUndoable {
        private final List<Object> beforeAtlases;
        private final List<Object> afterAtlases;
        boolean forceRedoCalled;

        public FakeAtlasUpdateUndo(
                final String label,
                final FakeModelSource source,
                final List<Object> beforeAtlases,
                final List<Object> afterAtlases) {
            this.beforeAtlases = List.copyOf(beforeAtlases);
            this.afterAtlases = List.copyOf(afterAtlases);
        }

        @Override
        public void forceRedo() {
            this.forceRedoCalled = true;
            FakeHost.current.textureAtlases.clear();
            FakeHost.current.textureAtlases.addAll(afterAtlases);
        }

        @Override
        void undo() {
            FakeHost.current.textureAtlases.clear();
            FakeHost.current.textureAtlases.addAll(beforeAtlases);
            notifyListeners();
        }

        @Override
        void redo() {
            FakeHost.current.textureAtlases.clear();
            FakeHost.current.textureAtlases.addAll(afterAtlases);
            notifyListeners();
        }
    }

    /** Fake undo group returned by {@code beginEdit} that only restores admitted {@link FakeUndoable} entries. */
    public static final class FakeGroupUndo extends FakeUndoable {
        final String label;
        final List<FakeUndoable> edits = new ArrayList<>();
        final List<Runnable> listeners = new ArrayList<>();

        FakeGroupUndo(final String label) {
            this.label = label;
        }

        public void plusAssign(final FakeUndoable edit) {
            edits.add(edit);
        }

        public boolean add(final FakeSimpleUndo edit, final boolean force) {
            edits.add(edit);
            return true;
        }

        public String presentationName() {
            return label;
        }

        public boolean significant() {
            return true;
        }

        @Override
        public void undo() {
            for (int i = edits.size() - 1; i >= 0; i--) {
                edits.get(i).undo();
            }
            listeners.forEach(Runnable::run);
            notifyListeners();
        }

        @Override
        void redo() {
            for (final FakeUndoable edit : edits) {
                edit.redo();
            }
            listeners.forEach(Runnable::run);
            notifyListeners();
        }
    }

    /** Fake model source exposing the parameter and parameter-group sets. */
    static final class FakeModelSource {
        public FakeParameterGuid guid() {
            return new FakeParameterGuid("model-a");
        }

        public FakeModel currentInstance() {
            return FakeHost.current.runtimeModel;
        }

        public List<FakeBindingControllable> allObjects() {
            return List.of();
        }

        public FakeParameterGroupSet getParameterGroupSet() {
            return new FakeParameterGroupSet();
        }

        public List<FakeParameter> getAllParameters() {
            return FakeHost.current.parameters;
        }

        public List<FakePart> getAllParts() {
            return FakeHost.current.parts;
        }

        public List<FakeDeformer> getAllDeformers() {
            return FakeHost.current.deformers;
        }

        public List<FakeDrawable> getAllArtMeshes() {
            return FakeHost.current.artMeshes;
        }

        public List<FakeDrawable> getAllArtPaths() {
            return FakeHost.current.artPaths;
        }

        public FakeModelHandler getHandler() {
            return new FakeModelHandler();
        }

        public FakeViewerSetting getViewerSetting() {
            return FakeHost.current.viewerSetting;
        }

        public Object canvas() {
            return new FakeImageCanvas();
        }

        public FakeTextureManager getTextureManager() {
            return new FakeTextureManager();
        }

        public void updateParamInstance(final boolean flag) {
            FakeHost.current.paramInstanceUpdated++;
            FakeHost.current.lastUpdateParamInstanceFlag = flag;
        }

        public void updateModelInstances() {
            final int attempt = ++FakeHost.current.modelInstancesUpdateAttempts;
            if (FakeHost.current.failOnceOnUpdateModelInstances) {
                FakeHost.current.failOnceOnUpdateModelInstances = false;
                throw new IllegalStateException("simulated updateModelInstances failure");
            }
            if (FakeHost.current.failOnUpdateModelInstancesCall == attempt) {
                throw new IllegalStateException("fake host refused updateModelInstances");
            }
            FakeHost.current.modelInstancesUpdated++;
            FakeHost.current.idConvertEvents.add("updateModelInstances");
            FakeHost.current.lastSyncedParameterIds = FakeHost.current.parameters.stream()
                    .map(p -> p.getId().getIdString())
                    .toList();
        }
    }

    /** Fake image canvas distinct from {@link FakeTextureAtlas} to prove receiver type enforcement. */
    static final class FakeImageCanvas {}

    /** Fake texture manager exposing the model's texture atlases and texture input transitions. */
    static final class FakeTextureManager {
        public List<Object> getTextureAtlases() {
            return FakeHost.current.textureAtlases;
        }

        public void changeModelTextureInput_toAtlas() {
            FakeHost.current.textureInputMode = "ATLAS";
            FakeHost.current.atlasEvents.add("input:ATLAS");
        }

        public void changeModelTextureInput_toModelImage() {
            FakeHost.current.textureInputMode = "MODEL_IMAGE";
            FakeHost.current.atlasEvents.add("input:MODEL_IMAGE");
        }

        public void reinitModelTextureInput() {
            FakeHost.current.reinitTextureInputCalls++;
            FakeHost.current.atlasEvents.add("reinitInput");
        }

        public void removeAllTextureAtlas() {
            FakeHost.current.removeAllAtlasesCalls++;
            FakeHost.current.textureAtlases.clear();
            FakeHost.current.atlasEvents.add("removeAllAtlases");
        }
    }

    /** Fake {@code Editor_Texture} holder exposing companion singleton {@code a}. */
    static final class FakeEditorTexture {
        public static final FakeEditorTextureCompanion a = new FakeEditorTextureCompanion();
    }

    /** Fake {@code Editor_Texture$a} companion creating and auto-laying out a new texture atlas. */
    static final class FakeEditorTextureCompanion {
        public FakeTextureAtlas createAtlas(
                final FakeModelSource source,
                final String name,
                final int width,
                final int height,
                final FakeAutoInsertType insertType) {
            FakeHost.current.lastAutoInsertType = insertType;
            final FakeTextureAtlas atlas = new FakeTextureAtlas(name, width, height);
            if (insertType == FakeAutoInsertType.VISIBLE) {
                atlas.modelImages.add(new FakeModelImageEntry("img_visible_1"));
                atlas.modelImages.add(new FakeModelImageEntry("img_visible_2"));
            } else if (insertType == FakeAutoInsertType.ALL) {
                atlas.modelImages.add(new FakeModelImageEntry("img_visible_1"));
                atlas.modelImages.add(new FakeModelImageEntry("img_visible_2"));
                atlas.modelImages.add(new FakeModelImageEntry("img_hidden_3"));
            }
            FakeHost.current.textureAtlases.add(atlas);
            FakeHost.current.atlasEvents.add("createAtlas:" + name + ":" + width + "x" + height + ":" + insertType);
            return atlas;
        }
    }

    /** Fake {@code Editor_Texture$TextureAtlasAutoInsertType} enum. */
    enum FakeAutoInsertType {
        VISIBLE,
        ALL,
        NONE
    }

    /** Fake {@code atlasEditor.a.e} auto-layout parameter bag. */
    public static final class FakeAutoLayoutSetting {
        int margin = 3;
        boolean allowRotation = true;
        boolean useModelImageBounds;
        double scale;

        public void setMargin(final int value) {
            this.margin = value;
        }

        public void setAllowRotation(final boolean value) {
            this.allowRotation = value;
        }

        public void setUseModelImageBounds(final boolean value) {
            this.useModelImageBounds = value;
        }

        public void setScale(final double value) {
            this.scale = value;
        }
    }

    /** Fake {@code Editor_Texture$LayoutSetting} exposing {@code getAutoLayout()}. */
    public static final class FakeLayoutSetting {
        public FakeLayoutSetting() {}

        public FakeAutoLayoutSetting getAutoLayout() {
            FakeHost.current.layoutSettingGetAutoLayoutCalls++;
            final FakeAutoLayoutSetting setting = new FakeAutoLayoutSetting();
            FakeHost.current.lastAutoLayoutSetting = setting;
            return setting;
        }
    }

    /** Fake {@code jp.noids.ui.l.n} undo manager for headless atlas page state. */
    public static final class FakeAtlasUndoManager {
        public FakeAtlasUndoManager() {}
    }

    /** Fake {@code jp.noids.design.layer.core.LayerRef}. */
    public static final class FakeAtlasLayerRef {
        final FakeEditLayerModelImage layer;
        java.awt.geom.AffineTransform transform = new java.awt.geom.AffineTransform();

        FakeAtlasLayerRef(final FakeEditLayerModelImage layer) {
            this.layer = layer;
        }

        public java.awt.geom.AffineTransform getTransformToParent() {
            return transform;
        }
    }

    /** Fake {@code jp.noids.design.layer.core.ContainerLayer}. */
    public static final class FakeAtlasContainerLayer {
        final List<FakeAtlasLayerRef> children = new ArrayList<>();

        public FakeAtlasLayerRef addChild(final FakeEditLayerModelImage layer) {
            final FakeAtlasLayerRef ref = new FakeAtlasLayerRef(layer);
            children.add(ref);
            return ref;
        }
    }

    /** Fake version-gated {@code atlasEditor.impl.O/Q/S} page state. */
    public static final class FakeAtlasPageState {
        final FakeTextureAtlas atlas;
        final FakeAtlasContainerLayer container = new FakeAtlasContainerLayer();

        public FakeAtlasPageState(
                final FakeTextureAtlas atlas,
                final int index,
                final String name,
                final int width,
                final int height,
                final FakeAtlasUndoManager undoManager) {
            this.atlas = atlas;
        }

        public FakeAtlasContainerLayer getContainer() {
            return container;
        }
    }

    /** Fake {@code atlasEditor.a.a} layout target. */
    public static final class FakeAtlasLayoutTarget {
        final FakeAtlasPageState pageState;
        final List<Object> items = new ArrayList<>();

        public FakeAtlasLayoutTarget(final FakeAtlasPageState pageState) {
            this.pageState = pageState;
        }

        public List<Object> getItems() {
            return items;
        }
    }

    /** Fake {@code atlasEditor.a.b} layout item. */
    public static final class FakeAtlasLayoutItem {
        final FakeEditLayerModelImage layer;

        public FakeAtlasLayoutItem(final FakeEditLayerModelImage layer) {
            this.layer = layer;
        }
    }

    /** Fake {@code atlasEditor.a.c$c} cancellation token. */
    public static final class FakeAtlasLayoutCancelFlag {
        public FakeAtlasLayoutCancelFlag() {}
    }

    /** Fake {@code atlasEditor.a.c} native auto-layout engine. */
    public static final class FakeAtlasLayoutEngine {
        final FakeAutoLayoutSetting setting;
        final FakeAtlasLayoutTarget target;

        public FakeAtlasLayoutEngine(
                final FakeAutoLayoutSetting setting, final FakeAtlasLayoutTarget target, final boolean selectedOnly) {
            this.setting = setting;
            this.target = target;
        }

        public boolean execute(final FakeAtlasLayoutCancelFlag cancelFlag) {
            FakeHost.current.autoLayoutExecuteCalls++;
            if (FakeHost.current.autoLayoutThrowException) {
                FakeHost.current.autoLayoutThrowException = false;
                throw new IllegalStateException("fake host auto-layout crashed");
            }
            if (FakeHost.current.autoLayoutReturnFalse) {
                FakeHost.current.autoLayoutReturnFalse = false;
                return false;
            }
            double x = 16.0 + setting.margin;
            for (FakeAtlasLayerRef ref : target.pageState.container.children) {
                ref.transform = java.awt.geom.AffineTransform.getTranslateInstance(x, 24.0);
                x += 128.0 + setting.margin;
            }
            return true;
        }
    }

    /** Fake {@code com.live2d.type.CAffine}. */
    public static final class FakeCAffine {
        final java.awt.geom.AffineTransform delegate;

        public FakeCAffine(final java.awt.geom.AffineTransform source) {
            this.delegate = new java.awt.geom.AffineTransform(source);
        }

        double getTranslateX() {
            return delegate.getTranslateX();
        }
    }

    /** Fake {@code CTextureAtlas$ModelImageEntry}. */
    public static final class FakeModelImageEntry {
        final Object modelImage;
        FakeCAffine committedTransform;

        FakeModelImageEntry(final Object modelImage) {
            this.modelImage = modelImage;
        }

        public Object getModelImage() {
            return modelImage;
        }

        public void setupWithModelImageLocalToAtlasTransform(final FakeCAffine transform) {
            this.committedTransform = transform;
            FakeHost.current.committedEntryTransforms++;
        }
    }

    /** Fake {@code TAE__EditLayer_ModelImage}. */
    public static final class FakeEditLayerModelImage {
        FakeTextureAtlas atlas;
        FakeModelImageEntry entry;
        Object modelImage;

        public FakeEditLayerModelImage() {}

        public void setAtlas(final FakeTextureAtlas atlas) {
            this.atlas = atlas;
        }

        public void setModelImageEntry(final FakeModelImageEntry entry) {
            this.entry = entry;
        }

        public void setModelImage(final Object modelImage) {
            this.modelImage = modelImage;
        }
    }

    /** Fake {@code CTextureAtlas} carrying name, width, height, lock flag, and cache rebuild counters. */
    static final class FakeTextureAtlas {
        private String name;
        private int width;
        private int height;
        private boolean lockCachedAtlasImage;
        final List<FakeModelImageEntry> modelImages = new ArrayList<>();
        int dirtyCacheCalls;
        int setupCacheCalls;
        int updateTextureCalls;

        FakeTextureAtlas(final String name, final int width, final int height) {
            this.name = name;
            this.width = width;
            this.height = height;
        }

        public List<FakeModelImageEntry> getModelImages() {
            return modelImages;
        }

        public String getName() {
            return name;
        }

        public void setName(final String value) {
            this.name = value;
        }

        public int getWidth() {
            return width;
        }

        public void setWidth(final int value) {
            this.width = value;
        }

        public int getHeight() {
            return height;
        }

        public void setHeight(final int value) {
            if (FakeHost.current.failOnTextureAtlasHeightWrite) {
                FakeHost.current.failOnTextureAtlasHeightWrite = false;
                throw new IllegalStateException("fake host refused atlas height write");
            }
            this.height = value;
        }

        public boolean getLockCachedAtlasImage() {
            return lockCachedAtlasImage;
        }

        public void setLockCachedAtlasImage(final boolean locked) {
            this.lockCachedAtlasImage = locked;
            FakeHost.current.atlasEvents.add("setLock:" + locked);
        }

        public void setDirty_cachedAtlasImage(final boolean dirty) {
            if (dirty) {
                dirtyCacheCalls++;
            }
            FakeHost.current.atlasEvents.add("setDirty:" + dirty);
        }

        public void setupCacheImage$cubism(final boolean highQuality, final Object progress) {
            if (FakeHost.current.failOnAtlasCacheSetup) {
                FakeHost.current.failOnAtlasCacheSetup = false;
                throw new IllegalStateException("fake host refused setupCacheImage");
            }
            setupCacheCalls++;
            FakeHost.current.atlasEvents.add("setupCache:" + highQuality);
        }

        public void updateTexture(final boolean generate, final boolean highQuality, final Object progress) {
            updateTextureCalls++;
            FakeHost.current.atlasEvents.add("updateTexture:" + generate + ":" + highQuality);
        }

        void restore(
                final String restoredName,
                final int restoredWidth,
                final int restoredHeight,
                final boolean restoredLocked) {
            this.name = restoredName;
            this.width = restoredWidth;
            this.height = restoredHeight;
            this.lockCachedAtlasImage = restoredLocked;
        }
    }

    /** Fake parameter-group set wrapper. */
    static final class FakeParameterGroupSet {
        public List<FakeParameterGroup> getGroups() {
            return FakeHost.current.groups;
        }
    }

    /** Fake parameter group carrying its host id, name, and description. */
    static final class FakeParameterGroup {
        private FakeParameterGroupId id;
        private String name;
        private String description;

        FakeParameterGroup(final FakeParameterGroupId id, final String name, final String description) {
            this.id = id;
            this.name = name;
            this.description = description;
        }

        public FakeParameterGroupId getId() {
            return id;
        }

        public void setId(final FakeParameterGroupId id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(final String value) {
            this.name = value;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(final String value) {
            this.description = value;
            if (FakeHost.current.failOnGroupDescriptionWrite) {
                throw new IllegalStateException("fake host refused the description write");
            }
        }

        String name() {
            return name;
        }

        String description() {
            return description;
        }

        void restore(final String restoredName, final String restoredDescription) {
            this.name = restoredName;
            this.description = restoredDescription;
        }
    }

    /** Fake host identifier base type exposing {@code getIdString()}. */
    static class FakeId {
        private final String idString;

        FakeId(final String idString) {
            this.idString = idString;
        }

        public String getIdString() {
            return idString;
        }
    }

    /** Fake parameter-group identifier. */
    public static final class FakeParameterGroupId extends FakeId {
        public FakeParameterGroupId(final String idString) {
            super(idString);
        }
    }

    /** Fake deformer identifier. */
    public static final class FakeDeformerId extends FakeId {
        public FakeDeformerId(final String idString) {
            super(idString);
        }
    }

    /** Fake drawable identifier. */
    public static final class FakeDrawableId extends FakeId {
        public FakeDrawableId(final String idString) {
            super(idString);
        }
    }

    /** Fake deformer carrying a mutable deformer ID. */
    static final class FakeDeformer {
        private FakeDeformerId id;

        FakeDeformer(final FakeDeformerId id) {
            this.id = id;
        }

        public FakeDeformerId getId() {
            return id;
        }

        public void setId(final FakeDeformerId id) {
            this.id = id;
        }
    }

    /** Fake ArtMesh / ArtPath drawable carrying a mutable drawable ID. */
    static final class FakeDrawable {
        private FakeDrawableId id;

        FakeDrawable(final FakeDrawableId id) {
            this.id = id;
        }

        public FakeDrawableId getId() {
            return id;
        }

        public void setId(final FakeDrawableId id) {
            this.id = id;
        }
    }

    /** Fake ID map mirroring {@code com.live2d.core.id.f}. */
    public static final class FakeIdMap {
        private final java.util.Set<String> used = new java.util.LinkedHashSet<>();

        public FakeIdMap() {}

        public void register(final FakeId id) {
            used.add(id.getIdString());
            FakeHost.current.registeredIdMapEntries.add(id.getIdString());
        }

        boolean contains(final String idString) {
            return used.contains(idString);
        }

        void add(final String idString) {
            used.add(idString);
        }
    }

    /** Fake ID validation result enum mirroring {@code ModelHandler$a}. */
    public enum FakeIdCheckResult {
        OK,
        ERROR_INVALID,
        ERROR_DUPLICATE
    }

    /** Fake model handler mirroring {@code ModelHandler.a(Id, com.live2d.core.id.a)} and ID validation. */
    static final class FakeModelHandler {
        public FakeIdMap getIdMap() {
            final FakeIdMap map = new FakeIdMap();
            for (final FakeParameterGroup group : FakeHost.current.groups) {
                map.add(group.getId().getIdString());
            }
            for (final FakeParameter parameter : FakeHost.current.parameters) {
                map.add(parameter.getId().getIdString());
            }
            for (final FakePart part : FakeHost.current.parts) {
                map.add(part.getId().getIdString());
            }
            for (final FakeDeformer deformer : FakeHost.current.deformers) {
                map.add(deformer.getId().getIdString());
            }
            for (final FakeDrawable mesh : FakeHost.current.artMeshes) {
                map.add(mesh.getId().getIdString());
            }
            for (final FakeDrawable path : FakeHost.current.artPaths) {
                map.add(path.getId().getIdString());
            }
            return map;
        }

        public FakeIdCheckResult validateId(final String candidate, final boolean allowSpecial, final FakeIdMap idMap) {
            if (candidate == null || candidate.isBlank() || !candidate.matches("[A-Za-z0-9_]+")) {
                return FakeIdCheckResult.ERROR_INVALID;
            }
            if (idMap.contains(candidate)) {
                return FakeIdCheckResult.ERROR_DUPLICATE;
            }
            return FakeIdCheckResult.OK;
        }

        public FakeId createUniqueId(final FakeId candidate, final FakeIdMap idMap) {
            final String base = candidate.getIdString();
            if (base.equals(FakeHost.current.returnNullOnCreateUniqueIdCandidate)) {
                return null;
            }
            String chosen = base;
            int suffix = 2;
            while (idMap.contains(chosen)) {
                chosen = base + suffix++;
            }
            idMap.add(chosen);
            if (chosen.equals(base)) {
                return candidate;
            }
            if (candidate instanceof FakeParameterId) {
                return new FakeParameterId(chosen);
            }
            if (candidate instanceof FakePartId) {
                return new FakePartId(chosen);
            }
            if (candidate instanceof FakeDeformerId) {
                return new FakeDeformerId(chosen);
            }
            if (candidate instanceof FakeDrawableId) {
                return new FakeDrawableId(chosen);
            }
            if (candidate instanceof FakeParameterGroupId) {
                return new FakeParameterGroupId(chosen);
            }
            return new FakeId(chosen);
        }
    }

    /** Fake parameter identifier. */
    public static final class FakeParameterId extends FakeId {
        public FakeParameterId(final String idString) {
            super(idString);
        }
    }

    /** Fake part identifier. */
    public static final class FakePartId extends FakeId {
        public FakePartId(final String idString) {
            super(idString);
        }
    }

    /** Fake part carrying a mutable part ID. */
    static final class FakePart {
        private FakePartId id;

        FakePart(final FakePartId id) {
            this.id = id;
        }

        public FakePartId getId() {
            return id;
        }

        public void setId(final FakePartId id) {
            if (FakeHost.current.failOnPartIdWrite) {
                FakeHost.current.failOnPartIdWrite = false;
                throw new IllegalStateException("fake host refused part ID write");
            }
            this.id = id;
        }
    }

    /** Fake TrackCursorSetting exposing getGuid(), getValue(), and getWeight(). */
    static final class FakeTrackCursorSetting {
        private final FakeParameterGuid guid;
        private final String value;
        private final float weight;

        FakeTrackCursorSetting(final FakeParameterGuid guid, final String value, final float weight) {
            this.guid = guid;
            this.value = value;
            this.weight = weight;
        }

        public FakeParameterGuid getGuid() {
            return guid;
        }

        public String getValue() {
            return value;
        }

        public float getWeight() {
            return weight;
        }

        FakeTrackCursorSetting copy() {
            return new FakeTrackCursorSetting(guid, value, weight);
        }
    }

    /** Fake viewer setting exposing reorganizeTrackCursorSettings and getTrackCursorSettingList. */
    static final class FakeViewerSetting {
        private final List<FakeTrackCursorSetting> trackCursorSettings = new ArrayList<>();

        FakeViewerSetting(final List<FakeTrackCursorSetting> initialSettings) {
            for (FakeTrackCursorSetting entry : initialSettings) {
                trackCursorSettings.add(entry.copy());
            }
        }

        public List<FakeTrackCursorSetting> getTrackCursorSettingList() {
            return trackCursorSettings;
        }

        public void reorganizeTrackCursorSettings(final List<?> parameters) {
            final List<FakeTrackCursorSetting> previous = copySettings();
            trackCursorSettings.clear();
            if (FakeHost.current.failOnViewerSettingReorganize) {
                throw new IllegalStateException("fake host refused viewer setting reorganize");
            }
            for (Object item : parameters) {
                if (item instanceof FakeParameter parameter) {
                    FakeTrackCursorSetting matched = null;
                    for (FakeTrackCursorSetting existing : previous) {
                        if (existing.getGuid().equals(parameter.getGuid())) {
                            matched = existing;
                            break;
                        }
                    }
                    if (matched != null) {
                        previous.remove(matched);
                        trackCursorSettings.add(matched);
                    } else {
                        trackCursorSettings.add(new FakeTrackCursorSetting(parameter.getGuid(), "NONE", 1.0f));
                    }
                }
            }
            FakeHost.current.reorganizeCalls++;
        }

        List<String> trackCursorSettings() {
            return trackCursorSettings.stream()
                    .map(entry -> FakeHost.current.parameterId(entry.getGuid()))
                    .toList();
        }

        List<FakeTrackCursorSetting> copySettings() {
            return trackCursorSettings.stream()
                    .map(FakeTrackCursorSetting::copy)
                    .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        }

        void restore(final List<FakeTrackCursorSetting> snapshot) {
            trackCursorSettings.clear();
            for (FakeTrackCursorSetting entry : snapshot) {
                trackCursorSettings.add(entry.copy());
            }
        }
    }

    /** Fake headless ID converter engine mirroring com.live2d.cubism.doc.model.io.IdConverter.d. */
    static final class FakeIdConverterEngine {
        public static FakeIdConverterEngine INSTANCE = new FakeIdConverterEngine();

        public String convertTo21(final String source, final boolean advanced) {
            FakeHost.current.to21Calls++;
            final StringBuilder out = new StringBuilder();
            for (int i = 0; i < source.length(); i++) {
                final char ch = source.charAt(i);
                if (ch == '_') {
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '_') {
                        out.append('_');
                    }
                    continue;
                }
                if (i > 0
                        && (Character.isUpperCase(ch) || Character.isDigit(ch))
                        && out.length() > 0
                        && out.charAt(out.length() - 1) != '_') {
                    out.append('_');
                }
                out.append(Character.toUpperCase(ch));
            }
            return out.toString();
        }

        public String convertTo30(final String source, final boolean advanced) {
            FakeHost.current.to30Calls++;
            final StringBuilder out = new StringBuilder();
            boolean upperNext = true;
            for (int i = 0; i < source.length(); i++) {
                final char ch = source.charAt(i);
                if (ch == '_') {
                    upperNext = true;
                    continue;
                }
                out.append(upperNext ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
                upperNext = false;
            }
            return out.toString();
        }
    }

    /** Fake parameter GUID. */
    static final class FakeParameterGuid {
        private final String value;

        FakeParameterGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof FakeParameterGuid that && value.equals(that.value);
        }

        @Override
        public int hashCode() {
            return value.hashCode();
        }
    }

    /** Fake modeling parameter exposing the editable metadata. */
    static final class FakeParameter {
        private FakeParameterId id;
        private final FakeParameterGuid guid;
        private String name;
        private float minValue;
        private float maxValue;
        private float defaultValue;
        private boolean repeat;
        private boolean morphTarget;
        private int decimalPlaces = 1;
        private float snapEpsilon = 0.1f;
        private String description = "";

        FakeParameter(
                final FakeParameterId id,
                final FakeParameterGuid guid,
                final String name,
                final float minValue,
                final float maxValue,
                final float defaultValue,
                final boolean repeat) {
            this(id, guid, name, minValue, maxValue, defaultValue, repeat, false);
        }

        FakeParameter(
                final FakeParameterId id,
                final FakeParameterGuid guid,
                final String name,
                final float minValue,
                final float maxValue,
                final float defaultValue,
                final boolean repeat,
                final boolean morphTarget) {
            this.id = id;
            this.guid = guid;
            this.name = name;
            this.minValue = minValue;
            this.maxValue = maxValue;
            this.defaultValue = defaultValue;
            this.repeat = repeat;
            this.morphTarget = morphTarget;
        }

        public FakeParameterId getId() {
            return id;
        }

        public void setId(final FakeParameterId id) {
            this.id = id;
        }

        public FakeParameterGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public void setName(final String value) {
            this.name = value;
            if (FakeHost.current.failOnParameterNameWrite) {
                throw new IllegalStateException("fake host refused the name write");
            }
        }

        public float getMinValue() {
            return minValue;
        }

        public void setMinValue(final float value) {
            this.minValue = value;
        }

        public float getMaxValue() {
            return maxValue;
        }

        public void setMaxValue(final float value) {
            this.maxValue = value;
        }

        public float getDefaultValue() {
            return defaultValue;
        }

        public void setDefaultValue(final float value) {
            this.defaultValue = value;
        }

        public boolean isRepeat() {
            return repeat;
        }

        public void setRepeat(final boolean value) {
            this.repeat = value;
        }

        public boolean isMorphTarget() {
            return morphTarget;
        }

        void setMorphTarget(final boolean value) {
            this.morphTarget = value;
        }

        public boolean isCombined() {
            return false;
        }

        public FakeModelSource modelSource() {
            return FakeHost.current.modelSource;
        }

        public int getDecimalPlaces() {
            return decimalPlaces;
        }

        public void setDecimalPlaces(final int value) {
            this.decimalPlaces = value;
            this.snapEpsilon = (float) Math.pow(0.1, value);
        }

        public float getSnapEpsilon() {
            return snapEpsilon;
        }

        public float getInterpolationEpsilon() {
            return snapEpsilon / 10.0f;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(final String value) {
            if (FakeHost.current.ignoreParameterDescriptionWrite) {
                return;
            }
            this.description = value;
        }

        int decimalPlaces() {
            return decimalPlaces;
        }

        String description() {
            return description;
        }

        String name() {
            return name;
        }

        float minValue() {
            return minValue;
        }

        float maxValue() {
            return maxValue;
        }

        float defaultValue() {
            return defaultValue;
        }

        boolean repeat() {
            return repeat;
        }

        void restore(
                final String restoredName,
                final float restoredMin,
                final float restoredMax,
                final float restoredDefault,
                final boolean restoredRepeat,
                final int restoredDecimalPlaces,
                final float restoredSnapEpsilon,
                final String restoredDescription) {
            this.name = restoredName;
            this.minValue = restoredMin;
            this.maxValue = restoredMax;
            this.defaultValue = restoredDefault;
            this.repeat = restoredRepeat;
            this.decimalPlaces = restoredDecimalPlaces;
            this.snapEpsilon = restoredSnapEpsilon;
            this.description = restoredDescription;
        }
    }

    /** Fake selected modeling object exposing the morph-target set and extensions. */
    static class FakeParameterControllableSource {
        private final FakeId id;
        private final FakeParameterGuid guid;
        final List<Object> extensions = new ArrayList<>();
        private final boolean morphSupported;
        private final Set<String> boundMorphParameterIds;
        private final FakeMorphTargetSet morphTargetSet;

        FakeParameterControllableSource() {
            this("ArtMesh0", "guid-controllable-1");
        }

        FakeParameterControllableSource(final String id) {
            this(id, "guid-controllable-1");
        }

        FakeParameterControllableSource(final String id, final String guid) {
            this(id, guid, true, null, null);
        }

        private FakeParameterControllableSource(
                final String id,
                final String guid,
                final boolean morphSupported,
                final Set<String> boundMorphParameterIds,
                final List<FakeConstraint> isolatedConstraints) {
            this.id = new FakeId(id);
            this.guid = new FakeParameterGuid(guid);
            this.morphSupported = morphSupported;
            this.boundMorphParameterIds = boundMorphParameterIds;
            this.morphTargetSet = new FakeMorphTargetSet(new FakeConstraintSet(isolatedConstraints));
        }

        static FakeParameterControllableSource isolated(
                final String id,
                final String guid,
                final boolean morphSupported,
                final Set<String> boundMorphParameterIds) {
            return new FakeParameterControllableSource(
                    id, guid, morphSupported, boundMorphParameterIds, new ArrayList<>());
        }

        public FakeId getId() {
            return id;
        }

        public FakeParameterGuid getGuid() {
            return guid;
        }

        public FakeMorphTargetSet getKeyformMorphTargetSet() {
            return morphTargetSet;
        }

        boolean isMorphSupported() {
            return morphSupported;
        }

        boolean hasBoundMorphParameter(final String parameterId) {
            return boundMorphParameterIds == null || boundMorphParameterIds.contains(parameterId);
        }

        List<FakeConstraint> constraints() {
            return morphTargetSet.getBlendWeightConstraintSet().backingList();
        }

        public List<Object> getExtensions() {
            return extensions;
        }

        public void addExtension(final Object extension, final int index) {
            extensions.add(index, extension);
        }
    }

    /** Fake {@code MorphTargetUtils} singleton. */
    public static final class FakeMorphTargetUtils {
        public static final FakeMorphTargetUtils INSTANCE = new FakeMorphTargetUtils();

        public boolean isSupported(final FakeParameterControllableSource source) {
            return source != null && source.isMorphSupported();
        }
    }

    /** Fake {@code MorphTargetParameterUtils} singleton. */
    public static final class FakeMorphTargetParameterUtils {
        public static final FakeMorphTargetParameterUtils INSTANCE = new FakeMorphTargetParameterUtils();

        public boolean hasMorphTarget(final FakeParameterControllableSource source, final FakeParameterGuid paramGuid) {
            if (source == null || paramGuid == null) {
                return false;
            }
            final String parameterId = FakeHost.current.parameterId(paramGuid);
            return parameterId != null && source.hasBoundMorphParameter(parameterId);
        }
    }

    /** Fake {@code CWarpDeformerSource} subtype for AutoYure tests. */
    public static final class FakeWarpDeformer extends FakeParameterControllableSource {
        FakeWarpDeformer() {
            super("WarpDeformer0");
        }

        FakeWarpDeformer(final String id) {
            super(id);
        }
    }

    /** Fake {@code YureDeformConfig}. */
    public static final class FakeYureDeformConfig {
        public FakeYureDeformConfig() {}
    }

    /** Fake {@code YureRootDirection} enum matching Cubism's four directions. */
    public enum FakeYureRootDirection {
        TOP,
        RIGHT,
        BOTTOM,
        LEFT
    }

    /** Fake {@code AutoYureConfig} carrying syncLeftRight, rootDirection, and flip. */
    public static final class FakeAutoYureConfig {
        private final boolean syncLeftRight;
        private final FakeYureRootDirection rootDirection;
        private final boolean flip;

        public FakeAutoYureConfig(
                final FakeYureDeformConfig first,
                final FakeYureDeformConfig second,
                final boolean syncLeftRight,
                final FakeYureRootDirection rootDirection,
                final boolean flip) {
            if (first == null || second == null || rootDirection == null) {
                throw new IllegalArgumentException("AutoYureConfig arguments must be non-null");
            }
            this.syncLeftRight = syncLeftRight;
            this.rootDirection = rootDirection;
            this.flip = flip;
        }

        public boolean c() {
            return syncLeftRight;
        }

        public FakeYureRootDirection d() {
            return rootDirection;
        }

        public boolean e() {
            return flip;
        }
    }

    /** Fake {@code CAutoYureConfigExtension} storing configs by parameter guid. */
    public static final class FakeAutoYureConfigExtension {
        private final Map<FakeParameterGuid, FakeAutoYureConfig> configs = new LinkedHashMap<>();

        public FakeAutoYureConfigExtension(final FakeWarpDeformer owner) {
            if (owner == null) {
                throw new IllegalArgumentException("owner must be non-null");
            }
        }

        public void addConfig(final FakeParameterGuid guid, final FakeAutoYureConfig config) {
            if (FakeHost.current.failOnAutoYureAddConfig) {
                throw new IllegalStateException("fake host refused AutoYure config write");
            }
            configs.put(guid, config);
        }

        public FakeAutoYureConfig getConfig(final FakeParameterGuid guid) {
            return configs.get(guid);
        }
    }

    /** Fake morph-target set exposing the blend-weight constraint set. */
    static final class FakeMorphTargetSet {
        private final FakeConstraintSet constraintSet;

        FakeMorphTargetSet() {
            this(new FakeConstraintSet(null));
        }

        FakeMorphTargetSet(final FakeConstraintSet constraintSet) {
            this.constraintSet = constraintSet;
        }

        public FakeConstraintSet getBlendWeightConstraintSet() {
            return constraintSet;
        }
    }

    /** Fake blend-weight constraint set holding the constrained parameter pairs. */
    static final class FakeConstraintSet {
        private final List<FakeConstraint> isolatedConstraints;

        FakeConstraintSet(final List<FakeConstraint> isolatedConstraints) {
            this.isolatedConstraints = isolatedConstraints;
        }

        List<FakeConstraint> backingList() {
            return isolatedConstraints != null ? isolatedConstraints : FakeHost.current.constraints;
        }

        public static FakeSimpleUndo createUndoDefault(
                final FakeConstraintSet target, final String label, final int mask, final Object marker) {
            final String resolvedLabel = (mask & 1) != 0 ? "MorphTargetBlendWeightConstraintEditUndo" : label;
            return new FakeSimpleUndo(resolvedLabel, target, null);
        }

        public void clear() {
            backingList().clear();
        }

        public boolean tryAdd(
                final FakeParameterGuid morphTargetParameterGuid,
                final FakeParameterGuid constraintParameterGuid,
                final float constraintParameterValue,
                final float blendWeight) {
            final FakeHost host = FakeHost.current;
            if (host.failOnConstraintTryAdd) {
                return false;
            }
            final String morphTarget = host.parameterId(morphTargetParameterGuid);
            final String constraint = host.parameterId(constraintParameterGuid);
            for (final FakeConstraint existing : backingList()) {
                if (existing.morphTargetId().equals(morphTarget)
                        && existing.constraintId().equals(constraint)
                        && Math.abs(existing.key() - constraintParameterValue) <= 0.001f) {
                    return false;
                }
            }
            final float persistedWeight =
                    host.corruptConstraintBlendWeight ? (blendWeight > 0.5f ? 0.0f : 1.0f) : blendWeight;
            backingList().add(new FakeConstraint(morphTarget, constraint, constraintParameterValue, persistedWeight));
            return true;
        }

        public List<FakeConstraint> getConstraintsByMorphTargetAndConstraint(
                final FakeParameterGuid morphTargetParameterGuid, final FakeParameterGuid constraintParameterGuid) {
            final FakeHost host = FakeHost.current;
            final String morphTarget = host.parameterId(morphTargetParameterGuid);
            final String constraint = host.parameterId(constraintParameterGuid);
            return backingList().stream()
                    .filter(entry -> entry.morphTargetId().equals(morphTarget)
                            && entry.constraintId().equals(constraint))
                    .toList();
        }

        public void remove(final Iterable<?> entries) {
            if (FakeHost.current.failOnConstraintRemove) {
                return;
            }
            for (final Object entry : entries) {
                backingList().remove(entry);
            }
        }

        public void remove(final FakeConstraint entry) {
            if (FakeHost.current.failOnConstraintRemove) {
                return;
            }
            backingList().remove(entry);
        }
    }

    /** One constrained parameter pair. */
    record FakeConstraint(String morphTargetId, String constraintId, float key, float blendWeight) {
        public float getConstraintParameterValue() {
            return key;
        }

        public float getBlendWeight() {
            return blendWeight;
        }
    }

    /** Fake host ID converter whose singleton is invoked as an instance method. */
    static final class FakeIdConverter {
        public static FakeIdConverter a = new FakeIdConverter();

        public void a(final FakeViewContext viewContext) {
            FakeHost.current.conversions++;
        }
    }

    /** Fake modeling-statistics palette controller that must never receive a modeling document. */
    static final class FakeStatisticsController {
        public void a(final boolean autoUpdate) {
            FakeHost.current.statisticsWrites++;
        }
    }
}
