package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditModelTopologyCache;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.EditSubtreeEpochAndKeyformWeaversTestBridge;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Tests for event-driven topology and visibility epoch gating in {@code WARP_DEFORM_EDIT_ACCELERATION}.
 *
 * <p>Covers:
 * <ul>
 *   <li>Target table mapping coverage of all topology/visibility hook owners across all 21 reviewed Cubism versions.</li>
 *   <li>Bytecode weaving and runtime epoch increment verification for every topology/visibility mutation hook,
 *       including negative assertions that steady-state deformer drag ({@code ACDeformerSource.setUpdatedFlag}) and
 *       non-{@code CPartForm} {@code ACForm.setUpdated} calls do not spuriously bump {@code topologyMutationEpoch}.</li>
 *   <li>Two-tier validation gating in {@link EditSubtreeCoordinator}: O(1) steady-state skips of Tier-2 full topology
 *       scans, immediate invalidation on {@code topologyMutationEpoch} changes, Tier-2 fallback on
 *       {@code localMeshEpoch} changes, and fail-closed degradation when topology hooks are unready or throw.</li>
 *   <li>{@link EditSubtreeBridge} lifecycle publication/cleanup of {@code topologyMutationEpoch} and observability
 *       counters ({@code topologyEpochHits}, {@code topologyFullValidationFallbacks}).</li>
 * </ul>
 */
final class TopologyVisibilityEpochGatingTest {

    private static final Set<String> CORE_TOPOLOGY_OWNERS = Set.of(
            WarpDeformEditTarget.MODEL_OWNER,
            WarpDeformEditTarget.MODEL_SOURCE_OWNER,
            WarpDeformEditTarget.PART_OWNER,
            WarpDeformEditTarget.PART_SOURCE_OWNER,
            WarpDeformEditTarget.PART_FORM_OWNER,
            WarpDeformEditTarget.ACFORM_OWNER,
            WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER,
            WarpDeformEditTarget.AC_DEFORMER_SOURCE_OWNER,
            WarpDeformEditTarget.AC_DRAWABLE_SOURCE_OWNER,
            WarpDeformEditTarget.GLUE_SOURCE_OWNER,
            WarpDeformEditTarget.DRAWABLE_SOURCE_SET_OWNER,
            WarpDeformEditTarget.DEFORMER_SOURCE_SET_OWNER,
            WarpDeformEditTarget.AFFECTER_SOURCE_SET_OWNER,
            WarpDeformEditTarget.PART_SOURCE_SET_OWNER);

    @Test
    void targetTableMapsAllTopologyHookOwnersAcrossAllReviewedVersions() {
        final List<WarpDeformEditTarget> all = WarpDeformEditTarget.all();
        assertFalse(all.isEmpty(), "expected reviewed WarpDeformEditTarget entries");

        for (final WarpDeformEditTarget target : all) {
            final Set<String> classes = Set.copyOf(target.targetClasses());
            for (final String owner : CORE_TOPOLOGY_OWNERS) {
                assertTrue(
                        classes.contains(owner),
                        "Cubism " + target.version() + " missing core topology hook owner " + owner);
                assertTrue(WarpDeformEditTarget.isTopologyHookOwner(owner));
            }
            if (target.version().startsWith("5.3.")) {
                assertTrue(
                        classes.contains(WarpDeformEditTarget.ALIAS_SOURCE_SET_OWNER),
                        "Cubism " + target.version() + " should include CAliasSourceSet");
            } else {
                assertFalse(
                        classes.contains(WarpDeformEditTarget.ALIAS_SOURCE_SET_OWNER),
                        "Cubism " + target.version() + " should omit CAliasSourceSet");
            }
        }
        assertTrue(WarpDeformEditTarget.isTopologyHookOwner(WarpDeformEditTarget.ALIAS_SOURCE_SET_OWNER));
        assertFalse(WarpDeformEditTarget.isTopologyHookOwner(WarpDeformEditTarget.ART_MESH_OWNER));
    }

