package dev.turboism.plugin.externalpsdedit;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Official plugin for external PSD editing: an ArtMesh context-menu entry exports the
 * complete raw PSD for the resolved raw image, opens it in the selected external
 * application, and applies a Cubism native explicit-target raw-image replacement for
 * every stable save of the temporary file.
 */
public final class ExternalPsdEditPlugin implements CubismPlugin {

    public static final String OPEN_ACTION_ID = "external-psd-edit.open";
    private static final String PART_CONTEXT_MENU_ID = "external-psd-edit.open.part";
    private static final String DEFORMER_CONTEXT_MENU_ID = "external-psd-edit.open.deformer";
    private static final String WORKSPACE_CONTEXT_MENU_ID = "external-psd-edit.open.workspace";
    private static final Set<CubismOperation> RELATION_REFRESH_OPERATIONS = EnumSet.of(
            CubismOperation.UPDATE_MODEL_TEXTURES,
            CubismOperation.REGISTER_MODEL_IMAGE,
            CubismOperation.BIND_MODEL_IMAGE,
            CubismOperation.REINITIALIZE_TEXTURE_ATLAS,
            CubismOperation.REINITIALIZE_MODEL,
            CubismOperation.UNDO,
            CubismOperation.REDO,
            CubismOperation.IMPORT_PROJECT,
            CubismOperation.OPEN_DOCUMENT,
            CubismOperation.CLOSE_DOCUMENT,
            CubismOperation.SWITCH_DOCUMENT,
            CubismOperation.RELOAD_DOCUMENT);

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization localization;
    private ExternalPsdEditSessionManager sessions;
    private ExternalPsdEditSettings settings;

    public ExternalPsdEditPlugin() {}

    ExternalPsdEditPlugin(final ExternalPsdEditSessionManager sessions) {
        this.sessions = sessions;
    }

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.localization = localization(context);
        this.settings = new ExternalPsdEditSettings(context);
        if (sessions == null) {
            sessions = new ExternalPsdEditSessionManager(context, localization);
        }
        logger.info("ExternalPsdEditPlugin initialized");
    }

    @Override
    public void enable() {
        sessions.reopen();
        try {
            settings.enable(localization);
            registerAction(
                    OPEN_ACTION_ID,
                    text("external-psd-edit.action.open"),
                    actionContext -> sessions.openFromContextMenu(actionContext));
            registerContextMenu(PART_CONTEXT_MENU_ID, ContextMenuRegistry.Location.PART_TAB);
            registerContextMenu(DEFORMER_CONTEXT_MENU_ID, ContextMenuRegistry.Location.DEFORMER_TAB);
            registerContextMenu(WORKSPACE_CONTEXT_MENU_ID, ContextMenuRegistry.Location.WORKSPACE_OBJECT);
        } catch (RuntimeException failure) {
            closeDisposableScopeQuietly();
            sessions.stopAll("plugin enable rollback");
            throw failure;
        }
        logger.info("ExternalPsdEditPlugin enabled: external PSD edit action enrolled in disposable scope");
    }

    @Override
    public void disable() {
        sessions.stopAll("plugin disabled");
        logger.info("ExternalPsdEditPlugin disabled");
    }

    @Override
    public void shutdown() {
        sessions.stopAll("plugin shutdown");
        context = null;
        logger.info("ExternalPsdEditPlugin shutdown");
    }

    int liveSessions() {
        return sessions == null ? 0 : sessions.liveSessionCount();
    }

    @Override
    public void onModelClosed(final ProjectContentSnapshot model) {
        if (sessions != null) {
            sessions.onModelClosed();
        }
    }

    @Override
    public void beforeEditorExit(final EditorLifecycleSnapshot editor) {
        if (sessions != null) {
            sessions.stopAll("editor exiting");
        }
    }

    /**
     * Refreshes live session texture relations after a document lifecycle transition.
     *
     * @param event the document lifecycle event
     */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        if (sessions != null && event instanceof ProjectDocumentLifecycleEvent.After) {
            sessions.requestRelationRefresh();
        }
    }

    /**
     * Refreshes live session texture relations after texture, model, document, or history mutations.
     *
     * @param event the Cubism operation lifecycle event
     */
    @SubscribeEvent
    public void onCubismOperationLifecycle(final CubismOperationLifecycleEvent event) {
        if (sessions != null
                && event instanceof CubismOperationLifecycleEvent.After after
                && RELATION_REFRESH_OPERATIONS.contains(after.operation().operation())) {
            sessions.requestRelationRefresh();
        }
    }

    /**
     * Refreshes live session texture relations after a native history undo or redo settles.
     *
     * @param event the history lifecycle event
     */
    @SubscribeEvent
    public void onHistoryLifecycle(final HistoryLifecycleEvent event) {
        if (sessions != null && event instanceof HistoryLifecycleEvent.After) {
            sessions.requestRelationRefresh();
        }
    }

    /**
     * Refreshes live session texture relations after a texture-atlas data-model change settles.
     *
     * @param event the texture-atlas lifecycle event
     */
    @SubscribeEvent
    public void onTextureAtlasLifecycle(final TextureAtlasLifecycleEvent event) {
        if (sessions != null && event instanceof TextureAtlasLifecycleEvent.After) {
            sessions.requestRelationRefresh();
        }
    }

    private void registerAction(
            final String id,
            final String label,
            final java.util.function.Consumer<ActionRegistry.ActionContext> handler) {
        final Registration registration = context.actions().register(id, new ActionRegistry.Action() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public java.util.function.Consumer<ActionRegistry.ActionContext> handler() {
                return handler;
            }
        });
        context.disposableScope().register(registration);
    }

    private void registerContextMenu(final String id, final ContextMenuRegistry.Location location) {
        context.disposableScope()
                .register(context.services()
                        .find(ContextMenuRegistry.class)
                        .orElse(ContextMenuRegistry.unavailable())
                        .contribute(new ContextMenuRegistry.ContextMenuContribution(
                                id,
                                OPEN_ACTION_ID,
                                text("external-psd-edit.menu"),
                                null,
                                location,
                                Set.of(ContextMenuRegistry.ObjectKind.ART_MESH),
                                110)));
    }

    private String text(final String key) {
        return localization.text(key);
    }

    private void closeDisposableScopeQuietly() {
        try {
            context.disposableScope().close();
        } catch (Exception closeFailure) {
            logger.warn(localization.format("external-psd-edit.enable.rollback-failed", closeFailure.getMessage()));
        }
    }

    private static PluginLocalization localization(final PluginContext context) {
        final PluginLocalization installed = context.localization();
        if (installed.isAvailable()) {
            return installed;
        }
        return new PluginLocalization() {
            @Override
            public java.util.Locale locale() {
                return java.util.Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return java.text.MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }
}
