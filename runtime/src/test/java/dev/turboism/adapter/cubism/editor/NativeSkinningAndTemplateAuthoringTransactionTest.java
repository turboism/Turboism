package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.deformer.NativeSkinningBridge;
import dev.turboism.adapter.cubism.editor.deformer.NonInteractiveSkinningCore;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateResolver;
import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * End-to-end authoring transaction tests for {@link NativeSkinningBridge} and
 * {@link NativeModelTemplateBridge}: standalone commit, ambient shared GroupUndo with sibling
 * writes, coalesced UI refreshes, atomic rollback on downstream or postcondition failure,
 * kill-switch enforcement, and fail-closed native option mapping.
 */
class NativeSkinningAndTemplateAuthoringTransactionTest {

    private static final Set<EditorRefreshRequirement> EXPECTED_SKINNING_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    private static final Set<EditorRefreshRequirement> EXPECTED_TEMPLATE_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_SETUP_AND_VERIFY,
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.PARAMETER_PALETTE,
            EditorRefreshRequirement.INSPECTOR,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    @Test
    void skinningBridgeStandaloneApplyCommitsUndoVerifiesReadbackPropagatesOptionsAndRefreshes() {
        final TransactionHarness harness = new TransactionHarness();
        final SyntheticSkinningHost.State state = new SyntheticSkinningHost.State();
        final ClassLoader loader = SyntheticSkinningHost.buildLoader(state);
        harness.host.editFactory = () -> SyntheticSkinningHost.newGroupUndo(loader);
        final NativeSkinningBridge bridge = new NativeSkinningBridge(loader, harness.writer, harness.coordinator);

        final List<String> created = EditorHostThread.dispatch(
                "skinning standalone",
                () -> bridge.apply(new SkinningService.ApplyRequest(
                        "ArtMesh1",
                        List.of("RotRoot", "RotTip"),
                        new SkinningService.SkinningOptions(SkinningService.WeightAlgorithm.DISTANCE, 2.25f))));

        assertEquals(List.of("Glue_1"), created);
        assertEquals("DISTANCE", state.lastAlgorithmName, "native options must receive DISTANCE algorithm");
        assertEquals(2.25f, state.lastPower, "native options must receive power 2.25");
        assertEquals(1, harness.host.beginCount, "standalone apply must begin one native edit");
        assertEquals(1, harness.host.commitCount, "standalone apply must commit one native edit");
        assertEquals(0, harness.host.abortCount);
        assertEquals(0, harness.host.undoGroupCount);
        assertEquals(EXPECTED_SKINNING_REFRESH, harness.host.lastRefresh);
    }

    @Test
    void skinningBridgeMultiApplyCommitsSingleUndoReturnsPerMeshGluesAndRollsBackAtomically() {
        final TransactionHarness harness = new TransactionHarness();
        final SyntheticSkinningHost.State state = new SyntheticSkinningHost.State();
        state.includeSecondMesh = true;
        state.includeLockedMesh = true;
        final ClassLoader loader = SyntheticSkinningHost.buildLoader(state);
        harness.host.editFactory = () -> SyntheticSkinningHost.newGroupUndo(loader);
        final NativeSkinningBridge bridge = new NativeSkinningBridge(loader, harness.writer, harness.coordinator);

        // Pre-flight rejects locked mesh without starting any edit.
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorHostThread.dispatch(
                        "multi locked",
                        () -> bridge.applyMulti(new SkinningService.MultiApplyRequest(
                                List.of("ArtMesh1", "ArtMeshLocked"), List.of("RotRoot", "RotTip")))));
        assertEquals(0, harness.host.beginCount, "pre-flight rejection must not open an Undo group");

        // Standalone multi-ArtMesh apply commits in one Undo group with per-mesh glue tracking.
        final SkinningService.MultiApplyResult result = EditorHostThread.dispatch(
                "multi standalone",
                () -> bridge.applyMulti(new SkinningService.MultiApplyRequest(
                        List.of("ArtMesh1", "ArtMesh2"),
                        List.of("RotRoot", "RotTip"),
                        new SkinningService.SkinningOptions(SkinningService.WeightAlgorithm.DISTANCE, 2.0f))));

        assertEquals(List.of("Glue_1", "Glue_2"), result.allCreatedGlueIds());
        assertEquals(List.of("Glue_1"), result.createdGlueIdsByArtMesh().get("ArtMesh1"));
        assertEquals(List.of("Glue_2"), result.createdGlueIdsByArtMesh().get("ArtMesh2"));
        assertEquals("DISTANCE", state.lastAlgorithmName);
        assertEquals(2.0f, state.lastPower);
        assertEquals(1, harness.host.beginCount, "multi apply must open exactly one Undo group");
        assertEquals(1, harness.host.commitCount, "multi apply must commit exactly one Undo group");
        assertEquals(EXPECTED_SKINNING_REFRESH, harness.host.lastRefresh);

