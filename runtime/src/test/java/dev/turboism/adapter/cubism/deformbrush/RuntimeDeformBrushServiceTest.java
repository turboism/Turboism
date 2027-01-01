package dev.turboism.adapter.cubism.deformbrush;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.mapping.verification.DeformBrushAliases;
import dev.turboism.mapping.verification.DeformBrushVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class RuntimeDeformBrushServiceTest {

    private static final int PUBLIC = Modifier.PUBLIC;
    private static final int PUBLIC_STATIC = Modifier.PUBLIC | Modifier.STATIC;

    private static final RuntimeDeformBrushService.EdtExecutor DIRECT_EDT =
            new RuntimeDeformBrushService.EdtExecutor() {
                @Override
                public <T> T run(final java.util.function.Supplier<T> action) {
                    return action.get();
                }
            };

    public enum FakeBrushShapeType {
        CIRCLE,
        SQUARE,
        LINE
    }

    public static final class FakeBrushSetting {
        private float size;
        private float hardness;
        private float level;
        private boolean pressure;
        private FakeBrushShapeType shape;
        private float rotate;

        FakeBrushSetting(
                final float size,
                final float hardness,
                final float level,
                final boolean pressure,
                final FakeBrushShapeType shape,
                final float rotate) {
            this.size = size;
            this.hardness = hardness;
            this.level = level;
            this.pressure = pressure;
            this.shape = shape;
            this.rotate = rotate;
        }

        public float getBrushSize() {
            return size;
        }

        public void setBrushSize(final float v) {
            this.size = v;
        }

        public float getBrushHardness() {
            return hardness;
        }

        public void setBrushHardness(final float v) {
            this.hardness = v;
        }

        public float getBrushLevel() {
            return level;
        }

        public void setBrushLevel(final float v) {
            this.level = v;
        }

        public boolean isChangeBrushSizeByPressure() {
            return pressure;
        }

        public void setChangeBrushSizeByPressure(final boolean v) {
            this.pressure = v;
        }

        public FakeBrushShapeType getBrushShapeType() {
            return shape;
        }

        public void setBrushShapeType(final FakeBrushShapeType v) {
            this.shape = v;
        }

        public float getBrushRotate() {
            return rotate;
        }

        public void setBrushRotate(final float v) {
            this.rotate = v;
        }
    }

    public static final class FakeToolSetting {
        final FakeBrushSetting deform = new FakeBrushSetting(100F, 0.5F, 0.8F, true, FakeBrushShapeType.CIRCLE, 0F);
        final FakeBrushSetting reshapeWarp =
                new FakeBrushSetting(120F, 0.4F, 0.7F, false, FakeBrushShapeType.SQUARE, 15F);
        final FakeBrushSetting expansion = new FakeBrushSetting(80F, 0.6F, 0.9F, true, FakeBrushShapeType.LINE, -30F);
        final FakeBrushSetting meshEditor =
                new FakeBrushSetting(60F, 0.3F, 0.5F, false, FakeBrushShapeType.CIRCLE, 45F);

        public FakeBrushSetting getDeformBrushSetting() {
            return deform;
        }

        public FakeBrushSetting getReshapeWarpDeformerBrushSetting() {
            return reshapeWarp;
        }

        public FakeBrushSetting getExpansionBrushSetting() {
            return expansion;
        }

        public FakeBrushSetting getMeshEditorDeformBrushSetting() {
            return meshEditor;
        }
    }

    public static final class FakeAppSetting {
        public static FakeAppSetting INSTANCE = new FakeAppSetting();
        final FakeToolSetting tool = new FakeToolSetting();

        public FakeToolSetting getTool() {
            return tool;
        }
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static String desc(final Class<?> type) {
        return "L" + internal(type) + ";";
    }

    static List<StaticSelector> buildSelectors(
            final boolean includeShapeAndExpansion, final boolean includeMeshEditor) {
        final String appOwner = internal(FakeAppSetting.class);
        final String toolOwner = internal(FakeToolSetting.class);
        final String brushOwner = internal(FakeBrushSetting.class);
        final String shapeOwner = internal(FakeBrushShapeType.class);

        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.field(
                DeformBrushAliases.APP_SETTING_INSTANCE,
                appOwner,
                "INSTANCE",
                desc(FakeAppSetting.class),
                PUBLIC_STATIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.APP_SETTING_GET_TOOL,
                appOwner,
                "getTool",
                "()" + desc(FakeToolSetting.class),
                PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.TOOL_SETTING_DEFORM,
                toolOwner,
                "getDeformBrushSetting",
                "()" + desc(FakeBrushSetting.class),
                PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.TOOL_SETTING_RESHAPE_WARP,
                toolOwner,
                "getReshapeWarpDeformerBrushSetting",
                "()" + desc(FakeBrushSetting.class),
                PUBLIC));

        // DEFORM core
        selectors.add(
                StaticSelector.method(DeformBrushAliases.DEFORM_GET_SIZE, brushOwner, "getBrushSize", "()F", PUBLIC));
        selectors.add(
                StaticSelector.method(DeformBrushAliases.DEFORM_SET_SIZE, brushOwner, "setBrushSize", "(F)V", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.DEFORM_GET_HARDNESS, brushOwner, "getBrushHardness", "()F", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.DEFORM_SET_HARDNESS, brushOwner, "setBrushHardness", "(F)V", PUBLIC));
        selectors.add(
                StaticSelector.method(DeformBrushAliases.DEFORM_GET_LEVEL, brushOwner, "getBrushLevel", "()F", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.DEFORM_SET_LEVEL, brushOwner, "setBrushLevel", "(F)V", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.DEFORM_IS_PRESSURE, brushOwner, "isChangeBrushSizeByPressure", "()Z", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.DEFORM_SET_PRESSURE, brushOwner, "setChangeBrushSizeByPressure", "(Z)V", PUBLIC));

        // RESHAPE_WARP core
        selectors.add(StaticSelector.method(
                DeformBrushAliases.RESHAPE_WARP_GET_SIZE, brushOwner, "getBrushSize", "()F", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.RESHAPE_WARP_SET_SIZE, brushOwner, "setBrushSize", "(F)V", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.RESHAPE_WARP_GET_HARDNESS, brushOwner, "getBrushHardness", "()F", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.RESHAPE_WARP_SET_HARDNESS, brushOwner, "setBrushHardness", "(F)V", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.RESHAPE_WARP_GET_LEVEL, brushOwner, "getBrushLevel", "()F", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.RESHAPE_WARP_SET_LEVEL, brushOwner, "setBrushLevel", "(F)V", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.RESHAPE_WARP_IS_PRESSURE, brushOwner, "isChangeBrushSizeByPressure", "()Z", PUBLIC));
        selectors.add(StaticSelector.method(
                DeformBrushAliases.RESHAPE_WARP_SET_PRESSURE,
                brushOwner,
                "setChangeBrushSizeByPressure",
                "(Z)V",
                PUBLIC));

        if (includeShapeAndExpansion) {
            selectors.add(StaticSelector.classSelector(DeformBrushAliases.SHAPE_TYPE_CLASS, shapeOwner));
            selectors.add(StaticSelector.field(
                    DeformBrushAliases.SHAPE_TYPE_CIRCLE,
                    shapeOwner,
                    "CIRCLE",
                    desc(FakeBrushShapeType.class),
                    PUBLIC_STATIC));
            selectors.add(StaticSelector.field(
                    DeformBrushAliases.SHAPE_TYPE_SQUARE,
                    shapeOwner,
                    "SQUARE",
                    desc(FakeBrushShapeType.class),
                    PUBLIC_STATIC));
            selectors.add(StaticSelector.field(
                    DeformBrushAliases.SHAPE_TYPE_LINE,
                    shapeOwner,
                    "LINE",
                    desc(FakeBrushShapeType.class),
                    PUBLIC_STATIC));

            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFORM_GET_SHAPE,
                    brushOwner,
                    "getBrushShapeType",
                    "()" + desc(FakeBrushShapeType.class),
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFORM_SET_SHAPE,
                    brushOwner,
                    "setBrushShapeType",
                    "(" + desc(FakeBrushShapeType.class) + ")V",
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFORM_GET_ROTATE, brushOwner, "getBrushRotate", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFORM_SET_ROTATE, brushOwner, "setBrushRotate", "(F)V", PUBLIC));

            selectors.add(StaticSelector.method(
                    DeformBrushAliases.RESHAPE_WARP_GET_SHAPE,
                    brushOwner,
                    "getBrushShapeType",
                    "()" + desc(FakeBrushShapeType.class),
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.RESHAPE_WARP_SET_SHAPE,
                    brushOwner,
                    "setBrushShapeType",
                    "(" + desc(FakeBrushShapeType.class) + ")V",
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.RESHAPE_WARP_GET_ROTATE, brushOwner, "getBrushRotate", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.RESHAPE_WARP_SET_ROTATE, brushOwner, "setBrushRotate", "(F)V", PUBLIC));

            selectors.add(StaticSelector.method(
                    DeformBrushAliases.TOOL_SETTING_EXPANSION,
                    toolOwner,
                    "getExpansionBrushSetting",
                    "()" + desc(FakeBrushSetting.class),
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.EXPANSION_GET_SIZE, brushOwner, "getBrushSize", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.EXPANSION_SET_SIZE, brushOwner, "setBrushSize", "(F)V", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.EXPANSION_GET_LEVEL, brushOwner, "getBrushLevel", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.EXPANSION_SET_LEVEL, brushOwner, "setBrushLevel", "(F)V", PUBLIC));

            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFAULT_GET_HARDNESS, brushOwner, "getBrushHardness", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFAULT_SET_HARDNESS, brushOwner, "setBrushHardness", "(F)V", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFAULT_IS_PRESSURE, brushOwner, "isChangeBrushSizeByPressure", "()Z", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFAULT_SET_PRESSURE,
                    brushOwner,
                    "setChangeBrushSizeByPressure",
                    "(Z)V",
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFAULT_GET_SHAPE,
                    brushOwner,
                    "getBrushShapeType",
                    "()" + desc(FakeBrushShapeType.class),
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFAULT_SET_SHAPE,
                    brushOwner,
                    "setBrushShapeType",
                    "(" + desc(FakeBrushShapeType.class) + ")V",
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFAULT_GET_ROTATE, brushOwner, "getBrushRotate", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.DEFAULT_SET_ROTATE, brushOwner, "setBrushRotate", "(F)V", PUBLIC));
        }

        if (includeMeshEditor) {
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.TOOL_SETTING_MESH_EDITOR,
                    toolOwner,
                    "getMeshEditorDeformBrushSetting",
                    "()" + desc(FakeBrushSetting.class),
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_GET_SIZE, brushOwner, "getBrushSize", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_SET_SIZE, brushOwner, "setBrushSize", "(F)V", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_GET_HARDNESS, brushOwner, "getBrushHardness", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_SET_HARDNESS, brushOwner, "setBrushHardness", "(F)V", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_GET_LEVEL, brushOwner, "getBrushLevel", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_SET_LEVEL, brushOwner, "setBrushLevel", "(F)V", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_GET_SHAPE,
                    brushOwner,
                    "getBrushShapeType",
                    "()" + desc(FakeBrushShapeType.class),
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_SET_SHAPE,
                    brushOwner,
                    "setBrushShapeType",
                    "(" + desc(FakeBrushShapeType.class) + ")V",
                    PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_GET_ROTATE, brushOwner, "getBrushRotate", "()F", PUBLIC));
            selectors.add(StaticSelector.method(
                    DeformBrushAliases.MESH_EDITOR_SET_ROTATE, brushOwner, "setBrushRotate", "(F)V", PUBLIC));
        }
        return selectors;
    }

    @Test
    void nullResolverFailsClosed() {
        final RuntimeDeformBrushService service = new RuntimeDeformBrushService(null, DIRECT_EDT);
        assertFalse(service.isAvailable());
        assertEquals(DeformBrushCapabilities.unavailable(), service.capabilities());
        assertTrue(service.readAll().isEmpty());
        assertThrows(IllegalStateException.class, () -> service.read(DeformBrushKind.DEFORM));
    }

    @Test
    void v50HostSupportsDeformAndReshapeWarpOnlyAndRejectsShapeAnd53Kinds() {
        FakeAppSetting.INSTANCE = new FakeAppSetting();
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.0.06",
                DeformBrushVerificationManifest.ADAPTER_SLICE_ID_V5_0,
                DeformBrushVerificationManifest.CAPABILITY_IDS_V5_0,
                buildSelectors(false, false),
                getClass().getClassLoader());
        final RuntimeDeformBrushService service = new RuntimeDeformBrushService(resolver, DIRECT_EDT);

        assertTrue(service.isAvailable());
        final DeformBrushCapabilities caps = service.capabilities();
        assertTrue(caps.deformBrushSupported());
        assertTrue(caps.reshapeWarpDeformerBrushSupported());
        assertFalse(caps.expansionBrushSupported());
        assertFalse(caps.shapeAndRotationSupported());
        assertFalse(caps.meshEditorDeformBrushSupported());
        assertEquals("5.0.06", caps.cubismVersion());

        final Map<DeformBrushKind, DeformBrushSettingsSnapshot> all = service.readAll();
        assertEquals(Set.of(DeformBrushKind.DEFORM, DeformBrushKind.RESHAPE_WARP_DEFORMER), all.keySet());
        assertEquals(Optional.empty(), all.get(DeformBrushKind.DEFORM).shape());
        assertEquals(Optional.empty(), all.get(DeformBrushKind.DEFORM).rotationDegrees());
        assertFalse(all.get(DeformBrushKind.DEFORM).shapeAndRotationSupported());

        final DeformBrushSettingsSnapshot updated = service.update(
                DeformBrushKind.DEFORM,
                DeformBrushSettingsUpdate.builder()
                        .size(250.0F)
                        .hardness(0.25F)
                        .level(0.6F)
                        .pressureAdjustsSize(false)
                        .build());
        assertEquals(250.0F, updated.size());
        assertEquals(0.25F, updated.hardness());
        assertEquals(0.6F, updated.level());
        assertFalse(updated.pressureAdjustsSize());

        assertThrows(UnsupportedOperationException.class, () -> service.read(DeformBrushKind.EXPANSION));
        assertThrows(UnsupportedOperationException.class, () -> service.read(DeformBrushKind.MESH_EDITOR_DEFORM));
        assertThrows(
                UnsupportedOperationException.class,
                () -> service.setShape(DeformBrushKind.DEFORM, DeformBrushShape.SQUARE));
        assertThrows(
                UnsupportedOperationException.class, () -> service.setRotationDegrees(DeformBrushKind.DEFORM, 30.0F));
    }

    @Test
    void v5300HostSupportsExpansionAndShapeRotationButNotMeshEditorDeform() {
        FakeAppSetting.INSTANCE = new FakeAppSetting();
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.00",
                DeformBrushVerificationManifest.ADAPTER_SLICE_ID_V5_3_00,
                DeformBrushVerificationManifest.CAPABILITY_IDS_V5_3_00,
                buildSelectors(true, false),
                getClass().getClassLoader());
        final RuntimeDeformBrushService service = new RuntimeDeformBrushService(resolver, DIRECT_EDT);

        final DeformBrushCapabilities caps = service.capabilities();
        assertTrue(caps.expansionBrushSupported());
        assertTrue(caps.shapeAndRotationSupported());
        assertFalse(caps.meshEditorDeformBrushSupported());

        final DeformBrushSettingsSnapshot expansion = service.read(DeformBrushKind.EXPANSION);
        assertEquals(Optional.of(DeformBrushShape.LINE), expansion.shape());
        assertEquals(Optional.of(-30.0F), expansion.rotationDegrees());

        final DeformBrushSettingsSnapshot afterShape =
                service.setShape(DeformBrushKind.EXPANSION, DeformBrushShape.SQUARE);
        assertEquals(Optional.of(DeformBrushShape.SQUARE), afterShape.shape());
        final DeformBrushSettingsSnapshot afterRotate = service.setRotationDegrees(DeformBrushKind.EXPANSION, 90.0F);
        assertEquals(Optional.of(90.0F), afterRotate.rotationDegrees());

        assertThrows(UnsupportedOperationException.class, () -> service.read(DeformBrushKind.MESH_EDITOR_DEFORM));
    }

    @Test
    void v5305HostSupportsAllFourBrushesWithShapeAndRotation() {
        FakeAppSetting.INSTANCE = new FakeAppSetting();
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                DeformBrushVerificationManifest.ADAPTER_SLICE_ID_V5_3_04,
                DeformBrushVerificationManifest.CAPABILITY_IDS_V5_3_04,
                buildSelectors(true, true),
                getClass().getClassLoader());
        final RuntimeDeformBrushService service = new RuntimeDeformBrushService(resolver, DIRECT_EDT);

        assertEquals(4, service.readAll().size());
        final DeformBrushSettingsSnapshot updated = service.update(
                DeformBrushKind.MESH_EDITOR_DEFORM,
                DeformBrushSettingsUpdate.builder()
                        .size(75.0F)
                        .hardness(0.9F)
                        .level(0.4F)
                        .pressureAdjustsSize(true)
                        .shape(DeformBrushShape.LINE)
                        .rotationDegrees(-45.0F)
                        .build());
        assertEquals(DeformBrushKind.MESH_EDITOR_DEFORM, updated.kind());
        assertEquals(75.0F, updated.size());
        assertEquals(0.9F, updated.hardness());
        assertEquals(0.4F, updated.level());
        assertTrue(updated.pressureAdjustsSize());
        assertEquals(Optional.of(DeformBrushShape.LINE), updated.shape());
        assertEquals(Optional.of(-45.0F), updated.rotationDegrees());
        assertTrue(updated.shapeAndRotationSupported());
    }
}
