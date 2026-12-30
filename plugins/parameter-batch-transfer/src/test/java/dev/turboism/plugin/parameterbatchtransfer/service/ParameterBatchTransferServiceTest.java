package dev.turboism.plugin.parameterbatchtransfer.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferOutcome;
import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferRow;
import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferStatus;
import dev.turboism.plugin.parameterbatchtransfer.domain.BoundParameterSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.MorphTarget;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroupChild;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.test.fake.FakeDrawable;
import dev.turboism.test.fake.FakeParameter;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ParameterBatchTransferServiceTest {

    private final ParameterBatchTransferService service = new ParameterBatchTransferService();

    private static ParameterBinding binding(final ParameterId parameterId, final boolean morph) {
        return new ParameterBinding(
                ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1")),
                parameterId,
                morph ? ParameterBindingFamily.BLEND_SHAPE : ParameterBindingFamily.KEYFORM_GRID,
                List.of(new ParameterBindingPoint(new ParameterBindingPointId("p"), 0.5f)));
    }

    private static ParameterBinding keyformBinding(final String parameterId, final float... values) {
        final ArrayList<ParameterBindingPoint> points = new ArrayList<>();
        for (int index = 0; index < values.length; index++) {
            points.add(
                    new ParameterBindingPoint(new ParameterBindingPointId(parameterId + ":" + index), values[index]));
        }
        return new ParameterBinding(
                ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1")),
                new ParameterId(parameterId),
                ParameterBindingFamily.KEYFORM_GRID,
                points);
    }

    private static BoundParameterSnapshot bound(final String id, final String label, final String markers) {
        return new BoundParameterSnapshot(
                new ParameterId(id),
                label,
                label,
                markers,
                markers.contains("M"),
                markers.contains("C"),
                markers.contains("M") ? ParameterBindingFamily.BLEND_SHAPE : ParameterBindingFamily.KEYFORM_GRID,
                binding(new ParameterId(id), markers.contains("M")));
    }

    private static BoundParameterSnapshot candidate(
            final String id, final String label, final boolean morph, final boolean combined) {
        return new BoundParameterSnapshot(
                new ParameterId(id),
                label,
                label,
                (morph ? "M" : "") + (combined ? "C" : ""),
                morph,
                combined,
                null,
                null);
    }

    @Test
    void sessionForBuildsBoundSnapshotsWithMarkersAndLabels() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "Param One", ParameterType.BLEND_SHAPE, false));
        model.parameters.add(new FakeParameter("p2", null, ParameterType.NORMAL, true));
        model.parameters.add(new FakeParameter("p3", "Param Three", ParameterType.NORMAL, false));
        model.drawable.bindings.add(binding(new ParameterId("p1"), true));
        model.drawable.bindings.add(binding(new ParameterId("p2"), false));

        final ParameterBatchTransferService.Session session =
                service.sessionFor(model, ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1")));

        assertEquals(
                List.of("p1", "p2"),
                session.bound().stream()
                        .map(snapshot -> snapshot.parameterId().value())
                        .toList());
        final BoundParameterSnapshot morph = session.bound().get(0);
        assertEquals("Param One(p1)", morph.label());
        assertEquals("M", morph.markers());
        assertTrue(morph.morph());
        assertFalse(morph.combined());
        assertEquals(binding(new ParameterId("p1"), true), morph.binding());
        final BoundParameterSnapshot combined = session.bound().get(1);
        assertEquals("p2", combined.label()); // name absent -> id
        assertEquals("C", combined.markers());
        assertTrue(combined.combined());
        assertEquals(3, session.candidates().size());
    }

    @Test
    void sessionForOrdersBoundRowsByModelParameterOrder() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false));
        model.drawable.bindings.add(binding(new ParameterId("p3"), false));
        model.drawable.bindings.add(binding(new ParameterId("orphan"), false));
        model.drawable.bindings.add(binding(new ParameterId("p1"), false));

        final ParameterBatchTransferService.Session session =
                service.sessionFor(model, ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1")));

        // Binding order p3, orphan, p1 becomes model order p1, p3 with the unlisted id last.
        assertEquals(
                List.of("p1", "p3", "orphan"),
                session.bound().stream()
                        .map(snapshot -> snapshot.parameterId().value())
                        .toList());
    }

    @Test
    void sessionForPrefersParameterPaletteTreeOrderOverRawParameterSetOrder() {
        final FakeParameterGroup folder = new FakeParameterGroup(
                "Folder16",
                Optional.of(new ParameterGroupId("Root")),
                List.of(
                        ParameterGroupChild.parameter(new ParameterId("ParamAngleZ")),
                        ParameterGroupChild.parameter(new ParameterId("ParamEyeBallX"))));
        final FakeParameterGroup root = new FakeParameterGroup(
                "Root",
                Optional.empty(),
                List.of(
                        ParameterGroupChild.parameter(new ParameterId("ParamAngleX")),
                        ParameterGroupChild.parameter(new ParameterId("ParamAngleY2")),
                        ParameterGroupChild.group(folder.id())));
        final FakeModel model = new FakeModel(List.of(root, folder));
        // Raw CParameterSet creation order has ParamAngleY2 last, while palette tree places it before Folder16.
        model.parameters.add(new FakeParameter("ParamAngleX", "Angle X", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("ParamAngleZ", "Angle Z", ParameterType.BLEND_SHAPE, false));
        model.parameters.add(new FakeParameter("ParamEyeBallX", "EyeBall X", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("ParamAngleY2", "Angle Y", ParameterType.NORMAL, false));
        model.drawable.bindings.add(binding(new ParameterId("ParamAngleX"), false));
        model.drawable.bindings.add(binding(new ParameterId("ParamAngleZ"), true));
        model.drawable.bindings.add(binding(new ParameterId("ParamEyeBallX"), false));
        model.drawable.bindings.add(binding(new ParameterId("ParamAngleY2"), false));

        final ParameterBatchTransferService.Session session =
                service.sessionFor(model, ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1")));

        final List<String> expectedOrder = List.of("ParamAngleX", "ParamAngleY2", "ParamAngleZ", "ParamEyeBallX");
        assertEquals(
                expectedOrder,
                session.bound().stream()
                        .map(snapshot -> snapshot.parameterId().value())
                        .toList());
        assertEquals(
                expectedOrder,
                session.candidates().stream()
                        .map(snapshot -> snapshot.parameterId().value())
                        .toList());
    }

    @Test
    void sessionForDeformerResolvesBindingsByIdAcrossFamilies() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        final FakeDeformer deformer = new FakeDeformer("warp-1");
        deformer.bindings.add(binding(new ParameterId("p1"), false));
        model.deformers.add(deformer);

        final ParameterBatchTransferService.Session warpSession =
                service.sessionFor(model, ParameterBindingTarget.warpDeformer(new DeformerId("warp-1")));
        assertEquals(1, warpSession.bound().size());
        assertEquals("p1", warpSession.bound().get(0).parameterId().value());
    }

    @Test
    void sessionForUnknownOwnerYieldsNoBoundParameters() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));

        final ParameterBatchTransferService.Session session =
                service.sessionFor(model, ParameterBindingTarget.artMesh(new ArtMeshId("missing-mesh")));

        assertTrue(session.bound().isEmpty());
        assertEquals(1, session.candidates().size());
    }

    @Test
    void targetCandidatesForMorphSourceOfferOnlyMorphTargets() {
        final ParameterBatchTransferService.Session session = new ParameterBatchTransferService.Session(
                List.of(bound("src", "Source", "M"), bound("bound-other", "Bound Other", "M")),
                List.of(
                        candidate("z-param", "Zulu", true, false),
                        candidate("bound-other", "Bound Other", true, false),
                        candidate("src", "Source", true, false),
                        candidate("a-param", "alpha", true, false),
                        candidate("normal-param", "Normal", false, false),
                        candidate("combined-param", "Combined", true, true)));
        final BoundParameterSnapshot source = session.bound().get(0);

        final List<BoundParameterSnapshot> candidates = service.targetCandidates(session, source);

        // morph source: only morph targets (combined or not), bound-other excluded,
        // source kept, model parameter order preserved
        assertTrue(candidates.stream().allMatch(BoundParameterSnapshot::morph));
        assertEquals(
                List.of("Zulu", "Source", "alpha", "Combined"),
                candidates.stream().map(BoundParameterSnapshot::label).toList());
    }

    @Test
    void targetCandidatesForNonMorphSourceExcludeMorphTargets() {
        final ParameterBatchTransferService.Session session = new ParameterBatchTransferService.Session(
                List.of(bound("src", "Source", "")),
                List.of(
                        candidate("src", "Source", false, false),
                        candidate("normal-param", "Normal", false, false),
                        candidate("combined-param", "Combined", false, true),
                        candidate("morph-param", "Morph", true, false)));
        final BoundParameterSnapshot source = session.bound().get(0);

        final List<BoundParameterSnapshot> candidates = service.targetCandidates(session, source);

        // non-morph source (normal or combined): every non-morph target, morph excluded
        assertTrue(candidates.stream().noneMatch(BoundParameterSnapshot::morph));
        assertEquals(
                List.of("Source", "Normal", "Combined"),
                candidates.stream().map(BoundParameterSnapshot::label).toList());
    }

    @Test
    void applySkipsSameParameterRowsAndCountsFailures() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false));
        model.batch.failingSources.add(new ParameterId("p3"));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));
        final List<BatchTransferRow> rows = List.of(
                BatchTransferRow.keep(bound("p1", "One", "")), // skipped: same target
                new BatchTransferRow(bound("p2", "Two", ""), new ParameterId("p1"), true), // applied + inverted
                new BatchTransferRow(bound("p3", "Three", ""), new ParameterId("p2"), false) // fails
                );

        final BatchTransferOutcome outcome = service.apply(model, owner, rows);

        assertEquals(1, outcome.applied());
        assertEquals(1, outcome.failed());
        assertEquals(BatchTransferStatus.PARTIAL, outcome.status());
        assertEquals(1, model.batch.clampedPlans.size());
        assertTrue(
                model.batch.clampedPlans.get(0).invertAfterTransfer(),
                "inversion is delegated to atomic clamped transfer");
        assertEquals(new ParameterId("p2"), model.batch.clampedPlans.get(0).sourceParameterId());
        assertEquals(new ParameterId("p1"), model.batch.clampedPlans.get(0).targetParameterId());
        assertEquals(List.of(owner), model.batch.clampedPlans.get(0).targets());
    }

    @Test
    void failedRowsPermanentlyLogTransferContextAndThrowable() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.NORMAL, false));
        model.batch.failingSources.add(new ParameterId("p1"));
        final RecordingLogger logger = new RecordingLogger();
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = new ParameterBatchTransferService(logger)
                .apply(
                        model,
                        owner,
                        List.of(new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p2"), true)));

        assertEquals(0, outcome.applied());
        assertEquals(1, outcome.failed());
        assertEquals("PBT_APPLY_FAILED from=p1 to=p2 family=KEYFORM_GRID inverted=true", logger.errorMessage);
        assertTrue(logger.errorThrowable instanceof IllegalStateException);
    }

    @Test
    void selfInvertedRowsApplyAlongsideTransfersAndUnchangedRows() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.BLEND_SHAPE, false));
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p4", "Four", ParameterType.NORMAL, false));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model,
                owner,
                List.of(
                        new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p1"), true),
                        new BatchTransferRow(bound("p2", "Two", "M"), new ParameterId("p2"), true),
                        BatchTransferRow.keep(bound("p3", "Three", "")),
                        new BatchTransferRow(bound("p4", "Four", ""), new ParameterId("p5"), false)));

        // The last transfer fails because p5 no longer exists; both inversions still succeed.
        assertEquals(2, outcome.applied());
        assertEquals(1, outcome.failed());
        assertEquals(
                List.of(new ParameterBindingTransferPlan(
                        new ParameterId("p1"), new ParameterId("p1"), List.of(owner), true)),
                model.batch.clampedPlans);
        assertEquals(
                List.of(new ParameterBindingTransferPlan(
                        new ParameterId("p2"), new ParameterId("p2"), List.of(owner), true)),
                model.batch.morphPlans);
    }

    @Test
    void failedSelfInversionDoesNotPreventLaterTransfers() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false));
        model.batch.failingSources.add(new ParameterId("p1"));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model,
                owner,
                List.of(
                        new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p1"), true),
                        new BatchTransferRow(bound("p2", "Two", ""), new ParameterId("p3"), false)));

        assertEquals(1, outcome.applied());
        assertEquals(1, outcome.failed());
        assertEquals(new ParameterId("p2"), model.batch.clampedPlans.get(0).sourceParameterId());
    }

    @Test
    void duplicateDestinationIncludingSelfInversionFailsBeforeAnyEdit() {
        final FakeModel model = new FakeModel();
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model,
                owner,
                List.of(
                        new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p1"), true),
                        new BatchTransferRow(bound("p2", "Two", ""), new ParameterId("p1"), false)));

        assertEquals(0, outcome.applied());
        assertEquals(2, outcome.failed());
        assertTrue(model.batch.clampedPlans.isEmpty());
        assertTrue(model.batch.morphPlans.isEmpty());
    }

    @Test
    void applyAllSkippedRowsYieldsNoChanges() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome =
                service.apply(model, owner, List.of(BatchTransferRow.keep(bound("p1", "One", ""))));

        assertEquals(BatchTransferStatus.NO_CHANGES, outcome.status());
        assertEquals(0, outcome.applied());
        assertEquals(0, outcome.failed());
        assertTrue(model.batch.clampedPlans.isEmpty());
    }

    @Test
    void applyAllSucceedingRowsYieldsApplied() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.NORMAL, false));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model, owner, List.of(new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p2"), false)));

        assertEquals(BatchTransferStatus.APPLIED, outcome.status());
        assertEquals(1, outcome.applied());
        assertEquals(0, outcome.failed());
    }

    @Test
    void sessionForBoundRowsCarryTheBindingFamily() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "Morph One", ParameterType.BLEND_SHAPE, false));
        model.parameters.add(new FakeParameter("p2", "Normal One", ParameterType.NORMAL, false));
        model.drawable.bindings.add(binding(new ParameterId("p1"), true));
        model.drawable.bindings.add(binding(new ParameterId("p2"), false));

        final ParameterBatchTransferService.Session session =
                service.sessionFor(model, ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1")));

        assertEquals(
                List.of(ParameterBindingFamily.BLEND_SHAPE, ParameterBindingFamily.KEYFORM_GRID),
                session.bound().stream().map(BoundParameterSnapshot::family).toList());
        assertEquals(
                ParameterBindingFamily.BLEND_SHAPE,
                session.bound().get(0).binding().family());
        assertTrue(session.bound().get(0).morph());
        assertFalse(session.bound().get(1).morph());
        assertTrue(session.candidates().stream().allMatch(candidate -> candidate.family() == null));
    }

    @Test
    void applyMorphRowDispatchesTheWholeBindingOperation() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.BLEND_SHAPE, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.BLEND_SHAPE, false));
        model.drawable.morphTargets.add(new FakeMorphTarget("p1"));
        model.drawable.morphTargets.add(new FakeMorphTarget("p1"));
        model.drawable.morphTargets.add(new FakeMorphTarget("p1"));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model, owner, List.of(new BatchTransferRow(bound("p1", "One", "M"), new ParameterId("p2"), true)));

        assertEquals(1, outcome.applied());
        assertEquals(0, outcome.failed());
        assertEquals(BatchTransferStatus.APPLIED, outcome.status());
        assertEquals(1, model.batch.morphPlans.size());
        assertEquals(new ParameterId("p1"), model.batch.morphPlans.get(0).sourceParameterId());
        assertEquals(new ParameterId("p2"), model.batch.morphPlans.get(0).targetParameterId());
        assertTrue(model.batch.morphPlans.get(0).invertAfterTransfer());
        assertEquals(List.of(owner), model.batch.morphPlans.get(0).targets());
        assertTrue(model.batch.clampedPlans.isEmpty(), "morph rows must not use keyform transfer");
    }

    @Test
    void duplicateNonNoOpDestinationsFailClosedBeforeAnyTransfer() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model,
                owner,
                List.of(
                        new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p3"), false),
                        new BatchTransferRow(bound("p2", "Two", ""), new ParameterId("p3"), true)));

        assertEquals(0, outcome.applied());
        assertEquals(2, outcome.failed());
        assertEquals(BatchTransferStatus.PARTIAL, outcome.status());
        assertTrue(model.batch.clampedPlans.isEmpty());
        assertTrue(model.batch.morphPlans.isEmpty());
    }

    @Test
    void applyClampsOutOfRangePointsToTheTargetRangeBeforeTransfer() {
        final FakeModel model = new FakeModel();
        final FakeParameter source = new FakeParameter("p1", "One", ParameterType.NORMAL, false, -30f, 30f);
        source.bindings.add(keyformBinding("p1", -30f, 0f, 30f));
        model.parameters.add(source);
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false, -10f, 50f));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model, owner, List.of(new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p3"), false)));

        assertEquals(1, outcome.applied());
        assertEquals(0, outcome.failed());
        assertEquals(1, model.batch.clampedPlans.size());
        assertEquals(new ParameterId("p1"), model.batch.clampedPlans.get(0).sourceParameterId());
        assertEquals(new ParameterId("p3"), model.batch.clampedPlans.get(0).targetParameterId());
    }

    @Test
    void applyKeepsPointsUnchangedWhenTheTargetRangeIsWideEnough() {
        final FakeModel model = new FakeModel();
        final FakeParameter source = new FakeParameter("p1", "One", ParameterType.NORMAL, false, -30f, 30f);
        source.bindings.add(keyformBinding("p1", -30f, 0f, 30f));
        model.parameters.add(source);
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false, -70f, 50f));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model, owner, List.of(new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p3"), false)));

        assertEquals(1, outcome.applied());
        assertEquals(0, outcome.failed());
        assertEquals(1, model.batch.clampedPlans.size());
    }

    @Test
    void applyInvertedRowNegatesPointsBeforeTransfer() {
        final FakeModel model = new FakeModel();
        final FakeParameter source = new FakeParameter("p1", "One", ParameterType.NORMAL, false, -30f, 30f);
        source.bindings.add(keyformBinding("p1", -30f, 0f, 30f));
        model.parameters.add(source);
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false, -70f, 50f));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model, owner, List.of(new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p3"), true)));

        assertEquals(1, outcome.applied());
        assertEquals(0, outcome.failed());
        assertTrue(model.batch.clampedPlans.get(0).invertAfterTransfer());
        assertEquals(new ParameterId("p1"), model.batch.clampedPlans.get(0).sourceParameterId());
        assertEquals(new ParameterId("p3"), model.batch.clampedPlans.get(0).targetParameterId());
    }

    @Test
    void applyInvertedRowNegatesThenClampsOutOfRangePoints() {
        final FakeModel model = new FakeModel();
        final FakeParameter source = new FakeParameter("p1", "One", ParameterType.NORMAL, false, -70f, 70f);
        source.bindings.add(keyformBinding("p1", 50f));
        model.parameters.add(source);
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false, -10f, 50f));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model, owner, List.of(new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p3"), true)));

        assertEquals(1, outcome.applied());
        assertEquals(0, outcome.failed());
        assertTrue(model.batch.clampedPlans.get(0).invertAfterTransfer());
        assertEquals(1, model.batch.clampedPlans.size());
    }

    @Test
    void applyClampsBothSidesToTheTargetBoundaries() {
        final FakeModel model = new FakeModel();
        final FakeParameter source = new FakeParameter("p1", "One", ParameterType.NORMAL, false, -40f, 60f);
        source.bindings.add(keyformBinding("p1", -40f, 0f, 60f));
        model.parameters.add(source);
        model.parameters.add(new FakeParameter("p3", "Three", ParameterType.NORMAL, false, -10f, 50f));
        final ParameterBindingTarget owner = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));

        final BatchTransferOutcome outcome = service.apply(
                model, owner, List.of(new BatchTransferRow(bound("p1", "One", ""), new ParameterId("p3"), false)));

        assertEquals(1, outcome.applied());
        assertEquals(0, outcome.failed());
        assertEquals(1, model.batch.clampedPlans.size());
    }

    @Test
    void similarChangesInfersNameAndIdDiffIncludingDuplicateNames() {
        final ParameterBatchTransferService.Session session = new ParameterBatchTransferService.Session(
                List.of(
                        bound("ParamBustV1", "Chest Physics-V", ""),
                        bound("ParamBustV2", "Chest Physics-V", ""),
                        bound("ParamHairV1", "Hair-V", ""),
                        bound("ParamAngleX", "Angle X", "")),
                List.of(
                        candidate("ParamBustV1", "Chest Physics-V", false, false),
                        candidate("ParamBustV2", "Chest Physics-V", false, false),
                        candidate("ParamBustH1", "Chest Physics-H", false, false),
                        candidate("ParamBustH2", "Chest Physics-H", false, false),
                        candidate("ParamHairV1", "Hair-V", false, false),
                        candidate("ParamHairH1", "Hair-H", false, false),
                        candidate("ParamAngleX", "Angle X", false, false)));

        final List<ParameterBatchTransferService.SimilarChange> suggestions = service.findSimilarChanges(
                session,
                List.of(
                        new ParameterId("ParamBustH1"),
                        new ParameterId("ParamBustV2"),
                        new ParameterId("ParamHairV1"),
                        new ParameterId("ParamAngleX")),
                0);

        assertEquals(1, suggestions.size());
        assertEquals(1, suggestions.get(0).rowIndex());
        assertEquals(new ParameterId("ParamBustH2"), suggestions.get(0).target().parameterId());
    }

    @Test
    void similarChangesRestrictsMatchesToSameSeriesAndMatchingTrailingDigits() {
        final ParameterBatchTransferService.Session session = new ParameterBatchTransferService.Session(
                List.of(
                        bound("ParamBodyAnglePhyX", "身体旋转 物理 X", "M"),
                        bound("ParamBodyAnglePhyX2", "身体旋转 物理 X", "M"),
                        bound("ParamSkirtXPhy4", "裙子物理X", "M"),
                        bound("ParamAngleX", "角度 X", "")),
                List.of(
                        candidate("ParamBodyAnglePhyX", "身体旋转 物理 X", true, false),
                        candidate("ParamBodyAnglePhyX2", "身体旋转 物理 X", true, false),
                        candidate("ParamBodyAnglePhyY", "身体旋转 物理 Y", true, false),
                        candidate("ParamBodyAnglePhyY2", "身体旋转 物理 Y", true, false),
                        candidate("ParamSkirtXPhy4", "裙子物理X", true, false),
                        candidate("ParamSkirtYPhy", "裙子物理Y", true, false),
                        candidate("ParamAngleX", "角度 X", false, false),
                        candidate("ParamAngleY", "角度 Y", false, false)));

        final List<ParameterBatchTransferService.SimilarChange> suggestions = service.findSimilarChanges(
                session,
                List.of(
                        new ParameterId("ParamBodyAnglePhyY"),
                        new ParameterId("ParamBodyAnglePhyX2"),
                        new ParameterId("ParamSkirtXPhy4"),
                        new ParameterId("ParamAngleX")),
                0);

        assertEquals(1, suggestions.size());
        assertEquals(1, suggestions.get(0).rowIndex());
        assertEquals(
                new ParameterId("ParamBodyAnglePhyY2"),
                suggestions.get(0).target().parameterId());
    }

    @Test
    void similarChangesEnforcesTypeIsolationAndSkipsEditedOrSelfRows() {
        final ParameterBatchTransferService.Session session = new ParameterBatchTransferService.Session(
                List.of(bound("ParamL1", "Arm L", ""), bound("MorphL", "Wing L", "M"), bound("ParamL2", "Leg L", "")),
                List.of(
                        candidate("ParamL1", "Arm L", false, false),
                        candidate("ParamR1", "Arm R", false, false),
                        candidate("MorphL", "Wing L", true, false),
                        candidate("MorphRWrongType", "Wing R", false, false),
                        candidate("ParamL2", "Leg L", false, false),
                        candidate("ParamR2", "Leg R", false, false),
                        candidate("ParamManual", "Manual", false, false)));

        final List<ParameterBatchTransferService.SimilarChange> suggestions = service.findSimilarChanges(
                session,
                List.of(new ParameterId("ParamR1"), new ParameterId("MorphL"), new ParameterId("ParamManual")),
                0);

        assertTrue(suggestions.isEmpty());

        final List<ParameterBatchTransferService.SimilarChange> resetToSelf = service.findSimilarChanges(
                session, List.of(new ParameterId("ParamL1"), new ParameterId("MorphL"), new ParameterId("ParamL2")), 0);

        assertTrue(resetToSelf.isEmpty());
    }

    @Test
    void similarChangesDoesNotCrossWireDuplicateNameParametersWithMismatchedIndices() {
        final ParameterBatchTransferService.Session session = new ParameterBatchTransferService.Session(
                List.of(
                        bound("ParamBodyAnglePhyX", "Body Physics X", "M"),
                        bound("ParamBodyAnglePhyX2", "Body Physics X", "M")),
                List.of(
                        candidate("ParamBodyAnglePhyX", "Body Physics X", true, false),
                        candidate("ParamBodyAnglePhyX2", "Body Physics X", true, false),
                        candidate("ParamBodyAnglePhyY", "Body Physics Y", true, false),
                        candidate("ParamBodyAnglePhyY2", "Body Physics Y", true, false)));

        final List<ParameterBatchTransferService.SimilarChange> aligned = service.findSimilarChanges(
                session, List.of(new ParameterId("ParamBodyAnglePhyY"), new ParameterId("ParamBodyAnglePhyX2")), 0);
        assertEquals(1, aligned.size());
        assertEquals(
                new ParameterId("ParamBodyAnglePhyY2"), aligned.get(0).target().parameterId());

        final List<ParameterBatchTransferService.SimilarChange> crossed = service.findSimilarChanges(
                session, List.of(new ParameterId("ParamBodyAnglePhyY2"), new ParameterId("ParamBodyAnglePhyX2")), 0);
        assertTrue(crossed.isEmpty());
    }

    @Test
    void mirrorAndSymmetryMatchingPairsCamelCaseAndCjkHairParametersWithoutFalsePositives() {
        final ParameterBatchTransferService.Session session = new ParameterBatchTransferService.Session(
                List.of(
                        bound("ParamHairRRoot", "R头发 根部", "M"),
                        bound("ParamHairRTip", "R头发 尖尖", "M"),
                        bound("ParamColor", "Color", "M")),
                List.of(
                        candidate("ParamHairRRoot", "R头发 根部", true, false),
                        candidate("ParamHairLRoot", "L头发 根部", true, false),
                        candidate("ParamHairRTip", "R头发 尖尖", true, false),
                        candidate("ParamHairLTip", "L头发 尖尖", true, false),
                        candidate("ParamColor", "Color", true, false),
                        candidate("ParamColol", "Colol", true, false)));

        final List<ParameterBatchTransferService.SimilarChange> mirrors = service.findMirrorChanges(
                session,
                List.of(
                        new ParameterId("ParamHairRRoot"),
                        new ParameterId("ParamHairRTip"),
                        new ParameterId("ParamColor")));
        assertEquals(2, mirrors.size());
        assertEquals(new ParameterId("ParamHairLRoot"), mirrors.get(0).target().parameterId());
        assertEquals(new ParameterId("ParamHairLTip"), mirrors.get(1).target().parameterId());

        final List<ParameterBatchTransferService.SimilarChange> linked = service.findSimilarChanges(
                session,
                List.of(
                        new ParameterId("ParamHairLRoot"),
                        new ParameterId("ParamHairRTip"),
                        new ParameterId("ParamColor")),
                0);
        assertEquals(1, linked.size());
        assertEquals(1, linked.get(0).rowIndex());
        assertEquals(new ParameterId("ParamHairLTip"), linked.get(0).target().parameterId());
    }

    @Test
    void multiOwnerSessionUnionsDistinctDeformerBindingsAndAppliesPerOwner() {
        final FakeModel model = new FakeModel();
        final List<ParameterBindingTarget> owners = new ArrayList<>();
        for (int index = 1; index <= 4; index++) {
            final String leftId = "ParamLeftX" + index;
            final String rightId = "ParamRightX" + index;
            model.parameters.add(new FakeParameter(leftId, "左X" + index, ParameterType.NORMAL, false));
            model.parameters.add(new FakeParameter(rightId, "右X" + index, ParameterType.NORMAL, false));
            final FakeDeformer deformer = new FakeDeformer("hair-deformer-" + index);
            final ParameterBindingTarget owner =
                    ParameterBindingTarget.warpDeformer(new DeformerId("hair-deformer-" + index));
            deformer.bindings.add(new ParameterBinding(
                    owner,
                    new ParameterId(leftId),
                    ParameterBindingFamily.KEYFORM_GRID,
                    List.of(new ParameterBindingPoint(new ParameterBindingPointId("pt-" + index), 0.5f))));
            model.deformers.add(deformer);
            owners.add(owner);
        }

        final ParameterBatchTransferService.Session session = service.sessionFor(model, owners);

        assertEquals(4, session.owners().size());
        assertEquals(
                List.of("ParamLeftX1", "ParamLeftX2", "ParamLeftX3", "ParamLeftX4"),
                session.bound().stream()
                        .map(snapshot -> snapshot.parameterId().value())
                        .toList());

        final List<ParameterBatchTransferService.SimilarChange> suggestions = service.findSimilarChanges(
                session,
                List.of(
                        new ParameterId("ParamRightX1"),
                        new ParameterId("ParamLeftX2"),
                        new ParameterId("ParamLeftX3"),
                        new ParameterId("ParamLeftX4")),
                0);
        assertEquals(3, suggestions.size());
        assertEquals(
                new ParameterId("ParamRightX2"), suggestions.get(0).target().parameterId());
        assertEquals(
                new ParameterId("ParamRightX3"), suggestions.get(1).target().parameterId());
        assertEquals(
                new ParameterId("ParamRightX4"), suggestions.get(2).target().parameterId());

        final List<BatchTransferRow> rows = List.of(
                new BatchTransferRow(session.bound().get(0), new ParameterId("ParamRightX1"), false),
                new BatchTransferRow(session.bound().get(1), new ParameterId("ParamRightX2"), false),
                new BatchTransferRow(session.bound().get(2), new ParameterId("ParamRightX3"), false),
                new BatchTransferRow(session.bound().get(3), new ParameterId("ParamRightX4"), false));
        final BatchTransferOutcome outcome = service.apply(model, session, rows);

        assertEquals(BatchTransferStatus.APPLIED, outcome.status());
        assertEquals(4, outcome.applied());
        assertEquals(0, outcome.failed());
        assertEquals(4, model.batch.clampedPlans.size());
        for (int index = 0; index < 4; index++) {
            final ParameterBindingTransferPlan plan = model.batch.clampedPlans.get(index);
            assertEquals(new ParameterId("ParamLeftX" + (index + 1)), plan.sourceParameterId());
            assertEquals(new ParameterId("ParamRightX" + (index + 1)), plan.targetParameterId());
            assertEquals(List.of(owners.get(index)), plan.targets());
        }
    }

    @Test
    void multiOwnerSessionScopesCollisionsToSharedOwnersAndBatchesSharedBindings() {
        final FakeModel model = new FakeModel();
        model.parameters.add(new FakeParameter("p1", "One", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("p2", "Two", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("shared", "Shared", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("dest", "Dest", ParameterType.NORMAL, false));
        model.parameters.add(new FakeParameter("dest2", "Dest2", ParameterType.NORMAL, false));

        final ParameterBindingTarget owner1 = ParameterBindingTarget.warpDeformer(new DeformerId("warp-1"));
        final ParameterBindingTarget owner2 = ParameterBindingTarget.warpDeformer(new DeformerId("warp-2"));
        final FakeDeformer deformer1 = new FakeDeformer("warp-1");
        deformer1.bindings.add(binding(new ParameterId("p1"), false));
        deformer1.bindings.add(binding(new ParameterId("shared"), false));
        final FakeDeformer deformer2 = new FakeDeformer("warp-2");
        deformer2.bindings.add(binding(new ParameterId("p2"), false));
        deformer2.bindings.add(binding(new ParameterId("shared"), false));
        model.deformers.add(deformer1);
        model.deformers.add(deformer2);

        final ParameterBatchTransferService.Session session = service.sessionFor(model, List.of(owner1, owner2));
        // Rows follow model parameter order (p1, p2, shared), not binding order.
        final BoundParameterSnapshot p1 = session.bound().get(0);
        final BoundParameterSnapshot p2 = session.bound().get(1);
        final BoundParameterSnapshot shared = session.bound().get(2);

        // p1 (owner1) is not blocked by p2 (owner2), but is blocked by shared (owner1 & owner2).
        final List<ParameterId> p1Candidates = service.targetCandidates(session, p1).stream()
                .map(BoundParameterSnapshot::parameterId)
                .toList();
        assertTrue(p1Candidates.contains(new ParameterId("p2")));
        assertFalse(p1Candidates.contains(new ParameterId("shared")));

        // Disjoint owners (p1 on owner1, p2 on owner2) may both transfer into dest; shared transfers across both.
        final BatchTransferOutcome disjointOutcome = service.apply(
                model,
                session,
                List.of(
                        new BatchTransferRow(p1, new ParameterId("dest"), false),
                        new BatchTransferRow(shared, new ParameterId("dest2"), false),
                        new BatchTransferRow(p2, new ParameterId("dest"), false)));
        assertEquals(BatchTransferStatus.APPLIED, disjointOutcome.status());
        assertEquals(3, disjointOutcome.applied());
        assertEquals(List.of(owner1, owner2), model.batch.clampedPlans.get(1).targets());

        // Overlapping owners (p1 on owner1, shared on owner1 & owner2) colliding on dest fail closed.
        model.batch.clampedPlans.clear();
        final BatchTransferOutcome collisionOutcome = service.apply(
                model,
                session,
                List.of(
                        new BatchTransferRow(p1, new ParameterId("dest"), false),
                        new BatchTransferRow(shared, new ParameterId("dest"), false)));
        assertEquals(0, collisionOutcome.applied());
        assertEquals(2, collisionOutcome.failed());
        assertTrue(model.batch.clampedPlans.isEmpty());

        // Scoping the session to owner2 narrows bound rows and applies scoped transfers only to owner2.
        final ParameterBatchTransferService.Session owner2Session = session.forOwner(owner2);
        assertEquals(List.of(owner2), owner2Session.owners());
        assertEquals(
                List.of("p2", "shared"),
                owner2Session.bound().stream()
                        .map(snapshot -> snapshot.parameterId().value())
                        .toList());
        final BatchTransferOutcome scopedOutcome = service.apply(
                model,
                owner2Session,
                List.of(new BatchTransferRow(owner2Session.bound().get(0), new ParameterId("dest"), false)));
        assertEquals(BatchTransferStatus.APPLIED, scopedOutcome.status());
        assertEquals(1, model.batch.clampedPlans.size());
        assertEquals(List.of(owner2), model.batch.clampedPlans.get(0).targets());
    }

    private static final class FakeModel extends dev.turboism.test.fake.FakeModel {
        final FakeDrawable drawable = new FakeDrawable("mesh-1");
        final FakeBatch batch = new FakeBatch();
        private final List<ParameterGroup> groups;

        FakeModel() {
            this(List.of());
        }

        FakeModel(final List<ParameterGroup> groups) {
            this.groups = List.copyOf(groups);
            drawables.add(drawable);
            withParameterBindingBatch(batch);
        }

        @Override
        public ParameterGroups parameterGroups() {
            if (groups.isEmpty()) {
                return super.parameterGroups();
            }
            return new ParameterGroups() {
                @Override
                public List<ParameterGroup> all() {
                    return groups;
                }

                @Override
                public ParameterGroup root() {
                    return groups.get(0);
                }

                @Override
                public ParameterGroup find(final ParameterGroupId id) {
                    return groups.stream()
                            .filter(group -> group.id().equals(id))
                            .findFirst()
                            .orElseThrow(NoSuchElementException::new);
                }
            };
        }
    }

    private static final class FakeParameterGroup implements ParameterGroup {
        private final ParameterGroupId id;
        private final Optional<ParameterGroupId> parentId;
        private final List<ParameterGroupChild> children;

        FakeParameterGroup(
                final String id, final Optional<ParameterGroupId> parentId, final List<ParameterGroupChild> children) {
            this.id = new ParameterGroupId(id);
            this.parentId = parentId;
            this.children = List.copyOf(children);
        }

        @Override
        public ParameterGroupId id() {
            return id;
        }

        @Override
        public Optional<String> name() {
            return Optional.of(id.value());
        }

        @Override
        public Optional<ParameterGroupId> parentId() {
            return parentId;
        }

        @Override
        public List<ParameterGroupId> childGroupIds() {
            return children.stream()
                    .filter(child -> child.kind() == ParameterGroupChild.Kind.GROUP)
                    .map(child -> new ParameterGroupId(child.id()))
                    .toList();
        }

        @Override
        public List<ParameterId> parameterIds() {
            return children.stream()
                    .filter(child -> child.kind() == ParameterGroupChild.Kind.PARAMETER)
                    .map(child -> new ParameterId(child.id()))
                    .toList();
        }

        @Override
        public List<ParameterGroupChild> orderedChildren() {
            return children;
        }
    }

    private static final class FakeMorphTarget implements MorphTarget {
        final List<ParameterId> setParameterCalls = new ArrayList<>();
        final List<ParameterId> setParameterAndKeyValueCalls = new ArrayList<>();
        final List<Float> setParameterAndKeyValueValues = new ArrayList<>();
        private ParameterId id;
        private float keyValue = 0.5f;

        FakeMorphTarget(final String id) {
            this.id = new ParameterId(id);
        }

        @Override
        public ParameterId parameterId() {
            return id;
        }

        @Override
        public float keyValue() {
            return keyValue;
        }

        @Override
        public void setParameter(final ParameterId id) {
            setParameterCalls.add(id);
            this.id = id;
        }

        @Override
        public void setParameterAndKeyValue(final ParameterId id, final float value) {
            setParameterAndKeyValueCalls.add(id);
            setParameterAndKeyValueValues.add(value);
            this.id = id;
            this.keyValue = value;
        }
    }

    private static final class FakeDeformer implements Deformer {
        final List<ParameterBinding> bindings = new ArrayList<>();
        private final DeformerId id;

        FakeDeformer(final String id) {
            this.id = new DeformerId(id);
        }

        @Override
        public DeformerId id() {
            return id;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            return bindings;
        }
    }

    private static final class RecordingLogger implements PluginLogger {
        String errorMessage;
        Throwable errorThrowable;

        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {}

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable throwable) {
            errorMessage = message;
            errorThrowable = throwable;
        }
    }

    private static final class FakeBatch implements ParameterBindingBatchOperations {
        final List<ParameterBindingTransferPlan> clampedPlans = new ArrayList<>();
        final List<ParameterBindingTransferPlan> morphPlans = new ArrayList<>();
        final Set<ParameterId> failingSources = new java.util.HashSet<>();

        @Override
        public void invert(final List<ParameterBindingTarget> targets) {}

        @Override
        public void transfer(final ParameterBindingTransferPlan plan) {
            throw new AssertionError("ordinary transfer must not be used");
        }

        @Override
        public void transferClamped(final ParameterBindingTransferPlan plan) {
            record(plan);
        }

        @Override
        public void transferMorphClamped(final ParameterBindingTransferPlan plan) {
            if (failingSources.contains(plan.sourceParameterId())) {
                throw new IllegalStateException("transfer failed for " + plan.sourceParameterId());
            }
            morphPlans.add(plan);
        }

        private void record(final ParameterBindingTransferPlan plan) {
            if (failingSources.contains(plan.sourceParameterId())) {
                throw new IllegalStateException("transfer failed for " + plan.sourceParameterId());
            }
            clampedPlans.add(plan);
        }
    }
}
