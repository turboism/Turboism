package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.adapter.cubism.editor.texture.EditorPsdSnapshotAccess;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPsdSnapshotSelectorContract;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Focused fake-resolver tests for the PSD snapshot extractor. These are
 * synthetic fixture tests only; they are not real-host evidence for any
 * Cubism version. Exact baseline scope: 5.3.02.
 */
final class EditorPsdSnapshotAccessTest {

    private static final String SESSION = "session-a";

    @Test
    void snapshotsPreserveRecursionOrderAndExplicitClippingWithoutBase() {
        final Fixture fixture = new Fixture();
        final LayeredImage image = fixture.image;
        image.children.addAll(List.of(
                fixture.layer("L2", "Clipped", true),
                fixture.layer("L1", "Base", false),
                fixture.group("G1", fixture.layer("G1a", "Child A", false), fixture.layer("G1b", "Child B", false))));
        final LayeredImage allClipping = new LayeredImage("PSD-2");
        allClipping.children.addAll(
                List.of(fixture.layer("L3", "Clipped A", true), fixture.layer("L4", "Clipped B", true)));
        fixture.textureManager.rawImages =
                new ArrayList<>(List.of(new Wrapper(fixture.image), new Wrapper(allClipping)));
        final VerifiedMemberResolver resolver = resolver(Set.of(
                EditorObjectReadSelectorContract.CAPABILITY_ID, EditorPsdSnapshotSelectorContract.CAPABILITY_ID));

        final List<PsdClipMaskDocumentSnapshot> snapshots = new EditorPsdSnapshotAccess(
                        resolver, (identity, model) -> {})
                .snapshots(SESSION, fixture.source, fixture.model);

        assertEquals(2, snapshots.size());
        final List<PsdClipMaskDocumentSnapshot.PsdLayerSnapshot> layers =
                snapshots.get(0).layers();
        assertEquals(3, layers.size());
        assertEquals("L2", layers.get(0).layerId());
        assertTrue(layers.get(0).clipping());
        assertEquals("L1", layers.get(0).clippingBaseLayerId().orElseThrow());
        assertEquals("L1", layers.get(1).layerId());
        assertFalse(layers.get(1).clipping());
        assertEquals("G1", layers.get(2).layerId());
        assertEquals(
                List.of("G1a", "G1b"),
                layers.get(2).children().stream()
                        .map(PsdClipMaskDocumentSnapshot.PsdLayerSnapshot::layerId)
                        .toList());
        final List<PsdClipMaskDocumentSnapshot.PsdLayerSnapshot> allClippingLayers =
                snapshots.get(1).layers();
        assertEquals(
                List.of("L3", "L4"),
                allClippingLayers.stream()
                        .map(PsdClipMaskDocumentSnapshot.PsdLayerSnapshot::layerId)
                        .toList());
        for (PsdClipMaskDocumentSnapshot.PsdLayerSnapshot layer : allClippingLayers) {
            assertTrue(layer.clipping(), "clipping=true without a resolvable base stays explicit");
            assertTrue(layer.clippingBaseLayerId().isEmpty());
        }
    }

    @Test
    void bindsArtMeshesByGuidValueAcrossDistinctLayerInstances() {
        final Fixture fixture = new Fixture();
        // The binding host object is a different instance than the PSD tree
        // object; both share the verified layer GUID string.
        final LayerEntry bindingInstance = fixture.mesh.layer("L1");
        final LayerEntry treeInstance = fixture.layer("L1", "Bound", false);
        fixture.image.children.add(treeInstance);
        final VerifiedMemberResolver resolver = resolver(Set.of(
                EditorObjectReadSelectorContract.CAPABILITY_ID, EditorPsdSnapshotSelectorContract.CAPABILITY_ID));

        final List<PsdClipMaskDocumentSnapshot> snapshots = new EditorPsdSnapshotAccess(
                        resolver, (identity, model) -> {})
                .snapshots(SESSION, fixture.source, fixture.model);

        assertEquals(
                List.of(new ArtMeshId("ArtMeshFace")),
                snapshots.get(0).layers().get(0).artMeshIds());
        assertTrue(bindingInstance != treeInstance);
    }

    @Test
    void failsClosedWhenPsdSnapshotCapabilityIsMissing() {
        final Fixture fixture = new Fixture();
        final VerifiedMemberResolver resolver = resolver(Set.of(EditorObjectReadSelectorContract.CAPABILITY_ID));

        assertThrows(
                UnsupportedOperationException.class,
                () -> new EditorPsdSnapshotAccess(resolver, (identity, model) -> {})
                        .snapshots(SESSION, fixture.source, fixture.model));
    }

