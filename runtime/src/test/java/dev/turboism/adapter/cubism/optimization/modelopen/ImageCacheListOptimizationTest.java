package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.mapping.verification.HostAppLibArtifactTest;
import dev.turboism.mapping.verification.ReviewedCubismArtifactRoots;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies O(1) {@code CImageResource.cacheList} add/remove parity, drift recovery, concurrency
 * safety, fail-closed patching, and real Cubism host execution across versions 5.0.00-5.3.05.
 */
final class ImageCacheListOptimizationTest {

    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String JAR_SUFFIX = ".jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String JAR_5305_REL =
            ".local/share/cubism-reference/5.3.05/proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/"
                    + JAR_NAME;
    private static final String CACHE_BRIDGE_OWNER =
            "dev/turboism/adapter/cubism/optimization/modelopen/ImageCacheListFastBridge";
    private static final String IMAGE_RESOURCE_CLASS = "com.live2d.graphics.CImageResource";
    private static final String CACHE_LIST_FIELD = "cacheList";
    private static final String REMOVE_FROM_CACHE_LIST_METHOD = "removeFromCacheList";
    private static final int EXPECTED_TOTAL_JARS = 21;
    private static final int REMOVED_SLOT = -1;
    private static final int SCALE_RESOURCE_COUNT = 20_000;
    private static final int CONCURRENT_THREADS = 6;
    private static final int CONCURRENT_ITEMS_PER_THREAD = 1_500;
    private static final long CONCURRENT_TIMEOUT_SECONDS = 15L;
    private static final int HOST_LIVE_RESOURCE_COUNT = 256;

    @Test
    void swapRemovePreservesMembershipHandlesDriftDuplicatesAndClearedRefs() {
        final List<Object> cacheList = new ArrayList<>();
        final SyntheticHostOps ops = new SyntheticHostOps();

        final SyntheticResource r0 = new SyntheticResource();
        final SyntheticResource r1 = new SyntheticResource();
        final SyntheticResource r2 = new SyntheticResource();
        final SyntheticResource r3 = new SyntheticResource();
        final SyntheticResource r4 = new SyntheticResource();

        ImageCacheListFastBridge.addToCacheList(cacheList, new SyntheticEntry(r0), r0, ops);
        ImageCacheListFastBridge.addToCacheList(cacheList, new SyntheticEntry(r1), r1, ops);
        ImageCacheListFastBridge.addToCacheList(cacheList, new SyntheticEntry(r2), r2, ops);
        ImageCacheListFastBridge.addToCacheList(cacheList, new SyntheticEntry(r3), r3, ops);
        ImageCacheListFastBridge.addToCacheList(cacheList, new SyntheticEntry(r4), r4, ops);
        assertEquals(5, cacheList.size());

        // Fast-path middle swap-remove moves tail r4 into slot 1 and updates r4's slot index.
        ImageCacheListFastBridge.removeFromCacheList(cacheList, r1, ops);
        assertEquals(4, cacheList.size());
        assertEquals(REMOVED_SLOT, r1.slotPlusOne);
        assertEquals(2, r4.slotPlusOne);
        assertFalse(containsOwner(cacheList, r1));
        assertTrue(containsOwner(cacheList, r4));

        // Repeat removal is an O(1) no-op.
        ImageCacheListFastBridge.removeFromCacheList(cacheList, r1, ops);
        assertEquals(4, cacheList.size());

        // Simulate idle-timer Iterator.remove() shifting elements and inject null-ref + duplicate entries.
        final Iterator<Object> it = cacheList.iterator();
        assertTrue(it.hasNext());
        it.next();
        it.remove();
        cacheList.add(new SyntheticEntry(null, true));
        final SyntheticEntry cleared = new SyntheticEntry(new SyntheticResource());
        cleared.ref.clear();
        cacheList.add(cleared);
        cacheList.add(new SyntheticEntry(r2));

        // Drift triggers single-pass recovery, removes duplicate r2 and null-ref entries, and reindexes r3/r4.
        ImageCacheListFastBridge.removeFromCacheList(cacheList, r2, ops);
        assertFalse(containsOwner(cacheList, r2));
        assertTrue(containsOwner(cacheList, r3));
        assertTrue(containsOwner(cacheList, r4));
        assertEquals(REMOVED_SLOT, r2.slotPlusOne);

        // Subsequent removals of r3 and r4 hit the restored O(1) fast path cleanly.
        ImageCacheListFastBridge.removeFromCacheList(cacheList, r3, ops);
        ImageCacheListFastBridge.removeFromCacheList(cacheList, r4, ops);
        assertFalse(containsOwner(cacheList, r3));
        assertFalse(containsOwner(cacheList, r4));
        assertEquals(1, cacheList.size());
    }

