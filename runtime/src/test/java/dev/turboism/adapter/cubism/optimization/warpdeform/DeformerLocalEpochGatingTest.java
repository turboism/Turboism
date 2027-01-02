package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditModelTopologyCache;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostOps;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.SubtreeParallelExecutor;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.EditSubtreeEpochAndKeyformWeaversTestBridge;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Tests for deformer local epoch gating and candidate-set pruning in {@code WARP_DEFORM_EDIT_ACCELERATION}.
 *
 * <p>Covers:
 * <ul>
 *   <li>Target table mapping coverage of all deformer epoch hook owners across all 21 reviewed Cubism versions.</li>
 *   <li>{@link EditSubtreeBridge} publication/cleanup of {@code localDeformerEpoch} and observability counters
 *       ({@code deformerEpochFastPathHits}, {@code deformerFullScanFallbacks}).</li>
 *   <li>Bytecode weaving and suppression semantics for {@code ACForm}, {@code ACParameterControllable},
 *       {@code ACDeformer}, {@code CWarpDeformer}, and {@code CRotationDeformer} hooks.</li>
 *   <li>{@link SubtreeParallelExecutor} worker-thread {@code fastMeshTransformThread} propagation during DAG
 *       evaluation so parallel deformer evaluation suppresses self-triggered epoch bumps.</li>
 *   <li>{@link EditSubtreeCoordinator#detectDirtyRootDeformers} O(selected + mutated) fast path vs O(D) full scan
 *       equivalence on a 500-deformer model, and fail-closed fallback on every gating predicate.</li>
 * </ul>
 */
final class DeformerLocalEpochGatingTest {

    private static final Set<String> DEFORMER_EPOCH_OWNERS = Set.of(
            WarpDeformEditTarget.ACFORM_OWNER,
            WarpDeformEditTarget.AC_PARAMETER_CONTROLLABLE_OWNER,
            WarpDeformEditTarget.AC_DEFORMER_OWNER,
            WarpDeformEditTarget.WARP_DEFORMER_OWNER,
            WarpDeformEditTarget.ROT_DEFORMER_OWNER);

    @Test
    void targetTableMapsAllDeformerEpochHookOwnersAcrossAllReviewedVersions() {
        final List<WarpDeformEditTarget> all = WarpDeformEditTarget.all();
        assertFalse(all.isEmpty(), "expected reviewed WarpDeformEditTarget entries");

        for (final WarpDeformEditTarget target : all) {
            final Set<String> classes = Set.copyOf(target.targetClasses());
            for (final String owner : DEFORMER_EPOCH_OWNERS) {
                assertTrue(
                        classes.contains(owner),
                        "Cubism " + target.version() + " missing deformer epoch hook owner " + owner);
                assertTrue(WarpDeformEditTarget.isDeformerEpochHookOwner(owner));
            }
        }
        assertFalse(WarpDeformEditTarget.isDeformerEpochHookOwner(WarpDeformEditTarget.ART_MESH_OWNER));
        assertFalse(WarpDeformEditTarget.isDeformerEpochHookOwner(WarpDeformEditTarget.MODEL_OWNER));
    }

    @Test
    void bridgePublishesAndCleansUpLocalDeformerEpochPropertyAndReportsStats() throws Exception {
        final AtomicLong localDeformerEpoch = new AtomicLong();
        final AtomicBoolean hooksReady = new AtomicBoolean(true);
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                localDeformerEpoch,
                new ThreadLocal<>(),
                () -> false,
                hooksReady::get);
        final EditSubtreeBridge bridge = new EditSubtreeBridge(coordinator);

        assertNull(System.getProperties().get(EditSubtreeBridge.LOCAL_DEFORMER_EPOCH_PROPERTY));
        bridge.install();
        try {
            final Object published = System.getProperties().get(EditSubtreeBridge.LOCAL_DEFORMER_EPOCH_PROPERTY);
            assertNotNull(published, "localDeformerEpoch must be published to System properties on install");
            assertTrue(published instanceof AtomicLong);
            assertEquals(1L, ((AtomicLong) published).incrementAndGet());

            coordinator.deformerEpochFastPathHits.add(11L);
            coordinator.deformerFullScanFallbacks.add(3L);
            final Map<String, Long> snap = bridge.snapshot();
            assertEquals(11L, snap.get("deformerEpochFastPathHits"));
            assertEquals(3L, snap.get("deformerFullScanFallbacks"));
        } finally {
            bridge.close();
        }
        assertNull(System.getProperties().get(EditSubtreeBridge.LOCAL_DEFORMER_EPOCH_PROPERTY));
    }

    @Test
    void wovenDeformerEpochAdaptersHonorActiveFlagAndFastTransformSuppression() throws Exception {
        final AtomicBoolean activeFlag = new AtomicBoolean(true);
        final AtomicLong localDeformerEpoch = new AtomicLong();
        final AtomicLong localMeshEpoch = new AtomicLong();
        final AtomicLong meshKeyformEpoch = new AtomicLong();
        final AtomicLong topologyEpoch = new AtomicLong();
        final ThreadLocal<Boolean> fastTransformFlag = new ThreadLocal<>();
        final List<Object> recordedMutatedSources = new ArrayList<>();
        final MethodHandle recordDeformerMh = MethodHandles.lookup()
                .bind(recordedMutatedSources, "add", MethodType.methodType(boolean.class, Object.class))
                .asType(MethodType.methodType(void.class, Object.class));

        final Map<Object, Object> props = System.getProperties();
        final Object prevActive = props.put(WarpDeformEditBridge.ACTIVE_PROPERTY, activeFlag);
        final Object prevDefEpoch = props.put(EditSubtreeBridge.LOCAL_DEFORMER_EPOCH_PROPERTY, localDeformerEpoch);
        final Object prevLocalMesh = props.put(EditSubtreeBridge.LOCAL_MESH_EPOCH_PROPERTY, localMeshEpoch);
        final Object prevMeshKf = props.put(EditSubtreeBridge.MESH_KEYFORM_EPOCH_PROPERTY, meshKeyformEpoch);
        final Object prevTopo = props.put(EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, topologyEpoch);
        final Object prevFastThread =
                props.put(EditSubtreeBridge.FAST_MESH_TRANSFORM_THREAD_PROPERTY, fastTransformFlag);
        final Object prevDefMut = props.put(EditSubtreeBridge.DEFORMER_MUTATION_PROPERTY, recordDeformerMh);
        try {
            final Map<String, byte[]> wovenClasses = new LinkedHashMap<>();

            wovenClasses.put(
                    WarpDeformEditTarget.GENTITY_OWNER,
                    emitStubClass(WarpDeformEditTarget.GENTITY_OWNER, "java/lang/Object", List.of()));
            wovenClasses.put(
                    WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER,
                    emitStubClass(WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER, "java/lang/Object", List.of()));
            wovenClasses.put(
                    WarpDeformEditTarget.CART_MESH_FORM_OWNER,
                    emitStubClass(
                            WarpDeformEditTarget.CART_MESH_FORM_OWNER, WarpDeformEditTarget.ACFORM_OWNER, List.of()));
            wovenClasses.put(
                    WarpDeformEditTarget.PART_FORM_OWNER,
                    emitStubClass(WarpDeformEditTarget.PART_FORM_OWNER, WarpDeformEditTarget.ACFORM_OWNER, List.of()));
            wovenClasses.put(
                    WarpDeformEditTarget.GLUE_FORM_OWNER,
                    emitStubClass(WarpDeformEditTarget.GLUE_FORM_OWNER, WarpDeformEditTarget.ACFORM_OWNER, List.of()));
            wovenClasses.put(
                    WarpDeformEditTarget.WARP_FORM_OWNER,
                    emitStubClass(WarpDeformEditTarget.WARP_FORM_OWNER, WarpDeformEditTarget.ACFORM_OWNER, List.of()));

            // 1. ACForm (setUpdated + reinit)
            final Map<String, MethodAdapterFactory> acFormAdapters = new LinkedHashMap<>();
            acFormAdapters.put(
                    WarpDeformEditTarget.SET_UPDATED_METHOD + WarpDeformEditTarget.SET_UPDATED_DESCRIPTOR,
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.acFormMutationAdapter(mv, v, false));
            acFormAdapters.put(
                    WarpDeformEditTarget.REINIT_METHOD + "()V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.acFormMutationAdapter(mv, v, true));
            wovenClasses.put(WarpDeformEditTarget.ACFORM_OWNER, weave(emitAcFormStub(), acFormAdapters));

            // 2. ACParameterControllable (recover -> unguarded by fastMeshTransformThread)
            wovenClasses.put(
                    WarpDeformEditTarget.AC_PARAMETER_CONTROLLABLE_OWNER,
                    weave(
                            emitStubClass(
                                    WarpDeformEditTarget.AC_PARAMETER_CONTROLLABLE_OWNER,
                                    "java/lang/Object",
                                    List.of(new MethodSpec(WarpDeformEditTarget.RECOVER_METHOD, "()V"))),
                            Map.of(
                                    "recover()V",
                                    (mv, v) ->
                                            EditSubtreeEpochAndKeyformWeaversTestBridge.localDeformerEpochEntryAdapter(
                                                    mv, v, false))));

            // 3. ACDeformer (setDirtyDeformedForm, setCopiedUpdateVersion -> guarded)
            wovenClasses.put(
                    WarpDeformEditTarget.AC_DEFORMER_OWNER,
                    weave(
                            emitStubClass(
                                    WarpDeformEditTarget.AC_DEFORMER_OWNER,
                                    "java/lang/Object",
                                    List.of(
                                            new MethodSpec(WarpDeformEditTarget.SET_DIRTY_DEFORMED_FORM_METHOD, "(Z)V"),
                                            new MethodSpec(
                                                    WarpDeformEditTarget.SET_COPIED_UPDATE_VERSION_METHOD, "(I)V"))),
                            Map.of(
                                    "setDirtyDeformedForm(Z)V",
                                    (mv, v) ->
                                            EditSubtreeEpochAndKeyformWeaversTestBridge.localDeformerEpochEntryAdapter(
                                                    mv, v, true),
                                    "setCopiedUpdateVersion(I)V",
                                    (mv, v) ->
                                            EditSubtreeEpochAndKeyformWeaversTestBridge.localDeformerEpochEntryAdapter(
                                                    mv, v, true))));

            // 4. CWarpDeformer & CRotationDeformer (setAnimatedForm/setLocalAnimatedForm unguarded;
            //    setInterpolatedForm/setDeformedForm guarded)
            for (final String defOwner :
                    List.of(WarpDeformEditTarget.WARP_DEFORMER_OWNER, WarpDeformEditTarget.ROT_DEFORMER_OWNER)) {
                final Map<String, MethodAdapterFactory> adapters = new LinkedHashMap<>();
                adapters.put(
                        "setAnimatedForm(Ljava/lang/Object;)V",
                        (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localDeformerEpochEntryAdapter(
                                mv, v, false));
                adapters.put(
                        "setLocalAnimatedForm(Ljava/lang/Object;)V",
                        (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localDeformerEpochEntryAdapter(
                                mv, v, false));
                adapters.put(
                        "setInterpolatedForm(Ljava/lang/Object;)V",
                        (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localDeformerEpochEntryAdapter(
                                mv, v, true));
                adapters.put(
                        "setDeformedForm(Ljava/lang/Object;)V",
                        (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localDeformerEpochEntryAdapter(
                                mv, v, true));
                wovenClasses.put(
                        defOwner,
                        weave(
                                emitStubClass(
                                        defOwner,
                                        "java/lang/Object",
                                        List.of(
                                                new MethodSpec("setAnimatedForm", "(Ljava/lang/Object;)V"),
                                                new MethodSpec("setLocalAnimatedForm", "(Ljava/lang/Object;)V"),
                                                new MethodSpec("setInterpolatedForm", "(Ljava/lang/Object;)V"),
                                                new MethodSpec("setDeformedForm", "(Ljava/lang/Object;)V"))),
                                adapters));
            }

            final ByteArrayClassLoader loader = new ByteArrayClassLoader(wovenClasses);
            final Object gEntity = loader.loadClass(WarpDeformEditTarget.GENTITY_OWNER.replace('/', '.'))
                    .getDeclaredConstructor()
                    .newInstance();

            // ACForm runtime deformer form (CWarpDeformerForm with _instance != null)
            final Class<?> warpFormCls = loader.loadClass(WarpDeformEditTarget.WARP_FORM_OWNER.replace('/', '.'));
            final Object warpForm = warpFormCls.getDeclaredConstructor().newInstance();
            final Method setInstance = warpFormCls.getMethod("setRuntimeInstance", Object.class);
            final Method setUpdated = warpFormCls.getMethod("setUpdated");
            final Method reinit = warpFormCls.getMethod("reinit");

            long expectedDef = 0L;
            setInstance.invoke(warpForm, gEntity);
            setUpdated.invoke(warpForm);
            assertEquals(++expectedDef, localDeformerEpoch.get(), "runtime deformer ACForm.setUpdated must bump epoch");
            reinit.invoke(warpForm);
            assertEquals(++expectedDef, localDeformerEpoch.get(), "runtime deformer ACForm.reinit must bump epoch");

            // Suppressed when fastMeshTransformThread is TRUE
            fastTransformFlag.set(Boolean.TRUE);
            setUpdated.invoke(warpForm);
            reinit.invoke(warpForm);
            assertEquals(
                    expectedDef,
                    localDeformerEpoch.get(),
                    "runtime deformer ACForm hooks must be suppressed during fastMeshTransformThread");
            fastTransformFlag.remove();

            // Suppressed when activeFlag is false
            activeFlag.set(false);
            setUpdated.invoke(warpForm);
            assertEquals(expectedDef, localDeformerEpoch.get(), "hooks must not bump when inactive");
            activeFlag.set(true);

            // Keyform (_instance == null) must NOT bump localDeformerEpoch
            setInstance.invoke(warpForm, new Object[] {null});
            setUpdated.invoke(warpForm);
            assertEquals(
                    expectedDef,
                    localDeformerEpoch.get(),
                    "keyform ACForm.setUpdated (_instance==null) must NOT bump localDeformerEpoch");

            // Runtime CArtMeshForm and CPartForm must NOT bump localDeformerEpoch
            final Class<?> meshFormCls = loader.loadClass(WarpDeformEditTarget.CART_MESH_FORM_OWNER.replace('/', '.'));
            final Object meshForm = meshFormCls.getDeclaredConstructor().newInstance();
            meshFormCls.getMethod("setRuntimeInstance", Object.class).invoke(meshForm, gEntity);
            meshFormCls.getMethod("setUpdated").invoke(meshForm);
            final Class<?> partFormCls = loader.loadClass(WarpDeformEditTarget.PART_FORM_OWNER.replace('/', '.'));
            final Object partForm = partFormCls.getDeclaredConstructor().newInstance();
            partFormCls.getMethod("setRuntimeInstance", Object.class).invoke(partForm, gEntity);
            partFormCls.getMethod("setUpdated").invoke(partForm);
            assertEquals(
                    expectedDef,
                    localDeformerEpoch.get(),
                    "CArtMeshForm and CPartForm must NOT bump localDeformerEpoch");

            // ACParameterControllable.recover (unguarded -> bumps even during fastMeshTransformThread)
            final Class<?> controllableCls =
                    loader.loadClass(WarpDeformEditTarget.AC_PARAMETER_CONTROLLABLE_OWNER.replace('/', '.'));
            final Object controllable = controllableCls.getDeclaredConstructor().newInstance();
            controllableCls.getMethod("recover").invoke(controllable);
            assertEquals(++expectedDef, localDeformerEpoch.get());
            fastTransformFlag.set(Boolean.TRUE);
            controllableCls.getMethod("recover").invoke(controllable);
            assertEquals(++expectedDef, localDeformerEpoch.get(), "recover() must bump even during fastTransform");
            fastTransformFlag.remove();

            // ACDeformer guarded hooks
            final Class<?> acDefCls = loader.loadClass(WarpDeformEditTarget.AC_DEFORMER_OWNER.replace('/', '.'));
            final Object acDef = acDefCls.getDeclaredConstructor().newInstance();
            acDefCls.getMethod("setDirtyDeformedForm", boolean.class).invoke(acDef, true);
            assertEquals(++expectedDef, localDeformerEpoch.get());
            acDefCls.getMethod("setCopiedUpdateVersion", int.class).invoke(acDef, 7);
            assertEquals(++expectedDef, localDeformerEpoch.get());
            fastTransformFlag.set(Boolean.TRUE);
            acDefCls.getMethod("setDirtyDeformedForm", boolean.class).invoke(acDef, false);
            acDefCls.getMethod("setCopiedUpdateVersion", int.class).invoke(acDef, 8);
            assertEquals(
                    expectedDef, localDeformerEpoch.get(), "ACDeformer hooks must be suppressed during fastTransform");
            fastTransformFlag.remove();

            // CWarpDeformer & CRotationDeformer hooks
            for (final String defOwner :
                    List.of(WarpDeformEditTarget.WARP_DEFORMER_OWNER, WarpDeformEditTarget.ROT_DEFORMER_OWNER)) {
                final Class<?> defCls = loader.loadClass(defOwner.replace('/', '.'));
                final Object def = defCls.getDeclaredConstructor().newInstance();
                defCls.getMethod("setAnimatedForm", Object.class).invoke(def, new Object[] {null});
                assertEquals(++expectedDef, localDeformerEpoch.get());
                defCls.getMethod("setLocalAnimatedForm", Object.class).invoke(def, new Object[] {null});
                assertEquals(++expectedDef, localDeformerEpoch.get());
                defCls.getMethod("setInterpolatedForm", Object.class).invoke(def, new Object[] {null});
                assertEquals(++expectedDef, localDeformerEpoch.get());
                defCls.getMethod("setDeformedForm", Object.class).invoke(def, new Object[] {null});
                assertEquals(++expectedDef, localDeformerEpoch.get());

                fastTransformFlag.set(Boolean.TRUE);
                // Unguarded animated setters still bump during fastTransform
                defCls.getMethod("setAnimatedForm", Object.class).invoke(def, new Object[] {null});
                assertEquals(++expectedDef, localDeformerEpoch.get());
                defCls.getMethod("setLocalAnimatedForm", Object.class).invoke(def, new Object[] {null});
                assertEquals(++expectedDef, localDeformerEpoch.get());
                // Guarded interp/deformed setters are suppressed during fastTransform
                defCls.getMethod("setInterpolatedForm", Object.class).invoke(def, new Object[] {null});
                defCls.getMethod("setDeformedForm", Object.class).invoke(def, new Object[] {null});
                assertEquals(expectedDef, localDeformerEpoch.get());
                fastTransformFlag.remove();
            }
        } finally {
            fastTransformFlag.remove();
            restoreProp(props, WarpDeformEditBridge.ACTIVE_PROPERTY, prevActive);
            restoreProp(props, EditSubtreeBridge.LOCAL_DEFORMER_EPOCH_PROPERTY, prevDefEpoch);
            restoreProp(props, EditSubtreeBridge.LOCAL_MESH_EPOCH_PROPERTY, prevLocalMesh);
            restoreProp(props, EditSubtreeBridge.MESH_KEYFORM_EPOCH_PROPERTY, prevMeshKf);
            restoreProp(props, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, prevTopo);
            restoreProp(props, EditSubtreeBridge.FAST_MESH_TRANSFORM_THREAD_PROPERTY, prevFastThread);
            restoreProp(props, EditSubtreeBridge.DEFORMER_MUTATION_PROPERTY, prevDefMut);
        }
    }

    @Test
    void parallelDagExecutionSetsFastMeshTransformThreadOnWorkers() {
        final ThreadLocal<Boolean> marker = new ThreadLocal<>();
        try (SubtreeParallelExecutor executor = new SubtreeParallelExecutor()) {
            executor.setMeshThreadMarker(marker);
            final int n = 32;
            final int[] dirtyIndices = new int[n];
            final boolean[] dirtyFlags = new boolean[n];
            final int[][] children = new int[n][0];
            final int[] parentIdx = new int[n];
            for (int i = 0; i < n; i++) {
                dirtyIndices[i] = i;
                dirtyFlags[i] = true;
                parentIdx[i] = -1;
            }
            final AtomicBoolean allSawMarker = new AtomicBoolean(true);
            final AtomicInteger executed = new AtomicInteger();
            executor.executeDagAndMeshes(
                    dirtyIndices,
                    dirtyFlags,
                    children,
                    parentIdx,
                    idx -> {
                        if (!Boolean.TRUE.equals(marker.get())) {
                            allSawMarker.set(false);
                        }
                        executed.incrementAndGet();
                    },
                    0,
                    pos -> {});
            assertEquals(n, executed.get());
            assertTrue(allSawMarker.get(), "every DAG deformer task must see fastMeshTransformThread=TRUE");
            assertNull(marker.get(), "calling thread marker must be cleaned up after executeDagAndMeshes");
        }
    }

    @Test
    void steadyState500DeformersPrunesToCandidatesAndMatchesFullScanAndHandlesAllFallbacks() throws Throwable {
        final int nDef = 500;
        final StubDeformer[] defs = new StubDeformer[nDef];
        final EditModelTopologyCache cache = new EditModelTopologyCache();
        cache.deformers = new WeakReference[nDef];
        cache.deformerSources = new WeakReference[nDef];
        cache.isWarp = new boolean[nDef];
        cache.isRotation = new boolean[nDef];
        cache.deformerParentIdx = new int[nDef];
        cache.lastDefSourceUpdateVer = new int[nDef];
        cache.lastDefKeyformVersionStamp = new int[nDef];
        cache.lastDefInterpForm = new WeakReference[nDef];
        cache.lastDefInterpEditVer = new int[nDef];
        cache.lastDefMissingChildDeformedForm = new boolean[nDef];
        cache.lastDefAnimated = new boolean[nDef];
        cache.lastLocalDeformerEpoch = 42L;

        for (int i = 0; i < nDef; i++) {
            final StubDeformer d = new StubDeformer(i);
            defs[i] = d;
            cache.deformers[i] = new WeakReference<>(d);
            cache.deformerSources[i] = new WeakReference<>(d.source);
            cache.isWarp[i] = (i % 2 == 0);
            cache.isRotation[i] = (i % 2 == 1);
            cache.deformerParentIdx[i] = i == 0 ? -1 : 0;
            cache.lastDefSourceUpdateVer[i] = d.source.updateVersion;
            cache.lastDefKeyformVersionStamp[i] = 0;
            cache.lastDefInterpForm[i] = new WeakReference<>(d.interpForm);
            cache.lastDefInterpEditVer[i] = d.interpForm.editVersion;
            cache.deformerIndicesBySource.put(d.source, new int[] {i});
        }

        final AtomicInteger hostOpsCalls = new AtomicInteger();
        final HostOps acc = createStubHostOps(hostOpsCalls);

        final AtomicLong localDeformerEpoch = new AtomicLong(42L);
        final AtomicBoolean hooksReady = new AtomicBoolean(true);
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                localDeformerEpoch,
                new ThreadLocal<>(),
                () -> false,
                hooksReady::get);

        // Mutate 1 selected deformer (index 7) and 1 mutated-source deformer (index 250).
        defs[7].source.updateVersion++;
        defs[250].source.updateVersion++;

        final IdentityHashMap<Object, Boolean> activeEdit = new IdentityHashMap<>();
        activeEdit.put(defs[7].source, Boolean.TRUE);
        final IdentityHashMap<Object, Boolean> mutated = new IdentityHashMap<>();
        mutated.put(defs[250].source, Boolean.TRUE);
        // Also include defs[7].source in mutated to verify deduplication.
        mutated.put(defs[7].source, Boolean.TRUE);

        // 1. Fast path: O(selected + mutated) == 2 deformers inspected instead of 500!
        final boolean[] fastRoot = new boolean[nDef];
        final boolean[] fastReinterp = new boolean[nDef];
        final boolean[] fastDirty = new boolean[nDef];
        hostOpsCalls.set(0);
        assertTrue(coordinator.detectDirtyRootDeformers(
                cache, activeEdit, false, mutated, localDeformerEpoch.get(), acc, fastRoot, fastReinterp, fastDirty));
        final int fastCalls = hostOpsCalls.get();
        assertEquals(1L, coordinator.deformerEpochFastPathHits.sum());
        assertEquals(0L, coordinator.deformerFullScanFallbacks.sum());
        assertTrue(fastRoot[7] && fastDirty[7] && fastReinterp[7]);
        assertTrue(fastRoot[250] && fastDirty[250] && fastReinterp[250]);
        assertFalse(fastRoot[0]);
        assertFalse(fastRoot[499]);

        // 2. Full scan (hooksReady=false): identical dirty bitsets, ~250x more HostOps reads.
        hooksReady.set(false);
        final boolean[] fullRoot = new boolean[nDef];
        final boolean[] fullReinterp = new boolean[nDef];
        final boolean[] fullDirty = new boolean[nDef];
        hostOpsCalls.set(0);
        assertTrue(coordinator.detectDirtyRootDeformers(
                cache, activeEdit, false, mutated, localDeformerEpoch.get(), acc, fullRoot, fullReinterp, fullDirty));
        final int fullCalls = hostOpsCalls.get();
        assertEquals(1L, coordinator.deformerEpochFastPathHits.sum());
        assertEquals(1L, coordinator.deformerFullScanFallbacks.sum());
        assertArrayEquals(fullRoot, fastRoot);
        assertArrayEquals(fullReinterp, fastReinterp);
        assertArrayEquals(fullDirty, fastDirty);
        assertTrue(
                fastCalls * 50 < fullCalls,
                "fast path should inspect O(selected+mutated) deformers (fastCalls="
                        + fastCalls
                        + ", fullCalls="
                        + fullCalls
                        + ")");

        // 3. Local deformer epoch bump falls back to full scan and catches unselected deformer mutation (index 333).
        hooksReady.set(true);
        defs[333].dirtyDeformedForm = true;
        localDeformerEpoch.incrementAndGet();
        final boolean[] epochFallbackRoot = new boolean[nDef];
        final boolean[] epochFallbackReinterp = new boolean[nDef];
        final boolean[] epochFallbackDirty = new boolean[nDef];
        assertTrue(coordinator.detectDirtyRootDeformers(
                cache,
                activeEdit,
                false,
                mutated,
                localDeformerEpoch.get(),
                acc,
                epochFallbackRoot,
                epochFallbackReinterp,
                epochFallbackDirty));
        assertEquals(2L, coordinator.deformerFullScanFallbacks.sum());
        assertTrue(epochFallbackRoot[333] && epochFallbackDirty[333]);
        defs[333].dirtyDeformedForm = false;
        cache.lastLocalDeformerEpoch = localDeformerEpoch.get();

        // 4. checkAllDefKeyforms=true (grid mutation / ring buffer overflow) falls back to full scan.
        assertTrue(coordinator.detectDirtyRootDeformers(
                cache,
                activeEdit,
                true,
                null,
                localDeformerEpoch.get(),
                acc,
                new boolean[nDef],
                new boolean[nDef],
                new boolean[nDef]));
        assertEquals(3L, coordinator.deformerFullScanFallbacks.sum());

        // 5. unsupportedDeformerCount > 0 falls back to full scan (and returns false if an unsupported node exists).
        cache.unsupportedDeformerCount = 1;
        cache.isWarp[10] = false;
        cache.isRotation[10] = false;
        assertFalse(coordinator.detectDirtyRootDeformers(
                cache,
                activeEdit,
                false,
                null,
                localDeformerEpoch.get(),
                acc,
                new boolean[nDef],
                new boolean[nDef],
                new boolean[nDef]));
        assertEquals(4L, coordinator.deformerFullScanFallbacks.sum());
        cache.unsupportedDeformerCount = 0;
        cache.isWarp[10] = true;

        // 6. missingChildDeformedFormCount > 0 falls back to full scan and returns false.
        cache.missingChildDeformedFormCount = 1;
        defs[12].deformedForm = null;
        assertFalse(coordinator.detectDirtyRootDeformers(
                cache,
                activeEdit,
                false,
                null,
                localDeformerEpoch.get(),
                acc,
                new boolean[nDef],
                new boolean[nDef],
                new boolean[nDef]));
        assertEquals(5L, coordinator.deformerFullScanFallbacks.sum());
        cache.missingChildDeformedFormCount = 0;
        defs[12].deformedForm = new Object();

        // 7. animatedDeformerCount > 0 falls back to full scan and returns false.
        cache.animatedDeformerCount = 1;
        defs[15].animatedForm = new Object();
        assertFalse(coordinator.detectDirtyRootDeformers(
                cache,
                activeEdit,
                false,
                null,
                localDeformerEpoch.get(),
                acc,
                new boolean[nDef],
                new boolean[nDef],
                new boolean[nDef]));
        assertEquals(6L, coordinator.deformerFullScanFallbacks.sum());
        cache.animatedDeformerCount = 0;
        defs[15].animatedForm = null;

        // 8. Readiness supplier throwing an exception fails closed to full scan without propagating.
        final EditSubtreeCoordinator throwingCoordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                localDeformerEpoch,
                new ThreadLocal<>(),
                () -> false,
                () -> {
                    throw new IllegalStateException("simulated deformer readiness failure");
                });
        assertFalse(throwingCoordinator.isDeformerEpochGatingReady());
        assertTrue(throwingCoordinator.detectDirtyRootDeformers(
                cache,
                activeEdit,
                false,
                null,
                localDeformerEpoch.get(),
                acc,
                new boolean[nDef],
                new boolean[nDef],
                new boolean[nDef]));
        assertEquals(0L, throwingCoordinator.deformerEpochFastPathHits.sum());
        assertEquals(1L, throwingCoordinator.deformerFullScanFallbacks.sum());
    }

    private static HostOps createStubHostOps(final AtomicInteger callCounter) {
        return (HostOps) Proxy.newProxyInstance(
                HostOps.class.getClassLoader(), new Class<?>[] {HostOps.class}, (proxy, method, args) -> {
                    callCounter.incrementAndGet();
                    return switch (method.getName()) {
                        case "deformerGetAnimatedForm" -> ((StubDeformer) args[0]).animatedForm;
                        case "deformerGetLocalAnimatedForm" -> ((StubDeformer) args[0]).localAnimatedForm;
                        case "deformerGetDeformedForm" -> ((StubDeformer) args[0]).deformedForm;
                        case "sourceGetUpdateVersion" -> ((StubSource) args[0]).updateVersion;
                        case "deformerGetCopiedUpdateVersion" -> ((StubDeformer) args[0]).copiedUpdateVersion;
                        case "sourceGetKeyforms" -> List.of();
                        case "deformerGetDirtyDeformedForm" -> ((StubDeformer) args[0]).dirtyDeformedForm;
                        case "deformerGetInterpolatedForm" -> ((StubDeformer) args[0]).interpForm;
                        case "formGetEditVersion" -> ((StubForm) args[0]).editVersion;
                        default ->
                            throw new UnsupportedOperationException("unexpected HostOps call: " + method.getName());
                    };
                });
    }

    private static final class StubSource {
        int updateVersion = 1;
    }

    private static final class StubForm {
        int editVersion = 1;
    }

    private static final class StubDeformer {
        final StubSource source = new StubSource();
        final StubForm interpForm = new StubForm();
        Object deformedForm = new Object();
        Object animatedForm;
        Object localAnimatedForm;
        int copiedUpdateVersion = 1;
        boolean dirtyDeformedForm;

        StubDeformer(final int ignored) {}
    }

    private static void restoreProp(final Map<Object, Object> props, final String key, final Object previous) {
        if (previous == null) {
            props.remove(key);
        } else {
            props.put(key, previous);
        }
    }

    private record MethodSpec(String name, String desc) {}

    @FunctionalInterface
    private interface MethodAdapterFactory {
        MethodVisitor wrap(MethodVisitor delegate, int classVersion);
    }

    private static byte[] emitAcFormStub() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        final String owner = WarpDeformEditTarget.ACFORM_OWNER;
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(
                        Opcodes.ACC_PUBLIC,
                        WarpDeformEditTarget.ACFORM_INSTANCE_FIELD,
                        WarpDeformEditTarget.ACFORM_INSTANCE_DESCRIPTOR,
                        null,
                        null)
                .visitEnd();

        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor setInstance =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "setRuntimeInstance", "(Ljava/lang/Object;)V", null, null);
        setInstance.visitCode();
        setInstance.visitVarInsn(Opcodes.ALOAD, 0);
        setInstance.visitVarInsn(Opcodes.ALOAD, 1);
        setInstance.visitTypeInsn(Opcodes.CHECKCAST, WarpDeformEditTarget.GENTITY_OWNER);
        setInstance.visitFieldInsn(
                Opcodes.PUTFIELD,
                owner,
                WarpDeformEditTarget.ACFORM_INSTANCE_FIELD,
                WarpDeformEditTarget.ACFORM_INSTANCE_DESCRIPTOR);
        setInstance.visitInsn(Opcodes.RETURN);
        setInstance.visitMaxs(0, 0);
        setInstance.visitEnd();

        emitEmptyMethod(
                cw,
                WarpDeformEditTarget.ACFORM_GET_SOURCE_INTERNAL_METHOD,
                WarpDeformEditTarget.ACFORM_GET_SOURCE_INTERNAL_DESCRIPTOR);
        emitEmptyMethod(cw, WarpDeformEditTarget.SET_UPDATED_METHOD, WarpDeformEditTarget.SET_UPDATED_DESCRIPTOR);
        emitEmptyMethod(cw, WarpDeformEditTarget.REINIT_METHOD, "()V");
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] emitStubClass(final String owner, final String superName, final List<MethodSpec> methods) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, superName, null);

        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        for (final MethodSpec spec : methods) {
            emitEmptyMethod(cw, spec.name(), spec.desc());
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitEmptyMethod(final ClassWriter cw, final String name, final String desc) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
        mv.visitCode();
        final Type ret = Type.getReturnType(desc);
        switch (ret.getSort()) {
            case Type.VOID -> mv.visitInsn(Opcodes.RETURN);
            case Type.BOOLEAN, Type.INT -> {
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
            }
            default -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            }
        }
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static byte[] weave(final byte[] raw, final Map<String, MethodAdapterFactory> adapters) {
        final ClassReader reader = new ClassReader(raw);
        final ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    private int classVersion;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.classVersion = version;
                        super.visit(version, access, name, signature, superName, interfaces);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor out = super.visitMethod(access, name, descriptor, signature, exceptions);
                        final MethodAdapterFactory factory = adapters.get(name + descriptor);
                        return factory == null ? out : factory.wrap(out, classVersion);
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        ByteArrayClassLoader(final Map<String, byte[]> classes) {
            super(DeformerLocalEpochGatingTest.class.getClassLoader());
            this.classes = classes;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    final byte[] bytes = classes.get(name.replace('.', '/'));
                    if (bytes != null) {
                        loaded = defineClass(name, bytes, 0, bytes.length);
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
