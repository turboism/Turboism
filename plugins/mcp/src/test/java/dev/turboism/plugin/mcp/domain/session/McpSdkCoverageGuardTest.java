package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.CapturingLogger;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.FakeReadServices;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.MutableObjects;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.domain.animation.McpAnimationDomain;
import dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain;
import dev.turboism.plugin.mcp.domain.animation.McpOwDiagnosticsTools;
import dev.turboism.plugin.mcp.domain.animation.McpOwModelSettingsTools;
import dev.turboism.plugin.mcp.domain.animation.McpOwPreviewTools;
import dev.turboism.plugin.mcp.domain.animation.McpPhysicsSimulatorTools;
import dev.turboism.plugin.mcp.domain.common.McpCapabilitiesDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpBlendShapeDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpRotationChainDomain;
import dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain;
import dev.turboism.plugin.mcp.domain.mesh.artmesh.McpMeshCreationDomain;
import dev.turboism.plugin.mcp.domain.mesh.artmesh.McpMeshEditDomain;
import dev.turboism.plugin.mcp.domain.mesh.artpath.McpArtPathDomain;
import dev.turboism.plugin.mcp.domain.mesh.artpath.McpGlueDomain;
import dev.turboism.plugin.mcp.domain.mesh.atlas.McpAtlasDomain;
import dev.turboism.plugin.mcp.domain.mesh.deformer.McpDeformPathDomain;
import dev.turboism.plugin.mcp.domain.mesh.deformer.McpDeformerLifecycleDomain;
import dev.turboism.plugin.mcp.domain.mesh.deformer.McpSourcePropertiesDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpAutoFaceDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpAutoYureDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpDrawableDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpMaskDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpMirrorDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpRotate3DDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpShapeCopyPasteTools;
import dev.turboism.plugin.mcp.domain.mesh.skinning.McpSkinningDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpBindingInitializationDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpImageBindingDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpImageRegistrationDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpTextureDomain;
import dev.turboism.plugin.mcp.domain.session.command.McpHistoryCommandDomain;
import dev.turboism.plugin.mcp.domain.session.document.McpDocumentFileDomain;
import dev.turboism.plugin.mcp.domain.session.document.McpPsdRoundTripDomain;
import dev.turboism.plugin.mcp.domain.session.export.McpMocExportDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpEffectParameterGroupsDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterControllerDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterInterpolationDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterStructureDomain;
import dev.turboism.plugin.mcp.domain.session.reference.McpModelTemplateDomain;
import dev.turboism.plugin.mcp.domain.session.reference.McpReferenceDomain;
import dev.turboism.plugin.mcp.domain.session.reference.McpReferenceTransfers;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

final class McpSdkCoverageGuardTest {

    private static final String RESOURCE = "META-INF/turboism/mcp-sdk-coverage.json";
    private static final Pattern EXACT_VERSION = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");
    private static final Set<String> CLASSIFICATIONS = Set.of(
            "MCP_READ",
            "MCP_AUTHORIZED_JOB",
            "MCP_AUTHORIZED_EXPORT_JOB",
            "MCP_NATIVE_UNDO_JOB",
            "MCP_TRANSACTION_CONTROL",
            "MCP_WRITE_UNDOABLE",
            "MCP_WRITE_STANDALONE_UNDO",
            "MCP_COMMAND_NON_UNDOABLE",
            "MCP_LEGACY_WRITE",
            "RUNTIME_UNAVAILABLE",
            "EXCLUDED_WITH_REASON");
    private static final String SDK_CUBISM_PREFIX = "dev/turboism/sdk/cubism/";
    private static final List<Class<?>> REQUIRED_OWNERS = discoverRequiredOwners();

    @Test
    void ledgerClassifiesEveryTrackedPublicSdkMethodExactlyOnce() throws Exception {
        final Map<String, ?> ledger = ledger();
        assertEquals(1, integer(ledger.get("schemaVersion")));
        assertEquals(REQUIRED_OWNERS.stream().map(Class::getName).toList(), strings(ledger.get("trackedOwners")));

        final Map<String, Map<String, Object>> byMethod = new LinkedHashMap<>();
        for (Map<String, Object> row : objects(ledger.get("entries"))) {
            assertTrue(CLASSIFICATIONS.contains(text(row.get("classification"))));
            if (row.get("sdkMethod") instanceof String method) {
                assertEquals(null, byMethod.put(method, row), "duplicate SDK classification: " + method);
            }
        }

        final Set<String> expected = new HashSet<>();
        for (Class<?> owner : REQUIRED_OWNERS) {
            Arrays.stream(owner.getDeclaredMethods())
                    .filter(method -> Modifier.isPublic(method.getModifiers()))
                    .filter(method -> !Modifier.isStatic(method.getModifiers()))
                    .filter(method -> !method.isBridge() && !method.isSynthetic())
                    .map(McpSdkCoverageGuardTest::methodKey)
                    .forEach(expected::add);
        }
        assertEquals(expected, byMethod.keySet());
    }

