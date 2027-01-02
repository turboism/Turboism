package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link MorphTargetUndoDecoder} host target-type preservation and operation mapping. */
class MorphTargetUndoDecoderTest {

    @Test
    void decodeAddPreservesHostTypeForAddAndRemoveAndFallsBackConservativelyToMorphTarget() {
        final VerifiedMemberResolver resolver = morphResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshDouble mesh = new ArtMeshDouble(new HostId("ArtMesh1"), "EyeL");
        final WarpDeformerDouble warp = new WarpDeformerDouble(new HostId("Warp1"), "FaceWarp");
        final RotationDeformerDouble rotation = new RotationDeformerDouble(new HostId("Rot1"), "HeadRot");
        final ArtPathDouble artPath = new ArtPathDouble(new HostId("Path1"), "HairLine");

        // 1. ART_MESH ADD -> DRAWABLE_MORPH_TARGET -> CREATE_DRAWABLE_MORPH_KEYFORM
        final HistoryEntryDetail addMesh = decode(registry, resolver, new AddMorphTargetDouble(mesh, true));
        assertEquals(HistoryAction.DetailLevel.FULL, addMesh.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, addMesh.changes().get(0).operation());
        assertEquals("DRAWABLE_MORPH_TARGET", addMesh.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), addMesh.targets().get(0).id());
        assertEquals(Optional.of("EyeL"), addMesh.targets().get(0).displayName());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(addMesh));

        // 2. WARP_DEFORMER ADD -> WARP_MORPH_TARGET -> CREATE_WARP_MORPH_KEYFORM
        final HistoryEntryDetail addWarp = decode(registry, resolver, new AddMorphTargetDouble(warp, true));
        assertEquals(HistoryAction.DetailLevel.FULL, addWarp.detailLevel());
        assertEquals("WARP_MORPH_TARGET", addWarp.targets().get(0).type());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.CREATE_WARP_MORPH_KEYFORM, Optional.of("Warp1")),
                NativeHistoryOperations.resolve(addWarp));

        // 3. ROTATION_DEFORMER ADD -> ROTATION_MORPH_TARGET -> CREATE_ROTATION_MORPH_KEYFORM
        final HistoryEntryDetail addRotation = decode(registry, resolver, new AddMorphTargetDouble(rotation, true));
        assertEquals(HistoryAction.DetailLevel.FULL, addRotation.detailLevel());
        assertEquals("ROTATION_MORPH_TARGET", addRotation.targets().get(0).type());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.CREATE_ROTATION_MORPH_KEYFORM, Optional.of("Rot1")),
                NativeHistoryOperations.resolve(addRotation));

        // 4. REMOVE on all 3 specialized targets stays UPDATE_BLEND_SHAPE_BINDING
        for (final Object hostObj : List.of(mesh, warp, rotation)) {
            final HistoryEntryDetail remove = decode(registry, resolver, new AddMorphTargetDouble(hostObj, false));
            assertEquals(HistoryChange.Operation.REMOVE, remove.changes().get(0).operation());
            assertEquals(
                    CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                    NativeHistoryOperations.resolve(remove).operation());
        }

        // 5. Other host type (ART_PATH) or null falls back conservatively to MORPH_TARGET
        final HistoryEntryDetail addArtPath = decode(registry, resolver, new AddMorphTargetDouble(artPath, true));
        assertEquals("MORPH_TARGET", addArtPath.targets().get(0).type());
        assertEquals(Optional.of("Path1"), addArtPath.targets().get(0).id());
        assertEquals(
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                NativeHistoryOperations.resolve(addArtPath).operation());

        final HistoryEntryDetail addNull = decode(registry, resolver, new AddMorphTargetDouble(null, true));
        assertEquals(HistoryAction.DetailLevel.PARTIAL, addNull.detailLevel());
        assertEquals("MORPH_TARGET", addNull.targets().get(0).type());
        assertTrue(addNull.targets().get(0).id().isEmpty());
        assertEquals(
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                NativeHistoryOperations.resolve(addNull).operation());
    }

    private static HistoryEntryDetail decode(
            final NativeHistoryDecoderRegistry registry, final VerifiedMemberResolver resolver, final Object entry) {
        return registry.decode(resolver, entry, "Morph target edit").detail().orElseThrow();
    }

    private static VerifiedMemberResolver morphResolver() {
        final String hostIdDesc = desc(HostId.class);
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector("cubism.editor-model.id.class", internal(HostId.class)),
                method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ControllableBase.class,
                        "id",
                        hostIdDesc),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        ControllableBase.class,
                        "localName",
                        "()Ljava/lang/String;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-path-source.class", internal(ArtPathDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.warp-source.class", internal(WarpDeformerDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.rotation-source.class", internal(RotationDeformerDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(HostId.class)),
                StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(HostId.class)),
                method("cubism.editor-model.part-source.id", HostId.class, "value", "()Ljava/lang/String;"),
                method("cubism.editor-model.part-id.value", HostId.class, "value", "()Ljava/lang/String;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.morph-target-add.class", internal(AddMorphTargetDouble.class)),
                method(
                        "cubism.editor-history.semantic.morph-target-add.obj",
                        AddMorphTargetDouble.class,
                        "obj",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.morph-target-add.is-add",
                        AddMorphTargetDouble.class,
                        "isAdd",
                        "()Z"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                MorphTargetUndoDecoderTest.class.getClassLoader());
    }

    public static final class HostId {
        private final String value;

        HostId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public abstract static class ControllableBase {
        private final HostId id;
        private final String localName;

        ControllableBase(final HostId id, final String localName) {
            this.id = id;
            this.localName = localName;
        }

        public HostId id() {
            return id;
        }

        public String localName() {
            return localName;
        }
    }

    public static final class ArtMeshDouble extends ControllableBase {
        ArtMeshDouble(final HostId id, final String localName) {
            super(id, localName);
        }
    }

    public static final class WarpDeformerDouble extends ControllableBase {
        WarpDeformerDouble(final HostId id, final String localName) {
            super(id, localName);
        }
    }

    public static final class RotationDeformerDouble extends ControllableBase {
        RotationDeformerDouble(final HostId id, final String localName) {
            super(id, localName);
        }
    }

    public static final class ArtPathDouble extends ControllableBase {
        ArtPathDouble(final HostId id, final String localName) {
            super(id, localName);
        }
    }

    public static final class AddMorphTargetDouble {
        private final Object obj;
        private final boolean isAdd;

        AddMorphTargetDouble(final Object obj, final boolean isAdd) {
            this.obj = obj;
            this.isAdd = isAdd;
        }

        public Object obj() {
            return obj;
        }

        public boolean isAdd() {
            return isAdd;
        }
    }
}