    @Test
    void failsClosedWhenARequiredCollectionIsNotAnIterable() {
        final Fixture fixture = new Fixture();
        fixture.textureManager.rawImages = "not-a-collection";
        final VerifiedMemberResolver resolver = resolver(Set.of(
                EditorObjectReadSelectorContract.CAPABILITY_ID, EditorPsdSnapshotSelectorContract.CAPABILITY_ID));

        assertThrows(
                IllegalStateException.class,
                () -> new EditorPsdSnapshotAccess(resolver, (identity, model) -> {})
                        .snapshots(SESSION, fixture.source, fixture.model));
    }

    @Test
    void precomputesTrailingAndLeadingClippingBasesInLinearPassWithSingleGuidLookup() {
        final Fixture fixture = new Fixture();
        final LayerEntry trailingClip1 = fixture.layer("TC1", "Trail Clip 1", true);
        final LayerEntry trailingClip2 = fixture.layer("TC2", "Trail Clip 2", true);
        final LayerEntry trailingClip3 = fixture.layer("TC3", "Trail Clip 3", true);
        final LayerEntry trailingBase = fixture.layer("TB", "Trail Base", false);

        final LayerEntry leadingBase = fixture.layer("LB", "Lead Base", false);
        final LayerEntry leadingClip1 = fixture.layer("LC1", "Lead Clip 1", true);
        final LayerEntry leadingClip2 = fixture.layer("LC2", "Lead Clip 2", true);

        final LayerEntry allClip1 = fixture.layer("AC1", "All Clip 1", true);
        final LayerEntry allClip2 = fixture.layer("AC2", "All Clip 2", true);

        final LayerEntry blankName = fixture.layer("BN1", "   ", false);
        final LayerEntry nullName = fixture.layer("NN1", null, false);

        final LayerGroup trailingGroup =
                fixture.group("G-TRAIL", trailingClip1, trailingClip2, trailingClip3, trailingBase);
        final LayerGroup leadingGroup = fixture.group("G-LEAD", leadingBase, leadingClip1, leadingClip2);
        final LayerGroup allClipGroup = fixture.group("G-ALL-CLIP", allClip1, allClip2);

        fixture.image.children.addAll(List.of(trailingGroup, leadingGroup, allClipGroup, blankName, nullName));
        final VerifiedMemberResolver resolver = resolver(Set.of(
                EditorObjectReadSelectorContract.CAPABILITY_ID, EditorPsdSnapshotSelectorContract.CAPABILITY_ID));

        try (EditorPsdSnapshotAccess access = new EditorPsdSnapshotAccess(resolver, (identity, model) -> {})) {
            final List<PsdClipMaskDocumentSnapshot> snapshots =
                    access.snapshots(SESSION, fixture.source, fixture.model);
            final List<PsdClipMaskDocumentSnapshot.PsdLayerSnapshot> roots =
                    snapshots.get(0).layers();
            assertEquals(5, roots.size());

            // Group with consecutive clipping layers sharing a trailing base.
            final List<PsdClipMaskDocumentSnapshot.PsdLayerSnapshot> trailingLayers =
                    roots.get(0).children();
            assertEquals("TB", trailingLayers.get(0).clippingBaseLayerId().orElseThrow());
            assertEquals("TB", trailingLayers.get(1).clippingBaseLayerId().orElseThrow());
            assertEquals("TB", trailingLayers.get(2).clippingBaseLayerId().orElseThrow());
            assertTrue(trailingLayers.get(3).clippingBaseLayerId().isEmpty());

            // Group with consecutive clipping layers falling back to a leading base.
            final List<PsdClipMaskDocumentSnapshot.PsdLayerSnapshot> leadingLayers =
                    roots.get(1).children();
            assertTrue(leadingLayers.get(0).clippingBaseLayerId().isEmpty());
            assertEquals("LB", leadingLayers.get(1).clippingBaseLayerId().orElseThrow());
            assertEquals("LB", leadingLayers.get(2).clippingBaseLayerId().orElseThrow());

            // Group where every layer is clipping and has no base.
            final List<PsdClipMaskDocumentSnapshot.PsdLayerSnapshot> allClipLayers =
                    roots.get(2).children();
            assertTrue(allClipLayers.get(0).clipping());
            assertTrue(allClipLayers.get(0).clippingBaseLayerId().isEmpty());
            assertTrue(allClipLayers.get(1).clipping());
            assertTrue(allClipLayers.get(1).clippingBaseLayerId().isEmpty());

            // Blank and null names fall back to layerId without extra GUID lookups.
            assertEquals("BN1", roots.get(3).name());
            assertEquals("NN1", roots.get(4).name());

            for (LayerEntry entry : List.of(
                    trailingClip1,
                    trailingClip2,
                    trailingClip3,
                    trailingBase,
                    leadingBase,
                    leadingClip1,
                    leadingClip2,
                    allClip1,
                    allClip2,
                    blankName,
                    nullName)) {
                assertEquals(1, entry.clippingCalls, "clipping() should be invoked once for " + entry.guid.value);
                assertEquals(1, entry.guidCalls, "guid() should be invoked once for " + entry.guid.value);
                assertEquals(1, entry.guid.valueCalls, "guid.value() should be invoked once for " + entry.guid.value);
            }
        }
    }

