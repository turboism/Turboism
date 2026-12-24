package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.*;

import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.RandomAccess;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Verifies P0-1 binary writer parity, zero-copy byte-list handoff, and P0-2 lookup acceleration.
 */
final class MocFastSerializationParityTest {

    private static final String BINARY_HELPER_INTERNAL = Type.getInternalName(MocBinaryWriterSupport.class);
    private static final String INDEX_HELPER_INTERNAL = Type.getInternalName(MocExportIndexAccelerator.class);
    private static final String COLLECTIONS_KT_INTERNAL = "kotlin/collections/CollectionsKt";
    private static final String SYNTHETIC_CLONER_NAME = "com/live2d/cubism/doc/model/exporter/x$a";

    @Test
    void binaryWriterMatchesByteBufferInBothEndiannesses() {
        for (final boolean littleEndian : new boolean[] {true, false}) {
            final ByteArrayOutputStream fast = MocBinaryWriterSupport.newOutputStream();
            final ByteBuffer expected =
                    ByteBuffer.allocate(256).order(littleEndian ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);

            MocBinaryWriterSupport.writeByte(fast, (byte) 0x7A);
            expected.put((byte) 0x7A);

            MocBinaryWriterSupport.writeShort(fast, littleEndian, (short) -12345);
            expected.putShort((short) -12345);

            MocBinaryWriterSupport.writeInt(fast, littleEndian, 0x12345678);
            expected.putInt(0x12345678);

            final float[] floats = {
                0.0f, -0.0f, 1.5f, -42.25f, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN
            };
            for (final float value : floats) {
                MocBinaryWriterSupport.writeFloat(fast, littleEndian, value);
                expected.putFloat(value);
            }

            MocBinaryWriterSupport.writeLong(fast, littleEndian, 0x0102030405060708L);
            expected.putLong(0x0102030405060708L);

            final byte[] raw = {1, 2, 3, -4, 5};
            MocBinaryWriterSupport.writeBytes(fast, raw);
            expected.put(raw);

            MocBinaryWriterSupport.writeFill(fast, (byte) 0x5A, 7);
            for (int i = 0; i < 7; i++) {
                expected.put((byte) 0x5A);
            }
            MocBinaryWriterSupport.writeFill(fast, (byte) 0x11, 0);
            MocBinaryWriterSupport.writeFill(fast, (byte) 0x11, -3);

            MocBinaryWriterSupport.writeString(fast, littleEndian, "MOC3", false);
            expected.put("MOC3".getBytes(StandardCharsets.UTF_8));

            MocBinaryWriterSupport.writeString(fast, littleEndian, "caf\u00e9", true);
            expected.put("caf\u00e9".getBytes(StandardCharsets.UTF_8));
            expected.putInt(0);

            final byte[] expectedBytes = Arrays.copyOf(expected.array(), expected.position());
            assertArrayEquals(expectedBytes, fast.toByteArray(), "Mismatch for littleEndian=" + littleEndian);

            final List<Byte> carrier = MocBinaryWriterSupport.toByteList(fast);
            assertTrue(carrier instanceof RandomAccess);
            assertEquals(expectedBytes.length, carrier.size());
            assertFalse(carrier.isEmpty());
            assertEquals(Byte.valueOf(expectedBytes[0]), carrier.get(0));
            assertEquals(Byte.valueOf(expectedBytes[expectedBytes.length - 1]), carrier.get(expectedBytes.length - 1));
            assertTrue(carrier.contains(Byte.valueOf((byte) 0x7A)));
            assertEquals(0, carrier.indexOf(Byte.valueOf((byte) 0x7A)));
            assertEquals(-1, carrier.indexOf("not-a-byte"));

            final byte[] zeroCopyA = MocBinaryWriterSupport.toByteArray(carrier);
            final byte[] zeroCopyB = MocBinaryWriterSupport.toByteArray(carrier);
            assertSame(zeroCopyA, zeroCopyB, "Carrier extraction must be O(1) zero-copy");
            assertArrayEquals(expectedBytes, zeroCopyA);
        }

        final List<Byte> regularList = List.of((byte) 9, (byte) -2, (byte) 127);
        assertArrayEquals(new byte[] {9, -2, 127}, MocBinaryWriterSupport.toByteArray(regularList));
    }

    @Test
    void writeListFastHandlesHomogeneousMixedAndNonRandomAccessLists() {
        final ByteArrayOutputStream fast = MocBinaryWriterSupport.newOutputStream();
        final ByteBuffer expected = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);

        final List<Float> floats = List.of(1.0f, -2.5f, 3.75f);
        assertEquals(3, MocBinaryWriterSupport.writeListFast(fast, true, floats));
        floats.forEach(expected::putFloat);

        final List<Integer> ints = List.of(10, -20, 300000);
        assertEquals(3, MocBinaryWriterSupport.writeListFast(fast, true, ints));
        ints.forEach(expected::putInt);

        final List<Short> shorts = List.of((short) 1, (short) -2, (short) 32000);
        assertEquals(3, MocBinaryWriterSupport.writeListFast(fast, true, shorts));
        shorts.forEach(expected::putShort);

        final List<Byte> bytes = List.of((byte) 4, (byte) -5);
        assertEquals(2, MocBinaryWriterSupport.writeListFast(fast, true, bytes));
        bytes.forEach(expected::put);

        final List<Long> longs = List.of(1234567890123L, -9876543210L);
        assertEquals(2, MocBinaryWriterSupport.writeListFast(fast, true, longs));
        longs.forEach(expected::putLong);

        final List<Boolean> bools = List.of(Boolean.TRUE, Boolean.FALSE, Boolean.TRUE);
        assertEquals(3, MocBinaryWriterSupport.writeListFast(fast, true, bools));
        expected.putInt(1).putInt(0).putInt(1);

        final List<String> strings = List.of("ab", "cd");
        assertEquals(2, MocBinaryWriterSupport.writeListFast(fast, true, strings));
        expected.put("abcd".getBytes(StandardCharsets.UTF_8));

        final List<Object> mixed = List.of(1.25f, 2.5f, new Object());
        assertEquals(2, MocBinaryWriterSupport.writeListFast(fast, true, mixed));
        expected.putFloat(1.25f).putFloat(2.5f);

