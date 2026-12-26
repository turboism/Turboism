package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.ui.UserFileAccessService;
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
                        Map.entry(McpDrawableDomain.WRITE, Set.of("create", "create_with_source_geometry", "remove")),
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
                                        "rebind_artmesh_texture_input")),
                        Map.entry(
                                McpAutoYureDomain.APPLY,
                                Set.of(McpAutoYureDomain.OP_APPLY_BINDING, McpAutoYureDomain.OP_REMOVE_BINDING)),
                        Map.entry(McpMirrorDomain.WARP, Set.of(McpMirrorDomain.OP_WARP_MIRROR)),
                        Map.entry(
                                McpMirrorDomain.APPLY,
                                Set.of(McpMirrorDomain.OP_DUPLICATE_MIRRORED, McpMirrorDomain.OP_SYNC_NOW)),
                        Map.entry(McpEffectParameterGroupsDomain.APPLY, Set.of("replace")),
                        Map.entry(McpMotionSyncDomain.APPLY, Set.of("replace")),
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
                                Set.of(McpAutoFaceDomain.OP_GENERATE_DEFORMERS, McpAutoFaceDomain.OP_GENERATE_MOTION)),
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
                                        McpDeformerLifecycleDomain.OP_ORIGINAL_SHAPE_DELETE)),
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
                        Map.entry(McpShapeCopyPasteTools.TOOL_CONSTRAINT_PASTE, Set.of("constraint_paste")));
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
                        Set.of(McpParameterControllerDomain.OP_PREVIEW_BAKE),
                        McpMotionSyncDomain.APPLY,
                        Set.of("bake"),
                        McpAnimationDomain.BAKE,
                        Set.of("animation_physics_bake"));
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
                        Map.ofEntries(
                                        Map.entry(McpKeyformWriteDomain.WRITE, "ordinary_stored_batch"),
                                        Map.entry(McpMaskDomain.WRITE, "clip_mask_batch"),
                                        Map.entry(McpSourcePropertiesDomain.WRITE, "source_properties_batch"),
                                        Map.entry(McpImageBindingDomain.BIND, "existing_model_image_binding"),
                                        Map.entry(McpParameterStructureDomain.APPLY, "parameter_structure_batch"),
                                        Map.entry(McpMeshCreationDomain.CREATE, "source_mesh_creation_batch"),
                                        Map.entry(McpBindingInitializationDomain.APPLY, "initialize_ordinary_grid"),
                                        Map.entry(McpBlendShapeDomain.APPLY, "blend_shape_operations"),
                                        Map.entry(
                                                McpParameterInterpolationDomain.APPLY,
                                                "parameter_interpolation_operations"),
                                        Map.entry(McpArtMeshGeometryDomain.AUTO_MESH, "auto_mesh_batch"))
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
                assertEquals(McpImageRegistrationDomain.START, row.get("endpoint"));
                assertEquals("authorized_png_registration", row.get("operation"));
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
            assertEquals("MCP_TRANSACTION_CONTROL", row.get("classification"));
            assertEquals(McpSourcePropertiesDomain.WRITE, row.get("endpoint"));
            assertEquals("source_properties_batch", row.get("operation"));
            assertEquals(cubism53Versions, strings(row.get("supportedVersions")));
        }
        final Map<String, Object> drawOrderGroupWriteRow =
                byMethod.get("dev.turboism.sdk.cubism.model.Part#setEnableDrawOrderGroup(Z)V");
        assertNotNull(
                drawOrderGroupWriteRow,
                "missing direct SDK method entry: dev.turboism.sdk.cubism.model.Part#setEnableDrawOrderGroup(Z)V");
        assertEquals("MCP_TRANSACTION_CONTROL", drawOrderGroupWriteRow.get("classification"));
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