    @Test
    void ledgerEnforcesUndoTransactionAndExactVersionInvariants() throws Exception {
        for (Map<String, Object> row : objects(ledger().get("entries"))) {
            final String classification = text(row.get("classification"));
            final String effect = text(row.get("effect"));
            final boolean transactionEligible = flag(row.get("transactionEligible"));
            final String undoVerification = text(row.get("undoVerification"));
            final List<String> versions = strings(row.get("supportedVersions"));
            assertTrue(versions.stream()
                    .allMatch(version -> EXACT_VERSION.matcher(version).matches()));
            assertEquals(versions.size(), new HashSet<>(versions).size());

            if (transactionEligible) {
                assertTrue(Set.of("MCP_READ", "MCP_WRITE_UNDOABLE", "MCP_NATIVE_UNDO_JOB")
                        .contains(classification));
                assertTrue(Set.of("READ", "UNDOABLE_WRITE").contains(effect));
            }
            if ("MCP_WRITE_UNDOABLE".equals(classification)) {
                assertEquals("UNDOABLE_WRITE", effect);
                assertTrue(transactionEligible);
                assertTrue(Set.of("RUNTIME_VERIFIED", "EXACT_HOST_VERIFIED").contains(undoVerification));
                final Map<String, Set<String>> allowedUndoable = Map.ofEntries(
                        Map.entry(
                                McpArtPathDomain.ART_PATHS_WRITE,
                                Set.of(
                                        "create",
                                        "rename",
                                        "set_id",
                                        "edit",
                                        "set_geometry",
                                        "set_brush",
                                        "delete",
                                        "bind_point",
                                        "unbind_point",
                                        "unbind_all_points",
                                        "create_brush",
                                        "update_brush",
                                        "delete_brush",
                                        "set_default_brush")),
                        Map.entry(
                                McpGlueDomain.GLUES_WRITE,
                                Set.of(
                                        "set_name",
                                        "set_id",
                                        "set_intensity",
                                        "set_drawable_a",
                                        "set_drawable_b",
                                        "set_vertex_bindings",
                                        "create",
                                        "delete")),
                        Map.entry(McpProductionDomainCatalog.WRITE, Set.of("rename", "reparent", "create", "delete")),
                        Map.entry(
                                McpParameterDomain.PARAMETERS_WRITE,
                                Set.of(
                                        "create",
                                        "copy",
                                        "remove",
                                        "create_many",
                                        "remove_many",
                                        "reset_default",
                                        "set_decimal_places",
                                        "set_description",
                                        "set_group_description",
                                        "set_value")),
                        Map.entry(McpParameterDomain.PARAMETERS_UPDATE_DEFINITION, Set.of("update_definition")),
                        Map.entry(
                                McpParameterDomain.BINDINGS_WRITE,
                                Set.of(
                                        "bind",
                                        "create_point",
                                        "move_point",
                                        "delete_point",
                                        "unbind",
                                        "invert_all_bindings",
                                        "transfer",
                                        "transfer_clamped",
                                        "transfer_morph_clamped")),
                        Map.entry(
                                McpDrawableDomain.WRITE,
                                Set.of("create", "create_with_source_geometry", "create_hit_test", "remove")),
                        Map.entry(
                                McpTextureDomain.TEXTURES_WRITE,
                                Set.of(
                                        "add_model_image_group",
                                        "remove_model_image",
                                        "add_texture_atlas",
                                        "append_texture_atlas_pages",
                                        "resize_texture_atlas",
                                        "remove_texture_atlas",
                                        "remove_raw_image",
                                        "rebind_artmesh_texture_input",
                                        "set_texture_input_mode",
                                        "set_preview_reduction_ratio",
                                        "generate_raw_images_from_atlas")),
                        Map.entry(
                                McpAutoYureDomain.APPLY,
                                Set.of(McpAutoYureDomain.OP_APPLY_BINDING, McpAutoYureDomain.OP_REMOVE_BINDING)),
                        Map.entry(McpMirrorDomain.WARP, Set.of(McpMirrorDomain.OP_WARP_MIRROR)),
                        Map.entry(
                                McpMirrorDomain.APPLY,
                                Set.of(McpMirrorDomain.OP_DUPLICATE_MIRRORED, McpMirrorDomain.OP_SYNC_NOW)),
                        Map.entry(McpEffectParameterGroupsDomain.APPLY, Set.of("replace")),
                        Map.entry(McpMotionSyncDomain.APPLY, Set.of("replace")),
                        Map.entry(McpMotionSyncDomain.IO, Set.of("import_json")),
                        Map.entry(McpDeformPathDomain.APPLY, Set.of("deform_paths_apply")),
                        Map.entry(
                                McpRotate3DDomain.APPLY,
                                Set.of(McpRotate3DDomain.OP_APPLY_BINDING, McpRotate3DDomain.OP_REMOVE_BINDING)),
                        Map.entry(
                                McpParameterControllerDomain.APPLY,
                                Set.of(
                                        McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                                        McpParameterControllerDomain.OP_REMOVE_CONTROLLER,
                                        McpParameterControllerDomain.OP_IMPORT_JSON,
                                        McpParameterControllerDomain.OP_CONVERT_TO_LINE,
                                        McpParameterControllerDomain.OP_SPLIT_LINE,
                                        McpParameterControllerDomain.OP_REVERSE_LINE_DIRECTION,
                                        McpParameterControllerDomain.OP_SET_CALCULATION_ORDER,
                                        McpParameterControllerDomain.OP_UPSERT_POINT,
                                        McpParameterControllerDomain.OP_MOVE_POINT,
                                        McpParameterControllerDomain.OP_REMOVE_POINT)),
                        Map.entry(
                                McpAutoFaceDomain.APPLY,
                                Set.of(
                                        McpAutoFaceDomain.OP_GENERATE_DEFORMERS,
                                        McpAutoFaceDomain.OP_GENERATE_MOTION,
                                        McpAutoFaceDomain.OP_ADJUST_MOTION_SLIDERS)),
                        Map.entry(McpArtMeshGeometryDomain.RESIZE_WITH_SCALE, Set.of("resize_artmesh_with_scale")),
                        Map.entry(McpArtMeshGeometryDomain.SHIFT_DRAW_ORDERS, Set.of("shift_artmesh_draw_orders")),
                        Map.entry(McpArtMeshGeometryDomain.TOPOLOGY_OP, Set.of("fit_contour", "auto_connect", "reset")),
                        Map.entry(McpArtMeshGeometryDomain.SET_SMOOTHING, Set.of("set_smoothing")),
                        Map.entry(McpArtMeshGeometryDomain.SET_MESH_LOCK, Set.of("set_mesh_lock")),
                        Map.entry(
                                McpArtMeshGeometryDomain.SET_STORED_AUTO_MESH_OPTIONS,
                                Set.of("set_stored_auto_mesh_options")),
                        Map.entry(McpArtMeshGeometryDomain.APPLY_AUTO_MESH_PRESET, Set.of("apply_auto_mesh_preset")),
                        Map.entry(
                                McpMeshEditDomain.EDIT_POINTS_EDGES,
                                Set.of("add_points", "move_points", "delete_points", "add_edges", "delete_edges")),
                        Map.entry(
                                McpDeformerLifecycleDomain.AUTO_CREATE,
                                Set.of(McpDeformerLifecycleDomain.OP_AUTO_CREATE)),
                        Map.entry(
                                McpDeformerLifecycleDomain.SMART_EXPAND,
                                Set.of(McpDeformerLifecycleDomain.OP_SMART_EXPAND)),
                        Map.entry(McpDeformerLifecycleDomain.RESHAPE, Set.of(McpDeformerLifecycleDomain.OP_RESHAPE)),
                        Map.entry(
                                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                                Set.of(
                                        McpDeformerLifecycleDomain.OP_ORIGINAL_SHAPE_RESTORE,
                                        McpDeformerLifecycleDomain.OP_ORIGINAL_SHAPE_UPDATE,
                                        McpDeformerLifecycleDomain.OP_ORIGINAL_SHAPE_DELETE,
                                        McpDeformerLifecycleDomain.OP_ORIGINAL_SHAPE_SET_AUTO_REFRESH,
                                        McpDeformerLifecycleDomain.OP_ORIGINAL_SHAPE_LOCK_AUTO_REFRESH)),
                        Map.entry(
                                McpDeformerLifecycleDomain.ADD_ROTATION_PARAMETER,
                                Set.of(McpDeformerLifecycleDomain.OP_ADD_ROTATION_PARAMETER)),
                        Map.entry(
                                McpDeformerLifecycleDomain.DELETE_AND_REFLECT,
                                Set.of(McpDeformerLifecycleDomain.OP_DELETE_AND_REFLECT)),
                        Map.entry(McpAnimationDomain.RESOURCE_WRITE, Set.of("animation_resource_write")),
                        Map.entry(McpAnimationDomain.BOOKMARK_WRITE, Set.of("animation_bookmark_write")),
                        Map.entry(McpShapeCopyPasteTools.TOOL_BLEND_PASTE, Set.of("blend_paste")),
                        Map.entry(McpShapeCopyPasteTools.TOOL_MAPPED_PASTE, Set.of("mapped_paste")),
                        Map.entry(McpShapeCopyPasteTools.TOOL_CONSTRAINT_PASTE, Set.of("constraint_paste")),
                        Map.entry(McpKeyformWriteDomain.WRITE, Set.of("ordinary_stored_batch")),
                        Map.entry(McpRotationChainDomain.APPLY_POSE, Set.of("apply_pose")),
                        Map.entry(McpMaskDomain.WRITE, Set.of("clip_mask_batch")),
                        Map.entry(McpSourcePropertiesDomain.WRITE, Set.of("source_properties_batch")),
                        Map.entry(McpImageBindingDomain.BIND, Set.of("existing_model_image_binding")),
                        Map.entry(McpMeshCreationDomain.CREATE, Set.of("source_mesh_creation_batch")),
                        Map.entry(McpBindingInitializationDomain.APPLY, Set.of("initialize_ordinary_grid")),
                        Map.entry(McpBlendShapeDomain.APPLY, Set.of("blend_shape_operations")),
                        Map.entry(McpParameterInterpolationDomain.APPLY, Set.of("parameter_interpolation_operations")),
                        Map.entry(McpArtMeshGeometryDomain.AUTO_MESH, Set.of("auto_mesh_batch")),
                        Map.entry(McpSkinningDomain.TRANSFER_WEIGHTS_APPLY, Set.of("transfer_weights_apply")),
                        Map.entry(McpSkinningDomain.CLEANUP_WEIGHTS, Set.of("cleanup_weights")));
                final Set<String> ops = allowedUndoable.get(row.get("endpoint"));
                assertNotNull(ops, "Unexpected MCP_WRITE_UNDOABLE endpoint: " + row.get("endpoint"));
                assertTrue(
                        ops.contains(row.get("operation")),
                        "Unexpected MCP_WRITE_UNDOABLE operation " + row.get("operation") + " on "
                                + row.get("endpoint"));
            }
            if ("MCP_WRITE_STANDALONE_UNDO".equals(classification)) {
                assertEquals("UNDOABLE_WRITE", effect);
                assertFalse(transactionEligible);
                assertTrue(Set.of("RUNTIME_VERIFIED", "EXACT_HOST_VERIFIED").contains(undoVerification));
                final Map<String, Set<String>> allowedStandalone = Map.of(
                        McpParameterControllerDomain.APPLY,
                        Set.of(McpParameterControllerDomain.OP_BAKE, McpParameterControllerDomain.OP_PREVIEW_BAKE),
                        McpMotionSyncDomain.APPLY,
                        Set.of("bake"),
                        McpAnimationDomain.BAKE,
                        Set.of("animation_physics_bake", "animation_lip_sync_bake", "animation_eye_blink_bake"),
                        McpSkinningDomain.APPLY,
                        Set.of("apply"),
                        McpSkinningDomain.APPLY_FROM_DEFORM_PATH,
                        Set.of("apply_from_deform_path"),
                        McpSkinningDomain.APPLY_MULTI,
                        Set.of("apply_multi"),
                        McpModelTemplateDomain.APPLY,
                        Set.of("apply"));
                final Set<String> ops = allowedStandalone.get(row.get("endpoint"));
                assertNotNull(ops, "Unexpected MCP_WRITE_STANDALONE_UNDO endpoint: " + row.get("endpoint"));
                assertTrue(
                        ops.contains(row.get("operation")),
                        "Unexpected MCP_WRITE_STANDALONE_UNDO operation " + row.get("operation") + " on "
                                + row.get("endpoint"));
            }
            if ("MCP_TRANSACTION_CONTROL".equals(classification)) {
                assertEquals("TRANSACTION_CONTROL", effect);
                assertFalse(transactionEligible);
                assertEquals("RUNTIME_VERIFIED", undoVerification);
                assertEquals(
                        Map.ofEntries(Map.entry(McpParameterStructureDomain.APPLY, "parameter_structure_batch"))
                                .get(row.get("endpoint")),
                        row.get("operation"));
                assertNotNull(row.get("operation"));
                assertFalse(versions.isEmpty());
            }
            if ("MCP_AUTHORIZED_EXPORT_JOB".equals(classification)) {
                assertEquals("EXTERNAL_SIDE_EFFECT", effect);
                assertFalse(transactionEligible);
                assertEquals("NOT_APPLICABLE", undoVerification);
                assertEquals(
                        Map.of(
                                        McpMocExportDomain.EXECUTE,
                                        "authorized_moc_package_job",
                                        McpPsdRoundTripDomain.EXPORT,
                                        "export_raw_image_psd_job")
                                .get(row.get("endpoint")),
                        row.get("operation"));
                assertFalse(versions.isEmpty());
                if (McpMocExportDomain.EXECUTE.equals(row.get("endpoint"))) {
                    assertEquals(
                            ReviewedVersions.since("5.0.00").stream().sorted().toList(), versions);
                }
            }
            if ("MCP_NATIVE_UNDO_JOB".equals(classification)) {
                assertEquals("UNDOABLE_WRITE", effect);
                if (McpAtlasDomain.APPLY.equals(row.get("endpoint"))) {
                    assertTrue(transactionEligible);
                } else {
                    assertFalse(transactionEligible);
                }
                assertEquals("RUNTIME_VERIFIED", undoVerification);
                assertEquals(
                        Map.of(
                                        McpAtlasDomain.APPLY,
                                        "complete_rectangle_apply_job",
                                        McpPsdRoundTripDomain.REPLACE,
                                        "replace_raw_image_psd_job")
                                .get(row.get("endpoint")),
                        row.get("operation"));
                assertFalse(versions.isEmpty());
            }
            if ("MCP_AUTHORIZED_JOB".equals(classification)) {
                assertEquals("EXTERNAL_SIDE_EFFECT", effect);
                assertFalse(transactionEligible);
                assertEquals("RUNTIME_VERIFIED", undoVerification);
                assertEquals(
                        Map.of(
                                        McpImageRegistrationDomain.START,
                                        "authorized_png_registration",
                                        McpImageRegistrationDomain.REPLACE,
                                        "authorized_png_replacement")
                                .get(row.get("endpoint")),
                        row.get("operation"));
                assertFalse(versions.isEmpty());
            }
            if ("MCP_COMMAND_NON_UNDOABLE".equals(classification)) {
                assertFalse(transactionEligible);
            }
            if ("MCP_LEGACY_WRITE".equals(classification)) {
                throw new AssertionError("No MCP_LEGACY_WRITE entries may remain in the ledger: " + row);
            }
            if (Set.of("RUNTIME_UNAVAILABLE", "EXCLUDED_WITH_REASON").contains(classification)) {
                assertFalse(text(row.get("reason")).isBlank());
            }
        }
    }

