package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationBridge;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskDeduplicationBridge;
import dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskScissorBridge;
import dev.turboism.adapter.cubism.optimization.composite.CanvasCompositeElisionTarget;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessBridge;
import dev.turboism.adapter.cubism.optimization.extendedinterpolation.ExtendedInterpolationSetupBridge;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTarget;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTransformer;
import dev.turboism.adapter.cubism.optimization.inspector.InspectorPropertyBypassBridge;
import dev.turboism.adapter.cubism.optimization.meshsetup.SkippedFrameMeshSetupElisionTarget;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationBridge;
import dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerBridge;
import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionTransformer;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTarget;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTransformer;
import dev.turboism.bootstrap.installer.VerifiedAnimationAccelerationInstaller;
import dev.turboism.bootstrap.installer.VerifiedAnimationBakingInstaller;
import dev.turboism.bootstrap.installer.VerifiedAsyncReadbackInstaller;
import dev.turboism.bootstrap.installer.VerifiedAtlasInteractiveRenderInstaller;
import dev.turboism.bootstrap.installer.VerifiedCameraMatrixCacheInstaller;
import dev.turboism.bootstrap.installer.VerifiedCanvasCompositeElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedClipMaskDeduplicationInstaller;
import dev.turboism.bootstrap.installer.VerifiedClipMaskPickerInstaller;
import dev.turboism.bootstrap.installer.VerifiedClipMaskProbeInstaller;
import dev.turboism.bootstrap.installer.VerifiedCursorValidationElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedDeferredGlErrorCheckInstaller;
import dev.turboism.bootstrap.installer.VerifiedEditDragResponsivenessInstaller;
import dev.turboism.bootstrap.installer.VerifiedExtendedInterpolationSetupInstaller;
import dev.turboism.bootstrap.installer.VerifiedExtendedInterpolationSiblingInstaller;
import dev.turboism.bootstrap.installer.VerifiedFloatArrayParseCacheInstaller;
import dev.turboism.bootstrap.installer.VerifiedGlGetErrorElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedImageArchiveReuseInstaller;
import dev.turboism.bootstrap.installer.VerifiedIncrementalUpdateInstaller;
import dev.turboism.bootstrap.installer.VerifiedInputPathElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedInspectorPropertyBypassInstaller;
import dev.turboism.bootstrap.installer.VerifiedLineRendererUploadSplitInstaller;
import dev.turboism.bootstrap.installer.VerifiedMatrixScratchInstaller;
import dev.turboism.bootstrap.installer.VerifiedMemoryLeakMitigationInstaller;
import dev.turboism.bootstrap.installer.VerifiedMeshHitTestInstaller;
import dev.turboism.bootstrap.installer.VerifiedModelInstanceCoalesceInstaller;
import dev.turboism.bootstrap.installer.VerifiedModelUpdateSkipInstaller;
import dev.turboism.bootstrap.installer.VerifiedParameterRowRepaintInstaller;
import dev.turboism.bootstrap.installer.VerifiedPhysicsAccelerationInstaller;
import dev.turboism.bootstrap.installer.VerifiedPhysicsViewerInstaller;
import dev.turboism.bootstrap.installer.VerifiedPsdPassThroughBlendInstaller;
import dev.turboism.bootstrap.installer.VerifiedRedundantStateElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedReinitPairElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedRenderPassTraversalInstaller;
import dev.turboism.bootstrap.installer.VerifiedSceneHandlerCacheInstaller;
import dev.turboism.bootstrap.installer.VerifiedSkippedFrameMeshSetupElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedSkippedFrameUploadElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedSortingInfoCacheInstaller;
import dev.turboism.bootstrap.installer.VerifiedTextureUploadPreparationInstaller;
import dev.turboism.bootstrap.installer.VerifiedUniformLocationInstaller;
import dev.turboism.bootstrap.installer.VerifiedWarpDeformEditAccelerationInstaller;
import dev.turboism.bootstrap.installer.VerifiedWarpGridInterpolationInstaller;
import dev.turboism.bootstrap.installer.VerifiedWarpNormalPointElisionInstaller;
import dev.turboism.bootstrap.installer.VerifiedWarpPositionProjectionInstaller;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The declarative hook registry: every install-time hook whose contributor existed only to restate a
 * report label, a persisted preference and an installer is declared here instead of in its own
 * class.
 *
 * <p>Adding a declarative hook means one entry here, one manifest token, and the installer itself.
 * {@code TurboismAgent} and the manifest reader stay unchanged, and the {@link OptimizationCatalog}
 * row that owns the preference keeps the settings page, the diagnostics protocol and the kill switch
 * in one place.</p>
 *
 * <p>An entry derives its protocol id, kill-switch id and default preference gate from that
 * catalogue row, so a manifest token can never drift from the optimization it serves. A row whose
 * installer also publishes a bridge default keeps an explicit gate, because that gate is what arms
 * the bridge before the weave runs. The declaration order below is the manifest order: the agent
 * installs in manifest order, and {@code HookManifestTest} pins the two lists against each other.</p>
 */
final class DeclarativeHooks {

    /**
     * Protocol positions inside a catalogue row that proves one preference through several weaves.
     * The row's declaration order is the contract {@code DeclarativeHook.of} derives from.
     */
    private static final int UPLOAD_ELISION_PROTOCOL = 0;

    private static final int LINE_RENDERER_PROTOCOL = 1;

    private static final int EDIT_DRAG_PROTOCOL = 1;

    private static final int ANIMATION_PROTOCOL = 2;

    private static final int PHYSICS_PROTOCOL = 3;

    private static final int PHYSICS_VIEWER_PROTOCOL = 4;

    /** Why a requested {@code mesaGlThread} without deferred checks can still hurt Mesa-only hosts. */
    static final String MESA_ONLY_RISK =
            "; requested mesaGlThread lacks deferred checks; Mesa-only performance may regress";

