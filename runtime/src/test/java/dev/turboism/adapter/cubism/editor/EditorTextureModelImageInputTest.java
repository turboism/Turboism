package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.texture.EditorTextureAccess;
import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.RawLayerId;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawLayerBinding;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@code CModelImage} active raw-source switching, {@code CLayerSelectorMap}
 * layer-input composition, and {@code CModelImage} memo authoring.
 */
class EditorTextureModelImageInputTest {

    private static final ModelImageId MODEL_IMG_1 = new ModelImageId("mi-1");
    private static final RawImageId RAW_IMG_A = new RawImageId("raw-a");
    private static final RawImageId RAW_IMG_B = new RawImageId("raw-b");
    private static final RawLayerId LAYER_A1 = new RawLayerId("layer-a1");
    private static final RawLayerId LAYER_A2 = new RawLayerId("layer-a2");
    private static final RawLayerId LAYER_A_GROUP = new RawLayerId("layer-a-group");
    private static final RawLayerId LAYER_B1 = new RawLayerId("layer-b1");
    private static final RawLayerId LAYER_B2 = new RawLayerId("layer-b2");

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void switchesActiveRawSourceWithUndoRedoAndNoOpShortCircuit(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        assertTrue(textures.supportsModelImageInputAuthoring());

        // No-op when already on RAW_IMG_A
        final ModelImageRelation same = textures.switchModelImageRawSource(MODEL_IMG_1, RAW_IMG_A);
        assertEquals(Optional.of(RAW_IMG_A), same.currentRawImageId());
        assertTrue(fixture.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);
        assertEquals(0, fixture.modelImage1.resetCalls);

        // Switch RAW_IMG_A -> RAW_IMG_B
        final ModelImageRelation switched = textures.switchModelImageRawSource(MODEL_IMG_1, RAW_IMG_B);
        assertEquals(Optional.of(RAW_IMG_B), switched.currentRawImageId());
        assertEquals(1, fixture.modelImage1.resetCalls);
        assertEquals(List.of("Turboism: Switch Model Image Raw Source"), fixture.editMode.labels);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertTrue(fixture.source.instancesUpdated);
        assertTrue(fixture.pack.partPaletteUpdated);
        assertTrue(fixture.pack.projectUpdated);
        assertTrue(fixture.pack.repainted);

        // Undo restores RAW_IMG_A and triggers refresh + reset
        fixture.source.instancesUpdated = false;
        fixture.pack.repainted = false;
        fixture.editMode.undo();
        assertEquals(fixture.rawGuidA, fixture.modelImage1.filterEnv.currentImageGuid);
        assertEquals(2, fixture.modelImage1.resetCalls);
        assertTrue(fixture.source.instancesUpdated);
        assertTrue(fixture.pack.repainted);

        // Redo re-applies RAW_IMG_B
        fixture.editMode.redo();
        assertEquals(fixture.rawGuidB, fixture.modelImage1.filterEnv.currentImageGuid);
        assertEquals(3, fixture.modelImage1.resetCalls);
    }

