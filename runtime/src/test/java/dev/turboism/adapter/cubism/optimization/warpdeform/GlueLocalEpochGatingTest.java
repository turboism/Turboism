package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditModelTopologyCache;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeWorkspace;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostOps;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.SubtreeParallelExecutor;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.EditSubtreeEpochAndKeyformWeaversTestBridge;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Tests for Glue local epoch gating, {@code deformerChildMeshes} adjacency, and {@code FrameWorkspace}
 * generational stamp buffers in {@code WARP_DEFORM_EDIT_ACCELERATION}.
 */
final class GlueLocalEpochGatingTest {

    private static final Set<String> GLUE_EPOCH_OWNERS = Set.of(
            WarpDeformEditTarget.GLUE_OWNER,
            WarpDeformEditTarget.GLUE_SOURCE_OWNER,
            WarpDeformEditTarget.GLUE_FORM_OWNER);

    @Test
    void targetTableMapsAllGlueEpochHookOwnersAcrossAllReviewedVersions() {
        final List<WarpDeformEditTarget> all = WarpDeformEditTarget.all();
        assertFalse(all.isEmpty(), "expected reviewed WarpDeformEditTarget entries");

        for (final WarpDeformEditTarget target : all) {
            final Set<String> classes = Set.copyOf(target.targetClasses());
            for (final String owner : GLUE_EPOCH_OWNERS) {
                assertTrue(
                        classes.contains(owner),
                        "Cubism " + target.version() + " missing glue epoch hook owner " + owner);
                assertTrue(WarpDeformEditTarget.isGlueEpochHookOwner(owner));
            }
        }
        assertFalse(WarpDeformEditTarget.isGlueEpochHookOwner(WarpDeformEditTarget.ART_MESH_OWNER));
        assertFalse(WarpDeformEditTarget.isGlueEpochHookOwner(WarpDeformEditTarget.WARP_DEFORMER_OWNER));
    }

    @Test
    void bridgePublishesAndCleansUpLocalGlueEpochPropertyAndReportsStats() throws Exception {
        final AtomicLong localGlueEpoch = new AtomicLong();
        final AtomicBoolean glueHooksReady = new AtomicBoolean(true);
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                localGlueEpoch,
                new ThreadLocal<>(),
                () -> false,
                () -> false,
                glueHooksReady::get);
        final EditSubtreeBridge bridge = new EditSubtreeBridge(coordinator);