        // Ambient rollback removes all created glues atomically.
        harness.host.onUndoGroup = () -> state.glues.removeAll(List.of("Glue_3", "Glue_4"));
        final var rollback = EditorHostThread.dispatch(
                "multi ambient rollback",
                () -> harness.coordinator.execute(
                        harness.currentBinding(), AuthoringTransactionOptions.of("Ambient Multi"), () -> {
                            final var inner = bridge.applyMulti(new SkinningService.MultiApplyRequest(
                                    List.of("ArtMesh1", "ArtMesh2"), List.of("RotRoot", "RotTip")));
                            assertEquals(List.of("Glue_3", "Glue_4"), inner.allCreatedGlueIds());
                            throw new IllegalStateException("downstream failure");
                        }));
        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, rollback.outcome());
        assertFalse(state.glues.contains("Glue_3"));
        assertFalse(state.glues.contains("Glue_4"));
        assertEquals(1, harness.host.undoGroupCount);
        assertEquals(1, harness.host.abortCount);
    }

    @Test
    void skinningBridgeDeformPathSkinningCreatesChainCurveExtensionGluesAndRollsBackAtomically() {
        final TransactionHarness harness = new TransactionHarness();
        final SyntheticSkinningHost.State state = new SyntheticSkinningHost.State();
        state.includeSecondMesh = true;
        state.includeDeformPath = true;
        final ClassLoader loader = SyntheticSkinningHost.buildLoader(state);
        harness.host.editFactory = () -> SyntheticSkinningHost.newGroupUndo(loader);
        final NativeSkinningBridge bridge = new NativeSkinningBridge(loader, harness.writer, harness.coordinator);

        // Pre-flight rejects unknown curveId before opening any Undo group.
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorHostThread.dispatch(
                        "deform path missing curve",
                        () -> bridge.applyFromDeformPath(new SkinningService.DeformPathSkinningRequest(
                                "ArtMesh1",
                                Optional.of("MissingCurve"),
                                Optional.empty(),
                                List.of(),
                                SkinningService.SkinningOptions.defaults()))));
        assertEquals(0, harness.host.beginCount, "invalid curveId must fail pre-flight without Undo");

        // Standalone Deform Path Skinning creates rotation chain, curve extension, and glues in one Undo group.
        final SkinningService.DeformPathSkinningResult applied = EditorHostThread.dispatch(
                "deform path standalone",
                () -> bridge.applyFromDeformPath(new SkinningService.DeformPathSkinningRequest(
                        "ArtMesh1",
                        Optional.of("Curve_1"),
                        Optional.of(2),
                        List.of("ArtMesh2"),
                        new SkinningService.SkinningOptions(SkinningService.WeightAlgorithm.SIMPLE_CURVE, 1.5f))));

        assertEquals("ArtMesh1", applied.artMeshId());
        assertEquals(List.of("DeformRot_1", "DeformRot_2"), applied.createdRotationDeformerIds());
        assertEquals(List.of("Glue_1", "Glue_2"), applied.createdGlueIds());
        assertTrue(applied.curveExtension().isPresent(), "curve extension must be projected");
        assertEquals("DeformRot_1", applied.curveExtension().get().rootRotationDeformerId());
        assertEquals(2, applied.curveExtension().get().elements().size());
        assertEquals(
                "DeformRot_1", applied.curveExtension().get().elements().get(0).rotationDeformerId());
        assertEquals(0.0f, applied.curveExtension().get().elements().get(0).tOnCurve(), 0.0001f);
        assertTrue(applied.curveExtension().get().elements().get(0).controlPoint());
        assertEquals(1, harness.host.beginCount);
        assertEquals(1, harness.host.commitCount);
        assertEquals(EXPECTED_SKINNING_REFRESH, harness.host.lastRefresh);

        // inspect() projects the attached CCurveForRotationDeformerExtension.
        final SkinningService.Inspection inspection =
                EditorHostThread.dispatch("inspect curve extensions", bridge::inspect);
        assertTrue(inspection.available());
        assertEquals(1, inspection.rotationCurveExtensions().size());
        assertEquals("DeformRot_1", inspection.rotationCurveExtensions().get(0).rootRotationDeformerId());

        // Ambient rollback restores both created glues and created rotation deformers.
        harness.host.onUndoGroup = () -> {
            state.glues.removeAll(List.of("Glue_3"));
            state.deformers.removeIf(d -> {
                try {
                    final Object idObj = d.getClass().getMethod("getId").invoke(d);
                    final String idStr =
                            (String) idObj.getClass().getMethod("getIdString").invoke(idObj);
                    return idStr.equals("DeformRot_3") || idStr.equals("DeformRot_4");
                } catch (ReflectiveOperationException e) {
                    return false;
                }
            });
        };
        final var rollback = EditorHostThread.dispatch(
                "deform path ambient rollback",
                () -> harness.coordinator.execute(
                        harness.currentBinding(), AuthoringTransactionOptions.of("Ambient Deform Path"), () -> {
                            final var inner = bridge.applyFromDeformPath(new SkinningService.DeformPathSkinningRequest(
                                    "ArtMesh1",
                                    Optional.of("Curve_1"),
                                    Optional.of(2),
                                    List.of(),
                                    SkinningService.SkinningOptions.defaults()));
                            assertEquals(List.of("DeformRot_3", "DeformRot_4"), inner.createdRotationDeformerIds());
                            assertEquals(List.of("Glue_3"), inner.createdGlueIds());
                            throw new IllegalStateException("downstream failure");
                        }));
        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, rollback.outcome());
        assertFalse(state.glues.contains("Glue_3"));
        assertEquals(1, harness.host.undoGroupCount);
        assertEquals(1, harness.host.abortCount);
    }

    @Test
    void skinningBridgeJoinsAmbientTransactionSharesGroupUndoAndRollsBackAtomicallyOnFailure() {
        final TransactionHarness harness = new TransactionHarness();
        final SyntheticSkinningHost.State state = new SyntheticSkinningHost.State();
        harness.host.onUndoGroup = () -> state.glues.remove("Glue_1");
        final ClassLoader loader = SyntheticSkinningHost.buildLoader(state);
        harness.host.editFactory = () -> SyntheticSkinningHost.newGroupUndo(loader);
        final NativeSkinningBridge bridge = new NativeSkinningBridge(loader, harness.writer, harness.coordinator);
        final AtomicBoolean siblingMutated = new AtomicBoolean();
        final AtomicReference<Object> siblingEdit = new AtomicReference<>();

        final var result = EditorHostThread.dispatch(
                "skinning ambient rollback",
                () -> harness.coordinator.execute(
                        harness.currentBinding(), AuthoringTransactionOptions.of("Ambient Skinning"), () -> {
                            final List<String> created = bridge.apply(new SkinningService.ApplyRequest(
                                    "ArtMesh1",
                                    List.of("RotRoot", "RotTip"),
                                    new SkinningService.SkinningOptions(
                                            SkinningService.WeightAlgorithm.SIMPLE_CURVE, 1.5f)));
                            assertEquals(List.of("Glue_1"), created);
                            harness.writer.apply(EditorAuthoringWrite.of("sibling.write", "Sibling Write")
                                    .subject("sibling")
                                    .refusalLabel("Sibling write")
                                    .admit((edit, label) -> siblingEdit.set(edit))
                                    .mutate(() -> siblingMutated.set(true))
                                    .verifyApplied(siblingMutated::get)
                                    .compensate(() -> siblingMutated.set(false))
                                    .restored(() -> !siblingMutated.get())
                                    .refresh(Set.of(EditorRefreshRequirement.CANVAS))
                                    .build());
                            assertEquals(
                                    state.lastGroupUndo,
                                    siblingEdit.get(),
                                    "skinning and sibling write must share one native GroupUndo");
                            assertEquals(
                                    0,
                                    harness.host.refreshCalls,
                                    "UI refresh must be coalesced until ambient root commits");
                            throw new IllegalStateException("downstream callback failure");
                        }));

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(1, harness.host.beginCount, "ambient transaction must open only one native edit");
        assertEquals(0, harness.host.commitCount, "rolled-back ambient transaction must not commit");
        assertEquals(1, harness.host.undoGroupCount, "rollback must replay undoEditGroup");
        assertEquals(1, harness.host.abortCount, "rollback must abort the native edit");
        assertFalse(state.glues.contains("Glue_1"), "skinning Glue must be removed on rollback");
        assertFalse(siblingMutated.get(), "sibling write must be compensated on rollback");
    }

    @Test
    void skinningBridgePostconditionFailureTriggersRollback() {
        final TransactionHarness harness = new TransactionHarness();
        final SyntheticSkinningHost.State state = new SyntheticSkinningHost.State();
        state.createGlueOnApply = false;
        final ClassLoader loader = SyntheticSkinningHost.buildLoader(state);
        harness.host.editFactory = () -> SyntheticSkinningHost.newGroupUndo(loader);
        final NativeSkinningBridge bridge = new NativeSkinningBridge(loader, harness.writer, harness.coordinator);

        assertThrows(
                IllegalStateException.class,
                () -> EditorHostThread.dispatch(
                        "skinning empty postcondition", () -> bridge.apply("ArtMesh1", List.of("RotRoot", "RotTip"))));

        assertEquals(0, harness.host.commitCount, "failed postcondition must not commit");
        assertEquals(1, harness.host.undoGroupCount, "failed postcondition must undo group");
        assertEquals(1, harness.host.abortCount, "failed postcondition must abort edit");
    }

    @Test
    void skinningBridgeRespectsAmbientEnvelopeKillSwitch() {
        final TransactionHarness harness = new TransactionHarness();
        final SyntheticSkinningHost.State state = new SyntheticSkinningHost.State();
        final ClassLoader loader = SyntheticSkinningHost.buildLoader(state);
        harness.host.editFactory = () -> SyntheticSkinningHost.newGroupUndo(loader);
        final NativeSkinningBridge bridge = new NativeSkinningBridge(loader, harness.writer, harness.coordinator);

        final String previous = System.getProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
        System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, "false");
        try {
            final var result = EditorHostThread.dispatch(
                    "skinning kill switch",
                    () -> harness.coordinator.execute(
                            harness.currentBinding(), AuthoringTransactionOptions.of("Kill switch"), () -> {
                                assertThrows(
                                        EditorAmbientTransactionRejection.class,
                                        () -> bridge.apply("ArtMesh1", List.of("RotRoot", "RotTip")));
                                return null;
                            }));
            assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
            assertTrue(state.glues.isEmpty(), "rejected skinning must not mutate model");
        } finally {
            restoreKillSwitch(previous);
        }
    }

    @Test
    void templateApplyWriteJoinsAmbientTransactionCoalescesRefreshAndRollsBackAtomically() {
        final TransactionHarness harness = new TransactionHarness();
        final AtomicInteger deformerCount = new AtomicInteger(1);
        final AtomicInteger paramCount = new AtomicInteger(1);
        final AtomicBoolean siblingMutated = new AtomicBoolean();
        harness.host.onUndoGroup = () -> {
            deformerCount.set(1);
            paramCount.set(1);
        };

        final var commitResult = EditorHostThread.dispatch(
                "template ambient commit",
                () -> harness.coordinator.execute(
                        harness.currentBinding(), AuthoringTransactionOptions.of("Ambient Template Commit"), () -> {
                            harness.writer.apply(
                                    EditorAuthoringWrite.of("cubism.template.apply", "Turboism: Apply Model Template")
                                            .subject("template:local:rig")
                                            .refusalLabel("ModelTemplate.apply")
                                            .admit((edit, label) -> {})
                                            .mutate(() -> {
                                                deformerCount.incrementAndGet();
                                                paramCount.incrementAndGet();
                                            })
                                            .verifyApplied(() -> deformerCount.get() >= 1 && paramCount.get() >= 1)
                                            .restored(() -> deformerCount.get() == 1
                                                    && paramCount.get() == 1
                                                    && harness.coordinator.ambientGroupUndoApplied())
                                            .refresh(EXPECTED_TEMPLATE_REFRESH)
                                            .build());
                            harness.writer.apply(EditorAuthoringWrite.of("sibling.write", "Sibling Write")
                                    .subject("sibling")
                                    .refusalLabel("Sibling write")
                                    .admit((edit, label) -> {})
                                    .mutate(() -> siblingMutated.set(true))
                                    .verifyApplied(siblingMutated::get)
                                    .compensate(() -> siblingMutated.set(false))
                                    .restored(() -> !siblingMutated.get())
                                    .refresh(Set.of(EditorRefreshRequirement.CANVAS))
                                    .build());
                            assertEquals(0, harness.host.refreshCalls, "refresh must wait for commit");
                            return "ok";
                        }));

        assertEquals(AuthoringTransactionOutcome.COMMITTED, commitResult.outcome());
        assertEquals(1, harness.host.beginCount);
        assertEquals(1, harness.host.commitCount);
        assertEquals(1, harness.host.refreshCalls, "refreshes must coalesce into a single pass");
        assertEquals(EXPECTED_TEMPLATE_REFRESH, harness.host.lastRefresh);

        // Now verify atomic rollback on downstream failure.
        deformerCount.set(1);
        paramCount.set(1);
        siblingMutated.set(false);
        final var rollbackResult = EditorHostThread.dispatch(
                "template ambient rollback",
                () -> harness.coordinator.execute(
                        harness.currentBinding(), AuthoringTransactionOptions.of("Ambient Template Rollback"), () -> {
                            harness.writer.apply(
                                    EditorAuthoringWrite.of("cubism.template.apply", "Turboism: Apply Model Template")
                                            .subject("template:local:rig")
                                            .refusalLabel("ModelTemplate.apply")
                                            .admit((edit, label) -> {})
                                            .mutate(() -> {
                                                deformerCount.set(5);
                                                paramCount.set(8);
                                            })
                                            .verifyApplied(() -> deformerCount.get() == 5 && paramCount.get() == 8)
                                            .restored(() -> deformerCount.get() == 1
                                                    && paramCount.get() == 1
                                                    && harness.coordinator.ambientGroupUndoApplied())
                                            .refresh(EXPECTED_TEMPLATE_REFRESH)
                                            .build());
                            throw new IllegalStateException("downstream failure");
                        }));

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, rollbackResult.outcome());
        assertEquals(1, deformerCount.get());
        assertEquals(1, paramCount.get());
        assertEquals(1, harness.host.undoGroupCount);
        assertEquals(1, harness.host.abortCount);
    }

    @Test
    void templateApplyWriteRespectsAmbientEnvelopeKillSwitch() {
        final TransactionHarness harness = new TransactionHarness();
        final String previous = System.getProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
        System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, "false");
        try {
            final var result = EditorHostThread.dispatch(
                    "template kill switch",
                    () -> harness.coordinator.execute(
                            harness.currentBinding(), AuthoringTransactionOptions.of("Template Kill Switch"), () -> {
                                assertThrows(
                                        EditorAmbientTransactionRejection.class,
                                        () -> harness.writer.apply(EditorAuthoringWrite.of(
                                                        "cubism.template.apply", "Turboism: Apply Model Template")
                                                .subject("template:local:rig")
                                                .refusalLabel("ModelTemplate.apply")
                                                .admit((edit, label) -> {})
                                                .mutate(() -> {})
                                                .verifyApplied(() -> true)
                                                .restored(() -> true)
                                                .refresh(EXPECTED_TEMPLATE_REFRESH)
                                                .build()));
                                return null;
                            }));
            assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
        } finally {
            restoreKillSwitch(previous);
        }
    }

    @Test
    void nativeOptionsFailClosedWhenFieldTypesOrMergeSettingSignatureDrift() {
        final ClassLoader badSkinningLoader = buildDriftedSkinningOptionsLoader();
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeSkinningBridge.buildNativeOptions(
                        badSkinningLoader,
                        new SkinningService.SkinningOptions(SkinningService.WeightAlgorithm.DISTANCE, 1.0f)));

        // Synthetic TemplateMergeSetting with an unverified 2-arg constructor must fail closed.
        final var api = new NativeModelTemplateResolver.ResolvedTemplateApi(
                null,
                null,
                null,
                null,
                DriftedIdMergeEnum.class,
                DriftedMergeConfig.class,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeModelTemplateResolver.buildMergeConfig(
                        api,
                        "ADD",
                        new ModelTemplateService.MergeOptions(
                                ModelTemplateService.NameMergeMode.RENAME,
                                null,
                                new ModelTemplateService.LabelColorMergeSetting(
                                        ModelTemplateService.LabelColorMergeMode.USE_ORIGINAL,
                                        new NativeLabelColor.Default()),
                                new ModelTemplateService.LabelColorMergeSetting(
                                        ModelTemplateService.LabelColorMergeMode.USE_ORIGINAL,
                                        new NativeLabelColor.Default()),
                                new ModelTemplateService.LabelColorMergeSetting(
                                        ModelTemplateService.LabelColorMergeMode.USE_ORIGINAL,
                                        new NativeLabelColor.Default()),
                                new ModelTemplateService.LabelColorMergeSetting(
                                        ModelTemplateService.LabelColorMergeMode.USE_ORIGINAL,
                                        new NativeLabelColor.Default()))));
    }

    public enum DriftedIdMergeEnum {
        ADD
    }

    public static final class DriftedMergeConfig {
        public DriftedMergeConfig(final DriftedIdMergeEnum idMerge, final String unexpected) {}
    }

    private static ClassLoader buildDriftedSkinningOptionsLoader() {
        final Map<String, byte[]> classes = new HashMap<>();
        // Enum com/live2d/cubism/doc/model/affecter/glue/a/a$a with SIMPLE_CURVE and DISTANCE
        classes.put(
                "com.live2d.cubism.doc.model.affecter.glue.a.a$a",
                SyntheticSkinningHost.emitEnum(
                        "com/live2d/cubism/doc/model/affecter/glue/a/a$a", "SIMPLE_CURVE", "DISTANCE"));
        // Drifted options class where field `b` is int instead of float
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                "com/live2d/cubism/doc/model/affecter/glue/a/a",
                null,
                "java/lang/Object",
                null);
        cw.visitField(Opcodes.ACC_PUBLIC, "a", "Lcom/live2d/cubism/doc/model/affecter/glue/a/a$a;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "b", "I", null, null).visitEnd();
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        classes.put("com.live2d.cubism.doc.model.affecter.glue.a.a", cw.toByteArray());
        return new ByteMapClassLoader(classes);
    }

    private static void restoreKillSwitch(final String previous) {
        if (previous == null) {
            System.clearProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
        } else {
            System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, previous);
        }
    }

    private static final class TransactionHarness {
        final RecordingHost host = new RecordingHost();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(host);
        final VerifiedMemberResolver resolver = createResolver();
        final CoordinatorAuthoringWriter writer =
                new CoordinatorAuthoringWriter(coordinator, resolver, this::currentBinding);

        EditorAuthoringTransactionCoordinator.Binding currentBinding() {
            return new EditorAuthoringTransactionCoordinator.Binding(
                    "test.plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
        }

        private static VerifiedMemberResolver createResolver() {
            final StaticSelector groupUndo =
                    method("cubism.editor-model.undo.group-undo", Object.class, "toString", "()Ljava/lang/String;");
            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID),
                    List.of(groupUndo),
                    TransactionHarness.class.getClassLoader());
        }
    }

    private static final class RecordingHost implements EditorAuthoringTransactionCoordinator.Host {
        int beginCount;
        int commitCount;
        int abortCount;
        int undoGroupCount;
        int refreshCalls;
        long revision = 1L;
        final List<HistoryEntry> entries = new ArrayList<>();
        Set<EditorRefreshRequirement> lastRefresh = Set.of();
        Runnable onUndoGroup = () -> {};
        java.util.function.Supplier<Object> editFactory = Object::new;

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1L,
                    revision,
                    entries.size(),
                    List.copyOf(entries),
                    !entries.isEmpty(),
                    false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            beginCount++;
            return editFactory.get();
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {
            if (abort) {
                abortCount++;
            } else {
                commitCount++;
                revision++;
                entries.add(new HistoryEntry(entries.size(), "Edit", true));
            }
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {
            undoGroupCount++;
            onUndoGroup.run();
        }

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<EditorRefreshRequirement> requirements) {
            refreshCalls++;
            lastRefresh = EnumSet.copyOf(requirements);
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.of("entry-" + commitCount);
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code;
        }
    }

    /**
     * Minimal in-memory Cubism host classloader that satisfies {@link NativeSkinningBridge} and
     * {@link NonInteractiveSkinningCore} bytecode verification.
     */
    public static final class SyntheticSkinningHost {
        private static final AtomicReference<State> ACTIVE = new AtomicReference<>();

        public static final class State {
            final List<String> glues = new CopyOnWriteArrayList<>();
            final List<Object> deformers = new CopyOnWriteArrayList<>();
            final Map<String, List<Object>> deformerExtensions = new HashMap<>();
            boolean createGlueOnApply = true;
            boolean includeSecondMesh = false;
            boolean includeLockedMesh = false;
            boolean includeDeformPath = false;
            int nextDeformRotIndex = 1;
            String lastAlgorithmName;
            float lastPower;
            Object lastGroupUndo;
            ClassLoader loader;
        }

        public static final class FakeId {
            private final String id;

            public FakeId(final String id) {
                this.id = id;
            }

            public String getIdString() {
                return id;
            }

            public String getUuidString() {
                return id;
            }
        }

        public static final class FakeMeshSource {
            private final FakeId id;
            private final String guid;
            private final boolean locked;
            private final List<Object> extensions;

            public FakeMeshSource() {
                this("ArtMesh1", "guid-mesh-1", false, List.of());
            }

            public FakeMeshSource(
                    final String id, final String guid, final boolean locked, final List<Object> extensions) {
                this.id = new FakeId(id);
                this.guid = guid;
                this.locked = locked;
                this.extensions = extensions;
            }

            public FakeId getId() {
                return id;
            }

            public String getGuid() {
                return guid;
            }

            public boolean isLockedInHierarchy() {
                return locked;
            }

            public List<Object> getExtensions() {
                return extensions;
            }
        }

        public static final class FakeGlue {
            private final FakeId id;

            public FakeGlue(final String id) {
                this.id = new FakeId(id);
            }

            public FakeId getId() {
                return id;
            }
        }

        public static final class FakeSource {
            private final List<Object> meshes;

            public FakeSource(final List<Object> meshes) {
                this.meshes = meshes;
            }

            public List<Object> getAllArtMeshes() {
                return meshes;
            }

            public List<Object> getAllDeformers() {
                return List.copyOf(ACTIVE.get().deformers);
            }

            public List<FakeGlue> getAllGlues() {
                final State state = ACTIVE.get();
                return state.glues.stream().map(FakeGlue::new).toList();
            }
        }

        public static Object currentSource;
        public static Object currentMesh;
        public static Object currentEditMode;

        public static Object getCurrentSource() {
            return currentSource;
        }

        public static Object getCurrentMesh() {
            return currentMesh;
        }

        public static Object getCurrentEditMode() {
            return currentEditMode;
        }

        public static List<Object> getDeformerExtensions(final String deformerId) {
            final State state = ACTIVE.get();
            if (state == null) {
                return List.of();
            }
            return state.deformerExtensions.getOrDefault(deformerId, List.of());
        }

        public static List<Object> recordCreateRotations(final int curveIndex, final Object groupUndo) {
            final State state = ACTIVE.get();
            state.lastGroupUndo = groupUndo;
            try {
                final Class<?> rotClass =
                        state.loader.loadClass("com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource");
                final String id1 = "DeformRot_" + (state.nextDeformRotIndex++);
                final String id2 = "DeformRot_" + (state.nextDeformRotIndex++);
                final Object rot1 =
                        rotClass.getConstructor(String.class, Object.class).newInstance(id1, null);
                final Object rot2 =
                        rotClass.getConstructor(String.class, Object.class).newInstance(id2, rot1);
                final Class<?> elemClass = state.loader.loadClass(
                        "com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.CCurveForRotationDeformerExtension$CurveElement");
                final Object e1 = elemClass
                        .getConstructor(Object.class, float.class, boolean.class)
                        .newInstance("guid-" + id1, 0.0f, true);
                final Object e2 = elemClass
                        .getConstructor(Object.class, float.class, boolean.class)
                        .newInstance("guid-" + id2, 1.0f, true);
                final Class<?> extClass = state.loader.loadClass(
                        "com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.CCurveForRotationDeformerExtension");
                final Object ext = extClass.getConstructor(List.class).newInstance(List.of(e1, e2));
                state.deformerExtensions.put(id1, List.of(ext));
                state.deformers.add(rot1);
                state.deformers.add(rot2);
                return List.of(rot1, rot2);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        }

        public static void recordApply(final Object options, final Object groupUndo) {
            final State state = ACTIVE.get();
            try {
                final var algField = options.getClass().getDeclaredField("a");
                algField.setAccessible(true);
                final var powField = options.getClass().getDeclaredField("b");
                powField.setAccessible(true);
                state.lastAlgorithmName = ((Enum<?>) algField.get(options)).name();
                state.lastPower = powField.getFloat(options);
                state.lastGroupUndo = groupUndo;
                if (state.createGlueOnApply) {
                    state.glues.add("Glue_" + (state.glues.size() + 1));
                }
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        }

        static ClassLoader buildLoader(final State state) {
            ACTIVE.set(state);
            final Map<String, byte[]> classes = new HashMap<>();

            // com.live2d.undo.GroupUndo
            classes.put("com.live2d.undo.GroupUndo", emitSimpleClass("com/live2d/undo/GroupUndo"));

            // com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh
            classes.put("com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh", emitArtMesh());

            // com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource
            classes.put("com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource", emitRotationSource());

            // com.live2d.cubism.doc.model.CModel
            classes.put("com.live2d.cubism.doc.model.CModel", emitModel());

            // com.live2d.cubism.doc.modeling.CModelingEditMode_Main
            classes.put("com.live2d.cubism.doc.modeling.CModelingEditMode_Main", emitEditMode());

            // com.live2d.cubism.CEAppCtrl + Companion + ViewContext
            classes.put("com.live2d.cubism.CEAppCtrl$ViewCtx", emitViewCtx());
            classes.put("com.live2d.cubism.CEAppCtrl$Companion", emitAppCompanion());
            classes.put("com.live2d.cubism.CEAppCtrl", emitAppCtrl());

            // com.live2d.cubism.doc.model.affecter.glue.a.a$a (enum)
            classes.put(
                    "com.live2d.cubism.doc.model.affecter.glue.a.a$a",
                    emitEnum("com/live2d/cubism/doc/model/affecter/glue/a/a$a", "SIMPLE_CURVE", "DISTANCE"));

            // com.live2d.cubism.doc.model.affecter.glue.a.a (options)
            classes.put("com.live2d.cubism.doc.model.affecter.glue.a.a", emitSkinningOptions());

            // com.live2d.cubism.doc.model.affecter.glue.a.b (core)
            classes.put("com.live2d.cubism.doc.model.affecter.glue.a.b", emitSkinningCore());

            // Deform Path Skinning + CCurveForRotationDeformerExtension synthetic classes
            classes.put("com.live2d.cubism.doc.model.extension.controller.CControllerCurve", emitControllerCurve());
            classes.put(
                    "com.live2d.cubism.doc.model.extension.controller.CControllerExtension", emitControllerExtension());
            classes.put("com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.b", emitDeformPathCurveEntry());
            classes.put("com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.c", emitDeformPathCore());
            classes.put(
                    "com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.CCurveForRotationDeformerExtension",
                    emitCurveExtension());
            classes.put(
                    "com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.CCurveForRotationDeformerExtension$CurveElement",
                    emitCurveElement());

            final ClassLoader loader = new ByteMapClassLoader(classes);
            state.loader = loader;
            try {
                final Class<?> rotClass =
                        loader.loadClass("com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource");
                final Object root =
                        rotClass.getConstructor(String.class, Object.class).newInstance("RotRoot", null);
                final Object tip =
                        rotClass.getConstructor(String.class, Object.class).newInstance("RotTip", root);
                state.deformers.add(root);
                state.deformers.add(tip);

                final List<Object> mesh1Extensions = new ArrayList<>();
                if (state.includeDeformPath) {
                    final Class<?> curveClass =
                            loader.loadClass("com.live2d.cubism.doc.model.extension.controller.CControllerCurve");
                    final Object curve = curveClass.getConstructor(String.class).newInstance("Curve_1");
                    final Class<?> extClass =
                            loader.loadClass("com.live2d.cubism.doc.model.extension.controller.CControllerExtension");
                    final Object ctrlExt =
                            extClass.getConstructor(int.class, List.class).newInstance(2, List.of(curve));
                    mesh1Extensions.add(ctrlExt);
                }
                final List<Object> meshes = new ArrayList<>();
                meshes.add(new FakeMeshSource("ArtMesh1", "guid-mesh-1", false, mesh1Extensions));
                if (state.includeSecondMesh) {
                    meshes.add(new FakeMeshSource("ArtMesh2", "guid-mesh-2", false, List.of()));
                }
                if (state.includeLockedMesh) {
                    meshes.add(new FakeMeshSource("ArtMeshLocked", "guid-mesh-locked", true, List.of()));
                }
                currentSource = new FakeSource(meshes);
                currentMesh = loader.loadClass("com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh")
                        .getConstructor()
                        .newInstance();
                currentEditMode = loader.loadClass("com.live2d.cubism.doc.modeling.CModelingEditMode_Main")
                        .getConstructor()
                        .newInstance();
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
            return loader;
        }

        private static byte[] emitSimpleClass(final String internalName) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitArtMesh() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/drawable/artMesh/CArtMesh",
                    null,
                    "java/lang/Object",
                    null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor pts =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getAllPointRefEx", "()Ljava/util/List;", null, null);
            pts.visitCode();
            pts.visitLdcInsn("pt1");
            pts.visitMethodInsn(
                    Opcodes.INVOKESTATIC, "java/util/List", "of", "(Ljava/lang/Object;)Ljava/util/List;", true);
            pts.visitInsn(Opcodes.ARETURN);
            pts.visitMaxs(0, 0);
            pts.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitRotationSource() {
            final String name = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformerSource";
            final String fakeIdInternal =
                    SyntheticSkinningHost.FakeId.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "id", "L" + fakeIdInternal + ";", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "parent", "Ljava/lang/Object;", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;Ljava/lang/Object;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitTypeInsn(Opcodes.NEW, fakeIdInternal);
            init.visitInsn(Opcodes.DUP);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, fakeIdInternal, "<init>", "(Ljava/lang/String;)V", false);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "id", "L" + fakeIdInternal + ";");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "parent", "Ljava/lang/Object;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getId =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getId", "()L" + fakeIdInternal + ";", null, null);
            getId.visitCode();
            getId.visitVarInsn(Opcodes.ALOAD, 0);
            getId.visitFieldInsn(Opcodes.GETFIELD, name, "id", "L" + fakeIdInternal + ";");
            getId.visitInsn(Opcodes.ARETURN);
            getId.visitMaxs(0, 0);
            getId.visitEnd();

            final MethodVisitor getParent =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getTargetDeformerSource", "()Ljava/lang/Object;", null, null);
            getParent.visitCode();
            getParent.visitVarInsn(Opcodes.ALOAD, 0);
            getParent.visitFieldInsn(Opcodes.GETFIELD, name, "parent", "Ljava/lang/Object;");
            getParent.visitInsn(Opcodes.ARETURN);
            getParent.visitMaxs(0, 0);
            getParent.visitEnd();

            final MethodVisitor locked = cw.visitMethod(Opcodes.ACC_PUBLIC, "isLockedInHierarchy", "()Z", null, null);
            locked.visitCode();
            locked.visitInsn(Opcodes.ICONST_0);
            locked.visitInsn(Opcodes.IRETURN);
            locked.visitMaxs(0, 0);
            locked.visitEnd();

            final String hostInternal = SyntheticSkinningHost.class.getName().replace('.', '/');
            final MethodVisitor getGuid =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getGuid", "()Ljava/lang/String;", null, null);
            getGuid.visitCode();
            getGuid.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
            getGuid.visitInsn(Opcodes.DUP);
            getGuid.visitLdcInsn("guid-");
            getGuid.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", false);
            getGuid.visitVarInsn(Opcodes.ALOAD, 0);
            getGuid.visitFieldInsn(Opcodes.GETFIELD, name, "id", "L" + fakeIdInternal + ";");
            getGuid.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, fakeIdInternal, "getIdString", "()Ljava/lang/String;", false);
            getGuid.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/lang/StringBuilder",
                    "append",
                    "(Ljava/lang/String;)Ljava/lang/StringBuilder;",
                    false);
            getGuid.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
            getGuid.visitInsn(Opcodes.ARETURN);
            getGuid.visitMaxs(0, 0);
            getGuid.visitEnd();

            final MethodVisitor getExts =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getExtensions", "()Ljava/util/List;", null, null);
            getExts.visitCode();
            getExts.visitVarInsn(Opcodes.ALOAD, 0);
            getExts.visitFieldInsn(Opcodes.GETFIELD, name, "id", "L" + fakeIdInternal + ";");
            getExts.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, fakeIdInternal, "getIdString", "()Ljava/lang/String;", false);
            getExts.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    hostInternal,
                    "getDeformerExtensions",
                    "(Ljava/lang/String;)Ljava/util/List;",
                    false);
            getExts.visitInsn(Opcodes.ARETURN);
            getExts.visitMaxs(0, 0);
            getExts.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitModel() {
            final String hostInternal = SyntheticSkinningHost.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/CModel",
                    null,
                    "java/lang/Object",
                    null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getSource =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getSource", "()Ljava/lang/Object;", null, null);
            getSource.visitCode();
            getSource.visitMethodInsn(
                    Opcodes.INVOKESTATIC, hostInternal, "getCurrentSource", "()Ljava/lang/Object;", false);
            getSource.visitInsn(Opcodes.ARETURN);
            getSource.visitMaxs(0, 0);
            getSource.visitEnd();

            final MethodVisitor getArtMesh = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getArtMesh", "(Ljava/lang/String;)Ljava/lang/Object;", null, null);
            getArtMesh.visitCode();
            getArtMesh.visitMethodInsn(
                    Opcodes.INVOKESTATIC, hostInternal, "getCurrentMesh", "()Ljava/lang/Object;", false);
            getArtMesh.visitInsn(Opcodes.ARETURN);
            getArtMesh.visitMaxs(0, 0);
            getArtMesh.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitEditMode() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/cubism/doc/modeling/CModelingEditMode_Main",
                    null,
                    "java/lang/Object",
                    null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor isEditing = cw.visitMethod(Opcodes.ACC_PUBLIC, "isEditing", "()Z", null, null);
            isEditing.visitCode();
            isEditing.visitInsn(Opcodes.ICONST_0);
            isEditing.visitInsn(Opcodes.IRETURN);
            isEditing.visitMaxs(0, 0);
            isEditing.visitEnd();

            final MethodVisitor getModel = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getModel", "()Lcom/live2d/cubism/doc/model/CModel;", null, null);
            getModel.visitCode();
            getModel.visitTypeInsn(Opcodes.NEW, "com/live2d/cubism/doc/model/CModel");
            getModel.visitInsn(Opcodes.DUP);
            getModel.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "com/live2d/cubism/doc/model/CModel", "<init>", "()V", false);
            getModel.visitInsn(Opcodes.ARETURN);
            getModel.visitMaxs(0, 0);
            getModel.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitViewCtx() {
            final String hostInternal = SyntheticSkinningHost.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/cubism/CEAppCtrl$ViewCtx",
                    null,
                    "java/lang/Object",
                    null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor mode =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getCurrentEditMode", "()Ljava/lang/Object;", null, null);
            mode.visitCode();
            mode.visitMethodInsn(
                    Opcodes.INVOKESTATIC, hostInternal, "getCurrentEditMode", "()Ljava/lang/Object;", false);
            mode.visitInsn(Opcodes.ARETURN);
            mode.visitMaxs(0, 0);
            mode.visitEnd();

            final MethodVisitor getModel = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getModel", "()Lcom/live2d/cubism/doc/model/CModel;", null, null);
            getModel.visitCode();
            getModel.visitTypeInsn(Opcodes.NEW, "com/live2d/cubism/doc/model/CModel");
            getModel.visitInsn(Opcodes.DUP);
            getModel.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "com/live2d/cubism/doc/model/CModel", "<init>", "()V", false);
            getModel.visitInsn(Opcodes.ARETURN);
            getModel.visitMaxs(0, 0);
            getModel.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitAppCompanion() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/cubism/CEAppCtrl$Companion",
                    null,
                    "java/lang/Object",
                    null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor inst =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "c", "()Lcom/live2d/cubism/CEAppCtrl;", null, null);
            inst.visitCode();
            inst.visitTypeInsn(Opcodes.NEW, "com/live2d/cubism/CEAppCtrl");
            inst.visitInsn(Opcodes.DUP);
            inst.visitMethodInsn(Opcodes.INVOKESPECIAL, "com/live2d/cubism/CEAppCtrl", "<init>", "()V", false);
            inst.visitInsn(Opcodes.ARETURN);
            inst.visitMaxs(0, 0);
            inst.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitAppCtrl() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/CEAppCtrl", null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "Companion",
                            "Lcom/live2d/cubism/CEAppCtrl$Companion;",
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW, "com/live2d/cubism/CEAppCtrl$Companion");
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "com/live2d/cubism/CEAppCtrl$Companion", "<init>", "()V", false);
            clinit.visitFieldInsn(
                    Opcodes.PUTSTATIC,
                    "com/live2d/cubism/CEAppCtrl",
                    "Companion",
                    "Lcom/live2d/cubism/CEAppCtrl$Companion;");
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor view = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getCurrentViewContext", "()Lcom/live2d/cubism/CEAppCtrl$ViewCtx;", null, null);
            view.visitCode();
            view.visitTypeInsn(Opcodes.NEW, "com/live2d/cubism/CEAppCtrl$ViewCtx");
            view.visitInsn(Opcodes.DUP);
            view.visitMethodInsn(Opcodes.INVOKESPECIAL, "com/live2d/cubism/CEAppCtrl$ViewCtx", "<init>", "()V", false);
            view.visitInsn(Opcodes.ARETURN);
            view.visitMaxs(0, 0);
            view.visitEnd();

            final String hostInternal = SyntheticSkinningHost.class.getName().replace('.', '/');
            final MethodVisitor mode =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getCurrentEditMode", "()Ljava/lang/Object;", null, null);
            mode.visitCode();
            mode.visitMethodInsn(
                    Opcodes.INVOKESTATIC, hostInternal, "getCurrentEditMode", "()Ljava/lang/Object;", false);
            mode.visitInsn(Opcodes.ARETURN);
            mode.visitMaxs(0, 0);
            mode.visitEnd();

            final MethodVisitor editLevel = cw.visitMethod(Opcodes.ACC_PUBLIC, "getEditLevel", "()I", null, null);
            editLevel.visitCode();
            editLevel.visitInsn(Opcodes.ICONST_2);
            editLevel.visitInsn(Opcodes.IRETURN);
            editLevel.visitMaxs(0, 0);
            editLevel.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        static byte[] emitEnum(final String internalName, final String... constants) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER | Opcodes.ACC_ENUM,
                    internalName,
                    "Ljava/lang/Enum<L" + internalName + ";>;",
                    "java/lang/Enum",
                    null);
            for (String constant : constants) {
                cw.visitField(
                                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM,
                                constant,
                                "L" + internalName + ";",
                                null,
                                null)
                        .visitEnd();
            }
            cw.visitField(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC,
                            "$VALUES",
                            "[L" + internalName + ";",
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            for (int i = 0; i < constants.length; i++) {
                clinit.visitTypeInsn(Opcodes.NEW, internalName);
                clinit.visitInsn(Opcodes.DUP);
                clinit.visitLdcInsn(constants[i]);
                clinit.visitIntInsn(Opcodes.BIPUSH, i);
                clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, internalName, "<init>", "(Ljava/lang/String;I)V", false);
                clinit.visitFieldInsn(Opcodes.PUTSTATIC, internalName, constants[i], "L" + internalName + ";");
            }
            clinit.visitIntInsn(Opcodes.BIPUSH, constants.length);
            clinit.visitTypeInsn(Opcodes.ANEWARRAY, internalName);
            for (int i = 0; i < constants.length; i++) {
                clinit.visitInsn(Opcodes.DUP);
                clinit.visitIntInsn(Opcodes.BIPUSH, i);
                clinit.visitFieldInsn(Opcodes.GETSTATIC, internalName, constants[i], "L" + internalName + ";");
                clinit.visitInsn(Opcodes.AASTORE);
            }
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, internalName, "$VALUES", "[L" + internalName + ";");
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "(Ljava/lang/String;I)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitVarInsn(Opcodes.ILOAD, 2);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Enum", "<init>", "(Ljava/lang/String;I)V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor values = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "values", "()[L" + internalName + ";", null, null);
            values.visitCode();
            values.visitFieldInsn(Opcodes.GETSTATIC, internalName, "$VALUES", "[L" + internalName + ";");
            values.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, "[L" + internalName + ";", "clone", "()Ljava/lang/Object;", false);
            values.visitTypeInsn(Opcodes.CHECKCAST, "[L" + internalName + ";");
            values.visitInsn(Opcodes.ARETURN);
            values.visitMaxs(0, 0);
            values.visitEnd();

            final MethodVisitor valueOf = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    "valueOf",
                    "(Ljava/lang/String;)L" + internalName + ";",
                    null,
                    null);
            valueOf.visitCode();
            valueOf.visitLdcInsn(org.objectweb.asm.Type.getObjectType(internalName));
            valueOf.visitVarInsn(Opcodes.ALOAD, 0);
            valueOf.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    "java/lang/Enum",
                    "valueOf",
                    "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/Enum;",
                    false);
            valueOf.visitTypeInsn(Opcodes.CHECKCAST, internalName);
            valueOf.visitInsn(Opcodes.ARETURN);
            valueOf.visitMaxs(0, 0);
            valueOf.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        static Object newGroupUndo(final ClassLoader loader) {
            try {
                return loader.loadClass("com.live2d.undo.GroupUndo")
                        .getConstructor()
                        .newInstance();
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        }

        private static byte[] emitSkinningOptions() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    "com/live2d/cubism/doc/model/affecter/glue/a/a",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PUBLIC, "a", "Lcom/live2d/cubism/doc/model/affecter/glue/a/a$a;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "b", "F", null, null).visitEnd();
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitSkinningCore() {
            final String owner = "com/live2d/cubism/doc/model/affecter/glue/a/b";
            final String hostInternal = SyntheticSkinningHost.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, owner, null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "a",
                            "L" + owner + ";",
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW, owner);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, "<init>", "()V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, owner, "a", "L" + owner + ";");
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            // prepare: public List a(CModel, List)
            final MethodVisitor prepare = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    "a",
                    "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)Ljava/util/List;",
                    null,
                    null);
            prepare.visitCode();
            prepare.visitVarInsn(Opcodes.ALOAD, 2);
            prepare.visitInsn(Opcodes.ARETURN);
            prepare.visitMaxs(0, 0);
            prepare.visitEnd();

            // warning method: public void b(CModel, List)
            final MethodVisitor warn = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "b", "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)V", null, null);
            warn.visitCode();
            warn.visitInsn(Opcodes.RETURN);
            warn.visitMaxs(0, 0);
            warn.visitEnd();

            // validate method: public boolean c(CModel, List)
            final MethodVisitor validate = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "c", "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)Z", null, null);
            validate.visitCode();
            validate.visitInsn(Opcodes.ICONST_1);
            validate.visitInsn(Opcodes.IRETURN);
            validate.visitMaxs(0, 0);
            validate.visitEnd();

            // native apply: public void a(CModel, CArtMesh, List, b, GroupUndo)
            final MethodVisitor apply =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "a", NonInteractiveSkinningCore.APPLY_DESCRIPTOR, null, null);
            apply.visitCode();
            apply.visitVarInsn(Opcodes.ALOAD, 0);
            apply.visitVarInsn(Opcodes.ALOAD, 1);
            apply.visitVarInsn(Opcodes.ALOAD, 3);
            apply.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    owner,
                    "b",
                    "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)V",
                    false);
            apply.visitVarInsn(Opcodes.ALOAD, 4);
            apply.visitVarInsn(Opcodes.ALOAD, 5);
            apply.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    hostInternal,
                    "recordApply",
                    "(Ljava/lang/Object;Ljava/lang/Object;)V",
                    false);
            apply.visitInsn(Opcodes.RETURN);
            apply.visitMaxs(0, 0);
            apply.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitControllerCurve() {
            final String name = "com/live2d/cubism/doc/model/extension/controller/CControllerCurve";
            final String fakeIdInternal =
                    SyntheticSkinningHost.FakeId.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "id", "L" + fakeIdInternal + ";", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitTypeInsn(Opcodes.NEW, fakeIdInternal);
            init.visitInsn(Opcodes.DUP);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, fakeIdInternal, "<init>", "(Ljava/lang/String;)V", false);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "id", "L" + fakeIdInternal + ";");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getId =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getCurveGuid", "()L" + fakeIdInternal + ";", null, null);
            getId.visitCode();
            getId.visitVarInsn(Opcodes.ALOAD, 0);
            getId.visitFieldInsn(Opcodes.GETFIELD, name, "id", "L" + fakeIdInternal + ";");
            getId.visitInsn(Opcodes.ARETURN);
            getId.visitMaxs(0, 0);
            getId.visitEnd();

            final MethodVisitor pts =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getCurvePoints", "()Ljava/util/List;", null, null);
            pts.visitCode();
            pts.visitLdcInsn("cp1");
            pts.visitLdcInsn("cp2");
            pts.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    "java/util/List",
                    "of",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;",
                    true);
            pts.visitInsn(Opcodes.ARETURN);
            pts.visitMaxs(0, 0);
            pts.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitControllerExtension() {
            final String name = "com/live2d/cubism/doc/model/extension/controller/CControllerExtension";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "level", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "curves", "Ljava/util/List;", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(ILjava/util/List;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "level", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "curves", "Ljava/util/List;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getLevel = cw.visitMethod(Opcodes.ACC_PUBLIC, "getEditLevel", "()I", null, null);
            getLevel.visitCode();
            getLevel.visitVarInsn(Opcodes.ALOAD, 0);
            getLevel.visitFieldInsn(Opcodes.GETFIELD, name, "level", "I");
            getLevel.visitInsn(Opcodes.IRETURN);
            getLevel.visitMaxs(0, 0);
            getLevel.visitEnd();

            final MethodVisitor getCurves =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getControlCurves", "()Ljava/util/List;", null, null);
            getCurves.visitCode();
            getCurves.visitVarInsn(Opcodes.ALOAD, 0);
            getCurves.visitFieldInsn(Opcodes.GETFIELD, name, "curves", "Ljava/util/List;");
            getCurves.visitInsn(Opcodes.ARETURN);
            getCurves.visitMaxs(0, 0);
            getCurves.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitDeformPathCurveEntry() {
            final String name = "com/live2d/cubism/doc/model/affecter/glue/deformPathSkinning/b";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, name, null, "java/lang/Object", null);
            final MethodVisitor init = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    "<init>",
                    "(Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMesh;Lcom/live2d/cubism/doc/model/extension/controller/CControllerExtension;Lcom/live2d/cubism/doc/model/extension/controller/CControllerCurve;)V",
                    null,
                    null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitDeformPathCore() {
            final String owner = "com/live2d/cubism/doc/model/affecter/glue/deformPathSkinning/c";
            final String hostInternal = SyntheticSkinningHost.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, owner, null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "a",
                            "L" + owner + ";",
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW, owner);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, "<init>", "()V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, owner, "a", "L" + owner + ";");
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor create = cw.visitMethod(
                    Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                    "a",
                    "(Ljava/util/List;ILcom/live2d/cubism/doc/model/CModel;Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMesh;Lcom/live2d/undo/GroupUndo;)Ljava/util/List;",
                    null,
                    null);
            create.visitCode();
            create.visitVarInsn(Opcodes.ILOAD, 2);
            create.visitVarInsn(Opcodes.ALOAD, 5);
            create.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    hostInternal,
                    "recordCreateRotations",
                    "(ILjava/lang/Object;)Ljava/util/List;",
                    false);
            create.visitInsn(Opcodes.ARETURN);
            create.visitMaxs(0, 0);
            create.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitCurveExtension() {
            final String name =
                    "com/live2d/cubism/doc/model/affecter/glue/deformPathSkinning/CCurveForRotationDeformerExtension";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "elements", "Ljava/util/List;", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/List;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "elements", "Ljava/util/List;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor get =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getCurveElements", "()Ljava/util/List;", null, null);
            get.visitCode();
            get.visitVarInsn(Opcodes.ALOAD, 0);
            get.visitFieldInsn(Opcodes.GETFIELD, name, "elements", "Ljava/util/List;");
            get.visitInsn(Opcodes.ARETURN);
            get.visitMaxs(0, 0);
            get.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitCurveElement() {
            final String name =
                    "com/live2d/cubism/doc/model/affecter/glue/deformPathSkinning/CCurveForRotationDeformerExtension$CurveElement";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, name, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "guid", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "t", "F", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "ctrl", "Z", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/Object;FZ)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "guid", "Ljava/lang/Object;");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "t", "F");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, name, "ctrl", "Z");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor a = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "()Ljava/lang/Object;", null, null);
            a.visitCode();
            a.visitVarInsn(Opcodes.ALOAD, 0);
            a.visitFieldInsn(Opcodes.GETFIELD, name, "guid", "Ljava/lang/Object;");
            a.visitInsn(Opcodes.ARETURN);
            a.visitMaxs(0, 0);
            a.visitEnd();

            final MethodVisitor b = cw.visitMethod(Opcodes.ACC_PUBLIC, "b", "()F", null, null);
            b.visitCode();
            b.visitVarInsn(Opcodes.ALOAD, 0);
            b.visitFieldInsn(Opcodes.GETFIELD, name, "t", "F");
            b.visitInsn(Opcodes.FRETURN);
            b.visitMaxs(0, 0);
            b.visitEnd();

            final MethodVisitor c = cw.visitMethod(Opcodes.ACC_PUBLIC, "c", "()Z", null, null);
            c.visitCode();
            c.visitVarInsn(Opcodes.ALOAD, 0);
            c.visitFieldInsn(Opcodes.GETFIELD, name, "ctrl", "Z");
            c.visitInsn(Opcodes.IRETURN);
            c.visitMaxs(0, 0);
            c.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    private static final class ByteMapClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        ByteMapClassLoader(final Map<String, byte[]> classes) {
            super(NativeSkinningAndTemplateAuthoringTransactionTest.class.getClassLoader());
            this.classes = classes;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null && classes.containsKey(name)) {
                    loaded = findClass(name);
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
                return super.loadClass(name, resolve);
            }
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = classes.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }

        @Override
        public InputStream getResourceAsStream(final String name) {
            if (name != null && name.endsWith(".class")) {
                final String binary = name.substring(0, name.length() - 6).replace('/', '.');
                final byte[] bytes = classes.get(binary);
                if (bytes != null) {
                    return new ByteArrayInputStream(bytes);
                }
            }
            return super.getResourceAsStream(name);
        }
    }
}
