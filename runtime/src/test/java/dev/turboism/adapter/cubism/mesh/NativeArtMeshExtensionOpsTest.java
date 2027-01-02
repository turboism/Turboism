package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.mesh.MeshEdgeKind;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import dev.turboism.sdk.cubism.mesh.MeshSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import dev.turboism.sdk.cubism.model.AutoMeshPreset;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeArtMeshExtensionOpsTest {

    @Test
    void smoothingReadDefaultsWhenAbsentAndWriteAttachesThenUpdatesInPlace() {
        final VerifiedMemberResolver resolver = buildResolver();
        final FakeSource source = new FakeSource();

        assertEquals(ArtMeshSmoothingSettings.disabled(), NativeArtMeshExtensionOps.readSmoothing(resolver, source));

        final ArtMeshSmoothingSettings enabled = new ArtMeshSmoothingSettings(true, 4, true);
        NativeArtMeshExtensionOps.writeSmoothing(resolver, source, enabled);
        assertEquals(1, source.extensions.size(), "writeSmoothing must attach CSubdivisionExtension when absent");
        assertEquals(enabled, NativeArtMeshExtensionOps.readSmoothing(resolver, source));

        final ArtMeshSmoothingSettings updated = new ArtMeshSmoothingSettings(false, 2, false);
        NativeArtMeshExtensionOps.writeSmoothing(resolver, source, updated);
        assertEquals(1, source.extensions.size(), "subsequent writeSmoothing must update existing extension in place");
        assertEquals(updated, NativeArtMeshExtensionOps.readSmoothing(resolver, source));
    }

    @Test
    void meshLockIsIsolatedFromObjectLockAndFailsFastWhenExtensionMissing() {
        final VerifiedMemberResolver resolver = buildResolver();
        final FakeSource missingExtSource = new FakeSource();
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeArtMeshExtensionOps.readMeshLocked(resolver, missingExtSource));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeArtMeshExtensionOps.writeMeshLocked(resolver, missingExtSource, true));

        final FakeSource source = new FakeSource();
        source.objectLocked = false;
        final FakeEditableMeshExtension meshExt = new FakeEditableMeshExtension(new FakeEditableMesh());
        source.extensions.add(meshExt);

        assertFalse(NativeArtMeshExtensionOps.readMeshLocked(resolver, source));
        NativeArtMeshExtensionOps.writeMeshLocked(resolver, source, true);
        assertTrue(NativeArtMeshExtensionOps.readMeshLocked(resolver, source));
        assertFalse(source.objectLocked, "mesh lock must remain strictly independent from object lock");

        NativeArtMeshExtensionOps.writeMeshLocked(resolver, source, false);
        assertFalse(NativeArtMeshExtensionOps.readMeshLocked(resolver, source));
    }

    @Test
    void storedAutoMeshOptionsRoundTripAllEightFieldsWithoutInvokingUpdateMesh() {
        final VerifiedMemberResolver resolver = buildResolver();
        final FakeSource missingExtSource = new FakeSource();
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeArtMeshExtensionOps.readStoredAutoMeshOptions(resolver, missingExtSource));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeArtMeshExtensionOps.writeStoredAutoMeshOptions(
                        resolver, missingExtSource, NativeAutoMeshOptions.standard()));

        final FakeSource source = new FakeSource();
        final FakeMeshGeneratorExtension genExt = new FakeMeshGeneratorExtension(new FakeMeshGenerateSetting());
        source.extensions.add(genExt);

        final NativeAutoMeshOptions custom = new NativeAutoMeshOptions(32, 24, 12, 8, 4, 1.5f, 11, 20);
        NativeArtMeshExtensionOps.writeStoredAutoMeshOptions(resolver, source, custom);
        assertEquals(custom, NativeArtMeshExtensionOps.readStoredAutoMeshOptions(resolver, source));
        assertEquals(0, genExt.updateMeshCalls, "writing stored options must never invoke updateMesh");
    }

    @Test
    void collectMeshSnapshotClassifiesLockedAsBorderAndNormalAsInner() {
        final VerifiedMemberResolver resolver = buildResolver();
        final FakeSource source = new FakeSource();
        final FakeEditableMesh editableMesh = new FakeEditableMesh();
        source.extensions.add(new FakeEditableMeshExtension(editableMesh));

        final MeshSnapshot snapshot = NativeArtMeshExtensionOps.collectMeshSnapshot(resolver, source);
        assertEquals(4, snapshot.points().size());
        assertEquals(5, snapshot.edges().size());
        assertEquals(
                4L,
                snapshot.edges().stream()
                        .filter(e -> e.kind() == MeshEdgeKind.BORDER)
                        .count(),
                "LOCKED edges must map to MeshEdgeKind.BORDER");
        assertEquals(
                1L,
                snapshot.edges().stream()
                        .filter(e -> e.kind() == MeshEdgeKind.INNER)
                        .count(),
                "NORMAL edges must map to MeshEdgeKind.INNER");
        assertTrue(snapshot.edges().contains(new MeshEdgeRef(0, 2, MeshEdgeKind.INNER)));
        assertTrue(snapshot.edges().contains(new MeshEdgeRef(0, 1, MeshEdgeKind.BORDER)));
    }

    @Test
    void presetCatalogReadsBuiltInDefaultsAndXmlUserPresets(@TempDir final Path tempDir) throws Exception {
        final VerifiedMemberResolver resolver = buildResolver();

        final List<AutoMeshPreset> defaults = NativeArtMeshExtensionOps.readDefaultPresets(resolver);
        assertEquals(3, defaults.size());
        assertTrue(defaults.stream().allMatch(AutoMeshPreset::builtIn));
        assertEquals("Big", defaults.get(0).name());
        assertEquals("Middle", defaults.get(1).name());
        assertEquals("Small", defaults.get(2).name());

        // Missing file -> empty user presets without throwing
        FakePresetStore.INSTANCE.file = tempDir.resolve("missing.xml").toFile();
        assertTrue(NativeArtMeshExtensionOps.readUserPresets(resolver).isEmpty());

        // Existing file -> reads XML user presets via UUSerialize
        final Path existingFile = tempDir.resolve("presets.xml");
        Files.writeString(existingFile, "<presets/>");
        FakePresetStore.INSTANCE.file = existingFile.toFile();

        final List<AutoMeshPreset> userPresets = NativeArtMeshExtensionOps.readUserPresets(resolver);
        assertEquals(1, userPresets.size());
        assertFalse(userPresets.get(0).builtIn());
        assertEquals("CustomUser", userPresets.get(0).name());
        assertEquals(18, userPresets.get(0).options().outerDensity());
    }

    private static VerifiedMemberResolver buildResolver() {
        final String source = FakeSource.class.getName().replace('.', '/');
        final String subdiv = FakeSubdivisionExtension.class.getName().replace('.', '/');
        final String editableExt = FakeEditableMeshExtension.class.getName().replace('.', '/');
        final String meshGenExt = FakeMeshGeneratorExtension.class.getName().replace('.', '/');
        final String setting = FakeMeshGenerateSetting.class.getName().replace('.', '/');
        final String preset = FakeMeshGeneratePreset.class.getName().replace('.', '/');
        final String presetSetting = FakePresetSetting.class.getName().replace('.', '/');
        final String presetStore = FakePresetStore.class.getName().replace('.', '/');
        final String serialize = FakeSerialize.class.getName().replace('.', '/');

        final List<StaticSelector> selectors = List.of(
                StaticSelector.method(
                        "cubism.editor-model.parameter-controllable-source.extensions",
                        source,
                        "getExtensions",
                        "()Ljava/util/List;"),
                StaticSelector.method(
                        "cubism.editor-model.parameter-controllable-source.add-extension",
                        source,
                        "addExtension",
                        "(Ljava/lang/Object;I)V"),
                StaticSelector.classSelector("cubism.editor-model.subdivision-extension.class", subdiv),
                StaticSelector.constructor(
                        "cubism.editor-model.subdivision-extension.create",
                        subdiv,
                        "(Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method("cubism.editor-model.subdivision-extension.enabled", subdiv, "getEnabled", "()Z"),
                StaticSelector.method(
                        "cubism.editor-model.subdivision-extension.set-enabled", subdiv, "setEnabled", "(Z)V"),
                StaticSelector.method(
                        "cubism.editor-model.subdivision-extension.subdivide-div", subdiv, "getSubDivideDiv", "()I"),
                StaticSelector.method(
                        "cubism.editor-model.subdivision-extension.set-subdivide-div",
                        subdiv,
                        "setSubDivideDiv",
                        "(I)V"),
                StaticSelector.method(
                        "cubism.editor-model.subdivision-extension.use-edge-refine", subdiv, "getUseEdgeRefine", "()Z"),
                StaticSelector.method(
                        "cubism.editor-model.subdivision-extension.set-use-edge-refine",
                        subdiv,
                        "setUseEdgeRefine",
                        "(Z)V"),
                StaticSelector.classSelector("cubism.editor-model.editable-mesh-extension.class", editableExt),
                StaticSelector.method(
                        "cubism.editor-model.editable-mesh-extension.locked", editableExt, "isLocked", "()Z"),
                StaticSelector.method(
                        "cubism.editor-model.editable-mesh-extension.set-locked", editableExt, "setLocked", "(Z)V"),
                StaticSelector.method(
                        "cubism.editor-model.editable-mesh-extension.mesh",
                        editableExt,
                        "getEditableMesh",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector("cubism.editor-model.mesh-generator-extension.class", meshGenExt),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generator-extension.setting",
                        meshGenExt,
                        "getMeshGenerateSetting",
                        "()L" + setting + ";"),
                StaticSelector.classSelector("cubism.editor-model.mesh-generate-setting.class", setting),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.outer-density", setting, "getOuterDensity", "()I"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.set-outer-density",
                        setting,
                        "setOuterDensity",
                        "(I)V"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.inner-density", setting, "getInnerDensity", "()I"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.set-inner-density",
                        setting,
                        "setInnerDensity",
                        "(I)V"),
                StaticSelector.method("cubism.editor-model.mesh-generate-setting.margin", setting, "getMargin", "()I"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.set-margin", setting, "setMargin", "(I)V"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.inner-margin", setting, "getInnerMargin", "()I"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.set-inner-margin",
                        setting,
                        "setInnerMargin",
                        "(I)V"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.min-margin", setting, "getMinMargin", "()I"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.set-min-margin", setting, "setMinMargin", "(I)V"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.density-scale", setting, "getDensityScale", "()F"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.set-density-scale",
                        setting,
                        "setDensityScale",
                        "(F)V"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.min-bounds-pt", setting, "getMinBoundsPt", "()I"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.set-min-bounds-pt",
                        setting,
                        "setMinBoundsPt",
                        "(I)V"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.threshold-alpha",
                        setting,
                        "getThresholdAlpha",
                        "()I"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-setting.set-threshold-alpha",
                        setting,
                        "setThresholdAlpha",
                        "(I)V"),
                StaticSelector.classSelector("cubism.editor-model.mesh-generate-preset.class", preset),
                StaticSelector.method("cubism.editor-model.mesh-generate-preset.version", preset, "a", "()I"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-preset.list", preset, "b", "()Ljava/util/ArrayList;"),
                StaticSelector.staticMethod(
                        "cubism.editor-model.mesh-generate-preset.big-object",
                        preset,
                        "c",
                        "()L" + presetSetting + ";",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.staticMethod(
                        "cubism.editor-model.mesh-generate-preset.middle-object",
                        preset,
                        "d",
                        "()L" + presetSetting + ";",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.staticMethod(
                        "cubism.editor-model.mesh-generate-preset.small-object",
                        preset,
                        "e",
                        "()L" + presetSetting + ";",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.editor-model.mesh-generate-preset-setting.class", presetSetting),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-preset-setting.setting",
                        presetSetting,
                        "a",
                        "()L" + setting + ";"),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-preset-setting.name",
                        presetSetting,
                        "toString",
                        "()Ljava/lang/String;"),
                StaticSelector.field(
                        "cubism.editor-model.mesh-generate-preset-store.instance",
                        presetStore,
                        "INSTANCE",
                        "L" + presetStore + ";",
                        StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        "cubism.editor-model.mesh-generate-preset-store.file", presetStore, "file", "()Ljava/io/File;"),
                StaticSelector.field(
                        "cubism.editor-model.serialize.instance",
                        serialize,
                        "INSTANCE",
                        "L" + serialize + ";",
                        StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        "cubism.editor-model.serialize.read-xml-file",
                        serialize,
                        "readXmlFromFile",
                        "(Ljava/io/File;Ljava/lang/Object;)Ljava/lang/Object;"));

        return TestVerifiedResolvers.create(
                "5.3.05",
                "editor-model",
                Set.of("cubism.editor-model"),
                selectors,
                NativeArtMeshExtensionOpsTest.class.getClassLoader());
    }

    public static final class FakeSource {
        final List<Object> extensions = new ArrayList<>();
        boolean objectLocked;

        public List<Object> getExtensions() {
            return extensions;
        }

        public void addExtension(final Object extension, final int index) {
            extensions.add(index, extension);
        }
    }

    public static final class FakeSubdivisionExtension {
        private boolean enabled;
        private int subDivideDiv = 1;
        private boolean useEdgeRefine;

        public FakeSubdivisionExtension(final Object owner) {}

        public boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(final boolean enabled) {
            this.enabled = enabled;
        }

        public int getSubDivideDiv() {
            return subDivideDiv;
        }

        public void setSubDivideDiv(final int subDivideDiv) {
            this.subDivideDiv = subDivideDiv;
        }

        public boolean getUseEdgeRefine() {
            return useEdgeRefine;
        }

        public void setUseEdgeRefine(final boolean useEdgeRefine) {
            this.useEdgeRefine = useEdgeRefine;
        }
    }

    public static final class FakeEditableMeshExtension {
        private final Object editableMesh;
        private boolean locked;

        FakeEditableMeshExtension(final Object editableMesh) {
            this.editableMesh = editableMesh;
        }

        public boolean isLocked() {
            return locked;
        }

        public void setLocked(final boolean locked) {
            this.locked = locked;
        }

        public Object getEditableMesh() {
            return editableMesh;
        }
    }

    public enum FakeEdgeType {
        LOCKED,
        NORMAL
    }

    public record FakeEdge(int index1, int index2, FakeEdgeType type) {
        public int getIndex1() {
            return index1;
        }

        public int getIndex2() {
            return index2;
        }

        public FakeEdgeType getType() {
            return type;
        }
    }

    public record FakePos(float x, float y) {
        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public record FakePoint(int index, FakePos pos) {
        public int b() {
            return index;
        }

        public FakePos getPos() {
            return pos;
        }
    }

    public static final class FakeEditableMesh {
        public List<FakePoint> getAllPointRef() {
            return List.of(
                    new FakePoint(0, new FakePos(0f, 0f)),
                    new FakePoint(1, new FakePos(10f, 0f)),
                    new FakePoint(2, new FakePos(10f, 10f)),
                    new FakePoint(3, new FakePos(0f, 10f)));
        }

        public List<FakeEdge> getEdges() {
            return List.of(
                    new FakeEdge(0, 1, FakeEdgeType.LOCKED),
                    new FakeEdge(1, 2, FakeEdgeType.LOCKED),
                    new FakeEdge(2, 3, FakeEdgeType.LOCKED),
                    new FakeEdge(3, 0, FakeEdgeType.LOCKED),
                    new FakeEdge(0, 2, FakeEdgeType.NORMAL));
        }
    }

    public static final class FakeMeshGenerateSetting {
        private int outerDensity = 50;
        private int innerDensity = 50;
        private int margin = 14;
        private int innerMargin = 14;
        private int minMargin = 5;
        private float densityScale = 1.0f;
        private int minBoundsPt = 10;
        private int thresholdAlpha = 0;

        public FakeMeshGenerateSetting() {}

        FakeMeshGenerateSetting(final int outerDensity) {
            this.outerDensity = outerDensity;
        }

        public int getOuterDensity() {
            return outerDensity;
        }

        public void setOuterDensity(final int v) {
            this.outerDensity = v;
        }

        public int getInnerDensity() {
            return innerDensity;
        }

        public void setInnerDensity(final int v) {
            this.innerDensity = v;
        }

        public int getMargin() {
            return margin;
        }

        public void setMargin(final int v) {
            this.margin = v;
        }

        public int getInnerMargin() {
            return innerMargin;
        }

        public void setInnerMargin(final int v) {
            this.innerMargin = v;
        }

        public int getMinMargin() {
            return minMargin;
        }

        public void setMinMargin(final int v) {
            this.minMargin = v;
        }

        public float getDensityScale() {
            return densityScale;
        }

        public void setDensityScale(final float v) {
            this.densityScale = v;
        }

        public int getMinBoundsPt() {
            return minBoundsPt;
        }

        public void setMinBoundsPt(final int v) {
            this.minBoundsPt = v;
        }

        public int getThresholdAlpha() {
            return thresholdAlpha;
        }

        public void setThresholdAlpha(final int v) {
            this.thresholdAlpha = v;
        }
    }

    public static final class FakeMeshGeneratorExtension {
        private final FakeMeshGenerateSetting setting;
        int updateMeshCalls;

        FakeMeshGeneratorExtension(final FakeMeshGenerateSetting setting) {
            this.setting = setting;
        }

        public FakeMeshGenerateSetting getMeshGenerateSetting() {
            return setting;
        }

        public void updateMesh() {
            updateMeshCalls++;
        }
    }

    public static final class FakePresetSetting {
        private final String name;
        private final FakeMeshGenerateSetting setting;

        FakePresetSetting(final String name, final FakeMeshGenerateSetting setting) {
            this.name = name;
            this.setting = setting;
        }

        public FakeMeshGenerateSetting a() {
            return setting;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public static final class FakeMeshGeneratePreset {
        private final ArrayList<FakePresetSetting> list = new ArrayList<>();

        public int a() {
            return 1;
        }

        public ArrayList<FakePresetSetting> b() {
            return list;
        }

        public static FakePresetSetting c() {
            return new FakePresetSetting("Big", new FakeMeshGenerateSetting(80));
        }

        public static FakePresetSetting d() {
            return new FakePresetSetting("Middle", new FakeMeshGenerateSetting(50));
        }

        public static FakePresetSetting e() {
            return new FakePresetSetting("Small", new FakeMeshGenerateSetting(25));
        }
    }

    public static final class FakePresetStore {
        public static final FakePresetStore INSTANCE = new FakePresetStore();
        File file;

        public File file() {
            return file;
        }
    }

    public static final class FakeSerialize {
        public static final FakeSerialize INSTANCE = new FakeSerialize();

        public Object readXmlFromFile(final File file, final Object ignored) {
            final FakeMeshGeneratePreset preset = new FakeMeshGeneratePreset();
            preset.b().add(new FakePresetSetting("CustomUser", new FakeMeshGenerateSetting(18)));
            return preset;
        }
    }
}
