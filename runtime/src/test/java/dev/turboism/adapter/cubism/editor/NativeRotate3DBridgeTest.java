package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.bridge.*;
import dev.turboism.adapter.cubism.editor.model.ModelExtensionLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRotate3DReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRotate3DWriteSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Rotate3D;
import dev.turboism.sdk.cubism.model.Rotate3DBinding;
import dev.turboism.sdk.cubism.model.Rotate3DConfig;
import dev.turboism.sdk.cubism.model.Rotate3DKeyformScope;
import dev.turboism.sdk.cubism.model.Rotate3DMethod;
import dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class NativeRotate3DBridgeTest {

    @Test
    void configSpecAndBindingSpecValidateInvariants() {
        final Rotate3DConfig.Spec validConfig = defaultConfig();
        assertTrue(validConfig.depthEstimationEnabled());
        assertTrue(validConfig.symmetryX());
        assertFalse(validConfig.symmetryY());
        assertEquals(Rotate3DMethod.YX_ORDER, validConfig.rotationMethod());
        assertEquals(Rotate3DKeyformScope.ALL_KEYFORMS, validConfig.keyformScope());

        // Non-finite float rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new Rotate3DConfig.Spec(
                        Float.NaN,
                        0.0F,
                        0.0F,
                        0.0F,
                        0.0F,
                        0.0F,
                        30.0F,
                        30.0F,
                        Rotate3DMethod.YX_ORDER,
                        false,
                        false,
                        false,
                        Rotate3DKeyformScope.ALL_KEYFORMS));

        // BindingSpec requires at least one parameter and distinct X/Y
        assertThrows(
                IllegalArgumentException.class,
                () -> new Rotate3D.BindingSpec("WarpHead", null, null, validConfig, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Rotate3D.BindingSpec(
                        "WarpHead",
                        new ParameterId("ParamAngleX"),
                        new ParameterId("ParamAngleX"),
                        validConfig,
                        false));
    }

    @Test
    void failsClosedWhenRotate3DCapabilityIsNotAuthorized() {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                "fixture",
                Set.of("cubism.editor-model.objects.read"),
                Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                List.of(method(
                        "cubism.editor-model.objects.read.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                NativeRotate3DBridgeTest.class.getClassLoader());
        final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null);
        assertThrows(UnsupportedOperationException.class, () -> access.rotate3d("model-1", new Object(), new Object()));
    }

    @Test
    void unauthorizedRotate3DWritesRejectBeforePublishingBeforeVeto() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.rotate3d.authorder");
            owner.activate();

            final AtomicInteger interceptCalls = new AtomicInteger();
            broker.subscribe(owner.key(), ModelExtensionLifecycleEvent.BeforeVeto.class, e -> {
                interceptCalls.incrementAndGet();
                e.cancel("vetoed by subscriber");
            });

            final ModelExtensionLifecycleEvents lifecycle = new ModelExtensionLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            final List<StaticSelector> selectors = new ArrayList<>();
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.model.parameter-set",
                    ReadOnlyRotate3DModel.class,
                    "parameterSet",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.parameter-set.parameters",
                    ReadOnlyRotate3DParamSet.class,
                    "parameters",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.all-deformers",
                    ReadOnlyRotate3DModelSource.class,
                    "allDeformers",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.all-art-meshes",
                    ReadOnlyRotate3DModelSource.class,
                    "allArtMeshes",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.all-art-paths",
                    ReadOnlyRotate3DModelSource.class,
                    "allArtPaths",
                    "()Ljava/util/List;"));
            final Set<String> realAliases = Set.of(
                    "cubism.editor-model.model.parameter-set",
                    "cubism.editor-model.parameter-set.parameters",
                    "cubism.editor-model.model-source.all-deformers",
                    "cubism.editor-model.model-source.all-art-meshes",
                    "cubism.editor-model.model-source.all-art-paths");
            for (final String alias : EditorRotate3DReadSelectorContract.REQUIRED_ALIASES) {
                if (!realAliases.contains(alias)) {
                    selectors.add(EditorTestFixtures.method(alias, Object.class, "toString", "()Ljava/lang/String;"));
                }
            }

            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorRotate3DReadSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(EditorRotate3DReadSelectorContract.CAPABILITY_ID),
                    Map.of(
                            EditorRotate3DReadSelectorContract.CAPABILITY_ID,
                            List.copyOf(EditorRotate3DReadSelectorContract.REQUIRED_ALIASES)),
                    selectors,
                    NativeRotate3DBridgeTest.class.getClassLoader());
            final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null);
            access.bindModelExtensionLifecycleEvents(lifecycle);

            final Rotate3D rotate3d =
                    access.rotate3d("model-1", new ReadOnlyRotate3DModelSource(), new ReadOnlyRotate3DModel());
            final Rotate3DConfig.Spec config = new Rotate3DConfig.Spec(
                    0.5F,
                    0.0F,
                    0.0F,
                    0.0F,
                    0.0F,
                    0.1F,
                    30.0F,
                    30.0F,
                    Rotate3DMethod.YX_ORDER,
                    true,
                    true,
                    false,
                    Rotate3DKeyformScope.ALL_KEYFORMS);

            final UnsupportedOperationException applyError = assertThrows(
                    UnsupportedOperationException.class,
                    () -> rotate3d.applyBinding(
                            new Rotate3D.BindingSpec("WarpHead", new ParameterId("ParamAngleX"), null, config, false)));
            assertTrue(applyError.getMessage().contains("3D Rotation authoring"));

            final UnsupportedOperationException removeError =
                    assertThrows(UnsupportedOperationException.class, () -> rotate3d.removeBinding("WarpHead"));
            assertTrue(removeError.getMessage().contains("3D Rotation authoring"));

            assertEquals(
                    0, interceptCalls.get(), "Unauthorized Rotate3D writes must not invoke BeforeVeto subscribers");
        } finally {
            scheduler.shutdown();
        }
    }

    public static final class ReadOnlyRotate3DModelSource {
        public List<Object> allDeformers() {
            return List.of();
        }

        public List<Object> allArtMeshes() {
            return List.of();
        }

        public List<Object> allArtPaths() {
            return List.of();
        }
    }

    public static final class ReadOnlyRotate3DParamSet {
        public List<Object> parameters() {
            return List.of();
        }
    }

    public static final class ReadOnlyRotate3DModel {
        private final ReadOnlyRotate3DParamSet paramSet = new ReadOnlyRotate3DParamSet();

        public Object parameterSet() {
            return paramSet;
        }
    }

    @Test
    void singleAxisXBindingWritesNonNullSentinelAndReadsBackEmptyYAxis() {
        final FakeHost host = new FakeHost();
        final FakeWriter writer = new FakeWriter();
        final Rotate3D rotate3d = openRotate3D(host, writer);

        rotate3d.applyBinding(
                new Rotate3D.BindingSpec("WarpHead", new ParameterId("ParamAngleX"), null, defaultConfig(), false));

        assertEquals(1, writer.applyCount);
        final FakeRotate3DExtension ext = host.singleExtension();
        assertSame(host.paramX.source.guid, ext.mappedParameterGuid0);
        assertSame(FakeParameterGuid.NOT_INITIALIZED, ext.mappedParameterGuid1);
        assertEquals(1, ext.updateKeyformsCount);

        final List<Rotate3DBinding> bindings = rotate3d.bindings();
        assertEquals(1, bindings.size());
        assertEquals("WarpHead", bindings.get(0).targetId());
        assertEquals(
                Optional.of(new ParameterId("ParamAngleX")), bindings.get(0).xParameterId());
        assertEquals(Optional.empty(), bindings.get(0).yParameterId());
    }

    @Test
    void singleAxisYBindingWritesNonNullSentinelAndReadsBackEmptyXAxis() {
        final FakeHost host = new FakeHost();
        final FakeWriter writer = new FakeWriter();
        final Rotate3D rotate3d = openRotate3D(host, writer);

        rotate3d.applyBinding(
                new Rotate3D.BindingSpec("WarpHead", null, new ParameterId("ParamAngleY"), defaultConfig(), false));

        assertEquals(1, writer.applyCount);
        final FakeRotate3DExtension ext = host.singleExtension();
        assertSame(FakeParameterGuid.NOT_INITIALIZED, ext.mappedParameterGuid0);
        assertSame(host.paramY.source.guid, ext.mappedParameterGuid1);
        assertEquals(1, ext.updateKeyformsCount);

        final List<Rotate3DBinding> bindings = rotate3d.bindings();
        assertEquals(1, bindings.size());
        assertEquals(Optional.empty(), bindings.get(0).xParameterId());
        assertEquals(
                Optional.of(new ParameterId("ParamAngleY")), bindings.get(0).yParameterId());
    }

    @Test
    void dualAxisBindingWritesBothRealParameterGuidsAndReadsBackBoth() {
        final FakeHost host = new FakeHost();
        final FakeWriter writer = new FakeWriter();
        final Rotate3D rotate3d = openRotate3D(host, writer);

        rotate3d.applyBinding(new Rotate3D.BindingSpec(
                "WarpHead", new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY"), defaultConfig(), false));

        assertEquals(1, writer.applyCount);
        final FakeRotate3DExtension ext = host.singleExtension();
        assertSame(host.paramX.source.guid, ext.mappedParameterGuid0);
        assertSame(host.paramY.source.guid, ext.mappedParameterGuid1);

        final List<Rotate3DBinding> bindings = rotate3d.bindings();
        assertEquals(1, bindings.size());
        assertEquals(
                Optional.of(new ParameterId("ParamAngleX")), bindings.get(0).xParameterId());
        assertEquals(
                Optional.of(new ParameterId("ParamAngleY")), bindings.get(0).yParameterId());
    }

    @Test
    void resetDepthBufferFlagControlsHostResetDepthBufferInvocation() {
        final FakeHost host = new FakeHost();
        final FakeWriter writer = new FakeWriter();
        final Rotate3D rotate3d = openRotate3D(host, writer);

        // Initial binding with resetDepthBuffer = false should not invoke resetDepthBuffer()
        rotate3d.applyBinding(new Rotate3D.BindingSpec(
                "WarpHead", new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY"), defaultConfig(), false));

        final FakeRotate3DExtension ext = host.singleExtension();
        ext.depthEstimationData = "cached-depth-map";
        assertEquals(0, ext.resetDepthBufferCount);
        assertEquals(1, ext.updateKeyformsCount);

        // Updating with resetDepthBuffer = false preserves cached depthEstimationData
        rotate3d.applyBinding(new Rotate3D.BindingSpec(
                "WarpHead", new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY"), defaultConfig(), false));

        assertEquals(0, ext.resetDepthBufferCount);
        assertEquals("cached-depth-map", ext.depthEstimationData);
        assertEquals(2, ext.updateKeyformsCount);

        // Updating with resetDepthBuffer = true invokes resetDepthBuffer() exactly once and clears cache
        rotate3d.applyBinding(new Rotate3D.BindingSpec(
                "WarpHead", new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY"), defaultConfig(), true));

        assertEquals(1, ext.resetDepthBufferCount);
        assertNull(ext.depthEstimationData);
        assertEquals(3, ext.updateKeyformsCount);
    }

    @Test
    void failsFastWhenCompanionOrSentinelIsNullWithoutMutating() {
        final FakeHost host = new FakeHost();
        final FakeWriter writer = new FakeWriter();
        final Rotate3D rotate3d = openRotate3D(host, writer);

        final FakeParameterGuid.CompanionType originalCompanion = FakeParameterGuid.Companion;
        try {
            FakeParameterGuid.Companion = null;
            assertThrows(
                    IllegalStateException.class,
                    () -> rotate3d.applyBinding(new Rotate3D.BindingSpec(
                            "WarpHead", new ParameterId("ParamAngleX"), null, defaultConfig(), false)));
            assertEquals(0, writer.applyCount);
            assertTrue(host.warpSource.extensions.isEmpty());

            FakeParameterGuid.Companion = new FakeParameterGuid.CompanionType(null);
            assertThrows(
                    IllegalStateException.class,
                    () -> rotate3d.applyBinding(new Rotate3D.BindingSpec(
                            "WarpHead", null, new ParameterId("ParamAngleY"), defaultConfig(), false)));
            assertEquals(0, writer.applyCount);
            assertTrue(host.warpSource.extensions.isEmpty());
        } finally {
            FakeParameterGuid.Companion = originalCompanion;
        }
    }

    private static Rotate3DConfig.Spec defaultConfig() {
        return new Rotate3DConfig.Spec(
                0.5F,
                0.0F,
                0.0F,
                0.0F,
                0.0F,
                0.1F,
                30.0F,
                30.0F,
                Rotate3DMethod.YX_ORDER,
                true,
                true,
                false,
                Rotate3DKeyformScope.ALL_KEYFORMS);
    }

    private static Rotate3D openRotate3D(final FakeHost host, final FakeWriter writer) {
        final VerifiedMemberResolver resolver = host.resolver();
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(writer, resolver, (s, l) -> {});
        final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, runtime);
        return access.rotate3d("model-1", host.modelSource, host.model);
    }

    static final class FakeWriter implements EditorAuthoringWriter {
        int applyCount;
        FakeGroupEdit lastEdit;

        @Override
        public void apply(final EditorAuthoringWrite write) {
            applyCount++;
            lastEdit = new FakeGroupEdit();
            final var contribution = write.contribution(() -> true);
            contribution.undoAdmission().admit(lastEdit, write.label());
            contribution.mutation().run();
            assertTrue(contribution.applied().getAsBoolean(), "postcondition must hold after mutation");
            contribution.afterCommit().run();
        }
    }

    public static final class FakeGroupEdit {
        final List<Object> undos = new ArrayList<>();

        public boolean add(final Object undo, final boolean flag) {
            undos.add(undo);
            return true;
        }
    }

    public interface FakeUndoListener {
        void onUndo();
    }

    public static final class FakeUndo {
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public FakeUndo(final String label, final Object target, final Object unused) {}

        public FakeUndo(
                final FakeWarpSource source, final FakeRotate3DExtension ext, final int idx, final boolean add) {}

        public boolean addListener(final FakeUndoListener listener) {
            listeners.add(listener);
            return true;
        }
    }

    public static final class FakeId {
        final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String getIdString() {
            return value;
        }
    }

    public static final class FakeParameterGuid {
        static final FakeParameterGuid NOT_INITIALIZED = new FakeParameterGuid("00000000-0000-0000-0000-000000000000");
        public static CompanionType Companion = new CompanionType(NOT_INITIALIZED);

        final String value;

        FakeParameterGuid(final String value) {
            this.value = value;
        }

        public String getGuidString() {
            return value;
        }

        public static final class CompanionType {
            private final FakeParameterGuid notInitialized;

            CompanionType(final FakeParameterGuid notInitialized) {
                this.notInitialized = notInitialized;
            }

            public FakeParameterGuid a() {
                return notInitialized;
            }
        }
    }

    public static final class FakeHandler {
        public FakeUndo createKeyformUndo(final String label) {
            return new FakeUndo(label, this, null);
        }
    }

    public static class FakeControllableSource {
        final FakeId id;
        final List<Object> extensions = new ArrayList<>();
        final FakeHandler handler = new FakeHandler();

        FakeControllableSource(final String id) {
            this.id = new FakeId(id);
        }

        public FakeId getId() {
            return id;
        }

        public List<Object> getExtensions() {
            return extensions;
        }

        public void addExtension(final Object ext) {
            extensions.add(ext);
        }

        public void removeExtension(final Object ext) {
            extensions.remove(ext);
        }

        public FakeHandler getHandler() {
            return handler;
        }
    }

    public static final class FakeWarpSource extends FakeControllableSource {
        FakeWarpSource(final String id) {
            super(id);
        }
    }

    public static final class FakeRotationSource extends FakeControllableSource {
        FakeRotationSource(final String id) {
            super(id);
        }
    }

    public static final class FakeArtMeshSource extends FakeControllableSource {
        FakeArtMeshSource(final String id) {
            super(id);
        }
    }

    public static final class FakeArtPathSource extends FakeControllableSource {
        FakeArtPathSource(final String id) {
            super(id);
        }
    }

    public static final class FakeParamSource {
        final FakeParameterGuid guid;

        FakeParamSource(final String guid) {
            this.guid = new FakeParameterGuid(guid);
        }

        public FakeParameterGuid getGuid() {
            return guid;
        }
    }

    public static final class FakeParam {
        final FakeId id;
        final FakeParamSource source;

        FakeParam(final String id, final String guid) {
            this.id = new FakeId(id);
            this.source = new FakeParamSource(guid);
        }

        public FakeId getId() {
            return id;
        }

        public FakeParamSource getSource() {
            return source;
        }
    }

    public static final class FakeParamSet {
        final List<FakeParam> params;

        FakeParamSet(final List<FakeParam> params) {
            this.params = params;
        }

        public List<FakeParam> getParameters() {
            return params;
        }
    }

    public static final class FakeModel {
        final FakeParamSet paramSet;

        FakeModel(final List<FakeParam> params) {
            this.paramSet = new FakeParamSet(params);
        }

        public FakeParamSet getParameterSet() {
            return paramSet;
        }
    }

    public static final class FakeModelSource {
        final List<FakeControllableSource> deformers;
        final List<FakeControllableSource> artMeshes = List.of();
        final List<FakeControllableSource> artPaths = List.of();
        int updatedInstances;

        FakeModelSource(final List<FakeControllableSource> deformers) {
            this.deformers = deformers;
        }

        public List<FakeControllableSource> getAllDeformers() {
            return deformers;
        }

        public List<FakeControllableSource> getAllArtMeshes() {
            return artMeshes;
        }

        public List<FakeControllableSource> getAllArtPaths() {
            return artPaths;
        }

        public void updateInstances() {
            updatedInstances++;
        }
    }

    public static final class FakeCompletePack {}

    public static final class FakeView {
        final FakeCompletePack completePack = new FakeCompletePack();

        public FakeCompletePack getCompletePack() {
            return completePack;
        }
    }

    public static final class FakeModelingDocument {
        final FakeView view = new FakeView();

        public FakeView getLastActiveView() {
            return view;
        }
    }

    public static final class FakeAppController {
        static FakeAppController current;
        final FakeModelingDocument document = new FakeModelingDocument();

        public static FakeAppController getInstance() {
            return current;
        }

        public FakeModelingDocument getCurrentDocument() {
            return document;
        }
    }

    public static final class FakeRotationMethod {
        public static final FakeRotationMethod XY_ORDER = new FakeRotationMethod();
        public static final FakeRotationMethod YX_ORDER = new FakeRotationMethod();
        public static final FakeRotationMethod ARBITRARY_AXIS = new FakeRotationMethod();
    }

    public static final class FakeKeyformFilterKind {
        public static final FakeKeyformFilterKind ALL_KEYFORMS = new FakeKeyformFilterKind();
        public static final FakeKeyformFilterKind X_DIRECTION = new FakeKeyformFilterKind();
        public static final FakeKeyformFilterKind Y_DIRECTION = new FakeKeyformFilterKind();
        public static final FakeKeyformFilterKind CORNERS = new FakeKeyformFilterKind();
    }

    public static final class FakeRotate3DExtension {
        float perspective;
        float cameraX;
        float cameraY;
        float centerX;
        float centerY;
        float zOffset;
        float rotationRangeX;
        float rotationRangeY;
        boolean symmetryX;
        boolean symmetryY;
        boolean depthEstimationEnabled;
        FakeRotationMethod rotationMethod = FakeRotationMethod.XY_ORDER;
        FakeKeyformFilterKind keyformFilterKind = FakeKeyformFilterKind.ALL_KEYFORMS;
        FakeParameterGuid mappedParameterGuid0 = FakeParameterGuid.NOT_INITIALIZED;
        FakeParameterGuid mappedParameterGuid1 = FakeParameterGuid.NOT_INITIALIZED;
        Object depthEstimationData;
        int resetDepthBufferCount;
        int updateKeyformsCount;

        public FakeRotate3DExtension(final FakeWarpSource target) {}

        public float getPerspective() {
            return perspective;
        }

        public void setPerspective(final float value) {
            this.perspective = value;
        }

        public float getCameraX() {
            return cameraX;
        }

        public void setCameraX(final float value) {
            this.cameraX = value;
        }

        public float getCameraY() {
            return cameraY;
        }

        public void setCameraY(final float value) {
            this.cameraY = value;
        }

        public float getCenterX() {
            return centerX;
        }

        public void setCenterX(final float value) {
            this.centerX = value;
        }

        public float getCenterY() {
            return centerY;
        }

        public void setCenterY(final float value) {
            this.centerY = value;
        }

        public float getZOffset() {
            return zOffset;
        }

        public void setZOffset(final float value) {
            this.zOffset = value;
        }

        public float getRotationRangeX() {
            return rotationRangeX;
        }

        public void setRotationRangeX(final float value) {
            this.rotationRangeX = value;
        }

        public float getRotationRangeY() {
            return rotationRangeY;
        }

        public void setRotationRangeY(final float value) {
            this.rotationRangeY = value;
        }

        public boolean isSymmetryX() {
            return symmetryX;
        }

        public void setSymmetryX(final boolean value) {
            this.symmetryX = value;
        }

        public boolean isSymmetryY() {
            return symmetryY;
        }

        public void setSymmetryY(final boolean value) {
            this.symmetryY = value;
        }

        public boolean isDepthEstimationEnabled() {
            return depthEstimationEnabled;
        }

        public void setDepthEstimationEnabled(final boolean value) {
            this.depthEstimationEnabled = value;
        }

        public FakeRotationMethod getRotationMethod() {
            return rotationMethod;
        }

        public void setRotationMethod(final FakeRotationMethod value) {
            this.rotationMethod = Objects.requireNonNull(value, "rotationMethod");
        }

        public FakeKeyformFilterKind getKeyformFilterKind() {
            return keyformFilterKind;
        }

        public void setKeyformFilterKind(final FakeKeyformFilterKind value) {
            this.keyformFilterKind = Objects.requireNonNull(value, "keyformFilterKind");
        }

        public FakeParameterGuid getMappedParameterGuid0() {
            return mappedParameterGuid0;
        }

        /** Mirrors Kotlin Intrinsics.checkNotNullParameter in CRotate3DExtension.setMappedParameterGuid0. */
        public void setMappedParameterGuid0(final FakeParameterGuid value) {
            this.mappedParameterGuid0 = Objects.requireNonNull(value, "mappedParameterGuid0");
        }

        public FakeParameterGuid getMappedParameterGuid1() {
            return mappedParameterGuid1;
        }

        /** Mirrors Kotlin Intrinsics.checkNotNullParameter in CRotate3DExtension.setMappedParameterGuid1. */
        public void setMappedParameterGuid1(final FakeParameterGuid value) {
            this.mappedParameterGuid1 = Objects.requireNonNull(value, "mappedParameterGuid1");
        }

        public void resetDepthBuffer() {
            resetDepthBufferCount++;
            depthEstimationData = null;
        }

        public void updateKeyforms(final FakeCompletePack completePack) {
            Objects.requireNonNull(completePack, "completePack");
            updateKeyformsCount++;
        }
    }

    private static StaticSelector ctor(final String alias, final Class<?> owner, final String descriptor) {
        return StaticSelector.constructor(alias, internal(owner), descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static StaticSelector staticField(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.field(
                alias, internal(owner), name, descriptor, StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC);
    }

    private static StaticSelector staticMethod(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.staticMethod(alias, internal(owner), name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static final class FakeHost {
        final FakeWarpSource warpSource = new FakeWarpSource("WarpHead");
        final FakeParam paramX = new FakeParam("ParamAngleX", "guid-param-x");
        final FakeParam paramY = new FakeParam("ParamAngleY", "guid-param-y");
        final FakeModel model = new FakeModel(List.of(paramX, paramY));
        final FakeModelSource modelSource = new FakeModelSource(List.of(warpSource));
        final FakeAppController appController = new FakeAppController();

        FakeHost() {
            FakeAppController.current = appController;
        }

        FakeRotate3DExtension singleExtension() {
            assertEquals(1, warpSource.extensions.size());
            final Object ext = warpSource.extensions.get(0);
            assertNotNull(ext);
            return (FakeRotate3DExtension) ext;
        }

        VerifiedMemberResolver resolver() {
            final List<StaticSelector> selectors = List.of(
                    staticMethod(
                            "cubism.editor-model.app-controller.instance",
                            FakeAppController.class,
                            "getInstance",
                            "()L" + internal(FakeAppController.class) + ";"),
                    method(
                            "cubism.editor-model.app-controller.current-document",
                            FakeAppController.class,
                            "getCurrentDocument",
                            "()L" + internal(FakeModelingDocument.class) + ";"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.modeling-document.class", internal(FakeModelingDocument.class)),
                    method(
                            "cubism.editor-model.modeling-document.last-active-view",
                            FakeModelingDocument.class,
                            "getLastActiveView",
                            "()L" + internal(FakeView.class) + ";"),
                    method(
                            "cubism.editor-model.view.complete-pack",
                            FakeView.class,
                            "getCompletePack",
                            "()L" + internal(FakeCompletePack.class) + ";"),
                    method(
                            "cubism.editor-model.model-source.all-deformers",
                            FakeModelSource.class,
                            "getAllDeformers",
                            "()Ljava/util/List;"),
                    method(
                            "cubism.editor-model.model-source.all-art-meshes",
                            FakeModelSource.class,
                            "getAllArtMeshes",
                            "()Ljava/util/List;"),
                    method(
                            "cubism.editor-model.model-source.all-art-paths",
                            FakeModelSource.class,
                            "getAllArtPaths",
                            "()Ljava/util/List;"),
                    method(
                            "cubism.editor-model.model-source.update-instances",
                            FakeModelSource.class,
                            "updateInstances",
                            "()V"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.warp-source.class", internal(FakeWarpSource.class)),
                    StaticSelector.classSelector(
                            "cubism.editor-model.rotation-source.class", internal(FakeRotationSource.class)),
                    StaticSelector.classSelector(
                            "cubism.editor-model.art-mesh-source.class", internal(FakeArtMeshSource.class)),
                    StaticSelector.classSelector(
                            "cubism.editor-model.art-path-source.class", internal(FakeArtPathSource.class)),
                    method(
                            "cubism.editor-model.model.parameter-set",
                            FakeModel.class,
                            "getParameterSet",
                            "()L" + internal(FakeParamSet.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-set.parameters",
                            FakeParamSet.class,
                            "getParameters",
                            "()Ljava/util/List;"),
                    StaticSelector.classSelector("cubism.editor-model.parameter.class", internal(FakeParam.class)),
                    method(
                            "cubism.editor-model.parameter.source",
                            FakeParam.class,
                            "getSource",
                            "()L" + internal(FakeParamSource.class) + ";"),
                    method(
                            "cubism.editor-model.parameter.id",
                            FakeParam.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-source.guid",
                            FakeParamSource.class,
                            "getGuid",
                            "()L" + internal(FakeParameterGuid.class) + ";"),
                    staticField(
                            "cubism.editor-model.parameter-guid.companion",
                            FakeParameterGuid.class,
                            "Companion",
                            "L" + internal(FakeParameterGuid.CompanionType.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-guid.not-initialized",
                            FakeParameterGuid.CompanionType.class,
                            "a",
                            "()L" + internal(FakeParameterGuid.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.id",
                            FakeControllableSource.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.extensions",
                            FakeControllableSource.class,
                            "getExtensions",
                            "()Ljava/util/List;"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.add-extension",
                            FakeControllableSource.class,
                            "addExtension",
                            "(Ljava/lang/Object;)V"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.remove-extension",
                            FakeControllableSource.class,
                            "removeExtension",
                            "(Ljava/lang/Object;)V"),
                    method(
                            "cubism.editor-model.parameter-controllable-source.handler",
                            FakeControllableSource.class,
                            "getHandler",
                            "()L" + internal(FakeHandler.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
                            FakeHandler.class,
                            "createKeyformUndo",
                            "(Ljava/lang/String;)L" + internal(FakeUndo.class) + ";"),
                    ctor(
                            "cubism.editor-model.undo-add-remove-extension.create",
                            FakeUndo.class,
                            "(L" + internal(FakeWarpSource.class) + ";L" + internal(FakeRotate3DExtension.class)
                                    + ";IZ)V"),
                    ctor(
                            "cubism.editor-model.simple-undo.create",
                            FakeUndo.class,
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"),
                    method("cubism.editor-model.undo.add", FakeGroupEdit.class, "add", "(Ljava/lang/Object;Z)Z"),
                    method(
                            "cubism.editor-model.undo.add-listener",
                            FakeUndo.class,
                            "addListener",
                            "(L" + internal(FakeUndoListener.class) + ";)Z"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.undo-listener.class", internal(FakeUndoListener.class)),
                    method("cubism.editor-model.id.value", FakeId.class, "getIdString", "()Ljava/lang/String;"),
                    method(
                            "cubism.editor-model.guid.value",
                            FakeParameterGuid.class,
                            "getGuidString",
                            "()Ljava/lang/String;"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.rotate-3d-extension.class", internal(FakeRotate3DExtension.class)),
                    ctor(
                            "cubism.editor-model.rotate-3d-extension.create",
                            FakeRotate3DExtension.class,
                            "(L" + internal(FakeWarpSource.class) + ";)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.camera-x",
                            FakeRotate3DExtension.class,
                            "getCameraX",
                            "()F"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.camera-y",
                            FakeRotate3DExtension.class,
                            "getCameraY",
                            "()F"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.center-x",
                            FakeRotate3DExtension.class,
                            "getCenterX",
                            "()F"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.center-y",
                            FakeRotate3DExtension.class,
                            "getCenterY",
                            "()F"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.rotation-range-x",
                            FakeRotate3DExtension.class,
                            "getRotationRangeX",
                            "()F"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.rotation-range-y",
                            FakeRotate3DExtension.class,
                            "getRotationRangeY",
                            "()F"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.symmetry-x",
                            FakeRotate3DExtension.class,
                            "isSymmetryX",
                            "()Z"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.symmetry-y",
                            FakeRotate3DExtension.class,
                            "isSymmetryY",
                            "()Z"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.z-offset",
                            FakeRotate3DExtension.class,
                            "getZOffset",
                            "()F"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.perspective",
                            FakeRotate3DExtension.class,
                            "getPerspective",
                            "()F"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.rotation-method",
                            FakeRotate3DExtension.class,
                            "getRotationMethod",
                            "()L" + internal(FakeRotationMethod.class) + ";"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.mapped-parameter-guid-0",
                            FakeRotate3DExtension.class,
                            "getMappedParameterGuid0",
                            "()L" + internal(FakeParameterGuid.class) + ";"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.mapped-parameter-guid-1",
                            FakeRotate3DExtension.class,
                            "getMappedParameterGuid1",
                            "()L" + internal(FakeParameterGuid.class) + ";"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.depth-estimation-enabled",
                            FakeRotate3DExtension.class,
                            "isDepthEstimationEnabled",
                            "()Z"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.keyform-filter-kind",
                            FakeRotate3DExtension.class,
                            "getKeyformFilterKind",
                            "()L" + internal(FakeKeyformFilterKind.class) + ";"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-camera-x",
                            FakeRotate3DExtension.class,
                            "setCameraX",
                            "(F)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-camera-y",
                            FakeRotate3DExtension.class,
                            "setCameraY",
                            "(F)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-center-x",
                            FakeRotate3DExtension.class,
                            "setCenterX",
                            "(F)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-center-y",
                            FakeRotate3DExtension.class,
                            "setCenterY",
                            "(F)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-rotation-range-x",
                            FakeRotate3DExtension.class,
                            "setRotationRangeX",
                            "(F)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-rotation-range-y",
                            FakeRotate3DExtension.class,
                            "setRotationRangeY",
                            "(F)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-symmetry-x",
                            FakeRotate3DExtension.class,
                            "setSymmetryX",
                            "(Z)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-symmetry-y",
                            FakeRotate3DExtension.class,
                            "setSymmetryY",
                            "(Z)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-z-offset",
                            FakeRotate3DExtension.class,
                            "setZOffset",
                            "(F)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-perspective",
                            FakeRotate3DExtension.class,
                            "setPerspective",
                            "(F)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-rotation-method",
                            FakeRotate3DExtension.class,
                            "setRotationMethod",
                            "(L" + internal(FakeRotationMethod.class) + ";)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-mapped-parameter-guid-0",
                            FakeRotate3DExtension.class,
                            "setMappedParameterGuid0",
                            "(L" + internal(FakeParameterGuid.class) + ";)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-mapped-parameter-guid-1",
                            FakeRotate3DExtension.class,
                            "setMappedParameterGuid1",
                            "(L" + internal(FakeParameterGuid.class) + ";)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-depth-estimation-enabled",
                            FakeRotate3DExtension.class,
                            "setDepthEstimationEnabled",
                            "(Z)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.set-keyform-filter-kind",
                            FakeRotate3DExtension.class,
                            "setKeyformFilterKind",
                            "(L" + internal(FakeKeyformFilterKind.class) + ";)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.update-keyforms",
                            FakeRotate3DExtension.class,
                            "updateKeyforms",
                            "(L" + internal(FakeCompletePack.class) + ";)V"),
                    method(
                            "cubism.editor-model.rotate-3d-extension.reset-depth-buffer",
                            FakeRotate3DExtension.class,
                            "resetDepthBuffer",
                            "()V"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.rotate-3d-method.class", internal(FakeRotationMethod.class)),
                    staticField(
                            "cubism.editor-model.rotate-3d-method.xy-order",
                            FakeRotationMethod.class,
                            "XY_ORDER",
                            "L" + internal(FakeRotationMethod.class) + ";"),
                    staticField(
                            "cubism.editor-model.rotate-3d-method.yx-order",
                            FakeRotationMethod.class,
                            "YX_ORDER",
                            "L" + internal(FakeRotationMethod.class) + ";"),
                    staticField(
                            "cubism.editor-model.rotate-3d-method.arbitrary-axis",
                            FakeRotationMethod.class,
                            "ARBITRARY_AXIS",
                            "L" + internal(FakeRotationMethod.class) + ";"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.rotate-3d-keyform-filter.class",
                            internal(FakeKeyformFilterKind.class)),
                    staticField(
                            "cubism.editor-model.rotate-3d-keyform-filter.all-keyforms",
                            FakeKeyformFilterKind.class,
                            "ALL_KEYFORMS",
                            "L" + internal(FakeKeyformFilterKind.class) + ";"),
                    staticField(
                            "cubism.editor-model.rotate-3d-keyform-filter.x-direction",
                            FakeKeyformFilterKind.class,
                            "X_DIRECTION",
                            "L" + internal(FakeKeyformFilterKind.class) + ";"),
                    staticField(
                            "cubism.editor-model.rotate-3d-keyform-filter.y-direction",
                            FakeKeyformFilterKind.class,
                            "Y_DIRECTION",
                            "L" + internal(FakeKeyformFilterKind.class) + ";"),
                    staticField(
                            "cubism.editor-model.rotate-3d-keyform-filter.corners",
                            FakeKeyformFilterKind.class,
                            "CORNERS",
                            "L" + internal(FakeKeyformFilterKind.class) + ";"));
            final Set<String> capabilities = Set.of(
                    EditorRotate3DReadSelectorContract.CAPABILITY_ID,
                    EditorRotate3DWriteSelectorContract.CAPABILITY_ID);
            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorRotate3DReadSelectorContract.ADAPTER_SLICE_ID,
                    capabilities,
                    selectors,
                    NativeRotate3DBridgeTest.class.getClassLoader());
        }
    }
}