    @Test
    void ledgerHasNoTemporaryApplyExceptionsAndRecordsGlueProviderGaps() throws Exception {
        final Map<String, ?> ledger = ledger();
        final List<Map<String, Object>> exceptions = objects(ledger.get("temporaryPublicExceptions"));
        assertEquals(List.of(), exceptions, "All temporary public exceptions must be retired");

        final Map<String, Map<String, Object>> semantics = objects(ledger.get("entries")).stream()
                .filter(row -> row.get("semanticCapability") instanceof String)
                .collect(java.util.stream.Collectors.toMap(row -> text(row.get("semanticCapability")), row -> row));
        assertFalse(semantics.containsKey("glues.create"));
        assertFalse(semantics.containsKey("glues.delete"));
        final List<String> cubism53Versions = List.of("5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05");
        for (String retired :
                List.of("part.setUseOffscreen", "part.setInvertClippingMask", "part.setEnableDrawOrderGroup")) {
            assertFalse(semantics.containsKey(retired), "manual semanticCapability should be retired: " + retired);
        }

        final Map<String, Map<String, Object>> byMethod = new LinkedHashMap<>();
        for (Map<String, Object> row : objects(ledger.get("entries"))) {
            if (row.get("sdkMethod") instanceof String method) {
                byMethod.put(method, row);
            }
        }
        for (String method : List.of(
                "dev.turboism.sdk.cubism.model.Part#setUseOffscreen(Z)V",
                "dev.turboism.sdk.cubism.model.Part#setInvertClippingMask(Z)V",
                "dev.turboism.sdk.cubism.model.Part#setAlphaComposition(Ldev/turboism/sdk/cubism/model/AlphaComposition;)V",
                "dev.turboism.sdk.cubism.model.Part#setMultiplyColor(Ldev/turboism/sdk/cubism/model/Color;)V",
                "dev.turboism.sdk.cubism.model.Part#setScreenColor(Ldev/turboism/sdk/cubism/model/Color;)V",
                "dev.turboism.sdk.cubism.model.Part#setMaskIds(Ljava/util/List;)V",
                "dev.turboism.sdk.cubism.model.Part#setDefaultOrder(I)V",
                "dev.turboism.sdk.cubism.model.Part#setShortName(Ljava/util/Optional;)V",
                "dev.turboism.sdk.cubism.model.Part#setEditColor(Ljava/util/Optional;)V",
                "dev.turboism.sdk.cubism.model.Part#setSketch(Z)V",
                "dev.turboism.sdk.cubism.model.Drawable#setAlphaComposition(Ldev/turboism/sdk/cubism/model/AlphaComposition;)V")) {
            final Map<String, Object> row = byMethod.get(method);
            assertNotNull(row, "missing direct SDK method entry: " + method);
            assertEquals("MCP_WRITE_UNDOABLE", row.get("classification"));
            assertEquals(McpSourcePropertiesDomain.WRITE, row.get("endpoint"));
            assertEquals("source_properties_batch", row.get("operation"));
            assertEquals(cubism53Versions, strings(row.get("supportedVersions")));
        }
        final Map<String, Object> drawOrderGroupWriteRow =
                byMethod.get("dev.turboism.sdk.cubism.model.Part#setEnableDrawOrderGroup(Z)V");
        assertNotNull(
                drawOrderGroupWriteRow,
                "missing direct SDK method entry: dev.turboism.sdk.cubism.model.Part#setEnableDrawOrderGroup(Z)V");
        assertEquals("MCP_WRITE_UNDOABLE", drawOrderGroupWriteRow.get("classification"));
        assertEquals(McpSourcePropertiesDomain.WRITE, drawOrderGroupWriteRow.get("endpoint"));
        assertEquals("source_properties_batch", drawOrderGroupWriteRow.get("operation"));
        assertEquals(
                ReviewedVersions.since("5.0.00").stream().sorted().toList(),
                strings(drawOrderGroupWriteRow.get("supportedVersions")));

        assertEquals(
                "MCP_WRITE_UNDOABLE",
                byMethod.get(
                                "dev.turboism.sdk.cubism.mirror.WarpMirrorService#apply(Ldev/turboism/sdk/cubism/mirror/WarpMirrorRequest;)Ldev/turboism/sdk/cubism/mirror/WarpMirrorResult;")
                        .get("classification"));
        for (String excludedMirror : List.of(
                "dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService#activateRelation(Ldev/turboism/sdk/cubism/mirror/MirrorRelationDefinition;Ldev/turboism/sdk/cubism/mirror/MirrorRelationListener;)Ldev/turboism/sdk/plugin/Registration;",
                "dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService#updateRelation(Ldev/turboism/sdk/cubism/mirror/MirrorRelationDefinition;)V",
                "dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService#participate()Ldev/turboism/sdk/plugin/Registration;")) {
            final Map<String, Object> row = byMethod.get(excludedMirror);
            assertNotNull(row, "missing mirror exclusion entry: " + excludedMirror);
            assertEquals("EXCLUDED_WITH_REASON", row.get("classification"));
        }
    }

