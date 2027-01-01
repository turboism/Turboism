package dev.turboism.adapter.cubism.textureatlas;

import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasFixture.PROFILE_5_3_02;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasFixture.provider;
import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasFixture.resolver;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutProvider.ApplyOutcome;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPageSize;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies texture-atlas layout apply composition with ambient authoring transactions: joining an
 * open root edit group via {@link EditorAuthoringWriter}, rolling back on root failure, and failing
 * closed before staging when no writer is supplied, {@code turboism.editorAmbientEnvelopeJoin} is
 * {@code false}, or {@code cubism.editor-model.undo.group-undo} is unavailable.
 */
class VerifiedTextureAtlasLayoutProviderAmbientTransactionTest {

    private static final String AMBIENT_ENVELOPE_JOIN_PROPERTY = "turboism.editorAmbientEnvelopeJoin";

    @Test
    void refusesToApplyWithoutWriterWhileAnAmbientAuthoringTransactionIsOpen() {
        final var fixture = new VerifiedTextureAtlasFixture.Fixture(false);
        fixture.data.failTextureGeneration = true;
        final var provider = provider(resolver("5.3.02", true), "session", fixture, PROFILE_5_3_02, () -> true);
        final var before = provider.current().orElseThrow();
        final var atlas = fixture.source.textureManager.atlases.get(0);

        assertEquals(
                ApplyOutcome.REJECTED,
                provider.apply(before, plan()),
                "The apply must refuse while the ambient scope is open without an authoring writer.");

        assertUntouched(fixture, atlas, before, provider);
    }

    @Test
    void joinsAmbientAuthoringTransactionAndSharesRootUndoGroupRefreshAndDirtyMark() {
        final var fixture = new VerifiedTextureAtlasFixture.Fixture(false);
        final var resolver = resolverWithGroupUndo(true);
        final var host = new FixtureTransactionHost(fixture);
        final var coordinator = new EditorAuthoringTransactionCoordinator(host);
        final var writer = coordinatorWriter(coordinator, resolver, host::binding);
        final var provider =
                provider(resolver, "session", fixture, PROFILE_5_3_02, coordinator::ambientScopeActive, writer);
        final var before = provider.current().orElseThrow();

        final AuthoringTransactionResult<ApplyOutcome> result = coordinator.execute(
                host.binding(),
                AuthoringTransactionOptions.of("Batch Atlas Layout"),
                () -> provider.apply(before, plan()));

        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(Optional.of(ApplyOutcome.APPLIED), result.value());
        assertEquals(List.of("Batch Atlas Layout"), fixture.document.editMode.edits);
        assertEquals(1, fixture.document.editMode.undos.size());
        assertEquals(List.of(false), fixture.document.editMode.rollbacks);
        assertEquals(1, fixture.document.dirtyCount);
        assertEquals(1, fixture.source.refreshCount);
        assertEquals(1, fixture.document.repaintCount);
        assertEquals(
                plan().placements(),
                provider.current().orElseThrow().currentPlan().placements());

        fixture.document.editMode.undo();
        assertEquals(
                List.of("atlas-a"),
                fixture.source.textureManager.atlases.stream()
                        .map(VerifiedTextureAtlasFixture.Atlas::name)
                        .toList());
        fixture.document.editMode.redo();
        assertEquals(
                List.of("001 PSD"),
                fixture.source.textureManager.atlases.stream()
                        .map(VerifiedTextureAtlasFixture.Atlas::name)
                        .toList());
    }

