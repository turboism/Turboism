package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.transaction.RuntimeAuthoringTransactionProvider;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartNameSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Fixture-based tests for headless Hit-Test ArtMesh creation with lazy
 * {@code CModelImageGuid.EMPTY_MODEL_IMAGE} initialization inside a single native
 * {@code GroupUndo} transaction.
 */
final class EditorHitTestArtMeshCreationTest {

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void createsHitTestArtMeshLazilyInitializesEmptyImageAndRevertsAtomically(final String cubismVersion) {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final var model = new EditorBackedCubismModelAccess(hitTestResolver(cubismVersion, true), "session-a").active();

        // Pre-existing regular ArtMesh is not a hit-test mesh.
        assertFalse(model.drawables().find(new ArtMeshId("MeshA")).isHitTest());
        assertTrue(fixture.source.textureManager.groups.isEmpty());
        assertTrue(fixture.source.textureManager.modelImages.isEmpty());

        final Drawable created = model.drawables().createHitTest(Drawables.HitTestArtMeshRequest.of("Head Hit"));
        final ArtMeshId createdId = created.id();

        // Basic metadata & defaults (canvas is 1024x768 -> center 50% is x=256, y=192, w=512, h=384).
        assertEquals("Head Hit", created.name());
        assertEquals("Root", created.parentPartId().orElseThrow().value());
        assertEquals(1000, created.drawOrder());
        assertEquals(1.0f, created.getOpacity(), 1e-6f);
        assertTrue(created.isHitTest());

        final ArtMeshGeometry geometry = created.geometry();
        assertEquals(
                List.of(new Point2(256f, 192f), new Point2(768f, 192f), new Point2(768f, 576f), new Point2(256f, 576f)),
                geometry.positions());
        assertEquals(
                List.of(
                        new Point2(0.49f, 0.49f),
                        new Point2(0.51f, 0.49f),
                        new Point2(0.51f, 0.51f),
                        new Point2(0.49f, 0.51f)),
                geometry.uvs());
        assertEquals(List.of(0, 1, 2, 0, 2, 3), geometry.triangleIndices());

        // Lazy EMPTY_MODEL_IMAGE and System group were created and bound.
        assertEquals(1, fixture.source.textureManager.groups.size());
        final ModelImageGroup systemGroup = (ModelImageGroup) fixture.source.textureManager.groups.get(0);
        assertEquals("System", systemGroup.groupName());
        assertEquals(1, systemGroup.modelImages().size());
        assertEquals(1, fixture.source.textureManager.modelImages.size());
        final ModelImage emptyImage = (ModelImage) systemGroup.modelImages().get(0);
        assertEquals(ModelImageGuid.EMPTY.value(), emptyImage.guid().value());
        assertTrue(emptyImage.filter.verified);

        final ACDrawableSource createdSource = fixture.source.drawableSet.sources.stream()
                .filter(s -> s.id.value().equals(created.id().value()))
                .findFirst()
                .orElseThrow();
        assertNotNull(createdSource.texture);
        assertSame(TextureState.MODEL_IMAGE, createdSource.textureState);

        // Single native GroupUndo, single model-instance refresh, zero UI selection mutation.
        assertEquals(1, fixture.editMode.edits.size());
        assertEquals(1, fixture.source.updateCount);
        assertEquals(1, fixture.pack.partRefreshCount);
        assertEquals(1, fixture.pack.repaintCount);
        assertTrue(fixture.document.dirty);
        assertTrue(fixture.updateManager.selectionCalls.isEmpty());

        // Single Undo reverts BOTH the ArtMesh and the lazily initialized EMPTY_MODEL_IMAGE + System group.
        fixture.editMode.edits.get(0).undo();
        assertEquals(1, model.drawables().all().size());
        assertTrue(fixture.source.textureManager.groups.isEmpty());
        assertTrue(fixture.source.textureManager.modelImages.isEmpty());

        // Single Redo restores BOTH with the same ArtMeshId.
        fixture.editMode.edits.get(0).redo();
        assertEquals(2, model.drawables().all().size());
        assertEquals(1, fixture.source.textureManager.groups.size());
        assertEquals(1, fixture.source.textureManager.modelImages.size());
        final Drawable restored = model.drawables().find(createdId);
        assertTrue(restored.isHitTest());
        assertEquals("Head Hit", restored.name());
    }