    @Test
    void modelImageInputWritesEmitFourPhaseLifecycleAndHonorVetoAndNoOpShortCircuit() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final ModelImageLifecycleEvents lifecycleEvents = new ModelImageLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("model.image.input.lifecycle.test");
        final AtomicBoolean shouldVeto = new AtomicBoolean(false);
        final List<String> phases = new ArrayList<>();
        final List<ModelImageLifecycleEvent> observed = new ArrayList<>();
        broker.subscribe(owner.key(), ModelImageLifecycleEvent.BeforeVeto.class, event -> {
            phases.add("BeforeVeto:" + event.operation());
            if (shouldVeto.get()) {
                event.cancel("input write blocked");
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

        final EditorTextureAccess textureAccess = access("5.3.05");
        textureAccess.bindModelImageLifecycleEvents(lifecycleEvents);
        final ModelTextures textures = textureAccess.textures("session-a", fixture.source, fixture.model);

        // 1. Idempotent no-op calls emit ZERO events (even when veto is enabled)
        shouldVeto.set(true);
        textures.switchModelImageRawSource(MODEL_IMG_1, RAW_IMG_A);
        textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A1));
        textures.setModelImageMemo(MODEL_IMG_1, fixture.modelImage1.memo);
        assertTrue(phases.isEmpty(), "Idempotent early returns must not emit lifecycle events");
        assertTrue(fixture.editMode.edits.isEmpty());

        // 2. Vetoed actual writes perform zero host mutations and emit only BeforeVeto
        final IllegalStateException switchVeto = assertThrows(
                IllegalStateException.class, () -> textures.switchModelImageRawSource(MODEL_IMG_1, RAW_IMG_B));
        assertTrue(switchVeto.getMessage().contains("input write blocked"));
        assertEquals(List.of("BeforeVeto:SWITCH_MODEL_IMAGE_RAW_SOURCE"), phases);
        assertEquals(fixture.rawGuidA, fixture.modelImage1.filterEnv.currentImageGuid);
        assertTrue(fixture.editMode.edits.isEmpty());

        phases.clear();
        final IllegalStateException updateVeto = assertThrows(
                IllegalStateException.class,
                () -> textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A2, LAYER_A1)));
        assertTrue(updateVeto.getMessage().contains("input write blocked"));
        assertEquals(List.of("BeforeVeto:UPDATE_MODEL_IMAGE_LAYER_INPUTS"), phases);
        assertTrue(fixture.editMode.edits.isEmpty());

        phases.clear();
        final IllegalStateException memoVeto = assertThrows(
                IllegalStateException.class, () -> textures.setModelImageMemo(MODEL_IMG_1, "Updated Memo"));
        assertTrue(memoVeto.getMessage().contains("input write blocked"));
        assertEquals(List.of("BeforeVeto:SET_MODEL_IMAGE_MEMO"), phases);
        assertTrue(fixture.editMode.edits.isEmpty());

        // 3. Admitted writes emit full 4-phase lifecycle with domain context
        shouldVeto.set(false);
        phases.clear();
        observed.clear();
        textures.switchModelImageRawSource(MODEL_IMG_1, RAW_IMG_B);
        assertEquals(
                List.of(
                        "BeforeVeto:SWITCH_MODEL_IMAGE_RAW_SOURCE",
                        "Before:SWITCH_MODEL_IMAGE_RAW_SOURCE",
                        "On:SWITCH_MODEL_IMAGE_RAW_SOURCE",
                        "After:SWITCH_MODEL_IMAGE_RAW_SOURCE:true"),
                phases);
        assertEquals(Optional.of(MODEL_IMG_1), observed.get(0).modelImageId());
        assertEquals(Optional.of(RAW_IMG_B), observed.get(0).rawImageId());

        phases.clear();
        observed.clear();
        textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A2, LAYER_A1));
        assertEquals(
                List.of(
                        "BeforeVeto:UPDATE_MODEL_IMAGE_LAYER_INPUTS",
                        "Before:UPDATE_MODEL_IMAGE_LAYER_INPUTS",
                        "On:UPDATE_MODEL_IMAGE_LAYER_INPUTS",
                        "After:UPDATE_MODEL_IMAGE_LAYER_INPUTS:true"),
                phases);
        assertEquals(Optional.of(MODEL_IMG_1), observed.get(0).modelImageId());
        assertEquals(Optional.of(RAW_IMG_A), observed.get(0).rawImageId());

        phases.clear();
        observed.clear();
        textures.setModelImageMemo(MODEL_IMG_1, "Updated Memo");
        assertEquals(
                List.of(
                        "BeforeVeto:SET_MODEL_IMAGE_MEMO",
                        "Before:SET_MODEL_IMAGE_MEMO",
                        "On:SET_MODEL_IMAGE_MEMO",
                        "After:SET_MODEL_IMAGE_MEMO:true"),
                phases);
        assertEquals(Optional.of(MODEL_IMG_1), observed.get(0).modelImageId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void updatesLayerInputsPreservingMetadataReorderingAddingClearingAndUndoing(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        final LayerInputData originalA1 = fixture.modelImage1
                .filterEnv
                .layerInputData
                .get(fixture.rawGuidA)
                .get(0);
        assertNotSame(null, originalA1.clippingOnTexturePx);

        // No-op when exact same ordered list
        final ModelImageRelation unchanged =
                textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A1));
        assertEquals(List.of(LAYER_A1), layerIdsOf(unchanged, RAW_IMG_A));
        assertTrue(fixture.editMode.edits.isEmpty());

        // Add LAYER_A2 before LAYER_A1 (reorder + add): LAYER_A1 preserves its CLayerInputData instance
        final ModelImageRelation updated =
                textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A2, LAYER_A1));
        assertEquals(List.of(LAYER_A2, LAYER_A1), layerIdsOf(updated, RAW_IMG_A));
        assertEquals(
                RawLayerBinding.DetailAvailability.UNAVAILABLE,
                updated.inputsByRawImage().get(RAW_IMG_A).get(0).clippingAvailability());
        assertEquals(
                RawLayerBinding.DetailAvailability.AVAILABLE,
                updated.inputsByRawImage().get(RAW_IMG_A).get(1).clippingAvailability());
        assertSame(
                originalA1,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidA)
                        .get(1));
        assertEquals(1, fixture.editMode.edits.size());

        // Undo restores original single-element [LAYER_A1] with original CLayerInputData
        fixture.editMode.undo();
        assertEquals(
                1,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidA)
                        .size());
        assertSame(
                originalA1,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidA)
                        .get(0));

        // Redo restores [LAYER_A2, LAYER_A1]
        fixture.editMode.redo();
        assertEquals(
                2,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidA)
                        .size());
        assertSame(
                originalA1,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidA)
                        .get(1));

        // Add mapping for RAW_IMG_B (previously absent)
        final ModelImageRelation addedB =
                textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_B, List.of(LAYER_B1, LAYER_B2));
        assertEquals(List.of(LAYER_B1, LAYER_B2), layerIdsOf(addedB, RAW_IMG_B));

        // Undo removes RAW_IMG_B key cleanly
        fixture.editMode.undo();
        assertFalse(fixture.modelImage1.filterEnv.layerInputData.map.containsKey(fixture.rawGuidB));

        // Redo restores RAW_IMG_B key
        fixture.editMode.redo();
        assertEquals(
                2,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidB)
                        .size());

        // Clear mapping for RAW_IMG_B via empty list
        final ModelImageRelation clearedB = textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_B, List.of());
        assertFalse(clearedB.inputsByRawImage().containsKey(RAW_IMG_B));
        assertFalse(fixture.modelImage1.filterEnv.layerInputData.map.containsKey(fixture.rawGuidB));

        // Clearing an already-absent key is a no-op
        final int editCountBefore = fixture.editMode.edits.size();
        textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_B, List.of());
        assertEquals(editCountBefore, fixture.editMode.edits.size());

        // Undo of clear restores RAW_IMG_B layers
        fixture.editMode.undo();
        assertEquals(
                2,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidB)
                        .size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void readsAndWritesModelImageMemoWithShortCircuitAndUndoRedo(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        // Initial null memo normalizes to ""
        fixture.modelImage1.memo = null;
        assertEquals("", textures.modelImageGroups().get(0).modelImages().get(0).memo());

        // Same-value short-circuit ("") opens no Undo entry
        textures.setModelImageMemo(MODEL_IMG_1, "");
        assertTrue(fixture.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);

        // Write new memo
        textures.setModelImageMemo(MODEL_IMG_1, "outfit-v2");
        assertEquals(
                "outfit-v2",
                textures.modelImageGroups().get(0).modelImages().get(0).memo());
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);

        // Same-value short-circuit ("outfit-v2")
        textures.setModelImageMemo(MODEL_IMG_1, "outfit-v2");
        assertEquals(1, fixture.editMode.edits.size());

        // Undo restores ""
        fixture.editMode.undo();
        assertEquals("", textures.modelImageGroups().get(0).modelImages().get(0).memo());

        // Redo restores "outfit-v2"
        fixture.editMode.redo();
        assertEquals(
                "outfit-v2",
                textures.modelImageGroups().get(0).modelImages().get(0).memo());
    }

    @Test
    void preValidatesInvalidArgumentsBeforeOpeningUndoEnvelope() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access("5.3.05").textures("session-a", fixture.source, fixture.model);

        // Null checks
        assertThrows(NullPointerException.class, () -> textures.switchModelImageRawSource(null, RAW_IMG_A));
        assertThrows(NullPointerException.class, () -> textures.switchModelImageRawSource(MODEL_IMG_1, null));
        assertThrows(
                NullPointerException.class, () -> textures.updateModelImageLayerInputs(null, RAW_IMG_A, List.of()));
        assertThrows(
                NullPointerException.class, () -> textures.updateModelImageLayerInputs(MODEL_IMG_1, null, List.of()));
        assertThrows(
                NullPointerException.class, () -> textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, null));
        assertThrows(NullPointerException.class, () -> textures.setModelImageMemo(null, "m"));
        assertThrows(NullPointerException.class, () -> textures.setModelImageMemo(MODEL_IMG_1, null));

        // Duplicate layer IDs rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A1, LAYER_A1)));

        // Missing model image / raw image / foreign layer / group layer rejected
        assertThrows(
                NoSuchElementException.class,
                () -> textures.switchModelImageRawSource(new ModelImageId("missing"), RAW_IMG_A));
        assertThrows(
                NoSuchElementException.class,
                () -> textures.switchModelImageRawSource(MODEL_IMG_1, new RawImageId("missing-raw")));
        assertThrows(
                NoSuchElementException.class,
                () -> textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_B1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A_GROUP)));
        assertThrows(
                NoSuchElementException.class, () -> textures.setModelImageMemo(new ModelImageId("missing"), "note"));

        assertTrue(fixture.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);
    }

    @Test
    void rejectsCrossModelGenerationAndUnauthorizedContract() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final AtomicBoolean current = new AtomicBoolean(true);
        final EditorTextureAccess access = access("5.3.05", current);
        final ModelTextures textures = access.textures("session-a", fixture.source, fixture.model);

        current.set(false);
        assertThrows(IllegalStateException.class, textures::supportsModelImageInputAuthoring);
        assertThrows(IllegalStateException.class, () -> textures.switchModelImageRawSource(MODEL_IMG_1, RAW_IMG_B));
        assertThrows(
                IllegalStateException.class,
                () -> textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A2)));
        assertThrows(IllegalStateException.class, () -> textures.setModelImageMemo(MODEL_IMG_1, "stale"));
        assertTrue(fixture.editMode.edits.isEmpty());

        // Read-only / unauthorized access (no authoringWriter) returns false and throws UnsupportedOperationException
        final EditorTextureAccess readOnly = new EditorTextureAccess(resolver("5.3.05"), (id, m) -> {});
        final ModelTextures readOnlyTextures = readOnly.textures("session-a", fixture.source, fixture.model);
        assertFalse(readOnlyTextures.supportsModelImageInputAuthoring());
        assertThrows(
                UnsupportedOperationException.class,
                () -> readOnlyTextures.switchModelImageRawSource(MODEL_IMG_1, RAW_IMG_B));
        assertThrows(
                UnsupportedOperationException.class,
                () -> readOnlyTextures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A2)));
        assertThrows(
                UnsupportedOperationException.class, () -> readOnlyTextures.setModelImageMemo(MODEL_IMG_1, "nope"));
    }

    @Test
    void rollsBackPartiallyAppliedLayerInputUpdatesWhenAddEditOrForceRedoFails() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access("5.3.05").textures("session-a", fixture.source, fixture.model);

        final LayerInputData originalA1 = fixture.modelImage1
                .filterEnv
                .layerInputData
                .get(fixture.rawGuidA)
                .get(0);

        // Reject the 2nd GroupUndo.addEdit (after 1st remove-undoable has already executed forceRedo)
        fixture.editMode.rejectAddOnCall = 2;
        assertThrows(
                IllegalStateException.class,
                () -> textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_A, List.of(LAYER_A2)));

        // Compensation rollback must have restored [originalA1]
        assertEquals(
                1,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidA)
                        .size());
        assertSame(
                originalA1,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidA)
                        .get(0));
    }

    @Test
    void joinsAmbientAuthoringTransactionAndSupportsCombinedUndoRedo() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new TxHost(fixture.document, new AtomicBoolean(true)));
        final EditorTextureAccess access = new EditorTextureAccess(
                resolver("5.3.05"),
                (id, m) -> {},
                coordinator,
                () -> new EditorAuthoringTransactionCoordinator.Binding(
                        "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread()));
        final ModelTextures textures = access.textures("session-a", fixture.source, fixture.model);

        final AuthoringTransactionResult<Void> result = EditorHostThread.dispatch(
                "test-ambient-transaction",
                () -> coordinator.execute(
                        new EditorAuthoringTransactionCoordinator.Binding(
                                "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread()),
                        AuthoringTransactionOptions.of("Turboism: Switch Variant"),
                        () -> {
                            textures.updateModelImageLayerInputs(MODEL_IMG_1, RAW_IMG_B, List.of(LAYER_B1));
                            textures.switchModelImageRawSource(MODEL_IMG_1, RAW_IMG_B);
                            textures.setModelImageMemo(MODEL_IMG_1, "variant-b");
                            return null;
                        }));
        assertTrue(result.successful() && result.changed(), String.valueOf(result));

        // All 3 writes joined a single ambient GroupUndo
        assertEquals(1, fixture.editMode.edits.size());
        assertEquals(fixture.rawGuidB, fixture.modelImage1.filterEnv.currentImageGuid);
        assertEquals("variant-b", fixture.modelImage1.memo);
        assertEquals(
                1,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidB)
                        .size());

        // Single Undo reverts all 3 mutations atomically
        fixture.editMode.undo();
        assertEquals(fixture.rawGuidA, fixture.modelImage1.filterEnv.currentImageGuid);
        assertEquals("", fixture.modelImage1.memo);
        assertFalse(fixture.modelImage1.filterEnv.layerInputData.map.containsKey(fixture.rawGuidB));

        // Single Redo re-applies all 3 mutations atomically
        fixture.editMode.redo();
        assertEquals(fixture.rawGuidB, fixture.modelImage1.filterEnv.currentImageGuid);
        assertEquals("variant-b", fixture.modelImage1.memo);
        assertEquals(
                1,
                fixture.modelImage1
                        .filterEnv
                        .layerInputData
                        .get(fixture.rawGuidB)
                        .size());
    }

    private static List<RawLayerId> layerIdsOf(final ModelImageRelation relation, final RawImageId rawImageId) {
        return relation.inputsByRawImage().getOrDefault(rawImageId, List.of()).stream()
                .map(RawLayerBinding::rawLayerId)
                .toList();
    }

    private static EditorTextureAccess access(final String version) {
        return access(version, new AtomicBoolean(true));
    }

    private static EditorTextureAccess access(final String version, final AtomicBoolean current) {
        final VerifiedMemberResolver res = resolver(version);
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new TxHost(Host.document, current));
        return new EditorTextureAccess(
                res,
                (id, m) -> {
                    if (!current.get()) {
                        throw new IllegalStateException("Stale model generation.");
                    }
                },
                coordinator,
                () -> new EditorAuthoringTransactionCoordinator.Binding(
                        "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread()));
    }

    private static final class TxHost implements EditorAuthoringTransactionCoordinator.Host {
        private final Document document;
        private final AtomicBoolean current;

        TxHost(final Document document, final AtomicBoolean current) {
            this.document = document;
            this.current = current;
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return current.get();
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1, 1L, 0, List.of(), false, false, "doc-1", "model-1");
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.of("entry-1");
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            final String value = failure == null ? code : code + ": " + failure;
            return value.length() > 128 ? value.substring(0, 128) : value;
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            return document.editMode.begin(label);
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {
            document.editMode.end();
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {
            if (edit instanceof GroupUndo group) {
                group.undo();
            }
        }

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<EditorRefreshRequirement> requirements) {
            if (requirements.contains(EditorRefreshRequirement.MODEL_INSTANCES)) {
                document.source.updateInstances();
            }
            if (requirements.contains(EditorRefreshRequirement.PART_PALETTE)) {
                document.pack.updatePartPalette(true);
            }
            if (requirements.contains(EditorRefreshRequirement.PROJECT_PALETTE)) {
                document.pack.updateProject();
            }
            if (requirements.contains(EditorRefreshRequirement.CANVAS)) {
                document.pack.repaintCanvas(true);
            }
            if (requirements.contains(EditorRefreshRequirement.MARK_DIRTY)) {
                document.markDirty();
            }
        }
    }

    private static String jvmType(final Class<?> clazz) {
        if (clazz == void.class) {
            return "V";
        }
        if (clazz == boolean.class) {
            return "Z";
        }
        if (clazz == int.class) {
            return "I";
        }
        return type(clazz);
    }

    private static String sig(final Class<?> returnType, final Class<?>... params) {
        final StringBuilder sb = new StringBuilder("(");
        for (final Class<?> param : params) {
            sb.append(jvmType(param));
        }
        sb.append(")").append(jvmType(returnType));
        return sb.toString();
    }

    private static StaticSelector m(
            final String alias,
            final Class<?> owner,
            final String name,
            final Class<?> returnType,
            final Class<?>... params) {
        return StaticSelector.method(
                alias, internal(owner), name, sig(returnType, params), StaticSelector.ACCESS_PUBLIC);
    }

    private static VerifiedMemberResolver resolver(final String version) {
        final List<StaticSelector> selectors = List.of(
                StaticSelector.staticMethod(
                        "cubism.editor-model.app-controller.instance",
                        internal(Host.class),
                        "instance",
                        sig(Host.class),
                        StaticSelector.ACCESS_PUBLIC),
                m("cubism.editor-model.app-controller.current-document", Host.class, "currentDocument", Document.class),
                m("cubism.editor-model.app-controller.complete-pack", Host.class, "completePack", CompletePack.class),
                m("cubism.editor-model.modeling-document.edit-mode", Document.class, "editMode", EditMode.class),
                m("cubism.editor-model.modeling-document.mark-dirty", Document.class, "markDirty", void.class),
                m("cubism.editor-model.edit-mode.begin", EditMode.class, "begin", GroupUndo.class, String.class),
                m("cubism.editor-model.edit-mode.end", EditMode.class, "end", void.class),
                m(
                        "cubism.editor-model.undo.add",
                        GroupUndo.class,
                        "addEdit",
                        boolean.class,
                        Undoable.class,
                        boolean.class),
                m("cubism.editor-model.undo.group-undo", GroupUndo.class, "undo", void.class),
                m(
                        "cubism.editor-model.undo.add-listener",
                        Undoable.class,
                        "addListener",
                        void.class,
                        UndoListener.class),
                StaticSelector.classSelector("cubism.editor-model.undo-listener.class", internal(UndoListener.class)),
                m("cubism.editor-model.texture-undo.undo", Undoable.class, "undo", void.class),
                m("cubism.editor-model.texture-undo.force-redo", Undoable.class, "forceRedo", Undoable.class),
                StaticSelector.constructor(
                        "cubism.editor-model.texture-undo.layer-input.create",
                        internal(UndoLayerInput.class),
                        sig(void.class, LayerSelectorMap.class, Guid.class, List.class, boolean.class),
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.field(
                        "cubism.editor-model.uu-undo.instance",
                        internal(UuUndo.class),
                        "INSTANCE",
                        jvmType(UuUndo.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                m(
                        "cubism.editor-model.uu-undo.local-simple-create",
                        UuUndo.class,
                        "create",
                        Undoable.class,
                        String.class,
                        boolean.class,
                        Action.class,
                        Action.class,
                        Object.class),
                m(
                        "cubism.editor-model.model-source.texture-manager",
                        Source.class,
                        "textureManager",
                        TextureManager.class),
                m("cubism.editor-model.model-source.update-instances", Source.class, "updateInstances", void.class),
                m(
                        "cubism.editor-model.complete-pack.update-part-palette",
                        CompletePack.class,
                        "updatePartPalette",
                        void.class,
                        boolean.class),
                m("cubism.editor-model.complete-pack.update-project", CompletePack.class, "updateProject", void.class),
                m(
                        "cubism.editor-model.complete-pack.repaint-canvas",
                        CompletePack.class,
                        "repaintCanvas",
                        void.class,
                        boolean.class),
                m("cubism.editor-model.texture-manager.raw-images", TextureManager.class, "rawImages", List.class),
                m(
                        "cubism.editor-model.texture-manager.model-image-groups",
                        TextureManager.class,
                        "modelImageGroups",
                        List.class),
                m(
                        "cubism.editor-model.texture-manager.all-model-images",
                        TextureManager.class,
                        "allModelImages",
                        List.class),
                m(
                        "cubism.editor-model.texture-manager.texture-atlases",
                        TextureManager.class,
                        "textureAtlases",
                        List.class),
                m("cubism.editor-model.texture-manager.handler", TextureManager.class, "handler", Object.class),
                m("cubism.editor-model.layered-image-wrapper.image", RawWrapper.class, "image", LayeredImage.class),
                StaticSelector.classSelector("cubism.editor-model.layered-image.class", internal(LayeredImage.class)),
                m("cubism.editor-model.layered-image.guid", LayeredImage.class, "guid", Guid.class),
                m("cubism.editor-model.layered-image.name", LayeredImage.class, "name", String.class),
                m("cubism.editor-model.layered-image.width", LayeredImage.class, "width", int.class),
                m("cubism.editor-model.layered-image.height", LayeredImage.class, "height", int.class),
                m("cubism.editor-model.layered-image.children", LayeredImage.class, "children", List.class),
                StaticSelector.classSelector("cubism.editor-model.layer-entry.class", internal(LayerEntry.class)),
                m("cubism.editor-model.layer-entry.guid", LayerEntry.class, "guid", Guid.class),
                StaticSelector.classSelector("cubism.editor-model.layer-group.class", internal(LayerGroup.class)),
                m("cubism.editor-model.layer-group.children", LayerGroup.class, "children", List.class),
                StaticSelector.classSelector("cubism.editor-model.layer.class", internal(PixelLayer.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.model-image-group.class", internal(ModelImageGroupHost.class)),
                m(
                        "cubism.editor-model.model-image-group.group-name",
                        ModelImageGroupHost.class,
                        "groupName",
                        String.class),
                m("cubism.editor-model.model-image-group.memo", ModelImageGroupHost.class, "memo", String.class),
                m(
                        "cubism.editor-model.model-image-group.model-images",
                        ModelImageGroupHost.class,
                        "modelImages",
                        List.class),
                StaticSelector.classSelector("cubism.editor-model.model-image.class", internal(ModelImageHost.class)),
                m("cubism.editor-model.model-image.guid", ModelImageHost.class, "guid", Guid.class),
                m("cubism.editor-model.model-image.name", ModelImageHost.class, "name", String.class),
                m("cubism.editor-model.model-image.width", ModelImageHost.class, "width", int.class),
                m("cubism.editor-model.model-image.height", ModelImageHost.class, "height", int.class),
                m("cubism.editor-model.model-image.memo", ModelImageHost.class, "getMemo", String.class),
                m(
                        "cubism.editor-model.model-image.set-memo",
                        ModelImageHost.class,
                        "setMemo",
                        void.class,
                        String.class),
                m("cubism.editor-model.model-image.reset", ModelImageHost.class, "reset", void.class),
                m(
                        "cubism.editor-model.model-image.linked-raw-image-guids",
                        ModelImageHost.class,
                        "linkedRawImageGuids",
                        List.class),
                m(
                        "cubism.editor-model.model-image.input-filter-env",
                        ModelImageHost.class,
                        "inputFilterEnv",
                        FilterEnv.class),
                StaticSelector.classSelector(
                        "cubism.editor-model.model-image-filter-env.class", internal(FilterEnv.class)),
                m(
                        "cubism.editor-model.model-image-filter-env.has-current-image-guid",
                        FilterEnv.class,
                        "hasCurrentImageGuid",
                        boolean.class),
                m(
                        "cubism.editor-model.model-image-filter-env.current-image-guid",
                        FilterEnv.class,
                        "currentImageGuid",
                        Guid.class),
                m(
                        "cubism.editor-model.model-image-filter-env.set-current-image-guid",
                        FilterEnv.class,
                        "setCurrentImageGuid",
                        void.class,
                        Guid.class),
                m(
                        "cubism.editor-model.model-image-filter-env.has-layer-input-data",
                        FilterEnv.class,
                        "hasLayerInputData",
                        boolean.class),
                m(
                        "cubism.editor-model.model-image-filter-env.layer-input-data",
                        FilterEnv.class,
                        "layerInputData",
                        LayerSelectorMap.class),
                StaticSelector.classSelector(
                        "cubism.editor-model.layer-selector-map.class", internal(LayerSelectorMap.class)),
                m("cubism.editor-model.layer-selector-map.get", LayerSelectorMap.class, "get", List.class, Guid.class),
                m(
                        "cubism.editor-model.layer-selector-map.image-to-layer-input",
                        LayerSelectorMap.class,
                        "imageToLayerInput",
                        Map.class),
                StaticSelector.classSelector(
                        "cubism.editor-model.layer-input-data.class", internal(LayerInputData.class)),
                StaticSelector.constructor(
                        "cubism.editor-model.layer-input-data.create",
                        internal(LayerInputData.class),
                        sig(void.class, PixelLayer.class, Affine.class, Object.class),
                        StaticSelector.ACCESS_PUBLIC),
                m("cubism.editor-model.layer-input-data.layer", LayerInputData.class, "layer", PixelLayer.class),
                m("cubism.editor-model.layer-input-data.affine", LayerInputData.class, "affine", Affine.class),
                m(
                        "cubism.editor-model.layer-input-data.clipping-on-texture-px",
                        LayerInputData.class,
                        "clippingOnTexturePx",
                        Object.class),
                StaticSelector.constructor(
                        "cubism.editor-model.caffine.create",
                        internal(Affine.class),
                        sig(void.class),
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.editor-model.texture-atlas.class", internal(AtlasHost.class)),
                m("cubism.editor-model.texture-atlas.guid", AtlasHost.class, "guid", Guid.class),
                m("cubism.editor-model.texture-atlas.name", AtlasHost.class, "name", String.class),
                m("cubism.editor-model.texture-atlas.width", AtlasHost.class, "width", int.class),
                m("cubism.editor-model.texture-atlas.height", AtlasHost.class, "height", int.class),
                m("cubism.editor-model.texture-atlas.atlas-version", AtlasHost.class, "atlasVersion", int.class),
                m("cubism.editor-model.texture-atlas.model-images", AtlasHost.class, "modelImages", List.class),
                m("cubism.editor-model.guid.value", Guid.class, "value", String.class));

        return TestVerifiedResolvers.create(
                version,
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorTextureSelectorContract.READ_CAPABILITY_ID,
                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                        EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID),
                selectors,
                EditorTextureModelImageInputTest.class.getClassLoader());
    }

    private static final class Fixture {
        final CompletePack pack = new CompletePack();
        final EditMode editMode = new EditMode();
        final Guid rawGuidA = new Guid(RAW_IMG_A.value());
        final Guid rawGuidB = new Guid(RAW_IMG_B.value());
        final PixelLayer layerA1 = new PixelLayer(new Guid(LAYER_A1.value()));
        final PixelLayer layerA2 = new PixelLayer(new Guid(LAYER_A2.value()));
        final LayerGroup groupA = new LayerGroup(new Guid(LAYER_A_GROUP.value()), List.of(layerA2));
        final PixelLayer layerB1 = new PixelLayer(new Guid(LAYER_B1.value()));
        final PixelLayer layerB2 = new PixelLayer(new Guid(LAYER_B2.value()));
        final LayeredImage rawImageA = new LayeredImage(rawGuidA, "OutfitA.psd", 1024, 1024, List.of(layerA1, groupA));
        final LayeredImage rawImageB = new LayeredImage(rawGuidB, "OutfitB.psd", 1024, 1024, List.of(layerB1, layerB2));
        final ModelImageHost modelImage1;
        final ModelImageGroupHost group1;
        final TextureManager manager;
        final Source source;
        final Object model = new Object();
        final Document document;

        Fixture() {
            final LayerSelectorMap selectorMap = new LayerSelectorMap();
            selectorMap.put(rawGuidA, List.of(new LayerInputData(layerA1, new Affine(), new Object())));
            final FilterEnv env = new FilterEnv(rawGuidA, selectorMap);
            this.modelImage1 = new ModelImageHost(
                    new Guid(MODEL_IMG_1.value()), "Body", 512, 512, "", List.of(rawGuidA, rawGuidB), env);
            this.group1 = new ModelImageGroupHost("MainGroup", "", List.of(modelImage1));
            this.manager = new TextureManager(
                    List.of(new RawWrapper(rawImageA), new RawWrapper(rawImageB)),
                    List.of(group1),
                    List.of(modelImage1),
                    List.of());
            this.source = new Source(manager);
            this.document = new Document(source, model, editMode, pack);
        }
    }

    public static final class Host {
        static Document document;

        public static Host instance() {
            return new Host();
        }

        public Document currentDocument() {
            return document;
        }

        public CompletePack completePack() {
            return document.pack;
        }
    }

    public static final class Document {
        final Source source;
        final Object model;
        final EditMode editMode;
        final CompletePack pack;
        boolean dirty;

        Document(final Source source, final Object model, final EditMode editMode, final CompletePack pack) {
            this.source = source;
            this.model = model;
            this.editMode = editMode;
            this.pack = pack;
        }

        public EditMode editMode() {
            return editMode;
        }

        public void markDirty() {
            dirty = true;
        }
    }

    public static final class CompletePack {
        boolean partPaletteUpdated;
        boolean projectUpdated;
        boolean repainted;

        public void updatePartPalette(final boolean flag) {
            partPaletteUpdated = true;
        }

        public void updateProject() {
            projectUpdated = true;
        }

        public void repaintCanvas(final boolean flag) {
            repainted = true;
        }
    }

    public static final class EditMode {
        final List<String> labels = new ArrayList<>();
        final List<GroupUndo> edits = new ArrayList<>();
        int rejectAddOnCall = -1;
        private int addCallCount;
        private GroupUndo active;

        public GroupUndo begin(final String label) {
            labels.add(label);
            active = new GroupUndo(this);
            return active;
        }

        public void end() {
            if (active != null && !active.children.isEmpty()) {
                edits.add(active);
            }
            active = null;
        }

        void undo() {
            final GroupUndo last = edits.get(edits.size() - 1);
            last.undo();
        }

        void redo() {
            final GroupUndo last = edits.get(edits.size() - 1);
            last.forceRedo();
        }
    }

    public interface UndoListener {
        void onUndoRedo(Object event);
    }

    public interface Action {
        Object invoke();
    }

    public abstract static class Undoable {
        final List<UndoListener> listeners = new ArrayList<>();

        public void addListener(final UndoListener listener) {
            listeners.add(listener);
        }

        protected void notifyListeners() {
            for (final UndoListener listener : listeners) {
                listener.onUndoRedo(this);
            }
        }

        public abstract void undo();

        public abstract Undoable forceRedo();
    }

    public static final class GroupUndo extends Undoable {
        private final EditMode editMode;
        final List<Undoable> children = new ArrayList<>();

        GroupUndo(final EditMode editMode) {
            this.editMode = editMode;
        }

        public boolean addEdit(final Undoable child, final boolean merge) {
            editMode.addCallCount++;
            if (editMode.rejectAddOnCall == editMode.addCallCount) {
                return false;
            }
            children.add(child);
            return true;
        }

        @Override
        public void undo() {
            for (int i = children.size() - 1; i >= 0; i--) {
                children.get(i).undo();
            }
            notifyListeners();
        }

        @Override
        public Undoable forceRedo() {
            for (final Undoable child : children) {
                child.forceRedo();
            }
            notifyListeners();
            return this;
        }
    }

    public static final class UuUndo {
        public static final UuUndo INSTANCE = new UuUndo();

        public Undoable create(
                final String label,
                final boolean autoRedo,
                final Action redo,
                final Action undo,
                final Object listener) {
            final Undoable entry = new Undoable() {
                @Override
                public void undo() {
                    undo.invoke();
                    notifyListeners();
                }

                @Override
                public Undoable forceRedo() {
                    redo.invoke();
                    notifyListeners();
                    return this;
                }
            };
            if (autoRedo) {
                entry.forceRedo();
            }
            return entry;
        }
    }

    public static final class UndoLayerInput extends Undoable {
        private final LayerSelectorMap map;
        private final Guid guid;
        private List<LayerInputData> layers;
        private final boolean isAdd;

        @SuppressWarnings("unchecked")
        public UndoLayerInput(final LayerSelectorMap map, final Guid guid, final List<?> layers, final boolean isAdd) {
            this.map = map;
            this.guid = guid;
            this.layers = layers == null ? null : new ArrayList<>((List<LayerInputData>) layers);
            this.isAdd = isAdd;
        }

        @Override
        public void undo() {
            if (isAdd) {
                remove();
            } else {
                add();
            }
            notifyListeners();
        }

        @Override
        public Undoable forceRedo() {
            if (isAdd) {
                add();
            } else {
                remove();
            }
            notifyListeners();
            return this;
        }

        private void add() {
            map.put(guid, layers);
        }

        private void remove() {
            layers = map.get(guid);
            map.remove(guid);
        }
    }

    public static final class Source {
        final TextureManager manager;
        boolean instancesUpdated;

        Source(final TextureManager manager) {
            this.manager = manager;
        }

        public TextureManager textureManager() {
            return manager;
        }

        public void updateInstances() {
            instancesUpdated = true;
        }
    }

    public static final class TextureManager {
        final List<RawWrapper> rawImages;
        final List<ModelImageGroupHost> groups;
        final List<ModelImageHost> allModelImages;
        final List<AtlasHost> atlases;
        final Object handler = new Object();

        TextureManager(
                final List<RawWrapper> rawImages,
                final List<ModelImageGroupHost> groups,
                final List<ModelImageHost> allModelImages,
                final List<AtlasHost> atlases) {
            this.rawImages = rawImages;
            this.groups = groups;
            this.allModelImages = allModelImages;
            this.atlases = atlases;
        }

        public List<RawWrapper> rawImages() {
            return rawImages;
        }

        public List<ModelImageGroupHost> modelImageGroups() {
            return groups;
        }

        public List<ModelImageHost> allModelImages() {
            return allModelImages;
        }

        public List<AtlasHost> textureAtlases() {
            return atlases;
        }

        public Object handler() {
            return handler;
        }
    }

    public static final class RawWrapper {
        final LayeredImage image;

        RawWrapper(final LayeredImage image) {
            this.image = image;
        }

        public LayeredImage image() {
            return image;
        }
    }

    public static final class LayeredImage {
        final Guid guid;
        final String name;
        final int width;
        final int height;
        final List<LayerEntry> children;

        LayeredImage(
                final Guid guid,
                final String name,
                final int width,
                final int height,
                final List<LayerEntry> children) {
            this.guid = guid;
            this.name = name;
            this.width = width;
            this.height = height;
            this.children = children;
        }

        public Guid guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public List<LayerEntry> children() {
            return children;
        }
    }

    public abstract static class LayerEntry {
        final Guid guid;

        LayerEntry(final Guid guid) {
            this.guid = guid;
        }

        public Guid guid() {
            return guid;
        }
    }

    public static final class PixelLayer extends LayerEntry {
        PixelLayer(final Guid guid) {
            super(guid);
        }
    }

    public static final class LayerGroup extends LayerEntry {
        final List<LayerEntry> children;

        LayerGroup(final Guid guid, final List<LayerEntry> children) {
            super(guid);
            this.children = children;
        }

        public List<LayerEntry> children() {
            return children;
        }
    }

    public static final class ModelImageGroupHost {
        final String groupName;
        final String memo;
        final List<ModelImageHost> modelImages;

        ModelImageGroupHost(final String groupName, final String memo, final List<ModelImageHost> modelImages) {
            this.groupName = groupName;
            this.memo = memo;
            this.modelImages = modelImages;
        }

        public String groupName() {
            return groupName;
        }

        public String memo() {
            return memo;
        }

        public List<ModelImageHost> modelImages() {
            return modelImages;
        }
    }

    public static final class ModelImageHost {
        final Guid guid;
        final String name;
        final int width;
        final int height;
        String memo;
        final List<Guid> linkedRawImageGuids;
        final FilterEnv filterEnv;
        int resetCalls;

        ModelImageHost(
                final Guid guid,
                final String name,
                final int width,
                final int height,
                final String memo,
                final List<Guid> linkedRawImageGuids,
                final FilterEnv filterEnv) {
            this.guid = guid;
            this.name = name;
            this.width = width;
            this.height = height;
            this.memo = memo;
            this.linkedRawImageGuids = linkedRawImageGuids;
            this.filterEnv = filterEnv;
        }

        public Guid guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public String getMemo() {
            return memo;
        }

        public void setMemo(final String memo) {
            this.memo = memo;
        }

        public void reset() {
            resetCalls++;
        }

        public List<Guid> linkedRawImageGuids() {
            return linkedRawImageGuids;
        }

        public FilterEnv inputFilterEnv() {
            return filterEnv;
        }
    }

    public static final class FilterEnv {
        Guid currentImageGuid;
        final LayerSelectorMap layerInputData;

        FilterEnv(final Guid currentImageGuid, final LayerSelectorMap layerInputData) {
            this.currentImageGuid = currentImageGuid;
            this.layerInputData = layerInputData;
        }

        public boolean hasCurrentImageGuid() {
            return currentImageGuid != null;
        }

        public Guid currentImageGuid() {
            return currentImageGuid;
        }

        public void setCurrentImageGuid(final Guid guid) {
            this.currentImageGuid = guid;
        }

        public boolean hasLayerInputData() {
            return layerInputData != null;
        }

        public LayerSelectorMap layerInputData() {
            return layerInputData;
        }
    }

    public static final class LayerSelectorMap {
        final Map<Guid, List<LayerInputData>> map = new LinkedHashMap<>();

        public List<LayerInputData> get(final Guid guid) {
            return map.get(guid);
        }

        public Map<Guid, List<LayerInputData>> imageToLayerInput() {
            return map;
        }

        public void put(final Guid guid, final List<LayerInputData> layers) {
            map.put(guid, new ArrayList<>(layers));
        }

        public void remove(final Guid guid) {
            map.remove(guid);
        }
    }

    public static final class LayerInputData {
        final PixelLayer layer;
        final Affine affine;
        final Object clippingOnTexturePx;

        public LayerInputData(final PixelLayer layer, final Affine affine, final Object clippingOnTexturePx) {
            this.layer = layer;
            this.affine = affine;
            this.clippingOnTexturePx = clippingOnTexturePx;
        }

        public PixelLayer layer() {
            return layer;
        }

        public Affine affine() {
            return affine;
        }

        public Object clippingOnTexturePx() {
            return clippingOnTexturePx;
        }
    }

    public static final class Affine {}

    public static final class AtlasHost {
        final Guid guid = new Guid("atlas-1");

        public Guid guid() {
            return guid;
        }

        public String name() {
            return "Atlas";
        }

        public int width() {
            return 1024;
        }

        public int height() {
            return 1024;
        }

        public int atlasVersion() {
            return 1;
        }

        public List<Object> modelImages() {
            return List.of();
        }
    }

    public static final class Guid {
        final String value;

        Guid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
