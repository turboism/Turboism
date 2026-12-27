package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link PropertyUndoDecoder} and {@link NativeHistoryOperations} handling for project
 * tree {@code PJWrapper_ModelImageWrapper} ({@code name}, {@code memo}) and
 * {@code PJWrapper_ModelImageGroupWrapper} ({@code name}) property edits.
 */
final class ProjectTreeModelImagePropertyUndoDecoderTest {

    private final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

    @Test
    void decodesModelImageWrapperRenameToUpdateModelTextures() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble wrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-1"), "BodyTexture", "Initial note");

        final NativeHistoryDecodeResult result = registry.decode(
                resolver, new PropertyUndoDouble("name", wrapper, "OldTexture", "BodyTexture"), "Rename model image");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(1, detail.targets().size());
        final HistoryTarget target = detail.targets().get(0);
        assertEquals("MODEL_IMAGE", target.type());
        assertEquals(Optional.of("img-guid-1"), target.id());
        assertEquals(Optional.of("BodyTexture"), target.displayName());
        assertEquals(1, detail.changes().size());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals(Optional.of("name"), change.property());
        assertEquals(Optional.of("OldTexture"), change.before());
        assertEquals(Optional.of("BodyTexture"), change.after());

        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(CubismOperation.UPDATE_MODEL_TEXTURES, resolution.operation());
        assertEquals(Optional.of("img-guid-1"), resolution.subjectId());
    }

    @Test
    void decodesModelImageWrapperMemoEditToUpdateModelTextures() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble wrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-2"), "FaceTexture", "Updated memo");

        final NativeHistoryDecodeResult result = registry.decode(
                resolver, new PropertyUndoDouble("memo", wrapper, "Old memo", "Updated memo"), "Edit image memo");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("MODEL_IMAGE", detail.targets().get(0).type());
        assertEquals(Optional.of("img-guid-2"), detail.targets().get(0).id());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals(Optional.of("memo"), change.property());
        assertEquals(Optional.of("Old memo"), change.before());
        assertEquals(Optional.of("Updated memo"), change.after());

        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(CubismOperation.UPDATE_MODEL_TEXTURES, resolution.operation());
        assertEquals(Optional.of("img-guid-2"), resolution.subjectId());
    }

    @Test
    void decodesEmptyAndClearedMemoWithoutValueCodecUnavailable() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble wrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-3"), "HairTexture", "");

        final NativeHistoryDecodeResult addedMemo =
                registry.decode(resolver, new PropertyUndoDouble("memo", wrapper, "", "First memo"), "Set image memo");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, addedMemo.outcome());
        final HistoryEntryDetail addedDetail = addedMemo.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, addedDetail.detailLevel());
        assertEquals(Optional.of("history.before-value-unavailable"), addedDetail.degradationCode());
        assertEquals(Optional.empty(), addedDetail.changes().get(0).before());
        assertEquals(Optional.of("First memo"), addedDetail.changes().get(0).after());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(addedDetail).operation());

        final NativeHistoryDecodeResult clearedMemo = registry.decode(
                resolver, new PropertyUndoDouble("memo", wrapper, "First memo", ""), "Clear image memo");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, clearedMemo.outcome());
        final HistoryEntryDetail clearedDetail = clearedMemo.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, clearedDetail.detailLevel());
        assertEquals(Optional.of("history.after-value-unavailable"), clearedDetail.degradationCode());
        assertEquals(Optional.of("First memo"), clearedDetail.changes().get(0).before());
        assertEquals(Optional.empty(), clearedDetail.changes().get(0).after());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(clearedDetail).operation());

        final NativeHistoryDecodeResult blankName =
                registry.decode(resolver, new PropertyUndoDouble("name", wrapper, "HairTexture", ""), "Blank name");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, blankName.outcome());
        assertEquals("history.value-codec-unavailable", blankName.diagnosticId());
    }

    @Test
    void decodesModelImageGroupWrapperRenameAndFallbackId() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageGroupWrapperDouble namedGroup =
                new ProjectTreeModelImageGroupWrapperDouble("CharacterGroup");

        final NativeHistoryDecodeResult namedResult = registry.decode(
                resolver,
                new PropertyUndoDouble("name", namedGroup, "OldGroup", "CharacterGroup"),
                "Rename image group");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, namedResult.outcome());
        final HistoryEntryDetail namedDetail = namedResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, namedDetail.detailLevel());
        assertEquals("MODEL_IMAGE_GROUP", namedDetail.targets().get(0).type());
        assertEquals(Optional.of("CharacterGroup"), namedDetail.targets().get(0).id());
        assertEquals(Optional.of("CharacterGroup"), namedDetail.targets().get(0).displayName());
        assertEquals(Optional.of("name"), namedDetail.changes().get(0).property());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(namedDetail).operation());

        final ProjectTreeModelImageGroupWrapperDouble unnamedGroup = new ProjectTreeModelImageGroupWrapperDouble("");
        final NativeHistoryDecodeResult fallbackResult = registry.decode(
                resolver, new PropertyUndoDouble("name", unnamedGroup, "OldGroup", "NewGroup"), "Rename image group");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, fallbackResult.outcome());
        final HistoryEntryDetail fallbackDetail = fallbackResult.detail().orElseThrow();
        assertEquals(
                Optional.of("model-image-group"),
                fallbackDetail.targets().get(0).id());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(fallbackDetail).operation());
    }

    @Test
    void failsClosedOnControlCharactersAndUnauthorizedProperties() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble imageWrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-4"), "Eyes", "Memo");
        final ProjectTreeModelImageGroupWrapperDouble groupWrapper =
                new ProjectTreeModelImageGroupWrapperDouble("MainGroup");

        final NativeHistoryDecodeResult controlCharResult = registry.decode(
                resolver, new PropertyUndoDouble("memo", imageWrapper, "Old", "Bad\u0000Memo"), "Control char memo");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, controlCharResult.outcome());
        assertEquals("history.value-codec-unavailable", controlCharResult.diagnosticId());

        final NativeHistoryDecodeResult tabInMemoResult = registry.decode(
                resolver, new PropertyUndoDouble("memo", imageWrapper, "Old", "Bad\tMemo"), "Tab char memo");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, tabInMemoResult.outcome());
        assertEquals("history.value-codec-unavailable", tabInMemoResult.diagnosticId());

        final NativeHistoryDecodeResult tabOnlyMemoResult =
                registry.decode(resolver, new PropertyUndoDouble("memo", imageWrapper, "Old", "\t"), "Tab-only memo");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, tabOnlyMemoResult.outcome());
        assertEquals("history.value-codec-unavailable", tabOnlyMemoResult.diagnosticId());

        final ProjectTreeModelImageGroupWrapperDouble tabNamedGroup =
                new ProjectTreeModelImageGroupWrapperDouble("Bad\tGroup");
        final NativeHistoryDecodeResult tabTargetNameResult = registry.decode(
                resolver,
                new PropertyUndoDouble("name", tabNamedGroup, "OldGroup", "CleanGroup"),
                "Rename group with tab in wrapper name");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, tabTargetNameResult.outcome());
        final HistoryTarget tabGroupTarget =
                tabTargetNameResult.detail().orElseThrow().targets().get(0);
        assertEquals(Optional.of("model-image-group"), tabGroupTarget.id());
        assertEquals(Optional.empty(), tabGroupTarget.displayName());

        final NativeHistoryDecodeResult unmappedGroupMemo = registry.decode(
                resolver, new PropertyUndoDouble("memo", groupWrapper, "Old", "New"), "Group memo edit");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unmappedGroupMemo.outcome());
        assertEquals("history.semantic-operation-unmapped", unmappedGroupMemo.diagnosticId());

        final NativeHistoryDecodeResult unmappedProperty = registry.decode(
                resolver, new PropertyUndoDouble("opacity", imageWrapper, 1.0, 0.5), "Unauthorized property");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unmappedProperty.outcome());
        assertEquals("history.semantic-operation-unmapped", unmappedProperty.diagnosticId());
    }

    private static VerifiedMemberResolver resolverWithTextureResources() {
        final List<StaticSelector> s = new ArrayList<>();
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.property.class", internal(PropertyUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.property.name",
                PropertyUndoDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.property.object",
                PropertyUndoDouble.class,
                "getObject",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.property.previous",
                PropertyUndoDouble.class,
                "getPrevious",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.property.post",
                PropertyUndoDouble.class,
                "getPost",
                "()Ljava/lang/Object;"));

        s.add(method("cubism.editor-model.guid.value", GuidDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-atlas.class", internal(TextureAtlasDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-atlas.guid", TextureAtlasDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-atlas.name", TextureAtlasDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector("cubism.editor-model.model-image.class", internal(ModelImageDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image.guid", ModelImageDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image.name", ModelImageDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.project-tree-model-image-wrapper.class",
                internal(ProjectTreeModelImageWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-wrapper.guid",
                ProjectTreeModelImageWrapperDouble.class,
                "getGuid",
                desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-wrapper.name",
                ProjectTreeModelImageWrapperDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.project-tree-model-image-group-wrapper.class",
                internal(ProjectTreeModelImageGroupWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-group-wrapper.name",
                ProjectTreeModelImageGroupWrapperDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.layered-image-wrapper.class", internal(LayeredImageWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image-wrapper.image",
                LayeredImageWrapperDouble.class,
                "getImage",
                desc(LayeredImageDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image.guid", LayeredImageDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image.name", LayeredImageDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.layer-selector-map.class", internal(LayerSelectorMapDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.model-image-filter-env.class", internal(ModelImageFilterEnvDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image-filter-env.current-image-guid",
                ModelImageFilterEnvDouble.class,
                "getCurrentImageGuid",
                desc(GuidDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-input-model-image.class", internal(TextureInputModelImageDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-input-model-image.model-image-guid",
                TextureInputModelImageDouble.class,
                "getModelImageGuid",
                desc(GuidDouble.class)));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                s,
                ProjectTreeModelImagePropertyUndoDecoderTest.class.getClassLoader());
    }

    private static String desc(final Class<?> returnType) {
        return "()L" + internal(returnType) + ";";
    }

    public static final class PropertyUndoDouble {
        private final String name;
        private final Object object;
        private final Object previous;
        private final Object post;

        PropertyUndoDouble(final String name, final Object object, final Object previous, final Object post) {
            this.name = name;
            this.object = object;
            this.previous = previous;
            this.post = post;
        }

        public String getName() {
            return name;
        }

        public Object getObject() {
            return object;
        }

        public Object getPrevious() {
            return previous;
        }

        public Object getPost() {
            return post;
        }
    }

    public static final class GuidDouble {
        private final String value;

        GuidDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class TextureAtlasDouble {
        public GuidDouble getGuid() {
            return new GuidDouble("atlas-1");
        }

        public String getName() {
            return "Atlas";
        }
    }

    public static final class ModelImageDouble {
        public GuidDouble getGuid() {
            return new GuidDouble("img-1");
        }

        public String getName() {
            return "Image";
        }
    }

    public static final class ProjectTreeModelImageWrapperDouble {
        private final GuidDouble guid;
        private final String name;
        private final String memo;

        ProjectTreeModelImageWrapperDouble(final GuidDouble guid, final String name, final String memo) {
            this.guid = guid;
            this.name = name;
            this.memo = memo;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public String getMemo() {
            return memo;
        }
    }

    public static final class ProjectTreeModelImageGroupWrapperDouble {
        private final String name;

        ProjectTreeModelImageGroupWrapperDouble(final String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    public static final class LayeredImageDouble {
        public GuidDouble getGuid() {
            return new GuidDouble("raw-1");
        }

        public String getName() {
            return "Raw";
        }
    }

    public static final class LayeredImageWrapperDouble {
        public LayeredImageDouble getImage() {
            return new LayeredImageDouble();
        }
    }

    public static final class LayerSelectorMapDouble {}

    public static final class ModelImageFilterEnvDouble {
        public GuidDouble getCurrentImageGuid() {
            return new GuidDouble("img-1");
        }
    }

    public static final class TextureInputModelImageDouble {
        public GuidDouble getModelImageGuid() {
            return new GuidDouble("img-1");
        }
    }
}