    @Test
    void bridgePublishesAndCleansUpTopologyMutationEpochPropertyAndReportsStats() throws Exception {
        final AtomicLong topologyEpoch = new AtomicLong();
        final AtomicLong localMeshEpoch = new AtomicLong();
        final AtomicBoolean hooksReady = new AtomicBoolean(true);
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                localMeshEpoch,
                new AtomicLong(),
                topologyEpoch,
                new ThreadLocal<>(),
                hooksReady::get);
        final EditSubtreeBridge bridge = new EditSubtreeBridge(coordinator);

        assertNull(System.getProperties().get(EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY));
        bridge.install();
        try {
            final Object published = System.getProperties().get(EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY);
            assertNotNull(published, "topologyMutationEpoch must be published to System properties on install");
            assertTrue(published instanceof AtomicLong);
            assertEquals(1L, ((AtomicLong) published).incrementAndGet());

            coordinator.topologyEpochHits.add(7L);
            coordinator.topologyFullValidationFallbacks.add(2L);
            final Map<String, Long> snap = bridge.snapshot();
            assertEquals(7L, snap.get("topologyEpochHits"));
            assertEquals(2L, snap.get("topologyFullValidationFallbacks"));
        } finally {
            bridge.close();
        }
        assertNull(System.getProperties().get(EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY));
    }

    @Test
    void steadyStateDragSkipsTier2FullTopologyScanInO1AndDetectsEveryEpochMutation() throws Throwable {
        final AtomicLong topologyEpoch = new AtomicLong(10L);
        final AtomicLong localMeshEpoch = new AtomicLong(20L);
        final AtomicBoolean hooksReady = new AtomicBoolean(true);
        // h is intentionally null: any Tier-2 matchesFullTopologyBody() call dereferences h and throws NPE,
        // proving that steady-state drag frames execute zero partSignature / visibility / deformer scans.
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                localMeshEpoch,
                new AtomicLong(),
                topologyEpoch,
                new ThreadLocal<>(),
                hooksReady::get);

        final Object model = new Object();
        final List<Object> meshes = new ArrayList<>(200);
        for (int i = 0; i < 200; i++) {
            meshes.add(new Object());
        }
        final EditModelTopologyCache cache = new EditModelTopologyCache();
        cache.validBaseline = true;
        cache.modelRef = new WeakReference<>(model);
        cache.visibleMeshes = toWeakArray(meshes);
        cache.lastTopologyMutationEpoch = 10L;
        cache.lastLocalMeshEpoch = 20L;

        // 500 steady-state drag frames: O(1) epoch hit every frame, zero Tier-2 scans.
        for (int frame = 0; frame < 500; frame++) {
            assertTrue(
                    coordinator.validateTopologyGate(cache, model, meshes, topologyEpoch.get(), localMeshEpoch.get()),
                    "steady-state drag frame " + frame + " should pass Tier-1/epoch gate");
        }
        assertEquals(500L, coordinator.topologyEpochHits.sum());
        assertEquals(0L, coordinator.topologyFullValidationFallbacks.sum());

        // Any topologyMutationEpoch increment invalidates immediately in O(1) without calling Tier-2 scan.
        topologyEpoch.incrementAndGet();
        assertFalse(coordinator.validateTopologyGate(cache, model, meshes, topologyEpoch.get(), localMeshEpoch.get()));
        assertEquals(500L, coordinator.topologyEpochHits.sum());
        assertEquals(1L, coordinator.topologyFullValidationFallbacks.sum());

        // After native rebuild updates cache.lastTopologyMutationEpoch, steady-state O(1) resumes.
        cache.lastTopologyMutationEpoch = topologyEpoch.get();
        assertTrue(coordinator.validateTopologyGate(cache, model, meshes, topologyEpoch.get(), localMeshEpoch.get()));
        assertEquals(501L, coordinator.topologyEpochHits.sum());

        // A localMeshEpoch change triggers Tier-2 full validation fallback (fails closed when visibleMeshes
        // mismatches).
        localMeshEpoch.incrementAndGet();
        final List<Object> mutatedMeshes = List.of();
        assertFalse(coordinator.validateTopologyGate(
                cache, model, mutatedMeshes, topologyEpoch.get(), localMeshEpoch.get()));
        assertEquals(2L, coordinator.topologyFullValidationFallbacks.sum());

        // Degraded mode: hooks unready falls back to Tier-2 validation without throwing.
        cache.lastLocalMeshEpoch = localMeshEpoch.get();
        hooksReady.set(false);
        assertFalse(coordinator.validateTopologyGate(
                cache, model, mutatedMeshes, topologyEpoch.get(), localMeshEpoch.get()));
        assertEquals(3L, coordinator.topologyFullValidationFallbacks.sum());

        // Readiness supplier throwing an exception fails closed to Tier-2 without propagating.
        final EditSubtreeCoordinator throwingReadyCoordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                localMeshEpoch,
                new AtomicLong(),
                topologyEpoch,
                new ThreadLocal<>(),
                () -> {
                    throw new IllegalStateException("simulated readiness probe failure");
                });
        assertFalse(throwingReadyCoordinator.isTopologyEpochGatingReady());
        assertFalse(throwingReadyCoordinator.validateTopologyGate(
                cache, model, mutatedMeshes, topologyEpoch.get(), localMeshEpoch.get()));
        assertEquals(1L, throwingReadyCoordinator.topologyFullValidationFallbacks.sum());
    }

    @Test
    void wovenTopologyMutationAdaptersIncrementTopologyEpochAndIgnoreSteadyDragTicks() throws Exception {
        final AtomicBoolean activeFlag = new AtomicBoolean(true);
        final AtomicLong topologyEpoch = new AtomicLong();
        final AtomicLong localMeshEpoch = new AtomicLong();
        final AtomicLong meshKeyformEpoch = new AtomicLong();
        final Map<Object, Object> props = System.getProperties();
        final Object prevActive = props.put(WarpDeformEditBridge.ACTIVE_PROPERTY, activeFlag);
        final Object prevTopo = props.put(EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, topologyEpoch);
        final Object prevLocal = props.put(EditSubtreeBridge.LOCAL_MESH_EPOCH_PROPERTY, localMeshEpoch);
        final Object prevKeyform = props.put(EditSubtreeBridge.MESH_KEYFORM_EPOCH_PROPERTY, meshKeyformEpoch);
        try {
            final Map<String, byte[]> wovenClasses = new LinkedHashMap<>();

            // Minimal GEntity and CArtMeshForm stubs referenced by ACForm bytecode
            wovenClasses.put(
                    WarpDeformEditTarget.GENTITY_OWNER,
                    emitStubClass(WarpDeformEditTarget.GENTITY_OWNER, "java/lang/Object", List.of()));
            wovenClasses.put(
                    WarpDeformEditTarget.CART_MESH_FORM_OWNER,
                    emitStubClass(
                            WarpDeformEditTarget.CART_MESH_FORM_OWNER, WarpDeformEditTarget.ACFORM_OWNER, List.of()));

            // 1. ACForm + CPartForm + DummyOtherForm (tests instanceof CPartForm dispatch on ACForm)
            final Map<String, MethodAdapterFactory> acFormAdapters = new LinkedHashMap<>();
            acFormAdapters.put(
                    WarpDeformEditTarget.SET_UPDATED_METHOD + WarpDeformEditTarget.SET_UPDATED_DESCRIPTOR,
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.acFormMutationAdapter(mv, v, false));
            acFormAdapters.put(
                    WarpDeformEditTarget.REINIT_METHOD + "()V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.acFormMutationAdapter(mv, v, true));
            wovenClasses.put(WarpDeformEditTarget.ACFORM_OWNER, weave(emitAcFormStub(), acFormAdapters));

            final Map<String, MethodAdapterFactory> partFormAdapters = new LinkedHashMap<>();
            partFormAdapters.put(
                    "setDrawOrder(I)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.epochIncrementEntryAdapter(
                            mv, v, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false));
            partFormAdapters.put(
                    "set_drawOrder(F)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.epochIncrementEntryAdapter(
                            mv, v, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false));
            partFormAdapters.put(
                    "reinit()V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.epochIncrementEntryAdapter(
                            mv, v, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false));
            wovenClasses.put(
                    WarpDeformEditTarget.PART_FORM_OWNER,
                    weave(
                            emitStubClass(
                                    WarpDeformEditTarget.PART_FORM_OWNER,
                                    WarpDeformEditTarget.ACFORM_OWNER,
                                    List.of(
                                            new MethodSpec("setDrawOrder", "(I)V"),
                                            new MethodSpec("set_drawOrder", "(F)V"),
                                            new MethodSpec("reinit", "()V"))),
                            partFormAdapters));

            wovenClasses.put(
                    WarpDeformEditTarget.GLUE_FORM_OWNER,
                    emitStubClass(WarpDeformEditTarget.GLUE_FORM_OWNER, WarpDeformEditTarget.ACFORM_OWNER, List.of()));

            final String otherFormOwner = "com/live2d/cubism/doc/model/DummyOtherForm";
            wovenClasses.put(
                    otherFormOwner, emitStubClass(otherFormOwner, WarpDeformEditTarget.ACFORM_OWNER, List.of()));

            // 2. ACParameterControllableSource (must bump BOTH localMeshEpoch and topologyMutationEpoch)
            final Map<String, MethodAdapterFactory> controllableAdapters = new LinkedHashMap<>();
            controllableAdapters.put(
                    "setVisible(Z)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localMeshEpochEntryAdapter(
                            mv, v, false, false, false, true));
            controllableAdapters.put(
                    "internal_setVisibilityAndLockInHierarchy$cubism(ZZ)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localMeshEpochEntryAdapter(
                            mv, v, false, false, false, true));
            controllableAdapters.put(
                    "setParentGuid(Ljava/lang/Object;)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localMeshEpochEntryAdapter(
                            mv, v, false, false, false, true));
            controllableAdapters.put(
                    "internal_setParent(Ljava/lang/Object;)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localMeshEpochEntryAdapter(
                            mv, v, false, false, false, true));
            wovenClasses.put(
                    WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER,
                    weave(
                            emitStubClass(
                                    WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER,
                                    "java/lang/Object",
                                    List.of(
                                            new MethodSpec("setVisible", "(Z)V"),
                                            new MethodSpec("internal_setVisibilityAndLockInHierarchy$cubism", "(ZZ)V"),
                                            new MethodSpec("setParentGuid", "(Ljava/lang/Object;)V"),
                                            new MethodSpec("internal_setParent", "(Ljava/lang/Object;)V"))),
                            controllableAdapters));

            // 3. ACDeformerSource (setTargetDeformerGuid & reinit bump topologyEpoch; setUpdatedFlag must NOT!)
            final Map<String, MethodAdapterFactory> deformerSrcAdapters = new LinkedHashMap<>();
            deformerSrcAdapters.put(
                    "setUpdatedFlag()V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.deformerSourceMutationAdapter(mv, v, false));
            deformerSrcAdapters.put(
                    "setTargetDeformerGuid(Ljava/lang/Object;)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.epochIncrementEntryAdapter(
                            mv, v, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false));
            deformerSrcAdapters.put(
                    "reinit()V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.deformerSourceMutationAdapter(mv, v, true));
            wovenClasses.put(
                    WarpDeformEditTarget.AC_DEFORMER_SOURCE_OWNER,
                    weave(
                            emitStubClass(
                                    WarpDeformEditTarget.AC_DEFORMER_SOURCE_OWNER,
                                    "java/lang/Object",
                                    List.of(
                                            new MethodSpec("setUpdatedFlag", "()V"),
                                            new MethodSpec("setTargetDeformerGuid", "(Ljava/lang/Object;)V"),
                                            new MethodSpec("reinit", "()V"))),
                            deformerSrcAdapters));

            // 4. Pure topology hook owners
            final Map<String, List<MethodSpec>> pureTopologyClasses = new LinkedHashMap<>();
            pureTopologyClasses.put(
                    WarpDeformEditTarget.MODEL_OWNER,
                    List.of(
                            new MethodSpec("reinitModelInstance", "()V"),
                            new MethodSpec("updateDictionaries", "()V"),
                            new MethodSpec("set_source", "(Ljava/lang/Object;)V"),
                            new MethodSpec("dispose", "()V")));
            pureTopologyClasses.put(
                    WarpDeformEditTarget.MODEL_SOURCE_OWNER,
                    List.of(
                            new MethodSpec("addParameterControllableSource", "(Ljava/lang/Object;)V"),
                            new MethodSpec("removeParameterControllableSource", "(Ljava/lang/Object;)V"),
                            new MethodSpec("updateModelInstances", "()V"),
                            new MethodSpec("updateVisibleAndLockHierarchy", "()V"),
                            new MethodSpec("reinit", "()V")));
            pureTopologyClasses.put(
                    WarpDeformEditTarget.PART_OWNER,
                    List.of(
                            new MethodSpec("setVisible", "(Z)V"),
                            new MethodSpec("setInterpolatedForm", "(Ljava/lang/Object;)V"),
                            new MethodSpec("reinit", "()V")));
            pureTopologyClasses.put(
                    WarpDeformEditTarget.PART_SOURCE_OWNER,
                    List.of(
                            new MethodSpec("addChild", "(Ljava/lang/Object;I)V"),
                            new MethodSpec("removeChild", "(Ljava/lang/Object;)V"),
                            new MethodSpec("removeChildAt", "(I)V"),
                            new MethodSpec("removeAllChildren", "()V"),
                            new MethodSpec("setVisibleAndLockInHierarchy", "(ZZ)V"),
                            new MethodSpec("reinit", "()V")));
            pureTopologyClasses.put(
                    WarpDeformEditTarget.AC_DRAWABLE_SOURCE_OWNER,
                    List.of(
                            new MethodSpec("setTargetDeformerGuid", "(Ljava/lang/Object;)V"),
                            new MethodSpec("reinit", "()V")));
            pureTopologyClasses.put(
                    WarpDeformEditTarget.GLUE_SOURCE_OWNER,
                    List.of(
                            new MethodSpec("setTargetArtMeshA_guid", "(Ljava/lang/Object;)V"),
                            new MethodSpec("setTargetArtMeshB_guid", "(Ljava/lang/Object;)V"),
                            new MethodSpec("reinit", "()V")));
            for (final String setOwner : List.of(
                    WarpDeformEditTarget.DRAWABLE_SOURCE_SET_OWNER,
                    WarpDeformEditTarget.DEFORMER_SOURCE_SET_OWNER,
                    WarpDeformEditTarget.AFFECTER_SOURCE_SET_OWNER,
                    WarpDeformEditTarget.PART_SOURCE_SET_OWNER,
                    WarpDeformEditTarget.ALIAS_SOURCE_SET_OWNER)) {
                pureTopologyClasses.put(
                        setOwner,
                        List.of(
                                new MethodSpec("add", "(Ljava/lang/Object;I)V"),
                                new MethodSpec("remove", "(Ljava/lang/Object;)V"),
                                new MethodSpec("removeAt", "(I)V"),
                                new MethodSpec("clear", "()V"),
                                new MethodSpec("reinit", "()V")));
            }
            for (final Map.Entry<String, List<MethodSpec>> entry : pureTopologyClasses.entrySet()) {
                final Map<String, MethodAdapterFactory> factories = new LinkedHashMap<>();
                for (final MethodSpec spec : entry.getValue()) {
                    factories.put(
                            spec.name() + spec.desc(),
                            (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.epochIncrementEntryAdapter(
                                    mv, v, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false));
                }
                wovenClasses.put(
                        entry.getKey(),
                        weave(emitStubClass(entry.getKey(), "java/lang/Object", entry.getValue()), factories));
            }

            final ByteArrayClassLoader loader = new ByteArrayClassLoader(wovenClasses);
            final Object gEntity = loader.loadClass(WarpDeformEditTarget.GENTITY_OWNER.replace('/', '.'))
                    .getDeclaredConstructor()
                    .newInstance();

            // Verify CPartForm via ACForm (both keyform [_instance==null] and runtime [_instance!=null]) bumps
            // topologyEpoch, while DummyOtherForm via ACForm does NOT bump topologyEpoch.
            final Class<?> partFormClass = loader.loadClass(WarpDeformEditTarget.PART_FORM_OWNER.replace('/', '.'));
            final Object partForm = partFormClass.getDeclaredConstructor().newInstance();
            final Method setInstance = partFormClass.getMethod("setRuntimeInstance", Object.class);
            final Method setUpdated = partFormClass.getMethod("setUpdated");

            long expectedTopo = 0L;
            setInstance.invoke(partForm, gEntity);
            setUpdated.invoke(partForm);
            assertEquals(++expectedTopo, topologyEpoch.get(), "CPartForm runtime setUpdated must bump topologyEpoch");
            setInstance.invoke(partForm, new Object[] {null});
            setUpdated.invoke(partForm);
            assertEquals(++expectedTopo, topologyEpoch.get(), "CPartForm keyform setUpdated must bump topologyEpoch");
            partFormClass.getMethod("setDrawOrder", int.class).invoke(partForm, 500);
            assertEquals(++expectedTopo, topologyEpoch.get(), "CPartForm.setDrawOrder must bump topologyEpoch");
            partFormClass.getMethod("set_drawOrder", float.class).invoke(partForm, 501.0f);
            assertEquals(++expectedTopo, topologyEpoch.get(), "CPartForm.set_drawOrder must bump topologyEpoch");
            partFormClass.getMethod("reinit").invoke(partForm);
            assertEquals(++expectedTopo, topologyEpoch.get(), "CPartForm.reinit must bump topologyEpoch");

            final Class<?> otherFormClass = loader.loadClass(otherFormOwner.replace('/', '.'));
            final Object otherForm = otherFormClass.getDeclaredConstructor().newInstance();
            otherFormClass.getMethod("setRuntimeInstance", Object.class).invoke(otherForm, gEntity);
            otherFormClass.getMethod("setUpdated").invoke(otherForm);
            otherFormClass.getMethod("setRuntimeInstance", Object.class).invoke(otherForm, new Object[] {null});
            otherFormClass.getMethod("setUpdated").invoke(otherForm);
            assertEquals(
                    expectedTopo,
                    topologyEpoch.get(),
                    "non-CPartForm ACForm.setUpdated must NOT spuriously bump topologyEpoch");

            // Verify ACParameterControllableSource bumps BOTH localMeshEpoch and topologyEpoch.
            final Class<?> controllableClass =
                    loader.loadClass(WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER.replace('/', '.'));
            final Object controllable =
                    controllableClass.getDeclaredConstructor().newInstance();
            long expectedLocal = localMeshEpoch.get();
            controllableClass.getMethod("setVisible", boolean.class).invoke(controllable, false);
            assertEquals(++expectedTopo, topologyEpoch.get());
            assertEquals(++expectedLocal, localMeshEpoch.get());
            controllableClass
                    .getMethod("internal_setVisibilityAndLockInHierarchy$cubism", boolean.class, boolean.class)
                    .invoke(controllable, false, false);
            assertEquals(++expectedTopo, topologyEpoch.get());
            assertEquals(++expectedLocal, localMeshEpoch.get());
            controllableClass.getMethod("setParentGuid", Object.class).invoke(controllable, new Object());
            assertEquals(++expectedTopo, topologyEpoch.get());
            assertEquals(++expectedLocal, localMeshEpoch.get());
            controllableClass.getMethod("internal_setParent", Object.class).invoke(controllable, new Object());
            assertEquals(++expectedTopo, topologyEpoch.get());
            assertEquals(++expectedLocal, localMeshEpoch.get());

            // Verify ACDeformerSource: setUpdatedFlag must NOT bump topologyEpoch,
            // while setTargetDeformerGuid and reinit MUST bump topologyEpoch.
            final Class<?> defSrcClass =
                    loader.loadClass(WarpDeformEditTarget.AC_DEFORMER_SOURCE_OWNER.replace('/', '.'));
            final Object defSrc = defSrcClass.getDeclaredConstructor().newInstance();
            defSrcClass.getMethod("setUpdatedFlag").invoke(defSrc);
            assertEquals(
                    expectedTopo,
                    topologyEpoch.get(),
                    "ACDeformerSource.setUpdatedFlag fires on every drag tick and must NOT bump topologyEpoch");
            defSrcClass.getMethod("setTargetDeformerGuid", Object.class).invoke(defSrc, new Object());
            assertEquals(++expectedTopo, topologyEpoch.get());
            defSrcClass.getMethod("reinit").invoke(defSrc);
            assertEquals(++expectedTopo, topologyEpoch.get());

            // Verify every pure topology hook class & method bumps topologyEpoch.
            for (final Map.Entry<String, List<MethodSpec>> entry : pureTopologyClasses.entrySet()) {
                final Class<?> cls = loader.loadClass(entry.getKey().replace('/', '.'));
                final Object instance = cls.getDeclaredConstructor().newInstance();
                for (final MethodSpec spec : entry.getValue()) {
                    invokeWithDummyArgs(cls, instance, spec);
                    assertEquals(
                            ++expectedTopo,
                            topologyEpoch.get(),
                            entry.getKey() + "." + spec.name() + spec.desc() + " must bump topologyEpoch");
                }
            }
        } finally {
            restoreProp(props, WarpDeformEditBridge.ACTIVE_PROPERTY, prevActive);
            restoreProp(props, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, prevTopo);
            restoreProp(props, EditSubtreeBridge.LOCAL_MESH_EPOCH_PROPERTY, prevLocal);
            restoreProp(props, EditSubtreeBridge.MESH_KEYFORM_EPOCH_PROPERTY, prevKeyform);
        }
    }

    private static void invokeWithDummyArgs(final Class<?> cls, final Object instance, final MethodSpec spec)
            throws Exception {
        final Type[] argTypes = Type.getArgumentTypes(spec.desc());
        final Class<?>[] paramClasses = new Class<?>[argTypes.length];
        final Object[] args = new Object[argTypes.length];
        for (int i = 0; i < argTypes.length; i++) {
            switch (argTypes[i].getSort()) {
                case Type.BOOLEAN -> {
                    paramClasses[i] = boolean.class;
                    args[i] = Boolean.FALSE;
                }
                case Type.INT -> {
                    paramClasses[i] = int.class;
                    args[i] = 0;
                }
                case Type.FLOAT -> {
                    paramClasses[i] = float.class;
                    args[i] = 0.0f;
                }
                default -> {
                    paramClasses[i] = Object.class;
                    args[i] = null;
                }
            }
        }
        cls.getMethod(spec.name(), paramClasses).invoke(instance, args);
    }

    private static void restoreProp(final Map<Object, Object> props, final String key, final Object previous) {
        if (previous == null) {
            props.remove(key);
        } else {
            props.put(key, previous);
        }
    }

    @SuppressWarnings("unchecked")
    private static WeakReference<Object>[] toWeakArray(final List<Object> items) {
        final WeakReference<Object>[] refs = new WeakReference[items.size()];
        for (int i = 0; i < items.size(); i++) {
            refs[i] = new WeakReference<>(items.get(i));
        }
        return refs;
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
            super(TopologyVisibilityEpochGatingTest.class.getClassLoader());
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
