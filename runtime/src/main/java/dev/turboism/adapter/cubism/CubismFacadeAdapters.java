package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleManaged;
import dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Facade-level adapter factories: permission-checked views and unavailable fallbacks. */
final class CubismFacadeAdapters {

    private static final String PART_PACKAGES_EXPORT_PARTS = "partPackages.exportParts";
    private static final String EXPORT_UNAVAILABLE_FAILURE = "UNAVAILABLE";
    private static final String EXPORT_CANCELLED_FALLBACK = "cancelled";

    private CubismFacadeAdapters() {}

    private static final ThreadLocal<CubismFacadeImpl> SOURCE_BATCH = new ThreadLocal<>();

    static boolean inSourceBatch(CubismFacadeImpl facade) {
        return SOURCE_BATCH.get() == facade;
    }

    private static void runSourceBatch(CubismFacadeImpl facade, Runnable work) {
        final var previous = SOURCE_BATCH.get();
        SOURCE_BATCH.set(facade);
        try {
            work.run();
        } finally {
            if (previous == null) SOURCE_BATCH.remove();
            else SOURCE_BATCH.set(previous);
        }
    }

    static CubismModelAccess unavailableModelAccess() {
        return CubismModelAccess.unavailable();
    }

    static dev.turboism.sdk.cubism.core.CoreRuntimeInfo unavailableCoreRuntime() {
        return dev.turboism.sdk.cubism.core.CoreRuntimeInfo.unavailable();
    }

    static dev.turboism.sdk.cubism.core.CoreRuntimeInfo permissionCheckedCoreRuntime(
            final CubismFacadeImpl facade, final dev.turboism.sdk.cubism.core.CoreRuntimeInfo delegate) {
        Objects.requireNonNull(delegate, "delegate");
        return new dev.turboism.sdk.cubism.core.CoreRuntimeInfo() {
            @Override
            public dev.turboism.sdk.cubism.core.CoreVersion version() {
                facade.requireModelRead("coreRuntime.version");
                return delegate.version();
            }

            @Override
            public dev.turboism.sdk.cubism.core.CoreCapabilities capabilities() {
                facade.requireModelRead("coreRuntime.capabilities");
                return delegate.capabilities();
            }

            @Override
            public boolean isAvailable() {
                return delegate.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.core.MocInspector mocInspector() {
                facade.requireModelRead("coreRuntime.mocInspector");
                final dev.turboism.sdk.cubism.core.MocInspector inspector = delegate.mocInspector();
                return new dev.turboism.sdk.cubism.core.MocInspector() {
                    @Override
                    public dev.turboism.sdk.cubism.core.MocVersion latestVersion() {
                        facade.requireModelRead("coreRuntime.mocInspector.latestVersion");
                        return inspector.latestVersion();
                    }

                    @Override
                    public dev.turboism.sdk.cubism.core.MocInfo inspect(
                            final dev.turboism.sdk.cubism.core.MocData data) {
                        facade.requireModelRead("coreRuntime.mocInspector.inspect");
                        return inspector.inspect(data);
                    }
                };
            }

            @Override
            public dev.turboism.sdk.cubism.core.MocLoader mocLoader() {
                facade.requireModelRead("coreRuntime.mocLoader");
                final dev.turboism.sdk.cubism.core.MocLoader loader = delegate.mocLoader();
                return data -> {
                    facade.requireModelRead("coreRuntime.mocLoader.load");
                    return dev.turboism.adapter.cubism.permission.PermissionCheckedWrappers.wrapOwnedMoc(
                            facade.permissionSupport(), loader.load(data));
                };
            }
        };
    }

    static CubismModelAccess permissionCheckedModelAccess(
            final CubismFacadeImpl facade, final CubismModelAccess delegate) {
        Objects.requireNonNull(delegate, "delegate");
        return new CubismModelAccess() {
            @Override
            public boolean isAvailable() {
                return delegate.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.model.CubismModel active() {
                facade.requireModelRead("model.active");
                return dev.turboism.adapter.cubism.permission.PermissionCheckedWrappers.wrapModel(
                        facade.permissionSupport(), delegate.active());
            }
        };
    }

    static CubismHistory historyView(final CubismFacadeImpl facade, final CubismHistory delegate) {
        return new CubismHistory() {
            @Override
            public dev.turboism.sdk.cubism.history.HistorySnapshot snapshot() {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "history.snapshot");
                return delegate.snapshot();
            }

            @Override
            public List<dev.turboism.sdk.cubism.history.HistorySnapshot> subEditorSnapshots() {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "history.subEditorSnapshots");
                return delegate.subEditorSnapshots();
            }

            @Override
            public boolean mergeEntriesSince(
                    final dev.turboism.sdk.cubism.history.HistorySnapshot since, final String label) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "history.mergeEntriesSince");
                return delegate.mergeEntriesSince(since, label);
            }

