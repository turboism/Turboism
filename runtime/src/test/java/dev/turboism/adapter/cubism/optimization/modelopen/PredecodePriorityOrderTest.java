package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class PredecodePriorityOrderTest {

    private static final int STUB_DIMENSION = 32;
    private static final int SINGLE_WORKER = 1;
    private static final int TWO_WORKERS = 2;
    private static final int AWAIT_SECONDS = 5;
    private static final long YIELD_OBSERVATION_MILLIS = 150L;
    private static final int LARGE_MODEL_IMAGE_COUNT = 1_200;
    private static final int ATLAS_COUNT = 4;
    private static final int TEXTURE_LIST_COUNT = 4;
    private static final int SMALL_MODEL_IMAGE_COUNT = 12;

    @Test
    void tierOneAtlasesAndTextureListExecuteStrictlyBeforeTierTwoModelImages() throws Exception {
        final StubTextureFixture fixture = new StubTextureFixture();
        final List<String> decodeOrder = Collections.synchronizedList(new ArrayList<>());
        final int totalTasks = 2 + ATLAS_COUNT + TEXTURE_LIST_COUNT + SMALL_MODEL_IMAGE_COUNT;
        final CountDownLatch allDecoded = new CountDownLatch(totalTasks);
        final CountDownLatch workerStarted = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);

        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                SINGLE_WORKER, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, fixture.loader);
        try {
            pool.execute(() -> {
                workerStarted.countDown();
                try {
                    releaseWorker.await(AWAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(workerStarted.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            // Pre-queue Tier-2 items before scheduling the texture manager to verify heap reordering.
            for (int i = 0; i < 2; i++) {
                final String label = "prequeued-tier2-" + i;
                final Object res = fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, () -> {
                    decodeOrder.add(label);
                    allDecoded.countDown();
                });
                ImageDecodeBridge.scheduleImageResourcePredecode(
                        res, ImageDecodeBridge.TIER_BACKGROUND_MODEL_IMAGE, pool);
            }

            final List<Object> atlases = new ArrayList<>();
            for (int i = 0; i < ATLAS_COUNT; i++) {
                final String label = "atlas-" + i;
                atlases.add(fixture.newAtlas(fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, () -> {
                    decodeOrder.add(label);
                    allDecoded.countDown();
                })));
            }
            final List<Object> textureImages = new ArrayList<>();
            for (int i = 0; i < TEXTURE_LIST_COUNT; i++) {
                final String label = "textureList-" + i;
                textureImages.add(
                        fixture.newTextureImage(fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, () -> {
                            decodeOrder.add(label);
                            allDecoded.countDown();
                        })));
            }
            final List<Object> modelImages = new ArrayList<>();
            for (int i = 0; i < SMALL_MODEL_IMAGE_COUNT; i++) {
                final String label = "modelImage-" + i;
                modelImages.add(fixture.newModelImage(fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, () -> {
                    decodeOrder.add(label);
                    allDecoded.countDown();
                })));
            }
            final Object manager = fixture.newTextureManager(atlases, textureImages, modelImages);
            ImageDecodeBridge.scheduleTextureManagerPredecode(manager, true, pool);

            releaseWorker.countDown();
            assertTrue(allDecoded.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(totalTasks, decodeOrder.size());

            for (int i = 0; i < ATLAS_COUNT; i++) {
                assertEquals("atlas-" + i, decodeOrder.get(i));
            }
            for (int i = 0; i < TEXTURE_LIST_COUNT; i++) {
                assertEquals("textureList-" + i, decodeOrder.get(ATLAS_COUNT + i));
            }
            for (int i = ATLAS_COUNT + TEXTURE_LIST_COUNT; i < totalTasks; i++) {
                final String label = decodeOrder.get(i);
                assertTrue(
                        label.startsWith("prequeued-tier2-") || label.startsWith("modelImage-"),
                        "Expected Tier-2 task after Tier-1, got: " + label);
            }
        } finally {
            releaseWorker.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void overThousandResourcesNeverDropAtlasesOrTextureList() throws Exception {
        final StubTextureFixture fixture = new StubTextureFixture();
        final int tierOneCount = ATLAS_COUNT + TEXTURE_LIST_COUNT;
        final int totalResources = tierOneCount + LARGE_MODEL_IMAGE_COUNT;
        final List<String> decodeOrder = Collections.synchronizedList(new ArrayList<>(totalResources));
        final CountDownLatch allDecoded = new CountDownLatch(totalResources);
        final CountDownLatch workerStarted = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);

        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                SINGLE_WORKER, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, fixture.loader);
        try {
            pool.execute(() -> {
                workerStarted.countDown();
                try {
                    releaseWorker.await(AWAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(workerStarted.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            final List<Object> atlases = new ArrayList<>(ATLAS_COUNT);
            for (int i = 0; i < ATLAS_COUNT; i++) {
                final String label = "atlas-" + i;
                atlases.add(fixture.newAtlas(fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, () -> {
                    decodeOrder.add(label);
                    allDecoded.countDown();
                })));
            }
            final List<Object> textureImages = new ArrayList<>(TEXTURE_LIST_COUNT);
            for (int i = 0; i < TEXTURE_LIST_COUNT; i++) {
                final String label = "textureList-" + i;
                textureImages.add(
                        fixture.newTextureImage(fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, () -> {
                            decodeOrder.add(label);
                            allDecoded.countDown();
                        })));
            }
            final List<Object> modelImages = new ArrayList<>(LARGE_MODEL_IMAGE_COUNT);
            for (int i = 0; i < LARGE_MODEL_IMAGE_COUNT; i++) {
                final String label = "modelImage-" + i;
                modelImages.add(fixture.newModelImage(fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, () -> {
                    decodeOrder.add(label);
                    allDecoded.countDown();
                })));
            }

            final Object manager = fixture.newTextureManager(atlases, textureImages, modelImages);
            ImageDecodeBridge.scheduleTextureManagerPredecode(manager, false, pool);

            releaseWorker.countDown();
            assertTrue(allDecoded.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(totalResources, decodeOrder.size());

            for (int i = 0; i < ATLAS_COUNT; i++) {
                assertEquals("atlas-" + i, decodeOrder.get(i));
            }
            for (int i = 0; i < TEXTURE_LIST_COUNT; i++) {
                assertEquals("textureList-" + i, decodeOrder.get(ATLAS_COUNT + i));
            }
        } finally {
            releaseWorker.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void tierTwoYieldsDuringActiveGlUploadWhileTierOneProceedsImmediately() throws Exception {
        final StubTextureFixture fixture = new StubTextureFixture();
        final CountDownLatch tierOneDecoded = new CountDownLatch(1);
        final CountDownLatch tierTwoDecoded = new CountDownLatch(1);
        final AtomicInteger tierTwoCount = new AtomicInteger();

        final Object tierOneRes = fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, tierOneDecoded::countDown);
        final Object tierTwoRes = fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, () -> {
            tierTwoCount.incrementAndGet();
            tierTwoDecoded.countDown();
        });

        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                TWO_WORKERS, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, fixture.loader);
        DirectTextureUploadBridge.enterGlUpload();
        boolean uploadActive = true;
        try {
            assertTrue(DirectTextureUploadBridge.hasActiveGlUpload());
            ImageDecodeBridge.scheduleImageResourcePredecode(
                    tierTwoRes, ImageDecodeBridge.TIER_BACKGROUND_MODEL_IMAGE, pool);
            ImageDecodeBridge.scheduleImageResourcePredecode(tierOneRes, ImageDecodeBridge.TIER_RENDER_CRITICAL, pool);

            assertTrue(tierOneDecoded.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertFalse(tierTwoDecoded.await(YIELD_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS));
            assertEquals(0, tierTwoCount.get());

            DirectTextureUploadBridge.exitGlUpload();
            uploadActive = false;
            assertFalse(DirectTextureUploadBridge.hasActiveGlUpload());

            assertTrue(tierTwoDecoded.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(1, tierTwoCount.get());
        } finally {
            if (uploadActive) {
                DirectTextureUploadBridge.exitGlUpload();
            }
            pool.shutdownNow();
        }
    }

    @Test
    void textureManagerModeSkipsAtlasesInModelImageModeAndSkipsModelImagesInAtlasMode() throws Exception {
        final StubTextureFixture fixture = new StubTextureFixture(true);
        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                SINGLE_WORKER, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, fixture.loader);
        try {
            final AtomicInteger atlasDecodedInModelMode = new AtomicInteger();
            final CountDownLatch modelModeDone = new CountDownLatch(2);
            final Object modelModeManager = fixture.newTextureManager(
                    List.of(fixture.newAtlas(fixture.newImageResource(
                            STUB_DIMENSION, STUB_DIMENSION, atlasDecodedInModelMode::incrementAndGet))),
                    List.of(fixture.newTextureImage(
                            fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, modelModeDone::countDown))),
                    List.of(fixture.newModelImage(
                            fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, modelModeDone::countDown))),
                    Boolean.TRUE);
            ImageDecodeBridge.scheduleTextureManagerPredecode(modelModeManager, true, pool);
            assertTrue(modelModeDone.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(0, atlasDecodedInModelMode.get());

            final AtomicInteger modelImgDecodedInAtlasMode = new AtomicInteger();
            final CountDownLatch atlasModeDone = new CountDownLatch(2);
            final Object atlasModeManager = fixture.newTextureManager(
                    List.of(fixture.newAtlas(
                            fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, atlasModeDone::countDown))),
                    List.of(fixture.newTextureImage(
                            fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, atlasModeDone::countDown))),
                    List.of(fixture.newModelImage(fixture.newImageResource(
                            STUB_DIMENSION, STUB_DIMENSION, modelImgDecodedInAtlasMode::incrementAndGet))),
                    Boolean.FALSE);
            ImageDecodeBridge.scheduleTextureManagerPredecode(atlasModeManager, true, pool);
            assertTrue(atlasModeDone.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(0, modelImgDecodedInAtlasMode.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void modelSourcePredecodeSchedulesOnlyActiveArtMeshTexturesAndPrepacksPostSetup() throws Exception {
        DirectTextureUploadBridge.clearPrepackedCache();
        final StubTextureFixture fixture = new StubTextureFixture(true);
        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                TWO_WORKERS, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, fixture.loader);
        DirectTextureUploadBridge.enterGlUpload();
        boolean uploadActive = true;
        try {
            final AtomicInteger unusedAtlasDecodes = new AtomicInteger();
            final AtomicInteger unusedModelImgDecodes = new AtomicInteger();
            final CountDownLatch preSetupDecoded = new CountDownLatch(1);
            final CountDownLatch postSetupDecoded = new CountDownLatch(2);

            final BufferedImage premulImg = new BufferedImage(30, 18, BufferedImage.TYPE_INT_ARGB);
            premulImg.setRGB(0, 0, 0x80FF4020);
            final BufferedImage nonPremulImg = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
            nonPremulImg.setRGB(0, 0, 0xFF102030);

            final Object preSetupRes =
                    fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, preSetupDecoded::countDown, null);
            final Object activePremulRes =
                    fixture.newImageResource(30, 18, postSetupDecoded::countDown, fixture.newWritableImage(premulImg));
            final Object activeNonPremulRes = fixture.newImageResource(
                    24, 24, postSetupDecoded::countDown, fixture.newWritableImage(nonPremulImg));

            final Object unusedAtlas = fixture.newAtlas(
                    fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, unusedAtlasDecodes::incrementAndGet));
            final Object unusedModelImage = fixture.newModelImage(
                    fixture.newImageResource(STUB_DIMENSION, STUB_DIMENSION, unusedModelImgDecodes::incrementAndGet));
            final Object preSetupModelImage = fixture.newModelImage(preSetupRes);

            final Object manager = fixture.newTextureManager(
                    List.of(unusedAtlas), List.of(), List.of(unusedModelImage, preSetupModelImage), Boolean.TRUE);

            final Object meshPre = fixture.newArtMesh(
                    fixture.newTexInputExt(fixture.newTexInputData(preSetupModelImage)),
                    fixture.newGTexture(activePremulRes, 16, true));
            final Object meshNonPremul = fixture.newArtMesh(null, fixture.newGTexture(activeNonPremulRes, 16, false));
            final Object modelSource = fixture.newModelSource(manager, List.of(meshPre, meshNonPremul));

            // Pre-setup schedules active mesh input resource in Tier 0 (proceeds despite active GL upload).
            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource, false, pool);
            assertTrue(preSetupDecoded.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(0, unusedAtlasDecodes.get());
            assertEquals(0, unusedModelImgDecodes.get());

            // Post-setup schedules bound GTexture2D resources in Tier 0 and prepacks premultiplied textures.
            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource, true, pool);
            assertTrue(postSetupDecoded.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            // Wait briefly for post-decode prepack on the worker thread.
            ByteBuffer prepacked = null;
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(AWAIT_SECONDS);
            while (prepacked == null && System.nanoTime() < deadline) {
                prepacked = DirectTextureUploadBridge.tryConsumePrepackedRgba(premulImg, 32, 32, false);
                if (prepacked == null) {
                    Thread.sleep(10L);
                }
            }
            assertNotNull(prepacked, "Expected background prepack for aligned 32x32 premultiplied texture");
            assertTrue(prepacked.isDirect());
            assertEquals(ByteOrder.nativeOrder(), prepacked.order());
            assertEquals(32 * 32 * 4, prepacked.remaining());
            assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(nonPremulImg, 32, 32, false));
            assertEquals(0, unusedAtlasDecodes.get());
            assertEquals(0, unusedModelImgDecodes.get());
        } finally {
            if (uploadActive) {
                DirectTextureUploadBridge.exitGlUpload();
            }
            DirectTextureUploadBridge.clearPrepackedCache();
            pool.shutdownNow();
        }
    }

    /**
     * Loads minimal Cubism texture-manager stub classes in an isolated {@link ClassLoader} so tests
     * exercise {@link ImageDecodeBridge#scheduleTextureManagerPredecode} without touching shared
     * classpath fixtures.
     */
    private static final class StubTextureFixture {

        private static final String IMAGE_RES_INTERNAL = "com/live2d/graphics/CImageResource";
        private static final String WRITABLE_IMAGE_INTERNAL = "com/live2d/graphics/CWritableImage";
        private static final String CARRAY_LIST_INTERNAL = "com/live2d/type/CArrayList";
        private static final String ATLAS_INTERNAL = "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas";
        private static final String MODEL_IMAGE_INTERNAL = "com/live2d/cubism/doc/model/texture/modelImage/CModelImage";
        private static final String TEXTURE_IMAGE_INTERNAL = "com/live2d/cubism/doc/model/texture/CTextureImage";
        private static final String TEXTURE_GROUP_INTERNAL = "com/live2d/cubism/doc/model/texture/TextureImageGroup";
        private static final String TEXTURE_MANAGER_INTERNAL = "com/live2d/cubism/doc/model/texture/CTextureManager";
        private static final String TEX_INPUT_DATA_INTERNAL = "test/StubTexInputData";
        private static final String TEX_INPUT_EXT_INTERNAL = "test/StubTexInputExt";
        private static final String GTEXTURE_INTERNAL = "test/StubGTexture2D";
        private static final String ART_MESH_INTERNAL = "test/StubArtMeshSource";
        private static final String MODEL_SOURCE_INTERNAL = "test/StubModelSource";

        private final ChildFirstStubLoader loader;
        private final boolean includeModeField;
        private final Constructor<?> imageResCtor;
        private final Constructor<?> writableImageCtor;
        private final Constructor<?> arrayListCtor;
        private final Constructor<?> atlasCtor;
        private final Constructor<?> modelImageCtor;
        private final Constructor<?> textureImageCtor;
        private final Constructor<?> textureGroupCtor;
        private final Constructor<?> textureManagerCtor;
        private final Constructor<?> texInputDataCtor;
        private final Constructor<?> texInputExtCtor;
        private final Constructor<?> gTextureCtor;
        private final Constructor<?> artMeshCtor;
        private final Constructor<?> modelSourceCtor;

        private StubTextureFixture() throws Exception {
            this(false);
        }

        private StubTextureFixture(final boolean includeModeField) throws Exception {
            this.includeModeField = includeModeField;
            final Map<String, byte[]> classes = new HashMap<>();
            classes.put(toBinaryName(WRITABLE_IMAGE_INTERNAL), buildWritableImageBytes());
            classes.put(toBinaryName(IMAGE_RES_INTERNAL), buildImageResourceBytes());
            classes.put(toBinaryName(CARRAY_LIST_INTERNAL), buildCArrayListBytes());
            classes.put(
                    toBinaryName(ATLAS_INTERNAL),
                    buildSingleGetterHolder(
                            ATLAS_INTERNAL, "cachedAtlasImage", "getCachedAtlasImage", IMAGE_RES_INTERNAL));
            classes.put(
                    toBinaryName(MODEL_IMAGE_INTERNAL),
                    buildSingleGetterHolder(
                            MODEL_IMAGE_INTERNAL, "_filteredImage", "getFilteredImage", IMAGE_RES_INTERNAL));
            classes.put(
                    toBinaryName(TEXTURE_IMAGE_INTERNAL),
                    buildSingleGetterHolder(
                            TEXTURE_IMAGE_INTERNAL, "imageResource", "getImageResource", IMAGE_RES_INTERNAL));
            classes.put(
                    toBinaryName(TEXTURE_GROUP_INTERNAL),
                    buildSingleGetterHolder(TEXTURE_GROUP_INTERNAL, "children", "getChildren", CARRAY_LIST_INTERNAL));
            classes.put(toBinaryName(TEXTURE_MANAGER_INTERNAL), buildTextureManagerBytes(includeModeField));
            classes.put(
                    toBinaryName(TEX_INPUT_DATA_INTERNAL),
                    buildSingleGetterHolder(
                            TEX_INPUT_DATA_INTERNAL, "modelImage", "getModelImage", MODEL_IMAGE_INTERNAL));
            classes.put(
                    toBinaryName(TEX_INPUT_EXT_INTERNAL),
                    buildSingleGetterHolder(
                            TEX_INPUT_EXT_INTERNAL,
                            "currentTextureInputData",
                            "getCurrentTextureInputData",
                            TEX_INPUT_DATA_INTERNAL));
            classes.put(toBinaryName(GTEXTURE_INTERNAL), buildGTextureBytes());
            classes.put(toBinaryName(ART_MESH_INTERNAL), buildArtMeshBytes());
            classes.put(toBinaryName(MODEL_SOURCE_INTERNAL), buildModelSourceBytes());

            this.loader = new ChildFirstStubLoader(classes);
            final Class<?> writableClass = this.loader.loadClass(toBinaryName(WRITABLE_IMAGE_INTERNAL));
            final Class<?> imageResClass = this.loader.loadClass(toBinaryName(IMAGE_RES_INTERNAL));
            final Class<?> arrayListClass = this.loader.loadClass(toBinaryName(CARRAY_LIST_INTERNAL));
            final Class<?> atlasClass = this.loader.loadClass(toBinaryName(ATLAS_INTERNAL));
            final Class<?> modelImageClass = this.loader.loadClass(toBinaryName(MODEL_IMAGE_INTERNAL));
            final Class<?> textureImageClass = this.loader.loadClass(toBinaryName(TEXTURE_IMAGE_INTERNAL));
            final Class<?> textureGroupClass = this.loader.loadClass(toBinaryName(TEXTURE_GROUP_INTERNAL));
            final Class<?> textureManagerClass = this.loader.loadClass(toBinaryName(TEXTURE_MANAGER_INTERNAL));
            final Class<?> texInputDataClass = this.loader.loadClass(toBinaryName(TEX_INPUT_DATA_INTERNAL));
            final Class<?> texInputExtClass = this.loader.loadClass(toBinaryName(TEX_INPUT_EXT_INTERNAL));
            final Class<?> gTextureClass = this.loader.loadClass(toBinaryName(GTEXTURE_INTERNAL));
            final Class<?> artMeshClass = this.loader.loadClass(toBinaryName(ART_MESH_INTERNAL));
            final Class<?> modelSourceClass = this.loader.loadClass(toBinaryName(MODEL_SOURCE_INTERNAL));

            this.writableImageCtor = writableClass.getConstructor(BufferedImage.class);
            this.imageResCtor = imageResClass.getConstructor(int.class, int.class, Runnable.class, Object.class);
            this.arrayListCtor = arrayListClass.getConstructor();
            this.atlasCtor = atlasClass.getConstructor(imageResClass);
            this.modelImageCtor = modelImageClass.getConstructor(imageResClass);
            this.textureImageCtor = textureImageClass.getConstructor(imageResClass);
            this.textureGroupCtor = textureGroupClass.getConstructor(arrayListClass);
            this.textureManagerCtor = includeModeField
                    ? textureManagerClass.getConstructor(List.class, List.class, textureGroupClass, Boolean.class)
                    : textureManagerClass.getConstructor(List.class, List.class, textureGroupClass);
            this.texInputDataCtor = texInputDataClass.getConstructor(modelImageClass);
            this.texInputExtCtor = texInputExtClass.getConstructor(texInputDataClass);
            this.gTextureCtor = gTextureClass.getConstructor(imageResClass, int.class, boolean.class);
            this.artMeshCtor = artMeshClass.getConstructor(texInputExtClass, gTextureClass);
            this.modelSourceCtor = modelSourceClass.getConstructor(textureManagerClass, List.class);
        }

        private Object newWritableImage(final BufferedImage image) throws Exception {
            return this.writableImageCtor.newInstance(image);
        }

        private Object newImageResource(final int width, final int height, final Runnable onDecode) throws Exception {
            return newImageResource(width, height, onDecode, null);
        }

        private Object newImageResource(
                final int width, final int height, final Runnable onDecode, final Object decodedResult)
                throws Exception {
            return this.imageResCtor.newInstance(width, height, onDecode, decodedResult);
        }

        private Object newAtlas(final Object imageResource) throws Exception {
            return this.atlasCtor.newInstance(imageResource);
        }

        private Object newModelImage(final Object imageResource) throws Exception {
            return this.modelImageCtor.newInstance(imageResource);
        }

        private Object newTextureImage(final Object imageResource) throws Exception {
            return this.textureImageCtor.newInstance(imageResource);
        }

        private Object newTexInputData(final Object modelImage) throws Exception {
            return this.texInputDataCtor.newInstance(modelImage);
        }

        private Object newTexInputExt(final Object inputData) throws Exception {
            return this.texInputExtCtor.newInstance(inputData);
        }

        private Object newGTexture(final Object imageResource, final int mipmapLevel, final boolean premultiplied)
                throws Exception {
            return this.gTextureCtor.newInstance(imageResource, mipmapLevel, premultiplied);
        }

        private Object newArtMesh(final Object texInputExt, final Object gTexture) throws Exception {
            return this.artMeshCtor.newInstance(texInputExt, gTexture);
        }

        private Object newModelSource(final Object textureManager, final List<Object> artMeshes) throws Exception {
            return this.modelSourceCtor.newInstance(textureManager, artMeshes);
        }

        private Object newTextureManager(
                final List<Object> atlases, final List<Object> textureImages, final List<Object> modelImages)
                throws Exception {
            return newTextureManager(atlases, textureImages, modelImages, null);
        }

        @SuppressWarnings("unchecked")
        private Object newTextureManager(
                final List<Object> atlases,
                final List<Object> textureImages,
                final List<Object> modelImages,
                final Boolean modelImageMode)
                throws Exception {
            final List<Object> children = (List<Object>) this.arrayListCtor.newInstance();
            children.addAll(textureImages);
            final Object group = this.textureGroupCtor.newInstance(children);
            if (this.includeModeField) {
                return this.textureManagerCtor.newInstance(atlases, modelImages, group, modelImageMode);
            }
            return this.textureManagerCtor.newInstance(atlases, modelImages, group);
        }

        private static String toBinaryName(final String internalName) {
            return internalName.replace('/', '.');
        }

        private static byte[] buildCArrayListBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, CARRAY_LIST_INTERNAL, null, "java/util/ArrayList", null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildWritableImageBytes() {
            return buildSingleGetterHolder(
                    WRITABLE_IMAGE_INTERNAL, "image", "getJBufferedImage", "java/awt/image/BufferedImage");
        }

        private static byte[] buildImageResourceBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, IMAGE_RES_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "width", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "height", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "onDecode", "Ljava/lang/Runnable;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "decodedResult", "Ljava/lang/Object;", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "<init>", "(IILjava/lang/Runnable;Ljava/lang/Object;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, IMAGE_RES_INTERNAL, "width", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, IMAGE_RES_INTERNAL, "height", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, IMAGE_RES_INTERNAL, "onDecode", "Ljava/lang/Runnable;");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 4);
            init.visitFieldInsn(Opcodes.PUTFIELD, IMAGE_RES_INTERNAL, "decodedResult", "Ljava/lang/Object;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitConstBooleanMethod(cw, "isDisposed", false);
            emitConstBooleanMethod(cw, "turboism$needsPredecode", true);
            emitIntFieldGetter(cw, IMAGE_RES_INTERNAL, "width", "getWidth");
            emitIntFieldGetter(cw, IMAGE_RES_INTERNAL, "height", "getHeight");

            final MethodVisitor getImage =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getImageOrNullIfDisposed", "()Ljava/lang/Object;", null, null);
            getImage.visitCode();
            getImage.visitVarInsn(Opcodes.ALOAD, 0);
            getImage.visitFieldInsn(Opcodes.GETFIELD, IMAGE_RES_INTERNAL, "onDecode", "Ljava/lang/Runnable;");
            getImage.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/lang/Runnable", "run", "()V", true);
            getImage.visitVarInsn(Opcodes.ALOAD, 0);
            getImage.visitFieldInsn(Opcodes.GETFIELD, IMAGE_RES_INTERNAL, "decodedResult", "Ljava/lang/Object;");
            getImage.visitInsn(Opcodes.ARETURN);
            getImage.visitMaxs(0, 0);
            getImage.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildSingleGetterHolder(
                final String ownerInternal,
                final String fieldName,
                final String getterName,
                final String fieldTypeInternal) {
            final String desc = "L" + fieldTypeInternal + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, ownerInternal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, fieldName, desc, null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + desc + ")V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, ownerInternal, fieldName, desc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitObjectFieldGetter(cw, ownerInternal, fieldName, getterName, desc);
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildTextureManagerBytes(final boolean includeModeField) {
            final String groupDesc = "L" + TEXTURE_GROUP_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, TEXTURE_MANAGER_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "atlases", "Ljava/util/List;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "modelImages", "Ljava/util/List;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "textureList", groupDesc, null, null)
                    .visitEnd();
            if (includeModeField) {
                cw.visitField(
                                Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                                "isTextureInputModelImageMode",
                                "Ljava/lang/Boolean;",
                                null,
                                null)
                        .visitEnd();
            }

            final String ctorDesc = includeModeField
                    ? "(Ljava/util/List;Ljava/util/List;" + groupDesc + "Ljava/lang/Boolean;)V"
                    : "(Ljava/util/List;Ljava/util/List;" + groupDesc + ")V";
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", ctorDesc, null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, TEXTURE_MANAGER_INTERNAL, "atlases", "Ljava/util/List;");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, TEXTURE_MANAGER_INTERNAL, "modelImages", "Ljava/util/List;");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, TEXTURE_MANAGER_INTERNAL, "textureList", groupDesc);
            if (includeModeField) {
                init.visitVarInsn(Opcodes.ALOAD, 0);
                init.visitVarInsn(Opcodes.ALOAD, 4);
                init.visitFieldInsn(
                        Opcodes.PUTFIELD,
                        TEXTURE_MANAGER_INTERNAL,
                        "isTextureInputModelImageMode",
                        "Ljava/lang/Boolean;");
            }
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitObjectFieldGetter(cw, TEXTURE_MANAGER_INTERNAL, "atlases", "getTextureAtlases", "Ljava/util/List;");
            emitObjectFieldGetter(cw, TEXTURE_MANAGER_INTERNAL, "modelImages", "getAllModelImages", "Ljava/util/List;");
            emitObjectFieldGetter(cw, TEXTURE_MANAGER_INTERNAL, "textureList", "getTextureList", groupDesc);
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildGTextureBytes() {
            final String resDesc = "L" + IMAGE_RES_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, GTEXTURE_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "srcImageResource", resDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "mipmapLevel", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "isPremultiplied", "Z", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + resDesc + "IZ)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, GTEXTURE_INTERNAL, "srcImageResource", resDesc);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, GTEXTURE_INTERNAL, "mipmapLevel", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, GTEXTURE_INTERNAL, "isPremultiplied", "Z");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitObjectFieldGetter(cw, GTEXTURE_INTERNAL, "srcImageResource", "getSrcImageResource", resDesc);
            emitIntFieldGetter(cw, GTEXTURE_INTERNAL, "mipmapLevel", "getMipmapLevel");
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildArtMeshBytes() {
            final String extDesc = "L" + TEX_INPUT_EXT_INTERNAL + ";";
            final String texDesc = "L" + GTEXTURE_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, ART_MESH_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "ext", extDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "texture", texDesc, null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + extDesc + texDesc + ")V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, ART_MESH_INTERNAL, "ext", extDesc);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, ART_MESH_INTERNAL, "texture", texDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitObjectFieldGetter(cw, ART_MESH_INTERNAL, "ext", "getTextureInputExtension", extDesc);
            emitObjectFieldGetter(cw, ART_MESH_INTERNAL, "texture", "getTexture", texDesc);
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildModelSourceBytes() {
            final String mgrDesc = "L" + TEXTURE_MANAGER_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MODEL_SOURCE_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "textureManager", mgrDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "artMeshes", "Ljava/util/List;", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + mgrDesc + "Ljava/util/List;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, MODEL_SOURCE_INTERNAL, "textureManager", mgrDesc);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, MODEL_SOURCE_INTERNAL, "artMeshes", "Ljava/util/List;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitObjectFieldGetter(cw, MODEL_SOURCE_INTERNAL, "textureManager", "getTextureManager", mgrDesc);
            emitObjectFieldGetter(cw, MODEL_SOURCE_INTERNAL, "artMeshes", "getAllArtMeshes", "Ljava/util/List;");
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static void emitConstBooleanMethod(final ClassWriter cw, final String name, final boolean value) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "()Z", null, null);
            mv.visitCode();
            mv.visitInsn(value ? Opcodes.ICONST_1 : Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static void emitIntFieldGetter(
                final ClassWriter cw, final String owner, final String field, final String method) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, method, "()I", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, owner, field, "I");
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static void emitObjectFieldGetter(
                final ClassWriter cw, final String owner, final String field, final String method, final String desc) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, method, "()" + desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, owner, field, desc);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }

    private static final class ChildFirstStubLoader extends ClassLoader {

        private final Map<String, byte[]> definitions;

        private ChildFirstStubLoader(final Map<String, byte[]> definitions) {
            super(PredecodePriorityOrderTest.class.getClassLoader());
            this.definitions = definitions;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    final byte[] bytecode = this.definitions.get(name);
                    if (bytecode != null) {
                        loaded = defineClass(name, bytecode, 0, bytecode.length);
                    } else {
                        loaded = super.loadClass(name, false);
                    }
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
    }
}
