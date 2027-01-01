package dev.turboism.adapter.cubism.editor.parameter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.ParameterBindingLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Contract tests for {@link ParameterBindingLifecycleEvents} and {@link ParameterBindingLifecycleEvent}.
 */
final class ParameterBindingLifecycleEventsTest {

    private static final ParameterId PARAM_X = new ParameterId("ParamAngleX");
    private static final ParameterId PARAM_Y = new ParameterId("ParamAngleY");
    private static final ParameterBindingTarget ART_MESH = ParameterBindingTarget.artMesh(new ArtMeshId("ArtMesh1"));

    @Test
    void publishesFourPhaseLifecycleInStrictOrderAndAdmitsDeferredSemanticScope() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final ParameterBindingLifecycleEvents events = new ParameterBindingLifecycleEvents();
        events.attachEventBroker(broker);

        final RuntimeEventBroker.Owner owner = broker.admit("plugin.binding.observer");
        final List<String> phases = new ArrayList<>();
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.BeforeVeto.class, e -> {
            phases.add("BEFORE_VETO:" + e.operation());
            assertEquals("model-1", e.modelIdentity());
            assertEquals(List.of(PARAM_X), e.parameterIds());
            assertEquals(List.of(ART_MESH), e.targets());
            assertEquals(Optional.of(PARAM_Y), e.targetParameterId());
            assertEquals(Optional.of(new ParameterBindingPointId("pt-1")), e.pointId());
            assertEquals(Optional.of(Boolean.TRUE), e.invertAfterTransfer());
        });
        broker.subscribe(
                owner.key(), ParameterBindingLifecycleEvent.Before.class, e -> phases.add("BEFORE:" + e.operation()));
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.On.class, e -> phases.add("ON:" + e.operation()));
        broker.subscribe(
                owner.key(),
                ParameterBindingLifecycleEvent.After.class,
                e -> phases.add("AFTER:" + e.operation() + ":" + e.succeeded()));
        owner.activate();

        final AtomicBoolean semanticAdmitted = new AtomicBoolean(false);
        final AtomicBoolean mutated = new AtomicBoolean(false);
        DeferredSemanticLifecycleScope.withDeferredSemantic(
                admittedOutcome -> {
                    semanticAdmitted.set(true);
                    admittedOutcome.getAsBoolean();
                },
                () -> {
                    events.runVetoedVoidLifecycle(
                            ParameterBindingLifecycleEvent.Operation.TRANSFER_BINDINGS_CLAMPED,
                            "model-1",
                            List.of(PARAM_X),
                            List.of(ART_MESH),
                            Optional.of(PARAM_Y),
                            Optional.of(new ParameterBindingPointId("pt-1")),
                            Optional.of(Boolean.TRUE),
                            "transfer clamped",
                            () -> mutated.set(true));
                    return null;
                });

        assertTrue(semanticAdmitted.get(), "admitted operation must admit deferred semantic scope");
        assertTrue(mutated.get(), "admitted operation must execute mutator");
        assertEquals(
                List.of(
                        "BEFORE_VETO:TRANSFER_BINDINGS_CLAMPED",
                        "BEFORE:TRANSFER_BINDINGS_CLAMPED",
                        "ON:TRANSFER_BINDINGS_CLAMPED",
                        "AFTER:TRANSFER_BINDINGS_CLAMPED:true"),
                phases);
    }

    @Test
    void vetoShortCircuitsMutationAllLaterPhasesAndDeferredSemanticScope() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final ParameterBindingLifecycleEvents events = new ParameterBindingLifecycleEvents();
        events.attachEventBroker(broker);

        final RuntimeEventBroker.Owner owner = broker.admit("plugin.binding.veto");
        final List<String> phases = new ArrayList<>();
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.BeforeVeto.class, e -> {
            phases.add("BEFORE_VETO");
            e.cancel("blocked-by-policy");
        });
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.Before.class, e -> phases.add("BEFORE"));
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.On.class, e -> phases.add("ON"));
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.After.class, e -> phases.add("AFTER"));
        owner.activate();

        final AtomicBoolean semanticAdmitted = new AtomicBoolean(false);
        final AtomicBoolean mutated = new AtomicBoolean(false);
        final ParameterBindingVetoedException thrown = assertThrows(ParameterBindingVetoedException.class, () -> {
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admittedOutcome -> {
                        semanticAdmitted.set(true);
                        admittedOutcome.getAsBoolean();
                    },
                    () -> {
                        events.runVetoedVoidLifecycle(
                                ParameterBindingLifecycleEvent.Operation.BIND,
                                "model-1",
                                List.of(PARAM_X),
                                List.of(ART_MESH),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                "bind",
                                () -> mutated.set(true));
                        return null;
                    });
        });

        assertEquals("blocked-by-policy", thrown.vetoReason());
        assertFalse(mutated.get(), "vetoed operation must not execute mutator");
        assertFalse(semanticAdmitted.get(), "vetoed operation must not admit deferred semantic scope");
        assertEquals(List.of("BEFORE_VETO"), phases);
    }

    @Test
    void failureAfterAdmissionPublishesAfterSucceededFalse() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final ParameterBindingLifecycleEvents events = new ParameterBindingLifecycleEvents();
        events.attachEventBroker(broker);

        final RuntimeEventBroker.Owner owner = broker.admit("plugin.binding.fail");
        final List<String> phases = new ArrayList<>();
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.Before.class, e -> phases.add("BEFORE"));
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.On.class, e -> phases.add("ON"));
        broker.subscribe(
                owner.key(), ParameterBindingLifecycleEvent.After.class, e -> phases.add("AFTER:" + e.succeeded()));
        owner.activate();

        assertThrows(
                IllegalStateException.class,
                () -> events.runVetoedVoidLifecycle(
                        ParameterBindingLifecycleEvent.Operation.UNBIND,
                        "model-1",
                        List.of(PARAM_X),
                        List.of(ART_MESH),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        "unbind",
                        () -> {
                            throw new IllegalStateException("native failure");
                        }));

        assertEquals(List.of("BEFORE", "AFTER:false"), phases);
    }

    @Test
    void reentrancyGuardPreventsDuplicateLifecycleEmission() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker.Owner observer = broker.admit("plugin.observer");

        final ParameterBindingLifecycleEvents events = new ParameterBindingLifecycleEvents();
        events.attachEventBroker(broker);
        final AtomicInteger beforeCount = new AtomicInteger();
        broker.subscribe(
                observer.key(), ParameterBindingLifecycleEvent.Before.class, ignored -> beforeCount.incrementAndGet());
        observer.activate();
        events.runVetoedVoidLifecycle(
                ParameterBindingLifecycleEvent.Operation.BIND,
                "model-1",
                List.of(PARAM_X),
                List.of(ART_MESH),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "outer",
                () -> events.runVetoedVoidLifecycle(
                        ParameterBindingLifecycleEvent.Operation.BIND_VALUES,
                        "model-1",
                        List.of(PARAM_X),
                        List.of(ART_MESH),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        "inner",
                        () -> {}));
        assertEquals(1, beforeCount.get(), "re-entrant nested binding write must not emit duplicate lifecycle");
    }
}
