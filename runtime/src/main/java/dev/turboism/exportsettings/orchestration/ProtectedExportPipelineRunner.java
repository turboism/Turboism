package dev.turboism.exportsettings.orchestration;

import static dev.turboism.exportsettings.orchestration.ProtectedExportFailureKeys.*;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.watermark.HardeningParameterExpectation;
import dev.turboism.exportsettings.watermark.ProtectedExportHardener;
import dev.turboism.exportsettings.watermark.ProtectedExportHardeningPolicy;
import dev.turboism.exportsettings.watermark.ProtectedExportTextureEncoder;
import dev.turboism.exportsettings.watermark.ProtectedExportTexturePage;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermarkTemplate;
import dev.turboism.sdk.cubism.export.ProtectedExportPlan;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Package-private stage execution pipeline for {@link ProtectedExportOrchestrator}.
 *
 * <p>Executes preflight, copy binding, behavior capture, flattening, obfuscation, inner export,
 * post-export hardening, Core staging validation, original session restoration, and atomic
 * publication, guaranteeing fail-closed teardown on every exit path.</p>
 */
final class ProtectedExportPipelineRunner {

    private final ProtectedExportHostPort host;
    private final ProtectedExportStaging staging;
    private final ProtectedExportModelCensus modelCensus;
    private final ProtectedExportSessionGuards guards;
    private final ProtectedExportBehaviorCoordinator<
                    ProtectedExportStaging.BehaviorSnapshot, HardeningParameterExpectation>
            behaviorCoordinator;
    private final ProtectedExportRestoreCoordinator restoreCoordinator;
    private final ProtectedExportPreflightCoordinator<
                    ProtectedExportModelCensus.ModelCensus,
                    ProtectedExportTexturePage,
                    ProtectedExportStaging.HardeningValidation,
                    ProtectedExportStaging.BehaviorSnapshot,
                    HardeningParameterExpectation,
                    ProtectedExportStaging.PhysicsSettingExpectation>
            preflightCoordinator;
    private final ProtectedExportFlattenObfuscateCoordinator flattenObfuscateCoordinator;
    private final ProtectedExportDriverCoordinator<ProtectedExportTexturePage> driverCoordinator;
    private final ProtectedExportOrchestrator.WatermarkLedgerSink watermarkLedgerSink;
    private final AtomicReference<
                    ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>>
            armed;
    private final BooleanSupplier retainLastCapturedBehavior;
    private final Consumer<ProtectedExportStaging.BehaviorSnapshot> lastCapturedBehaviorSink;

    ProtectedExportPipelineRunner(
            final ProtectedExportHostPort host,
            final ProtectedExportStaging staging,
            final ProtectedExportModelCensus modelCensus,
            final ProtectedExportSessionGuards guards,
            final ProtectedExportBehaviorCoordinator<
                            ProtectedExportStaging.BehaviorSnapshot, HardeningParameterExpectation>
                    behaviorCoordinator,
            final ProtectedExportRestoreCoordinator restoreCoordinator,
            final ProtectedExportPreflightCoordinator<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>
                    preflightCoordinator,
            final ProtectedExportFlattenObfuscateCoordinator flattenObfuscateCoordinator,
            final ProtectedExportDriverCoordinator<ProtectedExportTexturePage> driverCoordinator,
            final ProtectedExportOrchestrator.WatermarkLedgerSink watermarkLedgerSink,
            final AtomicReference<
                            ProtectedExportSession<
                                    ProtectedExportModelCensus.ModelCensus,
                                    ProtectedExportTexturePage,
                                    ProtectedExportStaging.HardeningValidation,
                                    ProtectedExportStaging.BehaviorSnapshot,
                                    HardeningParameterExpectation,
                                    ProtectedExportStaging.PhysicsSettingExpectation>>
                    armed,
            final BooleanSupplier retainLastCapturedBehavior,
            final Consumer<ProtectedExportStaging.BehaviorSnapshot> lastCapturedBehaviorSink) {
        this.host = host;
        this.staging = staging;
        this.modelCensus = modelCensus;
        this.guards = guards;
        this.behaviorCoordinator = behaviorCoordinator;
        this.restoreCoordinator = restoreCoordinator;
        this.preflightCoordinator = preflightCoordinator;
        this.flattenObfuscateCoordinator = flattenObfuscateCoordinator;
        this.driverCoordinator = driverCoordinator;
        this.watermarkLedgerSink = watermarkLedgerSink;
        this.armed = armed;
        this.retainLastCapturedBehavior = retainLastCapturedBehavior;
        this.lastCapturedBehaviorSink = lastCapturedBehaviorSink;
    }

