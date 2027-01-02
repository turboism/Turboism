package dev.turboism.adapter.host;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.command.VerifiedEditorCommandAdapter;
import dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess;
import dev.turboism.adapter.host.connect.HostEditorCommandLifecycleBinding;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.ui.contribution.EditorUiContributionProvider;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;
import dev.turboism.ui.filter.PaletteFilterContributionProvider;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.provider.EditorUiProviderInstaller;
import dev.turboism.ui.toolbar.PaletteToolbarContributionProvider;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Binds one verified host connection into the session and tears it back out.
 *
 * <p>A connection owns the adapters and every resource allocated for one exact host identity. The
 * binding keeps the published connection, the Editor UI generation it was installed under, and the
 * two cleanup debts a failed teardown can leave behind. A pending debt blocks the next publish, so
 * a replacement never runs on top of a half-closed predecessor.</p>
 *
 * <p>Attaching, installing Editor UI providers, and committing the published state are separate
 * steps on purpose: a provider install can fail after the adapters are bound, and that failure must
 * roll back through {@link #release()} instead of leaving a partially published bundle.</p>
 */
final class HostConnectionBinding {

    private static final String HOST_SESSION_DIAGNOSTIC = "host-session";
    private static final String ADAPTER_CONNECT_THREW = "Host adapter connect threw";
    private static final String EDITOR_UI_INSTALL_THREW = "Editor UI provider install threw";
    private static final String PRESENTATION_REFRESH_FAILED = "Host presentation refresh failed safely";
    private static final String NATIVE_EDIT_INGRESS_UNBINDABLE = "Native edit ingress could not bind: ";
    private static final String SWING_UNDO_INGRESS_UNBINDABLE = "Swing undo ingress could not bind: ";
    private static final String FAILURE_SEPARATOR = ": ";

    private final HostSessionCoordinators coordinators;
    private final Object monitor;

    private HostAdapterConnection active;
    private HostConnectionKey activeKey;
    private Set<String> admittedCapabilities = Set.of();
    private volatile ConnectionSnapshot publishedSnapshot = ConnectionSnapshot.EMPTY;
    private EditorUiProviderInstaller.Installation activeProviders;
    private EditorUiProviderInstaller.Installation pendingProviderCleanup;
    private HostAdapterConnection pendingConnectionCleanup;
    private dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler objectContextMenuHandler;
    private dev.turboism.ui.context.NativeParameterPointContextMenuBridge.Handler parameterPointMenuHandler;
    private dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator workspaceLayoutCoordinator;
    private dev.turboism.adapter.cubism.editor.history.EditorHistorySnapshotProvider historySnapshotProvider;
    private dev.turboism.adapter.cubism.editor.history.SwingUndoIngress activeSwingUndoIngress;
    private VerifiedMemberResolver activeSwingHistoryResolver;
    private List<dev.turboism.sdk.plugin.Registration> editorUiWithdrawalBindings = List.of();

    /**
     * @param coordinators the session-owned coordinators every connection binds into
     * @param monitor the session lifecycle monitor guarding the published fields
     */
    HostConnectionBinding(final HostSessionCoordinators coordinators, final Object monitor) {
        this.coordinators = Objects.requireNonNull(coordinators, "coordinators");
        this.monitor = Objects.requireNonNull(monitor, "monitor");
    }

    /**
     * @param key the identity a refresh produced
     * @return true when the same connection is already published and no cleanup debt is pending
     */
    boolean isCurrent(final HostConnectionKey key) {
        synchronized (monitor) {
            return active != null
                    && key.matches(activeKey)
                    && pendingConnectionCleanup == null
                    && pendingProviderCleanup == null;
        }
    }

    /**
     * Binds the candidate's adapters, surfaces, and native observation hooks.
     *
     * <p>Nothing becomes observable to callers here; the published fields change only in
     * {@link #commit}. Every step is idempotent so a rollback can run over a partial attach.</p>
     *
     * @param candidate the connected candidate
     * @param adapters the candidate's adapter bundle
     * @param sceneEvidence the project-workspace slice the Scene bridge reads through
     * @param editorUiGeneration the Editor UI generation the candidate installs under
     */
    void attach(
            final HostAdapterConnection candidate,
            final RuntimeHostAdapters adapters,
            final HostVerificationEvidence.Slice sceneEvidence,
            final long editorUiGeneration) {
        coordinators.sceneTableHost().connect(sceneEvidence.verifiedArtifact(), sceneEvidence.hostClassLoader());
        coordinators.dynamic().connect(adapters);
        coordinators.paletteSurfaceCoordinator().bindNativeIconResolver(candidate::resolveUiIcon);
        coordinators.paletteAppearanceCoordinator().bindNativeIconResolver(candidate::resolveUiIcon);
        coordinators.dynamicModelAccess().connect(candidate.modelAccess());
        coordinators.dynamicCoreRuntime().connect(candidate.coreRuntimeInfo());
        coordinators.dynamicAppearance().connect(candidate.appearanceProvider());
        coordinators.paletteAppearanceCoordinator().replaceHostGeneration(editorUiGeneration);
        bindTextureAtlasEditorSession(editorUiGeneration, candidate);
        bindNativeEditIngress(editorUiGeneration, candidate);
        bindSwingUndoIngress(editorUiGeneration, candidate);
        candidate.textureAtlasLayoutProvider().ifPresent(coordinators.textureAtlasLayouts()::connect);
        final var externalAppLinkService = bindExternalAppLink(candidate);
        final var editorCommands = candidate.editorCommands();
        if (editorCommands instanceof VerifiedEditorCommandAdapter vc) {
            final java.util.function.Supplier<String> modelId =
                    candidate.modelAccess() instanceof EditorBackedCubismModelAccess a ? a::currentModelIdentity : null;
            vc.bindPsdTextureReplaceLifecycleEvents(coordinators.psdTextureReplaceLifecycleEvents(), modelId);
            vc.bindParameterStructureLifecycleEvents(coordinators.parameterStructureLifecycleEvents(), modelId);
            vc.bindCommandLifecycleHooks(HostEditorCommandLifecycleBinding.hooks(
                    coordinators.modelObjectLifecycleEvents(),
                    coordinators.shapeCopyPasteLifecycleEvents(),
                    coordinators.modelingCommandLifecycleEvents()));
            vc.bindTextureAtlasLifecycleEvents(
                    coordinators.textureAtlasLayouts().lifecycleEvents());
            vc.bindAnimationBakeLifecycleEvents(coordinators.animationBakeLifecycleEvents());
            final var mesh = coordinators.meshEditLifecycleEvents();
            vc.bindMeshEditCommandLifecycle((op, id, act) -> mesh.runLifecycle(
                    op,
                    1,
                    () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, id),
                    act,
                    r -> r != null && r.executed()));
            if (externalAppLinkService != null) vc.bindExternalAppStartDelegate(externalAppLinkService::start);
        }
        coordinators.dynamicEditorCommands().connect(editorCommands);
        coordinators.editorObjectLifecycle().clipboardEvents().connect(editorCommands.available());
        coordinators.editorUiLifecycle().connected(editorUiGeneration);
        bindEditorUiResolverWithdrawals(candidate);
        bindParameterSurfaces(candidate);
        bindControlAppearance(candidate);
        bindPhysicsAuthoring(candidate);
        bindExpressionPose(candidate);
        bindShapeCopyPaste(candidate);
        bindDeformBrush(candidate);
        bindTempSnapshots(candidate);
    }

    private void bindEditorUiResolverWithdrawals(final HostAdapterConnection candidate) {
        unbindEditorUiResolverWithdrawals();
        final List<VerifiedMemberResolver> resolvers = candidate.editorUiResolvers();
        if (resolvers.isEmpty()) {
            return;
        }
        final List<dev.turboism.sdk.plugin.Registration> registrations = new ArrayList<>(resolvers.size());
        for (VerifiedMemberResolver resolver : resolvers) {
            if (resolver != null) {
                registrations.add(coordinators.editorUiLifecycle().bindResolver(resolver));
            }
        }
        synchronized (monitor) {
            editorUiWithdrawalBindings = List.copyOf(registrations);
        }
    }

    private void unbindEditorUiResolverWithdrawals() {
        final List<dev.turboism.sdk.plugin.Registration> previous;
        synchronized (monitor) {
            previous = editorUiWithdrawalBindings;
            editorUiWithdrawalBindings = List.of();
        }
        for (dev.turboism.sdk.plugin.Registration registration : previous) {
            registration.close();
        }
    }

    private void bindExpressionPose(final HostAdapterConnection candidate) {
        try {
            final var resolver = candidate.editorModelResolver();
            dev.turboism.adapter.cubism.editor.ow.NativeExpressionPoseBridge.configureHost(
                    resolver.admittedCubismVersion(), resolver.hostClassLoader());
            dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncServiceBridge.configureHost(
                    resolver.admittedCubismVersion(), resolver.hostClassLoader());
            dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncServiceBridge.configureResolver(resolver);
            dev.turboism.adapter.cubism.editor.ow.OwViewerSessionKernel.configureHost(
                    resolver.admittedCubismVersion(), resolver.hostClassLoader());
        } catch (IllegalStateException unavailable) {
            // Editor model resolver is optional on minimal or synthetic host connections.
        }
    }

    private dev.turboism.adapter.cubism.externalapp.RuntimeExternalAppLinkService bindExternalAppLink(
            final HostAdapterConnection candidate) {
        final VerifiedMemberResolver externalResolver;
        try {
            externalResolver = candidate.externalAppIntegrationResolver();
        } catch (IllegalStateException unavailable) {
            coordinators.dynamicExternalAppLink().deactivate();
            return null;
        }
        final var service = new dev.turboism.adapter.cubism.externalapp.RuntimeExternalAppLinkService(
                externalResolver,
                candidate.topMenuResolver().orElse(null),
                coordinators::publishExternalAppLinkStateChanged,
                coordinators::currentEventBroker);
        try {
            service.installCallbackBridge();
        } catch (RuntimeException callbackFailure) {
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    HOST_SESSION_DIAGNOSTIC,
                    "External-app callback bridge could not bind: "
                            + callbackFailure.getClass().getName()
                            + (callbackFailure.getMessage() == null
                                    ? ""
                                    : FAILURE_SEPARATOR + callbackFailure.getMessage()));
        }
        coordinators.dynamicExternalAppLink().connect(service);
        return service;
    }

    private void bindShapeCopyPaste(final HostAdapterConnection candidate) {
        final Optional<VerifiedMemberResolver> shapeResolverOpt = candidate.shapeCopyPasteResolver();
        if (shapeResolverOpt.isEmpty()) {
            coordinators.dynamicShapeCopyPaste().deactivate();
            return;
        }
        final VerifiedMemberResolver editorModelResolver;
        try {
            editorModelResolver = candidate.editorModelResolver();
        } catch (IllegalStateException unavailable) {
            coordinators.dynamicShapeCopyPaste().deactivate();
            return;
        }
        final VerifiedMemberResolver shapeResolver = shapeResolverOpt.orElseThrow();
        final HostShapeCopyPasteModelingSessionAccess modelingSession = new HostShapeCopyPasteModelingSessionAccess(
                editorModelResolver,
                candidate.topMenuResolver().orElse(null),
                candidate.editorCommandExtendedResolver().orElse(null),
                shapeResolver.cubismVersion());
        final var bridge = new dev.turboism.adapter.cubism.shapecopypaste.VerifiedShapeCopyPasteHostBridge(
                shapeResolver, modelingSession);
        final var service = new dev.turboism.adapter.cubism.shapecopypaste.VerifiedShapeCopyPasteService(
                bridge,
                coordinators.shapeCopyPasteLifecycleEvents(),
                transactionLifecyclePort(coordinators.authoringTransactionLifecycleEvents()));
        coordinators.dynamicShapeCopyPaste().connect(service);
    }

    private void bindDeformBrush(final HostAdapterConnection candidate) {
        final Optional<VerifiedMemberResolver> deformBrushResolverOpt = candidate.deformBrushResolver();
        if (deformBrushResolverOpt.isEmpty()) {
            coordinators.dynamicDeformBrush().deactivate();
            return;
        }
        final var service = new dev.turboism.adapter.cubism.deformbrush.RuntimeDeformBrushService(
                deformBrushResolverOpt.orElseThrow(), coordinators.deformBrushLifecycleEvents());
        coordinators.dynamicDeformBrush().connect(service);
    }

    private void bindTempSnapshots(final HostAdapterConnection candidate) {
        final Optional<VerifiedMemberResolver> tempSnapshotResolverOpt = candidate.tempSnapshotResolver();
        if (tempSnapshotResolverOpt.isEmpty()) {
            coordinators.dynamicTempSnapshots().deactivate();
            return;
        }
        final var service = new dev.turboism.adapter.cubism.tempsnapshot.RuntimeModelingTempSnapshotService(
                tempSnapshotResolverOpt.orElseThrow(), coordinators.modelingTempSnapshotLifecycleEvents());
        coordinators.dynamicTempSnapshots().connect(service);
    }

    private static dev.turboism.adapter.cubism.shapecopypaste.VerifiedShapeCopyPasteService.TransactionLifecyclePort
            transactionLifecyclePort(
                    final dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents events) {
        return new dev.turboism.adapter.cubism.shapecopypaste.VerifiedShapeCopyPasteService.TransactionLifecyclePort() {
            @Override
            public Optional<String> veto(
                    final dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent.Kind kind,
                    final String pluginId,
                    final String label) {
                return events.veto(kind, pluginId, label);
            }

            @Override
            public void before(
                    final dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent.Kind kind,
                    final String pluginId,
                    final String label,
                    final String transactionId) {
                events.before(kind, pluginId, label, transactionId);
            }

            @Override
            public void on(
                    final dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent.Kind kind,
                    final String pluginId,
                    final String label,
                    final String transactionId,
                    final dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome outcome) {
                events.on(kind, pluginId, label, transactionId, outcome);
            }

            @Override
            public void after(
                    final dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent.Kind kind,
                    final String pluginId,
                    final String label,
                    final String transactionId,
                    final dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome outcome,
                    final boolean succeeded) {
                events.after(kind, pluginId, label, transactionId, outcome, succeeded);
            }
        };
    }

    private void bindPhysicsAuthoring(final HostAdapterConnection candidate) {
        if (candidate.modelAccess()
                instanceof dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess editorAccess) {
            editorAccess.bindPhysicsCommitPublisher((subjectId, label) -> {
                final Optional<String> subject = Optional.ofNullable(subjectId);
                final Optional<String> presentation = Optional.ofNullable(label);
                final var semantic = coordinators.editorObjectLifecycle().semantic();
                if (!dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator
                                .isActiveOnCurrentThread(
                                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_PHYSICS_SETTINGS)
                        && !dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator
                                .isActiveOnCurrentThread(
                                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS)
                        && !dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator
                                .isActiveOnCurrentThread(
                                        dev.turboism.sdk.cubism.event.CubismOperation.RESET_PARAMETER_TO_DEFAULT)) {
                    semantic.publishObserved(
                            dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_PHYSICS_SETTINGS,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                            subject,
                            presentation);
                }
                if (!dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator
                        .isActiveOnCurrentThread(dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_MODEL)) {
                    semantic.publishObserved(
                            dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_MODEL,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                            subject,
                            presentation);
                }
                coordinators.physicsEditorCoordinator().notifyPhysicsStateChanged();
            });
            editorAccess.bindEditSessionCommitPublisher((operation, subjectId, label) -> coordinators
                    .editorObjectLifecycle()
                    .semantic()
                    .publishObserved(
                            operation,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                            subjectId,
                            label));
            editorAccess.bindEditSessionLifecycleEvents(coordinators.editSessionLifecycleEvents());
            editorAccess.bindAuthoringTransactionLifecycleEvents(coordinators.authoringTransactionLifecycleEvents());
            editorAccess.bindPhysicsSettingsLifecycleEvents(coordinators.physicsSettingsLifecycleEvents());
            editorAccess.bindPhysicsBakeLifecycleEvents(coordinators.physicsBakeLifecycleEvents());
            editorAccess.bindModelTemplateLifecycleEvents(coordinators.modelTemplateLifecycleEvents());
            editorAccess.bindPsdTextureReplaceLifecycleEvents(coordinators.psdTextureReplaceLifecycleEvents());
            editorAccess.textureAccess().bindModelImageLifecycleEvents(coordinators.modelImageLifecycleEvents());
            editorAccess.bindModelObjectLifecycleEvents(coordinators.modelObjectLifecycleEvents());
            editorAccess.bindMeshEditLifecycleEvents(coordinators.meshEditLifecycleEvents());
            editorAccess.bindTextureAtlasLifecycleEvents(
                    coordinators.textureAtlasLayouts().lifecycleEvents());
            editorAccess.bindAnimationResourceLifecycleEvents(coordinators.animationResourceLifecycleEvents());
            editorAccess.bindAnimationTimelineLifecycleEvents(coordinators.animationTimelineLifecycleEvents());
            editorAccess.bindAnimationBakeLifecycleEvents(coordinators.animationBakeLifecycleEvents());
            editorAccess.bindAnimationParameterGroupLifecycleEvents(
                    coordinators.animationParameterGroupLifecycleEvents());
            editorAccess.bindParameterStructureLifecycleEvents(coordinators.parameterStructureLifecycleEvents());
            editorAccess.bindParameterControllerLifecycleEvents(coordinators.parameterControllerLifecycleEvents());
            editorAccess.bindModelingSoloService(coordinators.modelingSoloCoordinator());
            editorAccess.bindEventBrokerSupplier(coordinators::currentEventBroker);
            final var resolver = candidate.editorModelResolver();
            if (resolver != null) {
                dev.turboism.mapping.verification.modeling.ModelingSoloSliceLoader.resolveFor(resolver)
                        .ifPresentOrElse(
                                coordinators.modelingSoloCoordinator()::connect,
                                coordinators.modelingSoloCoordinator()::disconnect);
            } else {
                coordinators.modelingSoloCoordinator().disconnect();
            }
            dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.setHostCubismVersion(
                    resolver != null ? resolver.admittedCubismVersion() : null);
            dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.connectAuthoringRuntime(
                    editorAccess.physicsAuthoringRuntime());
            dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.connectLifecycleEvents(
                    coordinators.physicsSettingsLifecycleEvents(),
                    coordinators.physicsSimulatorLifecycleEvents(),
                    editorAccess::currentModelIdentity);
            coordinators.mirrorRelations().bindAuthoringWriter(editorAccess.authoringWriter());
        } else {
            coordinators.modelingSoloCoordinator().disconnect();
            dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.disconnectAuthoringRuntime();
            dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.disconnectLifecycleEvents();
            coordinators.mirrorRelations().disconnectAuthoringWriter();
        }
    }

    /**
     * Installs the Editor UI providers of the candidate plus the palette providers the session owns.
     *
     * @param candidate the attached candidate
     * @param editorUiGeneration the generation the providers are admitted for
     * @return the installation, which the session must close before the connection closes
     * @throws RuntimeException when a provider rejects its admission; the caller rolls back
     */
    EditorUiProviderInstaller.Installation installEditorUiProviders(
            final HostAdapterConnection candidate, final long editorUiGeneration) {
        try {
            return EditorUiProviderInstaller.install(
                    editorUiGeneration,
                    coordinators.editorUiContributions(),
                    contributionProviders(candidate, editorUiGeneration));
        } catch (RuntimeException | Error throwable) {
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    HOST_SESSION_DIAGNOSTIC, EDITOR_UI_INSTALL_THREW, throwable);
            throw throwable;
        }
    }

    /**
     * Publishes an attached and installed candidate as the session's current connection.
     *
     * @param descriptor the host instance the candidate was connected for
     * @param candidate the attached candidate
     * @param key the identity of the candidate
     * @param providers the Editor UI installation the candidate owns
     * @param editorUiGeneration the generation the candidate was installed under
     */
    void commit(
            final HostInstanceDescriptor descriptor,
            final HostAdapterConnection candidate,
            final HostConnectionKey key,
            final EditorUiProviderInstaller.Installation providers,
            final long editorUiGeneration) {
        synchronized (monitor) {
            active = candidate;
            activeKey = key;
            final Set<String> admitted = admittedCapabilities(descriptor.verificationEvidence());
            admittedCapabilities = admitted;
            publishedSnapshot = ConnectionSnapshot.of(candidate, admitted);
            activeProviders = providers;
            workspaceLayoutCoordinator = candidate.workspaceLayoutCoordinator();
            final dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler delegateHandler =
                    candidate.objectContextMenuHandler(editorUiGeneration);
            objectContextMenuHandler = delegateHandler == null
                    ? null
                    : (menu, location, source) -> {
                        if (menu != null && location != null && source != null) {
                            try {
                                coordinators
                                        .editorObjectLifecycle()
                                        .semantic()
                                        .publishObserved(
                                                dev.turboism.sdk.cubism.event.CubismOperation.OPEN_CONTEXT_MENU,
                                                dev.turboism.sdk.cubism.event.CubismOperationOrigin.HOST_UI,
                                                Optional.of(location.name()));
                            } catch (Throwable failure) {
                                dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
                            }
                        }
                        return delegateHandler.augment(menu, location, source);
                    };
            parameterPointMenuHandler = candidate.parameterPointMenuHandler(editorUiGeneration);
        }
        coordinators.editorUiLifecycle().ready(editorUiGeneration, providers.readyFamilies());
        if (candidate.workspaceProvider() != null) {
            coordinators.workspaceCoordinator().connect(candidate.workspaceProvider());
        }
    }

    /**
     * Releases the published connection and every resource its install allocated.
     *
     * <p>Registration cleanup must succeed before its owning connection can be closed, so a failed
     * registration close keeps the connection as a pending debt for the next pass.</p>
     *
     * @return the first failure of the pass, or a successful outcome
     */
    HostSessionCoordinators.Outcome release() {
        dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.disconnectAuthoringRuntime();
        HostSessionCoordinators.Outcome swingOutcome = detachSwingUndoIngress();
        final HostSessionCoordinators.Outcome detached = swingOutcome.combine(coordinators.detachHostSurfaces());
        final HostAdapterConnection connection;
        final dev.turboism.ui.workspace.WorkspaceHostProvider workspaceProvider;
        synchronized (monitor) {
            activeKey = null;
            connection = active;
            workspaceProvider = connection == null ? null : connection.workspaceProvider();
            workspaceLayoutCoordinator = null;
        }
        if (workspaceProvider != null) {
            coordinators.workspaceCoordinator().disconnect(workspaceProvider);
        }
        unbindEditorUiResolverWithdrawals();

        HostSessionCoordinators.Outcome outcome = detached.combine(coordinators.detachHostBindings());
        final EditorUiProviderInstaller.Installation ownedProviders;
        final EditorUiProviderInstaller.Installation pendingProviders;
        synchronized (monitor) {
            ownedProviders = activeProviders;
            activeProviders = null;
            pendingProviders = pendingProviderCleanup;
        }
        if (ownedProviders != null) {
            try {
                ownedProviders.close();
            } catch (Throwable throwable) {
                FatalErrors.rethrowIfFatal(throwable);
                synchronized (monitor) {
                    pendingProviderCleanup = ownedProviders;
                }
                outcome = outcome.combine(HostSessionCoordinators.Outcome.failed(throwable));
            }
        }
        if (pendingProviders != null) {
            try {
                pendingProviders.close();
                synchronized (monitor) {
                    pendingProviderCleanup = null;
                }
            } catch (Throwable throwable) {
                FatalErrors.rethrowIfFatal(throwable);
                outcome = outcome.combine(HostSessionCoordinators.Outcome.failed(throwable));
            }
        }

        final boolean providersSettled;
        final HostAdapterConnection pendingConnection;
        synchronized (monitor) {
            providersSettled = pendingProviderCleanup == null;
            pendingConnection = pendingConnectionCleanup;
        }
        if (connection != null && providersSettled) {
            try {
                connection.close();
                synchronized (monitor) {
                    active = null;
                    admittedCapabilities = Set.of();
                    publishedSnapshot = ConnectionSnapshot.EMPTY;
                    objectContextMenuHandler = null;
                    parameterPointMenuHandler = null;
                }
            } catch (Throwable throwable) {
                FatalErrors.rethrowIfFatal(throwable);
                outcome = outcome.combine(HostSessionCoordinators.Outcome.failed(throwable));
            }
        }
        if (pendingConnection != null && providersSettled) {
            try {
                pendingConnection.close();
                synchronized (monitor) {
                    pendingConnectionCleanup = null;
                }
            } catch (Throwable throwable) {
                FatalErrors.rethrowIfFatal(throwable);
                outcome = outcome.combine(HostSessionCoordinators.Outcome.failed(throwable));
            }
        }
        return outcome;
    }

    /**
     * Connects the descriptor through the session's connector.
     *
     * <p>Every failure is returned instead of thrown, so the caller owns the cleanup and state
     * commit ordering. A fatal JVM condition still propagates.</p>
     *
     * @param connector the session's connector
     * @param descriptor the host instance to connect
     * @return the connected candidate, or the failure that ended the attempt
     */
    ConnectAttempt connect(final HostAdapterConnector connector, final HostInstanceDescriptor descriptor) {
        HostAdapterConnection candidate = null;
        try {
            candidate = Objects.requireNonNull(connector.connect(descriptor), "connector.connect()");
            return new ConnectAttempt(
                    candidate, Objects.requireNonNull(candidate.adapters(), "connection.adapters()"), null);
        } catch (Throwable throwable) {
            FatalErrors.rethrowIfFatal(throwable);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    HOST_SESSION_DIAGNOSTIC, ADAPTER_CONNECT_THREW, throwable);
            return new ConnectAttempt(candidate, null, throwable);
        }
    }

    /**
     * Closes a candidate that never became the published connection.
     *
     * @param candidate the candidate to close; null is a successful pass
     * @return the first failure of the pass, or a successful outcome
     */
    HostSessionCoordinators.Outcome closeCandidate(final HostAdapterConnection candidate) {
        if (candidate == null) {
            return HostSessionCoordinators.Outcome.success();
        }
        try {
            candidate.close();
            return HostSessionCoordinators.Outcome.success();
        } catch (Throwable throwable) {
            FatalErrors.rethrowIfFatal(throwable);
            synchronized (monitor) {
                pendingConnectionCleanup = candidate;
            }
            return HostSessionCoordinators.Outcome.failed(throwable);
        }
    }

    /**
     * Re-applies presentation-only state to an already published connection.
     *
     * <p>A presentation refresh is optional and must never destabilize an active host session, so
     * its failure is reported and contained.</p>
     */
    void refreshPresentation() {
        final HostAdapterConnection connection;
        synchronized (monitor) {
            connection = active;
        }
        if (connection == null) {
            return;
        }
        try {
            // The connection owns the optional resource thread boundary. The session refresh
            // remains bootstrap-owned, but direct callers must not be able to break host health.
            connection.refreshPresentation();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    HOST_SESSION_DIAGNOSTIC, PRESENTATION_REFRESH_FAILED, failure);
        }
    }

    /**
     * Reconnects a Scene bridge that failed while the main host connection stayed active.
     *
     * <p>Unsupported artifacts stay closed and already-connected bridges are left alone, so a
     * transient palette-not-ready failure heals on the next refresh without re-hashing the
     * artifact.</p>
     *
     * @param evidence the project-workspace slice the bridge reads through
     */
    void reconnectSceneBridgeIfNeeded(final HostVerificationEvidence.Slice evidence) {
        final dev.turboism.ui.table.SceneTableHostOperations sceneTableHost = coordinators.sceneTableHost();
        final dev.turboism.ui.table.SceneTableHostOperations.State sceneState = sceneTableHost.state();
        if (sceneState == dev.turboism.ui.table.SceneTableHostOperations.State.DISCONNECTED
                || sceneState == dev.turboism.ui.table.SceneTableHostOperations.State.FAILED) {
            sceneTableHost.connect(evidence.verifiedArtifact(), evidence.hostClassLoader());
        }
    }

    /**
     * @return the verified Editor model resolver of the published connection
     * @throws IllegalStateException when no connection is published
     */
    VerifiedMemberResolver editorModelResolver() {
        synchronized (monitor) {
            if (active == null) {
                throw new IllegalStateException("No verified active Editor model resolver is available.");
            }
            return active.editorModelResolver();
        }
    }

    /** @return the verified Editor model resolver, or empty when none is published or resolvable */
    Optional<VerifiedMemberResolver> optionalEditorModelResolver() {
        return publishedSnapshot.editorModelResolver;
    }

    /**
     * @return the texture-atlas data-model capture of the published connection
     * @throws IllegalStateException when no connection is published or it cannot supply a capture
     */
    dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture textureAtlasDataModelCapture() {
        synchronized (monitor) {
            if (active == null) {
                throw new IllegalStateException("No verified active texture-atlas capture is available.");
            }
            return active.textureAtlasDataModelCapture();
        }
    }

    /** @return the bounding-box overlay resolver, or empty when none is published or resolvable */
    Optional<VerifiedMemberResolver> boundingBoxOverlayResolver() {
        synchronized (monitor) {
            if (active == null) return Optional.empty();
            try {
                return Optional.of(active.boundingBoxOverlayResolver());
            } catch (IllegalStateException unavailable) {
                return Optional.empty();
            }
        }
    }

    /** @return the canvas overlay resolver, or empty when none is published or resolvable */
    Optional<VerifiedMemberResolver> canvasOverlayResolver() {
        synchronized (monitor) {
            if (active == null) return Optional.empty();
            try {
                return Optional.of(active.canvasOverlayResolver());
            } catch (IllegalStateException unavailable) {
                return Optional.empty();
            }
        }
    }

    /** @return the admitted capabilities minus the ones the live Editor model cannot serve */
    Set<String> admittedCubismCapabilities() {
        return publishedSnapshot.effectiveCapabilities();
    }

    dev.turboism.ui.context.NativeObjectContextMenuBridge.Handler objectContextMenuHandler() {
        synchronized (monitor) {
            return objectContextMenuHandler;
        }
    }

    dev.turboism.ui.context.NativeParameterPointContextMenuBridge.Handler parameterPointMenuHandler() {
        synchronized (monitor) {
            return parameterPointMenuHandler;
        }
    }

    dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator workspaceLayoutCoordinator() {
        synchronized (monitor) {
            return workspaceLayoutCoordinator;
        }
    }

    void bindHistorySnapshotProvider(
            final dev.turboism.adapter.cubism.editor.history.EditorHistorySnapshotProvider provider) {
        Objects.requireNonNull(provider, "provider");
        synchronized (monitor) {
            this.historySnapshotProvider = provider;
        }
        coordinators.nativeEditIngress().setStandaloneManagerObserver(provider::observeStandaloneNative);
        coordinators.nativeEditIngress().setPrimaryHistoryChangeObserver(provider::markPrimaryDirty);
    }

    Optional<VerifiedMemberResolver> optionalSwingHistoryResolver() {
        synchronized (monitor) {
            return Optional.ofNullable(activeSwingHistoryResolver);
        }
    }

    Optional<dev.turboism.adapter.cubism.editor.history.SwingUndoIngress> activeSwingUndoIngressForTesting() {
        synchronized (monitor) {
            return Optional.ofNullable(activeSwingUndoIngress);
        }
    }

    /**
     * Binds the sub-editor Swing undo ingress for this connection, symmetric to
     * {@link #bindNativeEditIngress(long, HostAdapterConnection)}.
     *
     * <p>An unavailable {@code editor-swing-history} slice or missing model resolver leaves the
     * Swing ingress inactive without failing the host session connection.</p>
     */
    private void bindSwingUndoIngress(final long generation, final HostAdapterConnection connection) {
        detachSwingUndoIngress();
        final dev.turboism.adapter.cubism.editor.history.EditorHistorySnapshotProvider provider;
        synchronized (monitor) {
            provider = this.historySnapshotProvider;
        }
        if (provider == null) {
            return;
        }
        try {
            final VerifiedMemberResolver nativeResolver = connection.editorModelResolver();
            final Optional<VerifiedMemberResolver> resolved =
                    dev.turboism.mapping.verification.EditorSwingHistorySliceLoader.resolveFor(nativeResolver);
            if (resolved.isEmpty()) {
                return;
            }
            final VerifiedMemberResolver swingResolver = resolved.orElseThrow();
            final dev.turboism.adapter.cubism.editor.history.SwingUndoIngress ingress =
                    new dev.turboism.adapter.cubism.editor.history.SwingUndoIngress(
                            swingResolver,
                            provider,
                            coordinators.editorObjectLifecycle().semantic()::publishObserved,
                            javax.swing.SwingUtilities::invokeLater,
                            new dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry(),
                            () -> Optional.of(nativeResolver));
            ingress.attach();
            synchronized (monitor) {
                activeSwingHistoryResolver = swingResolver;
                activeSwingUndoIngress = ingress;
            }
        } catch (RuntimeException unavailable) {
            detachSwingUndoIngress();
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    HOST_SESSION_DIAGNOSTIC,
                    SWING_UNDO_INGRESS_UNBINDABLE
                            + unavailable.getClass().getName()
                            + (unavailable.getMessage() == null ? "" : FAILURE_SEPARATOR + unavailable.getMessage()));
        }
    }

    private HostSessionCoordinators.Outcome detachSwingUndoIngress() {
        final dev.turboism.adapter.cubism.editor.history.SwingUndoIngress previous;
        synchronized (monitor) {
            previous = activeSwingUndoIngress;
            activeSwingUndoIngress = null;
            activeSwingHistoryResolver = null;
        }
        if (previous == null) {
            return HostSessionCoordinators.Outcome.success();
        }
        return HostSessionCoordinators.Outcome.attempt(previous::close);
    }

    /**
     * Binds the native edit ingress for this connection.
     *
     * <p>A resolver that does not admit the listener selectors, or a document that has no history
     * manager yet, leaves the ingress inactive. That is deliberately not a connection failure: the
     * session must still connect, and the ingress is an additive observation surface.</p>
     */
    private void bindNativeEditIngress(final long generation, final HostAdapterConnection connection) {
        try {
            coordinators.nativeEditIngress().bind(generation, connection.editorModelResolver());
        } catch (RuntimeException unavailable) {
            // A connection without a usable resolver is a transient state, not a terminal one.
            coordinators.nativeEditIngress().deactivate();
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    HOST_SESSION_DIAGNOSTIC,
                    NATIVE_EDIT_INGRESS_UNBINDABLE
                            + unavailable.getClass().getName()
                            + (unavailable.getMessage() == null ? "" : FAILURE_SEPARATOR + unavailable.getMessage()));
        }
    }

    private void bindTextureAtlasEditorSession(final long generation, final HostAdapterConnection connection) {
        try {
            coordinators.textureAtlasEditorUi().bind(generation, connection.editorModelResolver());
        } catch (IllegalStateException unavailable) {
            coordinators.textureAtlasEditorUi().deactivate();
        }
    }

    private void bindParameterSurfaces(final HostAdapterConnection candidate) {
        try {
            coordinators.paletteSurfaceCoordinator().bindParameterRowsResolver(candidate.editorModelResolver());
            coordinators
                    .paletteAppearanceCoordinator()
                    .bindParameterEditorSource(new dev.turboism.ui.appearance.control.VerifiedParameterEditingSource(
                            candidate.editorModelResolver()));
            coordinators
                    .paletteAppearanceCoordinator()
                    .bindParameterRowSource(new dev.turboism.ui.appearance.control.VerifiedParameterRowSource(
                            candidate.editorModelResolver()));
        } catch (IllegalStateException unavailable) {
            coordinators.paletteSurfaceCoordinator().clearParameterRowsResolver();
            coordinators.paletteAppearanceCoordinator().clearParameterRowSource();
            coordinators.paletteAppearanceCoordinator().clearParameterEditorSource();
        }
    }

    private void bindControlAppearance(final HostAdapterConnection candidate) {
        // Deformer filtering needs the record-pinned accessor only. A host without the
        // control-appearance slice keeps every other palette binding alive.
        try {
            coordinators
                    .paletteSurfaceCoordinator()
                    .bindControlAppearanceResolver(candidate.controlAppearanceResolver());
        } catch (IllegalStateException unavailable) {
            coordinators.paletteSurfaceCoordinator().clearControlAppearanceResolver();
        }
    }

    /**
     * Adds the palette toolbar and filter providers the session itself supplies.
     *
     * <p>The palette evidence admission of the connected host authorizes both providers, so the
     * session never invents an admission of its own.</p>
     */
    private List<EditorUiContributionProvider> contributionProviders(
            final HostAdapterConnection candidate, final long editorUiGeneration) {
        final List<EditorUiContributionProvider> providers =
                new ArrayList<>(candidate.editorUiProviders(editorUiGeneration));
        final Optional<EditorUiContributionProvider> paletteEvidenceProvider = providers.stream()
                .filter(provider -> provider.family() == EditorUiFamily.PALETTE_TOOLBAR)
                .findFirst();
        if (paletteEvidenceProvider.isEmpty()) {
            return providers;
        }
        final EditorUiProviderAdmission toolbarAdmission =
                paletteEvidenceProvider.orElseThrow().admission();
        providers.removeIf(provider -> provider.family() == EditorUiFamily.PALETTE_TOOLBAR
                || provider.family() == EditorUiFamily.PALETTE_FILTER);
        providers.add(new PaletteToolbarContributionProvider(
                toolbarAdmission, coordinators.paletteSurfaceCoordinator(), coordinators.editorUiActionRouter()));
        providers.add(new PaletteFilterContributionProvider(
                EditorUiProviderAdmission.admitted(
                        EditorUiFamily.PALETTE_FILTER,
                        editorUiGeneration,
                        toolbarAdmission.verificationEvidence().orElseThrow()),
                coordinators.paletteSurfaceCoordinator()));
        return providers;
    }

    private record CachedCapabilities(Set<String> disabled, Set<String> effective) {}

    private static final class ConnectionSnapshot {
        static final ConnectionSnapshot EMPTY = new ConnectionSnapshot(Optional.empty(), Set.of());

        final Optional<VerifiedMemberResolver> editorModelResolver;
        final Set<String> admittedCapabilities;
        private volatile CachedCapabilities cachedCapabilities;

        private ConnectionSnapshot(
                final Optional<VerifiedMemberResolver> editorModelResolver, final Set<String> admittedCapabilities) {
            this.editorModelResolver = editorModelResolver;
            this.admittedCapabilities = admittedCapabilities;
        }

        static ConnectionSnapshot of(final HostAdapterConnection active, final Set<String> admittedCapabilities) {
            Optional<VerifiedMemberResolver> resolver;
            try {
                resolver = Optional.of(active.editorModelResolver());
            } catch (IllegalStateException unavailable) {
                resolver = Optional.empty();
            }
            return new ConnectionSnapshot(resolver, admittedCapabilities);
        }

        Set<String> effectiveCapabilities() {
            if (admittedCapabilities.isEmpty() || editorModelResolver.isEmpty()) {
                return admittedCapabilities;
            }
            final Set<String> disabled = editorModelResolver.orElseThrow().unavailableCapabilities();
            if (disabled.isEmpty()) {
                return admittedCapabilities;
            }
            final CachedCapabilities cached = cachedCapabilities;
            if (cached != null && cached.disabled() == disabled) {
                return cached.effective();
            }
            final Set<String> available = new java.util.HashSet<>(admittedCapabilities);
            available.removeAll(disabled);
            final Set<String> effective = Set.copyOf(available);
            cachedCapabilities = new CachedCapabilities(disabled, effective);
            return effective;
        }
    }

    /**
     * Outcome of one connect attempt: either a candidate with its adapter bundle, or the failure
     * that ended the attempt.
     *
     * @param candidate the connected candidate, or null when the attempt failed
     * @param adapters the candidate's adapter bundle, or null when the attempt failed
     * @param failure the failure that ended the attempt, or null when it succeeded
     */
    record ConnectAttempt(HostAdapterConnection candidate, RuntimeHostAdapters adapters, Throwable failure) {

        /** @return true when the attempt produced a usable candidate */
        boolean succeeded() {
            return failure == null;
        }
    }

    /**
     * The capability-id union admitted for a connection: every evidence slice's contract set,
     * falling back to the record's declared capabilities for contractless (legacy exact) slices.
     * Emptiness fails API availability closed.
     */
    static Set<String> admittedCapabilities(final HostVerificationEvidence evidence) {
        final Set<String> capabilities = new LinkedHashSet<>();
        Stream.of(
                        Optional.of(evidence.projectWorkspace()),
                        evidence.clipMask(),
                        evidence.editorModel(),
                        evidence.coreRuntime(),
                        evidence.mainToolbar(),
                        evidence.embeddedPanel(),
                        evidence.topMenu(),
                        evidence.editorFileCommands(),
                        evidence.controlAppearance(),
                        evidence.externalAppIntegration(),
                        evidence.boundingBoxOverlayButton(),
                        evidence.canvasOverlay(),
                        evidence.workspaceControl(),
                        evidence.statusBar(),
                        evidence.autoBackup(),
                        evidence.editorCommandModeling(),
                        evidence.editorCommandAnimation(),
                        evidence.editorCommandExport(),
                        evidence.editorCommandExtended(),
                        evidence.shapeCopyPaste(),
                        evidence.deformBrush(),
                        evidence.tempSnapshot())
                .forEach(slice -> slice.ifPresent(s -> capabilities.addAll(s.capabilities())));
        return Set.copyOf(capabilities);
    }
}