    @Test
    void productionToolCatalogEnforcesExactMatrixVersionScopingAndKnownBoundaries() {
        final McpToolCatalog catalog = buildProductionCatalog();
        final List<String> all21 = McpVersionMatrix.reviewedVersions();
        assertEquals(
                dev.turboism.plugin.mcp.support.ReviewedVersions.since("5.0.00").stream()
                        .sorted()
                        .toList(),
                all21);
        assertEquals("5.0.00", all21.get(0));

        final Set<String> allowUnscoped =
                Set.of(McpTransactionDomain.TRANSACTION_EXECUTE, McpCapabilitiesDomain.CAPABILITIES_READ);
        validateCatalogVersionConsistency(catalog.registrations(), allowUnscoped, Set.copyOf(all21));

        final List<String> template14 = dev.turboism.plugin.mcp.support.ReviewedVersions.since("5.1.00").stream()
                .sorted()
                .toList();
        assertEquals(14, template14.size());
        assertEquals("5.1.00", template14.get(0));
        assertEquals("5.3.05", template14.get(template14.size() - 1));
        assertEquals(all21, McpVersionMatrix.capability("cubism.editor-model.template.write"));

        // Key version boundary assertions on production tools & operations
        assertToolVersions(catalog, McpDocumentFileDomain.APPLY_MODELING_TEMPLATE, all21);
        assertToolVersions(catalog, McpReferenceTransfers.RIGGING, template14);
        for (String templateTool : List.of(
                McpModelTemplateDomain.LIST,
                McpModelTemplateDomain.CREATE,
                McpModelTemplateDomain.IMPORT,
                McpModelTemplateDomain.DELETE,
                McpModelTemplateDomain.PREVIEW,
                McpModelTemplateDomain.APPLY)) {
            assertToolVersions(catalog, templateTool, template14);
        }

        final List<String> cubism53 = List.of("5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05");
        assertToolVersions(catalog, McpReferenceDomain.ACTIVATE, cubism53);
        assertToolVersions(catalog, McpReferenceDomain.CLOSE, cubism53);
        assertToolVersions(catalog, McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, all21);

        assertOperationVersions(catalog, McpOwPreviewTools.TOOL, "get_camera_scale", List.of("5.3.05"));
        assertOperationVersions(
                catalog,
                McpOwPreviewTools.TOOL,
                "show_full_model",
                McpVersionMatrix.operationStep("ow.preview.show_full_model"));
        assertOperationVersions(
                catalog, McpOwPreviewTools.TOOL, "set_fps", McpVersionMatrix.operationStep("ow.preview.set_fps"));
        assertOperationVersions(catalog, McpOwDiagnosticsTools.TOOL, "read_render_order", cubism53);
        assertOperationVersions(
                catalog,
                McpOwModelSettingsTools.TOOL,
                "read_textures",
                McpVersionMatrix.operationStep("ow.model_settings.texture_settings"));
        assertOperationVersions(
                catalog,
                McpOwModelSettingsTools.TOOL,
                "update_textures",
                McpVersionMatrix.operationStep("ow.model_settings.texture_settings"));
        assertOperationVersions(
                catalog,
                McpOwModelSettingsTools.TOOL,
                "extend_texture_edge_color",
                McpVersionMatrix.operationStep("ow.model_settings.edge_color_extension"));
        assertOperationVersions(
                catalog,
                McpPhysicsSimulatorTools.WINDOW,
                "configure_fps",
                McpVersionMatrix.operationStep("physics.window.fps_apply"));
        assertOperationVersions(
                catalog,
                McpMotionSyncDomain.OW_PREVIEW,
                "analyzed_result",
                McpVersionMatrix.operationStep("motionsync.ow_analyzed_result"));
    }