    void run(
            final ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>
                    session) {
        try {
            preflight(session);
            driverCoordinator.promptWatermarkIfEnabled(session);
            bindCopy(session);
            captureOriginalBehavior(session);
            flatten(session);
            obfuscate(session);
            captureBehavior(session);
            compareBehavior(session);
            driverCoordinator.driveExport(session);
            driverCoordinator.awaitCompletion(session);
            hardenStagedArtifacts(session);
            validate(session);
            restore(session);
            publish(session);
            session.report(OrchestrationPhase.PUBLISHED, true, null);
        } catch (OrchestrationRejection rejection) {
            session.fail(rejection.failureKey(), rejection.detail());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            session.fail(
                    "protected-export.internal-failure", session.phase + " " + SourceFileMetadata.describe(failure));
        } finally {
            // Every terminal path — published, failed, cancelled — runs the same
            // teardown: put the original document back, verify its invariants,
            // retire the copy and task-owned files, and record what happened.
            // Teardown itself is guarded: a session must always deliver a report.
            try {
                session.cleanupErrors = restoreCoordinator.restoreSession(session);
            } catch (Throwable teardown) {
                FatalErrors.rethrowIfFatal(teardown);
                session.cleanupErrors = List.of("teardown-threw: " + SourceFileMetadata.describe(teardown));
                if (session.pendingReport == null) {
                    session.report(
                            OrchestrationPhase.FAILED,
                            false,
                            "protected-export.internal-failure",
                            SourceFileMetadata.describe(teardown));
                }
            }
            armed.compareAndSet(session, null);
            session.deliverReport();
        }
    }

    // ------------------------------------------------------------------
    // Phases — every host access marshals to the EDT through edt.call
    // ------------------------------------------------------------------

    private void preflight(
            final ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>
                    session)
            throws Exception {
        preflightCoordinator.preflight(session);
    }

    private void bindCopy(
            final ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>
                    session)
            throws Exception {
        preflightCoordinator.bindCopy(session);
    }

    private static ProtectedExportPlan requirePlan(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        return ProtectedExportPreflightCoordinator.requirePlan(session);
    }

    private void flatten(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) throws Exception {
        flattenObfuscateCoordinator.flatten(session);
    }

    /**
     * Rewrites every ArtMesh name and drawable ID on the disposable copy to the
     * deterministic GUID-derived token — never on the authoring document. Delegates
     * chunked ArtMesh and settings rewrites to {@link ProtectedExportFlattenObfuscateCoordinator},
     * then runs the post-pass census requiring every ArtMesh and setting to carry
     * exactly its planned identity.
     */
    private void obfuscate(
            final ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>
                    session)
            throws Exception {
        final ProtectedExportPlan plan = requirePlan(session);
        flattenObfuscateCoordinator.applyIdentityRewrites(session, plan);
        final boolean consistent = guards.onEdt(() -> {
            guards.requireGeneration(session, session.hostGeneration);
            guards.requireLiveCopy(session, OBFUSCATE_FAILED_KEY);
            final Object liveSource = guards.requireCopyModelSource(session, OBFUSCATE_FAILED_KEY);
            for (Object mesh : host.allArtMeshes(liveSource)) {
                final ProtectedExportPlan.Target target = plan.artMeshTargets().get(host.objectGuid(mesh));
                if (target == null
                        || !target.name().equals(host.objectLocalName(mesh))
                        || !target.idToken().equals(host.drawableIdString(mesh))) {
                    return Boolean.FALSE;
                }
            }
            final ProtectedExportModelCensus.ModelCensus after =
                    modelCensus.censusModel(liveSource, OBFUSCATE_FAILED_KEY);
            modelCensus.verifyPostMutationCensus(session.censusBefore, after, plan, session.flattenedDeformerGuids);
            session.stagedParameters = modelCensus.parameterExpectations(after);
            session.expectedPhysicsSettings = modelCensus.physicsExpectations(after, plan);
            session.expectedPhysicsSet = after.physicsSetSignature();
            return Boolean.TRUE;
        });
        if (!Boolean.TRUE.equals(consistent)) {
            throw new SessionRejection(OBFUSCATE_FAILED_KEY);
        }
        final Set<String> drawableIds = new LinkedHashSet<>();
        plan.artMeshTargets().values().forEach(target -> drawableIds.add(target.idToken()));
        session.expectedDrawableIds = Set.copyOf(drawableIds);
        session.phase = OrchestrationPhase.OBFUSCATED;
    }

