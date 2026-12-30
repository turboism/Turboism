package dev.turboism.bootstrap.wiring;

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
import dev.turboism.bootstrap.DeclarativeHooks;
import dev.turboism.bootstrap.DeclarativeHooks.DeclarativeHook;
import dev.turboism.bootstrap.DeclarativeHooks.Outcome;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.NativeOptimizationPolicy;
import dev.turboism.bootstrap.VerifiedInstall;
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
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.List;
import java.util.Map;

/**
 * Composition root for the declarative install-time hook registry.
 *
 * <p>The declaration order below is the manifest order: the agent installs in manifest order, and
 * {@code HookManifestTest} pins the two lists against each other.</p>
 */
public final class DeclarativeHookWiring implements DeclarativeHooks.Provider {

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
                                reporter.warn("deferred=INACTIVE reason=" + seamFailure
                                        + NativeOptimizationPolicy.MESA_ONLY_RISK);
                                return Outcome.refused(seamFailure);
                            }
                        }
                        try {
                            final InstallContext context = InstallContext.of(environment);
                            if (!VerifiedDeferredGlErrorCheckInstaller.admitted(context)) {
                                reporter.warn("deferred=INACTIVE reason=admission-refused"
                                        + NativeOptimizationPolicy.MESA_ONLY_RISK);
                                return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                            }
                            final boolean standalone = !seamPublished
                                    && !NativeOptimizationPolicy.uniformSeamExpected(
                                            environment,
                                            context,
                                            VerifiedUniformLocationInstaller.HOOK_ID,
                                            ctx -> VerifiedUniformLocationInstaller.admitted(
                                                    ctx.artifact(), ctx.policy(), true, ctx.jvmFeature()));
                            final VerifiedDeferredGlErrorCheckInstaller installer =
                                    new VerifiedDeferredGlErrorCheckInstaller(context, standalone);
                            installer.install();
                            reporter.infoAfterWeave(() -> "deferred=ACTIVE targets=" + installer.targetDescription()
                                    + " mode=" + (standalone ? "standalone" : "composed"));
                            return Outcome.installed(installer);
                        } catch (VerifiedDeferredGlErrorCheckInstaller.SeamRefusalException refusal) {
                            reporter.warn("deferred=INACTIVE reason=" + refusal.reason()
                                    + NativeOptimizationPolicy.MESA_ONLY_RISK);
                            return Outcome.refused(refusal.reason());
                        } catch (Exception | Error failure) {
                            reporter.warn("deferred=INACTIVE reason=installation-failed"
                                    + NativeOptimizationPolicy.MESA_ONLY_RISK);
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

    /** Creates the ServiceLoader-instantiated declarative hook provider. */
    public DeclarativeHookWiring() {}

    @Override
    public List<DeclarativeHook> hooks() {
        return ALL;
    }
}