    @Test
    void editorFileCommandAndEditorCommandServiceMatchVersionMatrix() throws Exception {
        final List<String> all21 = McpVersionMatrix.reviewedVersions();

        assertEquals(Set.copyOf(all21), EditorFileCommand.MODELING_TEMPLATE.supportedVersions());
        assertTrue(EditorFileCommand.MODELING_TEMPLATE.supports("5.0.00"));
        assertTrue(EditorFileCommand.MODELING_TEMPLATE.supports("5.0.06"));
        assertTrue(EditorFileCommand.MODELING_TEMPLATE.supports("5.1.00"));
        assertTrue(EditorFileCommand.MODELING_TEMPLATE.supports("5.3.05"));

        final Map<String, Map<String, Object>> byMethod = new LinkedHashMap<>();
        for (Map<String, Object> row : objects(ledger().get("entries"))) {
            if (row.get("sdkMethod") instanceof String method) {
                byMethod.put(method, row);
            }
        }
        for (String coreMethod : List.of(
                "dev.turboism.sdk.cubism.command.EditorCommandService#available()Ljava/util/Set;",
                "dev.turboism.sdk.cubism.command.EditorCommandService#execute(Ldev/turboism/sdk/cubism/command/EditorCommand;)Ldev/turboism/sdk/cubism/command/EditorCommandResult;",
                "dev.turboism.sdk.cubism.command.EditorCommandService#execute(Ldev/turboism/sdk/cubism/command/EditorParameterizedRequest;)Ldev/turboism/sdk/cubism/command/EditorCommandResult;",
                "dev.turboism.sdk.cubism.command.EditorCommandService#execute(Ldev/turboism/sdk/cubism/command/EditorFileCommandRequest;)Ldev/turboism/sdk/cubism/command/EditorCommandResult;")) {
            final Map<String, Object> row = byMethod.get(coreMethod);
            assertNotNull(row, "missing EditorCommandService core method: " + coreMethod);
            assertEquals(all21, strings(row.get("supportedVersions")), "Expected 21/21 for " + coreMethod);
        }
    }