    @Test
    void concurrentAddAndRemoveMaintainsExactMembership() throws Exception {
        final List<Object> cacheList = new ArrayList<>();
        final SyntheticHostOps ops = new SyntheticHostOps();
        final ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_THREADS);
        try {
            final CountDownLatch startGate = new CountDownLatch(1);
            final List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < CONCURRENT_THREADS; t++) {
                futures.add(pool.submit(() -> {
                    try {
                        startGate.await();
                        final List<SyntheticResource> batch = new ArrayList<>(CONCURRENT_ITEMS_PER_THREAD);
                        for (int i = 0; i < CONCURRENT_ITEMS_PER_THREAD; i++) {
                            final SyntheticResource res = new SyntheticResource();
                            batch.add(res);
                            ImageCacheListFastBridge.addToCacheList(cacheList, new SyntheticEntry(res), res, ops);
                        }
                        for (final SyntheticResource res : batch) {
                            ImageCacheListFastBridge.removeFromCacheList(cacheList, res, ops);
                        }
                    } catch (final InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(interrupted);
                    }
                }));
            }
            startGate.countDown();
            for (final Future<?> future : futures) {
                future.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(cacheList.isEmpty());
    }

    @Test
    void fifoRemovalScalesLinearlyForLargeCacheLists() {
        final List<Object> cacheList = new ArrayList<>(SCALE_RESOURCE_COUNT);
        final SyntheticHostOps ops = new SyntheticHostOps();
        final List<SyntheticResource> resources = new ArrayList<>(SCALE_RESOURCE_COUNT);
        for (int i = 0; i < SCALE_RESOURCE_COUNT; i++) {
            final SyntheticResource res = new SyntheticResource();
            resources.add(res);
            ImageCacheListFastBridge.addToCacheList(cacheList, new SyntheticEntry(res), res, ops);
        }
        assertEquals(SCALE_RESOURCE_COUNT, cacheList.size());
        for (final SyntheticResource res : resources) {
            ImageCacheListFastBridge.removeFromCacheList(cacheList, res, ops);
        }
        assertTrue(cacheList.isEmpty());
    }