        final List<Integer> linked = new LinkedList<>(List.of(1, 2, 3));
        assertEquals(-1, MocBinaryWriterSupport.writeListFast(fast, true, linked));

        assertEquals(0, MocBinaryWriterSupport.writeListFast(fast, true, List.of()));
        assertArrayEquals(Arrays.copyOf(expected.array(), expected.position()), fast.toByteArray());
    }

    @Test
    void artMeshCacheInvalidatesOnMutationAndGuidLookupScalesO1() {
        MocExportIndexAccelerator.enterExportCacheScope();
        try {
            final FakeModelSource model = new FakeModelSource();
            for (int i = 0; i < 40; i++) {
                model.drawableSourceSet.sources.add(new FakeArtMesh("mesh-" + i));
            }

            final List<?> firstCall = MocExportIndexAccelerator.getAllArtMeshes(model);
            final List<?> secondCall = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertSame(firstCall, secondCall, "Unmodified drawableSourceSet should reuse cached ArtMesh list");
            assertEquals(1, model.filterCalls);

            // Simulate pre-pass deletion of an invisible ArtMesh.
            model.drawableSourceSet.sources.remove(10);
            final List<?> afterDelete = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(39, afterDelete.size());
            assertEquals(2, model.filterCalls);

            // Simulate endpoint replacement with identical size.
            model.drawableSourceSet.sources.set(0, new FakeArtMesh("mesh-replaced"));
            final List<?> afterReplace = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(3, model.filterCalls);
            assertEquals(0, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterReplace, "mesh-replaced"));
            assertEquals(-1, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterReplace, "mesh-missing"));

            // Simulate interior element replacement at constant size with identical endpoints.
            model.drawableSourceSet.sources.set(17, new FakeArtMesh("mesh-interior-replaced"));
            final List<?> afterInteriorReplace = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(4, model.filterCalls);
            assertEquals(
                    17, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterInteriorReplace, "mesh-interior-replaced"));
            assertEquals(-1, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterInteriorReplace, "mesh-18"));

            // Simulate interior element swap at constant size with identical endpoints.
            Collections.swap(model.drawableSourceSet.sources, 12, 24);
            final List<?> afterInteriorSwap = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(5, model.filterCalls);
            assertEquals(24, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterInteriorSwap, "mesh-13"));
            assertEquals(12, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterInteriorSwap, "mesh-25"));

            // Duplicate GUIDs must preserve first-seen index semantics.
            final List<FakeDeformer> deformers = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                deformers.add(new FakeDeformer("def-" + (i % 10)));
            }
            deformers.add(new FakeDeformer(null));
            assertEquals(0, MocExportIndexAccelerator.indexOfDeformerByGuid(deformers, "def-0"));
            assertEquals(9, MocExportIndexAccelerator.indexOfDeformerByGuid(deformers, "def-9"));
            assertEquals(20, MocExportIndexAccelerator.indexOfDeformerByGuid(deformers, null));
            assertEquals(-1, MocExportIndexAccelerator.indexOfDeformerByGuid(deformers, "def-missing"));

            // Scaling check: 5,000 lookups over 5,000 meshes should finish well under 1 second.
            final List<FakeArtMesh> large = new ArrayList<>(5_000);
            for (int i = 0; i < 5_000; i++) {
                large.add(new FakeArtMesh("g-" + i));
            }
            final long startNs = System.nanoTime();
            for (int i = 0; i < 5_000; i++) {
                assertEquals(i, MocExportIndexAccelerator.indexOfArtMeshByGuid(large, "g-" + i));
            }
            final long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
            assertTrue(elapsedMs < 1_000L, "Expected O(1) GUID lookup, took " + elapsedMs + "ms");
        } finally {
            MocExportIndexAccelerator.exitExportCacheScope();
        }
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());
    }

    @Test
    @SuppressWarnings("unchecked")
    void artMeshCacheWithPatchedCArrayListScalesO1AndInvalidatesOnMutations() throws Exception {
        final byte[] rawCArrayList = generateSyntheticCArrayList();
        final RuntimeExportAccelerationTransformer transformer = new RuntimeExportAccelerationTransformer();
        final byte[] patched =
                transformer.transform(null, CArrayListMutationEpochPatcher.TARGET, null, null, rawCArrayList);
        assertNotNull(patched, "RuntimeExportAccelerationTransformer must patch com/live2d/type/CArrayList");
        assertNull(
                transformer.transform(null, CArrayListMutationEpochPatcher.TARGET, null, null, patched),
                "CArrayList mutation epoch patch must be idempotent");

        final ByteClassLoader loader = new ByteClassLoader(getClass().getClassLoader());
        final Class<?> patchedClass = loader.define("com.live2d.type.CArrayList", patched);
        final List<Object> trackedList =
                (List<Object>) patchedClass.getDeclaredConstructor().newInstance();
        assertTrue(
                trackedList instanceof MutationEpochTracked, "Patched CArrayList must implement MutationEpochTracked");
        final MutationEpochTracked tracked = (MutationEpochTracked) trackedList;
        assertTrue(tracked.turboism$isMutationEpochTracked());

        MocExportIndexAccelerator.enterExportCacheScope();
        try {
            final FakeModelSource model = new FakeModelSource(trackedList);
            for (int i = 0; i < 5_000; i++) {
                trackedList.add(new FakeArtMesh("mesh-" + i));
            }

            final List<?> initial = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(5_000, initial.size());
            assertEquals(1, model.filterCalls);

            // Scaling check: 5,000 repeated getAllArtMeshes cache hits over 5,000 meshes must stay O(1).
            final long startNs = System.nanoTime();
            for (int i = 0; i < 5_000; i++) {
                assertSame(initial, MocExportIndexAccelerator.getAllArtMeshes(model));
            }
            final long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
            assertEquals(1, model.filterCalls, "5,000 unmodified calls must hit cache without recomputing");
            assertTrue(elapsedMs < 1_000L, "Expected O(1) getAllArtMeshes cache hits, took " + elapsedMs + "ms");

            // Interior set at constant size and identical endpoints must immediately invalidate.
            trackedList.set(17, new FakeArtMesh("mesh-interior-replaced"));
            final List<?> afterSet = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(2, model.filterCalls);
            assertEquals(17, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterSet, "mesh-interior-replaced"));
            assertEquals(-1, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterSet, "mesh-17"));

            // Interior Collections.swap at constant size and identical endpoints must immediately invalidate.
            Collections.swap(trackedList, 12, 24);
            final List<?> afterSwap = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(3, model.filterCalls);
            assertEquals(24, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterSwap, "mesh-12"));
            assertEquals(12, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterSwap, "mesh-24"));

            // Remove and add must immediately invalidate.
            trackedList.remove(10);
            final List<?> afterRemove = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(4_999, afterRemove.size());
            assertEquals(4, model.filterCalls);

            trackedList.add(new FakeArtMesh("mesh-added"));
            final List<?> afterAdd = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(5_000, afterAdd.size());
            assertEquals(5, model.filterCalls);
            assertEquals(4_999, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterAdd, "mesh-added"));

            // Escaping subList must fail closed to full-fingerprint validation so subList.set still invalidates.
            final List<Object> sub = trackedList.subList(100, 110);
            assertFalse(tracked.turboism$isMutationEpochTracked(), "subList() must disable epoch fast path");
            final List<?> beforeSubSet = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(6, model.filterCalls);
            assertSame(beforeSubSet, MocExportIndexAccelerator.getAllArtMeshes(model));
            assertEquals(6, model.filterCalls);

            sub.set(0, new FakeArtMesh("mesh-sublist-replaced"));
            final List<?> afterSubSet = MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(7, model.filterCalls);
            assertEquals(100, MocExportIndexAccelerator.indexOfArtMeshByGuid(afterSubSet, "mesh-sublist-replaced"));
        } finally {
            MocExportIndexAccelerator.exitExportCacheScope();
        }
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());
    }

    @Test
    void unscopedLookupsFailClosedWithoutRetainingThreadLocalState() {
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());

        final FakeModelSource model = new FakeModelSource();
        final List<FakeArtMesh> meshes = new ArrayList<>();
        final List<FakeDeformer> deformers = new ArrayList<>();
        final List<String> items = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            final FakeArtMesh mesh = new FakeArtMesh("mesh-" + i);
            model.drawableSourceSet.sources.add(mesh);
            meshes.add(mesh);
            deformers.add(new FakeDeformer("def-" + i));
            items.add("item-" + i);
        }

        final List<?> first = MocExportIndexAccelerator.getAllArtMeshes(model);
        final List<?> second = MocExportIndexAccelerator.getAllArtMeshes(model);
        assertEquals(24, first.size());
        assertEquals(24, second.size());
        assertEquals(2, model.filterCalls, "Unscoped getAllArtMeshes must bypass caching");
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());

        assertEquals(11, MocExportIndexAccelerator.indexOf(items, "item-11"));
        assertEquals(-1, MocExportIndexAccelerator.indexOf(items, "missing"));
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());

        assertEquals(13, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-13"));
        assertEquals(-1, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-missing"));
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());

        assertEquals(17, MocExportIndexAccelerator.indexOfDeformerByGuid(deformers, "def-17"));
        assertEquals(-1, MocExportIndexAccelerator.indexOfDeformerByGuid(deformers, "def-missing"));
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());

        assertSame(items.get(7), MocExportIndexAccelerator.intern(items, new String("item-7")));
        final String added = new String("item-new");
        assertSame(added, MocExportIndexAccelerator.intern(items, added));
        assertEquals(25, items.size());
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());
    }

    @Test
    void closedModelSourceIsGarbageCollectedAfterUnscopedLookupAndAfterScopeExit() {
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());

        // 1. After unscoped lookup, FakeModelSource must not be retained by any ThreadLocal cache.
        FakeModelSource unscopedModel = createBackReferencedModel();
        final WeakReference<FakeModelSource> unscopedRef = new WeakReference<>(unscopedModel);
        assertEquals(
                24, MocExportIndexAccelerator.getAllArtMeshes(unscopedModel).size());
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());
        unscopedModel = null;
        assertCollected(unscopedRef, "Closed FakeModelSource must be collected after unscoped lookup");

        // 2. After scoped lookup and scope exit, FakeModelSource must be collected cleanly.
        FakeModelSource scopedModel = createBackReferencedModel();
        final WeakReference<FakeModelSource> scopedRef = new WeakReference<>(scopedModel);
        MocExportIndexAccelerator.enterExportCacheScope();
        try {
            assertEquals(
                    24, MocExportIndexAccelerator.getAllArtMeshes(scopedModel).size());
            assertTrue(MocExportIndexAccelerator.hasActiveExportCacheScope());
        } finally {
            MocExportIndexAccelerator.exitExportCacheScope();
        }
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());
        scopedModel = null;
        assertCollected(scopedRef, "Closed FakeModelSource must be collected after export cache scope exit");
    }

    private static FakeModelSource createBackReferencedModel() {
        final FakeModelSource model = new FakeModelSource();
        for (int i = 0; i < 24; i++) {
            model.drawableSourceSet.sources.add(new FakeArtMesh("mesh-" + i, model));
        }
        return model;
    }

    private static void assertCollected(final WeakReference<?> ref, final String message) {
        for (int attempt = 0; attempt < 25 && ref.get() != null; attempt++) {
            System.gc();
            try {
                Thread.sleep(20L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertNull(ref.get(), message);
    }

    @Test
    void exporterBAPatchesComposeCleanlyInBothOrdersWithPngExportPatcher() {
        final byte[] raw = buildSyntheticExporterBA();

        final byte[] pngThenMoc = MocBuilderPatcher.patch(PngExportPatcher.TARGET, PngExportPatcher.patch(raw));
        assertNotNull(pngThenMoc);
        assertNull(PngExportPatcher.patch(pngThenMoc), "PngExportPatcher must be idempotent after MocBuilderPatcher");
        assertNull(
                MocBuilderPatcher.patch(PngExportPatcher.TARGET, pngThenMoc),
                "MocBuilderPatcher must be idempotent after PngExportPatcher");
        assertTrue(callsMethod(pngThenMoc, BINARY_HELPER_INTERNAL, "toByteArray"));
        assertFalse(callsMethod(pngThenMoc, COLLECTIONS_KT_INTERNAL, "toByteArray"));

        final byte[] mocThenPng = PngExportPatcher.patch(MocBuilderPatcher.patch(PngExportPatcher.TARGET, raw));
        assertNotNull(mocThenPng);
        assertNull(PngExportPatcher.patch(mocThenPng), "PngExportPatcher must be idempotent");
        assertNull(
                MocBuilderPatcher.patch(PngExportPatcher.TARGET, mocThenPng), "MocBuilderPatcher must be idempotent");
        assertTrue(callsMethod(mocThenPng, BINARY_HELPER_INTERNAL, "toByteArray"));
        assertFalse(callsMethod(mocThenPng, COLLECTIONS_KT_INTERNAL, "toByteArray"));
    }

    @Test
    void clonerPatchRewritesAllThreeInlineIteratorLoopsAndGetAllArtMeshesIdempotently() {
        final byte[] raw = buildSyntheticCloner();
        final byte[] patched = MocBuilderPatcher.patch(SYNTHETIC_CLONER_NAME, raw);
        assertNotNull(patched);
        assertNull(MocBuilderPatcher.patch(SYNTHETIC_CLONER_NAME, patched), "Cloner patch must be idempotent");

        assertTrue(callsMethod(patched, INDEX_HELPER_INTERNAL, "getAllArtMeshes"));
        assertTrue(callsMethod(patched, INDEX_HELPER_INTERNAL, "indexOfArtMeshByGuid"));
        assertTrue(callsMethod(patched, INDEX_HELPER_INTERNAL, "indexOfDeformerByGuid"));
        assertTrue(callsMethod(patched, INDEX_HELPER_INTERNAL, "indexOf"));
        assertTrue(callsMethod(patched, INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertTrue(callsMethod(patched, INDEX_HELPER_INTERNAL, "exitExportCacheScope"));
        assertFalse(callsMethod(patched, INDEX_HELPER_INTERNAL, "enterMocBufferScope"));
        assertFalse(callsMethod(patched, "java/util/List", "iterator"));
    }

    @Test
    void guidLookupVerifiesHitsAcrossInPlaceSetSwapAndRemoveAddMutations() {
        MocExportIndexAccelerator.enterExportCacheScope();
        try {
            final List<FakeArtMesh> meshes = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                meshes.add(new FakeArtMesh("mesh-" + i));
            }
            assertEquals(5, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-5"));

            // In-place middle replacement at constant size.
            meshes.set(5, new FakeArtMesh("mesh-replaced-5"));
            assertEquals(-1, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-5"));
            assertEquals(5, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-replaced-5"));

            // Element swap at constant size.
            Collections.swap(meshes, 3, 14);
            assertEquals(14, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-3"));
            assertEquals(3, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-14"));

            // Constant-size remove + add.
            meshes.remove(9);
            meshes.add(new FakeArtMesh("mesh-tail"));
            assertEquals(-1, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-9"));
            assertEquals(9, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-10"));
            assertEquals(23, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-tail"));

            // Interior probe replacement at constant size must be detected immediately on a previously unseen GUID.
            final int mid = meshes.size() >>> 1;
            meshes.set(mid, new FakeArtMesh("mesh-interior-brand-new"));
            assertEquals(mid, MocExportIndexAccelerator.indexOfArtMeshByGuid(meshes, "mesh-interior-brand-new"));

            // Duplicate GUID where earlier occurrence is overwritten.
            final List<FakeArtMesh> dupMeshes = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                dupMeshes.add(new FakeArtMesh(i == 2 || i == 16 ? "dup-guid" : "u-" + i));
            }
            assertEquals(2, MocExportIndexAccelerator.indexOfArtMeshByGuid(dupMeshes, "dup-guid"));
            dupMeshes.set(2, new FakeArtMesh("other-guid"));
            assertEquals(16, MocExportIndexAccelerator.indexOfArtMeshByGuid(dupMeshes, "dup-guid"));
        } finally {
            MocExportIndexAccelerator.exitExportCacheScope();
        }
    }

    @Test
    void clonerPatchScopesRewrittenMethodsOnNormalAndExceptionalExitAndSkipsConstructors() throws Exception {
        final String clonerName = "com/live2d/cubism/doc/model/exporter/y$a";
        final byte[] raw = buildRunnableSyntheticCloner(clonerName);
        final byte[] patched = MocBuilderPatcher.patch(clonerName, raw);
        assertNotNull(patched);
        assertNull(MocBuilderPatcher.patch(clonerName, patched), "Scoped cloner patch must be idempotent");

        assertFalse(methodCalls(patched, "<init>", INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertFalse(methodCalls(patched, "untouchedHelper", INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertTrue(methodCalls(patched, "findIndex", INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertTrue(methodCalls(patched, "findIndex", INDEX_HELPER_INTERNAL, "exitExportCacheScope"));
        assertTrue(methodCalls(patched, "runVoid", INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertTrue(methodCalls(patched, "runVoid", INDEX_HELPER_INTERNAL, "exitExportCacheScope"));

        final Class<?> clonerClass = new ByteClassLoader(MocFastSerializationParityTest.class.getClassLoader())
                .define(clonerName.replace('/', '.'), patched);
        final Object cloner = clonerClass.getDeclaredConstructor().newInstance();
        final Method findIndex = clonerClass.getMethod("findIndex", List.class, Object.class, boolean.class);
        final Method runVoid = clonerClass.getMethod("runVoid", List.class, Object.class);

        final List<String> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add("k-" + i);
        }
        final FakeModelSource model = new FakeModelSource();
        model.drawableSourceSet.sources.add(new FakeArtMesh("m-0"));

        // Nested inside an active outer scope: cloner exit must not clear outer caches prematurely.
        MocExportIndexAccelerator.enterMocBufferScope();
        try {
            MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(1, model.filterCalls);
            assertEquals(7, findIndex.invoke(cloner, items, "k-7", false));
            MocExportIndexAccelerator.getAllArtMeshes(model);
            assertEquals(1, model.filterCalls, "Nested cloner exit must preserve outer export cache");
        } finally {
            MocExportIndexAccelerator.exitMocBufferScope();
        }
        assertFalse(MocExportIndexAccelerator.hasActiveExportCacheScope());

        // Outside top serializer: normal IRETURN exit clears caches and keeps buffer pre-sizing off.
        assertEquals(9, findIndex.invoke(cloner, items, "k-9", false));
        assertEquals(0, MocExportIndexAccelerator.currentBufferInitialCapacity());
        assertFalse(
                MocExportIndexAccelerator.hasActiveExportCacheScope(),
                "Cloner IRETURN exit must clear thread-local export caches");

        // Normal void RETURN exit also clears caches.
        runVoid.invoke(cloner, items, "k-4");
        assertFalse(
                MocExportIndexAccelerator.hasActiveExportCacheScope(),
                "Cloner RETURN exit must clear thread-local export caches");

        // Exceptional exit runs exitExportCacheScope() in the catch handler before rethrowing.
        final InvocationTargetException thrown =
                assertThrows(InvocationTargetException.class, () -> findIndex.invoke(cloner, items, "k-3", true));
        assertTrue(thrown.getCause() instanceof IllegalStateException);
        assertEquals(0, MocExportIndexAccelerator.currentBufferInitialCapacity());
        assertFalse(
                MocExportIndexAccelerator.hasActiveExportCacheScope(),
                "Cloner exception exit must clear thread-local export caches");
    }

    @Test
    void tableKindPatchScopesNonConstructorNonAssertMethodsAndSkipsInit() throws Exception {
        final String tableName = "com/live2d/cubism/doc/model/exporter/tb";
        final byte[] raw = buildRunnableSyntheticTableKind(tableName);
        final byte[] patched = MocBuilderPatcher.patch(tableName, raw);
        assertNotNull(patched);
        assertNull(MocBuilderPatcher.patch(tableName, patched), "TableKind patch must be idempotent");

        assertTrue(methodCalls(patched, "<init>", INDEX_HELPER_INTERNAL, "indexOf"));
        assertFalse(methodCalls(patched, "<init>", INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertFalse(methodCalls(patched, "<init>", INDEX_HELPER_INTERNAL, "exitExportCacheScope"));
        assertFalse(methodCalls(patched, "d", INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertFalse(methodCalls(patched, "d", INDEX_HELPER_INTERNAL, "exitExportCacheScope"));
        assertFalse(methodCalls(patched, "untouchedHelper", INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertTrue(methodCalls(patched, "findIndex", INDEX_HELPER_INTERNAL, "indexOf"));
        assertTrue(methodCalls(patched, "findIndex", INDEX_HELPER_INTERNAL, "enterExportCacheScope"));
        assertTrue(methodCalls(patched, "findIndex", INDEX_HELPER_INTERNAL, "exitExportCacheScope"));

        final Class<?> tableClass = new ByteClassLoader(MocFastSerializationParityTest.class.getClassLoader())
                .define(tableName.replace('/', '.'), patched);
        final List<String> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add("t-" + i);
        }
        final Object table = tableClass.getDeclaredConstructor(List.class).newInstance(items);
        assertFalse(
                MocExportIndexAccelerator.hasActiveExportCacheScope(),
                "Unscoped TableKind <init> must not retain ThreadLocal cache state");

        final Method findIndex = tableClass.getMethod("findIndex", List.class, Object.class, boolean.class);
        assertEquals(12, findIndex.invoke(table, items, "t-12", false));
        assertFalse(
                MocExportIndexAccelerator.hasActiveExportCacheScope(),
                "TableKind normal exit must clear export cache scope");

        final InvocationTargetException thrown =
                assertThrows(InvocationTargetException.class, () -> findIndex.invoke(table, items, "t-5", true));
        assertTrue(thrown.getCause() instanceof IllegalStateException);
        assertFalse(
                MocExportIndexAccelerator.hasActiveExportCacheScope(),
                "TableKind exception exit must clear export cache scope");
    }

    @Test
    void patchedSyntheticUtilByteStreamExecutesPrimitivesListsAndCustomFallback() throws Exception {
        final byte[] raw = buildSyntheticUtilByteStream();
        final byte[] patched = MocBuilderPatcher.patch(MocBuilderPatcher.UTIL_BYTE_STREAM_TARGET, raw);
        assertNotNull(patched);
        assertNull(
                MocBuilderPatcher.patch(MocBuilderPatcher.UTIL_BYTE_STREAM_TARGET, patched),
                "util.c.b patch must be idempotent");

        final Class<?> sinkClass = new ByteClassLoader(MocFastSerializationParityTest.class.getClassLoader())
                .define(MocBuilderPatcher.UTIL_BYTE_STREAM_TARGET.replace('/', '.'), patched);
        final Object sink = sinkClass.getDeclaredConstructor().newInstance();
        final Method writeInt = sinkClass.getMethod("a", int.class);
        final Method writeString = sinkClass.getMethod("a", String.class, boolean.class);
        final Method writeList = sinkClass.getMethod("a", List.class);
        final Method toList = sinkClass.getMethod("c");

        writeInt.invoke(sink, 0x01020304);
        writeString.invoke(sink, "OK", true);
        writeList.invoke(sink, List.of((short) 0x0506, new Object()));

        @SuppressWarnings("unchecked")
        final List<Byte> result = (List<Byte>) toList.invoke(sink);
        final byte[] extracted = MocBinaryWriterSupport.toByteArray(result);
        // 4 bytes int (LE) + 2 bytes "OK" + 4 bytes zero int + 2 bytes short (LE) + 1 marker byte (0x7F) from a(Object)
        assertArrayEquals(new byte[] {4, 3, 2, 1, 'O', 'K', 0, 0, 0, 0, 6, 5, 0x7F}, extracted);
    }

    private static boolean callsMethod(final byte[] bytecode, final String targetOwner, final String targetName) {
        return methodCalls(bytecode, null, targetOwner, targetName);
    }

    private static boolean methodCalls(
            final byte[] bytecode, final String methodName, final String targetOwner, final String targetName) {
        final boolean[] found = {false};
        new ClassReader(bytecode)
                .accept(
                        new ClassVisitor(ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (methodName != null && !methodName.equals(name)) {
                                    return null;
                                }
                                return new MethodVisitor(ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (targetOwner.equals(owner) && targetName.equals(mName)) {
                                            found[0] = true;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static byte[] buildRunnableSyntheticCloner(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL, internalName, null, "java/lang/Object", null);

        final MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor findIndex =
                cw.visitMethod(ACC_PUBLIC, "findIndex", "(Ljava/util/List;Ljava/lang/Object;Z)I", null, null);
        final Label normalReturn = new Label();
        findIndex.visitCode();
        findIndex.visitLdcInsn("__root_deformer_for_model_export__");
        findIndex.visitInsn(POP);
        findIndex.visitVarInsn(ALOAD, 1);
        findIndex.visitVarInsn(ALOAD, 2);
        findIndex.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "indexOf", "(Ljava/lang/Object;)I", true);
        findIndex.visitVarInsn(ISTORE, 4);
        findIndex.visitVarInsn(ILOAD, 3);
        findIndex.visitJumpInsn(IFEQ, normalReturn);
        findIndex.visitTypeInsn(NEW, "java/lang/IllegalStateException");
        findIndex.visitInsn(DUP);
        findIndex.visitLdcInsn("boom");
        findIndex.visitMethodInsn(
                INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        findIndex.visitInsn(ATHROW);
        findIndex.visitLabel(normalReturn);
        findIndex.visitVarInsn(ILOAD, 4);
        findIndex.visitInsn(IRETURN);
        findIndex.visitMaxs(0, 0);
        findIndex.visitEnd();

        final MethodVisitor runVoid =
                cw.visitMethod(ACC_PUBLIC, "runVoid", "(Ljava/util/List;Ljava/lang/Object;)V", null, null);
        runVoid.visitCode();
        runVoid.visitVarInsn(ALOAD, 1);
        runVoid.visitVarInsn(ALOAD, 2);
        runVoid.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "indexOf", "(Ljava/lang/Object;)I", true);
        runVoid.visitInsn(POP);
        runVoid.visitInsn(RETURN);
        runVoid.visitMaxs(0, 0);
        runVoid.visitEnd();

        final MethodVisitor untouched = cw.visitMethod(ACC_PUBLIC, "untouchedHelper", "()I", null, null);
        untouched.visitCode();
        untouched.visitIntInsn(BIPUSH, 42);
        untouched.visitInsn(IRETURN);
        untouched.visitMaxs(0, 0);
        untouched.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildRunnableSyntheticTableKind(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL, internalName, null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "items", "Ljava/util/ArrayList;", null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/util/List;)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitTypeInsn(NEW, "java/util/ArrayList");
        init.visitInsn(DUP);
        init.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
        init.visitFieldInsn(PUTFIELD, internalName, "items", "Ljava/util/ArrayList;");
        init.visitVarInsn(ALOAD, 1);
        init.visitLdcInsn("t-0");
        init.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "indexOf", "(Ljava/lang/Object;)I", true);
        init.visitInsn(POP);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor findIndex =
                cw.visitMethod(ACC_PUBLIC, "findIndex", "(Ljava/util/List;Ljava/lang/Object;Z)I", null, null);
        final Label normalReturn = new Label();
        findIndex.visitCode();
        findIndex.visitVarInsn(ALOAD, 1);
        findIndex.visitVarInsn(ALOAD, 2);
        findIndex.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "indexOf", "(Ljava/lang/Object;)I", true);
        findIndex.visitVarInsn(ISTORE, 4);
        findIndex.visitVarInsn(ILOAD, 3);
        findIndex.visitJumpInsn(IFEQ, normalReturn);
        findIndex.visitTypeInsn(NEW, "java/lang/IllegalStateException");
        findIndex.visitInsn(DUP);
        findIndex.visitLdcInsn("table-boom");
        findIndex.visitMethodInsn(
                INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        findIndex.visitInsn(ATHROW);
        findIndex.visitLabel(normalReturn);
        findIndex.visitVarInsn(ILOAD, 4);
        findIndex.visitInsn(IRETURN);
        findIndex.visitMaxs(0, 0);
        findIndex.visitEnd();

        // Marker method identifying TableKind.KEYFORM_BINDING without executing live2d classes.
        final MethodVisitor assertMethod = cw.visitMethod(ACC_PUBLIC, "d", "()V", null, null);
        final Label skip = new Label();
        assertMethod.visitCode();
        assertMethod.visitInsn(ICONST_0);
        assertMethod.visitJumpInsn(IFEQ, skip);
        assertMethod.visitInsn(ACONST_NULL);
        assertMethod.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/exporter/KeyformBindingSource");
        assertMethod.visitInsn(POP);
        assertMethod.visitTypeInsn(NEW, "java/lang/AssertionError");
        assertMethod.visitInsn(DUP);
        assertMethod.visitMethodInsn(INVOKESPECIAL, "java/lang/AssertionError", "<init>", "()V", false);
        assertMethod.visitInsn(ATHROW);
        assertMethod.visitLabel(skip);
        assertMethod.visitInsn(RETURN);
        assertMethod.visitMaxs(0, 0);
        assertMethod.visitEnd();

        final MethodVisitor untouched = cw.visitMethod(ACC_PUBLIC, "untouchedHelper", "()I", null, null);
        untouched.visitCode();
        untouched.visitIntInsn(BIPUSH, 7);
        untouched.visitInsn(IRETURN);
        untouched.visitMaxs(0, 0);
        untouched.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSyntheticExporterBA() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL, PngExportPatcher.TARGET, null, "java/lang/Object", null);
        final String desc =
                "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;IZZZZZZZZLjava/lang/Object;)Ljava/util/List;";
        final MethodVisitor mv = cw.visitMethod(ACC_PRIVATE | ACC_FINAL, "a", desc, null, null);
        mv.visitCode();
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKESTATIC, COLLECTIONS_KT_INTERNAL, "toByteArray", "(Ljava/util/Collection;)[B", false);
        mv.visitInsn(POP);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(
                INVOKEVIRTUAL,
                "com/live2d/graphics/CWritableImage",
                "writeImageAsPng",
                "(Ljava/io/OutputStream;)V",
                false);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSyntheticCloner() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL, SYNTHETIC_CLONER_NAME, null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(
                ACC_PUBLIC,
                "lookupAll",
                "(Lcom/live2d/cubism/doc/model/CModelSource;Ljava/util/List;Ljava/util/List;Ljava/lang/Object;Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource;)I",
                null,
                null);
        mv.visitCode();
        mv.visitLdcInsn("__root_deformer_for_model_export__");
        mv.visitInsn(POP);

        // 1. ArtMesh GUID lookup after getAllArtMeshes()
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(
                INVOKEVIRTUAL,
                "com/live2d/cubism/doc/model/CModelSource",
                "getAllArtMeshes",
                "()Ljava/util/List;",
                false);
        mv.visitVarInsn(ASTORE, 6);
        emitInlineIndexOf(
                mv,
                6,
                4,
                "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource",
                "()Lcom/live2d/type/CDrawableGuid;",
                null,
                10);
        mv.visitVarInsn(ISTORE, 7);

        // 2. Deformer GUID lookup with getTargetDeformerGuid()
        emitInlineIndexOf(
                mv,
                2,
                5,
                "com/live2d/cubism/doc/model/deformer/ACDeformerSource",
                "()Lcom/live2d/type/CDeformerGuid;",
                "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource",
                16);
        mv.visitVarInsn(ISTORE, 8);

        // 3. TextureAtlasGuid direct lookup
        emitInlineIndexOf(mv, 3, 4, "com/live2d/type/CTextureAtlasGuid", null, null, 22);
        mv.visitVarInsn(ILOAD, 7);
        mv.visitInsn(IADD);
        mv.visitVarInsn(ILOAD, 8);
        mv.visitInsn(IADD);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitInlineIndexOf(
            final MethodVisitor mv,
            final int listVar,
            final int targetVar,
            final String elemType,
            final String guidDesc,
            final String holderOwner,
            final int baseLocal) {
        final int idxVar = baseLocal;
        final int iterVar = baseLocal + 1;
        final int rawVar = baseLocal + 2;
        final int elemVar = baseLocal + 3;
        final int dummyVar = baseLocal + 4;
        final Label loop = new Label();
        final Label inc = new Label();
        final Label notFound = new Label();
        final Label done = new Label();

        mv.visitInsn(ICONST_0);
        mv.visitVarInsn(ISTORE, idxVar);
        mv.visitVarInsn(ALOAD, listVar);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "iterator", "()Ljava/util/Iterator;", true);
        mv.visitVarInsn(ASTORE, iterVar);
        mv.visitLabel(loop);
        mv.visitVarInsn(ALOAD, iterVar);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/Iterator", "hasNext", "()Z", true);
        mv.visitJumpInsn(IFEQ, notFound);
        mv.visitVarInsn(ALOAD, iterVar);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/Iterator", "next", "()Ljava/lang/Object;", true);
        mv.visitVarInsn(ASTORE, rawVar);
        mv.visitVarInsn(ALOAD, rawVar);
        mv.visitTypeInsn(CHECKCAST, elemType);
        mv.visitVarInsn(ASTORE, elemVar);
        mv.visitInsn(ICONST_0);
        mv.visitVarInsn(ISTORE, dummyVar);
        mv.visitVarInsn(ALOAD, elemVar);
        if (guidDesc != null) {
            mv.visitMethodInsn(INVOKEVIRTUAL, elemType, "getGuid", guidDesc, false);
        }
        mv.visitVarInsn(ALOAD, targetVar);
        if (holderOwner != null) {
            mv.visitMethodInsn(
                    INVOKEVIRTUAL, holderOwner, "getTargetDeformerGuid", "()Lcom/live2d/type/CDeformerGuid;", false);
        }
        mv.visitMethodInsn(
                INVOKESTATIC,
                "kotlin/jvm/internal/Intrinsics",
                "areEqual",
                "(Ljava/lang/Object;Ljava/lang/Object;)Z",
                false);
        mv.visitJumpInsn(IFEQ, inc);
        mv.visitVarInsn(ILOAD, idxVar);
        mv.visitJumpInsn(GOTO, done);
        mv.visitLabel(inc);
        mv.visitIincInsn(idxVar, 1);
        mv.visitJumpInsn(GOTO, loop);
        mv.visitLabel(notFound);
        mv.visitInsn(ICONST_M1);
        mv.visitLabel(done);
    }

    private static byte[] buildSyntheticUtilByteStream() {
        final String owner = MocBuilderPatcher.UTIL_BYTE_STREAM_TARGET;
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL, owner, null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "b", "Ljava/io/ByteArrayOutputStream;", null, null)
                .visitEnd();
        cw.visitField(ACC_PRIVATE, "e", "Z", null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitTypeInsn(NEW, "java/io/ByteArrayOutputStream");
        init.visitInsn(DUP);
        init.visitMethodInsn(INVOKESPECIAL, "java/io/ByteArrayOutputStream", "<init>", "()V", false);
        init.visitFieldInsn(PUTFIELD, owner, "b", "Ljava/io/ByteArrayOutputStream;");
        init.visitVarInsn(ALOAD, 0);
        init.visitInsn(ICONST_1);
        init.visitFieldInsn(PUTFIELD, owner, "e", "Z");
        init.visitInsn(RETURN);
        init.visitMaxs(3, 1);
        init.visitEnd();

        for (final String desc : new String[] {
            "(B)V", "(S)V", "(I)V", "(F)V", "(J)V", "([B)V", "(BI)V", "(Ljava/lang/String;Z)V", "(Ljava/util/List;)V"
        }) {
            final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_FINAL, "a", desc, null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(1, 3);
            mv.visitEnd();
        }

        // Fallback a(Object) writes marker byte 0x7F so tests verify custom struct fallback.
        final MethodVisitor aObj = cw.visitMethod(ACC_PUBLIC | ACC_FINAL, "a", "(Ljava/lang/Object;)V", null, null);
        aObj.visitCode();
        aObj.visitVarInsn(ALOAD, 0);
        aObj.visitFieldInsn(GETFIELD, owner, "b", "Ljava/io/ByteArrayOutputStream;");
        aObj.visitIntInsn(BIPUSH, 0x7F);
        aObj.visitMethodInsn(INVOKEVIRTUAL, "java/io/ByteArrayOutputStream", "write", "(I)V", false);
        aObj.visitInsn(RETURN);
        aObj.visitMaxs(2, 2);
        aObj.visitEnd();

        final MethodVisitor c = cw.visitMethod(ACC_PUBLIC | ACC_FINAL, "c", "()Ljava/util/List;", null, null);
        c.visitCode();
        c.visitInsn(ACONST_NULL);
        c.visitInsn(ARETURN);
        c.visitMaxs(1, 1);
        c.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateSyntheticCArrayList() {
        final String owner = CArrayListMutationEpochPatcher.TARGET;
        final String superOwner = "java/util/ArrayList";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL, owner, null, superOwner, new String[] {"java/util/List"});

        final MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, superOwner, "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        emitSuperDelegate(cw, "add", "(Ljava/lang/Object;)Z", superOwner, "add", "(Ljava/lang/Object;)Z");
        emitSuperDelegate(cw, "add", "(ILjava/lang/Object;)V", superOwner, "add", "(ILjava/lang/Object;)V");
        emitSuperDelegate(cw, "addAll", "(Ljava/util/Collection;)Z", superOwner, "addAll", "(Ljava/util/Collection;)Z");
        emitSuperDelegate(
                cw, "addAll", "(ILjava/util/Collection;)Z", superOwner, "addAll", "(ILjava/util/Collection;)Z");
        emitSuperDelegate(
                cw,
                "set",
                "(ILjava/lang/Object;)Ljava/lang/Object;",
                superOwner,
                "set",
                "(ILjava/lang/Object;)Ljava/lang/Object;");
        emitSuperDelegate(
                cw,
                "replaceAll",
                "(Ljava/util/function/UnaryOperator;)V",
                superOwner,
                "replaceAll",
                "(Ljava/util/function/UnaryOperator;)V");
        emitSuperDelegate(
                cw, "retainAll", "(Ljava/util/Collection;)Z", superOwner, "retainAll", "(Ljava/util/Collection;)Z");
        emitSuperDelegate(
                cw,
                "removeIf",
                "(Ljava/util/function/Predicate;)Z",
                superOwner,
                "removeIf",
                "(Ljava/util/function/Predicate;)Z");
        emitSuperDelegate(cw, "removeAt", "(I)Ljava/lang/Object;", superOwner, "remove", "(I)Ljava/lang/Object;");
        emitSuperDelegate(cw, "remove", "(I)Ljava/lang/Object;", superOwner, "remove", "(I)Ljava/lang/Object;");
        emitSuperDelegate(cw, "remove", "(Ljava/lang/Object;)Z", superOwner, "remove", "(Ljava/lang/Object;)Z");
        emitSuperDelegate(cw, "removeRange", "(II)V", superOwner, "removeRange", "(II)V");
        emitSuperDelegate(
                cw, "removeAll", "(Ljava/util/Collection;)Z", superOwner, "removeAll", "(Ljava/util/Collection;)Z");
        emitSuperDelegate(cw, "clear", "()V", superOwner, "clear", "()V");
        emitSuperDelegate(cw, "sort", "(Ljava/util/Comparator;)V", superOwner, "sort", "(Ljava/util/Comparator;)V");
        emitSuperDelegate(cw, "subList", "(II)Ljava/util/List;", superOwner, "subList", "(II)Ljava/util/List;");

        // CArrayList-specific helpers addOrInsertAt(Object, int) and addIfNotExists(Object)
        final MethodVisitor addOrInsertAt =
                cw.visitMethod(ACC_PUBLIC | ACC_FINAL, "addOrInsertAt", "(Ljava/lang/Object;I)V", null, null);
        addOrInsertAt.visitCode();
        addOrInsertAt.visitVarInsn(ALOAD, 0);
        addOrInsertAt.visitVarInsn(ILOAD, 2);
        addOrInsertAt.visitVarInsn(ALOAD, 1);
        addOrInsertAt.visitMethodInsn(INVOKESPECIAL, superOwner, "add", "(ILjava/lang/Object;)V", false);
        addOrInsertAt.visitInsn(RETURN);
        addOrInsertAt.visitMaxs(3, 3);
        addOrInsertAt.visitEnd();

        emitSuperDelegate(cw, "addIfNotExists", "(Ljava/lang/Object;)Z", superOwner, "add", "(Ljava/lang/Object;)Z");

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitSuperDelegate(
            final ClassWriter cw,
            final String name,
            final String desc,
            final String superOwner,
            final String superName,
            final String superDesc) {
        final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, name, desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        final org.objectweb.asm.Type methodType = org.objectweb.asm.Type.getMethodType(desc);
        int local = 1;
        for (final org.objectweb.asm.Type arg : methodType.getArgumentTypes()) {
            mv.visitVarInsn(arg.getOpcode(ILOAD), local);
            local += arg.getSize();
        }
        mv.visitMethodInsn(INVOKESPECIAL, superOwner, superName, superDesc, false);
        mv.visitInsn(methodType.getReturnType().getOpcode(IRETURN));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static final class ByteClassLoader extends ClassLoader {
        ByteClassLoader(final ClassLoader parent) {
            super(parent);
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    static final class FakeDrawableSourceSet {
        final List<Object> sources;

        FakeDrawableSourceSet() {
            this(new ArrayList<>());
        }

        FakeDrawableSourceSet(final List<Object> sources) {
            this.sources = sources;
        }

        public List<Object> getSources() {
            return sources;
        }
    }

    static final class FakeModelSource {
        final FakeDrawableSourceSet drawableSourceSet;
        int filterCalls;

        FakeModelSource() {
            this(new ArrayList<>());
        }

        FakeModelSource(final List<Object> sources) {
            this.drawableSourceSet = new FakeDrawableSourceSet(sources);
        }

        public FakeDrawableSourceSet getDrawableSourceSet() {
            return drawableSourceSet;
        }

        public List<FakeArtMesh> getAllArtMeshes() {
            filterCalls++;
            final List<FakeArtMesh> result = new ArrayList<>();
            for (final Object item : drawableSourceSet.sources) {
                if (item instanceof FakeArtMesh mesh) {
                    result.add(mesh);
                }
            }
            return result;
        }
    }

    static final class FakeArtMesh {
        private final String guid;

        @SuppressWarnings("unused")
        private final FakeModelSource owner;

        FakeArtMesh(final String guid) {
            this(guid, null);
        }

        FakeArtMesh(final String guid, final FakeModelSource owner) {
            this.guid = guid;
            this.owner = owner;
        }

        public String getGuid() {
            return guid;
        }
    }

    static final class FakeDeformer {
        private final String guid;

        FakeDeformer(final String guid) {
            this.guid = guid;
        }

        public String getGuid() {
            return guid;
        }
    }
}