        assertNull(System.getProperties().get(EditSubtreeBridge.LOCAL_GLUE_EPOCH_PROPERTY));
        bridge.install();
        try {
            final Object published = System.getProperties().get(EditSubtreeBridge.LOCAL_GLUE_EPOCH_PROPERTY);
            assertNotNull(published, "localGlueEpoch must be published to System properties on install");
            assertTrue(published instanceof AtomicLong);
            assertEquals(1L, ((AtomicLong) published).incrementAndGet());

            coordinator.glueEpochFastPathHits.add(17L);
            coordinator.glueFullScanFallbacks.add(2L);
            final Map<String, Long> snap = bridge.snapshot();
            assertEquals(17L, snap.get("glueEpochFastPathHits"));
            assertEquals(2L, snap.get("glueFullScanFallbacks"));
        } finally {
            bridge.close();
        }
        assertNull(System.getProperties().get(EditSubtreeBridge.LOCAL_GLUE_EPOCH_PROPERTY));
    }

    @Test
    void wovenGlueEpochAdaptersHonorActiveFlagAndFastTransformSuppression() throws Exception {
        final AtomicBoolean activeFlag = new AtomicBoolean(true);
        final AtomicLong localDeformerEpoch = new AtomicLong();
        final AtomicLong localGlueEpoch = new AtomicLong();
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
        final Object prevGlueEpoch = props.put(EditSubtreeBridge.LOCAL_GLUE_EPOCH_PROPERTY, localGlueEpoch);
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

            // 2. CGlueForm (setIntensity, blend, interpolate, reinit -> guarded by fastMeshTransformThread)
            final Map<String, MethodAdapterFactory> glueFormAdapters = new LinkedHashMap<>();
            glueFormAdapters.put(
                    "setIntensity(F)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            glueFormAdapters.put(
                    "blend(Ljava/lang/Object;F)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            glueFormAdapters.put(
                    "interpolate(Ljava/lang/Object;Ljava/util/List;)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            glueFormAdapters.put(
                    "reinit(Ljava/lang/Object;Ljava/lang/Object;)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            wovenClasses.put(
                    WarpDeformEditTarget.GLUE_FORM_OWNER,
                    weave(
                            emitStubClass(
                                    WarpDeformEditTarget.GLUE_FORM_OWNER,
                                    WarpDeformEditTarget.ACFORM_OWNER,
                                    List.of(
                                            new MethodSpec("setIntensity", "(F)V"),
                                            new MethodSpec("blend", "(Ljava/lang/Object;F)V"),
                                            new MethodSpec("interpolate", "(Ljava/lang/Object;Ljava/util/List;)V"),
                                            new MethodSpec("reinit", "(Ljava/lang/Object;Ljava/lang/Object;)V"))),
                            glueFormAdapters));

            // 3. ACParameterControllable (recover -> unguarded, bumps both deformer & glue epochs)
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
                                                    mv, v, false, true))));

            // 4. CGlue (setAnimatedForm/setLocalAnimatedForm unguarded; setInterpolatedForm/setTargetArtMesh* guarded)
            final Map<String, MethodAdapterFactory> glueAdapters = new LinkedHashMap<>();
            glueAdapters.put(
                    "setAnimatedForm(Ljava/lang/Object;)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(
                            mv, v, false, false));
            glueAdapters.put(
                    "setLocalAnimatedForm(Ljava/lang/Object;)V",
                    (mv, v) -> EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(
                            mv, v, false, false));
            glueAdapters.put(
                    "setInterpolatedForm(Ljava/lang/Object;)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            glueAdapters.put(
                    "setTargetArtMeshA(Ljava/lang/Object;)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            glueAdapters.put(
                    "setTargetArtMeshB(Ljava/lang/Object;)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            wovenClasses.put(
                    WarpDeformEditTarget.GLUE_OWNER,
                    weave(
                            emitStubClass(
                                    WarpDeformEditTarget.GLUE_OWNER,
                                    "java/lang/Object",
                                    List.of(
                                            new MethodSpec("setAnimatedForm", "(Ljava/lang/Object;)V"),
                                            new MethodSpec("setLocalAnimatedForm", "(Ljava/lang/Object;)V"),
                                            new MethodSpec("setInterpolatedForm", "(Ljava/lang/Object;)V"),
                                            new MethodSpec("setTargetArtMeshA", "(Ljava/lang/Object;)V"),
                                            new MethodSpec("setTargetArtMeshB", "(Ljava/lang/Object;)V"))),
                            glueAdapters));

            // 5. CGlueSource (topology-overlap methods bump BOTH topologyEpoch & localGlueEpoch;
            //    data mutators bump localGlueEpoch)
            final Map<String, MethodAdapterFactory> glueSrcAdapters = new LinkedHashMap<>();
            glueSrcAdapters.put(
                    "setTargetArtMeshA_guid(Ljava/lang/Object;)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, false, true));
            glueSrcAdapters.put(
                    "setTargetArtMeshB_guid(Ljava/lang/Object;)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, false, true));
            glueSrcAdapters.put(
                    "reinit()V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, false, true));
            glueSrcAdapters.put(
                    "setWeights([F)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            glueSrcAdapters.put(
                    "setBindVertexUids([J)V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            glueSrcAdapters.put(
                    "setUpdated()V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            glueSrcAdapters.put(
                    "resetAffects()V",
                    (mv, v) ->
                            EditSubtreeEpochAndKeyformWeaversTestBridge.localGlueEpochEntryAdapter(mv, v, true, false));
            wovenClasses.put(
                    WarpDeformEditTarget.GLUE_SOURCE_OWNER,
                    weave(
                            emitStubClass(
                                    WarpDeformEditTarget.GLUE_SOURCE_OWNER,
                                    "java/lang/Object",
                                    List.of(
                                            new MethodSpec("setTargetArtMeshA_guid", "(Ljava/lang/Object;)V"),
                                            new MethodSpec("setTargetArtMeshB_guid", "(Ljava/lang/Object;)V"),
                                            new MethodSpec("reinit", "()V"),
                                            new MethodSpec("setWeights", "([F)V"),
                                            new MethodSpec("setBindVertexUids", "([J)V"),
                                            new MethodSpec("setUpdated", "()V"),
                                            new MethodSpec("resetAffects", "()V"))),
                            glueSrcAdapters));

            final ByteArrayClassLoader loader = new ByteArrayClassLoader(wovenClasses);
            final Object gEntity = loader.loadClass(WarpDeformEditTarget.GENTITY_OWNER.replace('/', '.'))
                    .getDeclaredConstructor()
                    .newInstance();

            // ACForm on CGlueForm: both runtime (_instance != null) and keyform (_instance == null) bump localGlueEpoch
            final Class<?> glueFormClass = loader.loadClass(WarpDeformEditTarget.GLUE_FORM_OWNER.replace('/', '.'));
            final Object glueForm = glueFormClass.getDeclaredConstructor().newInstance();
            final Method setInstance = glueFormClass.getMethod("setRuntimeInstance", Object.class);
            final Method setUpdated = glueFormClass.getMethod("setUpdated");
            final Method reinit = glueFormClass.getMethod("reinit");

            long expectedGlue = 0L;
            long expectedTopo = 0L;

            setInstance.invoke(glueForm, gEntity);
            setUpdated.invoke(glueForm);
            assertEquals(++expectedGlue, localGlueEpoch.get(), "CGlueForm runtime setUpdated must bump localGlueEpoch");
            reinit.invoke(glueForm);
            assertEquals(++expectedGlue, localGlueEpoch.get(), "CGlueForm runtime reinit must bump localGlueEpoch");

            setInstance.invoke(glueForm, new Object[] {null});
            setUpdated.invoke(glueForm);
            assertEquals(++expectedGlue, localGlueEpoch.get(), "CGlueForm keyform setUpdated must bump localGlueEpoch");
            reinit.invoke(glueForm);
            assertEquals(++expectedGlue, localGlueEpoch.get(), "CGlueForm keyform reinit must bump localGlueEpoch");

            // CGlueForm direct mutators
            glueFormClass.getMethod("setIntensity", float.class).invoke(glueForm, 0.5f);
            assertEquals(++expectedGlue, localGlueEpoch.get(), "CGlueForm.setIntensity must bump localGlueEpoch");
            glueFormClass.getMethod("blend", Object.class, float.class).invoke(glueForm, glueForm, 0.5f);
            assertEquals(++expectedGlue, localGlueEpoch.get(), "CGlueForm.blend must bump localGlueEpoch");
            glueFormClass.getMethod("interpolate", Object.class, List.class).invoke(glueForm, null, List.of());
            assertEquals(++expectedGlue, localGlueEpoch.get(), "CGlueForm.interpolate must bump localGlueEpoch");
            glueFormClass.getMethod("reinit", Object.class, Object.class).invoke(glueForm, glueForm, null);
            assertEquals(
                    ++expectedGlue, localGlueEpoch.get(), "CGlueForm.reinit(ICopyable, a) must bump localGlueEpoch");

            // Non-glue forms (CWarpDeformerForm) must NOT bump localGlueEpoch
            final Class<?> warpFormClass = loader.loadClass(WarpDeformEditTarget.WARP_FORM_OWNER.replace('/', '.'));
            final Object warpForm = warpFormClass.getDeclaredConstructor().newInstance();
            warpFormClass.getMethod("setRuntimeInstance", Object.class).invoke(warpForm, gEntity);
            warpFormClass.getMethod("setUpdated").invoke(warpForm);
            assertEquals(expectedGlue, localGlueEpoch.get(), "CWarpDeformerForm must not bump localGlueEpoch");

            // CGlue hooks
            final Class<?> glueClass = loader.loadClass(WarpDeformEditTarget.GLUE_OWNER.replace('/', '.'));
            final Object glue = glueClass.getDeclaredConstructor().newInstance();
            glueClass.getMethod("setAnimatedForm", Object.class).invoke(glue, (Object) null);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            glueClass.getMethod("setLocalAnimatedForm", Object.class).invoke(glue, (Object) null);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            glueClass.getMethod("setInterpolatedForm", Object.class).invoke(glue, (Object) null);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            glueClass.getMethod("setTargetArtMeshA", Object.class).invoke(glue, (Object) null);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            glueClass.getMethod("setTargetArtMeshB", Object.class).invoke(glue, (Object) null);
            assertEquals(++expectedGlue, localGlueEpoch.get());

            // CGlueSource hooks (topology-overlap bumps BOTH topologyEpoch & localGlueEpoch)
            final Class<?> glueSrcClass = loader.loadClass(WarpDeformEditTarget.GLUE_SOURCE_OWNER.replace('/', '.'));
            final Object glueSrc = glueSrcClass.getDeclaredConstructor().newInstance();
            glueSrcClass.getMethod("setTargetArtMeshA_guid", Object.class).invoke(glueSrc, (Object) null);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            assertEquals(++expectedTopo, topologyEpoch.get());
            glueSrcClass.getMethod("setTargetArtMeshB_guid", Object.class).invoke(glueSrc, (Object) null);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            assertEquals(++expectedTopo, topologyEpoch.get());
            glueSrcClass.getMethod("reinit").invoke(glueSrc);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            assertEquals(++expectedTopo, topologyEpoch.get());
            glueSrcClass.getMethod("setWeights", float[].class).invoke(glueSrc, (Object) new float[0]);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            assertEquals(expectedTopo, topologyEpoch.get());
            glueSrcClass.getMethod("setBindVertexUids", long[].class).invoke(glueSrc, (Object) new long[0]);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            glueSrcClass.getMethod("setUpdated").invoke(glueSrc);
            assertEquals(++expectedGlue, localGlueEpoch.get());
            glueSrcClass.getMethod("resetAffects").invoke(glueSrc);
            assertEquals(++expectedGlue, localGlueEpoch.get());

            // ACParameterControllable.recover bumps BOTH localDeformerEpoch and localGlueEpoch
            final Class<?> controllableClass =
                    loader.loadClass(WarpDeformEditTarget.AC_PARAMETER_CONTROLLABLE_OWNER.replace('/', '.'));
            final Object controllable =
                    controllableClass.getDeclaredConstructor().newInstance();
            final long defBeforeRecover = localDeformerEpoch.get();
            controllableClass.getMethod("recover").invoke(controllable);
            assertEquals(defBeforeRecover + 1L, localDeformerEpoch.get());
            assertEquals(++expectedGlue, localGlueEpoch.get());

            // Suppression on fastMeshTransformThread: guarded hooks suppressed; unguarded hooks still fire
            fastTransformFlag.set(Boolean.TRUE);
            try {
                setInstance.invoke(glueForm, gEntity);
                setUpdated.invoke(glueForm);
                glueFormClass.getMethod("setIntensity", float.class).invoke(glueForm, 0.25f);
                glueFormClass.getMethod("blend", Object.class, float.class).invoke(glueForm, glueForm, 0.25f);
                glueFormClass.getMethod("interpolate", Object.class, List.class).invoke(glueForm, null, List.of());
                glueClass.getMethod("setInterpolatedForm", Object.class).invoke(glue, (Object) null);
                glueSrcClass.getMethod("setWeights", float[].class).invoke(glueSrc, (Object) new float[0]);
                assertEquals(
                        expectedGlue,
                        localGlueEpoch.get(),
                        "guarded glue hooks must suppress self-triggers on fastMeshTransformThread");

                // Unguarded hooks still bump even on fastMeshTransformThread
                glueClass.getMethod("setAnimatedForm", Object.class).invoke(glue, (Object) null);
                assertEquals(++expectedGlue, localGlueEpoch.get());
                glueClass.getMethod("setLocalAnimatedForm", Object.class).invoke(glue, (Object) null);
                assertEquals(++expectedGlue, localGlueEpoch.get());
                controllableClass.getMethod("recover").invoke(controllable);
                assertEquals(++expectedGlue, localGlueEpoch.get());
            } finally {
                fastTransformFlag.remove();
            }

            // Inactive bridge suppresses ALL hooks
            activeFlag.set(false);
            setUpdated.invoke(glueForm);
            glueFormClass.getMethod("setIntensity", float.class).invoke(glueForm, 0.1f);
            glueClass.getMethod("setAnimatedForm", Object.class).invoke(glue, (Object) null);
            glueSrcClass.getMethod("setUpdated").invoke(glueSrc);
            controllableClass.getMethod("recover").invoke(controllable);
            assertEquals(expectedGlue, localGlueEpoch.get(), "inactive bridge must suppress all glue epoch hooks");
        } finally {
            restoreProperty(props, WarpDeformEditBridge.ACTIVE_PROPERTY, prevActive);
            restoreProperty(props, EditSubtreeBridge.LOCAL_DEFORMER_EPOCH_PROPERTY, prevDefEpoch);
            restoreProperty(props, EditSubtreeBridge.LOCAL_GLUE_EPOCH_PROPERTY, prevGlueEpoch);
            restoreProperty(props, EditSubtreeBridge.LOCAL_MESH_EPOCH_PROPERTY, prevLocalMesh);
            restoreProperty(props, EditSubtreeBridge.MESH_KEYFORM_EPOCH_PROPERTY, prevMeshKf);
            restoreProperty(props, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, prevTopo);
            restoreProperty(props, EditSubtreeBridge.FAST_MESH_TRANSFORM_THREAD_PROPERTY, prevFastThread);
            restoreProperty(props, EditSubtreeBridge.DEFORMER_MUTATION_PROPERTY, prevDefMut);
        }
    }

    @Test
    void computeDirtyGlueClosureFastPathPrunesUntouchedGluesAndExpandsConnectedComponents() throws Throwable {
        final int nMesh = 64;
        final int nAff = 32;
        final AtomicInteger isGlueDirtyCalls = new AtomicInteger();
        final boolean[] glueOwnDirty = new boolean[nAff];

        final EditModelTopologyCache cache = new EditModelTopologyCache();
        cache.visibleMeshes = EditModelTopologyCache.newWeakArray(nMesh);
        cache.affecters = EditModelTopologyCache.newWeakArray(nAff);
        cache.glueMeshAVisibleIdx = new int[nAff];
        cache.glueMeshBVisibleIdx = new int[nAff];
        cache.meshGlueAdjacency = new int[nMesh][];
        cache.lastGlueCachedVer = new int[nAff];
        cache.lastGlueSourceVer = new int[nAff];
        cache.lastGlueIntensityBits = new int[nAff];
        cache.lastGlueWeights = new float[nAff][];
        cache.lastGlueBindUids = new long[nAff][];
        cache.lastGlueKeyformIntensityBits = new int[nAff][];
        cache.lastGlueMutationEpoch = 10L;
        cache.lastGridMutationEpoch = 20L;

        final Object[] glueObjs = new Object[nAff];
        final Object[] glueSources = new Object[nAff];
        final IdentityHashMap<Object, Integer> glueIdxByObj = new IdentityHashMap<>();
        final IdentityHashMap<Object, Integer> glueIdxBySrc = new IdentityHashMap<>();
        @SuppressWarnings("unchecked")
        final List<Integer>[] adj = new List[nMesh];
        for (int m = 0; m < nMesh; m++) {
            adj[m] = new ArrayList<>();
        }
        // Build a 2-hop chain on glues 0 & 1: mesh 0 --g0-- mesh 1 --g1-- mesh 2
        // Glue 2 connects visible mesh 3 to hidden mesh (-1)
        // Remaining glues 3..31 connect disjoint pairs (2*g, 2*g+1) wrapped into 4..63
        for (int g = 0; g < nAff; g++) {
            final Object gObj = new Object();
            final Object gSrc = new Object();
            glueObjs[g] = gObj;
            glueSources[g] = gSrc;
            glueIdxByObj.put(gObj, g);
            glueIdxBySrc.put(gSrc, g);
            cache.affecters[g] = new WeakReference<>(gObj);
            cache.glueIndicesBySource.put(gSrc, new int[] {g});
            cache.lastGlueWeights[g] = new float[0];
            cache.lastGlueBindUids[g] = new long[0];
            cache.lastGlueKeyformIntensityBits[g] = new int[0];
            final int a;
            final int b;
            if (g == 0) {
                a = 0;
                b = 1;
            } else if (g == 1) {
                a = 1;
                b = 2;
            } else if (g == 2) {
                a = 3;
                b = -1;
            } else {
                a = 4 + ((g - 3) * 2) % (nMesh - 4);
                b = 4 + ((g - 3) * 2 + 1) % (nMesh - 4);
            }
            cache.glueMeshAVisibleIdx[g] = a;
            cache.glueMeshBVisibleIdx[g] = b;
            if (a >= 0) {
                adj[a].add(g);
            }
            if (b >= 0) {
                adj[b].add(g);
            }
        }
        for (int m = 0; m < nMesh; m++) {
            cache.meshGlueAdjacency[m] =
                    adj[m].stream().mapToInt(Integer::intValue).toArray();
        }

        final HostOps countingAcc = (HostOps) Proxy.newProxyInstance(
                HostOps.class.getClassLoader(), new Class<?>[] {HostOps.class}, (proxy, method, args) -> {
                    final String name = method.getName();
                    if ("glueGetSource".equals(name)) {
                        isGlueDirtyCalls.incrementAndGet();
                        return glueSources[glueIdxByObj.get(args[0])];
                    }
                    if ("glueGetInterpolatedForm".equals(name)) {
                        return null;
                    }
                    if ("glueGetCachedEditVersion".equals(name)) {
                        final int g = glueIdxByObj.get(args[0]);
                        return glueOwnDirty[g] ? 1 : 0;
                    }
                    if ("glueSourceGetEditVersion".equals(name)) {
                        return 0;
                    }
                    if ("glueSourceGetWeights".equals(name)) {
                        return cache.lastGlueWeights[glueIdxBySrc.get(args[0])];
                    }
                    if ("glueSourceGetBindVertexUids".equals(name)) {
                        return cache.lastGlueBindUids[glueIdxBySrc.get(args[0])];
                    }
                    if ("sourceGetKeyforms".equals(name)) {
                        return List.of();
                    }
                    throw new UnsupportedOperationException("Unexpected HostOps call: " + name);
                });

        final AtomicBoolean glueHooksReady = new AtomicBoolean(true);
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(10L),
                new ThreadLocal<>(),
                () -> false,
                () -> false,
                glueHooksReady::get);

        final EditSubtreeWorkspace.FrameWorkspace ws = new EditSubtreeWorkspace.FrameWorkspace();
        final IdentityHashMap<Object, Boolean> activeEditSources = new IdentityHashMap<>();

        // 1. Fast path with mesh 0 dirty: must expand 2-hop chain {g0, g1} with ZERO isGlueDirty calls!
        int stamp = ws.beginFrame(0, nMesh, nAff);
        ws.markDirtyMesh(0, stamp);
        assertTrue(coordinator.computeDirtyGlueClosure(cache, activeEditSources, 10L, 20L, countingAcc, ws, stamp));
        assertEquals(0, isGlueDirtyCalls.get(), "fast path must never invoke isGlueDirty for unselected glues");
        assertEquals(1L, coordinator.glueEpochFastPathHits.sum());
        assertEquals(0L, coordinator.glueFullScanFallbacks.sum());
        assertEquals(2, ws.dirtyGlueCount);
        final int[] found1 = Arrays.copyOf(ws.dirtyGlueList, ws.dirtyGlueCount);
        Arrays.sort(found1);
        assertArrayEquals(new int[] {0, 1}, found1);

        // 2. Fast path with clean mesh unrelated to any glue chain: 0 dirty glues, 0 isGlueDirty calls
        stamp = ws.beginFrame(0, nMesh, nAff);
        assertFalse(coordinator.computeDirtyGlueClosure(cache, activeEditSources, 10L, 20L, countingAcc, ws, stamp));
        assertEquals(0, isGlueDirtyCalls.get());
        assertEquals(2L, coordinator.glueEpochFastPathHits.sum());

        // 3. Fast path with selected glue 5 dirty: checks ONLY glue 5 (1 isGlueDirty call)
        glueOwnDirty[5] = true;
        activeEditSources.put(glueSources[5], Boolean.TRUE);
        stamp = ws.beginFrame(0, nMesh, nAff);
        assertTrue(coordinator.computeDirtyGlueClosure(cache, activeEditSources, 10L, 20L, countingAcc, ws, stamp));
        assertEquals(1, isGlueDirtyCalls.get(), "fast path must only check glues in activeEditSources");
        assertEquals(1, ws.dirtyGlueCount);
        assertEquals(5, ws.dirtyGlueList[0]);
        activeEditSources.clear();
        glueOwnDirty[5] = false;
        isGlueDirtyCalls.set(0);

        // 4. Fast path with visible mesh 3 dirty (connected to hidden-endpoint glue 2): discovers glue 2
        stamp = ws.beginFrame(0, nMesh, nAff);
        ws.markDirtyMesh(3, stamp);
        assertTrue(coordinator.computeDirtyGlueClosure(cache, activeEditSources, 10L, 20L, countingAcc, ws, stamp));
        assertEquals(1, ws.dirtyGlueCount);
        assertEquals(2, ws.dirtyGlueList[0]);
        assertEquals(-1, cache.glueMeshBVisibleIdx[2]);

        // 5. Fallback when localGlueEpoch changes: full scan discovers unselected dirty glue 12
        glueOwnDirty[12] = true;
        stamp = ws.beginFrame(0, nMesh, nAff);
        assertTrue(coordinator.computeDirtyGlueClosure(cache, activeEditSources, 11L, 20L, countingAcc, ws, stamp));
        assertEquals(nAff, isGlueDirtyCalls.get(), "mutated localGlueEpoch must trigger full O(A) glue scan");
        assertEquals(1L, coordinator.glueFullScanFallbacks.sum());
        assertTrue(ws.dirtyGlueStamp[12] == stamp);
        isGlueDirtyCalls.set(0);

        // 6. Fallback when gridMutationEpoch changes
        stamp = ws.beginFrame(0, nMesh, nAff);
        assertTrue(coordinator.computeDirtyGlueClosure(cache, activeEditSources, 10L, 21L, countingAcc, ws, stamp));
        assertEquals(nAff, isGlueDirtyCalls.get(), "mutated gridMutationEpoch must trigger full O(A) glue scan");
        assertEquals(2L, coordinator.glueFullScanFallbacks.sum());
        isGlueDirtyCalls.set(0);

        // 7. Fallback when glueHooksReady is false (fail-closed)
        glueHooksReady.set(false);
        stamp = ws.beginFrame(0, nMesh, nAff);
        assertTrue(coordinator.computeDirtyGlueClosure(cache, activeEditSources, 10L, 20L, countingAcc, ws, stamp));
        assertEquals(nAff, isGlueDirtyCalls.get(), "unready glue hooks must fail closed to full scan");
        assertEquals(3L, coordinator.glueFullScanFallbacks.sum());
    }

    @Test
    void frameWorkspaceReusesBuffersHandlesStampOverflowAndClearsResolvedRefs() {
        final EditSubtreeWorkspace.FrameWorkspace ws = new EditSubtreeWorkspace.FrameWorkspace();

        final int s1 = ws.beginFrame(16, 32, 8);
        assertEquals(1, s1);
        final int[] dirtyDefStampRef = ws.dirtyDefStamp;
        final int[] dirtyMeshStampRef = ws.dirtyMeshStamp;
        final int[] dirtyGlueStampRef = ws.dirtyGlueStamp;
        final Object[] resolvedDefRef = ws.resolvedDeformers;
        final Object[] resolvedMeshRef = ws.resolvedDirtyMeshes;

        final Object fakeDef = new Object();
        final Object fakeMesh = new Object();
        final Object fakeParent = new Object();
        ws.markRootDirty(3, s1, true);
        ws.markDirtyDef(7, s1);
        ws.markDirtyMesh(12, s1);
        ws.markDirtyGlue(2, s1);
        ws.setResolvedDeformer(3, fakeDef);
        ws.setResolvedDeformer(7, fakeDef);
        ws.resolvedDirtyMeshes[0] = fakeMesh;
        ws.resolvedDirtyMeshParents[0] = fakeParent;
        ws.resolvedDirtyMeshCount = 1;
        ws.glueMeshesScratch.add(fakeMesh);
        ws.dirtyGluesScratch.add(new Object());

        ws.clearResolvedRefs();
        for (final Object o : ws.resolvedDeformers) {
            assertNull(o, "all touched resolvedDeformers slots must be cleared");
        }
        assertNull(ws.resolvedDirtyMeshes[0]);
        assertNull(ws.resolvedDirtyMeshParents[0]);
        assertEquals(0, ws.touchedResolvedDefCount);
        assertEquals(0, ws.resolvedDirtyMeshCount);
        assertTrue(ws.glueMeshesScratch.isEmpty());
        assertTrue(ws.dirtyGluesScratch.isEmpty());

        // Steady-state next frame reuses exact same buffer instances
        final int s2 = ws.beginFrame(16, 32, 8);
        assertEquals(2, s2);
        assertSame(dirtyDefStampRef, ws.dirtyDefStamp);
        assertSame(dirtyMeshStampRef, ws.dirtyMeshStamp);
        assertSame(dirtyGlueStampRef, ws.dirtyGlueStamp);
        assertSame(resolvedDefRef, ws.resolvedDeformers);
        assertSame(resolvedMeshRef, ws.resolvedDirtyMeshes);
        assertTrue(ws.dirtyDefStamp[3] != s2, "previous frame stamp must not match new frame");

        // Stamp overflow at Integer.MAX_VALUE resets cleanly to 1 and zeroes stale stamps
        ws.frameStamp = Integer.MAX_VALUE;
        ws.dirtyDefStamp[3] = 1;
        ws.dirtyMeshStamp[12] = 1;
        ws.dirtyGlueStamp[2] = 1;
        final int sWrapped = ws.beginFrame(16, 32, 8);
        assertEquals(1, sWrapped);
        assertEquals(0, ws.dirtyDefStamp[3], "overflow reset must clear stale deformer stamps");
        assertEquals(0, ws.dirtyMeshStamp[12], "overflow reset must clear stale mesh stamps");
        assertEquals(0, ws.dirtyGlueStamp[2], "overflow reset must clear stale glue stamps");
    }

    @Test
    void stampDagOrderParallelExecutorAndAppearanceSkipParity() {
        // Palette order: child (index 0) precedes parent (index 2), sibling (index 1) is clean.
        final int[][] children = new int[][] {{}, {}, {0}};
        final int[] parentIdx = new int[] {2, -1, -1};

        final EditSubtreeWorkspace.FrameWorkspace ws = new EditSubtreeWorkspace.FrameWorkspace();
        final int stamp = ws.beginFrame(3, 4, 0);
        ws.markRootDirty(2, stamp, false);
        ws.markDirtyDef(0, stamp);

        final int dagCount = EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(
                children,
                parentIdx,
                ws.rootDirtyList,
                ws.rootDirtyCount,
                ws.dirtyDefStamp,
                stamp,
                ws.dirtyDefCount,
                ws.dirtyDefDagOrder);
        assertEquals(2, dagCount);
        assertEquals(2, ws.dirtyDefDagOrder[0], "parent must precede child even when child has lower palette index");
        assertEquals(0, ws.dirtyDefDagOrder[1]);

        // Cycle/duplicate edge returns -1 (fail-closed)
        final int[][] cyclicChildren = new int[][] {{2}, {}, {0}};
        assertEquals(
                -1,
                EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(
                        cyclicChildren,
                        parentIdx,
                        ws.rootDirtyList,
                        ws.rootDirtyCount,
                        ws.dirtyDefStamp,
                        stamp,
                        ws.dirtyDefCount,
                        ws.dirtyDefDagOrder));

        // Stamp-based SubtreeParallelExecutor executes deformers in DAG order and all dirty meshes
        final SubtreeParallelExecutor executor = new SubtreeParallelExecutor();
        try {
            final List<Integer> defOrder = new CopyOnWriteArrayList<>();
            final AtomicInteger meshesRun = new AtomicInteger();
            executor.executeDagAndMeshes(
                    ws.dirtyDefDagOrder,
                    dagCount,
                    ws.dirtyDefStamp,
                    stamp,
                    children,
                    parentIdx,
                    defOrder::add,
                    2,
                    pos -> meshesRun.incrementAndGet());
            assertEquals(List.of(2, 0), defOrder);
            assertEquals(2, meshesRun.get());
        } finally {
            executor.close();
        }

        // Stamp-based armAppearanceSkip skips clean meshes and keeps dirty meshes (including glue-added ones)
        final EditModelTopologyCache cache = new EditModelTopologyCache();
        final Object model = new Object();
        final Object[] meshes = new Object[] {new Object(), new Object(), new Object(), new Object()};
        cache.modelRef = new WeakReference<>(model);
        cache.visibleMeshes = EditModelTopologyCache.newWeakArray(meshes.length);
        for (int i = 0; i < meshes.length; i++) {
            cache.visibleMeshes[i] = new WeakReference<>(meshes[i]);
            cache.visibleMeshIndexByRef.put(meshes[i], i);
        }
        ws.markDirtyMesh(1, stamp);
        ws.markDirtyMesh(3, stamp);
        cache.armAppearanceSkip(Thread.currentThread(), ws.dirtyMeshStamp, stamp, meshes.length);

        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(
                null,
                null,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new ThreadLocal<>(),
                () -> false,
                () -> false,
                () -> true);
        coordinator.modelCaches.put(model, cache);
        coordinator.setLatestCache(cache);

        assertTrue(coordinator.shouldSkipCleanArtMeshAppearance(meshes[0], model), "clean mesh 0 must be skipped");
        assertFalse(coordinator.shouldSkipCleanArtMeshAppearance(meshes[1], model), "dirty mesh 1 must not be skipped");
        assertTrue(coordinator.shouldSkipCleanArtMeshAppearance(meshes[2], model), "clean mesh 2 must be skipped");
        assertFalse(coordinator.shouldSkipCleanArtMeshAppearance(meshes[3], model), "dirty mesh 3 must not be skipped");
        assertEquals(2L, coordinator.appearanceSkipped.sum());
        assertNull(cache.activeDirtyMeshStampArray, "appearance skip must auto-disarm after checking all meshes");
    }

    @Test
    @ReviewedCubismArtifactTest
    void warpDeformEditTransformerMatchesAllGlueAndCoreHooksAcrossAllReviewedJars() throws Exception {
        final String refRoot = System.getenv("TURBOISM_CUBISM_REF");
        Assumptions.assumeTrue(
                refRoot != null && !refRoot.isBlank(),
                "TURBOISM_CUBISM_REF not set; skipping 21-version real JAR bytecode weaving test");
        final Path rootPath = Path.of(refRoot);
        Assumptions.assumeTrue(Files.isDirectory(rootPath), "TURBOISM_CUBISM_REF directory missing: " + rootPath);

        int verifiedJars = 0;
        for (final WarpDeformEditTarget target : WarpDeformEditTarget.all()) {
            final Path jarPath = rootPath.resolve(target.version()).resolve("Live2D_Cubism.jar");
            if (!Files.isRegularFile(jarPath)) {
                continue;
            }
            final Map<String, byte[]> refClasses = new LinkedHashMap<>();
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                for (final String internalName : target.targetClasses()) {
                    final JarEntry entry = jar.getJarEntry(internalName + ".class");
                    assertNotNull(entry, "Missing class " + internalName + " in Cubism " + target.version());
                    try (var in = jar.getInputStream(entry)) {
                        refClasses.put(internalName, in.readAllBytes());
                    }
                }
            }
            final ProtectionDomain pd =
                    new ProtectionDomain(new CodeSource(jarPath.toUri().toURL(), (Certificate[]) null), null);
            try (URLClassLoader jarLoader = new URLClassLoader(
                    new URL[] {jarPath.toUri().toURL()}, GlueLocalEpochGatingTest.class.getClassLoader())) {
                final WarpDeformEditTransformer transformer =
                        new WarpDeformEditTransformer(jarLoader, jarPath, refClasses, target);
                for (final Map.Entry<String, byte[]> entry : refClasses.entrySet()) {
                    final byte[] transformed =
                            transformer.transform(null, jarLoader, entry.getKey(), null, pd, entry.getValue());
                    assertNotNull(
                            transformed,
                            "Expected transformation on " + entry.getKey() + " in Cubism " + target.version());
                }
                assertTrue(
                        transformer.glueHooksReady(),
                        "Cubism "
                                + target.version()
                                + " glueHooksReady=false: matched "
                                + transformer.matchedGlueHookSites()
                                + " / expected "
                                + transformer.expectedGlueHookSites());
                assertTrue(
                        transformer.deformerHooksReady(),
                        "Cubism "
                                + target.version()
                                + " deformerHooksReady=false: matched "
                                + transformer.matchedDeformerHookSites()
                                + " / expected "
                                + transformer.expectedDeformerHookSites());
                assertTrue(
                        transformer.topologyHooksReady(),
                        "Cubism "
                                + target.version()
                                + " topologyHooksReady=false: matched "
                                + transformer.matchedTopologyHookSites()
                                + " / expected "
                                + transformer.expectedTopologyHookSites());
            }
            verifiedJars++;
        }
        assertTrue(verifiedJars > 0, "Expected at least one Live2D_Cubism.jar under " + rootPath);
    }

    // ---- ASM stub helpers ----

    private record MethodSpec(String name, String desc) {}

    @FunctionalInterface
    private interface MethodAdapterFactory {
        MethodVisitor create(MethodVisitor delegate, int classVersion);
    }

    private static byte[] emitStubClass(
            final String internalName, final String superName, final List<MethodSpec> methods) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superName, null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        for (final MethodSpec spec : methods) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, spec.name(), spec.desc(), null, null);
            mv.visitCode();
            emitDefaultReturn(mv, Type.getReturnType(spec.desc()));
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] emitAcFormStub() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, WarpDeformEditTarget.ACFORM_OWNER, null, "java/lang/Object", null);
        final String gEntityDesc = "L" + WarpDeformEditTarget.GENTITY_OWNER + ";";
        final String controllableSrcDesc = "L" + WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER + ";";
        cw.visitField(Opcodes.ACC_PUBLIC, "_instance", gEntityDesc, null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "_source", controllableSrcDesc, null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        final MethodVisitor setInstance =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "setRuntimeInstance", "(Ljava/lang/Object;)V", null, null);
        setInstance.visitCode();
        setInstance.visitVarInsn(Opcodes.ALOAD, 0);
        setInstance.visitVarInsn(Opcodes.ALOAD, 1);
        setInstance.visitTypeInsn(Opcodes.CHECKCAST, WarpDeformEditTarget.GENTITY_OWNER);
        setInstance.visitFieldInsn(Opcodes.PUTFIELD, WarpDeformEditTarget.ACFORM_OWNER, "_instance", gEntityDesc);
        setInstance.visitInsn(Opcodes.RETURN);
        setInstance.visitMaxs(2, 2);
        setInstance.visitEnd();

        for (final MethodSpec spec : List.of(
                new MethodSpec(WarpDeformEditTarget.SET_UPDATED_METHOD, WarpDeformEditTarget.SET_UPDATED_DESCRIPTOR),
                new MethodSpec(WarpDeformEditTarget.REINIT_METHOD, "()V"))) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, spec.name(), spec.desc(), null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitDefaultReturn(final MethodVisitor mv, final Type returnType) {
        switch (returnType.getSort()) {
            case Type.VOID -> mv.visitInsn(Opcodes.RETURN);
            case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> {
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
            }
            case Type.LONG -> {
                mv.visitInsn(Opcodes.LCONST_0);
                mv.visitInsn(Opcodes.LRETURN);
            }
            case Type.FLOAT -> {
                mv.visitInsn(Opcodes.FCONST_0);
                mv.visitInsn(Opcodes.FRETURN);
            }
            case Type.DOUBLE -> {
                mv.visitInsn(Opcodes.DCONST_0);
                mv.visitInsn(Opcodes.DRETURN);
            }
            default -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            }
        }
    }

    private static byte[] weave(final byte[] rawClass, final Map<String, MethodAdapterFactory> adapters) {
        final ClassReader reader = new ClassReader(rawClass);
        final ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(final String type1, final String type2) {
                return "java/lang/Object";
            }
        };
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
                        final MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                        final MethodAdapterFactory factory = adapters.get(name + descriptor);
                        return factory != null ? factory.create(mv, classVersion) : mv;
                    }
                },
                0);
        return writer.toByteArray();
    }

    private static void restoreProperty(final Map<Object, Object> props, final Object key, final Object prev) {
        if (prev == null) {
            props.remove(key);
        } else {
            props.put(key, prev);
        }
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        ByteArrayClassLoader(final Map<String, byte[]> classes) {
            super(GlueLocalEpochGatingTest.class.getClassLoader());
            this.classes = classes;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final byte[] bytes = classes.get(internal);
            if (bytes != null) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    loaded = defineClass(name, bytes, 0, bytes.length);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
            return super.loadClass(name, resolve);
        }
    }
}