    @Test
    void reusesExistingEmptyModelImageAndSupportsCustomIdParentBoundsDrawOrderOpacity() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final var model = new EditorBackedCubismModelAccess(hitTestResolver("5.3.05", true), "session-a").active();

        // First creation initializes EMPTY_MODEL_IMAGE.
        final Drawable first = model.drawables().createHitTest(Drawables.HitTestArtMeshRequest.of("Hit One"));
        assertEquals(1, fixture.source.textureManager.groups.size());
        assertEquals(1, fixture.source.textureManager.modelImages.size());
        final Object initialEmptyImage = fixture.source.textureManager.modelImages.get(0);

        // Second creation with full custom parameters reuses EMPTY_MODEL_IMAGE without duplicating it.
        final Drawables.HitTestArtMeshRequest custom = new Drawables.HitTestArtMeshRequest(
                "Hit Body",
                Optional.of(new ArtMeshId("HitAreaBody")),
                Optional.of(new PartId("Parent")),
                0,
                Optional.of(new Drawables.HitTestBounds(10f, 20f, 100f, 50f)),
                OptionalInt.of(650),
                Optional.of(0.25f));
        final Drawable second = model.drawables().createHitTest(custom);

        assertEquals("HitAreaBody", second.id().value());
        assertEquals("Hit Body", second.name());
        assertEquals("Parent", second.parentPartId().orElseThrow().value());
        assertEquals(650, second.drawOrder());
        assertEquals(0.25f, second.getOpacity(), 1e-6f);
        assertTrue(second.isHitTest());
        assertEquals(
                List.of(new Point2(10f, 20f), new Point2(110f, 20f), new Point2(110f, 70f), new Point2(10f, 70f)),
                second.geometry().positions());
        assertEquals("HitAreaBody", fixture.parentPart.children.get(0).id.value());

        // Still exactly one System group and one EMPTY_MODEL_IMAGE instance.
        assertEquals(1, fixture.source.textureManager.groups.size());
        assertEquals(1, fixture.source.textureManager.modelImages.size());
        assertSame(initialEmptyImage, fixture.source.textureManager.modelImages.get(0));
        assertEquals(2, fixture.editMode.edits.size());

