package dev.turboism.adapter.cubism;

import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Facade-level adapter factories: permission-checked views and unavailable fallbacks. */
final class CubismFacadeAdapters {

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
                    return new PermissionCheckedOwnedMoc(facade, loader.load(data));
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
                return new PermissionCheckedModel(facade, delegate.active());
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
}