    @Test
    void preservesTrailingOverLeadingPriorityAndHandlesMixedNonLayerEntries() {
        final Fixture fixture = new Fixture();
        final LayerEntry baseA = fixture.layer("BASE-A", "Base A", false);
        final LayerEntry clip1 = fixture.layer("CLIP-1", "Clip 1", true);
        final LayerEntry baseB = fixture.layer("BASE-B", "Base B", false);
        fixture.image.children.add(baseA);
        fixture.image.children.add(clip1);
        fixture.image.children.add(null);
        fixture.image.children.add(baseB);
        fixture.image.children.add("unreachable-non-layer-entry");

        final VerifiedMemberResolver resolver = resolver(Set.of(
                EditorObjectReadSelectorContract.CAPABILITY_ID, EditorPsdSnapshotSelectorContract.CAPABILITY_ID));

        try (EditorPsdSnapshotAccess access = new EditorPsdSnapshotAccess(resolver, (identity, model) -> {})) {
            final List<PsdClipMaskDocumentSnapshot.PsdLayerSnapshot> layers = access.snapshots(
                            SESSION, fixture.source, fixture.model)
                    .get(0)
                    .layers();
            assertEquals(3, layers.size());
            assertEquals("BASE-B", layers.get(1).clippingBaseLayerId().orElseThrow());
        }

        // A non-layer-entry positioned between a clipping layer and its base preserves nearestBase's failure semantics.
        final Fixture invalidForwardFixture = new Fixture();
        invalidForwardFixture.image.children.add(invalidForwardFixture.layer("C1", "Clip", true));
        invalidForwardFixture.image.children.add("unexpected-candidate");
        invalidForwardFixture.image.children.add(invalidForwardFixture.layer("B1", "Base", false));
        try (EditorPsdSnapshotAccess access = new EditorPsdSnapshotAccess(resolver, (identity, model) -> {})) {
            assertThrows(
                    VerifiedAccessException.class,
                    () -> access.snapshots(SESSION, invalidForwardFixture.source, invalidForwardFixture.model));
        }

        // A non-layer-entry reached during backward fallback also preserves nearestBase's failure semantics.
        final Fixture invalidBackwardFixture = new Fixture();
        invalidBackwardFixture.image.children.add("unexpected-candidate");
        invalidBackwardFixture.image.children.add(invalidBackwardFixture.layer("C1", "Clip", true));
        try (EditorPsdSnapshotAccess access = new EditorPsdSnapshotAccess(resolver, (identity, model) -> {})) {
            assertThrows(
                    VerifiedAccessException.class,
                    () -> access.snapshots(SESSION, invalidBackwardFixture.source, invalidBackwardFixture.model));
        }
    }

    @Test
    void reusesEditorObjectReadCoreAcrossSnapshotsAndClosesItOnClose() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.image.children.add(fixture.layer("L1", "Base", false));
        final VerifiedMemberResolver resolver = resolver(Set.of(
                EditorObjectReadSelectorContract.CAPABILITY_ID, EditorPsdSnapshotSelectorContract.CAPABILITY_ID));
        final Field coreField = EditorPsdSnapshotAccess.class.getDeclaredField("objectReadCore");
        coreField.setAccessible(true);

        final EditorPsdSnapshotAccess access = new EditorPsdSnapshotAccess(resolver, (identity, model) -> {});
        assertNull(coreField.get(access), "EditorObjectReadCore should be lazily initialized");

        assertEquals(1, access.snapshots(SESSION, fixture.source, fixture.model).size());
        final EditorObjectReadCore firstCore = (EditorObjectReadCore) coreField.get(access);
        assertNotNull(firstCore);

        assertEquals(1, access.snapshots(SESSION, fixture.source, fixture.model).size());
        final EditorObjectReadCore secondCore = (EditorObjectReadCore) coreField.get(access);
        assertSame(firstCore, secondCore, "Repeated snapshots() calls must reuse the same EditorObjectReadCore");

