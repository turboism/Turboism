package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.bridge.*;
import dev.turboism.adapter.cubism.editor.model.ModelExtensionLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRotate3DReadSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Rotate3D;
import dev.turboism.sdk.cubism.model.Rotate3DConfig;
import dev.turboism.sdk.cubism.model.Rotate3DKeyformScope;
import dev.turboism.sdk.cubism.model.Rotate3DMethod;
import dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class NativeRotate3DBridgeTest {

    @Test
    void configSpecAndBindingSpecValidateInvariants() {
        final Rotate3DConfig.Spec validConfig = new Rotate3DConfig.Spec(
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
                List.of(EditorTestFixtures.method(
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
}