        // Undoing the second edit removes only the second ArtMesh and leaves EMPTY_MODEL_IMAGE intact.
        fixture.editMode.edits.get(1).undo();
        assertEquals(2, model.drawables().all().size());
        assertThrows(NoSuchElementException.class, () -> model.drawables().find(new ArtMeshId("HitAreaBody")));
        assertTrue(model.drawables().find(first.id()).isHitTest());
        assertEquals(1, fixture.source.textureManager.modelImages.size());
    }

    @Test
    void preValidationFailsClosedBeforeOpeningAnyTransaction() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final var model = new EditorBackedCubismModelAccess(hitTestResolver("5.3.05", true), "session-a").active();

        // 1. Duplicate custom ArtMeshId.
        assertThrows(
                IllegalArgumentException.class,
                () -> model.drawables()
                        .createHitTest(new Drawables.HitTestArtMeshRequest(
                                "Dup",
                                Optional.of(new ArtMeshId("MeshA")),
                                Optional.empty(),
                                -1,
                                Optional.empty(),
                                OptionalInt.empty(),
                                Optional.empty())));

        // 2. Missing parentPartId.
        assertThrows(
                NoSuchElementException.class,
                () -> model.drawables()
                        .createHitTest(new Drawables.HitTestArtMeshRequest(
                                "Orphan",
                                Optional.empty(),
                                Optional.of(new PartId("DoesNotExist")),
                                -1,
                                Optional.empty(),
                                OptionalInt.empty(),
                                Optional.empty())));

        // 3. Out-of-range insertion index.
        assertThrows(
                IllegalArgumentException.class,
                () -> model.drawables()
                        .createHitTest(new Drawables.HitTestArtMeshRequest(
                                "BadIndex",
                                Optional.empty(),
                                Optional.of(new PartId("Parent")),
                                99,
                                Optional.empty(),
                                OptionalInt.empty(),
                                Optional.empty())));

        // Zero edits opened, zero mutations.
        assertEquals(0, fixture.editMode.beginCalls);
        assertEquals(0, fixture.editMode.edits.size());
        assertEquals(1, model.drawables().all().size());
        assertTrue(fixture.source.textureManager.groups.isEmpty());
        assertTrue(fixture.source.textureManager.modelImages.isEmpty());

        // 4. Missing hit-test capability fails closed before mutation.
        final var restrictedModel =
                new EditorBackedCubismModelAccess(hitTestResolver("5.3.05", false), "session-a").active();
        assertThrows(
                IllegalStateException.class,
                () -> restrictedModel.drawables().createHitTest(Drawables.HitTestArtMeshRequest.of("Blocked")));
        assertEquals(0, fixture.editMode.beginCalls);
        assertEquals(0, fixture.editMode.edits.size());
    }

    @Test
    void multipleHitTestCreatesJoinSingleAmbientAuthoringTransaction() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final var access = new EditorBackedCubismModelAccess(hitTestResolver("5.3.05", true), "session-a");
        final var txService = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

        final var result = txService.execute(AuthoringTransactionOptions.of("Create two hit areas"), () -> {
            final var model = access.active();
            model.drawables().createHitTest(Drawables.HitTestArtMeshRequest.of("Head Hit"));
            model.drawables().createHitTest(Drawables.HitTestArtMeshRequest.of("Body Hit"));
            return model.drawables().all().size();
        });

        assertEquals(
                AuthoringTransactionOutcome.COMMITTED, result.outcome(), () -> String.valueOf(result.diagnosticId()));
        assertEquals(Optional.of(3), result.value());
        assertEquals(1, fixture.editMode.beginCalls);
        assertEquals(1, fixture.editMode.edits.size());
        assertEquals(1, fixture.source.textureManager.modelImages.size());

        // Single Undo removes both hit-test ArtMeshes and the lazily initialized EMPTY_MODEL_IMAGE.
        fixture.editMode.edits.get(0).undo();
        assertEquals(1, access.active().drawables().all().size());
        assertTrue(fixture.source.textureManager.groups.isEmpty());
        assertTrue(fixture.source.textureManager.modelImages.isEmpty());
    }

    // ------------------------------------------------------------------
    // Hit-test host mock types & verified selector table
    // ------------------------------------------------------------------

    public static final class ModelImageGuid {
        public static final Guid EMPTY = new Guid("EMPTY_MODEL_IMAGE");

        private ModelImageGuid() {}

        public static Guid empty() {
            return EMPTY;
        }
    }

    public static final class ModelImageGroup {
        final String name;
        final List<ModelImage> images = new ArrayList<>();

        public ModelImageGroup(final String name) {
            this.name = name;
        }

        public String groupName() {
            return name;
        }

        public List<ModelImage> modelImages() {
            return images;
        }
    }

    public static final class ModelImage {
        final ModelSource owner;
        final String name;
        final Guid guid;
        final FilterSet filter = new FilterSet();

        public ModelImage(final ModelSource owner, final String name, final Guid guid) {
            this.owner = owner;
            this.name = name;
            this.guid = guid;
        }

        public Guid guid() {
            return guid;
        }

        public FilterSet inputFilter() {
            return filter;
        }
    }

    public static final class FilterEnvCompanion {
        public static final FilterEnvCompanion INSTANCE = new FilterEnvCompanion();
        final FilterValue imageOutput = new FilterValue("outImage", "IMG_ID", null);
        final FilterValue transformOutput = new FilterValue("outTransform", "XFORM_ID", null);

        public FilterValue outputImage() {
            return imageOutput;
        }

        public FilterValue outputTransform() {
            return transformOutput;
        }
    }

    public static final class FilterValue {
        final String name;
        final String id;
        final Object extra;

        public FilterValue(final String name, final String id, final Object extra) {
            this.name = name;
            this.id = id;
            this.extra = extra;
        }

        public String id() {
            return id;
        }
    }

    public static final class EmptyFilter {
        final FilterValue value;

        public EmptyFilter(final FilterValue value) {
            this.value = value;
        }
    }

    public static final class FilterInstance {
        final List<Object> inputs = new ArrayList<>();

        public void setInput(final FilterValue value, final ConstValueConnector connector) {
            inputs.add(connector);
        }
    }

    public static final class ConstValueConnector {
        final Object value;

        public ConstValueConnector(final Object value) {
            this.value = value;
        }
    }

    public static final class CAffine {
        public CAffine() {}
    }

    public static final class VerifyCollector {
        public VerifyCollector() {}
    }

    public static final class FilterSet {
        boolean verified;

        public FilterInstance addFilter(final EmptyFilter filter, final Object ignored) {
            return new FilterInstance();
        }

        public void connectEnvOutput(final FilterInstance instance, final FilterValue from, final FilterValue to) {}

        public boolean verify(final boolean flag, final VerifyCollector collector) {
            verified = true;
            return true;
        }
    }

    public static final class ImageColorType {
        public static final ImageColorType INT_ARGB = new ImageColorType();
    }

    public static final class ImageResource {
        final byte[] bytes;

        public ImageResource(final byte[] bytes, final ImageColorType colorType, final boolean flag) {
            this.bytes = bytes.clone();
        }

        public Object image() {
            return bytes.length > 0 ? new Object() : null;
        }
    }

    public static class ForceRedoUndoable extends Undo {
        public ForceRedoUndoable(final String label, final Runnable redo, final Runnable undo) {
            record(label, undo, redo);
        }

        public void forceRedo() {
            redo();
        }
    }

    public static final class UndoAddRemoveModelImageGroup extends ForceRedoUndoable {
        public UndoAddRemoveModelImageGroup(
                final ModelSource modelSource, final ModelImageGroup group, final int index, final boolean add) {
            super(
                    "group",
                    () -> {
                        if (add && !modelSource.textureManager.groups.contains(group)) {
                            modelSource.textureManager.groups.add(
                                    Math.min(index, modelSource.textureManager.groups.size()), group);
                        }
                    },
                    () -> modelSource.textureManager.groups.remove(group));
        }
    }

    public static final class UndoAddRemoveModelImage extends ForceRedoUndoable {
        public UndoAddRemoveModelImage(
                final ModelImageGroup group, final ModelImage image, final int index, final boolean add) {
            super(
                    "image",
                    () -> {
                        if (add && !group.images.contains(image)) {
                            group.images.add(Math.min(index, group.images.size()), image);
                            if (!image.owner.textureManager.modelImages.contains(image)) {
                                image.owner.textureManager.modelImages.add(image);
                            }
                        }
                    },
                    () -> {
                        group.images.remove(image);
                        image.owner.textureManager.modelImages.remove(image);
                    });
        }
    }

    public static final class TextureInputExtension extends EditableExtension {
        final List<TextureInputModelImage> inputs = new ArrayList<>();
        TextureInputModelImage current;

        public TextureInputExtension(final ACDrawableSource owner) {
            super(owner);
        }

        public void addInput(final TextureInputModelImage input) {
            inputs.add(input);
        }

        public void setCurrentInput(final TextureInputModelImage input) {
            current = input;
        }

        public TextureInputModelImage currentInput() {
            return current;
        }
    }

    public static final class CachedImageParamCompanion {
        public static final CachedImageParamCompanion INSTANCE = new CachedImageParamCompanion();

        public Object defaultParam() {
            return new Object();
        }
    }

    public static final class CachedImage {
        final Object texture = new Object();

        public Object texture() {
            return texture;
        }
    }

    public static final class TextureInputModelImage {
        final TextureInputExtension extension;
        final ModelImage modelImage;
        final CachedImage cached = new CachedImage();

        public TextureInputModelImage(final TextureInputExtension extension, final ModelImage modelImage) {
            this.extension = extension;
            this.modelImage = modelImage;
        }

        public CachedImage cachedImage(final Object param) {
            return cached;
        }

        public Guid modelImageGuid() {
            return modelImage.guid();
        }
    }

    public static final class TextureState {
        public static final TextureState MODEL_IMAGE = new TextureState();
    }

    private static VerifiedMemberResolver hitTestResolver(
            final String cubismVersion, final boolean includeHitTestWriteCapability) {
        final HashSet<String> capabilities = new HashSet<>();
        capabilities.add(EditorPartNameSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorObjectReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorPartTreeSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorObjectHierarchyEditSelectorContract.RENAME_CAPABILITY_ID);
        capabilities.add(EditorObjectHierarchyEditSelectorContract.ART_MESH_CREATE_CAPABILITY_ID);
        capabilities.add(EditorHistoryReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID);

        final List<StaticSelector> selectors = new ArrayList<>(hierarchySelectors());
        if (includeHitTestWriteCapability) {
            selectors.add(method(
                    "cubism.editor-model.model-source.canvas", ModelSource.class, "canvas", desc(ImageCanvas.class)));
            selectors.add(method("cubism.editor-model.image-canvas.width", ImageCanvas.class, "width", "()I"));
            selectors.add(method("cubism.editor-model.image-canvas.height", ImageCanvas.class, "height", "()I"));
            selectors.add(
                    method("cubism.editor-model.drawable-form.set-draw-order", Form.class, "setDrawOrder", "(I)V"));
            selectors.add(method("cubism.editor-model.drawable-form.set-opacity", Form.class, "setOpacity", "(F)V"));
            selectors.add(method(
                    "cubism.editor-model.model-source.texture-manager",
                    ModelSource.class,
                    "textureManager",
                    desc(TexManager.class)));
            selectors.add(method(
                    "cubism.editor-model.texture-manager.model-image-groups",
                    TexManager.class,
                    "modelImageGroups",
                    "()Ljava/util/List;"));
            selectors.add(method(
                    "cubism.editor-model.texture-manager.all-model-images",
                    TexManager.class,
                    "allModelImagesRaw",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.model-image-group.class", internal(ModelImageGroup.class)));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.model-image-group.create",
                    internal(ModelImageGroup.class),
                    "(Ljava/lang/String;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.model-image-group.group-name",
                    ModelImageGroup.class,
                    "groupName",
                    "()Ljava/lang/String;"));
            selectors.add(method(
                    "cubism.editor-model.model-image-group.model-images",
                    ModelImageGroup.class,
                    "modelImages",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.staticMethod(
                    "cubism.editor-model.model-image-guid.empty",
                    internal(ModelImageGuid.class),
                    "empty",
                    desc(Guid.class),
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(
                    StaticSelector.classSelector("cubism.editor-model.model-image.class", internal(ModelImage.class)));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.model-image.create",
                    internal(ModelImage.class),
                    "(" + type(ModelSource.class) + "Ljava/lang/String;" + type(Guid.class) + ")V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method("cubism.editor-model.model-image.guid", ModelImage.class, "guid", desc(Guid.class)));
            selectors.add(method(
                    "cubism.editor-model.model-image.input-filter",
                    ModelImage.class,
                    "inputFilter",
                    desc(FilterSet.class)));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.model-image-filter-env.companion",
                    internal(FilterEnvCompanion.class),
                    "INSTANCE",
                    type(FilterEnvCompanion.class),
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(method(
                    "cubism.editor-model.model-image-filter-env.output-image",
                    FilterEnvCompanion.class,
                    "outputImage",
                    desc(FilterValue.class)));
            selectors.add(method(
                    "cubism.editor-model.model-image-filter-env.output-transform",
                    FilterEnvCompanion.class,
                    "outputTransform",
                    desc(FilterValue.class)));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.filter-value.create",
                    internal(FilterValue.class),
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(
                    method("cubism.editor-model.filter-value.id", FilterValue.class, "id", "()Ljava/lang/String;"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.empty-filter.create",
                    internal(EmptyFilter.class),
                    "(" + type(FilterValue.class) + ")V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.filter-set.add-filter",
                    FilterSet.class,
                    "addFilter",
                    "(" + type(EmptyFilter.class) + "Ljava/lang/Object;)" + type(FilterInstance.class)));
            selectors.add(method(
                    "cubism.editor-model.filter-instance.set-input",
                    FilterInstance.class,
                    "setInput",
                    "(" + type(FilterValue.class) + type(ConstValueConnector.class) + ")V"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.const-value-connector.create",
                    internal(ConstValueConnector.class),
                    "(Ljava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.caffine.create",
                    internal(CAffine.class),
                    "()V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.filter-set.connect-env-output",
                    FilterSet.class,
                    "connectEnvOutput",
                    "(" + type(FilterInstance.class) + type(FilterValue.class) + type(FilterValue.class) + ")V"));
            selectors.add(method(
                    "cubism.editor-model.filter-set.verify",
                    FilterSet.class,
                    "verify",
                    "(Z" + type(VerifyCollector.class) + ")Z"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.verify-collector.create",
                    internal(VerifyCollector.class),
                    "()V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.image-resource.create",
                    internal(ImageResource.class),
                    "([B" + type(ImageColorType.class) + "Z)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.image-color-type.int-argb",
                    internal(ImageColorType.class),
                    "INT_ARGB",
                    type(ImageColorType.class),
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(method(
                    "cubism.editor-model.image-resource.image", ImageResource.class, "image", "()Ljava/lang/Object;"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.undo-add-remove-model-image-group.create",
                    internal(UndoAddRemoveModelImageGroup.class),
                    "(" + type(ModelSource.class) + type(ModelImageGroup.class) + "IZ)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.undo-add-remove-model-image.create",
                    internal(UndoAddRemoveModelImage.class),
                    "(" + type(ModelImageGroup.class) + type(ModelImage.class) + "IZ)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method("cubism.texture-atlas.undo.force-redo", ForceRedoUndoable.class, "forceRedo", "()V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.texture-input-extension.class", internal(TextureInputExtension.class)));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.texture-input-extension.create",
                    internal(TextureInputExtension.class),
                    "(" + type(ACDrawableSource.class) + ")V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.texture-input-extension.add-input",
                    TextureInputExtension.class,
                    "addInput",
                    "(" + type(TextureInputModelImage.class) + ")V"));
            selectors.add(method(
                    "cubism.editor-model.texture-input-extension.set-current-input",
                    TextureInputExtension.class,
                    "setCurrentInput",
                    "(" + type(TextureInputModelImage.class) + ")V"));
            selectors.add(method(
                    "cubism.editor-model.texture-input-extension.current-input",
                    TextureInputExtension.class,
                    "currentInput",
                    desc(TextureInputModelImage.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.texture-input-model-image.class", internal(TextureInputModelImage.class)));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.texture-input-model-image.create",
                    internal(TextureInputModelImage.class),
                    "(" + type(TextureInputExtension.class) + type(ModelImage.class) + ")V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.texture-input-model-image.cached-image",
                    TextureInputModelImage.class,
                    "cachedImage",
                    "(Ljava/lang/Object;)" + type(CachedImage.class)));
            selectors.add(method(
                    "cubism.editor-model.texture-input-model-image.model-image-guid",
                    TextureInputModelImage.class,
                    "modelImageGuid",
                    desc(Guid.class)));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.cached-image-param.companion",
                    internal(CachedImageParamCompanion.class),
                    "INSTANCE",
                    type(CachedImageParamCompanion.class),
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(method(
                    "cubism.editor-model.cached-image-param.default",
                    CachedImageParamCompanion.class,
                    "defaultParam",
                    "()Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.cached-image.texture", CachedImage.class, "texture", "()Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.art-mesh-source.set-texture",
                    ACDrawableSource.class,
                    "setTexture",
                    "(Ljava/lang/Object;)V"));
            selectors.add(method(
                    "cubism.editor-model.art-mesh-source.set-texture-state",
                    ACDrawableSource.class,
                    "setTextureState",
                    "(Ljava/lang/Object;)V"));
            selectors.add(method(
                    "cubism.editor-model.art-mesh-source.texture-input-extension",
                    ACDrawableSource.class,
                    "textureInputExtension",
                    "()Ljava/lang/Object;"));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.texture-state.model-image",
                    internal(TextureState.class),
                    "MODEL_IMAGE",
                    type(TextureState.class),
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        }

        return TestVerifiedResolvers.create(
                cubismVersion,
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors,
                Host.class.getClassLoader());
    }
}