    private static final List<DeclarativeHook> ALL = List.of(
            DeclarativeHook.of(OptimizationCatalog.ASYNC_READBACK, (environment, reporter) -> {
                        try {
                            final VerifiedAsyncReadbackInstaller installer =
                                    new VerifiedAsyncReadbackInstaller(InstallContext.of(environment));
                            installer.install();
                            reporter.info("pipelined=ACTIVE oneFrameLatency=true");
                            return Outcome.installed(installer);
                        } catch (Exception | Error failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            if (environment.runtime().isPresent()) {
                                reporter.warn("pipelined=INACTIVE reason=installation-failed");
                            }
                            throw failure;
                        }
                    })
                    .withPreference(NativeOptimizationPolicy::asyncReadbackEnabled)
                    .withPreferenceRefusalDetail(
                            "pipelined=INACTIVE installation=NOT_ADMITTED reason=preference-disabled"),
            DeclarativeHook.verified(OptimizationCatalog.IMAGE_ARCHIVE_REUSE, VerifiedImageArchiveReuseInstaller::new)
                    .withPreference(NativeOptimizationPolicy::imageArchiveReuseEnabled),
            DeclarativeHook.verified(
                            OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE, VerifiedFloatArrayParseCacheInstaller::new)
                    .withPreference(NativeOptimizationPolicy::floatArrayParseCacheEnabled),
            DeclarativeHook.verified(
                            OptimizationCatalog.TEXTURE_UPLOAD_PREPARATION,
                            VerifiedTextureUploadPreparationInstaller::new)
                    .withPreference(NativeOptimizationPolicy::textureUploadPreparationEnabled),
            DeclarativeHook.verified(
                            OptimizationCatalog.WARP_POSITION_PROJECTION, VerifiedWarpPositionProjectionInstaller::new)
                    .withPreference(NativeOptimizationPolicy::warpPositionProjectionEnabled)
                    .withPrecapture(VerifiedWarpPositionProjectionInstaller::precaptureTargets),
            DeclarativeHook.verified(OptimizationCatalog.MODEL_UPDATE_SKIP, VerifiedModelUpdateSkipInstaller::new)
                    .withPreference(NativeOptimizationPolicy::modelUpdateSkipEnabled)
                    .withPrecapture(VerifiedModelUpdateSkipInstaller::precaptureTargets),
            DeclarativeHook.of(OptimizationCatalog.MODEL_INSTANCE_COALESCE, (environment, reporter) -> {
                        final InstallContext context = InstallContext.of(environment);
                        if (!VerifiedModelInstanceCoalesceInstaller.admitted(
                                context.artifact(), true, context.jvmFeature())) {
                            return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                        }
                        final VerifiedModelInstanceCoalesceInstaller installer =
                                new VerifiedModelInstanceCoalesceInstaller(
                                        context.instrumentation(), context.artifact(), context.hostLoader());
                        installer.install();
                        reporter.infoAfterWeave(() -> "installation=COMPLETE version=" + installer.sourceVersion()
                                + " stats=" + installer.snapshot());
                        return Outcome.installed(installer);
                    })
                    .withPreference(NativeOptimizationPolicy::modelInstanceCoalesceEnabled)
                    .withPrecapture(VerifiedModelInstanceCoalesceInstaller::precaptureTargets),
            DeclarativeHook.verified(OptimizationCatalog.INCREMENTAL_UPDATE, VerifiedIncrementalUpdateInstaller::new)
                    .withPreference(NativeOptimizationPolicy::incrementalUpdateEnabled)
                    .withPrecapture(VerifiedIncrementalUpdateInstaller::precaptureTargets),
            DeclarativeHook.of(OptimizationCatalog.GL_GET_ERROR_ELISION, (environment, reporter) -> {
                final InstallContext context = InstallContext.of(environment);
                final VerifiedGlGetErrorElisionInstaller installer = new VerifiedGlGetErrorElisionInstaller(
                        context.instrumentation(), context.artifact(), context.hostLoader());
                installer.install();
                reporter.infoAfterWeave(() ->
                        "elision=ACTIVE sites=" + installer.elided() + " target=" + installer.targetDescription());
                return Outcome.installed(installer);
            }),
            DeclarativeHook.of(
                            OptimizationCatalog.UPLOAD_ELISION,
                            OptimizationCatalog.UPLOAD_ELISION.protocols().get(UPLOAD_ELISION_PROTOCOL),
                            VerifiedSkippedFrameUploadElisionInstaller.HOOK_ID,
                            (environment, reporter) -> {
                                final boolean validation = NativeOptimizationPolicy.validationMode(
                                        SkippedFrameUploadElisionTransformer.ENABLE_PROPERTY);
                                if (!validation) {
                                    final var relation =
                                            environment.plan().relationRefusal(OptimizationCatalog.UPLOAD_ELISION);
                                    if (relation.isPresent()) {
                                        return Outcome.refused(relation.get().reasonCode());
                                    }
                                }
                                final InstallContext context = InstallContext.of(environment);
                                if (!validation
                                        && !VerifiedSkippedFrameUploadElisionInstaller.admitted(
                                                HostArtifactDigest.cached(context.artifact()),
                                                context.policy(),
                                                true,
                                                context.jvmFeature())) {
                                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                                }
                                final VerifiedSkippedFrameUploadElisionInstaller installer =
                                        new VerifiedSkippedFrameUploadElisionInstaller(context, !validation);
                                installer.install();
                                reporter.infoAfterWeave(() -> "elision=ACTIVE sites=" + installer.sites()
                                        + " mode=" + (validation ? "validation" : "production")
                                        + " targets=" + SkippedFrameUploadElisionTarget.FLOAT_OWNER + "{,c}."
                                        + SkippedFrameUploadElisionTarget.METHOD
                                        + SkippedFrameUploadElisionTarget.DESCRIPTOR);
                                return Outcome.installed(installer);
                            })
                    .withPreference(NativeOptimizationPolicy.validated(
                            SkippedFrameUploadElisionTransformer.ENABLE_PROPERTY,
                            NativeOptimizationPolicy::uploadElisionEnabled))
                    .withValidatedPrecapture(
                            SkippedFrameUploadElisionTransformer.ENABLE_PROPERTY,
                            VerifiedSkippedFrameUploadElisionInstaller::precaptureTargets),
            DeclarativeHook.of(
                            OptimizationCatalog.UPLOAD_ELISION,
                            OptimizationCatalog.UPLOAD_ELISION.protocols().get(LINE_RENDERER_PROTOCOL),
                            VerifiedLineRendererUploadSplitInstaller.HOOK_ID,
                            (environment, reporter) -> {
                                final InstallContext context = InstallContext.of(environment);
                                if (!VerifiedLineRendererUploadSplitInstaller.admitted(context)) {
                                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                                }
                                final VerifiedLineRendererUploadSplitInstaller installer =
                                        new VerifiedLineRendererUploadSplitInstaller(context);
                                installer.install();
                                reporter.info("uploadSplit=ACTIVE");
                                return Outcome.installed(installer);
                            })
                    .withPreference(NativeOptimizationPolicy.overridden(
                            NativeOptimizationPolicy.LINE_RENDERER_UPLOAD_SPLIT_OVERRIDE,
                            NativeOptimizationPolicy::uploadElisionEnabled)),
            DeclarativeHook.of(OptimizationCatalog.MESH_SETUP_ELISION, (environment, reporter) -> {
                        final boolean validation = NativeOptimizationPolicy.validationMode(
                                NativeOptimizationPolicy.MESH_SETUP_ELISION_OVERRIDE);
                        if (!validation) {
                            final var relation =
                                    environment.plan().relationRefusal(OptimizationCatalog.MESH_SETUP_ELISION);
                            if (relation.isPresent()) {
                                return Outcome.refused(relation.get().reasonCode());
                            }
                        }
                        final InstallContext context = InstallContext.of(environment);
                        if (!VerifiedSkippedFrameMeshSetupElisionInstaller.admitted(context)) {
                            return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                        }
                        final VerifiedSkippedFrameMeshSetupElisionInstaller installer =
                                new VerifiedSkippedFrameMeshSetupElisionInstaller(context);
                        installer.install();
                        reporter.infoAfterWeave(() -> "elision=ACTIVE sites=" + installer.sites()
                                + " target=" + SkippedFrameMeshSetupElisionTarget.OWNER + '.'
                                + SkippedFrameMeshSetupElisionTarget.METHOD
                                + SkippedFrameMeshSetupElisionTarget.DESCRIPTOR);
                        return Outcome.installed(installer);
                    })
                    .withPreference(NativeOptimizationPolicy.validated(
                            NativeOptimizationPolicy.MESH_SETUP_ELISION_OVERRIDE,
                            NativeOptimizationPolicy::meshSetupElisionEnabled))
                    .withValidatedPrecapture(
                            NativeOptimizationPolicy.MESH_SETUP_ELISION_OVERRIDE,
                            VerifiedSkippedFrameMeshSetupElisionInstaller::precaptureTargets),
            DeclarativeHook.of(OptimizationCatalog.INPUT_PATH_ELISION, (environment, reporter) -> {
                        final boolean validation =
                                NativeOptimizationPolicy.validationMode(InputPathElisionTransformer.ENABLE_PROPERTY);
                        final InstallContext context = InstallContext.of(environment);
                        if (!validation && !VerifiedInputPathElisionInstaller.admitted(context)) {
                            return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                        }
                        final VerifiedInputPathElisionInstaller installer =
                                new VerifiedInputPathElisionInstaller(context);
                        installer.install(!validation);
                        reporter.infoAfterWeave(() -> "elision=ACTIVE sites=" + installer.sites()
                                + " mode=" + (validation ? "validation" : "production")
                                + " targets=" + InputPathElisionTarget.OWNER + '.'
                                + InputPathElisionTarget.FOCUS_METHOD
                                + InputPathElisionTarget.FOCUS_DESCRIPTOR
                                + '+' + InputPathElisionTarget.CURSOR_METHOD
                                + InputPathElisionTarget.CURSOR_DESCRIPTOR);
                        return Outcome.installed(installer);
                    })
                    .withPreference(NativeOptimizationPolicy.validated(
                            InputPathElisionTransformer.ENABLE_PROPERTY,
                            NativeOptimizationPolicy::inputPathElisionEnabled))
                    .withValidatedPrecapture(
                            InputPathElisionTransformer.ENABLE_PROPERTY,
                            VerifiedInputPathElisionInstaller::precaptureTargets),
            DeclarativeHook.of(OptimizationCatalog.CANVAS_COMPOSITE_ELISION, (environment, reporter) -> {
                        final InstallContext context = InstallContext.of(environment);
                        final VerifiedCanvasCompositeElisionInstaller installer =
                                new VerifiedCanvasCompositeElisionInstaller(
                                        context.instrumentation(), context.artifact(), context.hostLoader());
                        installer.install();
                        reporter.infoAfterWeave(() -> "elision=ACTIVE sites=" + installer.sites()
                                + " targets=" + CanvasCompositeElisionTarget.PAINT_OWNER + '.'
                                + CanvasCompositeElisionTarget.PAINT_METHOD
                                + CanvasCompositeElisionTarget.PAINT_DESCRIPTOR
                                + '+' + CanvasCompositeElisionTarget.FILL_OWNER + '.'
                                + CanvasCompositeElisionTarget.FILL_METHOD
                                + CanvasCompositeElisionTarget.FILL_DESCRIPTOR);
                        return Outcome.installed(installer);
                    })
                    .withPrecapture(VerifiedCanvasCompositeElisionInstaller::precaptureTargets),
            DeclarativeHook.of(OptimizationCatalog.UNIFORM_LOCATION_CACHE, (environment, reporter) -> {
                        final InstallContext context = InstallContext.of(environment);
                        if (!VerifiedUniformLocationInstaller.admitted(
                                context.artifact(), context.policy(), true, context.jvmFeature())) {
                            return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                        }
                        final VerifiedUniformLocationInstaller installer =
                                new VerifiedUniformLocationInstaller(context);
                        installer.install();
                        reporter.info("seam=" + (installer.seamComposed() ? "COMPOSED_SHADER_UNIFORM" : "OFFICIAL"));
                        return Outcome.installed(() -> {
                            try {
                                installer.close();
                                dev.turboism.adapter.cubism.optimization.BatchRetransform.afterRestore(
                                        () -> RuntimeDiagnostics.info(
                                                "bootstrap",
                                                "TURBOISM_UNIFORM_LOCATION restoration="
                                                        + (installer.restored() ? "COMPLETE" : "UNVERIFIED")));
                            } catch (final Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                RuntimeDiagnostics.warn(
                                        "bootstrap", "TURBOISM_UNIFORM_LOCATION restoration=FAILED " + failure);
                            }
                        });
                    })
                    .withPreference(NativeOptimizationPolicy::uniformLocationCacheEnabled)
                    .withPrecapture(VerifiedUniformLocationInstaller::precaptureTargets),
            DeclarativeHook.of(OptimizationCatalog.MESA_GL_THREAD, (environment, reporter) -> {
                        final boolean seamPublished = NativeOptimizationPolicy.uniformSeamPublished();
                        if (seamPublished) {
                            final String seamFailure = NativeOptimizationPolicy.uniformSeamFailure();
                            if (seamFailure != null) {
                                reporter.warn("deferred=INACTIVE reason=" + seamFailure + MESA_ONLY_RISK);
                                return Outcome.refused(seamFailure);
                            }
                        }
                        try {
                            final InstallContext context = InstallContext.of(environment);
                            if (!VerifiedDeferredGlErrorCheckInstaller.admitted(context)) {
                                reporter.warn("deferred=INACTIVE reason=admission-refused" + MESA_ONLY_RISK);
                                return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                            }
                            final boolean standalone = !seamPublished
                                    && !NativeOptimizationPolicy.uniformSeamExpected(environment, context);
                            final VerifiedDeferredGlErrorCheckInstaller installer =
                                    new VerifiedDeferredGlErrorCheckInstaller(context, standalone);
                            installer.install();
                            reporter.infoAfterWeave(() -> "deferred=ACTIVE targets=" + installer.targetDescription()
                                    + " mode=" + (standalone ? "standalone" : "composed"));
                            return Outcome.installed(installer);
                        } catch (VerifiedDeferredGlErrorCheckInstaller.SeamRefusalException refusal) {
                            reporter.warn("deferred=INACTIVE reason=" + refusal.reason() + MESA_ONLY_RISK);
                            return Outcome.refused(refusal.reason());
                        } catch (Exception | Error failure) {
                            reporter.warn("deferred=INACTIVE reason=installation-failed" + MESA_ONLY_RISK);
                            throw failure;
                        }
                    })
                    .withPreference(NativeOptimizationPolicy::mesaGlThreadEnabled)
                    .withPreferenceRefusalDetail(
                            "deferred=INACTIVE installation=NOT_ADMITTED reason=preference-disabled")
                    .withPrecapture(VerifiedDeferredGlErrorCheckInstaller::precaptureTargets),
            DeclarativeHook.of(OptimizationCatalog.REDUNDANT_STATE_ELISION, (environment, reporter) -> {
                final InstallContext context = InstallContext.of(environment);
                final VerifiedRedundantStateElisionInstaller installer = new VerifiedRedundantStateElisionInstaller(
                        context.instrumentation(), context.artifact(), context.hostLoader());
                installer.install();
                reporter.infoAfterWeave(() -> "elision=ACTIVE sites=" + installer.sites() + " target="
                        + RedundantStateElisionTransformer.OWNER_DESCRIPTION);
                return Outcome.installed(installer);
            }),
            DeclarativeHook.of(OptimizationCatalog.MATRIX_SCRATCH, (environment, reporter) -> {
                        final InstallContext context = InstallContext.of(environment);
                        if (!VerifiedMatrixScratchInstaller.admitted(
                                context.artifact(), context.policy(), true, context.jvmFeature())) {
                            return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                        }
                        final VerifiedMatrixScratchInstaller installer = new VerifiedMatrixScratchInstaller(context);
                        installer.install();
                        final boolean ownedEnableProperty = NativeOptimizationPolicy.publishMatrixScratchSwitch();
                        return Outcome.installed(() -> {
                            if (ownedEnableProperty) {
                                NativeOptimizationPolicy.withdrawMatrixScratchSwitch();
                            }
                            try {
                                installer.close();
                                dev.turboism.adapter.cubism.optimization.BatchRetransform.afterRestore(
                                        () -> RuntimeDiagnostics.info(
                                                "bootstrap",
                                                "TURBOISM_MATRIX_SCRATCH restoration="
                                                        + (installer.restored() ? "COMPLETE" : "UNVERIFIED")));
                            } catch (final Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                RuntimeDiagnostics.warn(
                                        "bootstrap", "TURBOISM_MATRIX_SCRATCH restoration=FAILED " + failure);
                            }
                        });
                    })
                    .withPreference(NativeOptimizationPolicy::matrixScratchEnabled)
                    .withPrecapture(VerifiedMatrixScratchInstaller::precaptureTargets),
            DeclarativeHook.verified(OptimizationCatalog.REINIT_PAIR_ELISION, VerifiedReinitPairElisionInstaller::new)
                    .withPreference(NativeOptimizationPolicy::reinitPairElisionEnabled),
            DeclarativeHook.of(OptimizationCatalog.CLIP_MASK_PROBE, (environment, reporter) -> {
                        final String channel = NativeOptimizationPolicy.clipMaskProbeChannel(
                                environment.options().home());
                        final InstallContext context = InstallContext.of(environment);
                        final VerifiedClipMaskProbeInstaller installer = new VerifiedClipMaskProbeInstaller(
                                context.instrumentation(),
                                context.artifact(),
                                context.hostLoader(),
                                context.loadedClassIndex());
                        installer.install();
                        reporter.infoAfterWeave(() -> "probe=ACTIVE via=" + channel
                                + " sites=" + installer.sites()
                                + " version=" + installer.cubismVersion()
                                + " owners=" + installer.wovenOwners()
                                + " pending=" + installer.pendingOwners()
                                + (installer.failure() == null ? "" : " refused=" + installer.failure()));
                        return Outcome.installed(installer);
                    })
                    .withPreference(environment -> NativeOptimizationPolicy.clipMaskProbeChannel(
                                    environment.options().home())
                            != null),
            DeclarativeHook.of(OptimizationCatalog.CLIP_MASK_DEDUPLICATION, (environment, reporter) -> {
                        NativeOptimizationPolicy.clipMaskScissorClearEnabled(environment);
                        final InstallContext context = InstallContext.of(environment);
                        final VerifiedClipMaskDeduplicationInstaller installer =
                                new VerifiedClipMaskDeduplicationInstaller(
                                        context.instrumentation(), context.artifact(), context.hostLoader());
                        installer.install();
                        reporter.infoAfterWeave(() -> "dedupe=ACTIVE scissor="
                                + (installer.scissorFailure() != null
                                        ? "REFUSED"
                                        : ClipMaskScissorBridge.enabledByPreference() ? "ACTIVE" : "DISABLED")
                                + " sites=" + installer.sites()
                                + " version=" + installer.cubismVersion()
                                + (installer.failure() == null ? "" : " refused=" + installer.failure())
                                + (installer.scissorFailure() == null
                                        ? ""
                                        : " scissorRefused=" + installer.scissorFailure()));
                        return Outcome.installed(() -> {
                            final Map<String, Long> stats = installer.snapshot();
                            installer.close();
                            reporter.info("dedupe=CLOSED stats=" + stats);
                        });
                    })
                    .withPreference(NativeOptimizationPolicy.validated(
                            ClipMaskDeduplicationBridge.VALIDATION_PROPERTY,
                            NativeOptimizationPolicy::clipMaskDeduplicationEnabled)),
            DeclarativeHook.of(
                            OptimizationCatalog.EXTENDED_INTERPOLATION_INCREMENTAL_SETUP, (environment, reporter) -> {
                                final InstallContext context = InstallContext.of(environment);
                                final VerifiedExtendedInterpolationSetupInstaller installer =
                                        new VerifiedExtendedInterpolationSetupInstaller(
                                                context.instrumentation(), context.artifact(), context.hostLoader());
                                installer.install();
                                reporter.infoAfterWeave(() -> "incremental-setup=ACTIVE sites=" + installer.sites()
                                        + " version=" + installer.cubismVersion()
                                        + (installer.failure() == null ? "" : " refused=" + installer.failure()));
                                return Outcome.installed(() -> {
                                    final Map<String, Long> stats = installer.snapshot();
                                    installer.close();
                                    reporter.info("incremental-setup=CLOSED stats=" + stats);
                                });
                            })
                    .withPreference(NativeOptimizationPolicy.validated(
                            ExtendedInterpolationSetupBridge.VALIDATION_PROPERTY,
                            NativeOptimizationPolicy::extendedInterpolationIncrementalSetupEnabled)),
            DeclarativeHook.of(OptimizationCatalog.INSPECTOR_PROPERTY_BYPASS, (environment, reporter) -> {
                        final InstallContext context = InstallContext.of(environment);
                        if (!VerifiedInspectorPropertyBypassInstaller.admitted(
                                context.artifact(), true, context.jvmFeature())) {
                            return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                        }
                        final VerifiedInspectorPropertyBypassInstaller installer =
                                new VerifiedInspectorPropertyBypassInstaller(
                                        context.instrumentation(), context.artifact(), context.hostLoader());
                        installer.install();
                        reporter.infoAfterWeave(() -> "installation=COMPLETE version="
                                + installer.cubismVersion() + " sites=" + installer.sites()
                                + " stats=" + installer.snapshot()
                                + (installer.failure() == null ? "" : " refused=" + installer.failure()));
                        return Outcome.installed(() -> {
                            final Map<String, Long> stats = installer.snapshot();
                            installer.close();
                            reporter.info("installation=CLOSED stats=" + stats);
                        });
                    })
                    .withPreference(NativeOptimizationPolicy.validated(
                            InspectorPropertyBypassBridge.VALIDATION_PROPERTY,
                            NativeOptimizationPolicy::inspectorPropertyBypassEnabled)),
            DeclarativeHook.of(OptimizationCatalog.SORTING_INFO_CACHE, (environment, reporter) -> {
                final InstallContext context = InstallContext.of(environment);
                if (!VerifiedSortingInfoCacheInstaller.admitted(context)) {
                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                }
                final VerifiedSortingInfoCacheInstaller installer = new VerifiedSortingInfoCacheInstaller(context);
                installer.install();
                reporter.info("sortingCache=ACTIVE meshContainerIndexed=ACTIVE");
                return Outcome.installed(installer);
            }),
            DeclarativeHook.verified(
                    OptimizationCatalog.CURSOR_VALIDATION_ELISION, VerifiedCursorValidationElisionInstaller::new),
            DeclarativeHook.verified(OptimizationCatalog.SCENE_HANDLER_CACHE, VerifiedSceneHandlerCacheInstaller::new),
            DeclarativeHook.verified(OptimizationCatalog.CAMERA_MATRIX_CACHE, VerifiedCameraMatrixCacheInstaller::new),
            DeclarativeHook.verified(
                    OptimizationCatalog.WARP_NORMAL_POINT_ELISION, VerifiedWarpNormalPointElisionInstaller::new),
            DeclarativeHook.verified(
                    OptimizationCatalog.WARP_GRID_INTERPOLATION, VerifiedWarpGridInterpolationInstaller::new),
            DeclarativeHook.verified(
                    OptimizationCatalog.PARAMETER_ROW_REPAINT, VerifiedParameterRowRepaintInstaller::new),
            DeclarativeHook.verified(OptimizationCatalog.MESH_HIT_TEST, VerifiedMeshHitTestInstaller::new),
            DeclarativeHook.verified(
                    OptimizationCatalog.RENDER_PASS_TRAVERSAL, VerifiedRenderPassTraversalInstaller::new),
            DeclarativeHook.verified(
                    OptimizationCatalog.EXTENDED_INTERPOLATION_SIBLING_ELISION,
                    VerifiedExtendedInterpolationSiblingInstaller::new),
            DeclarativeHook.verified(
                    OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION,
                    VerifiedWarpDeformEditAccelerationInstaller::new),
            DeclarativeHook.of(
                            OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION,
                            OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION
                                    .protocols()
                                    .get(EDIT_DRAG_PROTOCOL),
                            (environment, reporter) -> {
                                final InstallContext context = InstallContext.of(environment);
                                if (!VerifiedEditDragResponsivenessInstaller.admitted(context)) {
                                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                                }
                                final VerifiedEditDragResponsivenessInstaller installer =
                                        new VerifiedEditDragResponsivenessInstaller(context);
                                installer.install();
                                reporter.info("dragResponsiveness=ACTIVE");
                                return Outcome.installed(installer);
                            })
                    .withPreference(NativeOptimizationPolicy.overridden(
                            EditDragResponsivenessBridge.VALIDATION_PROPERTY,
                            NativeOptimizationPolicy::warpDeformEditAccelerationEnabled)),
            DeclarativeHook.of(
                            OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION,
                            OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION
                                    .protocols()
                                    .get(ANIMATION_PROTOCOL),
                            (environment, reporter) -> {
                                final InstallContext context = InstallContext.of(environment);
                                if (!VerifiedAnimationAccelerationInstaller.admitted(context)) {
                                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                                }
                                final VerifiedAnimationAccelerationInstaller installer =
                                        new VerifiedAnimationAccelerationInstaller(context);
                                installer.install();
                                reporter.info("animationAcceleration=ACTIVE");
                                return Outcome.installed(installer);
                            })
                    .withPreference(NativeOptimizationPolicy.overridden(
                            AnimationAccelerationBridge.VALIDATION_PROPERTY,
                            NativeOptimizationPolicy::warpDeformEditAccelerationEnabled)),
            DeclarativeHook.of(OptimizationCatalog.ANIMATION_BAKING, (environment, reporter) -> {
                        final InstallContext context = InstallContext.of(environment);
                        if (!VerifiedAnimationBakingInstaller.admitted(context)) {
                            return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                        }
                        final VerifiedAnimationBakingInstaller installer =
                                new VerifiedAnimationBakingInstaller(context);
                        installer.install();
                        reporter.info("animationBaking=ACTIVE");
                        return Outcome.installed(installer);
                    })
                    .withPreference(NativeOptimizationPolicy.overridden(
                            AnimationBakingBridge.VALIDATION_PROPERTY,
                            NativeOptimizationPolicy::animationBakingEnabled)),
            DeclarativeHook.of(
                            OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION,
                            OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION
                                    .protocols()
                                    .get(PHYSICS_PROTOCOL),
                            (environment, reporter) -> {
                                final InstallContext context = InstallContext.of(environment);
                                if (!VerifiedPhysicsAccelerationInstaller.admitted(context)) {
                                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                                }
                                final VerifiedPhysicsAccelerationInstaller installer =
                                        new VerifiedPhysicsAccelerationInstaller(context);
                                installer.install();
                                reporter.info("physicsAcceleration=ACTIVE");
                                return Outcome.installed(installer);
                            })
                    .withPreference(NativeOptimizationPolicy.overridden(
                            PhysicsAccelerationBridge.VALIDATION_PROPERTY,
                            NativeOptimizationPolicy::warpDeformEditAccelerationEnabled)),
            DeclarativeHook.of(
                            OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION,
                            OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION
                                    .protocols()
                                    .get(PHYSICS_VIEWER_PROTOCOL),
                            (environment, reporter) -> {
                                final InstallContext context = InstallContext.of(environment);
                                if (!VerifiedPhysicsViewerInstaller.admitted(context)) {
                                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                                }
                                final VerifiedPhysicsViewerInstaller installer =
                                        new VerifiedPhysicsViewerInstaller(context);
                                installer.install();
                                reporter.info("physicsViewer=ACTIVE glFpsCap=" + PhysicsViewerBridge.glFpsCap());
                                return Outcome.installed(installer);
                            })
                    .withPreference(NativeOptimizationPolicy.overridden(
                            PhysicsViewerBridge.VALIDATION_PROPERTY,
                            NativeOptimizationPolicy::warpDeformEditAccelerationEnabled)),
            DeclarativeHook.verified(
                    OptimizationCatalog.ATLAS_INTERACTIVE_RENDER, VerifiedAtlasInteractiveRenderInstaller::new),
            DeclarativeHook.verified(
                    OptimizationCatalog.MEMORY_LEAK_MITIGATION, VerifiedMemoryLeakMitigationInstaller::new),
            DeclarativeHook.verified(
                    OptimizationCatalog.PSD_PASS_THROUGH_BLEND, VerifiedPsdPassThroughBlendInstaller::new),
            DeclarativeHook.verified(OptimizationCatalog.CLIP_MASK_PICKER, VerifiedClipMaskPickerInstaller::new));

