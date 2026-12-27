package dev.turboism.adapter.cubism.optimization.clipmask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.lang.ref.WeakReference;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ClipMaskDeduplicationTest {

    @Test
    void digestDistinguishesIdentityAndOrder() {
        final Object entity1 = new Object();
        final Object entity2 = new Object();
        final Object entity3 = new Object();

        final long d1 = ClipMaskDeduplicationBridge.digestOf(List.of(entity1, entity2));
        final long d2 = ClipMaskDeduplicationBridge.digestOf(List.of(entity1, entity2));
        final long dReversed = ClipMaskDeduplicationBridge.digestOf(List.of(entity2, entity1));
        final long dDifferent = ClipMaskDeduplicationBridge.digestOf(List.of(entity1, entity3));
        final long dSingle = ClipMaskDeduplicationBridge.digestOf(List.of(entity1));

        assertEquals(d1, d2, "Identical entity lists must have identical digests");
        assertTrue(d1 != dReversed, "Order reversal must produce different digest");
        assertTrue(d1 != dDifferent, "Different entities must produce different digest");
        assertTrue(d1 != dSingle, "Different length must produce different digest");
    }

    @Test
    void targetOwnerResolvesBothMajorVersionFamilies() {
        assertEquals("com/live2d/graphics3d/rendering/e", ClipMaskDeduplicationTarget.renderSystemOwner("5.3.00"));
        assertEquals("com/live2d/graphics3d/rendering/e", ClipMaskDeduplicationTarget.renderSystemOwner("5.3.04"));
        assertEquals("com/live2d/graphics3d/rendering/d", ClipMaskDeduplicationTarget.renderSystemOwner("5.0.01"));
        assertEquals("com/live2d/graphics3d/rendering/d", ClipMaskDeduplicationTarget.renderSystemOwner("5.2.03"));
    }

    /**
     * The reviewed table must reproduce the retired prefix rule on every reviewed version.
     *
     * <p>{@code javap} of all 21 official JARs shows one render system carrying the mask pass and
     * one pool leasing its render targets per generation, so the oracle states exactly that rule
     * and the table may not drift from it.</p>
     */
    @Test
    void tableMatchesTheRetiredPrefixRuleOnEveryReviewedVersion() {
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final boolean modern = version.startsWith("5.3.");
            assertEquals(
                    "com/live2d/graphics3d/rendering/" + (modern ? "e" : "d"),
                    ClipMaskDeduplicationTarget.renderSystemOwner(version),
                    version);
            assertEquals(
                    modern
                            ? "(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;ZZ)V"
                            : "(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;Z)V",
                    ClipMaskDeduplicationTarget.renderMethodDescriptor(version),
                    version);
            assertEquals(
                    "com/live2d/graphics3d/rendering/" + (modern ? "b" : "a"),
                    ClipMaskDeduplicationTarget.maskLeasePoolOwner(version),
                    version);
            assertEquals(
                    ClipMaskDeduplicationTarget.renderSystemOwner(version),
                    ClipMaskDeduplicationTarget.forReviewedVersion(version).orElseThrow(),
                    version);
        }
        assertTrue(ClipMaskDeduplicationTarget.forReviewedVersion("5.9.99").isEmpty(), "unreviewed version");
    }

    @Test
    @SuppressWarnings("unchecked")
    void nestedFrameBoundariesPreserveCachesIsolateRenderSystemsAndAvoidIterators() throws Exception {
        final NoIteratorList<Object> components = new NoIteratorList<>();
        final NoIteratorList<Object> masks = new NoIteratorList<>();
        masks.add(new Object());
        masks.add(new Object());

        final byte[] hostBytes = buildHostStubJar();
        try (var bridge = instantiateBridgeWithStubs(hostBytes)) {
            bridge.install();
            final Class<?> clippingClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.component.GClipping");
            final Class<?> entityClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.entity.GEntity");
            final Class<?> materialClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.material.GMaterial");
            final Class<?> rendererClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.component.AGRenderer");

            final Object clipping = clippingClass.getConstructor().newInstance();
            clippingClass.getField("validMasks").set(clipping, masks);
            components.add(clipping);

            final Object entity = entityClass.getConstructor().newInstance();
            entityClass.getField("components").set(entity, new StubComponents(components));
            final Object material = materialClass.getConstructor().newInstance();
            final Object renderer = rendererClass.getConstructor().newInstance();
            rendererClass.getField("entity").set(renderer, entity);
            rendererClass.getField("material").set(renderer, material);
            final var consult = (java.util.function.BiPredicate<Object, Object>)
                    System.getProperties().get(ClipMaskDeduplicationBridge.DEDUPE_PROPERTY);
            final var record = (java.util.function.BiConsumer<Object, Object>)
                    System.getProperties().get(ClipMaskDeduplicationBridge.RECORD_PROPERTY);
            final var release = (java.util.function.Predicate<Object>)
                    System.getProperties().get(ClipMaskDeduplicationBridge.RELEASE_PROPERTY);
            final var enter = (Runnable) System.getProperties().get(ClipMaskDeduplicationBridge.FRAME_ENTER_PROPERTY);
            final var exit = (Runnable) System.getProperties().get(ClipMaskDeduplicationBridge.FRAME_PROPERTY);

            final Class<?> renderSysClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.rendering.e");
            final Class<?> leaseClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.rendering.a");
            final Object outerRenderSystem =
                    renderSysClass.getDeclaredConstructor().newInstance();
            final Object innerRenderSystem =
                    renderSysClass.getDeclaredConstructor().newInstance();
            final Object outerLease = leaseClass.getDeclaredConstructor().newInstance();
            final Object innerLease = leaseClass.getDeclaredConstructor().newInstance();
            final var leaseField = renderSysClass.getField("f");

            // Outer frame begins -> depth = 1
            enter.run();
            assertEquals(false, consult.test(outerRenderSystem, renderer));
            leaseField.set(outerRenderSystem, outerLease);
            record.accept(outerRenderSystem, renderer);
            assertEquals(true, release.test(outerRenderSystem));

            // Nested GGroupRenderer pass begins -> depth = 2
            enter.run();
            // Different renderSystem viewport must not collide with outer mask entry.
            assertEquals(false, consult.test(innerRenderSystem, renderer));
            leaseField.set(innerRenderSystem, innerLease);
            record.accept(innerRenderSystem, renderer);
            assertEquals(true, consult.test(innerRenderSystem, renderer));
            // Inner exits -> depth returns to 1; caches and outer leases MUST remain alive.
            exit.run();
            assertEquals(0L, bridge.snapshot().get("frames"));
            assertEquals(0, StubPool.releasedCount.get());

            // Sibling renderer after nested GGroupRenderer still hits outer mask cache!
            assertEquals(true, consult.test(outerRenderSystem, renderer));
            assertEquals(2L, bridge.snapshot().get("dedupeHits"));

            // Outer exits -> depth = 0 -> releases both held leases exactly once.
            exit.run();
            assertEquals(1L, bridge.snapshot().get("frames"));
            assertEquals(2, StubPool.releasedCount.get());
        } finally {
            bridgeLoader.set(null);
            StubPool.releasedCount.set(0);
        }
    }

    @Test
    void digestTableCollisionPreservesDistinctEntriesAcrossProbesAndGrow() {
        final var table = new ClipMaskDeduplicationBridge.DigestTable(8);
        final long collidingDigest = 0x5A5A5A5A5A5A5A5AL;
        final Object renderSystemA = new Object();
        final Object renderSystemB = new Object();
        final Object mask1 = new Object();
        final Object mask2 = new Object();
        final Object mask3 = new Object();
        final Object mask4 = new Object();
        final Object mask5 = new Object();
        final Object uncachedMask = new Object();

        final var entry1 = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                renderSystemA, new Object[] {mask1}, new Object(), new Object(), new Object());
        final var entry2 = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                renderSystemA, new Object[] {mask2}, new Object(), new Object(), new Object());
        final var entry3 = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                renderSystemB, new Object[] {mask1}, new Object(), new Object(), new Object());
        final var entry4 = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                renderSystemA, new Object[] {mask1, mask2}, new Object(), new Object(), new Object());
        final var entry5 = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                renderSystemA, new Object[] {mask3}, new Object(), new Object(), new Object());
        final var entry6 = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                renderSystemA, new Object[] {mask4}, new Object(), new Object(), new Object());
        final var entry7 = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                renderSystemA, new Object[] {mask5}, new Object(), new Object(), new Object());

        // Insert enough colliding entries to force linear probing and a table grow().
        table.put(collidingDigest, entry1);
        table.put(collidingDigest, entry2);
        table.put(collidingDigest, entry3);
        table.put(collidingDigest, entry4);
        table.put(collidingDigest, entry5);
        table.put(collidingDigest, entry6);
        table.put(collidingDigest, entry7);

        // Verify each exact identity resolves to its own entry with zero cross-binding.
        assertSame(entry1, table.get(collidingDigest, renderSystemA, new Object[] {mask1, mask2}, 1));
        assertSame(entry2, table.get(collidingDigest, renderSystemA, new Object[] {mask2}, 1));
        assertSame(entry3, table.get(collidingDigest, renderSystemB, new Object[] {mask1}, 1));
        assertSame(entry4, table.get(collidingDigest, renderSystemA, new Object[] {mask1, mask2}, 2));
        assertSame(entry5, table.get(collidingDigest, renderSystemA, new Object[] {mask3}, 1));
        assertSame(entry6, table.get(collidingDigest, renderSystemA, new Object[] {mask4}, 1));
        assertSame(entry7, table.get(collidingDigest, renderSystemA, new Object[] {mask5}, 1));

        // Verify probe termination on an uncached identity sharing the colliding digest.
        assertNull(table.get(collidingDigest, renderSystemA, new Object[] {uncachedMask}, 1));
        assertNull(table.get(collidingDigest, renderSystemB, new Object[] {mask2}, 1));

        // Verify exact-identity put updates in place without clobbering colliding siblings.
        final var updatedEntry2 = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                renderSystemA, new Object[] {mask2}, new Object(), new Object(), new Object());
        table.put(collidingDigest, updatedEntry2);
        assertSame(updatedEntry2, table.get(collidingDigest, renderSystemA, new Object[] {mask2}, 1));
        assertSame(entry1, table.get(collidingDigest, renderSystemA, new Object[] {mask1}, 1));
        assertSame(entry3, table.get(collidingDigest, renderSystemB, new Object[] {mask1}, 1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void forcedDigestCollisionNeverCrossBindsMaskTextures() throws Exception {
        final NoIteratorList<Object> componentsB = new NoIteratorList<>();
        final NoIteratorList<Object> masksB = new NoIteratorList<>();
        final Object maskA = new Object();
        final Object maskB = new Object();
        masksB.add(maskB);

        final byte[] hostBytes = buildHostStubJar();
        try (var bridge = instantiateBridgeWithStubs(hostBytes)) {
            bridge.install();
            final Class<?> clippingClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.component.GClipping");
            final Class<?> entityClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.entity.GEntity");
            final Class<?> materialClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.material.GMaterial");
            final Class<?> rendererClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.component.AGRenderer");
            final Class<?> renderSysClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.rendering.e");
            final Class<?> leaseClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.rendering.a");
            final Class<?> textureClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.texture.GRenderTexture");
            final Class<?> vecClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.type.GVector2");

            final Object clippingB = clippingClass.getConstructor().newInstance();
            clippingClass.getField("validMasks").set(clippingB, masksB);
            componentsB.add(clippingB);

            final Object entityB = entityClass.getConstructor().newInstance();
            entityClass.getField("components").set(entityB, new StubComponents(componentsB));
            final Object materialB = materialClass.getConstructor().newInstance();
            final Object rendererB = rendererClass.getConstructor().newInstance();
            rendererClass.getField("entity").set(rendererB, entityB);
            rendererClass.getField("material").set(rendererB, materialB);

            final Object renderSystem = renderSysClass.getDeclaredConstructor().newInstance();
            final Object leaseA = leaseClass.getDeclaredConstructor().newInstance();
            final Object leaseB = leaseClass.getDeclaredConstructor().newInstance();
            final Object textureA = textureClass.getDeclaredConstructor().newInstance();
            final Object scaleA =
                    vecClass.getDeclaredConstructor(float.class, float.class).newInstance(1.0f / 256.0f, 1.0f / 256.0f);
            final var leaseField = renderSysClass.getField("f");

            // Force a colliding entry for maskA under maskB's exact frameMaskKey.
            final long collidingKey = ClipMaskDeduplicationBridge.frameMaskKey(
                    renderSystem, ClipMaskDeduplicationBridge.digestOf(masksB));
            final var entryA = new ClipMaskDeduplicationBridge.CachedMaskEntry(
                    renderSystem, new Object[] {maskA}, leaseA, textureA, scaleA);
            bridge.currentFrameMasks.put(collidingKey, entryA);

            final var consult = (java.util.function.BiPredicate<Object, Object>)
                    System.getProperties().get(ClipMaskDeduplicationBridge.DEDUPE_PROPERTY);
            final var record = (java.util.function.BiConsumer<Object, Object>)
                    System.getProperties().get(ClipMaskDeduplicationBridge.RECORD_PROPERTY);
            final var exit = (Runnable) System.getProperties().get(ClipMaskDeduplicationBridge.FRAME_PROPERTY);

            // Consulting rendererB must miss and must not cross-bind leaseA.
            assertFalse(consult.test(renderSystem, rendererB));
            assertNull(leaseField.get(renderSystem));
            assertEquals(0L, bridge.snapshot().get("dedupeHits"));

            // Recording rendererB's pass stores a separate entry under the colliding digest.
            leaseField.set(renderSystem, leaseB);
            record.accept(renderSystem, rendererB);
            assertEquals(1L, bridge.snapshot().get("dedupeMisses"));

            // Subsequent consult for rendererB hits leaseB while entryA remains intact.
            leaseField.set(renderSystem, null);
            assertTrue(consult.test(renderSystem, rendererB));
            assertSame(leaseB, leaseField.get(renderSystem));
            assertSame(entryA, bridge.currentFrameMasks.get(collidingKey, renderSystem, new Object[] {maskA}, 1));
            assertEquals(1L, bridge.snapshot().get("dedupeHits"));

            exit.run();
        } finally {
            bridgeLoader.set(null);
            StubPool.releasedCount.set(0);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void frameBoundaryReleasesMaskEntityRefsAndCollectsDroppedRenderersAndClippings() throws Exception {
        final byte[] hostBytes = buildHostStubJar();
        try (var bridge = instantiateBridgeWithStubs(hostBytes)) {
            bridge.install();
            final Class<?> renderSysClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.rendering.e");
            final Class<?> leaseClass = bridgeLoader.get().loadClass("com.live2d.graphics3d.rendering.a");
            final Object renderSystem = renderSysClass.getDeclaredConstructor().newInstance();
            final var leaseField = renderSysClass.getField("f");

            final var consult = (java.util.function.BiPredicate<Object, Object>)
                    System.getProperties().get(ClipMaskDeduplicationBridge.DEDUPE_PROPERTY);
            final var record = (java.util.function.BiConsumer<Object, Object>)
                    System.getProperties().get(ClipMaskDeduplicationBridge.RECORD_PROPERTY);
            final var enter = (Runnable) System.getProperties().get(ClipMaskDeduplicationBridge.FRAME_ENTER_PROPERTY);
            final var exit = (Runnable) System.getProperties().get(ClipMaskDeduplicationBridge.FRAME_PROPERTY);

            // Step 1: render one frame while keeping renderer + clipping alive -> mask entity is GC'd after boundary.
            final Object[] liveHolder = createLiveRendererGraph(bridgeLoader.get());
            final WeakReference<Object> liveMaskRef = runFrameAndDropMaskOnly(
                    liveHolder, renderSystem, leaseClass, leaseField, consult, record, enter, exit);
            assertEquals(1L, bridge.snapshot().get("cachedRenderers"), "live renderer stays cached across frame");
            assertCollected(liveMaskRef, "mask GEntity after onFrameBoundary() while AGRenderer stays alive");
            assertEquals(1L, bridge.snapshot().get("cachedRenderers"), "live renderer remains cached after mask GC");

            // Drop strong references to liveHolder's renderer/clipping and verify both are collected.
            final WeakReference<Object> rendererRef = new WeakReference<>(liveHolder[0]);
            final WeakReference<Object> clippingRef = new WeakReference<>(liveHolder[1]);
            liveHolder[0] = null;
            liveHolder[1] = null;
            assertCollected(rendererRef, "AGRenderer after strong refs dropped");
            assertCollected(clippingRef, "GClipping after strong refs dropped");

            // Step 2: next frame boundary expunges the dead entry synchronously.
            enter.run();
            exit.run();
            assertEquals(
                    0L,
                    bridge.snapshot().get("cachedRenderers"),
                    "cachedRenderers must converge to 0 after GC and frame boundary");
        } finally {
            bridgeLoader.set(null);
            StubPool.releasedCount.set(0);
        }
    }

    private static Object[] createLiveRendererGraph(final ClassLoader loader) throws Exception {
        final Class<?> clippingClass = loader.loadClass("com.live2d.graphics3d.component.GClipping");
        final Class<?> entityClass = loader.loadClass("com.live2d.graphics3d.entity.GEntity");
        final Class<?> materialClass = loader.loadClass("com.live2d.graphics3d.material.GMaterial");
        final Class<?> rendererClass = loader.loadClass("com.live2d.graphics3d.component.AGRenderer");

        final NoIteratorList<Object> masks = new NoIteratorList<>();
        final NoIteratorList<Object> components = new NoIteratorList<>();
        final Object clipping = clippingClass.getConstructor().newInstance();
        clippingClass.getField("validMasks").set(clipping, masks);
        components.add(clipping);

        final Object entity = entityClass.getConstructor().newInstance();
        entityClass.getField("components").set(entity, new StubComponents(components));
        final Object material = materialClass.getConstructor().newInstance();
        final Object renderer = rendererClass.getConstructor().newInstance();
        rendererClass.getField("entity").set(renderer, entity);
        rendererClass.getField("material").set(renderer, material);
        return new Object[] {renderer, clipping, masks};
    }

    @SuppressWarnings("unchecked")
    private static WeakReference<Object> runFrameAndDropMaskOnly(
            final Object[] liveHolder,
            final Object renderSystem,
            final Class<?> leaseClass,
            final java.lang.reflect.Field leaseField,
            final java.util.function.BiPredicate<Object, Object> consult,
            final java.util.function.BiConsumer<Object, Object> record,
            final Runnable enter,
            final Runnable exit)
            throws Exception {
        final Object renderer = liveHolder[0];
        final NoIteratorList<Object> masks = (NoIteratorList<Object>) liveHolder[2];
        final Object maskEntity = new Object();
        masks.add(maskEntity);

        final Object lease = leaseClass.getDeclaredConstructor().newInstance();
        enter.run();
        assertFalse(consult.test(renderSystem, renderer));
        leaseField.set(renderSystem, lease);
        record.accept(renderSystem, renderer);
        leaseField.set(renderSystem, null);
        assertTrue(consult.test(renderSystem, renderer));
        leaseField.set(renderSystem, null);
        exit.run();

        // Clear masks list while renderer and clipping remain strongly held:
        // onFrameBoundary() must already have nulled out resolved.masks[0..maskCount-1].
        masks.clear();
        return new WeakReference<>(maskEntity);
    }

    private static void assertCollected(final WeakReference<?> reference, final String label) {
        for (int attempt = 0; attempt < 40 && reference.get() != null; attempt++) {
            System.gc();
            try {
                Thread.sleep(10L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertNull(reference.get(), label + " should be garbage-collected");
    }

    private static final ThreadLocal<ClassLoader> bridgeLoader = new ThreadLocal<>();

    public static class StubEntity {
        public StubComponents components;

        protected StubEntity() {
            this.components = null;
        }

        public StubEntity(final StubComponents components) {
            this.components = components;
        }

        public StubComponents getComponents() {
            return components;
        }
    }

    public static class StubComponents {
        private final List<Object> list;

        public StubComponents(final List<Object> list) {
            this.list = list;
        }

        public List<Object> a() {
            return list;
        }
    }

    public static class StubClipping {
        public List<Object> validMasks = List.of();

        public List<?> getClippingVaildMasks() {
            return validMasks;
        }

        public boolean isRemove() {
            return false;
        }

        public boolean getInvert() {
            return false;
        }
    }

    public static class StubMaterial {
        public void setTexture(final String n, final Object t) {}

        public void setVector2(final String n, final Object v, final Integer u) {}

        public void setFloat(final String n, final float v, final Integer u) {}
    }

    public static class StubRenderer {
        public StubEntity entity;
        public StubMaterial material;

        protected StubRenderer() {
            this.entity = null;
            this.material = null;
        }

        public StubRenderer(final StubEntity entity, final StubMaterial material) {
            this.entity = entity;
            this.material = material;
        }

        public StubEntity getEntity() {
            return entity;
        }

        public StubMaterial getCurMaterial() {
            return material;
        }
    }

    public static class StubPool {
        public static final StubPool INSTANCE = new StubPool();
        public static final java.util.concurrent.atomic.AtomicInteger releasedCount =
                new java.util.concurrent.atomic.AtomicInteger();

        public void a(final Object lease) {
            releasedCount.incrementAndGet();
        }
    }

    private static final class NoIteratorList<T> extends java.util.ArrayList<T> {
        @Override
        public java.util.Iterator<T> iterator() {
            throw new AssertionError("iterator allocation forbidden on hot path");
        }

        @Override
        public java.util.ListIterator<T> listIterator() {
            throw new AssertionError("listIterator allocation forbidden on hot path");
        }

        @Override
        public java.util.ListIterator<T> listIterator(final int index) {
            throw new AssertionError("listIterator allocation forbidden on hot path");
        }

        @Override
        public boolean equals(final Object o) {
            throw new AssertionError("List.equals forbidden on hot path");
        }
    }

    private static byte[] buildHostStubJar() {
        return new byte[0];
    }

    private static ClipMaskDeduplicationBridge instantiateBridgeWithStubs(final byte[] ignored) throws Exception {
        final class HostStubLoader extends ClassLoader {
            HostStubLoader() {
                super(ClipMaskDeduplicationTest.class.getClassLoader());
            }

            Class<?> define(final String name, final byte[] bytes) {
                return defineClass(name.replace('/', '.'), bytes, 0, bytes.length);
            }
        }
        final HostStubLoader loader = new HostStubLoader();
        bridgeLoader.set(loader);
        loader.define(
                "com/live2d/graphics3d/texture/GTexture",
                emptyHostType("com/live2d/graphics3d/texture/GTexture", null));
        loader.define("com/live2d/graphics3d/texture/GRenderTexture", renderTextureStub());
        loader.define("com/live2d/graphics3d/type/GVector2", gVector2Stub());
        loader.define("com/live2d/graphics3d/rendering/a", leaseStub());
        loader.define("com/live2d/graphics3d/rendering/b", poolStub());
        loader.define("com/live2d/graphics3d/rendering/e", renderSystemStub());
        loader.define("com/live2d/graphics3d/component/GClipping", clippingAdapter());
        loader.define("com/live2d/graphics3d/component/AGRenderer", rendererAdapter());
        loader.define("com/live2d/graphics3d/entity/GEntity", entityAdapter());
        loader.define("com/live2d/graphics3d/material/GMaterial", materialAdapter());
        return new ClipMaskDeduplicationBridge(loader, "5.3.05");
    }

    private static byte[] emptyHostType(final String name, final String superName) {
        final String resolvedSuper = superName == null ? "java/lang/Object" : superName;
        final var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, name, null, resolvedSuper, null);
        final var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, resolvedSuper, "<init>", "()V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] renderTextureStub() {
        final String owner = "com/live2d/graphics3d/texture/GRenderTexture";
        final var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                owner,
                null,
                "com/live2d/graphics3d/texture/GTexture",
                null);
        final var init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        init.visitMethodInsn(
                org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "com/live2d/graphics3d/texture/GTexture",
                "<init>",
                "()V",
                false);
        init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        for (final String m : new String[] {"getWidth", "getHeight"}) {
            final var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, m, "()I", null, null);
            mv.visitCode();
            mv.visitIntInsn(org.objectweb.asm.Opcodes.SIPUSH, 256);
            mv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] gVector2Stub() {
        final String owner = "com/live2d/graphics3d/type/GVector2";
        final var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                owner,
                null,
                "java/lang/Object",
                null);
        final var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(1, 3);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] leaseStub() {
        final String owner = "com/live2d/graphics3d/rendering/a";
        final var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                owner,
                null,
                "java/lang/Object",
                null);
        final var init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        final var b = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "b",
                "()Lcom/live2d/graphics3d/texture/GRenderTexture;",
                null,
                null);
        b.visitCode();
        b.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "com/live2d/graphics3d/texture/GRenderTexture");
        b.visitInsn(org.objectweb.asm.Opcodes.DUP);
        b.visitMethodInsn(
                org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "com/live2d/graphics3d/texture/GRenderTexture",
                "<init>",
                "()V",
                false);
        b.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        b.visitMaxs(2, 1);
        b.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] poolStub() {
        final String owner = "com/live2d/graphics3d/rendering/b";
        final String testOwner = ClipMaskDeduplicationTest.class.getName().replace('.', '/');
        final var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                owner,
                null,
                "java/lang/Object",
                null);
        cw.visitField(
                        org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                        "a",
                        "L" + owner + ";",
                        null,
                        null)
                .visitEnd();
        final var init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        final var clinit = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, owner);
        clinit.visitInsn(org.objectweb.asm.Opcodes.DUP);
        clinit.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, owner, "<init>", "()V", false);
        clinit.visitFieldInsn(org.objectweb.asm.Opcodes.PUTSTATIC, owner, "a", "L" + owner + ";");
        clinit.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        clinit.visitMaxs(2, 0);
        clinit.visitEnd();
        final var rel = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC, "a", "(Lcom/live2d/graphics3d/rendering/a;)V", null, null);
        rel.visitCode();
        rel.visitFieldInsn(
                org.objectweb.asm.Opcodes.GETSTATIC,
                testOwner + "$StubPool",
                "releasedCount",
                "Ljava/util/concurrent/atomic/AtomicInteger;");
        rel.visitMethodInsn(
                org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "java/util/concurrent/atomic/AtomicInteger",
                "incrementAndGet",
                "()I",
                false);
        rel.visitInsn(org.objectweb.asm.Opcodes.POP);
        rel.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        rel.visitMaxs(1, 2);
        rel.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] renderSystemStub() {
        final String owner = "com/live2d/graphics3d/rendering/e";
        final var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                owner,
                null,
                "java/lang/Object",
                null);
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "f", "Lcom/live2d/graphics3d/rendering/a;", null, null)
                .visitEnd();
        final var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] clippingAdapter() {
        return emptyHostType(
                "com/live2d/graphics3d/component/GClipping",
                StubClipping.class.getName().replace('.', '/'));
    }

    private static byte[] rendererAdapter() {
        final String owner = "com/live2d/graphics3d/component/AGRenderer";
        final String superName = StubRenderer.class.getName().replace('.', '/');
        final var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, owner, null, superName, null);
        final var init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        final var getEnt = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "getEntity",
                "()Lcom/live2d/graphics3d/entity/GEntity;",
                null,
                null);
        getEnt.visitCode();
        getEnt.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        getEnt.visitMethodInsn(
                org.objectweb.asm.Opcodes.INVOKESPECIAL,
                superName,
                "getEntity",
                "()L" + StubEntity.class.getName().replace('.', '/') + ";",
                false);
        getEnt.visitTypeInsn(org.objectweb.asm.Opcodes.CHECKCAST, "com/live2d/graphics3d/entity/GEntity");
        getEnt.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        getEnt.visitMaxs(1, 1);
        getEnt.visitEnd();

        final var getMat = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "getCurMaterial",
                "()Lcom/live2d/graphics3d/material/GMaterial;",
                null,
                null);
        getMat.visitCode();
        getMat.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        getMat.visitMethodInsn(
                org.objectweb.asm.Opcodes.INVOKESPECIAL,
                superName,
                "getCurMaterial",
                "()L" + StubMaterial.class.getName().replace('.', '/') + ";",
                false);
        getMat.visitTypeInsn(org.objectweb.asm.Opcodes.CHECKCAST, "com/live2d/graphics3d/material/GMaterial");
        getMat.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        getMat.visitMaxs(1, 1);
        getMat.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] entityAdapter() {
        return emptyHostType(
                "com/live2d/graphics3d/entity/GEntity",
                StubEntity.class.getName().replace('.', '/'));
    }

    private static byte[] materialAdapter() {
        final String owner = "com/live2d/graphics3d/material/GMaterial";
        final String superName = StubMaterial.class.getName().replace('.', '/');
        final var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, owner, null, superName, null);
        final var init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        final var setTex = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "setTexture",
                "(Ljava/lang/String;Lcom/live2d/graphics3d/texture/GTexture;)V",
                null,
                null);
        setTex.visitCode();
        setTex.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        setTex.visitMaxs(0, 3);
        setTex.visitEnd();
        final var setVec = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "setVector2",
                "(Ljava/lang/String;Lcom/live2d/graphics3d/type/GVector2;Ljava/lang/Integer;)V",
                null,
                null);
        setVec.visitCode();
        setVec.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        setVec.visitMaxs(0, 4);
        setVec.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