    @Test
    void ledgerActiveEndpointsMatchProductionCatalogAndMatrixWithNoObfuscatedLeaks() throws Exception {
        final McpToolCatalog catalog = buildProductionCatalog();
        final Map<String, McpRegisteredTool> byName = new LinkedHashMap<>();
        for (McpRegisteredTool tool : catalog.registrations()) {
            byName.put(tool.name(), tool);
        }
        final Set<String> all21 = Set.copyOf(McpVersionMatrix.reviewedVersions());
        final List<Map<String, Object>> entries = objects(ledger().get("entries"));
        validateLedgerAgainstCatalog(entries, byName, all21);

        try (InputStream ledgerStream =
                        McpSdkCoverageGuardTest.class.getClassLoader().getResourceAsStream(RESOURCE);
                InputStream matrixStream = McpSdkCoverageGuardTest.class
                        .getClassLoader()
                        .getResourceAsStream("META-INF/turboism/mcp-version-matrix.json")) {
            assertNotNull(ledgerStream);
            assertNotNull(matrixStream);
            assertFalse(new String(ledgerStream.readAllBytes()).contains("com.live2d"));
            assertFalse(new String(matrixStream.readAllBytes()).contains("com.live2d"));
        }
    }

    @Test
    void consistencyValidatorsRejectTamperedUnscopedToolOrMismatchedVersions() {
        final Set<String> all21 = Set.copyOf(McpVersionMatrix.reviewedVersions());
        final Set<String> allowUnscoped =
                Set.of(McpTransactionDomain.TRANSACTION_EXECUTE, McpCapabilitiesDomain.CAPABILITIES_READ);
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());

        final McpRegisteredTool unscopedBusinessTool =
                syntheticTool("turboism.tampered.unscoped", McpVersionSupport.unscoped(), execution);
        assertThrows(
                AssertionError.class,
                () -> validateCatalogVersionConsistency(List.of(unscopedBusinessTool), allowUnscoped, all21));

        final McpRegisteredTool unknownVersionTool = syntheticTool(
                "turboism.tampered.unknown_version",
                McpVersionSupport.exact("tampered.capability", List.of("5.9.99")),
                execution);
        assertThrows(
                AssertionError.class,
                () -> validateCatalogVersionConsistency(List.of(unknownVersionTool), allowUnscoped, all21));

