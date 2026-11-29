package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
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

    /**
     * Loads minimal Cubism texture-manager stub classes in an isolated {@link ClassLoader} so tests
     * exercise {@link ImageDecodeBridge#scheduleTextureManagerPredecode} without touching shared
     * classpath fixtures.
     */
    private static final class StubTextureFixture {

        private static final String IMAGE_RES_INTERNAL = "com/live2d/graphics/CImageResource";
        private static final String CARRAY_LIST_INTERNAL = "com/live2d/type/CArrayList";
        private static final String ATLAS_INTERNAL = "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas";
        private static final String MODEL_IMAGE_INTERNAL = "com/live2d/cubism/doc/model/texture/modelImage/CModelImage";
        private static final String TEXTURE_IMAGE_INTERNAL = "com/live2d/cubism/doc/model/texture/CTextureImage";
        private static final String TEXTURE_GROUP_INTERNAL = "com/live2d/cubism/doc/model/texture/TextureImageGroup";
        private static final String TEXTURE_MANAGER_INTERNAL = "com/live2d/cubism/doc/model/texture/CTextureManager";

        private final ChildFirstStubLoader loader;
        private final Constructor<?> imageResCtor;
        private final Constructor<?> arrayListCtor;
        private final Constructor<?> atlasCtor;
        private final Constructor<?> modelImageCtor;
        private final Constructor<?> textureImageCtor;
        private final Constructor<?> textureGroupCtor;
        private final Constructor<?> textureManagerCtor;

        private StubTextureFixture() throws Exception {
            final Map<String, byte[]> classes = new HashMap<>();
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
            classes.put(toBinaryName(TEXTURE_MANAGER_INTERNAL), buildTextureManagerBytes());

            this.loader = new ChildFirstStubLoader(classes);
            final Class<?> imageResClass = this.loader.loadClass(toBinaryName(IMAGE_RES_INTERNAL));
            final Class<?> arrayListClass = this.loader.loadClass(toBinaryName(CARRAY_LIST_INTERNAL));
            final Class<?> atlasClass = this.loader.loadClass(toBinaryName(ATLAS_INTERNAL));
            final Class<?> modelImageClass = this.loader.loadClass(toBinaryName(MODEL_IMAGE_INTERNAL));
            final Class<?> textureImageClass = this.loader.loadClass(toBinaryName(TEXTURE_IMAGE_INTERNAL));
            final Class<?> textureGroupClass = this.loader.loadClass(toBinaryName(TEXTURE_GROUP_INTERNAL));
            final Class<?> textureManagerClass = this.loader.loadClass(toBinaryName(TEXTURE_MANAGER_INTERNAL));

            this.imageResCtor = imageResClass.getConstructor(int.class, int.class, Runnable.class);
            this.arrayListCtor = arrayListClass.getConstructor();
            this.atlasCtor = atlasClass.getConstructor(imageResClass);
            this.modelImageCtor = modelImageClass.getConstructor(imageResClass);
            this.textureImageCtor = textureImageClass.getConstructor(imageResClass);
            this.textureGroupCtor = textureGroupClass.getConstructor(arrayListClass);
            this.textureManagerCtor = textureManagerClass.getConstructor(List.class, List.class, textureGroupClass);
        }

        private Object newImageResource(final int width, final int height, final Runnable onDecode) throws Exception {
            return this.imageResCtor.newInstance(width, height, onDecode);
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

        @SuppressWarnings("unchecked")
        private Object newTextureManager(
                final List<Object> atlases, final List<Object> textureImages, final List<Object> modelImages)
                throws Exception {
            final List<Object> children = (List<Object>) this.arrayListCtor.newInstance();
            children.addAll(textureImages);
            final Object group = this.textureGroupCtor.newInstance(children);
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

        private static byte[] buildImageResourceBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, IMAGE_RES_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "width", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "height", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "onDecode", "Ljava/lang/Runnable;", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(IILjava/lang/Runnable;)V", null, null);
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
            getImage.visitInsn(Opcodes.ACONST_NULL);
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

        private static byte[] buildTextureManagerBytes() {
            final String groupDesc = "L" + TEXTURE_GROUP_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, TEXTURE_MANAGER_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "atlases", "Ljava/util/List;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "modelImages", "Ljava/util/List;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "textureList", groupDesc, null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/List;Ljava/util/List;" + groupDesc + ")V", null, null);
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
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitObjectFieldGetter(cw, TEXTURE_MANAGER_INTERNAL, "atlases", "getTextureAtlases", "Ljava/util/List;");
            emitObjectFieldGetter(cw, TEXTURE_MANAGER_INTERNAL, "modelImages", "getAllModelImages", "Ljava/util/List;");
            emitObjectFieldGetter(cw, TEXTURE_MANAGER_INTERNAL, "textureList", "getTextureList", groupDesc);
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