    @Test
    void rollsBackAdmittedAtlasLayoutWhenAmbientTransactionFailsLater() {
        final var fixture = new VerifiedTextureAtlasFixture.Fixture(false);
        final var resolver = resolverWithGroupUndo(true);
        final var host = new FixtureTransactionHost(fixture);
        final var coordinator = new EditorAuthoringTransactionCoordinator(host);
        final var writer = coordinatorWriter(coordinator, resolver, host::binding);
        final var provider =
                provider(resolver, "session", fixture, PROFILE_5_3_02, coordinator::ambientScopeActive, writer);
        final var before = provider.current().orElseThrow();
        final var originalAtlas = fixture.source.textureManager.atlases.get(0);

        final AuthoringTransactionResult<Void> result =
                coordinator.execute(host.binding(), AuthoringTransactionOptions.of("Failing Batch"), () -> {
                    assertEquals(ApplyOutcome.APPLIED, provider.apply(before, plan()));
                    throw new IllegalStateException("downstream authoring step failed");
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(1, host.groupUndoCalls);
        assertEquals(List.of(true), fixture.document.editMode.rollbacks);
        assertEquals(0, fixture.document.dirtyCount);
        assertEquals(1, fixture.source.textureManager.atlases.size());
        assertSame(originalAtlas, fixture.source.textureManager.atlases.get(0));
        assertEquals(before.currentPlan(), provider.current().orElseThrow().currentPlan());
    }

    @Test
    void killSwitchFailsClosedBeforeStagingOrNativeEditInsideAmbientTransaction() {
        final var fixture = new VerifiedTextureAtlasFixture.Fixture(false);
        fixture.data.failTextureGeneration = true;
        final var resolver = resolverWithGroupUndo(true);
        final var host = new FixtureTransactionHost(fixture);
        final var coordinator = new EditorAuthoringTransactionCoordinator(host);
        final var writer = coordinatorWriter(coordinator, resolver, host::binding);
        final var provider =
                provider(resolver, "session", fixture, PROFILE_5_3_02, coordinator::ambientScopeActive, writer);
        final var before = provider.current().orElseThrow();
        final var originalAtlas = fixture.source.textureManager.atlases.get(0);

        final String previous = System.getProperty(AMBIENT_ENVELOPE_JOIN_PROPERTY);
        System.setProperty(AMBIENT_ENVELOPE_JOIN_PROPERTY, "false");
        try {
            final AuthoringTransactionResult<ApplyOutcome> result = coordinator.execute(
                    host.binding(),
                    AuthoringTransactionOptions.of("Kill Switch Batch"),
                    () -> provider.apply(before, plan()));
            assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
            assertEquals(Optional.of(ApplyOutcome.REJECTED), result.value());
        } finally {
            if (previous == null) {
                System.clearProperty(AMBIENT_ENVELOPE_JOIN_PROPERTY);
            } else {
                System.setProperty(AMBIENT_ENVELOPE_JOIN_PROPERTY, previous);
            }
        }

        assertUntouched(fixture, originalAtlas, before, provider);
    }

    @Test
    void missingGroupUndoFailsClosedBeforeStagingOrNativeEditInsideAmbientTransaction() {
        final var fixture = new VerifiedTextureAtlasFixture.Fixture(false);
        fixture.data.failTextureGeneration = true;
        final var resolver = resolverWithGroupUndo(false);
        final var host = new FixtureTransactionHost(fixture);
        final var coordinator = new EditorAuthoringTransactionCoordinator(host);
        final var writer = coordinatorWriter(coordinator, resolver, host::binding);
        final var provider =
                provider(resolver, "session", fixture, PROFILE_5_3_02, coordinator::ambientScopeActive, writer);
        final var before = provider.current().orElseThrow();
        final var originalAtlas = fixture.source.textureManager.atlases.get(0);

        final AuthoringTransactionResult<ApplyOutcome> result = coordinator.execute(
                host.binding(),
                AuthoringTransactionOptions.of("Missing GroupUndo Batch"),
                () -> provider.apply(before, plan()));

        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
        assertEquals(Optional.of(ApplyOutcome.REJECTED), result.value());
        assertUntouched(fixture, originalAtlas, before, provider);
    }

    @Test
    void appliesOutsideAnAmbientTransactionExactlyAsBefore() {
        final var fixture = new VerifiedTextureAtlasFixture.Fixture(false);
        final var provider = provider(resolver("5.3.02", true), "session", fixture, PROFILE_5_3_02, () -> false);
        final var before = provider.current().orElseThrow();

        assertEquals(ApplyOutcome.APPLIED, provider.apply(before, plan()));
        assertEquals(List.of("Update TextureAtlas"), fixture.document.editMode.edits);
        assertEquals(1, fixture.document.editMode.undos.size());
        assertEquals(List.of(false), fixture.document.editMode.rollbacks);
        assertEquals(1, fixture.document.dirtyCount);
        assertEquals(
                plan().placements(),
                provider.current().orElseThrow().currentPlan().placements());
    }

    private static void assertUntouched(
            final VerifiedTextureAtlasFixture.Fixture fixture,
            final VerifiedTextureAtlasFixture.Atlas originalAtlas,
            final TextureAtlasAuthoringState before,
            final VerifiedTextureAtlasLayoutProvider provider) {
        assertTrue(
                fixture.document.editMode.edits.isEmpty(),
                "The refusal must happen before the edit-mode group is opened.");
        assertTrue(fixture.document.editMode.undos.isEmpty(), "No atlas Undo may be staged.");
        assertTrue(fixture.document.editMode.rollbacks.isEmpty(), "No edit-mode end may run.");
        assertEquals(0, fixture.document.dirtyCount);
        assertEquals(0, fixture.document.repaintCount);
        assertEquals(0, fixture.source.semanticRelinkCount);
        assertEquals(0, fixture.source.verifyCount);
        assertEquals(0, fixture.source.refreshCount);
        assertEquals(0, fixture.data.applyCount);
        assertSame(
                originalAtlas, fixture.source.textureManager.atlases.get(0), "The original atlas must stay in place.");
        assertEquals(before, provider.current().orElseThrow(), "The observed state must be untouched.");
    }

    private static VerifiedMemberResolver resolverWithGroupUndo(final boolean authorizeGroupUndo) {
        return resolver("5.3.02", true, authorizeGroupUndo);
    }

    private static EditorAuthoringWriter coordinatorWriter(
            final EditorAuthoringTransactionCoordinator coordinator,
            final VerifiedMemberResolver resolver,
            final java.util.function.Supplier<EditorAuthoringTransactionCoordinator.Binding> binding) {
        return write -> {
            if (coordinator.ambientScopeActive()) {
                if ("false".equalsIgnoreCase(System.getProperty(AMBIENT_ENVELOPE_JOIN_PROPERTY))
                        || !resolver.authorizesFeature(
                                EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                                EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID,
                                Set.of("cubism.editor-model.undo.group-undo"))) {
                    throw new EditorAmbientTransactionRejection(write.refusalLabel());
                }
            }
            coordinator.mutateEnvelopeOrStandalone(
                    binding.get(), write.contribution(coordinator::ambientGroupUndoApplied));
        };
    }

    private static final class FixtureTransactionHost implements EditorAuthoringTransactionCoordinator.Host {
        private final VerifiedTextureAtlasFixture.Fixture fixture;
        private final List<HistoryEntry> entries = new ArrayList<>();
        private int groupUndoCalls;

        private FixtureTransactionHost(final VerifiedTextureAtlasFixture.Fixture fixture) {
            this.fixture = fixture;
        }

        EditorAuthoringTransactionCoordinator.Binding binding() {
            return new EditorAuthoringTransactionCoordinator.Binding(
                    "plugin.test", "session", 1L, "model-a", 1L, Thread.currentThread());
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1L,
                    entries.size(),
                    entries.size(),
                    List.copyOf(entries),
                    !entries.isEmpty(),
                    false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            return fixture.document.editMode.beginEdit(label);
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {
            fixture.document.editMode.endEdit(abort, null);
            if (!abort) {
                final String id = "entry-" + (entries.size() + 1);
                entries.add(new HistoryEntry(
                        entries.size(),
                        "Update TextureAtlas",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId(id)),
                        Optional.empty()));
            }
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code;
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {
            groupUndoCalls++;
            ((VerifiedTextureAtlasFixture.GroupUndo) edit).undo();
        }

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<EditorRefreshRequirement> requirements) {
            if (requirements.contains(EditorRefreshRequirement.MODEL_INSTANCES)) {
                fixture.source.updateInstances();
            }
            if (requirements.contains(EditorRefreshRequirement.MARK_DIRTY)) {
                fixture.document.markDirty();
            }
            if (requirements.contains(EditorRefreshRequirement.CANVAS)) {
                fixture.document.completePack.repaintCanvas(true);
            }
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            if (after.entries().size() <= before.entries().size()) {
                return Optional.empty();
            }
            return after.entries().get(after.entries().size() - 1).entryId().map(HistoryEntryId::value);
        }
    }

    private static TextureAtlasLayoutPlan plan() {
        return new TextureAtlasLayoutPlan(
                16,
                8,
                1,
                List.of("001 PSD"),
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, 1, 1, 4, 3, false),
                        new TextureAtlasPlacement("texture-b", 0, 8, 1, 2, 2, false)),
                1D,
                List.of(new TextureAtlasPageSize(16, 8)));
    }
}