    private void captureOriginalBehavior(
            final ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>
                    session)
            throws Exception {
        final Map<String, String> guidKeys = new LinkedHashMap<>();
        for (String guid : session.censusBefore.artMeshes().keySet()) {
            guidKeys.put(guid, guid);
        }
        session.originalBehavior = behaviorCoordinator.captureBehaviorSnapshot(session, guidKeys);
        session.phase = OrchestrationPhase.SOURCE_BEHAVIOR_CAPTURED;
    }

    private void captureBehavior(
            final ProtectedExportSession<
                            ?, ?, ?, ProtectedExportStaging.BehaviorSnapshot, HardeningParameterExpectation, ?>
                    session)
            throws Exception {
        final ProtectedExportPlan plan = session.plan;
        if (plan == null) {
            throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY);
        }
        final Map<String, String> tokenKeys = new LinkedHashMap<>();
        for (Map.Entry<String, ProtectedExportPlan.Target> entry :
                plan.artMeshTargets().entrySet()) {
            tokenKeys.put(entry.getKey(), entry.getValue().idToken());
        }
        session.behavior = behaviorCoordinator.captureBehaviorSnapshot(session, tokenKeys);
        if (retainLastCapturedBehavior.getAsBoolean()) {
            lastCapturedBehaviorSink.accept(session.behavior);
        }
        session.phase = OrchestrationPhase.BEHAVIOR_CAPTURED;
    }

    private void compareBehavior(
            final ProtectedExportSession<
                            ?, ?, ?, ProtectedExportStaging.BehaviorSnapshot, HardeningParameterExpectation, ?>
                    session) {
        behaviorCoordinator.compareBehavior(session, requirePlan(session));
    }

    private void hardenStagedArtifacts(
            final ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>
                    session)
            throws Exception {
        guards.requireSessionAdmittedOnEdt(session, true);
        final List<ProtectedExportTexturePage> preloadedTextures = new ArrayList<>(session.stagedTexturePages);
        session.stagedTexturePages = List.of();
        final ProtectedExportHardeningPolicy hardeningPolicy = (ProtectedExportHardeningPolicy) session.hardeningPolicy;
        if (!hardeningPolicy.requiresPostExportHardening()) {
            if (!preloadedTextures.isEmpty()) {
                try {
                    ProtectedExportTextureEncoder.writeAndReleaseDirtyPages(preloadedTextures);
                } catch (RuntimeException failure) {
                    throw new SessionRejection(EXPORT_FAILED_KEY, SourceFileMetadata.describe(failure));
                }
            }
            return;
        }
        final Path stagedParent =
                session.stagedPick.toPath().toAbsolutePath().normalize().getParent();
        if (stagedParent == null) {
            throw new SessionRejection(HARDEN_FAILED_KEY, "staging-root-missing");
        }
        final String seed =
                (session.modelGuid != null && !session.modelGuid.isBlank()) ? session.modelGuid : session.sourceSha256;
        final String modelName = ProtectedExportWatermarkTemplate.modelStem(session.sourceFile.getName());
        final ProtectedExportHardener.HardenedOutcome outcome;
        try {
            outcome = ProtectedExportHardener.harden(
                    hardeningPolicy,
                    stagedParent,
                    session.stagedPaths,
                    seed,
                    session.expectedDrawableIds,
                    session.stagedParameters,
                    session.expectedPartIds,
                    session.expectedGlueIds,
                    session.allowSurvivingDeformers,
                    session.exportedAt,
                    modelName,
                    preloadedTextures,
                    true,
                    ProtectedExportTextureEncoder.FAST_PNG_WRITER);
        } catch (IOException | RuntimeException failure) {
            throw new SessionRejection(HARDEN_FAILED_KEY, SourceFileMetadata.describe(failure));
        }
        session.stagedPaths = outcome.stagedPaths();
        session.expectedDrawableIds = outcome.expectedDrawableIds();
        session.stagedParameters = outcome.expectedParameters();
        session.expectedPartIds = outcome.expectedPartIds();
        session.expectedGlueIds = outcome.expectedGlueIds();
        session.pendingWatermarkEntry = outcome.watermarkLedgerEntry();
        session.hardeningValidation = ProtectedExportStaging.HardeningValidation.fromOutcome(outcome);
        session.phase = OrchestrationPhase.HARDENED;
    }

    private void validate(
            final ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>
                    session)
            throws Exception {
        guards.requireSessionAdmittedOnEdt(session, true);
        final ProtectedExportStaging.Validation validation;
        try {
            validation = staging.validate(
                    session.stagedPick,
                    session.stagedPaths,
                    session.expectedDrawableIds,
                    session.stagedParameters,
                    session.expectedPartIds,
                    session.expectedGlueIds,
                    session.expectedPhysicsSettings,
                    session.expectedPhysicsSet,
                    session.behavior,
                    session.hardeningValidation);
        } finally {
            // Release the post-mutation behavior snapshot once validation finishes.
            session.behavior = null;
        }
        if (!validation.valid()) {
            throw new SessionRejection(
                    VALIDATION_FAILED_KEY + ":" + validation.failureKey(), validation.failureDetail());
        }
        session.stagedFiles = validation.stagedFiles();
        session.phase = OrchestrationPhase.VALIDATED;
    }

    private void restore(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) throws Exception {
        // Restore the original as the SAME live document and verify every session
        // invariant before any output can be published.
        guards.requireSessionAdmittedOnEdt(session, true);
        restoreCoordinator.restoreOriginalDocument(session, false);
        final boolean intact = guards.onEdt(() -> {
            try {
                return restoreCoordinator.verifyInvariants(session) ? Boolean.TRUE : Boolean.FALSE;
            } catch (IOException failure) {
                return Boolean.FALSE;
            }
        });
        if (!Boolean.TRUE.equals(intact)) {
            throw new SessionRejection(RESTORE_FAILED_KEY);
        }
        restoreCoordinator.closeCopy(session, false);
        session.phase = OrchestrationPhase.RESTORED;
    }

    private void publish(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) throws Exception {
        // The last revocation barrier: the destination is touched only while the
        // session is still armed, admitted and bound to the live original
        // document — re-verified on the EDT immediately beforehand.
        guards.onEdt(() -> {
            guards.requireSessionAdmittedOnEdt(session, false);
            if (host.currentDocument() != session.document) {
                throw new SessionRejection(REVOKED_KEY);
            }
            return null;
        });
        try {
            session.publishedFiles = staging.publish(session.stagedPick, session.stagedFiles, session.realPick);
        } catch (IOException failure) {
            throw new SessionRejection(PUBLISH_FAILED_KEY, SessionRejection.describePublishFailure(failure));
        }
        driverCoordinator.recordWatermarkLedgerSafely(session.pendingWatermarkEntry);
        session.phase = OrchestrationPhase.PUBLISHED;
    }
}