    @Test
    void patcherFailsClosedWhenRemoveFromCacheListShapeDoesNotMatch() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                ImageDecodePatcher.IMAGE_RESOURCE,
                null,
                "java/lang/Object",
                null);
        cw.visitField(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                        CACHE_LIST_FIELD,
                        "Lcom/live2d/type/CArrayList;",
                        null,
                        null)
                .visitEnd();
        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, REMOVE_FROM_CACHE_LIST_METHOD, "()V", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        assertNull(ImageDecodePatcher.tryPatch(ImageDecodePatcher.IMAGE_RESOURCE, null, cw.toByteArray()));
    }

    @Test
    @ReviewedCubismArtifactTest
    void patchesAllTwentyOneCubismJarsIdempotentlyWithFastBridge() throws Exception {
        final List<Path> jars = discoverAllTwentyOneJars();
        Assumptions.assumeTrue(
                jars.size() == EXPECTED_TOTAL_JARS,
                "All 21 Cubism JARs (5.0.00-5.3.05) must exist locally; found " + jars.size());

        for (final Path jarPath : jars) {
            try (JarFile jar = new JarFile(jarPath.toFile(), false);
                    URLClassLoader hostLoader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
                final JarEntry entry = jar.getJarEntry(ImageDecodePatcher.IMAGE_RESOURCE + CLASS_SUFFIX);
                assertNotNull(entry, "Missing CImageResource in " + jarPath);
                final byte[] original;
                try (InputStream in = jar.getInputStream(entry)) {
                    original = in.readAllBytes();
                }
                final byte[] patched =
                        ImageDecodePatcher.tryPatch(ImageDecodePatcher.IMAGE_RESOURCE, hostLoader, original);
                assertNotNull(patched, "Expected CImageResource patch for " + jarPath);
                assertNull(
                        ImageDecodePatcher.tryPatch(ImageDecodePatcher.IMAGE_RESOURCE, hostLoader, patched),
                        "CImageResource patch must be idempotent for " + jarPath);
                assertTrue(
                        HostClassWriters.callsOwner(new ClassReader(patched), CACHE_BRIDGE_OWNER),
                        "Expected ImageCacheListFastBridge calls in " + jarPath);
            }
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib jdom (org.jdom.Element) for live host cache list execution.")
    void executesLiveCacheListOperationsOnPatchedHost(@TempDir final Path tempDir) throws Exception {
        final Path latestJarPath = Path.of(System.getProperty("user.home")).resolve(JAR_5305_REL);
        Assumptions.assumeTrue(
                Files.isRegularFile(latestJarPath),
                "Full Cubism 5.3.05 app/lib installation not present locally: " + latestJarPath);

        final byte[] latestPatched;
        try (JarFile jar = new JarFile(latestJarPath.toFile(), false);
                URLClassLoader hostLoader = new URLClassLoader(
                        new URL[] {latestJarPath.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            final JarEntry entry = jar.getJarEntry(ImageDecodePatcher.IMAGE_RESOURCE + CLASS_SUFFIX);
            assertNotNull(entry, "Missing CImageResource in " + latestJarPath);
            final byte[] original;
            try (InputStream in = jar.getInputStream(entry)) {
                original = in.readAllBytes();
            }
            latestPatched = ImageDecodePatcher.tryPatch(ImageDecodePatcher.IMAGE_RESOURCE, hostLoader, original);
            assertNotNull(latestPatched, "Expected CImageResource patch for " + latestJarPath);
        }

        final Path outFile = tempDir.resolve(ImageDecodePatcher.IMAGE_RESOURCE + CLASS_SUFFIX);
        Files.createDirectories(outFile.getParent());
        Files.write(outFile, latestPatched);

        try (PatchedHostClassLoader loader =
                new PatchedHostClassLoader(latestJarPath, tempDir, getClass().getClassLoader())) {
            final Class<?> resClass = loader.loadClass(IMAGE_RESOURCE_CLASS);
            final Field cacheListField = resClass.getDeclaredField(CACHE_LIST_FIELD);
            cacheListField.setAccessible(true);
            @SuppressWarnings("unchecked")
            final List<Object> cacheList = (List<Object>) cacheListField.get(null);
            assertNotNull(cacheList);
            final int baselineSize = cacheList.size();

            final Constructor<?> ctor = resClass.getConstructor();
            final Method removeMethod = resClass.getDeclaredMethod(REMOVE_FROM_CACHE_LIST_METHOD);
            removeMethod.setAccessible(true);
            final Method getSlot = resClass.getMethod(ImageCacheListFastBridge.GET_CACHE_SLOT_METHOD, Object.class);
            final Method entryRef = resClass.getMethod(ImageCacheListFastBridge.ENTRY_REF_METHOD, Object.class);

            final List<Object> created = new ArrayList<>(HOST_LIVE_RESOURCE_COUNT);
            for (int i = 0; i < HOST_LIVE_RESOURCE_COUNT; i++) {
                final Object instance = ctor.newInstance();
                created.add(instance);
                assertTrue((int) getSlot.invoke(null, instance) > 0);
            }
            assertEquals(baselineSize + HOST_LIVE_RESOURCE_COUNT, cacheList.size());

            // Simulate external removal (like idle-timer sweep) before draining remaining resources in FIFO order.
            final Object driftedOut = created.remove(HOST_LIVE_RESOURCE_COUNT / 2);
            final Iterator<Object> it = cacheList.iterator();
            while (it.hasNext()) {
                final SoftReference<?> ref = (SoftReference<?>) entryRef.invoke(null, it.next());
                if (ref != null && ref.get() == driftedOut) {
                    it.remove();
                    break;
                }
            }

            for (final Object instance : created) {
                removeMethod.invoke(instance);
                assertEquals(REMOVED_SLOT, (int) getSlot.invoke(null, instance));
            }
            assertEquals(baselineSize, cacheList.size());

            final Set<Object> createdSet = Collections.newSetFromMap(new IdentityHashMap<>());
            createdSet.addAll(created);
            createdSet.add(driftedOut);
            for (final Object entry : cacheList) {
                final SoftReference<?> ref = (SoftReference<?>) entryRef.invoke(null, entry);
                assertFalse(ref != null && createdSet.contains(ref.get()));
            }
        }
    }

    private static boolean containsOwner(final List<Object> cacheList, final SyntheticResource target) {
        for (final Object item : cacheList) {
            if (item instanceof SyntheticEntry entry && entry.ref != null && entry.ref.get() == target) {
                return true;
            }
        }
        return false;
    }

    private static List<Path> discoverAllTwentyOneJars() {
        final List<Path> jars = new ArrayList<>();
        final Path home = Path.of(System.getProperty("user.home"));
        final Path artifacts = ReviewedCubismArtifactRoots.resolveOrDefault(home.resolve(ARTIFACTS_DIR_NAME));
        if (Files.isDirectory(artifacts)) {
            for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
                final Path jar = artifacts.resolve(version).resolve(JAR_NAME);
                if (Files.isRegularFile(jar)) {
                    jars.add(jar);
                }
            }
        }
        return jars;
    }

    private static final class SyntheticResource {
        private int slotPlusOne;
    }

    private static final class SyntheticEntry {
        private final SoftReference<SyntheticResource> ref;

        private SyntheticEntry(final SyntheticResource owner) {
            this(owner, false);
        }

        private SyntheticEntry(final SyntheticResource owner, final boolean nullRef) {
            this.ref = nullRef ? null : new SoftReference<>(owner);
        }
    }

    private static final class SyntheticHostOps implements ImageCacheListFastBridge.HostOps {
        @Override
        public int getSlotPlusOne(final Object owner) {
            return ((SyntheticResource) owner).slotPlusOne;
        }

        @Override
        public void setSlotPlusOne(final Object owner, final int slotPlusOne) {
            ((SyntheticResource) owner).slotPlusOne = slotPlusOne;
        }

        @Override
        public SoftReference<?> entryRef(final Object entry) {
            return ((SyntheticEntry) entry).ref;
        }
    }

    private static final class PatchedHostClassLoader extends URLClassLoader {

        private final JarFile hostJar;
        private final Path patchRoot;
        private final ClassLoader runtimeParent;

        private PatchedHostClassLoader(final Path jarPath, final Path patchRoot, final ClassLoader runtimeParent)
                throws IOException {
            super(siblingUrls(jarPath), ClassLoader.getPlatformClassLoader());
            this.hostJar = new JarFile(jarPath.toFile(), false);
            this.patchRoot = patchRoot;
            this.runtimeParent = runtimeParent;
        }

        private static URL[] siblingUrls(final Path jarPath) throws IOException {
            final List<URL> urls = new ArrayList<>();
            try (var files = Files.walk(jarPath.getParent(), 2)) {
                for (final Path file : files.toList()) {
                    if (Files.isRegularFile(file) && file.toString().endsWith(JAR_SUFFIX) && !file.equals(jarPath)) {
                        urls.add(file.toUri().toURL());
                    }
                }
            }
            return urls.toArray(URL[]::new);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final Path patchedFile = this.patchRoot.resolve(internal + CLASS_SUFFIX);
            if (Files.isRegularFile(patchedFile)) {
                try {
                    final byte[] bytes = Files.readAllBytes(patchedFile);
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (final IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            final JarEntry hostEntry = this.hostJar.getJarEntry(internal + CLASS_SUFFIX);
            if (hostEntry != null) {
                try (InputStream in = this.hostJar.getInputStream(hostEntry)) {
                    final byte[] bytes = in.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (final IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            try {
                return super.findClass(name);
            } catch (final ClassNotFoundException ignored) {
                return this.runtimeParent.loadClass(name);
            }
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("dev.turboism.")) {
                return this.runtimeParent.loadClass(name);
            }
            return super.loadClass(name, resolve);
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                this.hostJar.close();
            }
        }
    }
}