    private DeclarativeHooks() {}

    /**
     * @return every declarative entry, in manifest order
     */
    static List<DeclarativeHook> all() {
        return ALL;
    }

    /**
     * @param key the manifest token
     * @return the entry declared under {@code key}, or empty when no entry claims it
     */
    static Optional<DeclarativeHook> byKey(final String key) {
        return ALL.stream().filter(hook -> hook.key().equals(key)).findFirst();
    }

    /**
     * One declarative install-time hook entry: the facts a hook family used to restate in one
     * {@link HookContributor} subclass per install, expressed as data over {@link HookManifest} and
     * {@link WeavePlan}.
     *
     * <p>The installer keeps its reviewed contract table, {@link Admission} row, {@link WeaveSpec} and
     * its static {@code admitted(...)} gate. The admission truth table therefore stays where it is
     * pinned. This entry adds the report label, the launch gate and the install step. Every declared
     * entry installs in {@link HookContributor.Phase#HOST_RESOLVED}, because runtime startup can
     * already open and decode the initial document.</p>
     *
     * <p>Entries are addressed from {@code META-INF/turboism/hooks} by {@link #key()}. A manifest may
     * therefore mix declarative entries with fully-qualified contributor class names, and an unmigrated
     * family keeps loading unchanged.</p>
     *
     * @param reportId the protocol id the installation outcome is recorded and logged under; the
     *     manifest token derives from it, so a token can never drift from the protocol it selects
     * @param hookId the operator-facing id {@code hooks.disabledIds} matches, taken from the
     *     installer's own {@code HOOK_ID} constant so the kill switch has one source of truth
     * @param preference the launch gate, resolved by {@link NativeOptimizationPolicy}
     * @param preferenceRefusalDetail the evidence line the entry reports when its preference is off
     * @param installation the install step, which owns the entry's own admission gate
     * @param precaptureGate side-effect-free launch gate evaluated before phase pre-capture
     * @param precapture supplies reviewed verification classes to warm {@link LoadedBytesCache}
     */
    record DeclarativeHook(
            String reportId,
            String hookId,
            Predicate<HookEnvironment> preference,
            String preferenceRefusalDetail,
            Installation installation,
            Predicate<HookEnvironment> precaptureGate,
            Function<HookEnvironment, Collection<Class<?>>> precapture) {

        /** Prefix every manifest token carries, so a token is visibly a declarative entry. */
        static final String TOKEN_PREFIX = "verified-";

        /** Prefix the protocol ids carry; the token drops it before deriving its own spelling. */
        private static final String PROTOCOL_PREFIX = "TURBOISM_";

        /** The evidence every entry reports when its preference is off and it states nothing else. */
        private static final String DEFAULT_REFUSAL_DETAIL = "installation=NOT_ADMITTED";

        /**
         * How many hook ids a row may declare for an entry to derive one from it. A row that declares
         * several ids describes several weaves, so the entry cannot pick one without guessing.
         */
        private static final int DERIVABLE_HOOK_IDS = 1;

        DeclarativeHook {
            if (!reportId.startsWith(PROTOCOL_PREFIX)) {
                throw new IllegalArgumentException("declarative hook protocol id must start with " + PROTOCOL_PREFIX);
            }
        }

        /**
         * Declares one entry from a catalogue row.
         *
         * <p>The row supplies the protocol id, the kill-switch id and the default preference gate, so
         * a new entry restates none of them. A row that proves one preference through several
         * protocols declares the one this entry reports under first.</p>
         *
         * <p>The kill-switch id is derivable only from a row that declares exactly one. A row that
         * declares several describes several weaves, so a set has no order to pick by.</p>
         *
         * @param optimization the catalogue row this entry serves
         * @param installation the install step, which owns the entry's own admission gate
         * @return the entry, whose preference gate is the row's own launch decision
         * @throws IllegalArgumentException when the row declares more than one hook id
         */
        static DeclarativeHook of(final Optimization optimization, final Installation installation) {
            if (optimization.hookIds().size() != DERIVABLE_HOOK_IDS) {
                throw new IllegalArgumentException(
                        "declarative hook " + optimization.protocols().get(0)
                                + " must declare exactly one hook id, not " + optimization.hookIds());
            }
            return of(
                    optimization,
                    optimization.protocols().get(0),
                    optimization.hookIds().iterator().next(),
                    installation);
        }

        /**
         * Declares one entry of a catalogue row that proves one preference through several protocols.
         *
         * @param optimization the catalogue row this entry serves
         * @param protocol the protocol of the row this entry reports installation under
         * @param installation the install step, which owns the entry's own admission gate
         * @return the entry, whose preference gate is the row's own launch decision
         * @throws IllegalArgumentException when the row declares another count of hook ids or does
         *     not declare {@code protocol}
         */
        static DeclarativeHook of(
                final Optimization optimization, final String protocol, final Installation installation) {
            if (optimization.hookIds().size() != DERIVABLE_HOOK_IDS) {
                throw new IllegalArgumentException("declarative hook " + protocol
                        + " must declare exactly one hook id, not " + optimization.hookIds());
            }
            return of(optimization, protocol, optimization.hookIds().iterator().next(), installation);
        }

        /**
         * Declares one entry with an explicit protocol and kill-switch id, for a row whose preference
         * several weaves serve.
         *
         * @param optimization the catalogue row this entry serves
         * @param protocol the protocol of the row this entry reports installation under
         * @param hookId the kill-switch id this entry exposes
         * @param installation the install step, which owns the entry's own admission gate
         * @return the entry, whose preference gate is still the row's own launch decision
         * @throws IllegalArgumentException when the row does not declare {@code protocol} or
         *     {@code hookId}
         */
        static DeclarativeHook of(
                final Optimization optimization,
                final String protocol,
                final String hookId,
                final Installation installation) {
            if (!optimization.protocols().contains(protocol)) {
                throw new IllegalArgumentException(
                        "declarative hook " + protocol + " is not a declared protocol of " + optimization.protocols());
            }
            if (!optimization.hookIds().contains(hookId)) {
                throw new IllegalArgumentException("declarative hook " + protocol + " exposes " + hookId
                        + " that its catalogue row does not declare");
            }
            final Predicate<HookEnvironment> defaultGate =
                    environment -> environment.plan().admitted(optimization);
            return new DeclarativeHook(
                    protocol,
                    hookId,
                    defaultGate,
                    DEFAULT_REFUSAL_DETAIL,
                    installation,
                    defaultGate,
                    environment -> List.of());
        }

        /**
         * Declares one entry whose installer runs the shared verified-install protocol by itself: it
         * admits the launch through its own {@code admits(...)} gate, then installs.
         *
         * @param optimization the catalogue row this entry serves
         * @param installer the installer factory, called once per start attempt
         * @return the entry, whose preference gate is the row's own launch decision
         * @throws IllegalArgumentException when the row declares more than one hook id
         */
        static DeclarativeHook verified(
                final Optimization optimization, final Function<InstallContext, VerifiedHookInstaller> installer) {
            return of(optimization, (environment, reporter) -> {
                final var relation = environment.plan().relationRefusal(optimization);
                if (relation.isPresent()) {
                    return Outcome.refused(relation.get().reasonCode());
                }
                final long contextStartedAt = System.nanoTime();
                final InstallContext context = InstallContext.of(environment);
                HookInstallCostProbe.recordStep("contextMs", System.nanoTime() - contextStartedAt);
                final long admitStartedAt = System.nanoTime();
                final VerifiedHookInstaller verified = installer.apply(context);
                final boolean admitted = verified.admits(context);
                HookInstallCostProbe.recordStep("admitMs", System.nanoTime() - admitStartedAt);
                if (!admitted) {
                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                }
                verified.install();
                return Outcome.installed(verified);
            });
        }

        /**
         * Replaces the preference gate with one that also arms the installer's bridge default.
         *
         * @param preference the gate to read instead of the row's own launch decision
         * @return this entry with the supplied gate
         */
        DeclarativeHook withPreference(final Predicate<HookEnvironment> preference) {
            return new DeclarativeHook(
                    reportId, hookId, preference, preferenceRefusalDetail, installation, precaptureGate, precapture);
        }

        /**
         * States the evidence line this entry reports when its preference is off.
         *
         * @param detail the entry-specific marker, without the report id prefix
         * @return this entry with the supplied refusal detail
         */
        DeclarativeHook withPreferenceRefusalDetail(final String detail) {
            return new DeclarativeHook(reportId, hookId, preference, detail, installation, precaptureGate, precapture);
        }

        /**
         * Declares the read-only verification classes this entry wants pre-captured before the
         * phase binds concurrently.
         *
         * @param precapture supplies verification target classes without mutating bridge state
         * @return this entry with the supplied pre-capture target supplier
         */
        DeclarativeHook withPrecapture(final Function<HookEnvironment, Collection<Class<?>>> precapture) {
            return new DeclarativeHook(
                    reportId, hookId, preference, preferenceRefusalDetail, installation, precaptureGate, precapture);
        }

        /**
         * Declares the read-only verification classes for a validation-mode-capable entry.
         *
         * @param validationProperty system property that enables validation mode for this hook
         * @param precapture supplies verification target classes without mutating bridge state
         * @return this entry with a validation-aware read-only pre-capture gate and target supplier
         */
        DeclarativeHook withValidatedPrecapture(
                final String validationProperty, final Function<HookEnvironment, Collection<Class<?>>> precapture) {
            final Predicate<HookEnvironment> baseGate = precaptureGate;
            return new DeclarativeHook(
                    reportId,
                    hookId,
                    preference,
                    preferenceRefusalDetail,
                    installation,
                    environment ->
                            NativeOptimizationPolicy.validationMode(validationProperty) || baseGate.test(environment),
                    precapture);
        }

        /**
         * @return the {@code META-INF/turboism/hooks} token that selects this entry
         */
        String key() {
            return TOKEN_PREFIX
                    + reportId.substring(PROTOCOL_PREFIX.length())
                            .toLowerCase(Locale.ROOT)
                            .replace('_', '-');
        }
    }

