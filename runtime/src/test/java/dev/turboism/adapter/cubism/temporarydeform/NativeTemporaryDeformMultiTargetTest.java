package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class NativeTemporaryDeformMultiTargetTest {

    @Test
    void rotationDeformerTargetReadsAndAppliesDeltasRelativeToStrokeBaseline() throws Exception {
        final FakeSource source = new FakeSource("Rot_Head");
        final FakeRotationForm form = new FakeRotationForm(10.0F, 20.0F, 15.0F, 2.0F);
        final FakeRotationDeformer deformer = new FakeRotationDeformer(source, form);
        final FakeModel model = new FakeModel();

        final NativeRotationDeformerTargetAdapter adapter = new NativeRotationDeformerTargetAdapter(
                deformer, model, 2, NativeTemporaryDeformMultiTargetTest.class.getClassLoader());

        assertEquals(new DeformerId("Rot_Head"), adapter.id());
        assertEquals(new ModelObjectId("Rot_Head"), adapter.targetId());
        assertEquals(TemporaryDeformContext.TargetKind.ROTATION_DEFORMER, adapter.kind());
        assertEquals(2, adapter.editLevel());
        assertEquals(new Point2(10.0F, 20.0F), adapter.origin());
        assertEquals(15.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(2.0F, adapter.scale(), 1e-5F);

        adapter.snapshotStrokeBaseline();
        adapter.applyTransformDelta(new Point2(5.0F, -3.0F), 30.0F, 1.5F);
        assertEquals(new Point2(15.0F, 17.0F), adapter.origin());
        assertEquals(45.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(3.0F, adapter.scale(), 1e-5F);
        assertEquals(1, model.updates.get());
        assertEquals(1, source.updatedFlags.get());

        // Second delta in same stroke is relative to the snapshotted baseline, not cumulative.
        adapter.applyTransformDelta(new Point2(-2.0F, 4.0F), -5.0F, 0.5F);
        assertEquals(new Point2(8.0F, 24.0F), adapter.origin());
        assertEquals(10.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(1.0F, adapter.scale(), 1e-5F);

        adapter.clearStrokeBaseline();

        assertThrows(
                IllegalArgumentException.class, () -> adapter.applyTransformDelta(new Point2(Float.NaN, 0F), 0F, 1F));
        assertThrows(
                IllegalArgumentException.class,
                () -> adapter.applyTransformDelta(new Point2(0F, 0F), Float.POSITIVE_INFINITY, 1F));
        assertThrows(IllegalArgumentException.class, () -> adapter.applyTransformDelta(new Point2(0F, 0F), 0F, 0.0F));
        assertThrows(IllegalArgumentException.class, () -> adapter.applyTransformDelta(new Point2(0F, 0F), 0F, -1.0F));
    }

    @Test
    void artMeshTargetReadsVerticesAndHandlesEmptyDeltaNoOp() throws Exception {
        final FakeSource source = new FakeSource("ArtMesh_Eye");
        final List<FakePointRef> refs = List.of(new FakePointRef(1.0F, 2.0F), new FakePointRef(3.5F, -4.5F));
        final FakeArtMesh mesh = new FakeArtMesh(source, refs);
        final FakeModel model = new FakeModel();

        final NativeArtMeshTargetAdapter adapter = new NativeArtMeshTargetAdapter(
                mesh, model, 3, NativeTemporaryDeformMultiTargetTest.class.getClassLoader());

        assertEquals(new ArtMeshId("ArtMesh_Eye"), adapter.id());
        assertEquals(new ModelObjectId("ArtMesh_Eye"), adapter.targetId());
        assertEquals(TemporaryDeformContext.TargetKind.ART_MESH, adapter.kind());
        assertEquals(3, adapter.editLevel());
        assertEquals(List.of(new Point2(1.0F, 2.0F), new Point2(3.5F, -4.5F)), adapter.vertices());

        adapter.snapshotStrokeBaseline();
        adapter.applyVertexDeltas(Map.of());
        assertEquals(0, model.updates.get());
        adapter.clearStrokeBaseline();
    }

    @Test
    void defaultSelectedTargetsFailsClosedAndWarpTargetImplementsDeformTarget() {
        final TemporaryDeformContext.WarpDeformerTarget warp = new FakeWarpTarget();
        final TemporaryDeformContext context = new TemporaryDeformContext() {
            @Override
            public List<WarpDeformerTarget> selectedWarpDeformers() {
                return List.of(warp);
            }

            @Override
            public void refreshToolDetails() {}

            @Override
            public void requestRepaint() {}

            @Override
            public void unbind() {}
        };

        assertThrows(UnsupportedOperationException.class, context::selectedTargets);
        assertTrue(warp instanceof TemporaryDeformContext.DeformTarget);
        assertEquals(TemporaryDeformContext.TargetKind.WARP_DEFORMER, warp.kind());
        assertEquals(new ModelObjectId("Warp_1"), warp.targetId());
    }

    @Test
    void rotationDeformerFallbackOriginAndMissingOptionalHostMethodsResolveOnce() throws Exception {
        final MinimalSource source = new MinimalSource("Rot_Fallback");
        final FallbackOriginRotationForm form = new FallbackOriginRotationForm(4.0F, 6.0F, 10.0F, 1.0F);
        final FallbackRotationDeformer deformer = new FallbackRotationDeformer(source, form);
        final ModelWithoutUpdate model = new ModelWithoutUpdate();

        final NativeRotationDeformerTargetAdapter adapter = new NativeRotationDeformerTargetAdapter(
                deformer, model, 1, NativeTemporaryDeformMultiTargetTest.class.getClassLoader());

        assertEquals(new Point2(4.0F, 6.0F), adapter.origin());
        adapter.snapshotStrokeBaseline();
        adapter.applyTransformDelta(new Point2(2.0F, -1.0F), 5.0F, 2.0F);
        assertEquals(new Point2(6.0F, 5.0F), adapter.origin());
        assertEquals(15.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(2.0F, adapter.scale(), 1e-5F);

        // Subsequent drag frames reuse cached Optional.empty() for missing setOriginX/update/setUpdatedFlag.
        adapter.applyTransformDelta(new Point2(-3.0F, 4.0F), -2.0F, 0.5F);
        assertEquals(new Point2(1.0F, 10.0F), adapter.origin());
        assertEquals(8.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(0.5F, adapter.scale(), 1e-5F);
        assertTrue(HostHandleBinder.optionalMethod(form.getClass(), "setOriginX", float.class)
                .isEmpty());
        assertTrue(HostHandleBinder.optionalMethod(model.getClass(), "update").isEmpty());
        assertTrue(HostHandleBinder.optionalMethod(source.getClass(), "setUpdatedFlag")
                .isEmpty());
    }

    @Test
    void artMeshApplyVertexDeltasCachesGVector2AndMissingOptionalMethodsAcrossFrames() throws Exception {
        final CountingGVectorLoader loader = new CountingGVectorLoader();
        final Class<?> vecClass = loader.loadClass("com.live2d.graphics3d.type.GVector2");
        final Class<?> refClass = loader.loadClass("fixture.StubArtMeshPointRef");
        final MethodHandle refCtor = HostHandleBinder.constructor(refClass, float.class, float.class);
        final Object ref0 = HostHandleBinder.invokeFloat2(refCtor, 1.0F, 2.0F);
        final Object ref1 = HostHandleBinder.invokeFloat2(refCtor, 3.0F, 4.0F);

        final MinimalSource source = new MinimalSource("ArtMesh_Cached");
        final GenericArtMesh mesh = new GenericArtMesh(source, List.of(ref0, ref1));
        final ModelWithoutUpdate model = new ModelWithoutUpdate();

        final NativeArtMeshTargetAdapter adapter = new NativeArtMeshTargetAdapter(mesh, model, 2, loader);
        assertEquals(List.of(new Point2(1.0F, 2.0F), new Point2(3.0F, 4.0F)), adapter.vertices());

        adapter.snapshotStrokeBaseline();
        adapter.applyVertexDeltas(Map.of(0, new Point2(2.0F, -1.0F), 1, new Point2(0.5F, 1.5F)));
        assertEquals(List.of(new Point2(3.0F, 1.0F), new Point2(3.5F, 5.5F)), adapter.vertices());

        // Second drag frame must not re-query the class loader for GVector2.
        final int gvecLookupsAfterFirstFrame = loader.gvecFindCalls.get();
        adapter.applyVertexDeltas(Map.of(0, new Point2(-1.0F, 3.0F)));
        assertEquals(List.of(new Point2(0.0F, 5.0F), new Point2(3.5F, 5.5F)), adapter.vertices());
        assertEquals(gvecLookupsAfterFirstFrame, loader.gvecFindCalls.get());
        assertTrue(HostHandleBinder.optionalMethod(model.getClass(), "update").isEmpty());
        assertTrue(HostHandleBinder.optionalMethod(source.getClass(), "setUpdatedFlag")
                .isEmpty());
    }

    @Test
    void coordinatorRepaintCanvasNegativeCachesMissingActionBaseClassAcrossFrames() throws Exception {
        final CountingMissingClassLoader loader = new CountingMissingClassLoader();
        final TemporaryDeformCoordinator coordinator = new TemporaryDeformCoordinator();
        final MethodHandle setHostClasses =
                HostHandleBinder.declaredFieldSetter(TemporaryDeformCoordinator.class, "hostClasses");
        HostHandleBinder.invoke2(setHostClasses, coordinator, new HostClassCache(loader));
        final MethodHandle repaintCanvas = HostHandleBinder.declaredMethod(
                TemporaryDeformCoordinator.class, "repaintCanvas", Object.class, Object.class);

        final FakeCompletePack pack = new FakeCompletePack();
        final FakeModelingView view = new FakeModelingView(pack);
        final Object dummyContext = new Object();

        HostHandleBinder.invoke3(repaintCanvas, coordinator, view, dummyContext);
        HostHandleBinder.invoke3(repaintCanvas, coordinator, view, dummyContext);
        HostHandleBinder.invoke3(repaintCanvas, coordinator, view, dummyContext);

        assertEquals(3, pack.updateProjectCalls.get());
        assertEquals(1, loader.findCalls.get(), "Missing ACTION_BASE_CLASS must be negative-cached after first frame");
    }

    @Test
    void nativeTargetHostSupportResolvesBoundMethodHandlesForPointRefsGuidAndEditableForm() throws Exception {
        final BoundHostLoader loader = new BoundHostLoader();
        final TemporaryDeformHostBindings bindings = TemporaryDeformHostBindings.forVersion("5.3.05", loader);
        final HostClassCache classes = new HostClassCache(loader);

        final Class<?> vecClass = loader.loadClass("com.live2d.graphics3d.type.GVector2");
        final Class<?> refClass = loader.loadClass("fixture.BoundPointRef");
        final MethodHandle refCtor = HostHandleBinder.constructor(refClass, float.class, float.class);
        final Object ref0 = HostHandleBinder.invokeFloat2(refCtor, 1.5F, -2.0F);
        final Object ref1 = HostHandleBinder.invokeFloat2(refCtor, 4.0F, 5.5F);
        final List<Object> refs = List.of(ref0, ref1);

        // Confirm MethodHandle bindings are active (not reflection fallback).
        assertNotNull(bindings.resolveVirtualFor(
                ref0, "pointRefEx", "pointRefGetPosition", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ));
        assertNotNull(bindings.resolveVirtualFor(
                ref0, "pointRefEx", "pointRefSetPosition", TemporaryDeformHostBindings.MT_OBJ_OBJ_FLOAT_TO_VOID));

        final List<Point2> captured = NativeTargetHostSupport.captureCanvasPoints(bindings, refs);
        assertEquals(List.of(new Point2(1.5F, -2.0F), new Point2(4.0F, 5.5F)), captured);
        assertEquals(List.of(), NativeTargetHostSupport.captureCanvasPoints(bindings, null));

        // Out-of-range indices must be ignored without error; in-range indices update via MethodHandle.
        NativeTargetHostSupport.setPointRefPositions(
                bindings,
                classes,
                refs,
                captured,
                Map.of(-1, new Point2(99F, 99F), 0, new Point2(2.5F, 3.0F), 5, new Point2(99F, 99F)));
        assertEquals(
                List.of(new Point2(4.0F, 1.0F), new Point2(4.0F, 5.5F)),
                NativeTargetHostSupport.captureCanvasPoints(bindings, refs));

        final Object directVec = bindings.newVec2(vecClass, -7.0F, 8.25F);
        assertNull(NativeTargetHostSupport.setSinglePointRefPosition(bindings, ref1, vecClass, directVec, null));
        assertEquals(
                List.of(new Point2(4.0F, 1.0F), new Point2(-7.0F, 8.25F)),
                NativeTargetHostSupport.captureCanvasPoints(bindings, refs));

        // Bound GUID + editableForm resolution.
        final Class<?> drawableGuidClass = loader.loadClass("com.live2d.type.CDrawableGuid");
        final Object drawableGuid = HostHandleBinder.newInstance(HostHandleBinder.publicConstructor(drawableGuidClass));
        final Class<?> drawableSourceClass = loader.loadClass("com.live2d.cubism.doc.model.drawable.ACDrawableSource");
        final Object drawableSource = HostHandleBinder.newInstance(
                HostHandleBinder.publicConstructor(drawableSourceClass, drawableGuidClass), drawableGuid);
        assertSame(
                drawableGuid,
                NativeTargetHostSupport.readSourceGuid(
                        bindings, drawableSource, "drawableSource", "drawableSourceGetGuid"));

        final Class<?> ctrlGuidClass = loader.loadClass("com.live2d.type.CParameterControllableGuid");
        final Object ctrlGuid = HostHandleBinder.newInstance(HostHandleBinder.publicConstructor(ctrlGuidClass));
        final Class<?> ctrlSourceClass = loader.loadClass("com.live2d.cubism.doc.model.ACParameterControllableSource");
        final Object ctrlSource = HostHandleBinder.newInstance(
                HostHandleBinder.publicConstructor(ctrlSourceClass, ctrlGuidClass), ctrlGuid);
        assertSame(
                ctrlGuid,
                NativeTargetHostSupport.readSourceGuid(
                        bindings, ctrlSource, "controllableSource", "controllableSourceGetGuid"));

        final Class<?> formClass = loader.loadClass("com.live2d.cubism.doc.model.ACForm");
        final Object expectedForm = HostHandleBinder.newInstance(HostHandleBinder.publicConstructor(formClass));
        final Class<?> actionManagerClass = loader.loadClass("com.live2d.cubism.view.context.actionManager.b");
        final Object actionManager = HostHandleBinder.newInstance(
                HostHandleBinder.publicConstructor(actionManagerClass, formClass), expectedForm);
        assertSame(
                expectedForm,
                NativeTargetHostSupport.resolveEditableForm(bindings, classes, actionManager, ctrlGuid, false));
    }

    @Test
    void editableFormResolutionCoversActionContextMissingGuidAndWarpDeferredGuidInit() throws Exception {
        final DeferredGuidInitLoader loader = new DeferredGuidInitLoader();
        final HostClassCache classes = new HostClassCache(loader);
        final TemporaryDeformHostBindings bindings = TemporaryDeformHostBindings.forLoader(loader);

        // initializeGuidClass=false (WarpDeformer path) must load com.live2d.type.Guid without running <clinit>.
        assertNull(NativeTargetHostSupport.resolveEditableForm(bindings, classes, new Object(), new Object(), false));
        assertEquals(
                0,
                loader.guidClinitCount.get(),
                "initializeGuidClass=false must not trigger static initialization of com.live2d.type.Guid");

        // initializeGuidClass=true (ArtMesh / RotationDeformer path) initializes com.live2d.type.Guid on a fresh
        // loader.
        final DeferredGuidInitLoader initTrueLoader = new DeferredGuidInitLoader();
        assertNull(NativeTargetHostSupport.resolveEditableForm(
                TemporaryDeformHostBindings.forLoader(initTrueLoader),
                new HostClassCache(initTrueLoader),
                new Object(),
                new Object(),
                true));
        assertEquals(
                1,
                initTrueLoader.guidClinitCount.get(),
                "initializeGuidClass=true must initialize com.live2d.type.Guid when loaded");

        final Class<?> guidClass = loader.loadClass("com.live2d.type.Guid");
        final Object guid = HostHandleBinder.newInstance(HostHandleBinder.publicConstructor(guidClass));
        final Class<?> actionCtxClass = loader.loadClass("fixture.StubActionContext");
        final FakeRotationForm fallbackRotForm = new FakeRotationForm(1.0F, 2.0F, 0.0F, 1.0F);
        final FakeRotationForm editableRotForm = new FakeRotationForm(10.0F, 20.0F, 30.0F, 2.0F);
        final Object rotActionCtx = HostHandleBinder.newInstance(
                HostHandleBinder.publicConstructor(actionCtxClass, Object.class), editableRotForm);

        // RotationDeformer: null actionContext -> fallback; missing GUID -> fallback; present GUID -> editableForm.
        final GuidAwareSource rotSource = new GuidAwareSource("Rot_Editable", null);
        final GuidRotationDeformer rotDeformer = new GuidRotationDeformer(rotSource, fallbackRotForm);
        final FakeModel rotModel = new FakeModel();
        final NativeRotationDeformerTargetAdapter rotAdapter =
                new NativeRotationDeformerTargetAdapter(rotDeformer, rotModel, 1, loader, classes, bindings);

        assertEquals(new Point2(1.0F, 2.0F), rotAdapter.origin());
        rotAdapter.setActionContext(rotActionCtx);
        assertEquals(new Point2(1.0F, 2.0F), rotAdapter.origin(), "null GUID must fall back to deformer keyform");

        rotSource.guid = guid;
        assertEquals(new Point2(10.0F, 20.0F), rotAdapter.origin(), "present GUID must resolve editable form");
        rotAdapter.applyTransformDelta(new Point2(2.0F, -5.0F), 15.0F, 0.5F);
        assertEquals(new Point2(12.0F, 15.0F), rotAdapter.origin());
        assertEquals(45.0F, rotAdapter.angleDegrees(), 1e-5F);
        assertEquals(1.0F, rotAdapter.scale(), 1e-5F);
        assertEquals(1.0F, fallbackRotForm.getOriginX(), 1e-5F);
        assertEquals(1, rotModel.updates.get());
        assertEquals(1, rotSource.updatedFlags.get());

        // ArtMesh: actionContext + GUID resolves editable form point refs; missing GUID falls back to artMesh refs.
        final List<FakePointRef> fallbackMeshRefs = List.of(new FakePointRef(0.0F, 0.0F));
        final List<FakePointRef> editableMeshRefs = List.of(new FakePointRef(7.0F, 8.0F));
        final FakePointRefForm editableMeshForm = new FakePointRefForm(editableMeshRefs);
        final Object meshActionCtx = HostHandleBinder.newInstance(
                HostHandleBinder.publicConstructor(actionCtxClass, Object.class), editableMeshForm);
        final GuidAwareSource meshSource = new GuidAwareSource("ArtMesh_Editable", null);
        final GuidArtMesh mesh = new GuidArtMesh(meshSource, fallbackMeshRefs);
        final NativeArtMeshTargetAdapter meshAdapter =
                new NativeArtMeshTargetAdapter(mesh, rotModel, 1, loader, classes, bindings);

        assertEquals(List.of(new Point2(0.0F, 0.0F)), meshAdapter.vertices());
        meshAdapter.setActionContext(meshActionCtx);
        assertEquals(List.of(new Point2(0.0F, 0.0F)), meshAdapter.vertices(), "null GUID must fall back to artMesh");
        meshSource.guid = guid;
        assertEquals(List.of(new Point2(7.0F, 8.0F)), meshAdapter.vertices());
    }

    @Test
    void warpDeformerApplyConversionAndBezierDeltasProjectCanvasPointsWithStride2D() throws Exception {
        final CountingGVectorLoader loader = new CountingGVectorLoader();
        final Class<?> refClass = loader.loadClass("fixture.StubArtMeshPointRef");
        final MethodHandle refCtor = HostHandleBinder.constructor(refClass, float.class, float.class);
        final Object ref0 = HostHandleBinder.invokeFloat2(refCtor, 1.0F, 2.0F);
        final Object ref1 = HostHandleBinder.invokeFloat2(refCtor, 3.0F, 4.0F);
        final Object ref2 = HostHandleBinder.invokeFloat2(refCtor, 5.0F, 6.0F);
        final Object ref3 = HostHandleBinder.invokeFloat2(refCtor, 7.0F, 8.0F);

        final Class<?> bezierPtClass = loader.loadClass("fixture.StubBezierPt");
        final Object bezierPt = HostHandleBinder.invokeFloat2(
                HostHandleBinder.constructor(bezierPtClass, float.class, float.class), 0.0F, 0.0F);
        final Class<?> gridClass = loader.loadClass("com.live2d.cubism.doc.model.deformer.warp.bezier.CBezierGrid");
        final Object grid = HostHandleBinder.newInstance(
                HostHandleBinder.publicConstructor(gridClass, Object[][].class, float[].class),
                new Object[][] {{bezierPt}},
                new float[] {10.0F, 20.0F, 30.0F, 40.0F, 50.0F, 60.0F, 70.0F, 80.0F});
        final Class<?> cacheClass = loader.loadClass("fixture.StubBezierCache");
        final Object cache =
                HostHandleBinder.newInstance(HostHandleBinder.publicConstructor(cacheClass, gridClass), grid);

        final FakeWarpDeformerSource source = new FakeWarpDeformerSource("Warp_Stride", 1, 1);
        final FakeWarpDeformerWithGrid deformer =
                new FakeWarpDeformerWithGrid(source, List.of(ref0, ref1, ref2, ref3), cache);
        final FakeModel model = new FakeModel();

        final NativeWarpDeformerTargetAdapter adapter = new NativeWarpDeformerTargetAdapter(
                deformer, model, 2, loader, "com.live2d.cubism.doc.model.extension.warpBezier.d");

        adapter.snapshotStrokeBaseline();
        adapter.applyConversionDeltas(Map.of(0, new Point2(1.5F, -0.5F), 3, new Point2(-2.0F, 3.0F)));
        assertEquals(
                List.of(
                        new Point2(2.5F, 1.5F),
                        new Point2(3.0F, 4.0F),
                        new Point2(5.0F, 6.0F),
                        new Point2(5.0F, 11.0F)),
                adapter.conversionGrid().points());
        assertEquals(1, model.updates.get());
        assertEquals(1, source.updatedFlags.get());

        // applyBezierDeltas must project flat float[] with STRIDE_2D onto conversion refs.
        adapter.applyBezierDeltas(Map.of(0, new Point2(1.0F, 2.0F)));
        assertEquals(
                List.of(
                        new Point2(10.0F, 20.0F),
                        new Point2(30.0F, 40.0F),
                        new Point2(50.0F, 60.0F),
                        new Point2(70.0F, 80.0F)),
                adapter.conversionGrid().points());
        assertEquals(2, model.updates.get());
        assertEquals(2, source.updatedFlags.get());
        assertEquals(1, HostHandleBinder.findField(gridClass, "dirtyCalls").getInt(grid));
        assertEquals(1, HostHandleBinder.findField(gridClass, "updateCalls").getInt(grid));
    }

    @Test
    void warpDeformerMissingSetUpdatedFlagSilentlyFallsBackAndNegativeCaches() throws Exception {
        final CountingGVectorLoader loader = new CountingGVectorLoader();
        final Class<?> refClass = loader.loadClass("fixture.StubArtMeshPointRef");
        final MethodHandle refCtor = HostHandleBinder.constructor(refClass, float.class, float.class);
        final Object ref0 = HostHandleBinder.invokeFloat2(refCtor, 1.0F, 2.0F);
        final Object ref1 = HostHandleBinder.invokeFloat2(refCtor, 3.0F, 4.0F);
        final Object ref2 = HostHandleBinder.invokeFloat2(refCtor, 5.0F, 6.0F);
        final Object ref3 = HostHandleBinder.invokeFloat2(refCtor, 7.0F, 8.0F);

        final MinimalWarpDeformerSource source = new MinimalWarpDeformerSource("Warp_Minimal", 1, 1);
        final MinimalWarpDeformer deformer = new MinimalWarpDeformer(source, List.of(ref0, ref1, ref2, ref3));
        final ModelWithoutUpdate model = new ModelWithoutUpdate();

        final NativeWarpDeformerTargetAdapter adapter = new NativeWarpDeformerTargetAdapter(
                deformer, model, 2, loader, "com.live2d.cubism.doc.model.extension.warpBezier.d");

        adapter.snapshotStrokeBaseline();
        adapter.applyConversionDeltas(Map.of(0, new Point2(2.0F, -1.0F), 3, new Point2(-1.5F, 2.5F)));
        assertEquals(
                List.of(
                        new Point2(3.0F, 1.0F),
                        new Point2(3.0F, 4.0F),
                        new Point2(5.0F, 6.0F),
                        new Point2(5.5F, 10.5F)),
                adapter.conversionGrid().points());

        // Second drag frame reuses negative-cached Optional.empty() for missing update/setUpdatedFlag.
        adapter.applyConversionDeltas(Map.of(1, new Point2(0.5F, 1.5F)));
        assertEquals(
                List.of(
                        new Point2(3.0F, 1.0F),
                        new Point2(3.5F, 5.5F),
                        new Point2(5.0F, 6.0F),
                        new Point2(5.5F, 10.5F)),
                adapter.conversionGrid().points());
        assertTrue(HostHandleBinder.optionalMethod(model.getClass(), "update").isEmpty());
        assertTrue(HostHandleBinder.optionalMethod(
                        source.getClass(), ReviewedResourceTable.hostSymbol("aCDeformerSource.setUpdatedFlag"))
                .isEmpty());
    }

    @Test
    void batchedDragCoalescesModelUpdatesAcrossMultipleIndependentTargets() throws Exception {
        final CountingGVectorLoader loader = new CountingGVectorLoader();
        final Class<?> refClass = loader.loadClass("fixture.StubArtMeshPointRef");
        final MethodHandle refCtor = HostHandleBinder.constructor(refClass, float.class, float.class);

        final FakeModel model = new FakeModel();
        final HostClassCache classes = new HostClassCache(loader);
        final TemporaryDeformHostBindings bindings = TemporaryDeformHostBindings.forLoader(loader);

        final NativeArtMeshTargetAdapter mesh1 = new NativeArtMeshTargetAdapter(
                new GenericArtMesh(
                        new MinimalSource("ArtMesh_1"), List.of(HostHandleBinder.invokeFloat2(refCtor, 1.0F, 2.0F))),
                model,
                2,
                loader,
                classes,
                bindings);
        final NativeArtMeshTargetAdapter mesh2 = new NativeArtMeshTargetAdapter(
                new GenericArtMesh(
                        new MinimalSource("ArtMesh_2"), List.of(HostHandleBinder.invokeFloat2(refCtor, 5.0F, 6.0F))),
                model,
                2,
                loader,
                classes,
                bindings);
        final NativeRotationDeformerTargetAdapter rot = new NativeRotationDeformerTargetAdapter(
                new FakeRotationDeformer(new FakeSource("Rot_1"), new FakeRotationForm(0.0F, 0.0F, 0.0F, 1.0F)),
                model,
                2,
                loader,
                classes,
                bindings);

        final List<NativeTemporaryDeformTarget> targets = List.of(mesh1, mesh2, rot);
        for (final NativeTemporaryDeformTarget target : targets) {
            target.snapshotStrokeBaseline();
        }
        final TemporaryDeformFrameBatch batch = TemporaryDeformFrameBatch.forTargets(bindings, targets);

        batch.runBatched(targets, () -> {
            mesh1.applyVertexDeltas(Map.of(0, new Point2(2.0F, 3.0F)));
            mesh2.applyVertexDeltas(Map.of(0, new Point2(-1.0F, 4.0F)));
            rot.applyTransformDelta(new Point2(10.0F, -5.0F), 15.0F, 1.25F);
            assertEquals(0, model.updates.get(), "Independent targets must defer model.update() until batch end");
        });

        assertEquals(1, model.updates.get(), "Single drag frame across 3 independent targets must update model once");
        assertEquals(List.of(new Point2(3.0F, 5.0F)), mesh1.vertices());
        assertEquals(List.of(new Point2(4.0F, 10.0F)), mesh2.vertices());
        assertEquals(new Point2(10.0F, -5.0F), rot.origin());

        // Standalone write outside batch preserves immediate propagation semantics.
        rot.applyTransformDelta(new Point2(1.0F, 1.0F), 0.0F, 1.0F);
        assertEquals(2, model.updates.get());
    }

    @Test
    void batchedDragFlushesBetweenParentAndChildDeformerLevels() throws Exception {
        final CountingGVectorLoader loader = new CountingGVectorLoader();
        final Class<?> refClass = loader.loadClass("fixture.StubArtMeshPointRef");
        final MethodHandle refCtor = HostHandleBinder.constructor(refClass, float.class, float.class);

        final FakeModel model = new FakeModel();
        final HostClassCache classes = new HostClassCache(loader);
        final TemporaryDeformHostBindings bindings = TemporaryDeformHostBindings.forLoader(loader);

        final HierarchySource parentSource = new HierarchySource("Rot_Parent", List.of());
        final HierarchySource childSource = new HierarchySource("ArtMesh_Child", List.of(parentSource));
        final HierarchySource siblingSource = new HierarchySource("ArtMesh_Sibling", List.of(parentSource));

        final NativeRotationDeformerTargetAdapter parent = new NativeRotationDeformerTargetAdapter(
                new HierarchyRotationDeformer(parentSource, new FakeRotationForm(0.0F, 0.0F, 0.0F, 1.0F)),
                model,
                2,
                loader,
                classes,
                bindings);
        final NativeArtMeshTargetAdapter child = new NativeArtMeshTargetAdapter(
                new HierarchyArtMesh(childSource, List.of(HostHandleBinder.invokeFloat2(refCtor, 1.0F, 1.0F))),
                model,
                2,
                loader,
                classes,
                bindings);
        final NativeArtMeshTargetAdapter sibling = new NativeArtMeshTargetAdapter(
                new HierarchyArtMesh(siblingSource, List.of(HostHandleBinder.invokeFloat2(refCtor, 2.0F, 2.0F))),
                model,
                2,
                loader,
                classes,
                bindings);

        final List<NativeTemporaryDeformTarget> targets = List.of(parent, child, sibling);
        for (final NativeTemporaryDeformTarget target : targets) {
            target.snapshotStrokeBaseline();
        }
        final TemporaryDeformFrameBatch batch = TemporaryDeformFrameBatch.forTargets(bindings, targets);
        final AtomicInteger updatesBeforeChildWrite = new AtomicInteger(-1);
        final AtomicInteger updatesBeforeSiblingWrite = new AtomicInteger(-1);

        batch.runBatched(targets, () -> {
            parent.applyTransformDelta(new Point2(5.0F, 0.0F), 10.0F, 1.0F);
            assertEquals(0, model.updates.get(), "Parent write defers flush until child level begins");
            child.applyVertexDeltas(Map.of(0, new Point2(1.0F, 2.0F)));
            updatesBeforeChildWrite.set(model.updates.get());
            sibling.applyVertexDeltas(Map.of(0, new Point2(3.0F, 4.0F)));
            updatesBeforeSiblingWrite.set(model.updates.get());
        });

        assertEquals(
                1,
                updatesBeforeChildWrite.get(),
                "Child write must flush dirty parent deformer before writing child CPointRefEx");
        assertEquals(
                1,
                updatesBeforeSiblingWrite.get(),
                "Sibling under already-flushed parent must not trigger an extra intermediate flush");
        assertEquals(2, model.updates.get(), "Two hierarchy levels must result in exactly 2 model updates");
        assertEquals(List.of(new Point2(2.0F, 3.0F)), child.vertices());
        assertEquals(List.of(new Point2(5.0F, 6.0F)), sibling.vertices());
    }

    @Test
    void batchedDragExceptionFlushesDirtyModelAndDetachesBatchInFinally() throws Exception {
        final FakeModel model = new FakeModel();
        final TemporaryDeformHostBindings bindings =
                TemporaryDeformHostBindings.forLoader(NativeTemporaryDeformMultiTargetTest.class.getClassLoader());
        final NativeRotationDeformerTargetAdapter rot1 = new NativeRotationDeformerTargetAdapter(
                new FakeRotationDeformer(new FakeSource("Rot_A"), new FakeRotationForm(0.0F, 0.0F, 0.0F, 1.0F)),
                model,
                2,
                NativeTemporaryDeformMultiTargetTest.class.getClassLoader());
        final NativeRotationDeformerTargetAdapter rot2 = new NativeRotationDeformerTargetAdapter(
                new FakeRotationDeformer(new FakeSource("Rot_B"), new FakeRotationForm(0.0F, 0.0F, 0.0F, 1.0F)),
                model,
                2,
                NativeTemporaryDeformMultiTargetTest.class.getClassLoader());

        final List<NativeTemporaryDeformTarget> targets = List.of(rot1, rot2);
        final TemporaryDeformFrameBatch batch = TemporaryDeformFrameBatch.forTargets(bindings, targets);

        assertThrows(
                IllegalStateException.class,
                () -> batch.runBatched(targets, () -> {
                    rot1.applyTransformDelta(new Point2(3.0F, 4.0F), 0.0F, 1.0F);
                    assertEquals(0, model.updates.get());
                    throw new IllegalStateException("simulated mid-drag failure");
                }));

        assertEquals(1, model.updates.get(), "finally block must flush already-dirty model on exception");

        // Subsequent standalone call must not remain stuck in batch mode.
        rot2.applyTransformDelta(new Point2(1.0F, 2.0F), 0.0F, 1.0F);
        assertEquals(2, model.updates.get());
    }

    @Test
    void strokePointRefListIsCachedAcrossDragFramesAndClearedOnRelease() throws Exception {
        final CountingGVectorLoader loader = new CountingGVectorLoader();
        final Class<?> refClass = loader.loadClass("fixture.StubArtMeshPointRef");
        final MethodHandle refCtor = HostHandleBinder.constructor(refClass, float.class, float.class);

        final CountingPointRefArtMesh mesh = new CountingPointRefArtMesh(
                new MinimalSource("ArtMesh_StrokeCache"),
                List.of(
                        HostHandleBinder.invokeFloat2(refCtor, 1.0F, 2.0F),
                        HostHandleBinder.invokeFloat2(refCtor, 3.0F, 4.0F)));
        final FakeModel model = new FakeModel();
        final NativeArtMeshTargetAdapter adapter = new NativeArtMeshTargetAdapter(mesh, model, 2, loader);

        adapter.snapshotStrokeBaseline();
        assertEquals(1, mesh.getAllPointRefCalls.get(), "snapshotStrokeBaseline should resolve point refs once");

        adapter.applyVertexDeltas(Map.of(0, new Point2(1.0F, 0.5F)));
        adapter.applyVertexDeltas(Map.of(0, new Point2(2.0F, 1.0F), 1, new Point2(-1.0F, 2.0F)));
        adapter.applyVertexDeltas(Map.of(1, new Point2(0.5F, -0.5F)));
        assertEquals(
                1,
                mesh.getAllPointRefCalls.get(),
                "Repeated drag frames during the same stroke must reuse cached CPointRefEx list");

        adapter.clearStrokeBaseline();
        adapter.applyVertexDeltas(Map.of(0, new Point2(1.0F, 1.0F)));
        assertTrue(
                mesh.getAllPointRefCalls.get() > 1,
                "After clearStrokeBaseline, point ref cache must be cleared and re-resolved");
    }

    public static final class FakeSource {
        private final String id;
        final AtomicInteger updatedFlags = new AtomicInteger();

        FakeSource(final String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }

        public void setUpdatedFlag() {
            updatedFlags.incrementAndGet();
        }
    }

    public static final class FakeModel {
        final AtomicInteger updates = new AtomicInteger();

        public void update() {
            updates.incrementAndGet();
        }
    }

    public static final class FakeRotationForm {
        private float originX;
        private float originY;
        private float angle;
        private float scale;

        FakeRotationForm(final float originX, final float originY, final float angle, final float scale) {
            this.originX = originX;
            this.originY = originY;
            this.angle = angle;
            this.scale = scale;
        }

        public float getOriginX() {
            return originX;
        }

        public float getOriginY() {
            return originY;
        }

        public void setOriginX(final float value) {
            originX = value;
        }

        public void setOriginY(final float value) {
            originY = value;
        }

        public float getAngle() {
            return angle;
        }

        public void setAngle(final float value) {
            angle = value;
        }

        public float getScale() {
            return scale;
        }

        public void setScale(final float value) {
            scale = value;
        }
    }

    public static final class FakeRotationDeformer {
        private final FakeSource source;
        private final FakeRotationForm form;

        FakeRotationDeformer(final FakeSource source, final FakeRotationForm form) {
            this.source = source;
            this.form = form;
        }

        public FakeSource getSource() {
            return source;
        }

        public FakeRotationForm getCurrentKeyform() {
            return form;
        }
    }

    public static final class FakeVec2 {
        private final float x;
        private final float y;

        FakeVec2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class FakePointRef {
        private final FakeVec2 pos;

        FakePointRef(final float x, final float y) {
            this.pos = new FakeVec2(x, y);
        }

        public FakeVec2 e() {
            return pos;
        }
    }

    public static final class FakeArtMesh {
        private final FakeSource source;
        private final List<FakePointRef> refs;

        FakeArtMesh(final FakeSource source, final List<FakePointRef> refs) {
            this.source = source;
            this.refs = refs;
        }

        public FakeSource getSource() {
            return source;
        }

        public List<FakePointRef> getAllPointRefEx() {
            return refs;
        }
    }

    private static final class FakeWarpTarget implements TemporaryDeformContext.WarpDeformerTarget {
        @Override
        public DeformerId id() {
            return new DeformerId("Warp_1");
        }

        @Override
        public int editLevel() {
            return 2;
        }

        @Override
        public TemporaryDeformContext.GridLayer conversionGrid() {
            return new TemporaryDeformContext.GridLayer(1, 1, List.of(new Point2(0F, 0F)));
        }

        @Override
        public Optional<TemporaryDeformContext.GridLayer> bezierGrid() {
            return Optional.empty();
        }

        @Override
        public void applyConversionDeltas(final Map<Integer, Point2> deltaByPointIndex) {}

        @Override
        public void applyBezierDeltas(final Map<Integer, Point2> deltaByAnchorIndex) {}
    }

    public static final class MinimalSource {
        private final String id;

        MinimalSource(final String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }
    }

    public static final class ModelWithoutUpdate {}

    public static final class MutableVec2 {
        private float x;
        private float y;

        MutableVec2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }

        public void setX(final float value) {
            this.x = value;
        }

        public void setY(final float value) {
            this.y = value;
        }
    }

    public static final class FallbackOriginRotationForm {
        private final MutableVec2 origin;
        private float angle;
        private float scale;

        FallbackOriginRotationForm(final float x, final float y, final float angle, final float scale) {
            this.origin = new MutableVec2(x, y);
            this.angle = angle;
            this.scale = scale;
        }

        public MutableVec2 getOrigin() {
            return origin;
        }

        public float getAngle() {
            return angle;
        }

        public void setAngle(final float value) {
            this.angle = value;
        }

        public float getScale() {
            return scale;
        }

        public void setScale(final float value) {
            this.scale = value;
        }
    }

    public static final class FallbackRotationDeformer {
        private final MinimalSource source;
        private final FallbackOriginRotationForm form;

        FallbackRotationDeformer(final MinimalSource source, final FallbackOriginRotationForm form) {
            this.source = source;
            this.form = form;
        }

        public MinimalSource getSource() {
            return source;
        }

        public FallbackOriginRotationForm getInterpolatedForm() {
            return form;
        }
    }

    public static final class GenericArtMesh {
        private final MinimalSource source;
        private final List<Object> refs;

        GenericArtMesh(final MinimalSource source, final List<Object> refs) {
            this.source = source;
            this.refs = refs;
        }

        public MinimalSource getSource() {
            return source;
        }

        public List<Object> getAllPointRefEx() {
            return refs;
        }
    }

    public static final class CountingPointRefArtMesh {
        private final MinimalSource source;
        private final List<Object> refs;
        final AtomicInteger getAllPointRefCalls = new AtomicInteger();

        CountingPointRefArtMesh(final MinimalSource source, final List<Object> refs) {
            this.source = source;
            this.refs = refs;
        }

        public MinimalSource getSource() {
            return source;
        }

        public List<Object> getAllPointRefEx() {
            getAllPointRefCalls.incrementAndGet();
            return refs;
        }
    }

    public static final class HierarchySource {
        private final String id;
        private final List<Object> parentDeformers;
        final AtomicInteger updatedFlags = new AtomicInteger();

        HierarchySource(final String id, final List<Object> parentDeformers) {
            this.id = id;
            this.parentDeformers = parentDeformers;
        }

        public String getId() {
            return id;
        }

        public Iterable<Object> getAllParentDeformers() {
            return parentDeformers;
        }

        public void setUpdatedFlag() {
            updatedFlags.incrementAndGet();
        }
    }

    public static final class HierarchyRotationDeformer {
        private final HierarchySource source;
        private final FakeRotationForm form;

        HierarchyRotationDeformer(final HierarchySource source, final FakeRotationForm form) {
            this.source = source;
            this.form = form;
        }

        public HierarchySource getSource() {
            return source;
        }

        public FakeRotationForm getCurrentKeyform() {
            return form;
        }
    }

    public static final class HierarchyArtMesh {
        private final HierarchySource source;
        private final List<Object> refs;

        HierarchyArtMesh(final HierarchySource source, final List<Object> refs) {
            this.source = source;
            this.refs = refs;
        }

        public HierarchySource getSource() {
            return source;
        }

        public List<Object> getAllPointRefEx() {
            return refs;
        }
    }

    public static final class FakeCompletePack {
        final AtomicInteger updateProjectCalls = new AtomicInteger();

        public void updateProject() {
            updateProjectCalls.incrementAndGet();
        }
    }

    public static final class FakeModelingView {
        private final FakeCompletePack pack;

        FakeModelingView(final FakeCompletePack pack) {
            this.pack = pack;
        }

        public FakeCompletePack getCompletePack() {
            return pack;
        }
    }

    private static final class CountingMissingClassLoader extends ClassLoader {
        final AtomicInteger findCalls = new AtomicInteger();

        CountingMissingClassLoader() {
            super(NativeTemporaryDeformMultiTargetTest.class.getClassLoader());
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            findCalls.incrementAndGet();
            throw new ClassNotFoundException(name);
        }
    }

    private static final class CountingGVectorLoader extends ClassLoader {
        final AtomicInteger gvecFindCalls = new AtomicInteger();
        private final byte[] gvecBytes = emitGVector2();
        private final byte[] refBytes = emitStubPointRef(
                ReviewedResourceTable.hostSymbol("canvasPosMethod"),
                ReviewedResourceTable.hostSymbol("moveCanvasMethod"));
        private final byte[] gridBytes = emitStubBezierGrid();
        private final byte[] cacheBytes = emitStubBezierCache();
        private final byte[] bezierPtBytes = emitStubBezierPt();

        CountingGVectorLoader() {
            super(NativeTemporaryDeformMultiTargetTest.class.getClassLoader());
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if ("com.live2d.graphics3d.type.GVector2".equals(name)) {
                gvecFindCalls.incrementAndGet();
                return defineClass(name, gvecBytes, 0, gvecBytes.length);
            }
            if ("fixture.StubArtMeshPointRef".equals(name)) {
                return defineClass(name, refBytes, 0, refBytes.length);
            }
            if ("com.live2d.cubism.doc.model.deformer.warp.bezier.CBezierGrid".equals(name)) {
                return defineClass(name, gridBytes, 0, gridBytes.length);
            }
            if ("fixture.StubBezierCache".equals(name)) {
                return defineClass(name, cacheBytes, 0, cacheBytes.length);
            }
            if ("fixture.StubBezierPt".equals(name)) {
                return defineClass(name, bezierPtBytes, 0, bezierPtBytes.length);
            }
            throw new ClassNotFoundException(name);
        }

        private static byte[] emitGVector2() {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/graphics3d/type/GVector2",
                    null,
                    "java/lang/Object",
                    null);
            w.visitField(Opcodes.ACC_PRIVATE, "x", "F", null, null).visitEnd();
            w.visitField(Opcodes.ACC_PRIVATE, "y", "F", null, null).visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.FLOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, "com/live2d/graphics3d/type/GVector2", "x", "F");
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.FLOAD, 2);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, "com/live2d/graphics3d/type/GVector2", "y", "F");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            for (final String[] getter : new String[][] {{"getX", "x"}, {"getY", "y"}}) {
                final MethodVisitor mv = w.visitMethod(Opcodes.ACC_PUBLIC, getter[0], "()F", null, null);
                mv.visitCode();
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, "com/live2d/graphics3d/type/GVector2", getter[1], "F");
                mv.visitInsn(Opcodes.FRETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }
            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitStubPointRef(final String canvasPosMethod, final String moveCanvasMethod) {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/StubArtMeshPointRef", null, "java/lang/Object", null);
            w.visitField(Opcodes.ACC_PRIVATE, "pos", "Lcom/live2d/graphics3d/type/GVector2;", null, null)
                    .visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitTypeInsn(Opcodes.NEW, "com/live2d/graphics3d/type/GVector2");
            ctor.visitInsn(Opcodes.DUP);
            ctor.visitVarInsn(Opcodes.FLOAD, 1);
            ctor.visitVarInsn(Opcodes.FLOAD, 2);
            ctor.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "com/live2d/graphics3d/type/GVector2", "<init>", "(FF)V", false);
            ctor.visitFieldInsn(
                    Opcodes.PUTFIELD, "fixture/StubArtMeshPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getPos = w.visitMethod(
                    Opcodes.ACC_PUBLIC, canvasPosMethod, "()Lcom/live2d/graphics3d/type/GVector2;", null, null);
            getPos.visitCode();
            getPos.visitVarInsn(Opcodes.ALOAD, 0);
            getPos.visitFieldInsn(
                    Opcodes.GETFIELD, "fixture/StubArtMeshPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            getPos.visitInsn(Opcodes.ARETURN);
            getPos.visitMaxs(0, 0);
            getPos.visitEnd();

            final MethodVisitor move = w.visitMethod(
                    Opcodes.ACC_PUBLIC, moveCanvasMethod, "(Lcom/live2d/graphics3d/type/GVector2;F)V", null, null);
            move.visitCode();
            move.visitVarInsn(Opcodes.ALOAD, 0);
            move.visitVarInsn(Opcodes.ALOAD, 1);
            move.visitFieldInsn(
                    Opcodes.PUTFIELD, "fixture/StubArtMeshPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            move.visitInsn(Opcodes.RETURN);
            move.visitMaxs(0, 0);
            move.visitEnd();

            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitStubBezierGrid() {
            final String internal = "com/live2d/cubism/doc/model/deformer/warp/bezier/CBezierGrid";
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "refs", "[[Ljava/lang/Object;", null, null)
                    .visitEnd();
            w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "projected", "[F", null, null)
                    .visitEnd();
            w.visitField(Opcodes.ACC_PUBLIC, "dirtyCalls", "I", null, null).visitEnd();
            w.visitField(Opcodes.ACC_PUBLIC, "updateCalls", "I", null, null).visitEnd();

            final MethodVisitor ctor =
                    w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "([[Ljava/lang/Object;[F)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "refs", "[[Ljava/lang/Object;");
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 2);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "projected", "[F");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getRefs =
                    w.visitMethod(Opcodes.ACC_PUBLIC, "getBezierPtRef", "()[[Ljava/lang/Object;", null, null);
            getRefs.visitCode();
            getRefs.visitVarInsn(Opcodes.ALOAD, 0);
            getRefs.visitFieldInsn(Opcodes.GETFIELD, internal, "refs", "[[Ljava/lang/Object;");
            getRefs.visitInsn(Opcodes.ARETURN);
            getRefs.visitMaxs(0, 0);
            getRefs.visitEnd();

            final MethodVisitor setDirty = w.visitMethod(Opcodes.ACC_PUBLIC, "setDirty", "()V", null, null);
            setDirty.visitCode();
            setDirty.visitVarInsn(Opcodes.ALOAD, 0);
            setDirty.visitInsn(Opcodes.DUP);
            setDirty.visitFieldInsn(Opcodes.GETFIELD, internal, "dirtyCalls", "I");
            setDirty.visitInsn(Opcodes.ICONST_1);
            setDirty.visitInsn(Opcodes.IADD);
            setDirty.visitFieldInsn(Opcodes.PUTFIELD, internal, "dirtyCalls", "I");
            setDirty.visitInsn(Opcodes.RETURN);
            setDirty.visitMaxs(0, 0);
            setDirty.visitEnd();

            final MethodVisitor update = w.visitMethod(Opcodes.ACC_PUBLIC, "update", "()V", null, null);
            update.visitCode();
            update.visitVarInsn(Opcodes.ALOAD, 0);
            update.visitInsn(Opcodes.DUP);
            update.visitFieldInsn(Opcodes.GETFIELD, internal, "updateCalls", "I");
            update.visitInsn(Opcodes.ICONST_1);
            update.visitInsn(Opcodes.IADD);
            update.visitFieldInsn(Opcodes.PUTFIELD, internal, "updateCalls", "I");
            update.visitInsn(Opcodes.RETURN);
            update.visitMaxs(0, 0);
            update.visitEnd();

            final MethodVisitor create =
                    w.visitMethod(Opcodes.ACC_PUBLIC, "createPointsOnBezier", "(II)[F", null, null);
            create.visitCode();
            create.visitVarInsn(Opcodes.ALOAD, 0);
            create.visitFieldInsn(Opcodes.GETFIELD, internal, "projected", "[F");
            create.visitInsn(Opcodes.ARETURN);
            create.visitMaxs(0, 0);
            create.visitEnd();

            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitStubBezierCache() {
            final String internal = "fixture/StubBezierCache";
            final String gridDesc = "Lcom/live2d/cubism/doc/model/deformer/warp/bezier/CBezierGrid;";
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "grid", gridDesc, null, null)
                    .visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + gridDesc + ")V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "grid", gridDesc);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getter = w.visitMethod(Opcodes.ACC_PUBLIC, "a", "()" + gridDesc, null, null);
            getter.visitCode();
            getter.visitVarInsn(Opcodes.ALOAD, 0);
            getter.visitFieldInsn(Opcodes.GETFIELD, internal, "grid", gridDesc);
            getter.visitInsn(Opcodes.ARETURN);
            getter.visitMaxs(0, 0);
            getter.visitEnd();

            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitStubBezierPt() {
            final String internal = "fixture/StubBezierPt";
            final String vecDesc = "Lcom/live2d/graphics3d/type/GVector2;";
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            w.visitField(Opcodes.ACC_PRIVATE, "anchor", vecDesc, null, null).visitEnd();

            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitTypeInsn(Opcodes.NEW, "com/live2d/graphics3d/type/GVector2");
            ctor.visitInsn(Opcodes.DUP);
            ctor.visitVarInsn(Opcodes.FLOAD, 1);
            ctor.visitVarInsn(Opcodes.FLOAD, 2);
            ctor.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "com/live2d/graphics3d/type/GVector2", "<init>", "(FF)V", false);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "anchor", vecDesc);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getAnchor = w.visitMethod(Opcodes.ACC_PUBLIC, "getAnchor", "()" + vecDesc, null, null);
            getAnchor.visitCode();
            getAnchor.visitVarInsn(Opcodes.ALOAD, 0);
            getAnchor.visitFieldInsn(Opcodes.GETFIELD, internal, "anchor", vecDesc);
            getAnchor.visitInsn(Opcodes.ARETURN);
            getAnchor.visitMaxs(0, 0);
            getAnchor.visitEnd();

            final MethodVisitor setAnchor =
                    w.visitMethod(Opcodes.ACC_PUBLIC, "setAnchor", "(" + vecDesc + ")V", null, null);
            setAnchor.visitCode();
            setAnchor.visitVarInsn(Opcodes.ALOAD, 0);
            setAnchor.visitVarInsn(Opcodes.ALOAD, 1);
            setAnchor.visitFieldInsn(Opcodes.PUTFIELD, internal, "anchor", vecDesc);
            setAnchor.visitInsn(Opcodes.RETURN);
            setAnchor.visitMaxs(0, 0);
            setAnchor.visitEnd();

            for (final String nullGetter : new String[] {"getCn", "getCs", "getCw", "getCe"}) {
                final MethodVisitor mv = w.visitMethod(Opcodes.ACC_PUBLIC, nullGetter, "()" + vecDesc, null, null);
                mv.visitCode();
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }

            w.visitEnd();
            return w.toByteArray();
        }
    }

    public static final class GuidAwareSource {
        private final String id;
        Object guid;
        final AtomicInteger updatedFlags = new AtomicInteger();

        GuidAwareSource(final String id, final Object guid) {
            this.id = id;
            this.guid = guid;
        }

        public String getId() {
            return id;
        }

        public Object getGuid() {
            return guid;
        }

        public void setUpdatedFlag() {
            updatedFlags.incrementAndGet();
        }
    }

    public static final class GuidRotationDeformer {
        private final GuidAwareSource source;
        private final FakeRotationForm form;

        GuidRotationDeformer(final GuidAwareSource source, final FakeRotationForm form) {
            this.source = source;
            this.form = form;
        }

        public GuidAwareSource getSource() {
            return source;
        }

        public FakeRotationForm getCurrentKeyform() {
            return form;
        }
    }

    public static final class GuidArtMesh {
        private final GuidAwareSource source;
        private final List<FakePointRef> refs;

        GuidArtMesh(final GuidAwareSource source, final List<FakePointRef> refs) {
            this.source = source;
            this.refs = refs;
        }

        public GuidAwareSource getSource() {
            return source;
        }

        public List<FakePointRef> getAllPointRefEx() {
            return refs;
        }
    }

    public static final class FakePointRefForm {
        private final List<FakePointRef> refs;

        FakePointRefForm(final List<FakePointRef> refs) {
            this.refs = refs;
        }

        public List<FakePointRef> getAllPointRefEx(final FakeModel ignoredModel) {
            return refs;
        }
    }

    public static final class FakeWarpDeformerSource {
        private final String id;
        private final int col;
        private final int row;
        final AtomicInteger updatedFlags = new AtomicInteger();

        FakeWarpDeformerSource(final String id, final int col, final int row) {
            this.id = id;
            this.col = col;
            this.row = row;
        }

        public String getId() {
            return id;
        }

        public int getCol() {
            return col;
        }

        public int getRow() {
            return row;
        }

        public void setUpdatedFlag() {
            updatedFlags.incrementAndGet();
        }
    }

    public static final class FakeWarpDeformerWithGrid {
        private final FakeWarpDeformerSource source;
        private final List<Object> refs;
        private final Object cache;

        FakeWarpDeformerWithGrid(final FakeWarpDeformerSource source, final List<Object> refs, final Object cache) {
            this.source = source;
            this.refs = refs;
            this.cache = cache;
        }

        public FakeWarpDeformerSource getSource() {
            return source;
        }

        public List<Object> getAllPointRefEx() {
            return refs;
        }

        public Object getBezierControllerCache(final int ignoredEditLevel) {
            return cache;
        }

        public List<Object> getBezierControllerCache_forEditor() {
            return List.of(cache);
        }
    }

    public static final class MinimalWarpDeformerSource {
        private final String id;
        private final int col;
        private final int row;

        MinimalWarpDeformerSource(final String id, final int col, final int row) {
            this.id = id;
            this.col = col;
            this.row = row;
        }

        public String getId() {
            return id;
        }

        public int getCol() {
            return col;
        }

        public int getRow() {
            return row;
        }
    }

    public static final class MinimalWarpDeformer {
        private final MinimalWarpDeformerSource source;
        private final List<Object> refs;

        MinimalWarpDeformer(final MinimalWarpDeformerSource source, final List<Object> refs) {
            this.source = source;
            this.refs = refs;
        }

        public MinimalWarpDeformerSource getSource() {
            return source;
        }

        public List<Object> getAllPointRefEx() {
            return refs;
        }

        public List<Object> getBezierControllerCache_forEditor() {
            return List.of();
        }
    }

    /** Tracks whether {@code com.live2d.type.Guid} static initialization was triggered. */
    public static final class DeferredGuidInitLoader extends ClassLoader {
        static final java.util.Map<ClassLoader, AtomicInteger> COUNTERS =
                new java.util.concurrent.ConcurrentHashMap<>();
        final AtomicInteger guidClinitCount = new AtomicInteger();
        private final java.util.Map<String, Class<?>> defined = new java.util.HashMap<>();

        DeferredGuidInitLoader() {
            super(NativeTemporaryDeformMultiTargetTest.class.getClassLoader());
            COUNTERS.put(this, guidClinitCount);
        }

        public static void recordGuidClinit(final Class<?> guidClass) {
            final AtomicInteger counter = COUNTERS.get(guidClass.getClassLoader());
            if (counter != null) {
                counter.incrementAndGet();
            }
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if ("com.live2d.type.Guid".equals(name) || "fixture.StubActionContext".equals(name)) {
                final Class<?> loaded = findClass(name);
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
            return super.loadClass(name, resolve);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final Class<?> cached = defined.get(name);
            if (cached != null) {
                return cached;
            }
            final byte[] bytes;
            if ("com.live2d.type.Guid".equals(name)) {
                bytes = emitTrackedGuid();
            } else if ("fixture.StubActionContext".equals(name)) {
                bytes = emitStubActionContext(ReviewedResourceTable.hostSymbol("editableForm"));
            } else {
                throw new ClassNotFoundException(name);
            }
            final Class<?> loaded = defineClass(name, bytes, 0, bytes.length);
            defined.put(name, loaded);
            return loaded;
        }

        private static byte[] emitTrackedGuid() {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/type/Guid", null, "java/lang/Object", null);
            final MethodVisitor clinit = w.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitLdcInsn(org.objectweb.asm.Type.getObjectType("com/live2d/type/Guid"));
            clinit.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    DeferredGuidInitLoader.class.getName().replace('.', '/'),
                    "recordGuidClinit",
                    "(Ljava/lang/Class;)V",
                    false);
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitStubActionContext(final String editableFormMethod) {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/StubActionContext", null, "java/lang/Object", null);
            w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "form", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/Object;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, "fixture/StubActionContext", "form", "Ljava/lang/Object;");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor resolve = w.visitMethod(
                    Opcodes.ACC_PUBLIC, editableFormMethod, "(Lcom/live2d/type/Guid;Z)Ljava/lang/Object;", null, null);
            resolve.visitCode();
            resolve.visitVarInsn(Opcodes.ALOAD, 0);
            resolve.visitFieldInsn(Opcodes.GETFIELD, "fixture/StubActionContext", "form", "Ljava/lang/Object;");
            resolve.visitInsn(Opcodes.ARETURN);
            resolve.visitMaxs(0, 0);
            resolve.visitEnd();
            w.visitEnd();
            return w.toByteArray();
        }
    }

    /** Defines synthetic Cubism host types matching temporary-deform.json so MethodHandle bindings resolve. */
    private static final class BoundHostLoader extends ClassLoader {
        private final java.util.Map<String, Class<?>> defined = new java.util.HashMap<>();

        BoundHostLoader() {
            super(NativeTemporaryDeformMultiTargetTest.class.getClassLoader());
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final Class<?> cached = defined.get(name);
            if (cached != null) {
                return cached;
            }
            final byte[] bytes =
                    switch (name) {
                        case "com.live2d.graphics3d.type.GVector2" -> CountingGVectorLoader.emitGVector2();
                        case "com.live2d.doc.selection.IPointRefEx" -> emitPointRefInterface();
                        case "fixture.BoundPointRef" -> emitBoundPointRef();
                        case "com.live2d.type.Guid" -> emitEmptyClass("com/live2d/type/Guid", "java/lang/Object");
                        case "com.live2d.type.CDrawableGuid" ->
                            emitEmptyClass("com/live2d/type/CDrawableGuid", "com/live2d/type/Guid");
                        case "com.live2d.type.CParameterControllableGuid" ->
                            emitEmptyClass("com/live2d/type/CParameterControllableGuid", "com/live2d/type/Guid");
                        case "com.live2d.cubism.doc.model.ACForm" ->
                            emitEmptyClass("com/live2d/cubism/doc/model/ACForm", "java/lang/Object");
                        case "com.live2d.cubism.doc.model.drawable.ACDrawableSource" ->
                            emitGuidHolder(
                                    "com/live2d/cubism/doc/model/drawable/ACDrawableSource",
                                    "com/live2d/type/CDrawableGuid");
                        case "com.live2d.cubism.doc.model.ACParameterControllableSource" ->
                            emitGuidHolder(
                                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                                    "com/live2d/type/CParameterControllableGuid");
                        case "com.live2d.cubism.view.context.actionManager.b" -> emitActionManagerBase();
                        default -> throw new ClassNotFoundException(name);
                    };
            final Class<?> loaded = defineClass(name, bytes, 0, bytes.length);
            defined.put(name, loaded);
            return loaded;
        }

        private static byte[] emitEmptyClass(final String internalName, final String superName) {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superName, null);
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitPointRefInterface() {
            final ClassWriter w = new ClassWriter(0);
            w.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                    "com/live2d/doc/selection/IPointRefEx",
                    null,
                    "java/lang/Object",
                    null);
            w.visitMethod(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                            "e",
                            "()Lcom/live2d/graphics3d/type/GVector2;",
                            null,
                            null)
                    .visitEnd();
            w.visitMethod(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                            "a",
                            "(Lcom/live2d/graphics3d/type/GVector2;F)V",
                            null,
                            null)
                    .visitEnd();
            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitBoundPointRef() {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/BoundPointRef", null, "java/lang/Object", new String[] {
                "com/live2d/doc/selection/IPointRefEx"
            });
            w.visitField(Opcodes.ACC_PRIVATE, "pos", "Lcom/live2d/graphics3d/type/GVector2;", null, null)
                    .visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitTypeInsn(Opcodes.NEW, "com/live2d/graphics3d/type/GVector2");
            ctor.visitInsn(Opcodes.DUP);
            ctor.visitVarInsn(Opcodes.FLOAD, 1);
            ctor.visitVarInsn(Opcodes.FLOAD, 2);
            ctor.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "com/live2d/graphics3d/type/GVector2", "<init>", "(FF)V", false);
            ctor.visitFieldInsn(
                    Opcodes.PUTFIELD, "fixture/BoundPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getPos =
                    w.visitMethod(Opcodes.ACC_PUBLIC, "e", "()Lcom/live2d/graphics3d/type/GVector2;", null, null);
            getPos.visitCode();
            getPos.visitVarInsn(Opcodes.ALOAD, 0);
            getPos.visitFieldInsn(
                    Opcodes.GETFIELD, "fixture/BoundPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            getPos.visitInsn(Opcodes.ARETURN);
            getPos.visitMaxs(0, 0);
            getPos.visitEnd();

            final MethodVisitor move =
                    w.visitMethod(Opcodes.ACC_PUBLIC, "a", "(Lcom/live2d/graphics3d/type/GVector2;F)V", null, null);
            move.visitCode();
            move.visitVarInsn(Opcodes.ALOAD, 0);
            move.visitVarInsn(Opcodes.ALOAD, 1);
            move.visitFieldInsn(
                    Opcodes.PUTFIELD, "fixture/BoundPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            move.visitInsn(Opcodes.RETURN);
            move.visitMaxs(0, 0);
            move.visitEnd();

            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitGuidHolder(final String internalName, final String guidInternalName) {
            final String guidDesc = "L" + guidInternalName + ";";
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "guid", guidDesc, null, null)
                    .visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + guidDesc + ")V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internalName, "guid", guidDesc);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getGuid = w.visitMethod(Opcodes.ACC_PUBLIC, "getGuid", "()" + guidDesc, null, null);
            getGuid.visitCode();
            getGuid.visitVarInsn(Opcodes.ALOAD, 0);
            getGuid.visitFieldInsn(Opcodes.GETFIELD, internalName, "guid", guidDesc);
            getGuid.visitInsn(Opcodes.ARETURN);
            getGuid.visitMaxs(0, 0);
            getGuid.visitEnd();
            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitActionManagerBase() {
            final String internal = "com/live2d/cubism/view/context/actionManager/b";
            final String formDesc = "Lcom/live2d/cubism/doc/model/ACForm;";
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "form", formDesc, null, null)
                    .visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + formDesc + ")V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "form", formDesc);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor resolve =
                    w.visitMethod(Opcodes.ACC_PUBLIC, "a", "(Lcom/live2d/type/Guid;Z)" + formDesc, null, null);
            resolve.visitCode();
            resolve.visitVarInsn(Opcodes.ALOAD, 0);
            resolve.visitFieldInsn(Opcodes.GETFIELD, internal, "form", formDesc);
            resolve.visitInsn(Opcodes.ARETURN);
            resolve.visitMaxs(0, 0);
            resolve.visitEnd();
            w.visitEnd();
            return w.toByteArray();
        }
    }
}
