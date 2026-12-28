package dev.turboism.adapter.cubism.editor.deformer;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Verifies four-phase {@link ModelObjectLifecycleEvent} and deferred semantic lifecycle ordering in
 * {@link NativeSkinningBridge} and {@link NativeDeformPathBridge}.
 */
final class DeformerBridgesFourPhaseLifecycleTest {

    @Test
    void skinningBridgeEmitsFourPhasesOnAdmittedWrite() {
        final RecordingPort port = new RecordingPort(Optional.empty());
        final List<String> semanticPhases = new ArrayList<>();

        final List<String> created = DeferredSemanticLifecycleScope.withDeferredSemantic(
                admittedOutcome -> {
                    semanticPhases.add("SemanticBefore");
                    final boolean ok = admittedOutcome.getAsBoolean();
                    if (ok) {
                        semanticPhases.add("SemanticOn");
                    }
                    semanticPhases.add("SemanticAfter:" + ok);
                },
                () -> NativeSkinningBridge.runWithModelObjectLifecycle(
                        port,
                        ModelObjectKind.ROTATION_DEFORMER,
                        "skinning:Mesh1",
                        () -> List.of("RD1"),
                        ids -> ids.stream()
                                .map(id -> new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, id))
                                .toList()));

        assertEquals(List.of("RD1"), created);
        assertEquals(
                List.of("BeforeVeto:CREATE", "Before:CREATE", "On:CREATE:RD1", "After:CREATE:RD1:true"), port.phases);
        assertEquals(List.of("SemanticBefore", "SemanticOn", "SemanticAfter:true"), semanticPhases);
    }

    @Test
    void skinningBridgeVetoBlocksHostMutationAndEmitsZeroDownstreamOrSemanticPhases() {
        final RecordingPort port = new RecordingPort(Optional.of("skinning blocked"));
        final List<String> semanticPhases = new ArrayList<>();
        final AtomicBoolean writeCalled = new AtomicBoolean(false);

        final LifecycleOperationVetoedException thrown = assertThrows(
                LifecycleOperationVetoedException.class,
                () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admittedOutcome -> {
                            semanticPhases.add("SemanticBefore");
                            admittedOutcome.getAsBoolean();
                        },
                        () -> NativeSkinningBridge.runWithModelObjectLifecycle(
                                port,
                                ModelObjectKind.GLUE,
                                "skinning:Mesh1",
                                () -> {
                                    writeCalled.set(true);
                                    return List.of("G1");
                                },
                                ids -> List.of())));

        assertEquals("skinning blocked", thrown.vetoReason());
        assertFalse(writeCalled.get());
        assertEquals(List.of("BeforeVeto:CREATE"), port.phases);
        assertTrue(semanticPhases.isEmpty(), "Vetoed skinning must emit zero semantic phases");
    }

    @Test
    void deformPathBridgeCreateAndDeleteEmitPairedAfterFalseOnPostAdmissionException() {
        final RecordingPort port = new RecordingPort(Optional.empty());
        final List<String> semanticPhases = new ArrayList<>();
        final DeformPathService.Target target = DeformPathService.Target.artMesh("Mesh1");

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admittedOutcome -> {
                            semanticPhases.add("SemanticBefore");
                            boolean settled = false;
                            try {
                                final boolean ok = admittedOutcome.getAsBoolean();
                                if (ok) {
                                    semanticPhases.add("SemanticOn");
                                }
                                settled = true;
                                semanticPhases.add("SemanticAfter:" + ok);
                            } finally {
                                if (!settled) {
                                    semanticPhases.add("SemanticAfter:false");
                                }
                            }
                        },
                        () -> NativeDeformPathBridge.runWithModelObjectLifecycle(
                                port,
                                ModelObjectLifecycleEvent.Operation.DELETE,
                                target,
                                "deformPath:remove:Mesh1",
                                () -> {
                                    throw new IllegalStateException("host delete failed");
                                },
                                ignored -> true,
                                ignored -> "deformPath:remove:Mesh1")));

        assertEquals("host delete failed", thrown.getMessage());
        assertEquals(List.of("BeforeVeto:DELETE", "Before:DELETE", "After:DELETE:Mesh1:false"), port.phases);
        assertEquals(List.of("SemanticBefore", "SemanticAfter:false"), semanticPhases);
    }

    @Test
    void deformPathBridgeVetoCancelsBeforeHostMutation() {
        final RecordingPort port = new RecordingPort(Optional.of("deform path locked"));
        final AtomicBoolean writeCalled = new AtomicBoolean(false);
        final DeformPathService.Target target = DeformPathService.Target.warpDeformer("Warp1");

        final LifecycleOperationVetoedException thrown = assertThrows(
                LifecycleOperationVetoedException.class,
                () -> NativeDeformPathBridge.runWithModelObjectLifecycle(
                        port,
                        ModelObjectLifecycleEvent.Operation.CREATE,
                        target,
                        "deformPath:create:Warp1",
                        () -> {
                            writeCalled.set(true);
                            return "created";
                        },
                        ignored -> true,
                        ignored -> "deformPath:create:Warp1"));

        assertEquals("deform path locked", thrown.vetoReason());
        assertFalse(writeCalled.get());
        assertEquals(List.of("BeforeVeto:CREATE"), port.phases);
    }

    private static final class RecordingPort implements ModelObjectLifecyclePort {
        private final Optional<String> vetoReason;
        private final List<String> phases = new ArrayList<>();
        private final AtomicInteger depth = new AtomicInteger();

        RecordingPort(final Optional<String> vetoReason) {
            this.vetoReason = vetoReason;
        }

        @Override
        public boolean isActiveOnCurrentThread() {
            return depth.get() > 0;
        }

        @Override
        public Optional<String> veto(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> detail) {
            phases.add("BeforeVeto:" + operation);
            return vetoReason;
        }

        @Override
        public void before(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> detail) {
            phases.add("Before:" + operation);
        }

        @Override
        public void on(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> detail) {
            phases.add("On:" + operation + ":"
                    + target.map(ModelObjectReference::id).orElse(""));
        }

        @Override
        public void after(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final boolean succeeded,
                final Optional<String> detail) {
            phases.add("After:" + operation + ":"
                    + target.map(ModelObjectReference::id).orElse("") + ":" + succeeded);
        }

        @Override
        public <T> T runWithinActiveScope(final Supplier<T> action) {
            depth.incrementAndGet();
            try {
                return action.get();
            } finally {
                depth.decrementAndGet();
            }
        }
    }
}