        access.close();
        assertNull(coreField.get(access), "close() should release the EditorObjectReadCore reference");
        assertThrows(
                IllegalStateException.class,
                () -> firstCore.artMeshes(SESSION, fixture.source, fixture.model),
                "Reused EditorObjectReadCore should be closed when EditorPsdSnapshotAccess closes");

        // Repeated close() is idempotent and subsequent snapshots() calls fail closed.
        access.close();
        assertThrows(IllegalStateException.class, () -> access.snapshots(SESSION, fixture.source, fixture.model));
    }

    private static VerifiedMemberResolver resolver(final Set<String> capabilities) {
        return TestVerifiedResolvers.create(
                "5.3.02",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors(),
                EditorPsdSnapshotAccessTest.class.getClassLoader());
    }

    private static List<StaticSelector> selectors() {
        final List<StaticSelector> selectors = new ArrayList<>();
        // Real selectors for the invoked object-read path.
        selectors.add(method(
                "cubism.editor-model.model-source.current-instance",
                ModelSource.class,
                "currentInstance",
                desc(Model.class)));
        selectors.add(method(
                "cubism.editor-model.model-source.all-art-meshes",
                ModelSource.class,
                "allArtMeshes",
                "()Ljava/util/List;"));
        selectors.add(
                method("cubism.editor-model.model.all-art-meshes", Model.class, "allArtMeshes", "()Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSource.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.art-mesh.class", internal(ArtMesh.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.id", ArtMeshSource.class, "id", desc(Id.class)));
        selectors.add(
                method("cubism.editor-model.art-mesh.source", ArtMesh.class, "source", desc(ArtMeshSource.class)));
        selectors.add(method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.model.class", internal(Model.class)));
        // Real selectors for the PSD snapshot chain.
        selectors.add(method(
                "cubism.editor-model.model-source.texture-manager",
                ModelSource.class,
                "textureManager",
                desc(TextureManager.class)));
        selectors.add(method(
                "cubism.editor-model.texture-manager.raw-images",
                TextureManager.class,
                "rawImages",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-model.layered-image-wrapper.image", Wrapper.class, "image", desc(LayeredImage.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.layered-image.class", internal(LayeredImage.class)));
        selectors.add(method("cubism.editor-model.layered-image.guid", LayeredImage.class, "guid", desc(Id.class)));
        selectors.add(
                method("cubism.editor-model.layered-image.psd-file", LayeredImage.class, "psdFile", desc(File.class)));
        selectors.add(method(
                "cubism.editor-model.layered-image.children", LayeredImage.class, "children", "()Ljava/util/List;"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.layer-entry.class", internal(LayerEntry.class)));
        selectors.add(method("cubism.editor-model.layer-entry.guid", LayerEntry.class, "guid", desc(Id.class)));
        selectors.add(method("cubism.editor-model.layer-entry.name", LayerEntry.class, "name", "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.layer-entry.visible", LayerEntry.class, "visible", "()Z"));
        selectors.add(method("cubism.editor-model.layer-entry.clipping", LayerEntry.class, "clipping", "()Z"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.layer-group.class", internal(LayerGroup.class)));
        selectors.add(
                method("cubism.editor-model.layer-group.children", LayerGroup.class, "children", "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.art-mesh-source.texture-input-extension",
                ArtMeshSource.class,
                "textureInputExtension",
                desc(Extension.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-input-extension.class", internal(Extension.class)));
        selectors.add(method(
                "cubism.editor-model.texture-input-extension.model-image-input",
                Extension.class,
                "modelImageInput",
                desc(Input.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-input-model-image.class", internal(Input.class)));
        selectors.add(method(
                "cubism.editor-model.texture-input-model-image.model-image",
                Input.class,
                "modelImage",
                desc(ModelImage.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.model-image.class", internal(ModelImage.class)));
        selectors.add(method(
                "cubism.editor-model.model-image.current-layer-input-data",
                ModelImage.class,
                "currentLayerInputData",
                "()Ljava/util/List;"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.layer-input-data.class", internal(InputData.class)));
        selectors.add(
                method("cubism.editor-model.layer-input-data.layer", InputData.class, "layer", desc(LayerEntry.class)));
        // Placeholders for the remaining object-read contract aliases; they are
        // demanded by the object-read gate but never invoked on this path.
        for (String alias : EditorObjectReadSelectorContract.REQUIRED_ALIASES) {
            if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                selectors.add(StaticSelector.classSelector(alias, "java/lang/Object"));
            }
        }
        return List.copyOf(selectors);
    }

    private static final class Fixture {
        final ModelSource source = new ModelSource();
        final Model model = new Model();
        final TextureManager textureManager = new TextureManager();
        final LayeredImage image = new LayeredImage("PSD-1");
        final ArtMeshSource mesh = new ArtMeshSource("ArtMeshFace");

        Fixture() {
            source.textureManager = textureManager;
            textureManager.rawImages = new ArrayList<>(List.of(new Wrapper(image)));
            source.meshes.add(mesh);
            model.meshes.add(new ArtMesh(mesh));
        }

        LayerEntry layer(final String guid, final String name, final boolean clipping) {
            return new LayerEntry(new Id(guid), name, true, clipping);
        }

        LayerGroup group(final String guid, final LayerEntry... children) {
            return new LayerGroup(new Id(guid), guid, children);
        }
    }

    public static final class ModelSource {
        final List<ArtMeshSource> meshes = new ArrayList<>();
        TextureManager textureManager;

        public Model currentInstance() {
            return null;
        }

        public List<ArtMeshSource> allArtMeshes() {
            return meshes;
        }

        public TextureManager textureManager() {
            return textureManager;
        }
    }

    public static final class Model {
        final List<ArtMesh> meshes = new ArrayList<>();

        public List<ArtMesh> allArtMeshes() {
            return meshes;
        }
    }

    public static final class ArtMesh {
        final ArtMeshSource source;

        ArtMesh(final ArtMeshSource source) {
            this.source = source;
        }

        public ArtMeshSource source() {
            return source;
        }
    }

    public static final class ArtMeshSource {
        final Id id;
        final List<InputData> inputData = new ArrayList<>();
        Extension extension;

        ArtMeshSource(final String id) {
            this.id = new Id(id);
        }

        public Id id() {
            return id;
        }

        public Extension textureInputExtension() {
            return extension;
        }

        LayerEntry layer(final String guid) {
            if (extension == null) {
                extension = new Extension();
            }
            final LayerEntry entry = new LayerEntry(new Id(guid), guid, true, false);
            extension.input.modelImage.inputData.add(new InputData(entry));
            return entry;
        }
    }

    public static final class Extension {
        final Input input = new Input();

        public Input modelImageInput() {
            return input;
        }
    }

    public static final class Input {
        final ModelImage modelImage = new ModelImage();

        public ModelImage modelImage() {
            return modelImage;
        }
    }

    public static final class ModelImage {
        final List<InputData> inputData = new ArrayList<>();

        public List<InputData> currentLayerInputData() {
            return inputData;
        }
    }

    public static final class InputData {
        final LayerEntry layer;

        InputData(final LayerEntry layer) {
            this.layer = layer;
        }

        public LayerEntry layer() {
            return layer;
        }
    }

    public static final class TextureManager {
        Object rawImages = new ArrayList<>();

        public Object rawImages() {
            return rawImages;
        }
    }

    public static final class Wrapper {
        final LayeredImage image;

        Wrapper(final LayeredImage image) {
            this.image = image;
        }

        public LayeredImage image() {
            return image;
        }
    }

    public static final class LayeredImage {
        final Id guid;
        final File psdFile = new File("textures/source.psd");
        final List<Object> children = new ArrayList<>();

        LayeredImage(final String guid) {
            this.guid = new Id(guid);
        }

        public Id guid() {
            return guid;
        }

        public File psdFile() {
            return psdFile;
        }

        public List<Object> children() {
            return children;
        }
    }

    public static class LayerEntry {
        final Id guid;
        final String name;
        final boolean visible;
        final boolean clipping;
        int guidCalls;
        int clippingCalls;

        LayerEntry(final Id guid, final String name, final boolean visible, final boolean clipping) {
            this.guid = guid;
            this.name = name;
            this.visible = visible;
            this.clipping = clipping;
        }

        public Id guid() {
            guidCalls++;
            return guid;
        }

        public String name() {
            return name;
        }

        public boolean visible() {
            return visible;
        }

        public boolean clipping() {
            clippingCalls++;
            return clipping;
        }
    }

    public static final class LayerGroup extends LayerEntry {
        final List<LayerEntry> children = new ArrayList<>();

        LayerGroup(final Id guid, final String name, final LayerEntry... children) {
            super(guid, name, true, false);
            this.children.addAll(List.of(children));
        }

        public List<LayerEntry> children() {
            return children;
        }
    }

    public static final class Id {
        final String value;
        int valueCalls;

        Id(final String value) {
            this.value = value;
        }

        public String value() {
            valueCalls++;
            return value;
        }
    }
}
