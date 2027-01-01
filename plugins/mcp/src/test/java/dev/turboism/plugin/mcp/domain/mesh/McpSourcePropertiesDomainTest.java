package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.deformer.McpSourcePropertiesDomain;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.NativeLabelColorState;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.appearance.PaletteEntryState;
import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.sdk.ui.appearance.model.DeformerAppearance;
import dev.turboism.sdk.ui.appearance.model.DrawableAppearance;
import dev.turboism.sdk.ui.appearance.model.ParameterAppearance;
import dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance;
import dev.turboism.sdk.ui.appearance.model.PartAppearance;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpSourcePropertiesDomainTest {
    @Test
    void requiresStandaloneConsentForApplicationWideBezierMode() {
        var f = new Fixture();
        var target =
                Map.of("kind", "warp_deformer", "objectId", "warp", "properties", Map.of("bezierEditType", "SMOOTH_1"));
        assertEquals(false, f.write(Map.of("targets", List.of(target))).get("ok"));
        assertEquals(
                false,
                f.write(Map.of("targets", List.of(target, target), "confirmGlobalSetting", true))
                        .get("ok"));
        assertEquals(WarpDeformer.BezierEditType.KEEP_RELATION, f.mode);
        var result = f.write(Map.of("targets", List.of(target), "confirmGlobalSetting", true));
        assertEquals("NOT_REQUIRED", result.get("transactionOutcome"), result.toString());
        assertEquals(WarpDeformer.BezierEditType.SMOOTH_1, f.mode);
    }

    @Test
    void editsIndependentInspectorFieldsWithoutReplacingUnrelatedFormValues() {
        var f = new Fixture();
        var result = f.write(Map.of(
                "targets",
                List.of(
                        Map.of(
                                "kind",
                                "rotation_deformer",
                                "objectId",
                                "rotation",
                                "properties",
                                Map.of("angle", 30, "baseAngle", 12, "scale", 1.5)),
                        Map.of(
                                "kind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "properties",
                                Map.of("bezierColumns", 3)))));
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(new RotationDeformerForm(30, 4, 5, 1.5f, true, false), f.entities.get("rotation").form);
        var rotation = (Map<?, ?>) f.read("rotation_deformer", "rotation").get("properties");
        assertEquals(12f, ((Number) rotation.get("baseAngle")).floatValue());
        var warp = (Map<?, ?>) f.read("warp_deformer", "warp").get("properties");
        assertEquals(3, warp.get("bezierColumns"));
        assertEquals(2, warp.get("bezierRows"));
        assertEquals(
                false,
                f.write(Map.of(
                                "targets",
                                List.of(Map.of(
                                        "kind",
                                        "warp_deformer",
                                        "objectId",
                                        "warp",
                                        "properties",
                                        Map.of("angle", 30)))))
                        .get("ok"));
    }

    @Test
    void readsAndWritesExtendedArtMeshAndDeformerPropertiesInSingleTransaction() {
        var f = new Fixture();
        var single = f.read("art_mesh", "mesh");
        assertEquals(true, single.get("ok"), single.toString());
        assertEquals(500, ((Map<?, ?>) single.get("properties")).get("drawOrder"));
        assertFalse(single.containsKey("objects"));

        var batchRead = f.call(
                McpSourcePropertiesDomain.READ,
                Map.of(
                        "targets",
                        List.of(
                                Map.of("kind", "art_mesh", "objectId", "mesh"),
                                Map.of("kind", "warp_deformer", "objectId", "warp"),
                                Map.of("kind", "rotation_deformer", "objectId", "rotation"))));
        assertEquals(true, batchRead.get("ok"), batchRead.toString());
        assertEquals(3, ((List<?>) batchRead.get("objects")).size());

        var write = f.write(Map.of(
                "targets",
                List.of(
                        Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "mesh",
                                "properties",
                                Map.of(
                                        "visible",
                                        false,
                                        "culling",
                                        true,
                                        "opacity",
                                        0.5,
                                        "drawOrder",
                                        750,
                                        "invertedMask",
                                        true,
                                        "colorComposition",
                                        "ADD",
                                        "multiplyColor",
                                        Map.of("red", 0.9, "green", 0.8, "blue", 0.7, "alpha", 1.0))),
                        Map.of(
                                "kind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "properties",
                                Map.of("locked", true, "opacity", 0.25)))));
        assertEquals(true, write.get("ok"), write.toString());
        assertEquals(2, write.get("appliedCount"));
        assertEquals(1, f.transactions);

        var mesh = f.entities.get("mesh");
        assertFalse(mesh.visible);
        assertTrue(mesh.culling);
        assertEquals(0.5F, mesh.opacity, 1e-5F);
        assertEquals(750, mesh.drawOrder);
        assertTrue(mesh.invertedMask);
        assertEquals(ColorComposition.ADD, mesh.colorComposition);
        assertEquals(0.9F, mesh.multiplyColor.red(), 1e-5F);

        var warp = f.entities.get("warp");
        assertTrue(warp.locked);
        assertEquals(0.25F, warp.opacity, 1e-5F);
    }

    @Test
    void writesNameAndInspectorIdForArtMeshDeformerAndPartInOneTransaction() {
        var f = new Fixture();
        var write = f.write(Map.of(
                "targets",
                List.of(
                        Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "mesh",
                                "properties",
                                Map.of("name", "Left Eye", "id", "ArtMesh_LeftEye")),
                        Map.of(
                                "kind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "properties",
                                Map.of("name", "Left Arm Warp", "id", "D_LeftArm")),
                        Map.of(
                                "kind",
                                "part",
                                "objectId",
                                "part1",
                                "properties",
                                Map.of("name", "Arm Part", "id", "Part_Arm")))));
        assertEquals(true, write.get("ok"), write.toString());
        assertEquals(3, write.get("appliedCount"));
        assertEquals(1, f.transactions);

        assertEquals("Left Eye", f.entities.get("ArtMesh_LeftEye").name);
        assertEquals("Left Arm Warp", f.entities.get("D_LeftArm").name);
        assertEquals("Arm Part", f.entities.get("Part_Arm").name);

        var read = f.read("art_mesh", "ArtMesh_LeftEye");
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals("Left Eye", ((Map<?, ?>) read.get("properties")).get("name"));
    }

    @Test
    void readsAndWritesPart53CompositingFlagsAndRollsBackWhenUnsupported() {
        var f = new Fixture();
        var before = (Map<?, ?>) f.read("part", "part1").get("properties");
        assertEquals(false, before.get("useOffscreen"));
        assertEquals(false, before.get("invertClippingMask"));
        assertEquals(false, before.get("enableDrawOrderGroup"));

        var write = f.write(Map.of(
                "targets",
                List.of(Map.of(
                        "kind",
                        "part",
                        "objectId",
                        "part1",
                        "properties",
                        Map.of("useOffscreen", true, "invertClippingMask", true, "enableDrawOrderGroup", true)))));
        assertEquals(true, write.get("ok"), write.toString());
        assertEquals(1, write.get("appliedCount"));
        assertEquals(1, f.transactions);

        var after = (Map<?, ?>) f.read("part", "part1").get("properties");
        assertEquals(true, after.get("useOffscreen"));
        assertEquals(true, after.get("invertClippingMask"));
        assertEquals(true, after.get("enableDrawOrderGroup"));

        f.part53Supported = false;
        var pre53Read = (Map<?, ?>) f.read("part", "part1").get("properties");
        assertFalse(pre53Read.containsKey("useOffscreen"));
        assertFalse(pre53Read.containsKey("invertClippingMask"));
        assertFalse(pre53Read.containsKey("enableDrawOrderGroup"));

        var pre53Write = f.write(Map.of(
                "targets",
                List.of(Map.of(
                        "kind",
                        "part",
                        "objectId",
                        "part1",
                        "properties",
                        Map.of("visible", false, "useOffscreen", false)))));
        assertEquals(false, pre53Write.get("ok"));
        assertEquals("ROLLED_BACK", pre53Write.get("transactionOutcome"));
        assertTrue(f.entities.get("part1").visible, "visible change must roll back when 5.3 setter is unsupported");
    }

    @Test
    void readsAndWritesPart53ExtendedCompositingAndMetadataInOneTransaction() {
        var f = new Fixture();
        var write = f.write(Map.of(
                "targets",
                List.of(Map.of(
                        "kind",
                        "part",
                        "objectId",
                        "part1",
                        "properties",
                        Map.of(
                                "alphaComposition",
                                "ATOP",
                                "multiplyColor",
                                Map.of("red", 0.8, "green", 0.7, "blue", 0.6, "alpha", 1.0),
                                "screenColor",
                                Map.of("red", 0.1, "green", 0.2, "blue", 0.3, "alpha", 1.0),
                                "maskIds",
                                List.of("mesh"),
                                "defaultOrder",
                                42,
                                "shortName",
                                "P1",
                                "editColor",
                                Map.of("red", 0.5, "green", 0.25, "blue", 0.75, "alpha", 1.0),
                                "sketch",
                                true)))));
        assertEquals(true, write.get("ok"), write.toString());
        assertEquals(1, write.get("appliedCount"));
        assertEquals(1, f.transactions);

        var props = (Map<?, ?>) f.read("part", "part1").get("properties");
        assertEquals("ATOP", props.get("alphaComposition"));
        assertEquals(List.of("mesh"), props.get("maskIds"));
        assertEquals(42, props.get("defaultOrder"));
        assertEquals("P1", props.get("shortName"));
        assertEquals(true, props.get("sketch"));
        assertEquals(0.8, ((Number) ((Map<?, ?>) props.get("multiplyColor")).get("red")).doubleValue(), 1e-5);
        assertEquals(0.2, ((Number) ((Map<?, ?>) props.get("screenColor")).get("green")).doubleValue(), 1e-5);
        assertEquals(0.5, ((Number) ((Map<?, ?>) props.get("editColor")).get("red")).doubleValue(), 1e-5);

        var unknownMask = f.write(Map.of(
                "targets",
                List.of(Map.of(
                        "kind",
                        "part",
                        "objectId",
                        "part1",
                        "properties",
                        Map.of("maskIds", List.of("missing_mesh"))))));
        assertEquals(false, unknownMask.get("ok"));
        assertEquals("NOT_FOUND", unknownMask.get("error"));
        assertEquals(1, f.transactions, "preflight failure must not open a transaction");

        f.part53Supported = false;
        var pre53Read = (Map<?, ?>) f.read("part", "part1").get("properties");
        assertFalse(pre53Read.containsKey("alphaComposition"));
        assertFalse(pre53Read.containsKey("maskIds"));
        assertFalse(pre53Read.containsKey("multiplyColor"));
        assertFalse(pre53Read.containsKey("screenColor"));

        var pre53Alpha = f.write(Map.of(
                "targets",
                List.of(Map.of(
                        "kind",
                        "part",
                        "objectId",
                        "part1",
                        "properties",
                        Map.of("sketch", false, "alphaComposition", "OUT")))));
        assertEquals(false, pre53Alpha.get("ok"));
        assertEquals("ROLLED_BACK", pre53Alpha.get("transactionOutcome"));
        assertTrue(f.entities.get("part1").sketch, "sketch must roll back when 5.3 setter fails");
    }

    @Test
    void writesArtMeshAlphaCompositionAndRejectsUnknownOrPre53() {
        var f = new Fixture();
        var write = f.write(Map.of(
                "targets",
                List.of(Map.of(
                        "kind",
                        "art_mesh",
                        "objectId",
                        "mesh",
                        "properties",
                        Map.of("alphaComposition", "CONJOINT")))));
        assertEquals(true, write.get("ok"), write.toString());
        assertEquals(AlphaComposition.CONJOINT, f.entities.get("mesh").alphaComposition);

        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> f.write(Map.of(
                        "targets",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "mesh",
                                "properties",
                                Map.of("alphaComposition", "UNKNOWN"))))));

        f.part53Supported = false;
        var pre53 = f.write(Map.of(
                "targets",
                List.of(Map.of(
                        "kind",
                        "art_mesh",
                        "objectId",
                        "mesh",
                        "properties",
                        Map.of("visible", false, "alphaComposition", "OVER")))));
        assertEquals(false, pre53.get("ok"));
        assertEquals("ROLLED_BACK", pre53.get("transactionOutcome"));
        assertTrue(f.entities.get("mesh").visible);
    }

    @Test
    void rejectsOutOfRangeOpacityDrawOrderAndCrossTypePropertiesWithRollback() {
        var f = new Fixture();
        assertThrows(
                IllegalArgumentException.class,
                () -> f.write(Map.of(
                        "targets",
                        List.of(Map.of(
                                "kind", "art_mesh", "objectId", "mesh", "properties", Map.of("opacity", 1.5))))));

        var crossType = f.write(Map.of(
                "targets",
                List.of(
                        Map.of("kind", "art_mesh", "objectId", "mesh", "properties", Map.of("visible", false)),
                        Map.of("kind", "warp_deformer", "objectId", "warp", "properties", Map.of("drawOrder", 600)))));
        assertEquals(false, crossType.get("ok"));
        assertEquals("ROLLED_BACK", crossType.get("transactionOutcome"));
        assertTrue(f.entities.get("mesh").visible, "first target must roll back when second fails");
    }

    @Test
    void rejectsStaleDocumentScope() {
        var f = new Fixture();
        var out = f.readWithArgs(Map.of("documentId", "wrong", "kind", "art_mesh", "objectId", "mesh"));
        assertEquals(false, out.get("ok"));
        assertEquals("STALE_STATE", out.get("error"));
    }

    @Test
    void readsAndWritesNativeLabelColorsAndOptionalTextColorsAcrossPalettes() {
        var f = new Fixture();
        var write = f.write(Map.of(
                "targets",
                List.of(
                        Map.of(
                                "kind",
                                "parameter_group",
                                "objectId",
                                "group1",
                                "properties",
                                Map.of("labelColor", "purple", "labelTextColor", "#FFE082")),
                        Map.of(
                                "kind",
                                "part",
                                "objectId",
                                "part1",
                                "properties",
                                Map.of("labelColor", "#2E7D32", "labelTextColor", "yellow")),
                        Map.of(
                                "kind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "properties",
                                Map.of("labelColor", Map.of("type", "preset", "preset", "blue"))),
                        Map.of(
                                "kind",
                                "parameter",
                                "objectId",
                                "param1",
                                "properties",
                                Map.of("labelTextColor", "orange")))));
        assertEquals(true, write.get("ok"), write.toString());
        assertEquals(4, write.get("appliedCount"));
        assertEquals(1, f.transactions);

        var groupRead = f.read("parameter_group", "group1");
        assertEquals(true, groupRead.get("ok"), groupRead.toString());
        var groupProps = (Map<?, ?>) groupRead.get("properties");
        var groupBg = (Map<?, ?>) groupProps.get("labelColor");
        var groupText = (Map<?, ?>) groupProps.get("labelTextColor");
        assertEquals("preset", groupBg.get("type"));
        assertEquals("purple", groupBg.get("preset"));
        assertEquals(true, groupText.get("overridden"));
        assertEquals("#FFE082", groupText.get("hex"));

        var paramRead = f.read("parameter", "param1");
        assertEquals(true, paramRead.get("ok"), paramRead.toString());
        var paramProps = (Map<?, ?>) paramRead.get("properties");
        assertEquals("Obj", paramProps.get("name"));
        var paramText = (Map<?, ?>) paramProps.get("labelTextColor");
        assertEquals(true, paramText.get("overridden"));
        assertEquals("#FF9800", paramText.get("hex"));

        // Pure text-color update skips native Undo transaction and closes the prior registration.
        var textOnly = f.write(Map.of(
                "targets",
                List.of(Map.of(
                        "kind",
                        "parameter_group",
                        "objectId",
                        "group1",
                        "properties",
                        Map.of("labelTextColor", "none")))));
        assertEquals(true, textOnly.get("ok"), textOnly.toString());
        assertEquals("NOT_REQUIRED", textOnly.get("transactionOutcome"));
        assertEquals(1, f.transactions);
        assertEquals(1, f.entities.get("group1").closedTextRegistrations);
        assertFalse(f.entities.get("group1").textColor.isPresent());

        // Individual parameters reject native labelColor.
        var badParam = f.write(Map.of(
                "targets",
                List.of(Map.of("kind", "parameter", "objectId", "param1", "properties", Map.of("labelColor", "red")))));
        assertEquals(false, badParam.get("ok"), badParam.toString());
        assertEquals("INVALID_ARGUMENT", badParam.get("error"));
    }

    @Test
    void appliesShadowAndLowerEyeHighlightInOneBatch() {
        var f = new Fixture();
        f.entities.put("IrisShadow", new Entity());
        f.entities.put("LowerEyeLight", new Entity());
        var result = f.write(Map.of(
                "targets",
                List.of(
                        Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "IrisShadow",
                                "properties",
                                Map.of("colorComposition", "MULTIPLY")),
                        Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "LowerEyeLight",
                                "properties",
                                Map.of("colorComposition", "ADD")))));
        assertEquals(true, result.get("ok"), result::toString);
        assertEquals(1, f.transactions);
        assertEquals(ColorComposition.MULTIPLY, f.entities.get("IrisShadow").colorComposition);
        assertEquals(ColorComposition.ADD, f.entities.get("LowerEyeLight").colorComposition);
        assertEquals(ColorComposition.NORMAL, f.entities.get("mesh").colorComposition);
    }

    private static final class Entity {
        RotationDeformerForm form = new RotationDeformerForm(0, 4, 5, 1, true, false);
        float base;
        WarpDeformer.BezierGrid bezier = new WarpDeformer.BezierGrid(2, 2, 2);
        String name = "Obj";
        boolean visible = true;
        boolean locked = false;
        boolean culling = false;
        boolean invertedMask = false;
        boolean useOffscreen = false;
        boolean invertClippingMask = false;
        boolean enableDrawOrderGroup = false;
        float opacity = 1.0F;
        int drawOrder = 500;
        BlendMode blendMode = BlendMode.NORMAL;
        ColorComposition colorComposition = ColorComposition.NORMAL;
        Color multiplyColor = new Color(1.0F, 1.0F, 1.0F, 1.0F);
        Color screenColor = new Color(0.0F, 0.0F, 0.0F, 1.0F);
        AlphaComposition alphaComposition = AlphaComposition.OVER;
        List<ArtMeshId> maskIds = List.of();
        int defaultOrder = 0;
        Optional<String> shortName = Optional.empty();
        Optional<Color> editColor = Optional.empty();
        boolean sketch = false;
        NativeLabelColor labelColor = new NativeLabelColor.Default();
        Optional<UiColor> textColor = Optional.empty();
        int closedTextRegistrations = 0;

        Entity copy() {
            var e = new Entity();
            e.form = form;
            e.base = base;
            e.bezier = bezier;
            e.name = name;
            e.visible = visible;
            e.locked = locked;
            e.culling = culling;
            e.invertedMask = invertedMask;
            e.useOffscreen = useOffscreen;
            e.invertClippingMask = invertClippingMask;
            e.enableDrawOrderGroup = enableDrawOrderGroup;
            e.opacity = opacity;
            e.drawOrder = drawOrder;
            e.blendMode = blendMode;
            e.colorComposition = colorComposition;
            e.multiplyColor = multiplyColor;
            e.screenColor = screenColor;
            e.alphaComposition = alphaComposition;
            e.maskIds = maskIds;
            e.defaultOrder = defaultOrder;
            e.shortName = shortName;
            e.editColor = editColor;
            e.sketch = sketch;
            e.labelColor = labelColor;
            e.textColor = textColor;
            e.closedTextRegistrations = closedTextRegistrations;
            return e;
        }
    }

    private static final class Fixture {
        WarpDeformer.BezierEditType mode = WarpDeformer.BezierEditType.KEEP_RELATION;
        boolean part53Supported = true;
        long revision = 1;
        int transactions;
        final Map<String, Entity> entities = new LinkedHashMap<>();

        final CubismModel model = proxy(CubismModel.class, (name, a) -> switch (name) {
            case "drawables" ->
                proxy(Drawables.class, (m, v) -> switch (m) {
                    case "find" -> handle(((ArtMeshId) v[0]).value(), Drawable.class);
                    case "all" -> List.of(handle("mesh", Drawable.class));
                    default -> throw new AssertionError(m);
                });
            case "deformers" ->
                proxy(Deformers.class, (m, v) -> {
                    if (!m.equals("find")) throw new AssertionError(m);
                    String id = ((DeformerId) v[0]).value();
                    return id.equals("warp")
                            ? (Object) handle(id, WarpDeformer.class)
                            : handle(id, RotationDeformer.class);
                });
            case "parts" ->
                proxy(Parts.class, (m, v) -> {
                    if (!m.equals("find")) throw new AssertionError(m);
                    return handle(((PartId) v[0]).value(), Part.class);
                });
            case "parameterGroups" ->
                proxy(ParameterGroups.class, (m, v) -> {
                    if (!m.equals("find")) throw new AssertionError(m);
                    return handle(((ParameterGroupId) v[0]).value(), ParameterGroup.class);
                });
            case "parameters" ->
                proxy(Parameters.class, (m, v) -> {
                    if (!m.equals("find")) throw new AssertionError(m);
                    return handle(((ParameterId) v[0]).value(), Parameter.class);
                });
            default -> throw new AssertionError("Unexpected model call: " + name);
        });

        public final AuthoringTransactionService service = new AuthoringTransactionService() {
            public <T> AuthoringTransactionResult<T> execute(
                    AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                transactions++;
                var original = new LinkedHashMap<String, Entity>();
                entities.forEach((k, v) -> original.put(k, v.copy()));
                var start = history();
                T value;
                try {
                    value = work.run();
                } catch (Exception failure) {
                    var r = new AuthoringTransactionReceipt("tx", options.label(), start, history(), Optional.empty());
                    entities.clear();
                    entities.putAll(original);
                    return AuthoringTransactionResult.rolledBack(r, failure.getMessage());
                }
                revision++;
                var r = new AuthoringTransactionReceipt("tx", options.label(), start, history(), Optional.of("entry"));
                return AuthoringTransactionResult.committed(value, r);
            }
        };

        final CubismFacade facade = proxy(CubismFacade.class, (name, a) -> {
            if (name.equals("authoringTransactions")) return service;
            throw new AssertionError(name);
        });

        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        final McpToolCatalog tools = new McpSourcePropertiesDomain(
                        facade,
                        execution,
                        new McpAuthoringSnapshotStore(),
                        () -> new McpStoredAuthoringDomain.Context(model, binding()))
                .tools();

        Fixture() {
            entities.put("mesh", new Entity());
            entities.put("warp", new Entity());
            entities.put("rotation", new Entity());
            entities.put("part1", new Entity());
            entities.put("group1", new Entity());
            entities.put("param1", new Entity());
        }

        private PaletteEntry paletteEntry(final String id) {
            return new PaletteEntry() {
                @Override
                public Registration overrideFontSize(final float points) {
                    return () -> {};
                }

                @Override
                public Registration overrideBold(final boolean bold) {
                    return () -> {};
                }

                @Override
                public Registration overrideItalic(final boolean italic) {
                    return () -> {};
                }

                @Override
                public Registration overrideTextColor(final UiColor color) {
                    entities.get(id).textColor = Optional.of(color);
                    return () -> {
                        final var e = entities.get(id);
                        e.closedTextRegistrations++;
                        e.textColor = Optional.empty();
                    };
                }

                @Override
                public Registration overrideBackgroundColor(final UiColor color) {
                    return () -> {};
                }

                @Override
                public PaletteEntryState resolved() {
                    return new PaletteEntryState(
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            entities.get(id).textColor,
                            Optional.empty());
                }

                @Override
                public Optional<PaletteEntryState> actual() {
                    return Optional.of(resolved());
                }
            };
        }

        private Object appearance(final String id, final Class<?> type) {
            final Optional<PaletteEntry> entry = Optional.of(paletteEntry(id));
            if (type == Drawable.class) {
                return new DrawableAppearance() {
                    @Override
                    public Optional<PaletteEntry> partPaletteEntry() {
                        return entry;
                    }

                    @Override
                    public Optional<PaletteEntry> deformerPaletteEntry() {
                        return entry;
                    }

                    @Override
                    public Optional<NativeLabelColorState> nativeLabelColor() {
                        return Optional.of(new NativeLabelColorState(entities.get(id).labelColor, Optional.empty()));
                    }

                    @Override
                    public void setNativeLabelColor(final NativeLabelColor color) {
                        entities.get(id).labelColor = color;
                    }
                };
            }
            if (type == WarpDeformer.class || type == RotationDeformer.class) {
                return new DeformerAppearance() {
                    @Override
                    public Optional<PaletteEntry> partPaletteEntry() {
                        return entry;
                    }

                    @Override
                    public Optional<PaletteEntry> deformerPaletteEntry() {
                        return entry;
                    }

                    @Override
                    public Optional<NativeLabelColorState> nativeLabelColor() {
                        return Optional.of(new NativeLabelColorState(entities.get(id).labelColor, Optional.empty()));
                    }

                    @Override
                    public void setNativeLabelColor(final NativeLabelColor color) {
                        entities.get(id).labelColor = color;
                    }
                };
            }
            if (type == Part.class) {
                return new PartAppearance() {
                    @Override
                    public Optional<PaletteEntry> partPaletteEntry() {
                        return entry;
                    }

                    @Override
                    public Optional<NativeLabelColorState> nativeLabelColor() {
                        return Optional.of(new NativeLabelColorState(entities.get(id).labelColor, Optional.empty()));
                    }

                    @Override
                    public void setNativeLabelColor(final NativeLabelColor color) {
                        entities.get(id).labelColor = color;
                    }
                };
            }
            if (type == ParameterGroup.class) {
                return new ParameterGroupAppearance() {
                    @Override
                    public Optional<PaletteEntry> parameterPaletteEntry() {
                        return entry;
                    }

                    @Override
                    public Optional<NativeLabelColorState> nativeLabelColor() {
                        return Optional.of(new NativeLabelColorState(entities.get(id).labelColor, Optional.empty()));
                    }

                    @Override
                    public void setNativeLabelColor(final NativeLabelColor color) {
                        entities.get(id).labelColor = color;
                    }
                };
            }
            return (ParameterAppearance) () -> entry;
        }

        <T> T handle(String id, Class<T> type) {
            if (!entities.containsKey(id)) throw new NoSuchElementException();
            return proxy(type, (name, a) -> {
                var e = entities.get(id);
                return switch (name) {
                    case "id" -> type == Drawable.class ? new ArtMeshId(id) : new PartId(id);
                    case "parentPartId", "parentDeformerId" -> Optional.empty();
                    case "form" -> e.form;
                    case "baseAngle" -> e.base;
                    case "replaceForm" -> e.form = (RotationDeformerForm) a[0];
                    case "setBaseAngle" -> e.base = (float) a[0];
                    case "grid" -> throw new UnsupportedOperationException();
                    case "globalBezierEditType" -> mode;
                    case "setGlobalBezierEditType" -> mode = (WarpDeformer.BezierEditType) a[0];
                    case "bezierGrid" -> Optional.of(e.bezier).filter(g -> a[0].equals(g.level()));
                    case "replaceBezierGrid" -> e.bezier = (WarpDeformer.BezierGrid) a[0];
                    case "name" ->
                        type == ParameterGroup.class || type == Parameter.class ? Optional.of(e.name) : e.name;
                    case "ui" -> appearance(id, type);
                    case "visible" -> e.visible;
                    case "locked" -> e.locked;
                    case "culling" -> e.culling;
                    case "invertedMask" -> e.invertedMask;
                    case "useOffscreen" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        yield e.useOffscreen;
                    }
                    case "invertClippingMask" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        yield e.invertClippingMask;
                    }
                    case "enableDrawOrderGroup" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        yield e.enableDrawOrderGroup;
                    }
                    case "alphaComposition" -> {
                        if (!part53Supported) yield AlphaComposition.UNKNOWN;
                        yield e.alphaComposition;
                    }
                    case "maskIds" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        yield e.maskIds;
                    }
                    case "defaultOrder" -> e.defaultOrder;
                    case "shortName" -> e.shortName;
                    case "editColor" -> e.editColor;
                    case "sketch" -> e.sketch;
                    case "getOpacity" -> e.opacity;
                    case "drawOrder" -> e.drawOrder;
                    case "blendMode" -> e.blendMode;
                    case "multiplyColor" -> {
                        if (type == Part.class && !part53Supported)
                            throw new UnsupportedOperationException("Cubism 5.3+ required");
                        yield e.multiplyColor;
                    }
                    case "screenColor" -> {
                        if (type == Part.class && !part53Supported)
                            throw new UnsupportedOperationException("Cubism 5.3+ required");
                        yield e.screenColor;
                    }
                    case "setName" -> {
                        e.name = (String) a[0];
                        yield null;
                    }
                    case "setId" -> {
                        final String nextId = a[0] instanceof String s
                                ? s
                                : a[0] instanceof DeformerId d
                                        ? d.value()
                                        : a[0] instanceof PartId p ? p.value() : String.valueOf(a[0]);
                        entities.remove(id);
                        entities.put(nextId, e);
                        yield null;
                    }
                    case "setVisible" -> {
                        e.visible = (Boolean) a[0];
                        yield null;
                    }
                    case "setLocked" -> {
                        e.locked = (Boolean) a[0];
                        yield null;
                    }
                    case "setCulling" -> {
                        e.culling = (Boolean) a[0];
                        yield null;
                    }
                    case "setInvertedMask" -> {
                        e.invertedMask = (Boolean) a[0];
                        yield null;
                    }
                    case "setUseOffscreen" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        e.useOffscreen = (Boolean) a[0];
                        yield null;
                    }
                    case "setInvertClippingMask" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        e.invertClippingMask = (Boolean) a[0];
                        yield null;
                    }
                    case "setEnableDrawOrderGroup" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        e.enableDrawOrderGroup = (Boolean) a[0];
                        yield null;
                    }
                    case "setAlphaComposition" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        e.alphaComposition = (AlphaComposition) a[0];
                        yield null;
                    }
                    case "setMaskIds" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        @SuppressWarnings("unchecked")
                        final List<ArtMeshId> masks = (List<ArtMeshId>) a[0];
                        e.maskIds = List.copyOf(masks);
                        yield null;
                    }
                    case "setDefaultOrder" -> {
                        e.defaultOrder = (Integer) a[0];
                        yield null;
                    }
                    case "setShortName" -> {
                        @SuppressWarnings("unchecked")
                        final Optional<String> sn = (Optional<String>) a[0];
                        e.shortName = sn;
                        yield null;
                    }
                    case "setEditColor" -> {
                        @SuppressWarnings("unchecked")
                        final Optional<Color> ec = (Optional<Color>) a[0];
                        e.editColor = ec;
                        yield null;
                    }
                    case "setSketch" -> {
                        e.sketch = (Boolean) a[0];
                        yield null;
                    }
                    case "setOpacity" -> {
                        e.opacity = (Float) a[0];
                        yield null;
                    }
                    case "setDrawOrder" -> {
                        e.drawOrder = (Integer) a[0];
                        yield null;
                    }
                    case "setColorComposition" -> {
                        e.colorComposition = (ColorComposition) a[0];
                        yield null;
                    }
                    case "setMultiplyColor" -> {
                        if (type == Part.class && !part53Supported)
                            throw new UnsupportedOperationException("Cubism 5.3+ required");
                        e.multiplyColor = (Color) a[0];
                        yield null;
                    }
                    case "setScreenColor" -> {
                        if (type == Part.class && !part53Supported)
                            throw new UnsupportedOperationException("Cubism 5.3+ required");
                        e.screenColor = (Color) a[0];
                        yield null;
                    }
                    default -> throw new AssertionError("Unexpected SDK call: " + name);
                };
            });
        }

        public Map<String, Object> binding() {
            return Map.of(
                    "documentId",
                    "doc",
                    "modelId",
                    "model",
                    "historyGeneration",
                    1L,
                    "historyRevision",
                    revision,
                    "historyDocumentBinding",
                    "hd",
                    "historyManagerBinding",
                    "hm");
        }

        HistorySnapshot history() {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1, revision, 0, List.of(), false, false, "hd", "hm");
        }

        Map<String, Object> read(String kind, String id) {
            return call(McpSourcePropertiesDomain.READ, Map.of("kind", kind, "objectId", id));
        }

        Map<String, Object> readWithArgs(Map<String, Object> args) {
            return call(McpSourcePropertiesDomain.READ, args);
        }

        Map<String, Object> write(Map<String, Object> args) {
            return call(McpSourcePropertiesDomain.WRITE, args);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(String name, Map<String, Object> args) {
            return (Map<String, Object>) tools.call(name, args).get("structuredContent");
        }
    }

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> fn) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> fn.apply(m.getName(), a));
    }
}
