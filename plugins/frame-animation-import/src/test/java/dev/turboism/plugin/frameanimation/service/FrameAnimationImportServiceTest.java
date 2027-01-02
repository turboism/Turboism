package dev.turboism.plugin.frameanimation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.frameanimation.domain.AnchorPoint;
import dev.turboism.plugin.frameanimation.domain.DisplayStrategy;
import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportPlan;
import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportResult;
import dev.turboism.plugin.frameanimation.domain.FrameItem;
import dev.turboism.plugin.frameanimation.domain.KeyformBindingMode;
import dev.turboism.plugin.frameanimation.domain.ParameterConfig;
import dev.turboism.plugin.frameanimation.domain.PreparedFrame;
import dev.turboism.plugin.frameanimation.domain.SpriteSheetConfig;
import dev.turboism.plugin.frameanimation.slice.FrameSequence;
import dev.turboism.plugin.frameanimation.slice.SpriteSheetSlicer;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.test.fake.FakeDrawable;
import dev.turboism.test.fake.FakeParameter;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FrameAnimationImportServiceTest {

    private static final int TILE_EDGE = 64;
    private static final int LOCAL_KEY_LIMIT = 5;
    private static final int SINGLE_BATCH = 1;
    private static final String SAMPLE = "sample.png";
    private static final String INVALID_FRAME = "broken.png";
    private static final int FIRST_FRAME = 1;
    private static final String PNG = "png";
    private static final String LABEL = "Run";
    private static final String PARAMETER = "PARAM_RUN";
    private static final int CENTER = 0;
    private static final int DRAW_ORDER = 500;

    @Test
    void reportsTheFailedFrameBeforeLaterResults(@TempDir File folder) throws IOException {
        final File valid = new File(folder, SAMPLE);
        final File invalid = new File(folder, INVALID_FRAME);
        ImageIO.write(new BufferedImage(TILE_EDGE, TILE_EDGE, BufferedImage.TYPE_INT_ARGB), PNG, valid);
        java.nio.file.Files.createFile(invalid.toPath());
        final var progress = new ArrayList<Integer>();
        final var files = List.of(valid, invalid, valid);
        final var error =
                assertThrows(IOException.class, () -> FrameSequence.prepare(files, () -> false, progress::add));
        assertTrue(error.getMessage().contains(invalid.getName()));
        assertEquals(List.of(FIRST_FRAME), progress);
    }

    @ParameterizedTest
    @ValueSource(ints = {50, 200, 500})
    void keepsOneMeshBatchAndLinearBindings(int count, @TempDir File folder) throws IOException {
        final File sample = new File(folder, SAMPLE);
        ImageIO.write(new BufferedImage(TILE_EDGE, TILE_EDGE, BufferedImage.TYPE_INT_ARGB), PNG, sample);
        final var files = java.util.Collections.nCopies(count, sample);
        final var frames = FrameSequence.prepare(files, () -> false, ignored -> {});
        final var plan = new FrameAnimationImportPlan(
                LABEL,
                frames,
                ParameterConfig.ofFrames(PARAMETER, LABEL, count, false),
                DisplayStrategy.STEP_FLIPBOOK,
                KeyformBindingMode.LOCAL_NEIGHBORHOOD,
                AnchorPoint.CENTER,
                CENTER,
                CENTER,
                DRAW_ORDER);
        final var model = new FakeModel();
        final var transactions = new FakeTransactionService();
        final var stages = new java.util.LinkedHashMap<FrameProgress.Stage, Integer>();
        final var result = new FrameAnimationImportService()
                .execute(model, plan, transactions, (stage, completed, total) -> {
                    assertEquals(count, total);
                    stages.put(stage, completed);
                });
        assertEquals(
                List.of(
                        FrameProgress.Stage.MESHES,
                        FrameProgress.Stage.TEXTURES,
                        FrameProgress.Stage.KEYS,
                        FrameProgress.Stage.COMMIT,
                        FrameProgress.Stage.DONE),
                List.copyOf(stages.keySet()));
        assertEquals(count, stages.get(FrameProgress.Stage.TEXTURES));
        assertEquals(count, stages.get(FrameProgress.Stage.KEYS));
        assertEquals(count, result.value().orElseThrow().createdMeshIds().size());
        assertEquals(SINGLE_BATCH, transactions.batches);
        assertEquals(SINGLE_BATCH, model.drawables.batches);
        assertEquals(count, model.textures.registeredImages.size());
        assertTrue(model.textures.reused.isEmpty());
        assertEquals(count, model.bindings.size());
        assertTrue(model.bindings.stream().allMatch(call -> call.points().size() <= LOCAL_KEY_LIMIT));
    }

    @Test
    void keepsIndependentImagesInFrameOrder(@TempDir File folder) throws IOException {
        final File first = new File(folder, "first.png");
        final File second = new File(folder, "second.png");
        final File third = new File(folder, "third.png");
        final BufferedImage image = new BufferedImage(32, 16, BufferedImage.TYPE_INT_ARGB);
        ImageIO.write(image, "png", first);
        image.setRGB(0, 0, 0xff112233);
        ImageIO.write(image, "png", second);
        ImageIO.write(image.getSubimage(0, 0, 16, 16), "png", third);
        final List<Integer> progress = new ArrayList<>();
        final var files = List.of(first, second, third);
        final var frames = FrameSequence.prepare(files, () -> false, progress::add);
        assertEquals(List.of(1, 2, 3), progress);
        final var frame = frames.get(1);
        assertEquals(second.getName(), frame.name());
        final var pixels =
                ImageIO.read(new java.io.ByteArrayInputStream(frame.image().copyBytes()));
        assertEquals(frame.width(), pixels.getWidth());
        assertEquals(frame.height(), pixels.getHeight());
        assertEquals(0xff112233, pixels.getRGB(0, 0));
        final FakeModel model = new FakeModel();
        final var plan = new FrameAnimationImportPlan(
                "Run",
                frames,
                ParameterConfig.ofFrames("PARAM_RUN", "Run", frames.size(), true),
                DisplayStrategy.STEP_FLIPBOOK,
                KeyformBindingMode.LOCAL_NEIGHBORHOOD,
                AnchorPoint.CENTER,
                0f,
                0f,
                500);
        final var result = new FrameAnimationImportService().execute(model, plan, new FakeTransactionService());
        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(frames.stream().map(frameItem -> frameItem.image()).toList(), model.textures.registeredImages);
        assertTrue(model.textures.reused.isEmpty());
        assertEquals(3, model.drawables.createdMeshes.size());
        progress.clear();
        assertThrows(
                CancellationException.class,
                () -> FrameSequence.prepare(files, () -> !progress.isEmpty(), progress::add));
        assertEquals(List.of(1), progress);
    }

    @Test
    void executesImportPlanSuccessfully() {
        final FakeModel model = new FakeModel();
        final FakeTransactionService transactions = new FakeTransactionService();
        final FrameAnimationImportService service = new FrameAnimationImportService();

        final List<FrameItem> frames = List.of(
                new FrameItem(0, "Frame_0", new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)),
                new FrameItem(1, "Frame_1", new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)),
                new FrameItem(2, "Frame_2", new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)));

        final FrameAnimationImportPlan plan = new FrameAnimationImportPlan(
                "RunAnimation",
                frames,
                ParameterConfig.ofFrames("PARAM_RUN", "Run", 3, true),
                DisplayStrategy.STEP_FLIPBOOK,
                KeyformBindingMode.LOCAL_NEIGHBORHOOD,
                AnchorPoint.CENTER,
                0f,
                0f,
                500);

        final AuthoringTransactionResult<FrameAnimationImportResult> txResult =
                service.execute(model, plan, transactions);

        assertEquals(AuthoringTransactionOutcome.COMMITTED, txResult.outcome());
        assertTrue(txResult.value().isPresent());
        final FrameAnimationImportResult result = txResult.value().get();
        assertNotNull(result);
        assertEquals(new PartId("Part_RunAnimation"), result.partId());
        assertEquals(new ParameterId("PARAM_RUN"), result.parameterId());
        assertEquals(3, result.frameCount());
        assertEquals(3, result.createdMeshIds().size());

        // Verify model state
        assertEquals(1, model.parts.createdParts.size());
        assertEquals(3, model.drawables.createdMeshes.size());
        assertEquals(3, model.textures.registeredImages.size());

        // Check parameter creation
        final Parameter createdParam = model.parameters.find(new ParameterId("PARAM_RUN"));
        assertNotNull(createdParam);
        assertEquals(0f, createdParam.getMinimumValue());
        assertEquals(2f, createdParam.getMaximumValue());
        assertTrue(createdParam.repeat().orElse(false));

        // Check bindings recorded
        assertEquals(3, model.bindings.size());
    }

    @Test
    void importsPreparedSpriteSheetFramesWithoutReEncoding() {
        final BufferedImage sheet = new BufferedImage(192, 64, BufferedImage.TYPE_INT_ARGB);
        final List<PreparedFrame> prepared = SpriteSheetSlicer.prepare(sheet, SpriteSheetConfig.of(1, 3));
        assertEquals(3, prepared.size());

        final FakeModel model = new FakeModel();
        final FakeTransactionService transactions = new FakeTransactionService();
        final FrameAnimationImportPlan plan = new FrameAnimationImportPlan(
                "SpriteSheetRun",
                prepared,
                ParameterConfig.ofFrames("PARAM_SHEET_RUN", "SpriteSheetRun", prepared.size(), true),
                DisplayStrategy.STEP_FLIPBOOK,
                KeyformBindingMode.LOCAL_NEIGHBORHOOD,
                AnchorPoint.CENTER,
                0f,
                0f,
                500);

        final AuthoringTransactionResult<FrameAnimationImportResult> result =
                new FrameAnimationImportService().execute(model, plan, transactions);

        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(3, model.textures.registeredImages.size());
        for (int i = 0; i < prepared.size(); i++) {
            assertSame(prepared.get(i).image(), model.textures.registeredImages.get(i));
            assertEquals(
                    "frame_" + i + "_Frame_" + i,
                    model.textures.registeredImages.get(i).sourceDescription());
        }
    }

    // --- Fake implementations for isolated unit testing ---

    private static final class FakeTransactionService implements AuthoringTransactionService {
        int batches;

        @Override
        public void batchStoredSourceWrites(Runnable work) {
            batches++;
            work.run();
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            try {
                final T res = work.run();
                final HistorySnapshot history = HistorySnapshot.unavailable();
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-1", options.label(), history, history, Optional.of("entry-1"));
                return AuthoringTransactionResult.committed(res, receipt);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    private static final class FakeModel extends dev.turboism.test.fake.FakeModel {
        final FakeParts parts = new FakeParts();
        final FakeDrawables drawables = new FakeDrawables();
        final FakeModelTextures textures = new FakeModelTextures();
        final FakeParameters parameters = new FakeParameters();

        record BindingCall(
                ParameterId parameterId, ParameterBindingTarget target, List<ParameterBindingPoint> points) {}

        final List<BindingCall> bindings = new ArrayList<>();

        FakeModel() {
            withParts(parts).withDrawables(drawables).withTextures(textures);
            withParameterBindings(parameterId -> new ParameterBindingOperations() {
                @Override
                public void bind(final ParameterBindingTarget target, final List<ParameterBindingPoint> points) {
                    bindings.add(new BindingCall(parameterId, target, points));
                }

                @Override
                public void createPoint(final ParameterBindingTarget target, final ParameterBindingPoint point) {}

                @Override
                public void movePoint(
                        final ParameterBindingTarget target,
                        final dev.turboism.sdk.cubism.id.ParameterBindingPointId pointId,
                        final float value) {}

                @Override
                public void deletePoint(
                        final ParameterBindingTarget target,
                        final dev.turboism.sdk.cubism.id.ParameterBindingPointId pointId) {}

                @Override
                public void unbind(final ParameterBindingTarget target) {}
            });
        }

        @Override
        public Parameters parameters() {
            return parameters;
        }
    }

    private static final class FakeParts implements Parts {
        final List<Part> createdParts = new ArrayList<>();

        @Override
        public List<Part> all() {
            return createdParts;
        }

        @Override
        public Part find(final PartId id) {
            return createdParts.stream()
                    .filter(p -> p.id().equals(id))
                    .findFirst()
                    .orElseThrow();
        }

        @Override
        public Part create(final String name, final Part parent, final int index) {
            final FakePart p = new FakePart(new PartId("Part_" + name), name);
            createdParts.add(p);
            return p;
        }
    }

    private static final class FakePart implements Part {
        private final PartId id;
        private String name;
        private float opacity = 1.0f;

        FakePart(final PartId id, final String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public PartId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void setName(final String name) {
            this.name = name;
        }

        @Override
        public boolean visible() {
            return true;
        }

        @Override
        public boolean locked() {
            return false;
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        @Override
        public int parentIndex() {
            return -1;
        }
    }

    private static final class FakeDrawables implements Drawables {
        int batches;
        final List<Drawable> createdMeshes = new ArrayList<>();
        int counter = 0;

        @Override
        public List<Drawable> all() {
            return createdMeshes;
        }

        @Override
        public Drawable find(final ArtMeshId id) {
            return createdMeshes.stream()
                    .filter(d -> d.id().equals(id))
                    .findFirst()
                    .orElseThrow();
        }

        @Override
        public List<Drawable> createManyWithSourceGeometry(List<SourceGeometryRequest> requests) {
            batches++;
            return requests.stream().map(request -> createMesh(request.name())).toList();
        }

        private Drawable createMesh(final String name) {
            final FakeDrawable d = new FakeDrawable("Mesh_" + (counter++), name);
            createdMeshes.add(d);
            return d;
        }
    }

    private static final class FakeModelTextures implements ModelTextures {
        final List<ModelImageId> reused = new ArrayList<>();

        @Override
        public ModelImageBinding bindModelImage(ModelImageId image, ArtMeshId target) {
            reused.add(image);
            return new ModelImageBinding(
                    "test-scope", new ModelId("model-1"), 1L, new RawImageId("raw_0"), image, Optional.of(target));
        }

        final List<AuthorizedImageContent> registeredImages = new ArrayList<>();
        int counter = 0;

        @Override
        public List<dev.turboism.sdk.cubism.model.RawTexture> rawImages() {
            return List.of();
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.ModelImageGroup> modelImageGroups() {
            return List.of();
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.AtlasTexture> textureAtlases() {
            return List.of();
        }

        @Override
        public void addModelImageGroup(final String name) {}

        @Override
        public void removeModelImage(final ModelImageId id) {}

        @Override
        public dev.turboism.sdk.cubism.id.TextureAtlasId addTextureAtlas(
                final String name, final int widthPixels, final int heightPixels) {
            return null;
        }

        @Override
        public void removeTextureAtlas(final dev.turboism.sdk.cubism.id.TextureAtlasId id) {}

        @Override
        public void removeRawImage(final RawImageId id) {}

        @Override
        public ModelImageBinding registerImageAndBind(final AuthorizedImageContent image, final ArtMeshId target) {
            registeredImages.add(image);
            final int idx = counter++;
            return new ModelImageBinding(
                    "test-scope",
                    new ModelId("model-1"),
                    1L,
                    new RawImageId("raw_" + idx),
                    new ModelImageId("model_img_" + idx),
                    Optional.of(target));
        }
    }

    private static final class FakeParameters implements Parameters {
        final List<Parameter> list = new ArrayList<>();

        @Override
        public List<Parameter> all() {
            return list;
        }

        @Override
        public Parameter find(final ParameterId id) {
            return list.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
        }

        @Override
        public Parameter create(
                final ParameterDefinition definition,
                final Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
            final FakeParameter p = FakeParameter.fromDefinition(definition);
            list.add(p);
            return p;
        }
    }
}
