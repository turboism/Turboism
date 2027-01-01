package dev.turboism.adapter.cubism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.workspace.ClipMaskReadAdapter;
import dev.turboism.adapter.cubism.workspace.VerifiedClipMaskHostOperations;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.ClipMaskTargetKind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class VerifiedClipMaskHostOperationsTest {

    @AfterEach
    void clearSyntheticSingleton() {
        SyntheticApp.instance = null;
    }

    @Test
    void convertsClipMasksPreservingOrderDuplicatesAndInverted() {
        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(List.of(
                new ArtMesh(
                        new DrawableGuid("target-a"),
                        List.of(new DrawableGuid("mask-2"), new DrawableGuid("mask-1"), new DrawableGuid("mask-2")),
                        true),
                new ArtMesh(new DrawableGuid("skipped"), List.of(), false),
                new ArtMesh(new DrawableGuid("target-b"), List.of(new DrawableGuid("mask-3")), false)))));
        ClipMaskReadAdapter adapter = adapter(resolver());

        var result = adapter.clipMasks();

        assertTrue(result.isAvailable());
        var snapshots = result.value().orElseThrow();
        assertEquals(2, snapshots.size());
        assertEquals("target-a", snapshots.get(0).targetMeshId());
        assertEquals(List.of("mask-2", "mask-1", "mask-2"), snapshots.get(0).orderedMaskSourceIds());
        assertTrue(snapshots.get(0).inverted());
        assertEquals(ClipMaskTargetKind.ART_MESH, snapshots.get(0).targetKind());
        assertEquals("target-b", snapshots.get(1).targetMeshId());
        assertFalse(snapshots.get(1).inverted());
        assertEquals(ClipMaskTargetKind.ART_MESH, snapshots.get(1).targetKind());
    }

    @Test
    void collectsArtMeshAndArtPathOnPre53WithoutPartOrAliasSelectors() {
        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(
                List.of(new ArtMesh(new DrawableGuid("mesh-1"), List.of(new DrawableGuid("mask-1")), false)),
                List.of(
                        new ArtPath(new DrawableGuid("path-1"), List.of(new DrawableGuid("mask-1")), true),
                        new ArtPath(new DrawableGuid("path-empty"), List.of(), false)),
                List.of(new Part(new PartGuid("part-1"), true, List.of(new DrawableGuid("mask-1")), false)),
                List.of(new Alias(new AliasGuid("alias-1"), true, List.of(new DrawableGuid("mask-1")), false)))));
        ClipMaskReadAdapter adapter =
                ClipMaskReadAdapter.Impl.connected(new VerifiedClipMaskHostOperations(resolver(), "5.2.03"));

        var result = adapter.clipMasks();

        assertTrue(result.isAvailable());
        var snapshots = result.value().orElseThrow();
        assertEquals(2, snapshots.size());
        assertEquals("mesh-1", snapshots.get(0).targetMeshId());
        assertEquals(ClipMaskTargetKind.ART_MESH, snapshots.get(0).targetKind());
        assertEquals("path-1", snapshots.get(1).targetMeshId());
        assertEquals(ClipMaskTargetKind.ART_PATH, snapshots.get(1).targetKind());
        assertTrue(snapshots.get(1).inverted());
    }

    @Test
    void collectsAllFourTargetKindsOn53AndSkipsNonOffscreenOrEmptyPartsAndAliases() {
        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(
                List.of(new ArtMesh(new DrawableGuid("mesh-1"), List.of(new DrawableGuid("mask-1")), false)),
                List.of(new ArtPath(new DrawableGuid("path-1"), List.of(new DrawableGuid("mask-1")), false)),
                List.of(
                        new Part(new PartGuid("part-offscreen"), true, List.of(new DrawableGuid("mask-1")), true),
                        new Part(new PartGuid("part-not-offscreen"), false, List.of(new DrawableGuid("mask-1")), false),
                        new Part(new PartGuid("part-empty"), true, List.of(), false)),
                List.of(
                        new Alias(new AliasGuid("alias-offscreen"), true, List.of(new DrawableGuid("mask-2")), false),
                        new Alias(
                                new AliasGuid("alias-not-offscreen"),
                                false,
                                List.of(new DrawableGuid("mask-2")),
                                false),
                        new Alias(new AliasGuid("alias-empty"), true, List.of(), false)))));
        ClipMaskReadAdapter adapter = ClipMaskReadAdapter.Impl.connected(
                new VerifiedClipMaskHostOperations(resolverWith53Offscreen(), "5.3.05"));

        var result = adapter.clipMasks();

        assertTrue(result.isAvailable());
        var snapshots = result.value().orElseThrow();
        assertEquals(4, snapshots.size());
        assertEquals("mesh-1", snapshots.get(0).targetMeshId());
        assertEquals(ClipMaskTargetKind.ART_MESH, snapshots.get(0).targetKind());
        assertEquals("path-1", snapshots.get(1).targetMeshId());
        assertEquals(ClipMaskTargetKind.ART_PATH, snapshots.get(1).targetKind());
        assertEquals("part-offscreen", snapshots.get(2).targetMeshId());
        assertEquals(ClipMaskTargetKind.PART, snapshots.get(2).targetKind());
        assertTrue(snapshots.get(2).inverted());
        assertEquals("alias-offscreen", snapshots.get(3).targetMeshId());
        assertEquals(ClipMaskTargetKind.ALIAS, snapshots.get(3).targetKind());
        assertFalse(snapshots.get(3).inverted());
    }

    @Test
    void returnsAvailableEmptyForAbsentOrNonModelingDocumentAndEmptySources() {
        SyntheticApp.instance = new SyntheticApp(null);
        assertEquals(List.of(), adapter(resolver()).clipMasks().value().orElseThrow());

        SyntheticApp.instance = new SyntheticApp(new OtherDocument());
        assertEquals(List.of(), adapter(resolver()).clipMasks().value().orElseThrow());

        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(null));
        assertEquals(List.of(), adapter(resolver()).clipMasks().value().orElseThrow());

        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(List.of())));
        assertEquals(List.of(), adapter(resolver()).clipMasks().value().orElseThrow());
    }

    @Test
    void wrongSingletonTypeIsValidationFailureAndMissingClassAliasIsMappingNotVerified() {
        SyntheticApp.instance = new SyntheticApp(null);
        VerifiedMemberResolver wrongSingletonResolver = resolver(StaticSelector.staticMethod(
                "cubism.clipmask.app-controller.instance",
                name(WrongSingletonProvider.class),
                "instance",
                "()Ljava/lang/Object;",
                StaticSelector.ACCESS_PUBLIC));
        assertDiagnostic(SafeModeDiagnostic.Code.VALIDATION_FAILURE, adapter(wrongSingletonResolver));

        assertDiagnostic(
                SafeModeDiagnostic.Code.MAPPING_NOT_VERIFIED,
                adapter(resolverWithout("cubism.clipmask.app-controller.class")));
    }

    @Test
    void wrongDocumentTypeIsValidationFailure() {
        SyntheticApp.instance = new SyntheticApp(new Object());
        assertDiagnostic(SafeModeDiagnostic.Code.VALIDATION_FAILURE, adapter(resolver()));
    }

    @Test
    void wrongMeshNullBlankGuidAndNonIterableClipListFailWithoutPartialResults() {
        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(List.of(
                new ArtMesh(new DrawableGuid("valid"), List.of(new DrawableGuid("mask")), false), new WrongMesh()))));
        assertDiagnostic(SafeModeDiagnostic.Code.VALIDATION_FAILURE, adapter(resolver()));

        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(
                List.of(new ArtMesh(new DrawableGuid("valid"), java.util.Arrays.asList((DrawableGuid) null), false)))));
        assertDiagnostic(SafeModeDiagnostic.Code.VALIDATION_FAILURE, adapter(resolver()));

        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(
                List.of(new ArtMesh(new DrawableGuid(" "), List.of(new DrawableGuid("mask")), false)))));
        assertDiagnostic(SafeModeDiagnostic.Code.VALIDATION_FAILURE, adapter(resolver()));

        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(List.of(new BadClipListMesh()))));
        assertDiagnostic(SafeModeDiagnostic.Code.VALIDATION_FAILURE, adapter(resolver()));
    }

    @Test
    void hostInvocationFailureIsValidationFailureAndMissingAliasIsMappingNotVerified() {
        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(List.of(new ThrowingMesh()))));
        assertDiagnostic(SafeModeDiagnostic.Code.VALIDATION_FAILURE, adapter(resolver()));

        SyntheticApp.instance = new SyntheticApp(new ModelingDocument(new ModelSource(
                List.of(new ArtMesh(new DrawableGuid("target"), List.of(new DrawableGuid("mask")), false)))));
        assertDiagnostic(
                SafeModeDiagnostic.Code.MAPPING_NOT_VERIFIED,
                adapter(resolverWithout("cubism.clipmask.drawable-source.guid")));
    }

    private static void assertDiagnostic(final SafeModeDiagnostic.Code code, final ClipMaskReadAdapter adapter) {
        var result = adapter.clipMasks();
        assertFalse(result.isAvailable());
        assertTrue(result.value().isEmpty());
        assertEquals(code, result.diagnostic().orElseThrow().code());
    }

    private static ClipMaskReadAdapter adapter(final VerifiedMemberResolver resolver) {
        return ClipMaskReadAdapter.Impl.connected(new VerifiedClipMaskHostOperations(resolver, "5.3.02"));
    }

    private static VerifiedMemberResolver resolver() {
        return resolverWithout("");
    }

    private static VerifiedMemberResolver resolver(final StaticSelector appInstanceSelector) {
        return resolverWithout("", appInstanceSelector);
    }

    private static VerifiedMemberResolver resolverWithout(final String omittedAlias) {
        final String app = name(SyntheticApp.class);
        return resolverWithout(
                omittedAlias,
                StaticSelector.staticMethod(
                        "cubism.clipmask.app-controller.instance",
                        app,
                        "instance",
                        "()L" + app + ";",
                        StaticSelector.ACCESS_PUBLIC));
    }

    private static VerifiedMemberResolver resolverWithout(
            final String omittedAlias, final StaticSelector appInstanceSelector) {
        return resolverWithSelectors(omittedAlias, appInstanceSelector, false);
    }

    private static VerifiedMemberResolver resolverWith53Offscreen() {
        final String app = name(SyntheticApp.class);
        return resolverWithSelectors(
                "",
                StaticSelector.staticMethod(
                        "cubism.clipmask.app-controller.instance",
                        app,
                        "instance",
                        "()L" + app + ";",
                        StaticSelector.ACCESS_PUBLIC),
                true);
    }

    private static VerifiedMemberResolver resolverWithSelectors(
            final String omittedAlias, final StaticSelector appInstanceSelector, final boolean include53Offscreen) {
        final String app = name(SyntheticApp.class);
        final String document = name(Document.class);
        final String modeling = name(ModelingDocument.class);
        final String modelSource = name(ModelSource.class);
        final String artMesh = name(ArtMesh.class);
        final String artPath = name(ArtPath.class);
        final String part = name(Part.class);
        final String partGuid = name(PartGuid.class);
        final String alias = name(Alias.class);
        final String aliasGuid = name(AliasGuid.class);
        final String drawable = name(DrawableSource.class);
        final String drawableGuid = name(DrawableGuid.class);
        final String guid = name(Guid.class);
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                StaticSelector.classSelector("cubism.clipmask.app-controller.class", app),
                appInstanceSelector,
                StaticSelector.method(
                        "cubism.clipmask.app-controller.current-document",
                        app,
                        "currentDocument",
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.clipmask.document.class", document),
                StaticSelector.classSelector("cubism.clipmask.modeling-document.class", modeling),
                StaticSelector.method(
                        "cubism.clipmask.modeling-document.model-source",
                        modeling,
                        "modelSource",
                        "()L" + modelSource + ";",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.clipmask.model-source.class", modelSource),
                StaticSelector.method(
                        "cubism.clipmask.model-source.all-art-meshes",
                        modelSource,
                        "allArtMeshes",
                        "()Ljava/util/List;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.clipmask.model-source.all-art-paths",
                        modelSource,
                        "allArtPaths",
                        "()Ljava/util/List;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.clipmask.art-mesh-source.class", artMesh),
                StaticSelector.classSelector("cubism.clipmask.art-path-source.class", artPath),
                StaticSelector.classSelector("cubism.clipmask.drawable-source.class", drawable),
                StaticSelector.method(
                        "cubism.clipmask.drawable-source.guid",
                        drawable,
                        "guid",
                        "()L" + drawableGuid + ";",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.clipmask.drawable-source.clip-guid-list",
                        drawable,
                        "clipGuidList",
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.clipmask.drawable-source.invert-clipping-mask",
                        drawable,
                        "inverted",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.clipmask.drawable-guid.class", drawableGuid),
                StaticSelector.classSelector("cubism.clipmask.guid.class", guid),
                StaticSelector.method(
                        "cubism.clipmask.guid.value",
                        guid,
                        "uuidString",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC)));
        if (include53Offscreen) {
            selectors.addAll(List.of(
                    StaticSelector.method(
                            "cubism.clipmask.model-source.all-parts",
                            modelSource,
                            "allParts",
                            "()Ljava/util/List;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.classSelector("cubism.clipmask.part-source.class", part),
                    StaticSelector.classSelector("cubism.clipmask.part-guid.class", partGuid),
                    StaticSelector.method(
                            "cubism.clipmask.part-source.guid",
                            part,
                            "guid",
                            "()L" + partGuid + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            "cubism.clipmask.part-source.use-offscreen",
                            part,
                            "useOffscreen",
                            "()Z",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            "cubism.clipmask.part-source.clip-guid-list",
                            part,
                            "clipGuidList",
                            "()Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            "cubism.clipmask.part-source.invert-clipping-mask",
                            part,
                            "inverted",
                            "()Z",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            "cubism.clipmask.model-source.all-aliases",
                            modelSource,
                            "allAliases",
                            "()Ljava/util/List;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.classSelector("cubism.clipmask.alias-source.class", alias),
                    StaticSelector.classSelector("cubism.clipmask.alias-guid.class", aliasGuid),
                    StaticSelector.method(
                            "cubism.clipmask.alias-source.guid",
                            alias,
                            "guid",
                            "()L" + aliasGuid + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            "cubism.clipmask.alias-source.use-offscreen",
                            alias,
                            "useOffscreen",
                            "()Z",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            "cubism.clipmask.alias-source.clip-guid-list",
                            alias,
                            "clipGuidList",
                            "()Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            "cubism.clipmask.alias-source.invert-clipping-mask",
                            alias,
                            "inverted",
                            "()Z",
                            StaticSelector.ACCESS_PUBLIC)));
        }
        return TestVerifiedResolvers.create(
                ClipMaskReadAdapter.ADAPTER_SLICE_ID,
                java.util.Set.of(ClipMaskReadAdapter.CAPABILITY_ID),
                selectors.stream()
                        .filter(selector -> !selector.alias().equals(omittedAlias))
                        .toList(),
                SyntheticApp.class.getClassLoader());
    }

    private static String name(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public interface Document {}

    public static final class OtherDocument implements Document {}

    public static final class WrongSingletonProvider {
        public static Object instance() {
            return new Object();
        }
    }

    public static final class SyntheticApp {
        private static SyntheticApp instance;
        private final Object document;

        SyntheticApp(Object document) {
            this.document = document;
        }

        public static SyntheticApp instance() {
            return instance;
        }

        public Object currentDocument() {
            return document;
        }
    }

    public static final class ModelingDocument implements Document {
        private final ModelSource modelSource;

        ModelingDocument(ModelSource modelSource) {
            this.modelSource = modelSource;
        }

        public ModelSource modelSource() {
            return modelSource;
        }
    }

    public static final class ModelSource {
        private final List<?> allArtMeshes;
        private final List<?> allArtPaths;
        private final List<?> allParts;
        private final List<?> allAliases;

        ModelSource(List<?> allArtMeshes) {
            this(allArtMeshes, List.of(), List.of(), List.of());
        }

        ModelSource(List<?> allArtMeshes, List<?> allArtPaths, List<?> allParts, List<?> allAliases) {
            this.allArtMeshes = allArtMeshes;
            this.allArtPaths = allArtPaths;
            this.allParts = allParts;
            this.allAliases = allAliases;
        }

        public List<?> allArtMeshes() {
            return allArtMeshes;
        }

        public List<?> allArtPaths() {
            return allArtPaths;
        }

        public List<?> allParts() {
            return allParts;
        }

        public List<?> allAliases() {
            return allAliases;
        }
    }

    public static class DrawableSource {
        private final DrawableGuid guid;
        private final Object clipGuidList;
        private final boolean inverted;

        DrawableSource(DrawableGuid guid, Object clipGuidList, boolean inverted) {
            this.guid = guid;
            this.clipGuidList = clipGuidList;
            this.inverted = inverted;
        }

        public DrawableGuid guid() {
            return guid;
        }

        public Object clipGuidList() {
            return clipGuidList;
        }

        public boolean inverted() {
            return inverted;
        }
    }

    public static class ArtMesh extends DrawableSource {
        ArtMesh(DrawableGuid guid, Object clipGuidList, boolean inverted) {
            super(guid, clipGuidList, inverted);
        }
    }

    public static class ArtPath extends DrawableSource {
        ArtPath(DrawableGuid guid, Object clipGuidList, boolean inverted) {
            super(guid, clipGuidList, inverted);
        }
    }

    public static final class Part {
        private final PartGuid guid;
        private final boolean useOffscreen;
        private final Object clipGuidList;
        private final boolean inverted;

        Part(PartGuid guid, boolean useOffscreen, Object clipGuidList, boolean inverted) {
            this.guid = guid;
            this.useOffscreen = useOffscreen;
            this.clipGuidList = clipGuidList;
            this.inverted = inverted;
        }

        public PartGuid guid() {
            return guid;
        }

        public boolean useOffscreen() {
            return useOffscreen;
        }

        public Object clipGuidList() {
            return clipGuidList;
        }

        public boolean inverted() {
            return inverted;
        }
    }

    public static final class Alias {
        private final AliasGuid guid;
        private final boolean useOffscreen;
        private final Object clipGuidList;
        private final boolean inverted;

        Alias(AliasGuid guid, boolean useOffscreen, Object clipGuidList, boolean inverted) {
            this.guid = guid;
            this.useOffscreen = useOffscreen;
            this.clipGuidList = clipGuidList;
            this.inverted = inverted;
        }

        public AliasGuid guid() {
            return guid;
        }

        public boolean useOffscreen() {
            return useOffscreen;
        }

        public Object clipGuidList() {
            return clipGuidList;
        }

        public boolean inverted() {
            return inverted;
        }
    }

    public static final class WrongMesh {}

    public static final class BadClipListMesh extends ArtMesh {
        BadClipListMesh() {
            super(new DrawableGuid("target"), new Object(), false);
        }
    }

    public static final class ThrowingMesh extends ArtMesh {
        ThrowingMesh() {
            super(new DrawableGuid("target"), List.of(new DrawableGuid("mask")), false);
        }

        @Override
        public DrawableGuid guid() {
            throw new IllegalStateException("private-host-detail");
        }
    }

    public static class Guid {
        private final String uuidString;

        Guid(String uuidString) {
            this.uuidString = uuidString;
        }

        public String uuidString() {
            return uuidString;
        }
    }

    public static final class DrawableGuid extends Guid {
        DrawableGuid(String uuidString) {
            super(uuidString);
        }
    }

    public static final class PartGuid extends Guid {
        PartGuid(String uuidString) {
            super(uuidString);
        }
    }

    public static final class AliasGuid extends Guid {
        AliasGuid(String uuidString) {
            super(uuidString);
        }
    }
}