    /**
     * The one install step of a declarative entry: its own admission gate followed by the weave.
     *
     * <p>The step resolves {@link InstallContext} itself. An entry can therefore refuse on a launch
     * fact that needs no located host, such as a declared relation or a published seam. A refusal is a
     * value, so the agent reports {@code installation=NOT_ADMITTED} with the exact code the entry
     * returned, instead of mistaking it for a failure.</p>
     */
    @FunctionalInterface
    interface Installation {

        /**
         * @param environment the resolved host environment of this install phase
         * @param reporter the evidence channel of this entry
         * @return the installed handle, or the refusal this entry's own gate reported
         * @throws Exception when the entry is admitted but verification, registration,
         *     retransformation or a post-check fails
         */
        Outcome install(HookEnvironment environment, Reporter reporter) throws Exception;
    }

    /** What one entry's install step produced: an installed handle, or a refusal code. */
    sealed interface Outcome {

        /**
         * @param handle the handle the agent closes on shutdown
         */
        record Installed(AutoCloseable handle) implements Outcome {}

        /**
         * @param code the refusal code the installation outcome is reported under
         */
        record Refused(String code) implements Outcome {}

        /**
         * @param handle the handle the agent closes on shutdown
         * @return the installed outcome
         */
        static Outcome installed(final AutoCloseable handle) {
            return new Installed(handle);
        }

        /**
         * @param code the refusal code the installation outcome is reported under
         * @return the refused outcome
         */
        static Outcome refused(final String code) {
            return new Refused(code);
        }
    }

    /**
     * The evidence channel of one declarative install attempt. Every line carries the entry's report
     * id, and one place chooses the destination. No entry therefore restates a log prefix.
     */
    interface Reporter {

        /**
         * @param detail the evidence line, without the report id prefix
         */
        void info(String detail);

        /**
         * Reports a line that reads installer state only after the deferred weave of this phase ran.
         *
         * @param detail supplies the evidence line, without the report id prefix
         */
        void infoAfterWeave(Supplier<String> detail);

        /**
         * @param detail the warning line, without the report id prefix
         */
        void warn(String detail);
    }
}
