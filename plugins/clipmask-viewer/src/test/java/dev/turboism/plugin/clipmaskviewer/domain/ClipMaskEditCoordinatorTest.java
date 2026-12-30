package dev.turboism.plugin.clipmaskviewer.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskEditCoordinator.EditResult;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskEditCoordinator.EditStatus;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ClipMaskEditCoordinatorTest {

    @Test
    void selectArtMeshAndBatchSelectUseResolvedArtMeshIds() {
        final RecordingSelectionService selection = new RecordingSelectionService();
        final Fixture fixture = new Fixture(selection, new FakeTransactionService(false), true);
        final ClipMaskEditCoordinator coordinator = new ClipMaskEditCoordinator(fixture.context);

        assertTrue(coordinator.isSelectionAvailable());
        final ClipMaskRecord rec1 = new ClipMaskRecord("guid-1", "ArtMesh_1", "Mesh 1", false, List.of());
        final ClipMaskRecord rec2 = new ClipMaskRecord("guid-2", "", "Mesh 2", false, List.of());

        final ModelSelectionResult single = coordinator.selectArtMesh(rec1, null, true);
        assertTrue(single.isSuccess());
        assertEquals(new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMesh_1"), selection.lastSingleTarget);
        assertTrue(selection.lastFocus);

        final ModelSelectionResult batch = coordinator.selectArtMeshes(List.of(rec1, rec2, rec1), false);
        assertTrue(batch.isSuccess());
        assertEquals(
                List.of(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMesh_1"),
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "guid-2")),
                selection.lastBatchTargets);
        assertFalse(selection.lastFocus);
    }

    @Test
    void normalizeOrderConflictsCommitsSingleTransactionWithExpectedReplacements() {
        final FakeTransactionService tx = new FakeTransactionService(false);
        final Fixture fixture = new Fixture(new RecordingSelectionService(), tx, true);
        fixture.addDrawable("m1", "ArtMesh_M1", List.of(), false);
        fixture.addDrawable("m2", "ArtMesh_M2", List.of(), false);
        fixture.addDrawable("u1", "ArtMesh_U1", List.of("ArtMesh_M1", "ArtMesh_M2"), false);
        fixture.addDrawable("u2", "ArtMesh_U2", List.of("ArtMesh_M2", "ArtMesh_M1"), false);

        final List<ClipMaskRecord> records = List.of(
                new ClipMaskRecord("u1", "ArtMesh_U1", "User 1", false, List.of("m1", "m2")),
                new ClipMaskRecord("u2", "ArtMesh_U2", "User 2", false, List.of("m2", "m1")));
        final ClipMaskAnalyzer.NormalizationPlan plan = ClipMaskAnalyzer.buildNormalizationPlan(records);

        final ClipMaskEditCoordinator coordinator = new ClipMaskEditCoordinator(fixture.context);
        final EditResult result = coordinator.normalizeOrderConflicts(plan);

        assertEquals(EditStatus.COMMITTED, result.status());
        assertEquals(1, result.affectedCount());
        assertEquals(1, tx.executedCount);
        assertEquals(1, fixture.replacements.size());
        final ClipMaskReplacement replacement = fixture.replacements.get(0);
        assertEquals(new ArtMeshId("ArtMesh_U2"), replacement.targetArtMeshId());
        assertEquals(
                List.of(new ArtMeshId("ArtMesh_M2"), new ArtMeshId("ArtMesh_M1")),
                replacement.expectedMaskArtMeshIds());
        assertEquals(
                List.of(new ArtMeshId("ArtMesh_M1"), new ArtMeshId("ArtMesh_M2")),
                replacement.replacementMaskArtMeshIds());
        assertFalse(replacement.replacementInverted());
    }

    @Test
    void removeSingleMaskUsesReplacementWhenNonEmptyAndClearWhenLastMask() {
        final FakeTransactionService tx = new FakeTransactionService(false);
        final Fixture fixture = new Fixture(new RecordingSelectionService(), tx, true);
        fixture.addDrawable("m1", "ArtMesh_M1", List.of(), false);
        fixture.addDrawable("m2", "ArtMesh_M2", List.of(), false);
        final FakeDrawable u1 = fixture.addDrawable("u1", "ArtMesh_U1", List.of("ArtMesh_M1", "ArtMesh_M2"), true);
        final FakeDrawable u2 = fixture.addDrawable("u2", "ArtMesh_U2", List.of("ArtMesh_M1"), true);

        final ClipMaskEditCoordinator coordinator = new ClipMaskEditCoordinator(fixture.context);

        final EditResult partial = coordinator.removeSingleMask(
                new ClipMaskRecord("u1", "ArtMesh_U1", "User 1", true, List.of("m1", "m2")), "m1");
        assertEquals(EditStatus.COMMITTED, partial.status());
        assertEquals(1, fixture.replacements.size());
        assertEquals(
                List.of(new ArtMeshId("ArtMesh_M2")),
                fixture.replacements.get(0).replacementMaskArtMeshIds());
        assertTrue(fixture.replacements.get(0).replacementInverted());
        assertEquals(List.of(new ArtMeshId("ArtMesh_M1"), new ArtMeshId("ArtMesh_M2")), u1.maskIds);

        final EditResult lastRemoved = coordinator.removeSingleMask(
                new ClipMaskRecord("u2", "ArtMesh_U2", "User 2", true, List.of("m1")), "m1");
        assertEquals(EditStatus.COMMITTED, lastRemoved.status());
        assertTrue(u2.maskIds.isEmpty());
        assertFalse(u2.inverted);
        assertEquals(2, tx.executedCount);
    }

    @Test
    void toggleInvertedMaskHandlesCubism40ConstraintAndDisabling() {
        final FakeTransactionService tx = new FakeTransactionService(false);
        final Fixture fixture = new Fixture(new RecordingSelectionService(), tx, true);
        fixture.addDrawable("m1", "ArtMesh_M1", List.of(), false);
        final FakeDrawable u1 = fixture.addDrawable("u1", "ArtMesh_U1", List.of("ArtMesh_M1"), false);
        u1.rejectInvertedBelow40 = true;

        final ClipMaskEditCoordinator coordinator = new ClipMaskEditCoordinator(fixture.context);
        final EditResult blocked =
                coordinator.toggleInvertedMask(new ClipMaskRecord("u1", "ArtMesh_U1", "User 1", false, List.of("m1")));

        assertEquals(EditStatus.UNSUPPORTED_VERSION, blocked.status());
        assertFalse(u1.inverted);

        u1.rejectInvertedBelow40 = false;
        final EditResult enabled =
                coordinator.toggleInvertedMask(new ClipMaskRecord("u1", "ArtMesh_U1", "User 1", false, List.of("m1")));
        assertEquals(EditStatus.COMMITTED, enabled.status());
        assertTrue(u1.inverted);

        final EditResult disabled =
                coordinator.toggleInvertedMask(new ClipMaskRecord("u1", "ArtMesh_U1", "User 1", true, List.of("m1")));
        assertEquals(EditStatus.COMMITTED, disabled.status());
        assertEquals(1, fixture.replacements.size());
        assertFalse(fixture.replacements.get(0).replacementInverted());
    }

    @Test
    void clearAllMasksResetsMasksAndInvertedFlagInOneTransaction() {
        final FakeTransactionService tx = new FakeTransactionService(false);
        final Fixture fixture = new Fixture(new RecordingSelectionService(), tx, true);
        fixture.addDrawable("m1", "ArtMesh_M1", List.of(), false);
        final FakeDrawable u1 = fixture.addDrawable("u1", "ArtMesh_U1", List.of("ArtMesh_M1"), true);

        final ClipMaskEditCoordinator coordinator = new ClipMaskEditCoordinator(fixture.context);
        final EditResult result =
                coordinator.clearAllMasks(new ClipMaskRecord("u1", "ArtMesh_U1", "User 1", true, List.of("m1")));

        assertEquals(EditStatus.COMMITTED, result.status());
        assertEquals(1, tx.executedCount);
        assertTrue(u1.maskIds.isEmpty());
        assertFalse(u1.inverted);
    }

    @Test
    void unavailableServicesAndRollbackFailClosedWithoutExceptions() {
        final Fixture unavailable =
                new Fixture(ModelSelectionService.unavailable(), AuthoringTransactionService.unavailable(), false);
        final ClipMaskEditCoordinator readOnly = new ClipMaskEditCoordinator(unavailable.context);

        assertFalse(readOnly.isSelectionAvailable());
        assertFalse(readOnly.isEditingAvailable());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                readOnly.selectArtMesh(new ClipMaskRecord("u1", "ArtMesh_1", "U1", false, List.of("m1")), null, false)
                        .status());
        assertEquals(
                EditStatus.UNAVAILABLE,
                readOnly.clearAllMasks(new ClipMaskRecord("u1", "ArtMesh_1", "U1", false, List.of("m1")))
                        .status());

        final FakeTransactionService rollingBack = new FakeTransactionService(true);
        final Fixture rollbackFixture = new Fixture(new RecordingSelectionService(), rollingBack, true);
        final ClipMaskEditCoordinator rollbackCoordinator = new ClipMaskEditCoordinator(rollbackFixture.context);
        // Missing drawable in active model throws inside callback -> rolled back cleanly.
        final EditResult rolledBack = rollbackCoordinator.clearAllMasks(
                new ClipMaskRecord("missing", "ArtMesh_Missing", "Missing", false, List.of("m1")));
        assertEquals(EditStatus.ROLLED_BACK, rolledBack.status());
    }

    private static final class Fixture {
        private final Map<String, FakeDrawable> drawables = new LinkedHashMap<>();
        private final List<ClipMaskReplacement> replacements = new ArrayList<>();
        private final PluginContext context;

        private Fixture(
                final ModelSelectionService selectionService,
                final AuthoringTransactionService txService,
                final boolean modelAvailable) {
            final Drawables drawablesApi = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(),
                    new Class<?>[] {Drawables.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "all" ->
                            drawables.values().stream()
                                    .map(FakeDrawable::asProxy)
                                    .toList();
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "drawables" -> drawablesApi;
                        case "replaceArtMeshClipMasks" -> {
                            @SuppressWarnings("unchecked")
                            final List<ClipMaskReplacement> batch = (List<ClipMaskReplacement>) args[0];
                            replacements.addAll(batch);
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final CubismModelAccess modelAccess = new CubismModelAccess() {
                @Override
                public boolean isAvailable() {
                    return modelAvailable;
                }

                @Override
                public CubismModel active() {
                    if (!modelAvailable) {
                        throw new IllegalStateException("No active model");
                    }
                    return model;
                }
            };
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "authoringTransactions" -> txService;
                        case "model" -> modelAccess;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            this.context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "cubism" -> cubism;
                        case "services" ->
                            PluginServices.builder()
                                    .install(ModelSelectionService.class, selectionService)
                                    .build();
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private FakeDrawable addDrawable(
                final String guid, final String id, final List<String> maskIds, final boolean inverted) {
            final FakeDrawable drawable = new FakeDrawable(
                    guid,
                    new ArtMeshId(id),
                    maskIds.stream().map(ArtMeshId::new).toList(),
                    inverted);
            drawables.put(guid, drawable);
            return drawable;
        }
    }

    private static final class FakeDrawable {
        private final String guid;
        private final ArtMeshId id;
        private List<ArtMeshId> maskIds;
        private boolean inverted;
        private boolean rejectInvertedBelow40;

        private FakeDrawable(
                final String guid, final ArtMeshId id, final List<ArtMeshId> maskIds, final boolean inverted) {
            this.guid = guid;
            this.id = id;
            this.maskIds = List.copyOf(maskIds);
            this.inverted = inverted;
        }

        private Drawable asProxy() {
            return (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(),
                    new Class<?>[] {Drawable.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "guid" -> guid;
                        case "id" -> id;
                        case "maskIds" -> maskIds;
                        case "invertedMask" -> inverted;
                        case "setClippingMaskIds" -> {
                            @SuppressWarnings("unchecked")
                            final List<ArtMeshId> next = (List<ArtMeshId>) args[0];
                            maskIds = List.copyOf(next);
                            yield null;
                        }
                        case "setInvertedMask" -> {
                            final boolean next = (Boolean) args[0];
                            if (next && rejectInvertedBelow40) {
                                throw new UnsupportedOperationException(
                                        "Inverted clipping masks require a Cubism 4.0+ model target (CUB3-2528).");
                            }
                            inverted = next;
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    private static final class FakeTransactionService implements AuthoringTransactionService {
        private final boolean forceRollbackOnFailure;
        private int executedCount;

        private FakeTransactionService(final boolean forceRollbackOnFailure) {
            this.forceRollbackOnFailure = forceRollbackOnFailure;
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            executedCount++;
            final HistorySnapshot before =
                    new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false);
            try {
                final T value = work.run();
                final HistorySnapshot after =
                        new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1, 2, 0, List.of(), true, false);
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + executedCount, options.label(), before, after, Optional.of("hist-" + executedCount));
                return AuthoringTransactionResult.committed(value, receipt);
            } catch (Exception failure) {
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + executedCount, options.label(), before, before, Optional.empty());
                return AuthoringTransactionResult.rolledBack(
                        receipt, forceRollbackOnFailure ? "rolled-back" : "callback-failed");
            }
        }
    }

    private static final class RecordingSelectionService implements ModelSelectionService {
        private ModelObjectReference lastSingleTarget;
        private List<ModelObjectReference> lastBatchTargets = List.of();
        private boolean lastFocus;

        @Override
        public ModelSelectionResult selectObject(final ModelObjectReference target, final boolean focusViewport) {
            lastSingleTarget = target;
            lastFocus = focusViewport;
            return focusViewport ? ModelSelectionResult.selectedAndFocused() : ModelSelectionResult.selected();
        }

        @Override
        public ModelSelectionResult selectObjects(
                final List<ModelObjectReference> targets, final boolean focusViewport) {
            lastBatchTargets = List.copyOf(targets);
            lastFocus = focusViewport;
            return focusViewport ? ModelSelectionResult.selectedAndFocused() : ModelSelectionResult.selected();
        }

        @Override
        public ModelSelectionResult selectParameter(final ParameterId parameterId) {
            return ModelSelectionResult.selected();
        }
    }
}