            @Override
            public dev.turboism.sdk.cubism.history.HistoryMoveResult moveTo(
                    final long expectedGeneration, final long expectedRevision, final int position) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "history.moveTo");
                return delegate.moveTo(expectedGeneration, expectedRevision, position);
            }

            @Override
            public dev.turboism.sdk.cubism.history.HistoryMoveResult moveTo(
                    final dev.turboism.sdk.cubism.history.HistorySnapshot expected, final int position) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "history.moveToBound");
                return delegate.moveTo(expected, position);
            }

            @Override
            public boolean isCurrentBinding(final dev.turboism.sdk.cubism.history.HistorySnapshot snapshot) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, "history.isCurrentBinding");
                return delegate.isCurrentBinding(snapshot);
            }
        };
    }

    static AuthoringTransactionService authoringTransactionsView(
            final CubismFacadeImpl facade, final AuthoringTransactionService delegate) {
        return new AuthoringTransactionService() {
            @Override
            public void batchStoredSourceWrites(final Runnable work) {
                facade.requireActiveScope();
                facade.permissionGate.require(
                        CubismFacadeImpl.MODEL_WRITE_PERMISSION, "authoringTransactions.batchStoredSourceWrites");
                Objects.requireNonNull(work);
                delegate.batchStoredSourceWrites(() -> runSourceBatch(facade, work));
            }

            @Override
            public <T> dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult<T> execute(
                    final dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions options,
                    final dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork<T> work) {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "authoringTransactions.execute");
                return delegate.execute(options, work);
            }
        };
    }

    static dev.turboism.sdk.cubism.edit.EditSessionService editSessionServiceView(
            final CubismFacadeImpl facade, final dev.turboism.sdk.cubism.edit.EditSessionService delegate) {
        return new dev.turboism.sdk.cubism.edit.EditSessionService() {
            @Override
            public boolean isEditApproved(final dev.turboism.sdk.plugin.PluginContext context)
                    throws dev.turboism.sdk.cubism.edit.EditSessionException {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, "edit.isEditApproved");
                return delegate.isEditApproved(context);
            }

            @Override
            public dev.turboism.sdk.cubism.edit.EditSession open(
                    final dev.turboism.sdk.plugin.PluginContext context,
                    final dev.turboism.sdk.cubism.id.DocumentId document,
                    final dev.turboism.sdk.cubism.edit.EditSessionOptions options)
                    throws dev.turboism.sdk.cubism.edit.EditSessionException {
                facade.requireActiveScope();
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, "edit.open");
                return delegate.open(context, document, options);
            }
        };
    }

    static TextureAtlasLayoutService layoutServiceView(
            final CubismFacadeImpl facade, final TextureAtlasLayoutService delegate) {
        return new TextureAtlasLayoutService() {
            @Override
            public Optional<dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot> current() {
                facade.requireActiveScope();
                return delegate.current();
            }

            @Override
            public dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult apply(
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutTarget target,
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan plan) {
                facade.requireActiveScope();
                return delegate.apply(target, plan);
            }

            @Override
            public boolean isAvailable() {
                return delegate.isAvailable();
            }
        };
    }

    static dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession editorSessionView(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession delegate) {
        return new dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession() {
            @Override
            public Optional<dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary> summary() {
                facade.requireActiveScope();
                return delegate.summary();
            }

            @Override
            public Optional<dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary> selectedTexture() {
                facade.requireActiveScope();
                return delegate.selectedTexture();
            }

            @Override
            public boolean isAvailable() {
                return delegate.isAvailable();
            }

            @Override
            public boolean isWindowOpen() {
                facade.requireActiveScope();
                return delegate.isWindowOpen();
            }

            @Override
            public boolean openEditor() {
                facade.requireActiveScope();
                return delegate.openEditor();
            }

            @Override
            public java.util.List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage> pages() {
                facade.requireActiveScope();
                return delegate.pages();
            }

            @Override
            public int selectedPageIndex() {
                facade.requireActiveScope();
                return delegate.selectedPageIndex();
            }

            @Override
            public boolean selectPage(final int pageIndex) {
                facade.requireActiveScope();
                return delegate.selectPage(pageIndex);
            }

            @Override
            public int addPage(final String name, final int widthPixels, final int heightPixels) {
                facade.requireActiveScope();
                return delegate.addPage(name, widthPixels, heightPixels);
            }

            @Override
            public boolean deletePage(final int pageIndex) {
                facade.requireActiveScope();
                return delegate.deletePage(pageIndex);
            }

            @Override
            public boolean resizePage(final int pageIndex, final int widthPixels, final int heightPixels) {
                facade.requireActiveScope();
                return delegate.resizePage(pageIndex, widthPixels, heightPixels);
            }

            @Override
            public boolean runAutoLayout(
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasAutoLayoutOptions options) {
                facade.requireActiveScope();
                return delegate.runAutoLayout(options);
            }

            @Override
            public int transformItems(
                    final java.util.List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemTransform> transforms) {
                facade.requireActiveScope();
                return delegate.transformItems(transforms);
            }

            @Override
            public boolean confirmEditor() {
                facade.requireActiveScope();
                return delegate.confirmEditor();
            }

            @Override
            public boolean cancelEditor() {
                facade.requireActiveScope();
                return delegate.cancelEditor();
            }
        };
    }

    static dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry algorithmRegistryView(
            final CubismFacadeImpl facade,
            final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry delegate) {
        return new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry() {
            @Override
            public dev.turboism.sdk.plugin.Registration register(
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm algorithm) {
                facade.requireActiveScope();
                // Owner lease: once this plugin's scope dies or is sealed for
                // teardown the registration stops resolving and can never be
                // dispatched, even if the plugin forgets to close the returned
                // Registration.
                final dev.turboism.sdk.plugin.Registration registration =
                        delegate.register(algorithm, facade::textureAtlasOwnerLive);
                final dev.turboism.sdk.plugin.DisposableScope scope = facade.pluginScope();
                if (scope != null) {
                    try {
                        scope.register(registration);
                    } catch (IllegalStateException scopeClosed) {
                        registration.close();
                        throw scopeClosed;
                    }
                }
                return () -> {
                    facade.requireActiveScope();
                    registration.close();
                };
            }

            @Override
            public Optional<dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm> find(final String id) {
                facade.requireActiveScope();
                return delegate.find(id);
            }

            @Override
            public List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm> algorithms() {
                facade.requireActiveScope();
                return delegate.algorithms();
            }

            @Override
            public dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection selection() {
                facade.requireActiveScope();
                return delegate.selection();
            }

            @Override
            public void select(final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection selection) {
                facade.requireActiveScope();
                delegate.select(selection);
            }

            @Override
            public boolean selectIfUnset(
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection selection) {
                facade.requireActiveScope();
                return delegate.selectIfUnset(selection);
            }

            @Override
            public Map<String, String> dialogOptions() {
                facade.requireActiveScope();
                return delegate.dialogOptions();
            }

            @Override
            public void seedDialogOptions(final Map<String, String> options) {
                facade.requireActiveScope();
                delegate.seedDialogOptions(options);
            }

            @Override
            public boolean isAvailable() {
                return delegate.isAvailable();
            }
        };
    }

    static dev.turboism.adapter.cubism.permission.PermissionCheckedFacadeSupport permissionSupport(
            final CubismFacadeImpl facade) {
        return new dev.turboism.adapter.cubism.permission.PermissionCheckedFacadeSupport() {
            @Override
            public void requireModelRead(final String operation) {
                facade.requireModelRead(operation);
            }

            @Override
            public void requireModelWrite(final String operation) {
                facade.requireModelWrite(operation);
            }

            @Override
            public void requireFileRead(final String operation) {
                facade.requireFileRead(operation);
            }

            @Override
            public void requireFileWrite(final String operation) {
                facade.requireFileWrite(operation);
            }

            @Override
            public String pluginId() {
                return facade.pluginId();
            }

            @Override
            public Object animationGraphOwner() {
                return facade.animationGraphOwner;
            }

            @Override
            public boolean inSourceBatch() {
                return CubismFacadeAdapters.inSourceBatch(facade);
            }

            @Override
            public dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator editorObjectLifecycle() {
                return facade.editorObjectLifecycle;
            }

            @Override
            public dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator partLifecycle() {
                return facade.partLifecycle;
            }

            @Override
            public dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator parameterLifecycle() {
                return facade.parameterLifecycle;
            }

            @Override
            public dev.turboism.sdk.cubism.model.PartPackageService partPackages() {
                return facade.partPackages();
            }

            @Override
            public dev.turboism.psd.RuntimePsdExportService psdExportService() {
                return facade.psdExportService();
            }

            @Override
            public dev.turboism.psd.RuntimePsdReplaceService psdReplaceService() {
                return facade.psdReplaceService();
            }

            @Override
            public <T> void runSemantic(
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final java.util.function.Supplier<T> state,
                    final Runnable invocation) {
                CubismFacadeAdapters.runSemantic(facade, operation, subjectId, state, invocation);
            }

            @Override
            public <T> void runSemanticComparingTo(
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final java.util.function.Supplier<T> state,
                    final T finalState,
                    final Runnable invocation) {
                CubismFacadeAdapters.runSemanticComparingTo(
                        facade, operation, subjectId, state, finalState, invocation);
            }

            @Override
            public void runSemanticConfirmed(
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final Runnable invocation) {
                CubismFacadeAdapters.runSemanticConfirmed(facade, operation, subjectId, invocation);
            }

            @Override
            public <T> T runSemanticWithOutcome(
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final java.util.function.Supplier<T> invocation) {
                return CubismFacadeAdapters.runSemanticWithOutcome(facade, operation, subjectId, invocation);
            }

            @Override
            public <T> T runSemanticWithOutcome(
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final java.util.function.Supplier<T> invocation,
                    final java.util.function.Predicate<T> confirmedPredicate) {
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade, operation, subjectId, invocation, confirmedPredicate);
            }

            @Override
            public <T> java.util.concurrent.CompletionStage<T> runSemanticAsyncWithOutcome(
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final java.util.function.Supplier<? extends java.util.concurrent.CompletionStage<T>> invocation) {
                return CubismFacadeAdapters.runSemanticAsyncWithOutcome(facade, operation, subjectId, invocation);
            }

            @Override
            public <T> T runVetoGuardedSemantic(
                    final Object delegate,
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final java.util.function.Supplier<T> invocation) {
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade, delegate, operation, subjectId, invocation, result -> true);
            }

            @Override
            public <T> T runVetoGuardedSemantic(
                    final Object delegate,
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final java.util.function.Supplier<T> invocation,
                    final java.util.function.Predicate<T> confirmedPredicate) {
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade, delegate, operation, subjectId, invocation, confirmedPredicate);
            }

            @Override
            public void runVetoGuardedSemanticConfirmed(
                    final Object delegate,
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final Runnable invocation) {
                CubismFacadeAdapters.runVetoGuardedSemanticConfirmed(
                        facade, delegate, operation, subjectId, invocation);
            }

            @Override
            public <T> java.util.concurrent.CompletionStage<T> runVetoGuardedSemanticAsync(
                    final Object delegate,
                    final dev.turboism.sdk.cubism.event.CubismOperation operation,
                    final String subjectId,
                    final java.util.function.Supplier<? extends java.util.concurrent.CompletionStage<T>> invocation) {
                return CubismFacadeAdapters.runVetoGuardedSemanticAsync(
                        facade, delegate, operation, subjectId, invocation);
            }

            @Override
            public <T> T runProgrammaticExport(
                    final ExportLifecycleEvent.Kind kind,
                    final String explicitModelId,
                    final Optional<String> targetName,
                    final String commandId,
                    final Supplier<T> action,
                    final Predicate<T> successPredicate) {
                return CubismFacadeAdapters.runProgrammaticExport(
                        facade, kind, explicitModelId, targetName, commandId, action, successPredicate);
            }

            @Override
            public <T> java.util.concurrent.CompletionStage<T> runProgrammaticExportAsync(
                    final ExportLifecycleEvent.Kind kind,
                    final ExportLifecycleEvent.Origin origin,
                    final String explicitModelId,
                    final Optional<String> targetName,
                    final String commandId,
                    final Supplier<? extends java.util.concurrent.CompletionStage<T>> action,
                    final Predicate<T> successPredicate) {
                return CubismFacadeAdapters.runProgrammaticExportAsync(
                        facade, kind, origin, explicitModelId, targetName, commandId, action, successPredicate);
            }
        };
    }

    static dev.turboism.sdk.cubism.model.PartPackageService partPackages(
            final CubismFacadeImpl facade, final dev.turboism.sdk.cubism.model.PartPackageService delegate) {
        if (delegate instanceof ExportLifecycleManaged) {
            return delegate;
        }
        return new dev.turboism.sdk.cubism.model.PartPackageService() {
            @Override
            public boolean isAvailable() {
                facade.requireActiveScope();
                return delegate.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.model.PartPackageSummary inspect(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                facade.requireActiveScope();
                return delegate.inspect(sourceFile);
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorCommandResult exportParts(
                    final dev.turboism.sdk.ui.UserFileHandle destination,
                    final dev.turboism.sdk.cubism.command.EditorOverwritePolicy overwritePolicy,
                    final dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions options) {
                facade.requireActiveScope();
                facade.requireModelRead(PART_PACKAGES_EXPORT_PARTS);
                facade.requireFileWrite(PART_PACKAGES_EXPORT_PARTS);
                Objects.requireNonNull(destination, "destination");
                Objects.requireNonNull(overwritePolicy, "overwritePolicy");
                Objects.requireNonNull(options, "options");
                return runProgrammaticExport(
                        facade,
                        ExportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(destination.displayName()),
                        PART_PACKAGES_EXPORT_PARTS,
                        () -> delegate.exportParts(destination, overwritePolicy, options),
                        result -> result != null && result.executed());
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorCommandResult importParts(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile,
                    final dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions options) {
                facade.requireActiveScope();
                return delegate.importParts(sourceFile, options);
            }
        };
    }

    private static <T> void runSemantic(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final java.util.function.Supplier<T> state,
            final Runnable invocation) {
        facade.editorObjectLifecycle
                .semantic()
                .runComparing(
                        operation,
                        dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                        java.util.Optional.of(subjectId),
                        state,
                        invocation);
    }

    private static <T> void runSemanticComparingTo(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final java.util.function.Supplier<T> state,
            final T finalState,
            final Runnable invocation) {
        facade.editorObjectLifecycle
                .semantic()
                .runComparingTo(
                        operation,
                        dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                        java.util.Optional.of(subjectId),
                        state,
                        finalState,
                        invocation);
    }

    static void runSemanticConfirmed(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final Runnable invocation) {
        runSemanticWithOutcome(
                facade,
                operation,
                subjectId,
                () -> {
                    Objects.requireNonNull(invocation, "invocation").run();
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    private static <T> T runSemanticWithOutcome(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final java.util.function.Supplier<T> invocation) {
        return runSemanticWithOutcome(facade, operation, subjectId, invocation, result -> true);
    }

    static <T> T runSemanticWithOutcome(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final java.util.function.Supplier<T> invocation,
            final java.util.function.Predicate<T> confirmedPredicate) {
        return facade.editorObjectLifecycle
                .semantic()
                .runWithOutcome(
                        operation,
                        dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                        optionalSubjectId(subjectId),
                        invocation,
                        confirmedPredicate);
    }

    static <T> T runProgrammaticExport(
            final CubismFacadeImpl facade,
            final ExportLifecycleEvent.Kind kind,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId,
            final Supplier<T> action,
            final Predicate<T> successPredicate) {
        final ExportLifecycleCoordinator exportLifecycle =
                facade.editorObjectLifecycle == null ? null : facade.editorObjectLifecycle.exportLifecycle();
        if (exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return action.get();
        }
        final ExportLifecycleEvent.Descriptor descriptor = buildProgrammaticExportDescriptor(
                facade,
                kind,
                ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT,
                explicitModelId,
                targetName,
                commandId);
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            final String reason = invocation.cancellationReason().orElse(EXPORT_CANCELLED_FALLBACK);
            throw new IllegalStateException("Export was vetoed (" + commandId + "): " + reason);
        }
        final T result;
        try {
            result = exportLifecycle.runWithinActiveScope(action);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        final boolean succeeded;
        try {
            succeeded = successPredicate.test(result);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        exportLifecycle.complete(
                invocation, succeeded, succeeded ? Optional.empty() : Optional.of(EXPORT_UNAVAILABLE_FAILURE));
        return result;
    }

    static <T> java.util.concurrent.CompletionStage<T> runProgrammaticExportAsync(
            final CubismFacadeImpl facade,
            final ExportLifecycleEvent.Kind kind,
            final ExportLifecycleEvent.Origin origin,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId,
            final Supplier<? extends java.util.concurrent.CompletionStage<T>> action,
            final Predicate<T> successPredicate) {
        final ExportLifecycleCoordinator exportLifecycle =
                facade.editorObjectLifecycle == null ? null : facade.editorObjectLifecycle.exportLifecycle();
        if (exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return action.get();
        }
        final ExportLifecycleEvent.Descriptor descriptor =
                buildProgrammaticExportDescriptor(facade, kind, origin, explicitModelId, targetName, commandId);
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            final String reason = invocation.cancellationReason().orElse(EXPORT_CANCELLED_FALLBACK);
            throw new IllegalStateException("Export was vetoed (" + commandId + "): " + reason);
        }
        final java.util.concurrent.CompletionStage<T> stage;
        try {
            stage = exportLifecycle.runWithinActiveScope(action);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        if (stage == null) {
            exportLifecycle.complete(invocation, false, Optional.of(EXPORT_UNAVAILABLE_FAILURE));
            return null;
        }
        stage.whenComplete((result, failure) -> {
            if (failure != null) {
                final Throwable cause =
                        failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null
                                ? failure.getCause()
                                : failure;
                exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(cause)));
                return;
            }
            final boolean succeeded;
            try {
                succeeded = successPredicate.test(result);
            } catch (RuntimeException | Error predicateFailure) {
                exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(predicateFailure)));
                throw predicateFailure;
            }
            exportLifecycle.complete(
                    invocation, succeeded, succeeded ? Optional.empty() : Optional.of(EXPORT_UNAVAILABLE_FAILURE));
        });
        return stage;
    }

    private static ExportLifecycleEvent.Descriptor buildProgrammaticExportDescriptor(
            final CubismFacadeImpl facade,
            final ExportLifecycleEvent.Kind kind,
            final ExportLifecycleEvent.Origin origin,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId) {
        Optional<String> documentId = Optional.empty();
        Optional<String> modelId = ExportLifecycleCoordinator.optionalText(explicitModelId);
        if (facade.source != null && facade.source.isHostPresent()) {
            try {
                final Optional<HostSnapshotSource.HostDocument> activeDoc = facade.source.activeDocument();
                if (activeDoc.isPresent()) {
                    documentId = ExportLifecycleCoordinator.optionalText(
                            activeDoc.get().documentId());
                    if (modelId.isEmpty() && activeDoc.get().model().isPresent()) {
                        modelId = ExportLifecycleCoordinator.optionalText(
                                activeDoc.get().model().get().modelId());
                    }
                }
                if (modelId.isEmpty()) {
                    modelId = facade.source
                            .activeModel()
                            .map(HostSnapshotSource.HostModel::modelId)
                            .flatMap(ExportLifecycleCoordinator::optionalText);
                }
            } catch (RuntimeException ignored) {
                // Best-effort identity enrichment; never abort export when snapshot read fails.
            }
        }
        final Optional<String> sanitizedTarget = targetName == null
                ? Optional.empty()
                : targetName.flatMap(ExportLifecycleCoordinator::sanitizeTargetName);
        return new ExportLifecycleEvent.Descriptor(
                kind, origin, documentId, modelId, sanitizedTarget, ExportLifecycleCoordinator.optionalText(commandId));
    }

    private static String exportFailureSummary(final Throwable failure) {
        final String simpleName = failure == null ? "" : failure.getClass().getSimpleName();
        return simpleName.isBlank() ? "FAILED" : simpleName;
    }

    private static <T> java.util.concurrent.CompletionStage<T> runSemanticAsyncWithOutcome(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final java.util.function.Supplier<? extends java.util.concurrent.CompletionStage<T>> invocation) {
        return facade.editorObjectLifecycle
                .semantic()
                .runAsyncWithOutcome(
                        operation,
                        dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                        optionalSubjectId(subjectId),
                        invocation,
                        result -> true);
    }

    static <T> T runVetoGuardedSemantic(
            final CubismFacadeImpl facade,
            final Object delegate,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final java.util.function.Supplier<T> invocation,
            final java.util.function.Predicate<T> confirmedPredicate) {
        if (dev.turboism.core.event.DeferredSemanticLifecycleScope.isVetoGuarded(delegate)) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.withDeferredSemantic(
                    action -> facade.editorObjectLifecycle
                            .semantic()
                            .runWithOutcome(
                                    operation,
                                    dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                                    optionalSubjectId(subjectId),
                                    action::getAsBoolean,
                                    Boolean::booleanValue),
                    invocation);
        }
        return runSemanticWithOutcome(facade, operation, subjectId, invocation, confirmedPredicate);
    }

    static void runVetoGuardedSemanticConfirmed(
            final CubismFacadeImpl facade,
            final Object delegate,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final Runnable invocation) {
        if (dev.turboism.core.event.DeferredSemanticLifecycleScope.isVetoGuarded(delegate)) {
            dev.turboism.core.event.DeferredSemanticLifecycleScope.withDeferredSemantic(
                    action -> facade.editorObjectLifecycle
                            .semantic()
                            .runWithOutcome(
                                    operation,
                                    dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                                    optionalSubjectId(subjectId),
                                    action::getAsBoolean,
                                    Boolean::booleanValue),
                    () -> {
                        invocation.run();
                        return Boolean.TRUE;
                    });
            return;
        }
        runSemanticConfirmed(facade, operation, subjectId, invocation);
    }

    static <T> java.util.concurrent.CompletionStage<T> runVetoGuardedSemanticAsync(
            final CubismFacadeImpl facade,
            final Object delegate,
            final dev.turboism.sdk.cubism.event.CubismOperation operation,
            final String subjectId,
            final java.util.function.Supplier<? extends java.util.concurrent.CompletionStage<T>> invocation) {
        if (dev.turboism.core.event.DeferredSemanticLifecycleScope.isVetoGuarded(delegate)) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.withDeferredSemanticAsync(
                    new dev.turboism.core.event.DeferredSemanticLifecycleScope.AsyncConfirmedRunner() {
                        @Override
                        public <R> java.util.concurrent.CompletionStage<R> run(
                                final java.util.function.Supplier<? extends java.util.concurrent.CompletionStage<R>>
                                        admittedInvocation,
                                final java.util.function.Predicate<R> confirmedPredicate) {
                            return facade.editorObjectLifecycle
                                    .semantic()
                                    .runAsyncWithOutcome(
                                            operation,
                                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                                            optionalSubjectId(subjectId),
                                            admittedInvocation,
                                            confirmedPredicate);
                        }
                    },
                    invocation);
        }
        return runSemanticAsyncWithOutcome(facade, operation, subjectId, invocation);
    }

    private static java.util.Optional<String> optionalSubjectId(final String subjectId) {
        return subjectId == null || subjectId.isBlank() ? java.util.Optional.empty() : java.util.Optional.of(subjectId);
    }

    static <T> T runOwWrite(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation owOperation,
            final dev.turboism.sdk.cubism.event.CubismOperation semanticOperation,
            final String subjectId,
            final String label,
            final Supplier<T> invocation) {
        final Optional<String> subject = optionalSubjectId(subjectId);
        final dev.turboism.adapter.cubism.lifecycle.OwViewerLifecycleEvents events =
                facade.editorObjectLifecycle.owViewerEvents();
        final Optional<String> vetoReason = events.veto(owOperation, subject);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
        events.before(owOperation, subject);
        boolean succeeded = false;
        try {
            final T result = runSemanticWithOutcome(facade, semanticOperation, subjectId, invocation, r -> true);
            events.on(owOperation, subject);
            succeeded = true;
            return result;
        } finally {
            events.after(owOperation, succeeded, subject);
        }
    }

    static void runOwWriteVoid(
            final CubismFacadeImpl facade,
            final dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation owOperation,
            final dev.turboism.sdk.cubism.event.CubismOperation semanticOperation,
            final String subjectId,
            final String label,
            final Runnable invocation) {
        runOwWrite(facade, owOperation, semanticOperation, subjectId, label, () -> {
            invocation.run();
            return null;
        });
    }

    static String pathFileName(final java.nio.file.Path path) {
        if (path == null) {
            return null;
        }
        final java.nio.file.Path fileName = path.getFileName();
        return fileName == null ? null : fileName.toString();
    }

    static java.nio.file.Path resolveOwReadSource(
            final String pluginId, final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
        final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                pluginId, () -> EditorTrackAssetGrantBridge.resolveReadFile(sourceFile));
        if (resolved == null) {
            throw new IllegalArgumentException(
                    "Source file grant is invalid, revoked, wrong mode, or not a readable file.");
        }
        return resolved;
    }

    static java.nio.file.Path resolveOwWriteTarget(
            final String pluginId, final dev.turboism.sdk.ui.UserFileHandle targetFile) {
        final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                pluginId, () -> EditorTrackAssetGrantBridge.resolveWriteFile(targetFile));
        if (resolved == null) {
            throw new IllegalArgumentException(
                    "Target file grant is invalid, revoked, wrong mode, or not a writable target path.");
        }
        return resolved;
    }
}