        final McpRegisteredTool templateScoped = syntheticTool(
                "turboism.tampered.template",
                McpVersionSupport.exact(
                        "cubism.editor-model.template.read",
                        dev.turboism.plugin.mcp.support.ReviewedVersions.since("5.1.00").stream()
                                .sorted()
                                .toList()),
                execution);
        final Map<String, Object> mismatchedLedgerRow = Map.of(
                "sdkMethod",
                "dev.turboism.sdk.cubism.template.ModelTemplateService#list()V",
                "classification",
                "MCP_READ",
                "endpoint",
                "turboism.tampered.template",
                "supportedVersions",
                List.of("5.0.00"));
        assertThrows(
                AssertionError.class,
                () -> validateLedgerAgainstCatalog(
                        List.of(mismatchedLedgerRow), Map.of(templateScoped.name(), templateScoped), all21));
    }

    private static McpRegisteredTool syntheticTool(
            final String name, final McpVersionSupport support, final McpExecutionBridge execution) {
        return McpRegisteredTool.typed(
                Map.of(
                        "name",
                        name,
                        "title",
                        "Tampered",
                        "description",
                        "Tampered synthetic test tool.",
                        "inputSchema",
                        Map.of("type", "object", "properties", Map.of(), "additionalProperties", false),
                        "outputSchema",
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                Map.of("ok", Map.of("type", "boolean")),
                                "required",
                                List.of("ok"),
                                "additionalProperties",
                                false),
                        "annotations",
                        Map.of("readOnlyHint", true)),
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                true,
                support,
                execution,
                args -> Map.of("ok", true));
    }

    private static McpToolCatalog buildProductionCatalog() {
        final FakeReadServices reads = new FakeReadServices();
        final McpServerLauncher.Dependencies deps = new McpServerLauncher.Dependencies(
                new CapturingLogger(),
                new MutableObjects(),
                reads.hierarchy,
                reads.selection,
                reads.read,
                reads.clipMasks,
                FakeDirectUiScheduler.immediateWithUnsupportedLater(),
                Path.of(System.getProperty("java.io.tmpdir")),
                0,
                1000);
        return McpServerLauncher.productionToolCatalog(deps);
    }

    private static void validateCatalogVersionConsistency(
            final List<McpRegisteredTool> tools, final Set<String> allowUnscoped, final Set<String> reviewedVersions) {
        assertFalse(tools.isEmpty(), "production tool catalog must not be empty");
        for (McpRegisteredTool tool : tools) {
            final McpVersionSupport support = tool.versionSupport();
            if (allowUnscoped.contains(tool.name())) {
                continue;
            }
            assertTrue(
                    support.scoped(),
                    "Business MCP tool must declare explicit McpVersionSupport.exact(...): " + tool.name());
            final List<String> toolVersions = support.supportedVersions();
            assertFalse(toolVersions.isEmpty(), "Scoped tool must support at least one version: " + tool.name());
            assertTrue(
                    reviewedVersions.containsAll(toolVersions),
                    "Scoped tool declares unreviewed version(s) for " + tool.name() + ": " + toolVersions);
            for (McpVersionSupport.OperationSupport op : support.operations()) {
                assertFalse(
                        op.supportedVersions().isEmpty(),
                        "Operation support must not be empty: " + tool.name() + "#" + op.operation());
                assertTrue(
                        toolVersions.containsAll(op.supportedVersions()),
                        "Operation " + tool.name() + "#" + op.operation()
                                + " declares versions outside parent tool supportedVersions");
            }
        }
    }

    private static final Set<String> AUDITED_SERVICE_PREFIXES = Set.of(
            "dev.turboism.sdk.cubism.command.EditorCommandService#",
            "dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService#",
            "dev.turboism.sdk.cubism.owhitarea.OwHitAreaService#",
            "dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService#",
            "dev.turboism.sdk.cubism.owmotion.OwMotionService#",
            "dev.turboism.sdk.cubism.owpreview.OwPreviewService#",
            "dev.turboism.sdk.cubism.owproject.OwProjectService#",
            "dev.turboism.sdk.cubism.owuserdata.OwUserDataService#",
            "dev.turboism.sdk.cubism.physics.PhysicsSimulatorService#",
            "dev.turboism.sdk.cubism.skinning.SkinningService#",
            "dev.turboism.sdk.cubism.motionsync.MotionSyncService#",
            "dev.turboism.sdk.cubism.template.ModelTemplateService#",
            "dev.turboism.sdk.cubism.deformpath.DeformPathService#",
            "dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService#",
            "dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService#",
            "dev.turboism.sdk.cubism.physics.PhysicsEditorService#",
            "dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService#");

    private static void validateLedgerAgainstCatalog(
            final List<Map<String, Object>> entries,
            final Map<String, McpRegisteredTool> catalogByName,
            final Set<String> reviewedVersions) {
        for (Map<String, Object> row : entries) {
            final List<String> versions = strings(row.get("supportedVersions"));
            assertTrue(
                    reviewedVersions.containsAll(versions),
                    "Ledger entry declares unreviewed version(s): " + row.get("sdkMethod") + " -> " + versions);
            final String classification = text(row.get("classification"));
            if (Set.of("EXCLUDED_WITH_REASON", "RUNTIME_UNAVAILABLE").contains(classification)) {
                continue;
            }
            if (!(row.get("endpoint") instanceof String endpoint) || !endpoint.startsWith("turboism.")) {
                continue;
            }
            final String sdkMethod = row.get("sdkMethod") instanceof String s ? s : "";
            final boolean isAuditedService = AUDITED_SERVICE_PREFIXES.stream().anyMatch(sdkMethod::startsWith);
            final McpRegisteredTool tool = catalogByName.get(endpoint);
            if (isAuditedService) {
                assertNotNull(tool, "Audited service ledger entry references unknown MCP tool endpoint: " + endpoint);
                assertFalse(versions.isEmpty(), "Audited active ledger entry must declare supportedVersions: " + row);
            }
            if (tool == null) {
                continue;
            }
            if (tool.versionSupport().scoped()) {
                assertTrue(
                        tool.versionSupport().supportedVersions().containsAll(versions),
                        "Ledger entry " + sdkMethod + " claims versions " + versions
                                + " outside tool " + endpoint + " supportedVersions "
                                + tool.versionSupport().supportedVersions());
            }
        }
    }

    private static void assertToolVersions(
            final McpToolCatalog catalog, final String toolName, final List<String> expectedVersions) {
        final McpRegisteredTool tool = catalog.registration(toolName);
        assertNotNull(tool, "Missing expected production tool: " + toolName);
        assertTrue(tool.versionSupport().scoped(), "Expected scoped tool: " + toolName);
        assertEquals(expectedVersions, tool.versionSupport().supportedVersions(), "Version mismatch for " + toolName);
    }

    private static void assertOperationVersions(
            final McpToolCatalog catalog,
            final String toolName,
            final String operation,
            final List<String> expectedVersions) {
        final McpRegisteredTool tool = catalog.registration(toolName);
        assertNotNull(tool, "Missing expected production tool: " + toolName);
        final McpVersionSupport.OperationSupport op = tool.versionSupport().operations().stream()
                .filter(candidate -> operation.equals(candidate.operation()))
                .findFirst()
                .orElse(null);
        assertNotNull(op, "Missing expected OperationSupport " + toolName + "#" + operation);
        assertEquals(
                expectedVersions,
                op.supportedVersions(),
                "Operation version mismatch for " + toolName + "#" + operation);
    }

    private static List<Class<?>> discoverRequiredOwners() {
        final URL location =
                CubismFacade.class.getProtectionDomain().getCodeSource().getLocation();
        final ClassLoader loader = CubismFacade.class.getClassLoader();
        final List<Class<?>> owners = new ArrayList<>();
        try {
            final Path root = Path.of(location.toURI());
            if (Files.isDirectory(root)) {
                final Path cubismDir = root.resolve(SDK_CUBISM_PREFIX);
                try (Stream<Path> paths = Files.walk(cubismDir)) {
                    paths.filter(Files::isRegularFile)
                            .filter(path -> path.toString().endsWith(".class"))
                            .forEach(path -> addIfPublicInterface(
                                    root.relativize(path).toString().replace('\\', '/'), loader, owners));
                }
            } else {
                try (JarFile jar = new JarFile(root.toFile())) {
                    final Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        final String name = entries.nextElement().getName();
                        if (name.startsWith(SDK_CUBISM_PREFIX) && name.endsWith(".class")) {
                            addIfPublicInterface(name, loader, owners);
                        }
                    }
                }
            }
        } catch (IOException | URISyntaxException e) {
            throw new IllegalStateException("Failed to scan dev.turboism.sdk.cubism interfaces", e);
        }
        owners.add(UserFileAccessService.class);
        owners.sort(Comparator.comparing(Class::getName));
        return List.copyOf(owners);
    }

    private static void addIfPublicInterface(
            final String resourceName, final ClassLoader loader, final List<Class<?>> owners) {
        final String className = resourceName
                .substring(0, resourceName.length() - ".class".length())
                .replace('/', '.');
        try {
            final Class<?> type = Class.forName(className, false, loader);
            if (type.isInterface() && Modifier.isPublic(type.getModifiers()) && !type.isAnnotation()) {
                owners.add(type);
            }
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Failed to load SDK interface: " + className, e);
        }
    }

    private static Map<String, ?> ledger() throws IOException {
        try (InputStream input = McpSdkCoverageGuardTest.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            assertNotNull(input, "missing MCP SDK coverage ledger");
            return Json.parseObject(input.readAllBytes());
        }
    }

    private static String methodKey(final Method method) {
        return method.getDeclaringClass().getName() + "#" + method.getName() + descriptor(method);
    }

    private static String descriptor(final Method method) {
        final StringBuilder value = new StringBuilder("(");
        for (Class<?> parameter : method.getParameterTypes()) value.append(descriptor(parameter));
        return value.append(')').append(descriptor(method.getReturnType())).toString();
    }

    private static String descriptor(final Class<?> type) {
        if (type.isArray()) return "[" + descriptor(type.getComponentType());
        if (!type.isPrimitive()) return "L" + type.getName().replace('.', '/') + ";";
        if (type == void.class) return "V";
        if (type == boolean.class) return "Z";
        if (type == byte.class) return "B";
        if (type == char.class) return "C";
        if (type == short.class) return "S";
        if (type == int.class) return "I";
        if (type == long.class) return "J";
        if (type == float.class) return "F";
        if (type == double.class) return "D";
        throw new IllegalArgumentException("unsupported primitive: " + type);
    }

    private static int integer(final Object value) {
        if (!(value instanceof Number number)) throw new AssertionError("expected number: " + value);
        return number.intValue();
    }

    private static boolean flag(final Object value) {
        if (!(value instanceof Boolean result)) throw new AssertionError("expected boolean: " + value);
        return result;
    }

    private static String text(final Object value) {
        if (!(value instanceof String result)) throw new AssertionError("expected string: " + value);
        return result;
    }

    private static List<String> strings(final Object value) {
        if (!(value instanceof List<?> values)) throw new AssertionError("expected array: " + value);
        return values.stream().map(McpSdkCoverageGuardTest::text).toList();
    }

    private static List<Map<String, Object>> objects(final Object value) {
        if (!(value instanceof List<?> values)) throw new AssertionError("expected array: " + value);
        final ArrayList<Map<String, Object>> result = new ArrayList<>();
        for (Object item : values) {
            if (!(item instanceof Map<?, ?> raw)) throw new AssertionError("expected object: " + item);
            final LinkedHashMap<String, Object> row = new LinkedHashMap<>();
            raw.forEach((key, member) -> row.put((String) key, member));
            result.add(row);
        }
        return List.copyOf(result);
    }
}
