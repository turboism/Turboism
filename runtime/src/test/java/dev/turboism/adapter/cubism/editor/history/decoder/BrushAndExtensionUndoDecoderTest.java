package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link BrushAndExtensionUndoDecoder} domain refinement and conservative fallback. */
class BrushAndExtensionUndoDecoderTest {

    @Test
    void decodeExtensionRefinesDeformPathAutoYureRotate3dAndFallsBackToExtension() {
        final VerifiedMemberResolver resolver = extensionResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final ControllableDouble owner = new ControllableDouble(new HostId("ArtMesh1"), "FaceMesh");

        // 1. DEFORM_PATH ADD -> CREATE_DEFORM_PATH
        final HistoryEntryDetail addDeformPath = decode(
                registry, resolver, new EditorExtensionAddRemoveDouble(true, new ControllerExtensionDouble(owner)));
        assertEquals(HistoryAction.DetailLevel.FULL, addDeformPath.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, addDeformPath.changes().get(0).operation());
        assertEquals("DEFORM_PATH", addDeformPath.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), addDeformPath.targets().get(0).id());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.CREATE_DEFORM_PATH, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(addDeformPath));

        // 2. DEFORM_PATH REMOVE -> DELETE_DEFORM_PATH
        final HistoryEntryDetail removeDeformPath = decode(
                registry, resolver, new EditorExtensionAddRemoveDouble(false, new ControllerExtensionDouble(owner)));
        assertEquals(HistoryAction.DetailLevel.FULL, removeDeformPath.detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                removeDeformPath.changes().get(0).operation());
        assertEquals("DEFORM_PATH", removeDeformPath.targets().get(0).type());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.DELETE_DEFORM_PATH, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(removeDeformPath));

        // 3. AUTO_YURE ADD -> UPDATE_AUTO_YURE_BINDING
        final HistoryEntryDetail addAutoYure = decode(
                registry, resolver, new EditorExtensionAddRemoveDouble(true, new AutoYureExtensionDouble(owner)));
        assertEquals(HistoryAction.DetailLevel.FULL, addAutoYure.detailLevel());
        assertEquals("AUTO_YURE", addAutoYure.targets().get(0).type());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_AUTO_YURE_BINDING, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(addAutoYure));

        // 4. ROTATE_3D REMOVE -> UPDATE_DEFORMER_PROPERTIES
        final HistoryEntryDetail removeRotate3d = decode(
                registry, resolver, new EditorExtensionAddRemoveDouble(false, new Rotate3DExtensionDouble(owner)));
        assertEquals(HistoryAction.DetailLevel.FULL, removeRotate3d.detailLevel());
        assertEquals("ROTATE_3D", removeRotate3d.targets().get(0).type());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(removeRotate3d));

        // 5. Unknown extension falls back conservatively to EXTENSION -> UPDATE_MODEL_SETTINGS
        final HistoryEntryDetail unknownExt = decode(
                registry,
                resolver,
                new EditorExtensionAddRemoveDouble(true, new UnknownExtensionDouble(new HostGuid("ext-9"))));
        assertEquals(HistoryAction.DetailLevel.FULL, unknownExt.detailLevel());
        assertEquals("EXTENSION", unknownExt.targets().get(0).type());
        assertEquals(Optional.of("ext-9"), unknownExt.targets().get(0).id());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_MODEL_SETTINGS, Optional.of("ext-9")),
                NativeHistoryOperations.resolve(unknownExt));

        // 6. Null extension falls back conservatively to PARTIAL EXTENSION without throwing
        final HistoryEntryDetail nullExt = decode(registry, resolver, new EditorExtensionAddRemoveDouble(true, null));
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nullExt.detailLevel());
        assertEquals("EXTENSION", nullExt.targets().get(0).type());
        assertTrue(nullExt.targets().get(0).id().isEmpty());
        assertEquals(
                CubismOperation.UPDATE_MODEL_SETTINGS,
                NativeHistoryOperations.resolve(nullExt).operation());
    }

    private static HistoryEntryDetail decode(
            final NativeHistoryDecoderRegistry registry, final VerifiedMemberResolver resolver, final Object entry) {
        return registry.decode(resolver, entry, "Extension edit").detail().orElseThrow();
    }

    private static VerifiedMemberResolver extensionResolver() {
        final String hostIdDesc = desc(HostId.class);
        final String hostGuidDesc = desc(HostGuid.class);
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector("cubism.editor-model.id.class", internal(HostId.class)),
                method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.guid.class", internal(HostGuid.class)),
                method("cubism.editor-model.guid.value", HostGuid.class, "value", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ControllableDouble.class,
                        "id",
                        hostIdDesc),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        ControllableDouble.class,
                        "localName",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.editable-mesh-extension.owner",
                        DomainExtensionDouble.class,
                        "owner",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.controller-extension.class", internal(ControllerExtensionDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.auto-yure-config-extension.class",
                        internal(AutoYureExtensionDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.rotate-3d-extension.class", internal(Rotate3DExtensionDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.editor-extension-add-remove.class",
                        internal(EditorExtensionAddRemoveDouble.class)),
                method(
                        "cubism.editor-history.semantic.editor-extension-add-remove.extension",
                        EditorExtensionAddRemoveDouble.class,
                        "extension",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.editor-extension-add-remove.is-add",
                        EditorExtensionAddRemoveDouble.class,
                        "isAdd",
                        "()Z"),
                method(
                        "cubism.editor-history.semantic.extension.guid",
                        UnknownExtensionDouble.class,
                        "guid",
                        hostGuidDesc));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                BrushAndExtensionUndoDecoderTest.class.getClassLoader());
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

    public static final class HostGuid {
        private final String value;

        HostGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class ControllableDouble {
        private final HostId id;
        private final String localName;

        ControllableDouble(final HostId id, final String localName) {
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

    public abstract static class DomainExtensionDouble {
        private final Object owner;

        DomainExtensionDouble(final Object owner) {
            this.owner = owner;
        }

        public Object owner() {
            return owner;
        }
    }

    public static final class ControllerExtensionDouble extends DomainExtensionDouble {
        ControllerExtensionDouble(final Object owner) {
            super(owner);
        }
    }

    public static final class AutoYureExtensionDouble extends DomainExtensionDouble {
        AutoYureExtensionDouble(final Object owner) {
            super(owner);
        }
    }

    public static final class Rotate3DExtensionDouble extends DomainExtensionDouble {
        Rotate3DExtensionDouble(final Object owner) {
            super(owner);
        }
    }

    public static final class UnknownExtensionDouble {
        private final HostGuid guid;

        UnknownExtensionDouble(final HostGuid guid) {
            this.guid = guid;
        }

        public HostGuid guid() {
            return guid;
        }
    }

    public static final class EditorExtensionAddRemoveDouble {
        private final boolean isAdd;
        private final Object extension;

        EditorExtensionAddRemoveDouble(final boolean isAdd, final Object extension) {
            this.isAdd = isAdd;
            this.extension = extension;
        }

        public boolean isAdd() {
            return isAdd;
        }

        public Object extension() {
            return extension;
        }
    }
}
