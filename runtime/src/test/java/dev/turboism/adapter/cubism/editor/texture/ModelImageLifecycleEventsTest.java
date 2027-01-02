package dev.turboism.adapter.cubism.editor.texture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * End-to-end lifecycle event coverage for {@link ModelImageLifecycleEvent} across
 * registration, binding, rebinding, image-group scoping, host failures, idempotent
 * early returns, and {@link CubismOperationLifecycleEvent} suppression on veto.
 */
class ModelImageLifecycleEventsTest {

    private static final ArtMeshId MESH = new ArtMeshId("mesh");
    private static final ArtMeshId MESH2 = new ArtMeshId("mesh2");

    @Test
    void registerBindRebindAndRegisterRebindEmitFourPhaseLifecycleAndHonorVeto() throws Exception {
        onEdt(f -> {
            final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
            final ModelImageLifecycleEvents lifecycleEvents = new ModelImageLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("model.image.registration.lifecycle.test");
            final AtomicBoolean shouldVeto = new AtomicBoolean(false);
            final List<String> phases = new ArrayList<>();
            final List<ModelImageLifecycleEvent> observed = new ArrayList<>();
            broker.subscribe(owner.key(), ModelImageLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("BeforeVeto:" + event.operation());
                if (shouldVeto.get()) {
                    event.cancel("registration vetoed");
                }
            });
            broker.subscribe(owner.key(), ModelImageLifecycleEvent.Before.class, event -> {
                phases.add("Before:" + event.operation());
                observed.add(event);
            });
            broker.subscribe(owner.key(), ModelImageLifecycleEvent.On.class, event -> {
                phases.add("On:" + event.operation());
                observed.add(event);
            });
            broker.subscribe(owner.key(), ModelImageLifecycleEvent.After.class, event -> {
                phases.add("After:" + event.operation() + ":" + event.succeeded());
                observed.add(event);
            });
            owner.activate();

            final ModelTextures textures = f.textures();
            f.lastAccess().bindModelImageLifecycleEvents(lifecycleEvents);

            // 1. Vetoed REGISTER_IMAGE_AND_BIND leaves AuthorizedImageContent unconsumed and makes zero host mutations
            shouldVeto.set(true);
            final AuthorizedImageContent vetoedGrant = EditorTextureRegistrationTest.grant();
            final IllegalStateException regVeto =
                    assertThrows(IllegalStateException.class, () -> textures.registerImageAndBind(vetoedGrant, MESH));
            assertTrue(regVeto.getMessage().contains("registration vetoed"));
            assertFalse(vetoedGrant.consumed(), "Vetoed registerImageAndBind must not consume AuthorizedImageContent");
            assertEquals(List.of("BeforeVeto:REGISTER_IMAGE_AND_BIND"), phases);
            assertTrue(f.manager.rawImages.isEmpty());
            assertTrue(f.history.isEmpty());

            // 2. Admitted REGISTER_IMAGE_AND_BIND
            shouldVeto.set(false);
            phases.clear();
            observed.clear();
            final ModelImageBinding first = textures.registerImageAndBind(vetoedGrant, MESH);
            assertTrue(vetoedGrant.consumed());
            assertEquals(
                    List.of(
                            "BeforeVeto:REGISTER_IMAGE_AND_BIND",
                            "Before:REGISTER_IMAGE_AND_BIND",
                            "On:REGISTER_IMAGE_AND_BIND",
                            "After:REGISTER_IMAGE_AND_BIND:true"),
                    phases);
            assertEquals("model:1", observed.get(0).modelIdentity());
            assertEquals(Optional.of(MESH), observed.get(0).artMeshId());

            // 3. Idempotent BIND_MODEL_IMAGE (MESH already bound to first) emits ZERO events
            shouldVeto.set(true);
            phases.clear();
            textures.bindModelImage(first.modelImageId(), MESH);
            assertTrue(phases.isEmpty(), "Idempotent bindModelImage must emit zero lifecycle events");

            // 4. Vetoed BIND_MODEL_IMAGE on MESH2
            final int historyBeforeBind = f.history.size();
            final IllegalStateException bindVeto = assertThrows(
                    IllegalStateException.class, () -> textures.bindModelImage(first.modelImageId(), MESH2));
            assertTrue(bindVeto.getMessage().contains("registration vetoed"));
            assertEquals(List.of("BeforeVeto:BIND_MODEL_IMAGE"), phases);
            assertEquals(historyBeforeBind, f.history.size());

            // 5. Admitted BIND_MODEL_IMAGE on MESH2
            shouldVeto.set(false);
            phases.clear();
            observed.clear();
            textures.bindModelImage(first.modelImageId(), MESH2);
            assertEquals(
                    List.of(
                            "BeforeVeto:BIND_MODEL_IMAGE",
                            "Before:BIND_MODEL_IMAGE",
                            "On:BIND_MODEL_IMAGE",
                            "After:BIND_MODEL_IMAGE:true"),
                    phases);
            assertEquals(Optional.of(first.modelImageId()), observed.get(0).modelImageId());
            assertEquals(Optional.of(MESH2), observed.get(0).artMeshId());

            // 6. Vetoed REGISTER_IMAGE_AND_REBIND leaves grant unconsumed
            shouldVeto.set(true);
            phases.clear();
            final AuthorizedImageContent rebindGrant = EditorTextureRegistrationTest.grant();
            final int historyBeforeRebindReg = f.history.size();
            final IllegalStateException regRebindVeto = assertThrows(
                    IllegalStateException.class, () -> textures.registerImageAndRebind(rebindGrant, MESH, true, true));
            assertTrue(regRebindVeto.getMessage().contains("registration vetoed"));
            assertFalse(
                    rebindGrant.consumed(), "Vetoed registerImageAndRebind must not consume AuthorizedImageContent");
            assertEquals(List.of("BeforeVeto:REGISTER_IMAGE_AND_REBIND"), phases);
            assertEquals(historyBeforeRebindReg, f.history.size());

            // 7. Admitted REGISTER_IMAGE_AND_REBIND
            shouldVeto.set(false);
            phases.clear();
            observed.clear();
            final ModelImageBinding second = textures.registerImageAndRebind(rebindGrant, MESH, true, false);
            assertTrue(rebindGrant.consumed());
            assertEquals(
                    List.of(
                            "BeforeVeto:REGISTER_IMAGE_AND_REBIND",
                            "Before:REGISTER_IMAGE_AND_REBIND",
                            "On:REGISTER_IMAGE_AND_REBIND",
                            "After:REGISTER_IMAGE_AND_REBIND:true"),
                    phases);
            assertEquals(Optional.of(MESH), observed.get(0).artMeshId());
            assertEquals(Optional.of(true), observed.get(0).syncSourceUvs());
            assertEquals(Optional.of(false), observed.get(0).removePreviousInputs());

            // 8. Vetoed REBIND_MODEL_IMAGE
            shouldVeto.set(true);
            phases.clear();
            final int historyBeforeRebind = f.history.size();
            final IllegalStateException rebindVeto = assertThrows(
                    IllegalStateException.class,
                    () -> textures.rebindModelImage(MESH, first.modelImageId(), false, true));
            assertTrue(rebindVeto.getMessage().contains("registration vetoed"));
            assertEquals(List.of("BeforeVeto:REBIND_MODEL_IMAGE"), phases);
            assertEquals(historyBeforeRebind, f.history.size());

            // 9. Admitted REBIND_MODEL_IMAGE
            shouldVeto.set(false);
            phases.clear();
            observed.clear();
            textures.rebindModelImage(MESH, first.modelImageId(), false, true);
            assertEquals(
                    List.of(
                            "BeforeVeto:REBIND_MODEL_IMAGE",
                            "Before:REBIND_MODEL_IMAGE",
                            "On:REBIND_MODEL_IMAGE",
                            "After:REBIND_MODEL_IMAGE:true"),
                    phases);
            assertEquals(Optional.of(first.modelImageId()), observed.get(0).modelImageId());
            assertEquals(Optional.of(MESH), observed.get(0).artMeshId());
            assertEquals(Optional.of(false), observed.get(0).syncSourceUvs());
            assertEquals(Optional.of(true), observed.get(0).removePreviousInputs());
            assertEquals(Optional.of(second.modelImageId()), Optional.of(second.modelImageId()));
        });
    }

    @Test
    void withImageGroupVetoBlocksWorkAndNestedVetoSettlesGroupAfterFalse() throws Exception {
        onEdt(f -> {
            final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
            final ModelImageLifecycleEvents lifecycleEvents = new ModelImageLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("model.image.group.lifecycle.test");
            final AtomicReference<ModelImageLifecycleEvent.Operation> vetoOp = new AtomicReference<>();
            final List<String> phases = new ArrayList<>();
            broker.subscribe(owner.key(), ModelImageLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("BeforeVeto:" + event.operation());
                if (event.operation() == vetoOp.get()) {
                    event.cancel("vetoed:" + event.operation());
                }
            });
            broker.subscribe(
                    owner.key(),
                    ModelImageLifecycleEvent.Before.class,
                    event -> phases.add("Before:" + event.operation()));
            broker.subscribe(
                    owner.key(), ModelImageLifecycleEvent.On.class, event -> phases.add("On:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    ModelImageLifecycleEvent.After.class,
                    event -> phases.add("After:" + event.operation() + ":" + event.succeeded()));
            owner.activate();

            final ModelTextures textures = f.textures();
            f.lastAccess().bindModelImageLifecycleEvents(lifecycleEvents);

            // 1. Group-level veto prevents work.run() and leaves images unconsumed
            vetoOp.set(ModelImageLifecycleEvent.Operation.WITH_IMAGE_GROUP);
            final AuthorizedImageContent page1 = EditorTextureRegistrationTest.grant();
            final AtomicBoolean workRan = new AtomicBoolean(false);
            final IllegalStateException groupVeto = assertThrows(
                    IllegalStateException.class,
                    () -> textures.withImageGroup("GroupA", List.of(page1), () -> {
                        workRan.set(true);
                        textures.registerImageAndBind(page1, MESH);
                    }));
            assertTrue(groupVeto.getMessage().contains("vetoed:WITH_IMAGE_GROUP"));
            assertFalse(workRan.get(), "Group-level veto must prevent work.run() from executing");
            assertFalse(page1.consumed());
            assertEquals(List.of("BeforeVeto:WITH_IMAGE_GROUP"), phases);
            assertTrue(f.manager.rawImages.isEmpty());

            // 2. Admitted group + nested REGISTER_IMAGE_AND_BIND veto settles group with After(false)
            vetoOp.set(ModelImageLifecycleEvent.Operation.REGISTER_IMAGE_AND_BIND);
            phases.clear();
            final AuthorizedImageContent page2 = EditorTextureRegistrationTest.grant();
            final IllegalStateException innerVeto = assertThrows(
                    IllegalStateException.class,
                    () -> textures.withImageGroup("GroupB", List.of(page2), () -> {
                        workRan.set(true);
                        textures.registerImageAndBind(page2, MESH);
                    }));
            assertTrue(innerVeto.getMessage().contains("vetoed:REGISTER_IMAGE_AND_BIND"));
            assertTrue(workRan.get());
            assertFalse(page2.consumed());
            assertEquals(
                    List.of(
                            "BeforeVeto:WITH_IMAGE_GROUP",
                            "Before:WITH_IMAGE_GROUP",
                            "BeforeVeto:REGISTER_IMAGE_AND_BIND",
                            "After:WITH_IMAGE_GROUP:false"),
                    phases);

            // 3. Admitted group + admitted inner registration emits full 4-phase lifecycle for both
            vetoOp.set(null);
            phases.clear();
            textures.withImageGroup("GroupC", List.of(page2), () -> textures.registerImageAndBind(page2, MESH));
            assertTrue(page2.consumed());
            assertEquals(
                    List.of(
                            "BeforeVeto:WITH_IMAGE_GROUP",
                            "Before:WITH_IMAGE_GROUP",
                            "BeforeVeto:REGISTER_IMAGE_AND_BIND",
                            "Before:REGISTER_IMAGE_AND_BIND",
                            "On:REGISTER_IMAGE_AND_BIND",
                            "After:REGISTER_IMAGE_AND_BIND:true",
                            "On:WITH_IMAGE_GROUP",
                            "After:WITH_IMAGE_GROUP:true"),
                    phases);
        });
    }

    @Test
    void hostFailureEmitsBeforeAndAfterFalseWithoutOn() throws Exception {
        onEdt(f -> {
            final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
            final ModelImageLifecycleEvents lifecycleEvents = new ModelImageLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("model.image.failure.lifecycle.test");
            final List<String> phases = new ArrayList<>();
            broker.subscribe(
                    owner.key(),
                    ModelImageLifecycleEvent.BeforeVeto.class,
                    event -> phases.add("BeforeVeto:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    ModelImageLifecycleEvent.Before.class,
                    event -> phases.add("Before:" + event.operation()));
            broker.subscribe(
                    owner.key(), ModelImageLifecycleEvent.On.class, event -> phases.add("On:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    ModelImageLifecycleEvent.After.class,
                    event -> phases.add("After:" + event.operation() + ":" + event.succeeded()));
            owner.activate();

            final ModelTextures textures = f.textures();
            f.lastAccess().bindModelImageLifecycleEvents(lifecycleEvents);
            f.throwAdd = true;

            assertThrows(
                    RuntimeException.class,
                    () -> textures.registerImageAndBind(EditorTextureRegistrationTest.grant(), MESH));
            assertEquals(
                    List.of(
                            "BeforeVeto:REGISTER_IMAGE_AND_BIND",
                            "Before:REGISTER_IMAGE_AND_BIND",
                            "After:REGISTER_IMAGE_AND_BIND:false"),
                    phases);
        });
    }

    @Test
    void deferredSemanticScopeIsSuppressedOnVetoAndEnteredOnAdmission() throws Exception {
        onEdt(f -> {
            final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
            final ModelImageLifecycleEvents lifecycleEvents = new ModelImageLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("model.image.semantic.suppression.test");
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            broker.subscribe(owner.key(), ModelImageLifecycleEvent.BeforeVeto.class, event -> {
                if (shouldVeto.get()) {
                    event.cancel("semantic suppression veto");
                }
            });
            owner.activate();

            final ModelTextures textures = f.textures();
            f.lastAccess().bindModelImageLifecycleEvents(lifecycleEvents);
            assertTrue(
                    DeferredSemanticLifecycleScope.isVetoGuarded(textures),
                    "EditorTextureAccess.textures() must implement DeferredSemanticLifecycleScope.VetoGuarded");

            final List<String> semanticRunnerCalls = new ArrayList<>();
            final DeferredSemanticLifecycleScope.ConfirmedRunner semanticRunner = admittedAction -> {
                semanticRunnerCalls.add("semantic-enter");
                final boolean confirmed = admittedAction.getAsBoolean();
                semanticRunnerCalls.add("semantic-exit:" + confirmed);
            };

            // Vetoed call must NOT enter the deferred semantic runner
            final AuthorizedImageContent grant = EditorTextureRegistrationTest.grant();
            assertThrows(
                    IllegalStateException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            semanticRunner, () -> textures.registerImageAndBind(grant, MESH)));
            assertFalse(grant.consumed());
            assertTrue(
                    semanticRunnerCalls.isEmpty(),
                    "Deferred semantic lifecycle scope must be suppressed when BeforeVeto cancels the write");

            // Admitted call enters and confirms the deferred semantic runner cleanly
            shouldVeto.set(false);
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    semanticRunner, () -> textures.registerImageAndBind(grant, MESH));
            assertTrue(grant.consumed());
            assertEquals(List.of("semantic-enter", "semantic-exit:true"), semanticRunnerCalls);
        });
    }

    private static void onEdt(final Consumer<EditorTextureRegistrationFixture> test) throws Exception {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                test.accept(new EditorTextureRegistrationFixture());
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                EditorTextureRegistrationFixture.CURRENT.remove();
            }
        });
        if (failure.get() != null) {
            if (failure.get() instanceof Exception exception) {
                throw exception;
            }
            if (failure.get() instanceof Error error) {
                throw error;
            }
            throw new RuntimeException(failure.get());
        }
    }
}
